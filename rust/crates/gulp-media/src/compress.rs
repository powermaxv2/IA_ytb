//! Compression planner and streaming PDF-1.4 DCTDecode writer.
//!
//! Mirrors `core/compress/CompressPlan.kt` and `core/compress/JpegPdfWriter.kt`.

use std::io::Write;

use gulp_foundation::{safe_names, FileKind, GulpError};
use serde::{Deserialize, Serialize};

use crate::formats::FfmpegArgs;

/// How hard Gulp squeezes files.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Level {
    Light,
    Balanced,
    Strong,
}

impl Level {
    /// All compression levels from lightest to strongest.
    pub const ALL: &'static [Self] = &[Self::Light, Self::Balanced, Self::Strong];

    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Light => "Léger",
            Self::Balanced => "Équilibré",
            Self::Strong => "Maxi",
        }
    }

    /// Short description shown under the label.
    pub const fn detail(self) -> &'static str {
        match self {
            Self::Light => "Presque pareil",
            Self::Balanced => "Bon compromis",
            Self::Strong => "Le plus petit",
        }
    }
}

/// Target size cap (decimal units matching the UI).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SizeGoal {
    Discord,
    WhatsApp,
    Email,
}

impl SizeGoal {
    /// Display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Discord => "Discord",
            Self::WhatsApp => "WhatsApp",
            Self::Email => "Email",
        }
    }

    /// Target cap in decimal bytes.
    pub const fn bytes(self) -> i64 {
        match self {
            Self::Discord => 10_000_000,
            Self::WhatsApp => 16_000_000,
            Self::Email => 25_000_000,
        }
    }
}

/// What Gulp can compress directly. [`Media::Other`] files can only go into a ZIP.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Media {
    Image,
    Video,
    Audio,
    Pdf,
    Other,
}

impl Media {
    /// Photos the phone decodes and Gulp re-encodes.
    pub const IMAGE_EXT: &'static [&'static str] = &[
        "jpg", "jpeg", "jpe", "png", "webp", "heic", "heif", "bmp", "tif", "tiff", "avif",
    ];

    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Image => "Photo",
            Self::Video => "Vidéo",
            Self::Audio => "Son",
            Self::Pdf => "PDF",
            Self::Other => "Fichier",
        }
    }

    /// Classifies a detected [`FileKind`] and filename. GIFs stay [`Media::Other`]
    /// because bitmap decoding keeps only the first frame.
    pub fn of(kind: FileKind, name: &str) -> Self {
        match kind {
            FileKind::Image => {
                let ext = safe_names::extension_of(name);
                if Self::IMAGE_EXT.contains(&ext.as_str()) {
                    Self::Image
                } else {
                    Self::Other
                }
            }
            FileKind::Video => Self::Video,
            FileKind::Audio => Self::Audio,
            FileKind::Pdf => Self::Pdf,
            _ => Self::Other,
        }
    }
}

/// One file alone, or several: each made lighter, or all packed in one ZIP.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Mode {
    Each,
    Zip,
}

/// Probed media attributes (all optional).
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize, Deserialize)]
pub struct MediaInfo {
    pub duration_sec: Option<f64>,
    pub width: Option<i32>,
    pub height: Option<i32>,
    pub pages: Option<i32>,
}

/// User settings for the Compresseur tool.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct CompressSettings {
    pub level: Level,
    /// Size goal (single file only); `None` means `level` decides.
    pub goal: Option<SizeGoal>,
    /// Downscale videos above 1080p (or 720p at [`Level::Strong`]).
    pub downscale: bool,
    /// In ZIP mode, compress media files before archiving.
    pub shrink_before_zip: bool,
}

impl Default for CompressSettings {
    fn default() -> Self {
        Self {
            level: Level::Balanced,
            goal: None,
            downscale: true,
            shrink_before_zip: true,
        }
    }
}

/// Re-encode settings for a photo.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImagePlan {
    pub max_side: i32,
    pub quality: i32,
}

/// Rasterization settings for rebuilding a PDF.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct PdfPlan {
    pub dpi: i32,
    pub quality: i32,
}

/// Video re-encode settings: either `crf` (quality mode) or `video_kbps` (size goal mode).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct VideoPlan {
    pub crf: Option<i32>,
    pub video_kbps: Option<i32>,
    pub max_height: Option<i32>,
    pub audio_kbps: i32,
}

/// Audio re-encode settings.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AudioPlan {
    pub kbps: i32,
    pub ext: String,
}

/// Input entry for [`CompressPlan::estimate_zip`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ZipEstimateItem {
    pub media: Media,
    pub name: String,
    pub size: Option<i64>,
    pub info: MediaInfo,
}

const PACKED_EXT: &[&str] = &[
    "jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "avif", "mp4", "m4v", "mov", "mkv",
    "webm", "avi", "3gp", "mp3", "m4a", "aac", "ogg", "opus", "flac", "zip", "7z", "rar", "gz",
    "xz", "bz2", "apk", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "pdf",
];

fn round_to_i64(value: f64) -> i64 {
    (value + 0.5).floor() as i64
}

/// Compression planner, size estimator, and FFmpeg argument builders.
pub struct CompressPlan;

impl CompressPlan {
    /// Maximum number of files compressed at once.
    pub const MAX_FILES: usize = 50;

    /// Maximum combined input size (2 GiB).
    pub const MAX_TOTAL_BYTES: i64 = 2 * 1024 * 1024 * 1024;

    /// Maximum pages rebuilt in a PDF.
    pub const MAX_PDF_PAGES: usize = 300;

    /// Target margin under a [`SizeGoal`] to absorb encoder/container overhead.
    pub const GOAL_MARGIN: f64 = 0.92;

    /// Below this ratio Gulp keeps the original because the output isn't meaningfully smaller.
    pub const MIN_GAIN: f64 = 0.98;

    /// Lowest video bitrate worth producing (kbit/s).
    pub const MIN_VIDEO_KBPS: i32 = 120;

    /// Lowest audio bitrate worth producing (kbit/s).
    pub const MIN_AUDIO_KBPS: i32 = 24;

    /// PDF settings tried in turn to hit a size goal, from highest quality to lightest.
    pub const PDF_LADDER: &'static [PdfPlan] = &[
        PdfPlan {
            dpi: 150,
            quality: 75,
        },
        PdfPlan {
            dpi: 110,
            quality: 62,
        },
        PdfPlan {
            dpi: 85,
            quality: 50,
        },
        PdfPlan {
            dpi: 72,
            quality: 38,
        },
        PdfPlan {
            dpi: 60,
            quality: 30,
        },
    ];

    /// Photo target settings for `level`.
    pub const fn image(level: Level) -> ImagePlan {
        match level {
            Level::Light => ImagePlan {
                max_side: 4096,
                quality: 85,
            },
            Level::Balanced => ImagePlan {
                max_side: 2560,
                quality: 74,
            },
            Level::Strong => ImagePlan {
                max_side: 1600,
                quality: 58,
            },
        }
    }

    /// PDF target settings for `level`.
    pub const fn pdf(level: Level) -> PdfPlan {
        match level {
            Level::Light => PdfPlan {
                dpi: 150,
                quality: 80,
            },
            Level::Balanced => PdfPlan {
                dpi: 110,
                quality: 66,
            },
            Level::Strong => PdfPlan {
                dpi: 80,
                quality: 50,
            },
        }
    }

    /// Video encoding plan from probed `info` and user `settings`.
    pub fn video(info: MediaInfo, settings: CompressSettings) -> VideoPlan {
        let short = Self::short_side(info);
        if let (Some(goal), Some(duration)) = (settings.goal, info.duration_sec) {
            if duration > 0.0 {
                let total_kbps = Self::kbps(goal.bytes(), duration);
                let audio = ((total_kbps as f64 * 0.12) as i32).clamp(32, 96);
                let video = Self::MIN_VIDEO_KBPS.max(total_kbps - audio);
                let height = if video >= 2500 {
                    1080
                } else if video >= 1000 {
                    720
                } else if video >= 450 {
                    480
                } else {
                    360
                };
                return VideoPlan {
                    crf: None,
                    video_kbps: Some(video),
                    max_height: Self::cap_height(short, height),
                    audio_kbps: audio,
                };
            }
        }
        let (crf, audio, cap) = match settings.level {
            Level::Light => (24, 128, 1080),
            Level::Balanced => (28, 96, 1080),
            Level::Strong => (32, 64, 720),
        };
        VideoPlan {
            crf: Some(crf),
            video_kbps: None,
            max_height: if settings.downscale {
                Self::cap_height(short, cap)
            } else {
                None
            },
            audio_kbps: audio,
        }
    }

    /// Audio encoding plan from probed `info`, source filename `name`, and `settings`.
    pub fn audio(info: MediaInfo, name: &str, settings: CompressSettings) -> AudioPlan {
        let ext = if safe_names::extension_of(name) == "mp3" {
            "mp3"
        } else {
            "m4a"
        };
        let kbps = match (settings.goal, info.duration_sec) {
            (Some(goal), Some(duration)) if duration > 0.0 => {
                Self::kbps(goal.bytes(), duration).clamp(Self::MIN_AUDIO_KBPS, 192)
            }
            _ => match settings.level {
                Level::Light => 160,
                Level::Balanced => 112,
                Level::Strong => 64,
            },
        };
        AudioPlan {
            kbps,
            ext: ext.to_string(),
        }
    }

    /// Whether `goal` can be reached for a media file of `duration_sec` (`None`: Gulp tries anyway).
    pub fn goal_reachable(media: Media, duration_sec: Option<f64>, goal: SizeGoal) -> bool {
        let Some(d) = duration_sec else {
            return true;
        };
        if d <= 0.0 {
            return true;
        }
        let floor = match media {
            Media::Video => Self::MIN_VIDEO_KBPS + 32,
            Media::Audio => Self::MIN_AUDIO_KBPS,
            _ => return true,
        };
        Self::kbps(goal.bytes(), d) >= floor
    }

    /// Longest media duration in seconds that fits in `goal`.
    pub fn max_seconds(media: Media, goal: SizeGoal) -> i32 {
        let floor = if media == Media::Video {
            Self::MIN_VIDEO_KBPS + 32
        } else {
            Self::MIN_AUDIO_KBPS
        };
        (goal.bytes() as f64 * Self::GOAL_MARGIN * 8.0 / 1000.0 / floor as f64) as i32
    }

    /// Expected compressed size in bytes, or `None` when unknown. Never exceeds `size`.
    pub fn estimate(
        media: Media,
        size: Option<i64>,
        info: MediaInfo,
        name: &str,
        settings: CompressSettings,
    ) -> Option<i64> {
        let goal = settings.goal;
        let guess = match media {
            Media::Video => {
                let plan = Self::video(info, settings);
                match info.duration_sec {
                    None => {
                        size.map(|s| round_to_i64(s as f64 * Self::level_ratio(settings.level)))
                    }
                    Some(d) => {
                        if let Some(v_kbps) = plan.video_kbps {
                            Some(round_to_i64(
                                (v_kbps + plan.audio_kbps) as f64 * 1000.0 / 8.0 * d,
                            ))
                        } else {
                            let h = plan
                                .max_height
                                .or_else(|| Self::short_side(info))
                                .unwrap_or(1080);
                            let total =
                                Self::crf_kbps(plan.crf.unwrap_or(28), h) + plan.audio_kbps as f64;
                            Some(round_to_i64(total * 1000.0 / 8.0 * d))
                        }
                    }
                }
            }
            Media::Audio => match info.duration_sec {
                Some(d) => {
                    let plan = Self::audio(info, name, settings);
                    Some(round_to_i64(plan.kbps as f64 * 1000.0 / 8.0 * d))
                }
                None => size.map(|s| round_to_i64(s as f64 * Self::level_ratio(settings.level))),
            },
            Media::Image => match (info.width, info.height) {
                (Some(w), Some(h)) if w > 0 && h > 0 => {
                    let plan = Self::image(settings.level);
                    let scale = (plan.max_side as f64 / w.max(h) as f64).min(1.0);
                    let pixels = (w as f64 * scale) * (h as f64 * scale);
                    Some(round_to_i64(pixels * Self::bytes_per_pixel(plan.quality)))
                }
                _ => size.map(|s| round_to_i64(s as f64 * Self::level_ratio(settings.level))),
            },
            Media::Pdf => info.pages.map(|pages| {
                let plan = Self::pdf(settings.level);
                let pixels = (8.27 * plan.dpi as f64) * (11.69 * plan.dpi as f64);
                round_to_i64(
                    pages as f64 * (pixels * Self::bytes_per_pixel(plan.quality) * 0.8 + 600.0),
                )
            }),
            Media::Other => size,
        };
        let aimed = match goal {
            Some(g) if media != Media::Other => {
                let cap = round_to_i64(g.bytes() as f64 * Self::GOAL_MARGIN);
                Some(guess.unwrap_or(g.bytes()).min(cap))
            }
            _ => guess,
        };
        match (aimed, size) {
            (None, _) => None,
            (Some(a), None) => Some(a),
            (Some(a), Some(s)) => Some(a.min(s)),
        }
    }

    /// Expected ZIP size for `items`, optionally compressing media files first.
    pub fn estimate_zip(items: &[ZipEstimateItem], settings: CompressSettings) -> Option<i64> {
        let mut total = 22i64;
        let inner_settings = CompressSettings {
            goal: None,
            ..settings
        };
        for item in items {
            let size = item.size?;
            let inner = if settings.shrink_before_zip && item.media != Media::Other {
                Self::estimate(
                    item.media,
                    Some(size),
                    item.info,
                    &item.name,
                    inner_settings,
                )
                .unwrap_or(size)
            } else {
                size
            };
            let deflated = if Self::already_compressed(&item.name) || item.media != Media::Other {
                inner
            } else {
                round_to_i64(inner as f64 * 0.35)
            };
            total += deflated + 76 + 2 * item.name.chars().count() as i64;
        }
        Some(total)
    }

    /// Formats already compressed: stored as-is in a ZIP.
    pub fn already_compressed(name: &str) -> bool {
        let ext = safe_names::extension_of(name);
        PACKED_EXT.contains(&ext.as_str())
    }

    /// Name of the compressed file: `"Vacances.mov"` -> `"Vacances (compressé).mp4"`.
    pub fn output_name(input_name: &str, ext: &str) -> String {
        let raw_base = safe_names::base_of(input_name);
        let base = if raw_base.trim().is_empty() {
            "fichier"
        } else {
            raw_base
        };
        safe_names::with_extension(&format!("{base} (compressé).x"), ext)
    }

    /// Extension of the compressed output.
    pub fn output_ext(media: Media, name: &str, has_alpha: bool) -> String {
        match media {
            Media::Image => if has_alpha { "webp" } else { "jpg" }.to_string(),
            Media::Video => "mp4".to_string(),
            Media::Audio => if safe_names::extension_of(name) == "mp3" {
                "mp3"
            } else {
                "m4a"
            }
            .to_string(),
            Media::Pdf => "pdf".to_string(),
            Media::Other => {
                let ext = safe_names::extension_of(name);
                if ext.is_empty() {
                    "bin".to_string()
                } else {
                    ext
                }
            }
        }
    }

    /// FFmpeg arguments for compressing a video; paths must be absolute and inside `root`.
    pub fn video_args(
        root: &str,
        input: &str,
        output: &str,
        plan: VideoPlan,
    ) -> Result<Vec<String>, GulpError> {
        Self::require_paths(root, input, output)?;
        let rate: Vec<String> = match plan.video_kbps {
            Some(kbps) => vec![
                "-b:v".into(),
                format!("{kbps}k"),
                "-maxrate".into(),
                format!("{}k", kbps * 13 / 10),
                "-bufsize".into(),
                format!("{}k", kbps * 2),
            ],
            None => vec!["-crf".into(), plan.crf.unwrap_or(28).to_string()],
        };
        let mut args = FfmpegArgs::prefix(input);
        args.extend([
            "-map".into(),
            "0:v:0".into(),
            "-map".into(),
            "0:a:0?".into(),
            "-vf".into(),
            Self::scale(plan.max_height),
            "-c:v".into(),
            "libx264".into(),
            "-preset".into(),
            "veryfast".into(),
        ]);
        args.extend(rate);
        args.extend([
            "-pix_fmt".into(),
            "yuv420p".into(),
            "-c:a".into(),
            "aac".into(),
            "-b:a".into(),
            format!("{}k", plan.audio_kbps),
            "-ac".into(),
            "2".into(),
            "-movflags".into(),
            "+faststart".into(),
            "-map_metadata".into(),
            "-1".into(),
            output.to_string(),
        ]);
        Ok(args)
    }

    /// FFmpeg arguments for compressing audio (MP3 stays MP3, else AAC in M4A).
    pub fn audio_args(
        root: &str,
        input: &str,
        output: &str,
        plan: &AudioPlan,
    ) -> Result<Vec<String>, GulpError> {
        Self::require_paths(root, input, output)?;
        let mut args = FfmpegArgs::prefix(input);
        args.extend(["-map".into(), "0:a:0".into(), "-vn".into()]);
        if plan.ext == "mp3" {
            args.extend(["-c:a".into(), "libmp3lame".into()]);
        } else {
            args.extend([
                "-c:a".into(),
                "aac".into(),
                "-movflags".into(),
                "+faststart".into(),
            ]);
        }
        args.extend(["-b:a".into(), format!("{}k", plan.kbps), output.to_string()]);
        Ok(args)
    }

    /// Short side capped to `height` (portrait videos too), never upscaled; both sides even.
    pub fn scale(height: Option<i32>) -> String {
        match height {
            None => "scale=trunc(iw/2)*2:trunc(ih/2)*2".to_string(),
            Some(h) => format!(
                "scale='if(gt(iw,ih),-2,trunc(min({h},iw)/2)*2)':'if(gt(iw,ih),trunc(min({h},ih)/2)*2,-2)'"
            ),
        }
    }

    fn require_paths(root: &str, input: &str, output: &str) -> Result<(), GulpError> {
        if !(FfmpegArgs::is_inside(root, input) && FfmpegArgs::is_inside(root, output)) {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if input == output {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        Ok(())
    }

    fn kbps(bytes: i64, seconds: f64) -> i32 {
        (bytes as f64 * Self::GOAL_MARGIN * 8.0 / 1000.0 / seconds) as i32
    }

    fn short_side(info: MediaInfo) -> Option<i32> {
        let w = info.width?;
        let h = info.height?;
        let s = w.min(h);
        (s > 0).then_some(s)
    }

    fn cap_height(short: Option<i32>, cap: i32) -> Option<i32> {
        match short {
            Some(s) if s <= cap => None,
            _ => Some(cap),
        }
    }

    fn crf_kbps(crf: i32, short: i32) -> f64 {
        let at_1080 = if crf <= 24 {
            5200.0
        } else if crf <= 28 {
            2800.0
        } else {
            1500.0
        };
        let ratio = short as f64 / 1080.0;
        at_1080 * ratio * ratio
    }

    fn bytes_per_pixel(quality: i32) -> f64 {
        if quality >= 85 {
            0.30
        } else if quality >= 74 {
            0.19
        } else if quality >= 60 {
            0.13
        } else {
            0.09
        }
    }

    fn level_ratio(level: Level) -> f64 {
        match level {
            Level::Light => 0.7,
            Level::Balanced => 0.4,
            Level::Strong => 0.2,
        }
    }
}

/// Streaming PDF-1.4 writer embedding one JPEG (`DCTDecode`) image per page.
///
/// Writes exact 15-byte binary header `b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n"` and
/// exact 20-byte `xref` entries (`"{offset:010} 00000 n \n"`).
pub struct JpegPdfWriter<W: Write> {
    writer: W,
    count: u64,
    offsets: Vec<u64>,
    page_ids: Vec<usize>,
    finished: bool,
}

impl<W: Write> JpegPdfWriter<W> {
    /// Exact 15-byte PDF-1.4 header with binary comment line.
    pub const HEADER: &'static [u8; 15] = b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n";

    /// Starts a new streaming PDF writer and emits the 15-byte PDF-1.4 header.
    pub fn new(mut writer: W) -> Result<Self, GulpError> {
        writer.write_all(Self::HEADER)?;
        Ok(Self {
            writer,
            count: Self::HEADER.len() as u64,
            // Reserve object IDs 1 (Catalog) and 2 (Pages), written on `finish`.
            offsets: vec![0, 0],
            page_ids: Vec::new(),
            finished: false,
        })
    }

    /// Number of pages added so far.
    pub fn page_count(&self) -> usize {
        self.page_ids.len()
    }

    /// Adds a page filled completely by `jpeg`.
    pub fn add_page(
        &mut self,
        jpeg: &[u8],
        pixel_width: i32,
        pixel_height: i32,
        width_pt: f32,
        height_pt: f32,
    ) -> Result<(), GulpError> {
        self.add_page_in_box(
            jpeg,
            pixel_width,
            pixel_height,
            width_pt,
            height_pt,
            0.0,
            0.0,
            width_pt,
            height_pt,
        )
    }

    /// Adds a page of `width_pt` × `height_pt` points with `jpeg` placed at `(x, y)`
    /// (PDF points from the bottom-left corner) at size `draw_width` × `draw_height`.
    #[allow(clippy::too_many_arguments)]
    pub fn add_page_in_box(
        &mut self,
        jpeg: &[u8],
        pixel_width: i32,
        pixel_height: i32,
        width_pt: f32,
        height_pt: f32,
        x: f32,
        y: f32,
        draw_width: f32,
        draw_height: f32,
    ) -> Result<(), GulpError> {
        if self.finished {
            return Err(GulpError::InvalidInput("PDF déjà finalisé".into()));
        }
        if pixel_width <= 0
            || pixel_height <= 0
            || width_pt <= 0.0
            || height_pt <= 0.0
            || draw_width <= 0.0
            || draw_height <= 0.0
        {
            return Err(GulpError::InvalidInput(
                "Dimensions de page invalides".into(),
            ));
        }

        let image_id = self.begin_object()?;
        let img_header = format!(
            "<< /Type /XObject /Subtype /Image /Width {pixel_width} /Height {pixel_height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length {} >>\nstream\n",
            jpeg.len()
        );
        self.write_bytes(img_header.as_bytes())?;
        self.write_bytes(jpeg)?;
        self.write_bytes(b"\nendstream\nendobj\n")?;

        let w = Self::fmt_num(width_pt);
        let h = Self::fmt_num(height_pt);
        let content = format!(
            "q {} 0 0 {} {} {} cm /Im0 Do Q",
            Self::fmt_num(draw_width),
            Self::fmt_num(draw_height),
            Self::fmt_num(x),
            Self::fmt_num(y)
        );
        let contents_id = self.begin_object()?;
        let content_header = format!("<< /Length {} >>\nstream\n", content.len());
        self.write_bytes(content_header.as_bytes())?;
        self.write_bytes(content.as_bytes())?;
        self.write_bytes(b"\nendstream\nendobj\n")?;

        let page_id = self.begin_object()?;
        let page_dict = format!(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {w} {h}] /Resources << /XObject << /Im0 {image_id} 0 R >> >> /Contents {contents_id} 0 R >>\nendobj\n"
        );
        self.write_bytes(page_dict.as_bytes())?;
        self.page_ids.push(page_id);
        Ok(())
    }

    /// Writes the page tree (obj 2), catalog (obj 1), cross-reference table, and trailer.
    /// Fails if no pages were added.
    pub fn finish(&mut self) -> Result<(), GulpError> {
        if self.finished {
            return Ok(());
        }
        if self.page_ids.is_empty() {
            return Err(GulpError::InvalidInput("Un PDF a au moins une page".into()));
        }
        self.finished = true;

        let kids = self
            .page_ids
            .iter()
            .map(|id| format!("{id} 0 R"))
            .collect::<Vec<_>>()
            .join(" ");
        self.offsets[1] = self.count;
        let pages_obj = format!(
            "2 0 obj\n<< /Type /Pages /Kids [{kids}] /Count {} >>\nendobj\n",
            self.page_ids.len()
        );
        self.write_bytes(pages_obj.as_bytes())?;

        self.offsets[0] = self.count;
        self.write_bytes(b"1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")?;

        let xref_offset = self.count;
        let size = self.offsets.len() + 1;
        let mut table = String::with_capacity(64 + size * 20);
        table.push_str(&format!("xref\n0 {size}\n0000000000 65535 f \n"));
        for &off in &self.offsets {
            table.push_str(&format!("{off:010} 00000 n \n"));
        }
        table.push_str(&format!(
            "trailer\n<< /Size {size} /Root 1 0 R >>\nstartxref\n{xref_offset}\n%%EOF\n"
        ));
        self.write_bytes(table.as_bytes())?;
        self.writer.flush()?;
        Ok(())
    }

    /// Consumes the writer, returning the underlying sink.
    pub fn into_inner(self) -> W {
        self.writer
    }

    fn begin_object(&mut self) -> Result<usize, GulpError> {
        self.offsets.push(self.count);
        let id = self.offsets.len();
        self.write_bytes(format!("{id} 0 obj\n").as_bytes())?;
        Ok(id)
    }

    fn write_bytes(&mut self, data: &[u8]) -> Result<(), GulpError> {
        self.writer.write_all(data)?;
        self.count += data.len() as u64;
        Ok(())
    }

    fn fmt_num(value: f32) -> String {
        let normalized = if value == 0.0 { 0.0 } else { value };
        format!("{normalized:.2}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/user/0/app/cache/gulp-work";

    fn input() -> String {
        format!("{ROOT}/abc/input.mp4")
    }

    fn output() -> String {
        format!("{ROOT}/abc/output.mp4")
    }

    // ---- CompressPlanTest ----

    #[test]
    fn media_of_files() {
        assert_eq!(Media::Image, Media::of(FileKind::Image, "photo.HEIC"));
        assert_eq!(Media::Other, Media::of(FileKind::Image, "anim.gif"));
        assert_eq!(Media::Video, Media::of(FileKind::Video, "film.mkv"));
        assert_eq!(Media::Pdf, Media::of(FileKind::Pdf, "devis.pdf"));
        assert_eq!(Media::Other, Media::of(FileKind::Zip, "contrat.docx"));
    }

    #[test]
    fn output_names_keep_the_base() {
        assert_eq!(
            "Vacances (compressé).mp4",
            CompressPlan::output_name("Vacances.mov", "mp4")
        );
        assert_eq!(
            "v1.2 (compressé).jpg",
            CompressPlan::output_name("v1.2.png", "jpg")
        );
        assert!(
            CompressPlan::output_name(&format!("{}.jpg", "a".repeat(300)), "jpg")
                .chars()
                .count()
                <= 120
        );
        assert_eq!(
            "webp",
            CompressPlan::output_ext(Media::Image, "logo.png", true)
        );
        assert_eq!(
            "jpg",
            CompressPlan::output_ext(Media::Image, "logo.png", false)
        );
        assert_eq!(
            "mp3",
            CompressPlan::output_ext(Media::Audio, "chanson.MP3", false)
        );
        assert_eq!(
            "m4a",
            CompressPlan::output_ext(Media::Audio, "voix.wav", false)
        );
    }

    #[test]
    fn levels_get_smaller() {
        let light = CompressPlan::image(Level::Light);
        let strong = CompressPlan::image(Level::Strong);
        assert!(strong.max_side < light.max_side && strong.quality < light.quality);

        let info = MediaInfo {
            duration_sec: Some(192.0),
            width: Some(3840),
            height: Some(2160),
            pages: None,
        };
        let v = CompressSettings {
            level: Level::Balanced,
            ..Default::default()
        };
        assert_eq!(Some(1080), CompressPlan::video(info, v).max_height);
        assert_eq!(
            None,
            CompressPlan::video(
                info,
                CompressSettings {
                    downscale: false,
                    ..v
                }
            )
            .max_height
        );
        assert_eq!(
            Some(720),
            CompressPlan::video(
                info,
                CompressSettings {
                    level: Level::Strong,
                    ..v
                }
            )
            .max_height
        );
        // A 720p video is never scaled up to 1080p.
        assert_eq!(
            None,
            CompressPlan::video(
                MediaInfo {
                    width: Some(1280),
                    height: Some(720),
                    ..info
                },
                v
            )
            .max_height
        );
    }

    #[test]
    fn size_goal_sets_the_bitrate() {
        let info = MediaInfo {
            duration_sec: Some(60.0),
            width: Some(1920),
            height: Some(1080),
            pages: None,
        };
        let plan = CompressPlan::video(
            info,
            CompressSettings {
                goal: Some(SizeGoal::Email),
                ..Default::default()
            },
        );
        assert_eq!(None, plan.crf);
        let kbps = plan.video_kbps.unwrap() + plan.audio_kbps;
        assert!((3000..=3100).contains(&kbps));
        assert_eq!(1080, plan.max_height.unwrap_or(1080));
        let expected = (kbps as f64 * 1000.0 / 8.0 * 60.0) as i64;
        assert!(expected <= SizeGoal::Email.bytes());

        let tiny = CompressPlan::video(
            MediaInfo {
                duration_sec: Some(300.0),
                ..info
            },
            CompressSettings {
                goal: Some(SizeGoal::Discord),
                ..Default::default()
            },
        );
        assert!(tiny.max_height.unwrap() <= 480);
    }

    #[test]
    fn unreachable_goals() {
        assert!(CompressPlan::goal_reachable(
            Media::Video,
            Some(60.0),
            SizeGoal::Discord
        ));
        assert!(!CompressPlan::goal_reachable(
            Media::Video,
            Some(3600.0),
            SizeGoal::Discord
        ));
        assert!(CompressPlan::goal_reachable(
            Media::Video,
            None,
            SizeGoal::Discord
        ));
        assert!(CompressPlan::goal_reachable(
            Media::Image,
            Some(3600.0),
            SizeGoal::Discord
        ));
        let max = CompressPlan::max_seconds(Media::Video, SizeGoal::Discord);
        assert!(CompressPlan::goal_reachable(
            Media::Video,
            Some(max as f64),
            SizeGoal::Discord
        ));
        assert!(!CompressPlan::goal_reachable(
            Media::Video,
            Some(max as f64 + 30.0),
            SizeGoal::Discord
        ));
    }

    #[test]
    fn estimates_never_exceed_the_original() {
        let defaults = CompressSettings::default();
        let photo = CompressPlan::estimate(
            Media::Image,
            Some(4_000_000),
            MediaInfo {
                width: Some(4000),
                height: Some(3000),
                ..Default::default()
            },
            "a.jpg",
            defaults,
        )
        .unwrap();
        assert!((300_000..=4_000_000).contains(&photo));

        let small = CompressPlan::estimate(
            Media::Image,
            Some(50_000),
            MediaInfo {
                width: Some(4000),
                height: Some(3000),
                ..Default::default()
            },
            "a.jpg",
            defaults,
        );
        assert_eq!(Some(50_000), small);

        let video = CompressPlan::estimate(
            Media::Video,
            Some(1_200_000_000),
            MediaInfo {
                duration_sec: Some(192.0),
                width: Some(3840),
                height: Some(2160),
                pages: None,
            },
            "v.mp4",
            defaults,
        )
        .unwrap();
        assert!(video < 1_200_000_000 / 4);

        let goal = CompressPlan::estimate(
            Media::Video,
            Some(1_200_000_000),
            MediaInfo {
                duration_sec: Some(60.0),
                width: Some(1920),
                height: Some(1080),
                pages: None,
            },
            "v.mp4",
            CompressSettings {
                goal: Some(SizeGoal::Email),
                ..defaults
            },
        )
        .unwrap();
        assert!(goal <= SizeGoal::Email.bytes());

        assert_eq!(
            None,
            CompressPlan::estimate(Media::Image, None, MediaInfo::default(), "a.jpg", defaults)
        );

        let levels: Vec<i64> = Level::ALL
            .iter()
            .map(|&l| {
                CompressPlan::estimate(
                    Media::Video,
                    Some(2_000_000_000),
                    MediaInfo {
                        duration_sec: Some(600.0),
                        width: Some(1920),
                        height: Some(1080),
                        pages: None,
                    },
                    "v.mp4",
                    CompressSettings {
                        level: l,
                        ..defaults
                    },
                )
                .unwrap()
            })
            .collect();
        assert!(levels[0] > levels[1] && levels[1] > levels[2]);
    }

    #[test]
    fn zip_estimate() {
        let items = vec![
            ZipEstimateItem {
                media: Media::Other,
                name: "notes.txt".into(),
                size: Some(1_000_000),
                info: MediaInfo::default(),
            },
            ZipEstimateItem {
                media: Media::Other,
                name: "archive.zip".into(),
                size: Some(1_000_000),
                info: MediaInfo::default(),
            },
        ];
        let zip = CompressPlan::estimate_zip(&items, CompressSettings::default()).unwrap();
        assert!((1_300_000..=1_400_000).contains(&zip));

        let mut with_unknown = items;
        with_unknown.push(ZipEstimateItem {
            media: Media::Other,
            name: "x".into(),
            size: None,
            info: MediaInfo::default(),
        });
        assert_eq!(
            None,
            CompressPlan::estimate_zip(&with_unknown, CompressSettings::default())
        );
        assert!(CompressPlan::already_compressed("IMG.JPG"));
        assert!(!CompressPlan::already_compressed("notes.txt"));
    }

    #[test]
    fn video_args() {
        let inp = input();
        let out = output();
        let crf = CompressPlan::video_args(
            ROOT,
            &inp,
            &out,
            VideoPlan {
                crf: Some(28),
                video_kbps: None,
                max_height: Some(1080),
                audio_kbps: 96,
            },
        )
        .unwrap();
        assert_eq!(out, *crf.last().unwrap());
        for needle in ["-crf", "28", "libx264", "aac", "96k", "+faststart"] {
            assert!(crf.iter().any(|a| a == needle), "missing {needle}");
        }
        assert!(crf.iter().any(|a| a == "-protocol_whitelist"));
        assert!(crf.iter().any(|a| a == "-format_whitelist"));
        assert!(crf.iter().any(|a| a.contains("min(1080")));

        let rate = CompressPlan::video_args(
            ROOT,
            &inp,
            &out,
            VideoPlan {
                crf: None,
                video_kbps: Some(1000),
                max_height: None,
                audio_kbps: 64,
            },
        )
        .unwrap();
        for needle in ["-b:v", "1000k", "-maxrate", "1300k", "-bufsize", "2000k"] {
            assert!(rate.iter().any(|a| a == needle), "missing {needle}");
        }
        assert!(!rate.iter().any(|a| a == "-crf"));
    }

    #[test]
    fn audio_args() {
        let mp3 = CompressPlan::audio_args(
            ROOT,
            &format!("{ROOT}/a/input.mp3"),
            &format!("{ROOT}/a/output.mp3"),
            &AudioPlan {
                kbps: 112,
                ext: "mp3".into(),
            },
        )
        .unwrap();
        for needle in ["libmp3lame", "112k", "-vn"] {
            assert!(mp3.iter().any(|a| a == needle));
        }

        let m4a = CompressPlan::audio_args(
            ROOT,
            &format!("{ROOT}/a/input.wav"),
            &format!("{ROOT}/a/output.m4a"),
            &AudioPlan {
                kbps: 64,
                ext: "m4a".into(),
            },
        )
        .unwrap();
        for needle in ["aac", "64k"] {
            assert!(m4a.iter().any(|a| a == needle));
        }
    }

    #[test]
    fn paths_outside_the_work_dir_are_refused() {
        assert!(CompressPlan::video_args(
            ROOT,
            "/sdcard/DCIM/film.mp4",
            &output(),
            VideoPlan {
                crf: Some(28),
                video_kbps: None,
                max_height: None,
                audio_kbps: 96,
            },
        )
        .is_err());
    }

    #[test]
    fn dot_dot_is_refused() {
        assert!(CompressPlan::audio_args(
            ROOT,
            &input(),
            &format!("{ROOT}/abc/../../x.m4a"),
            &AudioPlan {
                kbps: 64,
                ext: "m4a".into(),
            },
        )
        .is_err());
    }

    // ---- JpegPdfWriterTest ----

    const FAKE_JPEG: &[u8] = &[0xFF, 0xD8, 1, 2, 3, 0xFF, 0xD9];

    fn write_pdf(pages: usize) -> Vec<u8> {
        let mut writer = JpegPdfWriter::new(Vec::new()).unwrap();
        for _ in 0..pages {
            writer.add_page(FAKE_JPEG, 100, 141, 595.0, 842.0).unwrap();
        }
        writer.finish().unwrap();
        writer.into_inner()
    }

    fn latin1(bytes: &[u8]) -> String {
        bytes.iter().map(|&b| b as char).collect()
    }

    #[test]
    fn pdf_structure() {
        let bytes = write_pdf(3);
        assert_eq!(&bytes[..15], JpegPdfWriter::<Vec<u8>>::HEADER);
        let text = latin1(&bytes);
        assert!(text.starts_with("%PDF-1.4\n"));
        assert!(text.ends_with("%%EOF\n"));
        assert!(text.contains("/Count 3"));
        assert_eq!(3, text.matches("/Type /Page /Parent").count());
        assert_eq!(3, text.matches("/Filter /DCTDecode /Length 7").count());
        assert!(text.contains("/MediaBox [0 0 595.00 842.00]"));
    }

    #[test]
    fn xref_offsets_point_at_their_objects() {
        let bytes = write_pdf(2);
        let text = latin1(&bytes);
        let startxref: usize = text
            .rsplit_once("startxref\n")
            .unwrap()
            .1
            .split('\n')
            .next()
            .unwrap()
            .parse()
            .unwrap();
        assert!(bytes[startxref..].starts_with(b"xref\n"));
        let tail = latin1(&bytes[startxref..]);
        let lines: Vec<&str> = tail.lines().collect();
        let count: usize = lines[1].split(' ').nth(1).unwrap().parse().unwrap();
        // 1 catalog + 1 page tree + 3 objects per page + free entry 0.
        assert_eq!(1 + 2 + 3 * 2, count);
        for id in 1..count {
            let offset: usize = lines[2 + id][0..10].parse().unwrap();
            let prefix = format!("{id} 0 obj\n");
            assert!(
                bytes[offset..].starts_with(prefix.as_bytes()),
                "object {id} at offset {offset}"
            );
            // Exact 20-byte xref entry including '\n'.
            assert_eq!(20, lines[2 + id].len() + 1);
        }
    }

    #[test]
    fn picture_can_sit_inside_a_larger_page() {
        let mut writer = JpegPdfWriter::new(Vec::new()).unwrap();
        writer
            .add_page_in_box(FAKE_JPEG, 100, 100, 595.0, 842.0, 0.0, 123.5, 595.0, 595.0)
            .unwrap();
        writer.finish().unwrap();
        let text = latin1(&writer.into_inner());
        assert!(text.contains("/MediaBox [0 0 595.00 842.00]"));
        assert!(text.contains("q 595.00 0 0 595.00 0.00 123.50 cm /Im0 Do Q"));
    }

    #[test]
    fn empty_pdf_is_refused() {
        let mut writer = JpegPdfWriter::new(Vec::new()).unwrap();
        assert!(writer.finish().is_err());
    }
}
