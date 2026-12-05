//! Media conversion format catalog, FFmpeg input vetting, FFmpeg command builder,
//! progress/duration parsing, and user-facing French error classification.
//!
//! Mirrors `core/convert/Formats.kt` and `core/convert/FfmpegOutput.kt`.

use std::sync::OnceLock;

use gulp_foundation::{file_kind, safe_names, FileKind, GulpError};
use regex::Regex;
use serde::{Deserialize, Serialize};

/// What the user gave the converter, as far as conversions go.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Category {
    Video,
    Audio,
    Image,
    Pdf,
    Markdown,
    Csv,
    Json,
}

impl Category {
    /// All categories in display order.
    pub const ALL: &'static [Self] = &[
        Self::Video,
        Self::Audio,
        Self::Image,
        Self::Pdf,
        Self::Markdown,
        Self::Csv,
        Self::Json,
    ];

    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Video => "Vidéo",
            Self::Audio => "Son",
            Self::Image => "Photo",
            Self::Pdf => "PDF",
            Self::Markdown => "Markdown",
            Self::Csv => "CSV",
            Self::Json => "JSON",
        }
    }

    /// The category of a detected [`FileKind`], or `None` when Gulp does not convert that kind.
    pub const fn of(kind: FileKind) -> Option<Self> {
        match kind {
            FileKind::Video => Some(Self::Video),
            FileKind::Audio => Some(Self::Audio),
            FileKind::Image => Some(Self::Image),
            FileKind::Pdf => Some(Self::Pdf),
            FileKind::Markdown => Some(Self::Markdown),
            FileKind::Csv => Some(Self::Csv),
            FileKind::Json => Some(Self::Json),
            _ => None,
        }
    }
}

/// Groups of target tiles on screen.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Family {
    Video,
    Audio,
    Image,
    Document,
}

impl Family {
    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Video => "Vidéo",
            Self::Audio => "Audio",
            Self::Image => "Image",
            Self::Document => "Document",
        }
    }
}

/// An output format. [`Target::ext`] is the saved file's extension.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Target {
    Mp4,
    Mkv,
    Webm,
    Mov,
    Avi,
    Gif,
    Mp3,
    M4a,
    Opus,
    Ogg,
    Flac,
    Wav,
    Jpg,
    Png,
    Webp,
    Bmp,
    Tiff,
    Pdf,
    Html,
    Json,
    Csv,
}

impl Target {
    /// Lowercase file extension without leading dot.
    pub const fn ext(self) -> &'static str {
        match self {
            Self::Mp4 => "mp4",
            Self::Mkv => "mkv",
            Self::Webm => "webm",
            Self::Mov => "mov",
            Self::Avi => "avi",
            Self::Gif => "gif",
            Self::Mp3 => "mp3",
            Self::M4a => "m4a",
            Self::Opus => "opus",
            Self::Ogg => "ogg",
            Self::Flac => "flac",
            Self::Wav => "wav",
            Self::Jpg => "jpg",
            Self::Png => "png",
            Self::Webp => "webp",
            Self::Bmp => "bmp",
            Self::Tiff => "tiff",
            Self::Pdf => "pdf",
            Self::Html => "html",
            Self::Json => "json",
            Self::Csv => "csv",
        }
    }

    /// Display label on target tiles.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Mp4 => "MP4",
            Self::Mkv => "MKV",
            Self::Webm => "WebM",
            Self::Mov => "MOV",
            Self::Avi => "AVI",
            Self::Gif => "GIF",
            Self::Mp3 => "MP3",
            Self::M4a => "M4A",
            Self::Opus => "Opus",
            Self::Ogg => "OGG",
            Self::Flac => "FLAC",
            Self::Wav => "WAV",
            Self::Jpg => "JPG",
            Self::Png => "PNG",
            Self::Webp => "WebP",
            Self::Bmp => "BMP",
            Self::Tiff => "TIFF",
            Self::Pdf => "PDF",
            Self::Html => "HTML",
            Self::Json => "JSON",
            Self::Csv => "CSV",
        }
    }

    /// Tile family group.
    pub const fn family(self) -> Family {
        match self {
            Self::Mp4 | Self::Mkv | Self::Webm | Self::Mov | Self::Avi | Self::Gif => Family::Video,
            Self::Mp3 | Self::M4a | Self::Opus | Self::Ogg | Self::Flac | Self::Wav => {
                Family::Audio
            }
            Self::Jpg | Self::Png | Self::Webp | Self::Bmp | Self::Tiff => Family::Image,
            Self::Pdf | Self::Html | Self::Json | Self::Csv => Family::Document,
        }
    }

    /// Default subtitle shown under the tile.
    pub const fn detail(self) -> &'static str {
        match self {
            Self::Mp4 => "H.264 · AAC",
            Self::Mkv => "H.265 · AAC",
            Self::Webm => "VP9 · Opus",
            Self::Mov => "H.264 · AAC",
            Self::Avi => "MPEG-4 · MP3",
            Self::Gif => "Animé, muet, 30 s",
            Self::Mp3 => "Lu partout",
            Self::M4a => "AAC",
            Self::Opus => "Très léger",
            Self::Ogg => "Vorbis",
            Self::Flac => "Sans perte",
            Self::Wav => "Non compressé",
            Self::Jpg => "Photo",
            Self::Png => "Sans perte",
            Self::Webp => "Léger",
            Self::Bmp => "Non compressé",
            Self::Tiff => "Impression",
            Self::Pdf => "Page A4",
            Self::Html => "Page web",
            Self::Json => "Liste d'objets",
            Self::Csv => "Tableur",
        }
    }
}

/// How a conversion is performed.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Method {
    /// FFmpeg reads the media file and writes the target ([`FfmpegArgs`]).
    Ffmpeg,
    /// Image decoded on the phone, written with Bitmap.compress (JPG, PNG, WebP).
    Bitmap,
    /// Image decoded on the phone, saved as PNG, then FFmpeg writes BMP / TIFF.
    BitmapFfmpeg,
    /// Photos laid out on A4 pages.
    ImagesToPdf,
    /// One image per PDF page.
    PdfToImages,
    MarkdownToHtml,
    CsvToJson,
    JsonToCsv,
}

/// Video size: the short side is brought down to [`Resolution::height`] pixels (never up).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Resolution {
    Original,
    P2160,
    P1080,
    P720,
    P480,
}

impl Resolution {
    /// All resolutions in display order.
    pub const ALL: &'static [Self] = &[
        Self::Original,
        Self::P2160,
        Self::P1080,
        Self::P720,
        Self::P480,
    ];

    /// Display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Original => "Originale",
            Self::P2160 => "2160p",
            Self::P1080 => "1080p",
            Self::P720 => "720p",
            Self::P480 => "480p",
        }
    }

    /// Maximum short-side pixel count, or `None` to keep original resolution.
    pub const fn height(self) -> Option<i32> {
        match self {
            Self::Original => None,
            Self::P2160 => Some(2160),
            Self::P1080 => Some(1080),
            Self::P720 => Some(720),
            Self::P480 => Some(480),
        }
    }
}

/// Compression level; each encoder has its own scale.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Quality {
    High,
    Medium,
    Light,
}

impl Quality {
    /// All quality tiers from highest to lightest.
    pub const ALL: &'static [Self] = &[Self::High, Self::Medium, Self::Light];

    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::High => "Haute",
            Self::Medium => "Moyenne",
            Self::Light => "Légère",
        }
    }

    /// `libx264 -crf`.
    pub const fn x264_crf(self) -> i32 {
        match self {
            Self::High => 18,
            Self::Medium => 23,
            Self::Light => 28,
        }
    }

    /// `libx265 -crf`.
    pub const fn x265_crf(self) -> i32 {
        match self {
            Self::High => 22,
            Self::Medium => 26,
            Self::Light => 30,
        }
    }

    /// `libvpx-vp9 -crf` (with `-b:v 0`).
    pub const fn vp9_crf(self) -> i32 {
        match self {
            Self::High => 28,
            Self::Medium => 33,
            Self::Light => 38,
        }
    }

    /// `mpeg4` (MPEG-4 part 2) `-q:v`.
    pub const fn mpeg4_q(self) -> i32 {
        match self {
            Self::High => 3,
            Self::Medium => 5,
            Self::Light => 8,
        }
    }

    /// GIF frames per second.
    pub const fn gif_fps(self) -> i32 {
        match self {
            Self::High => 15,
            Self::Medium => 12,
            Self::Light => 10,
        }
    }

    /// GIF longest side in pixels.
    pub const fn gif_side(self) -> i32 {
        match self {
            Self::High => 640,
            Self::Medium => 480,
            Self::Light => 360,
        }
    }

    /// JPG / WebP quality (`0..=100`).
    pub const fn image_quality(self) -> i32 {
        match self {
            Self::High => 92,
            Self::Medium => 82,
            Self::Light => 68,
        }
    }
}

/// Bitrate of the lossy audio codecs (MP3, AAC, Opus, Vorbis), alone or in a video.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum AudioBitrate {
    K320,
    K192,
    K128,
}

impl AudioBitrate {
    /// All bitrates from highest to lowest.
    pub const ALL: &'static [Self] = &[Self::K320, Self::K192, Self::K128];

    /// Bitrate in kbit/s.
    pub const fn kbps(self) -> i32 {
        match self {
            Self::K320 => 320,
            Self::K192 => 192,
            Self::K128 => 128,
        }
    }

    /// Display label (`"192 kbps"`).
    pub fn label(self) -> String {
        format!("{} kbps", self.kbps())
    }
}

/// The user's conversion choices; each target only reads the ones it uses.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConvertOptions {
    pub resolution: Resolution,
    pub quality: Quality,
    pub audio_bitrate: AudioBitrate,
    /// MKV only: copy the streams as they are (fast, no quality loss, nothing re-encoded).
    pub copy_streams: bool,
}

impl Default for ConvertOptions {
    fn default() -> Self {
        Self {
            resolution: Resolution::Original,
            quality: Quality::Medium,
            audio_bitrate: AudioBitrate::K192,
            copy_streams: false,
        }
    }
}

const VIDEO_TARGETS: &[Target] = &[
    Target::Mp4,
    Target::Mkv,
    Target::Webm,
    Target::Mov,
    Target::Avi,
    Target::Gif,
];
const AUDIO_TARGETS: &[Target] = &[
    Target::Mp3,
    Target::M4a,
    Target::Opus,
    Target::Ogg,
    Target::Flac,
    Target::Wav,
];
const IMAGE_TARGETS: &[Target] = &[
    Target::Jpg,
    Target::Png,
    Target::Webp,
    Target::Bmp,
    Target::Tiff,
    Target::Pdf,
];

fn is_encoded_video(target: Target) -> bool {
    matches!(
        target,
        Target::Mp4 | Target::Mkv | Target::Webm | Target::Mov | Target::Avi
    )
}

fn is_lossy_audio(target: Target) -> bool {
    matches!(
        target,
        Target::Mp3 | Target::M4a | Target::Opus | Target::Ogg
    )
}

fn is_word_ext(ext: &str) -> bool {
    matches!(ext, "doc" | "docx" | "docm" | "odt" | "rtf" | "pages")
}

fn is_excel_ext(ext: &str) -> bool {
    matches!(ext, "xls" | "xlsx" | "xlsm" | "ods" | "numbers")
}

fn is_powerpoint_ext(ext: &str) -> bool {
    matches!(ext, "ppt" | "pptx" | "odp" | "key")
}

fn is_raw_ext(ext: &str) -> bool {
    matches!(
        ext,
        "dng"
            | "cr2"
            | "cr3"
            | "nef"
            | "nrw"
            | "arw"
            | "srf"
            | "sr2"
            | "orf"
            | "rw2"
            | "raf"
            | "srw"
            | "pef"
            | "x3f"
            | "3fr"
            | "iiq"
    )
}

fn normalize_ext(ext: &str) -> &str {
    match ext {
        "jpeg" | "jpe" => "jpg",
        "tif" => "tiff",
        "htm" => "html",
        other => other,
    }
}

/// Conversion matrix, option applicability, French refusal reasons, and output naming.
pub struct Formats;

impl Formats {
    /// Most photos at once (photos -> PDF, or several photos to one format).
    pub const MAX_IMAGES: usize = 100;

    /// Longest GIF made from a video, in seconds.
    pub const GIF_MAX_SECONDS: i32 = 30;

    /// Most photos in one PDF.
    pub const MAX_PDF_PHOTOS: usize = 24;

    /// Output formats offered for a `category`; `multiple` = several photos picked at once (PDF first).
    pub fn targets(category: Category, multiple: bool) -> Vec<Target> {
        match category {
            Category::Video => {
                let mut out = Vec::with_capacity(VIDEO_TARGETS.len() + AUDIO_TARGETS.len());
                out.extend_from_slice(VIDEO_TARGETS);
                out.extend_from_slice(AUDIO_TARGETS);
                out
            }
            Category::Audio => AUDIO_TARGETS.to_vec(),
            Category::Image => {
                if multiple {
                    let mut out = Vec::with_capacity(IMAGE_TARGETS.len());
                    out.push(Target::Pdf);
                    out.extend_from_slice(&IMAGE_TARGETS[..IMAGE_TARGETS.len() - 1]);
                    out
                } else {
                    IMAGE_TARGETS.to_vec()
                }
            }
            Category::Pdf => vec![Target::Jpg, Target::Png],
            Category::Markdown => vec![Target::Html],
            Category::Csv => vec![Target::Json],
            Category::Json => vec![Target::Csv],
        }
    }

    /// Target selected when a file arrives: PDF for several photos, else the first one
    /// that changes the format (a `.mp4` starts on MKV, a `.jpeg` on PNG).
    pub fn default_target(category: Category, input_name: &str, multiple: bool) -> Target {
        let list = Self::targets(category, multiple);
        if multiple {
            return list[0];
        }
        let raw_ext = safe_names::extension_of(input_name);
        let ext = normalize_ext(&raw_ext);
        list.iter()
            .copied()
            .find(|t| t.ext() != ext)
            .unwrap_or(list[0])
    }

    /// How `target` is produced from a `category` file.
    pub fn method(category: Category, target: Target) -> Result<Method, GulpError> {
        match category {
            Category::Video | Category::Audio => Ok(Method::Ffmpeg),
            Category::Image => match target {
                Target::Jpg | Target::Png | Target::Webp => Ok(Method::Bitmap),
                Target::Bmp | Target::Tiff => Ok(Method::BitmapFfmpeg),
                Target::Pdf => Ok(Method::ImagesToPdf),
                _ => Err(GulpError::InvalidInput(format!(
                    "{target:?} depuis une image"
                ))),
            },
            Category::Pdf => Ok(Method::PdfToImages),
            Category::Markdown => Ok(Method::MarkdownToHtml),
            Category::Csv => Ok(Method::CsvToJson),
            Category::Json => Ok(Method::JsonToCsv),
        }
    }

    /// Short line under a tile; a few depend on the source (`"Une image par page"` from a PDF).
    pub fn detail(category: Category, target: Target, multiple: bool) -> String {
        if category == Category::Pdf {
            "Une image par page".to_string()
        } else if category == Category::Image && target == Target::Pdf {
            if multiple {
                format!("{} photos au plus", Self::MAX_PDF_PHOTOS)
            } else {
                "Page A4".to_string()
            }
        } else {
            target.detail().to_string()
        }
    }

    /// Whether stream remuxing (`-c copy`) is offered for `target`.
    pub const fn allows_copy(target: Target) -> bool {
        matches!(target, Target::Mkv)
    }

    /// Whether video resolution scaling applies to `target` with `options`.
    pub fn uses_resolution(target: Target, options: ConvertOptions) -> bool {
        is_encoded_video(target) && !(options.copy_streams && Self::allows_copy(target))
    }

    /// Whether quality tier applies to `(category, target, options)`.
    pub fn uses_quality(category: Category, target: Target, options: ConvertOptions) -> bool {
        if is_encoded_video(target) {
            !(options.copy_streams && Self::allows_copy(target))
        } else if target == Target::Gif {
            true
        } else if matches!(target, Target::Jpg | Target::Webp) {
            matches!(category, Category::Image | Category::Pdf)
        } else {
            false
        }
    }

    /// Whether lossy audio bitrate applies to `(target, options)`.
    pub fn uses_audio_bitrate(target: Target, options: ConvertOptions) -> bool {
        if is_encoded_video(target) {
            !(options.copy_streams && Self::allows_copy(target))
        } else {
            is_lossy_audio(target)
        }
    }

    /// One-line summary of the options that apply (`"1080p · Qualité moyenne · 192 kbps"`),
    /// or `None` when none does.
    pub fn summary(category: Category, target: Target, options: ConvertOptions) -> Option<String> {
        let mut parts: Vec<String> = Vec::new();
        if Self::allows_copy(target) && options.copy_streams {
            parts.push("Copie rapide".to_string());
        }
        if Self::uses_resolution(target, options) {
            parts.push(options.resolution.label().to_string());
        }
        if Self::uses_quality(category, target, options) {
            parts.push(format!(
                "Qualité {}",
                options.quality.label().to_lowercase()
            ));
        }
        if Self::uses_audio_bitrate(target, options) {
            parts.push(options.audio_bitrate.label());
        }
        if parts.is_empty() {
            None
        } else {
            Some(parts.join(" · "))
        }
    }

    /// Why a file cannot be converted, in French, or `None` when it can.
    /// Office documents and RAW photos are refused by extension regardless of sniffed kind.
    pub fn refusal(kind: FileKind, name: &str) -> Option<&'static str> {
        let ext = safe_names::extension_of(name);
        if is_word_ext(&ext) {
            Some("Les documents Word ne se convertissent pas dans Gulp : il faudrait embarquer une suite bureautique entière.")
        } else if is_excel_ext(&ext) {
            Some("Les classeurs Excel ne se convertissent pas dans Gulp : il faudrait embarquer une suite bureautique entière.")
        } else if is_powerpoint_ext(&ext) {
            Some("Les présentations PowerPoint ne se convertissent pas dans Gulp : il faudrait embarquer une suite bureautique entière.")
        } else if is_raw_ext(&ext) {
            Some("Les photos RAW ne se convertissent pas dans Gulp : leur développement demande un logiciel spécialisé.")
        } else if ext == "epub" {
            Some("Les livres numériques (EPUB) ne se convertissent pas dans Gulp.")
        } else if Category::of(kind).is_some() {
            None
        } else if kind == FileKind::Zip {
            Some("Les archives ne se convertissent pas : Aperçu peut afficher ce qu'elles contiennent.")
        } else if matches!(kind, FileKind::Text | FileKind::Code) {
            Some("Ce texte n'a pas de conversion dans Gulp : Aperçu peut l'afficher.")
        } else {
            Some("Gulp ne sait pas convertir ce type de fichier.")
        }
    }

    /// Name of one page rendered from a PDF: `"<base> - page 007.jpg"`, with `base` shortened
    /// so the whole name stays within [`safe_names::MAX_LENGTH`] and the page number is never cut.
    pub fn page_name(base: &str, number: &str, ext: &str) -> String {
        let suffix = format!(" - page {number}.{ext}");
        let room = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let taken: String = base.chars().take(room).collect();
        let trimmed = taken.trim_end_matches(['.', ' ']);
        let stem = if trimmed.is_empty() { "page" } else { trimmed };
        format!("{stem}{suffix}")
    }

    /// Name of the converted file: source name with the target's extension.
    pub fn output_name(input_name: &str, target: Target) -> String {
        safe_names::with_extension(input_name, target.ext())
    }
}

/// Byte-level gatekeeping before handing any user file to FFmpeg.
///
/// Real audio and video are binary; playlists and manifests (`#EXTM3U`, `ffconcat`, SDP,
/// DASH/IMF XML, `.pls`) are refused even if padded with binary bytes.
pub struct FfmpegInput;

impl FfmpegInput {
    /// French refusal message for text files, playlists, and manifests.
    pub const TEXT_REFUSED: &'static str =
        "Ce fichier n'est pas un son ni une vidéo (texte ou liste de lecture) : Gulp ne le convertit pas.";

    const TEXT_MARKERS: &'static [&'static [u8]] = &[
        b"#EXT",
        b"ffconcat",
        b"v=0",
        b"<?xml",
        b"<MPD",
        b"<smil",
        b"[playlist]",
    ];

    /// French reason to refuse `head` (leading bytes of the work copy), or `None` when allowed.
    pub fn refusal(head: &[u8]) -> Option<&'static str> {
        if head.is_empty() {
            return Some("Ce fichier est vide.");
        }
        if let Some(sniffed) = file_kind::sniff(head) {
            if matches!(sniffed.kind, FileKind::Audio | FileKind::Video) {
                return None;
            }
        }
        if file_kind::looks_like_text(head) || Self::starts_with_marker(head) {
            return Some(Self::TEXT_REFUSED);
        }
        None
    }

    /// Extension of the fixed work name (`"input.<ext>"`): sniffed audio/video extension when known,
    /// else the user's extension only if it is a known audio/video extension, else `"bin"`.
    pub fn work_ext(head: &[u8], name: &str) -> String {
        if let Some(sniffed) = file_kind::sniff(head) {
            if matches!(sniffed.kind, FileKind::Audio | FileKind::Video) {
                return sniffed.ext;
            }
        }
        let ext = FfmpegArgs::safe_ext(&safe_names::extension_of(name));
        let kind = file_kind::from_extension(&ext);
        if matches!(kind, Some(FileKind::Audio | FileKind::Video)) {
            ext
        } else {
            "bin".to_string()
        }
    }

    fn starts_with_marker(head: &[u8]) -> bool {
        let mut start = 0usize;
        if head.len() >= 3 && head[0] == 0xEF && head[1] == 0xBB && head[2] == 0xBF {
            start = 3;
        }
        while start < head.len() && (head[start] == 0x20 || (0x09..=0x0D).contains(&head[start])) {
            start += 1;
        }
        let end = head.len().min(start + 16);
        let slice = &head[start..end];
        Self::TEXT_MARKERS.iter().any(|marker| {
            slice.len() >= marker.len() && slice[..marker.len()].eq_ignore_ascii_case(marker)
        })
    }
}

/// FFmpeg command-line builders and lexical path-jail invariants.
pub struct FfmpegArgs;

impl FfmpegArgs {
    /// Exact 27-demuxer whitelist: real audio/video containers + `image2`/`png_pipe`,
    /// excluding playlist and manifest demuxers (`hls`, `dash`, `concat`, `sdp`, `imf`, …).
    pub const FORMAT_WHITELIST: &'static str =
        "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,asf,flv,mpegts,mpeg,mpegvideo,ogg,wav,w64,mp3,aac,flac,aiff,amr,ac3,eac3,dts,image2,png_pipe";

    /// Common options before `-i`: no stdin, overwrite, quiet stats, machine-readable progress,
    /// strict protocol (`file,pipe`) and demuxer whitelists.
    pub fn prefix(input: &str) -> Vec<String> {
        vec![
            "-nostdin".into(),
            "-hide_banner".into(),
            "-y".into(),
            "-nostats".into(),
            "-progress".into(),
            "pipe:1".into(),
            "-protocol_whitelist".into(),
            "file,pipe".into(),
            "-format_whitelist".into(),
            Self::FORMAT_WHITELIST.into(),
            "-i".into(),
            input.into(),
        ]
    }

    /// Full arguments to turn `input` into `output` as `target`. Both paths must be absolute,
    /// normalized, and strictly inside `root`.
    pub fn build(
        root: &str,
        input: &str,
        output: &str,
        target: Target,
        options: ConvertOptions,
    ) -> Result<Vec<String>, GulpError> {
        if !(Self::is_inside(root, input) && Self::is_inside(root, output)) {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if input == output {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        let mut args = Self::prefix(input);
        args.extend(Self::codec(target, options)?);
        args.push(output.to_string());
        Ok(args)
    }

    /// Lexical path jail: `path` is absolute, has no `.`, `..`, or empty segments,
    /// and lies strictly under the absolute non-root directory `root`.
    pub fn is_inside(root: &str, path: &str) -> bool {
        let base = root.trim_end_matches('/');
        if !base.starts_with('/') || base.len() < 2 {
            return false;
        }
        if !path.starts_with(base) || !path.as_bytes().get(base.len()).is_some_and(|&b| b == b'/') {
            return false;
        }
        path[1..]
            .split('/')
            .all(|seg| !seg.is_empty() && seg != "." && seg != "..")
    }

    /// Safe work-file extension (`[a-z0-9]{1,8}`), else `"bin"` (blocks `%d` pattern injection).
    pub fn safe_ext(ext: &str) -> String {
        let lower = ext.to_ascii_lowercase();
        if (1..=8).contains(&lower.len())
            && lower
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit())
        {
            lower
        } else {
            "bin".to_string()
        }
    }

    /// Longest output for `target`, in seconds (FFmpeg `-t`), or `None`.
    pub const fn max_seconds(target: Target) -> Option<i32> {
        if matches!(target, Target::Gif) {
            Some(Formats::GIF_MAX_SECONDS)
        } else {
            None
        }
    }

    fn codec(target: Target, o: ConvertOptions) -> Result<Vec<String>, GulpError> {
        let kbps = format!("{}k", o.audio_bitrate.kbps());
        let first_video = ["-map", "0:v:0", "-map", "0:a:0?"];
        let audio_only = ["-map", "0:a:0"];
        let s = |v: &str| v.to_string();
        match target {
            Target::Mp4 | Target::Mov => {
                let mut out: Vec<String> = first_video.into_iter().map(s).collect();
                out.extend([
                    s("-vf"),
                    Self::scale(o.resolution),
                    s("-c:v"),
                    s("libx264"),
                    s("-preset"),
                    s("veryfast"),
                    s("-crf"),
                    o.quality.x264_crf().to_string(),
                    s("-pix_fmt"),
                    s("yuv420p"),
                    s("-c:a"),
                    s("aac"),
                    s("-b:a"),
                    kbps,
                    s("-movflags"),
                    s("+faststart"),
                ]);
                Ok(out)
            }
            Target::Mkv => {
                if o.copy_streams {
                    Ok(["-map", "0:v", "-map", "0:a?", "-c", "copy"]
                        .into_iter()
                        .map(s)
                        .collect())
                } else {
                    let mut out: Vec<String> = first_video.into_iter().map(s).collect();
                    out.extend([
                        s("-vf"),
                        Self::scale(o.resolution),
                        s("-c:v"),
                        s("libx265"),
                        s("-preset"),
                        s("veryfast"),
                        s("-crf"),
                        o.quality.x265_crf().to_string(),
                        s("-pix_fmt"),
                        s("yuv420p"),
                        s("-c:a"),
                        s("aac"),
                        s("-b:a"),
                        kbps,
                    ]);
                    Ok(out)
                }
            }
            Target::Webm => {
                let mut out: Vec<String> = first_video.into_iter().map(s).collect();
                out.extend([
                    s("-vf"),
                    Self::scale(o.resolution),
                    s("-c:v"),
                    s("libvpx-vp9"),
                    s("-crf"),
                    o.quality.vp9_crf().to_string(),
                    s("-b:v"),
                    s("0"),
                    s("-deadline"),
                    s("good"),
                    s("-cpu-used"),
                    s("5"),
                    s("-row-mt"),
                    s("1"),
                    s("-pix_fmt"),
                    s("yuv420p"),
                    s("-c:a"),
                    s("libopus"),
                    s("-b:a"),
                    kbps,
                    s("-ac"),
                    s("2"),
                ]);
                Ok(out)
            }
            Target::Avi => {
                let mut out: Vec<String> = first_video.into_iter().map(s).collect();
                out.extend([
                    s("-vf"),
                    Self::scale(o.resolution),
                    s("-c:v"),
                    s("mpeg4"),
                    s("-vtag"),
                    s("xvid"),
                    s("-q:v"),
                    o.quality.mpeg4_q().to_string(),
                    s("-pix_fmt"),
                    s("yuv420p"),
                    s("-c:a"),
                    s("libmp3lame"),
                    s("-b:a"),
                    kbps,
                    s("-ac"),
                    s("2"),
                ]);
                Ok(out)
            }
            Target::Gif => Ok(vec![
                s("-map"),
                s("0:v:0"),
                s("-an"),
                s("-t"),
                Formats::GIF_MAX_SECONDS.to_string(),
                s("-vf"),
                Self::gif_filter(o.quality),
                s("-loop"),
                s("0"),
            ]),
            Target::Mp3 => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([
                    s("-c:a"),
                    s("libmp3lame"),
                    s("-b:a"),
                    kbps,
                    s("-ac"),
                    s("2"),
                ]);
                Ok(out)
            }
            Target::M4a => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([
                    s("-c:a"),
                    s("aac"),
                    s("-b:a"),
                    kbps,
                    s("-movflags"),
                    s("+faststart"),
                ]);
                Ok(out)
            }
            Target::Opus => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([s("-c:a"), s("libopus"), s("-b:a"), kbps, s("-ac"), s("2")]);
                Ok(out)
            }
            Target::Ogg => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([s("-c:a"), s("libvorbis"), s("-b:a"), kbps]);
                Ok(out)
            }
            Target::Flac => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([s("-c:a"), s("flac")]);
                Ok(out)
            }
            Target::Wav => {
                let mut out: Vec<String> = audio_only.into_iter().map(s).collect();
                out.extend([s("-c:a"), s("pcm_s16le")]);
                Ok(out)
            }
            Target::Bmp => Ok(["-frames:v", "1", "-update", "1", "-c:v", "bmp"]
                .into_iter()
                .map(s)
                .collect()),
            Target::Tiff => Ok([
                "-frames:v",
                "1",
                "-update",
                "1",
                "-c:v",
                "tiff",
                "-compression_algo",
                "lzw",
            ]
            .into_iter()
            .map(s)
            .collect()),
            Target::Jpg
            | Target::Png
            | Target::Webp
            | Target::Pdf
            | Target::Html
            | Target::Json
            | Target::Csv => Err(GulpError::InvalidInput(format!(
                "{target:?} ne passe pas par FFmpeg"
            ))),
        }
    }

    /// Scale filter: short side brought down to the resolution's height (never up); both sides even.
    pub fn scale(resolution: Resolution) -> String {
        match resolution.height() {
            None => "scale=trunc(iw/2)*2:trunc(ih/2)*2".to_string(),
            Some(n) => format!(
                "scale='if(gt(iw,ih),-2,trunc(min({n},iw)/2)*2)':'if(gt(iw,ih),trunc(min({n},ih)/2)*2,-2)'"
            ),
        }
    }

    /// Quick GIF filter: frame-by-frame palette (`stats_mode=single`, `new=1`) so FFmpeg
    /// never buffers the whole clip in memory.
    pub fn gif_filter(quality: Quality) -> String {
        let side = quality.gif_side();
        format!(
            "fps={},scale='if(gt(iw,ih),min({side},iw),-2)':'if(gt(iw,ih),-2,min({side},ih))':flags=lanczos,split[a][b];[a]palettegen=stats_mode=single[p];[b][p]paletteuse=new=1:dither=bayer:bayer_scale=4",
            quality.gif_fps()
        )
    }
}

/// Pure arithmetic of bounded photo decodes.
pub struct ImageMath;

impl ImageMath {
    /// Power-of-two `BitmapFactory` sample size so the decoded longest side is at most `max_side`.
    pub fn sample_size(width: i32, height: i32, max_side: i32) -> i32 {
        if max_side <= 0 {
            return 1;
        }
        let longest = width.max(height);
        let mut sample = 1i32;
        while longest / sample > max_side {
            sample = sample.saturating_mul(2);
            if sample == i32::MAX {
                break;
            }
        }
        sample
    }
}

/// Parsers for FFmpeg stderr logs (`Duration:`) and `-progress pipe:1` stdout lines.
pub struct FfmpegProgress;

impl FfmpegProgress {
    fn duration_regex() -> &'static Regex {
        static RE: OnceLock<Regex> = OnceLock::new();
        RE.get_or_init(|| {
            Regex::new(r"Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)")
                .expect("valid duration regex")
        })
    }

    /// Length in seconds from a log line such as `"  Duration: 00:03:12.48, start: 0.000000"`.
    pub fn parse_duration(line: &str) -> Option<f64> {
        let caps = Self::duration_regex().captures(line)?;
        let h: u64 = caps.get(1)?.as_str().parse().ok()?;
        let min: u64 = caps.get(2)?.as_str().parse().ok()?;
        let sec: f64 = caps.get(3)?.as_str().parse().ok()?;
        let total = (h * 3600 + min * 60) as f64 + sec;
        (total > 0.0).then_some(total)
    }

    /// Position reached, in seconds, from a `-progress` line (`out_time_us=` or `out_time_ms=`,
    /// both in microseconds due to an FFmpeg quirk). Negative timestamps are clamped to `0.0`.
    pub fn parse_out_time(line: &str) -> Option<f64> {
        let (key, val) = line.split_once('=')?;
        let key = key.trim();
        if key != "out_time_us" && key != "out_time_ms" {
            return None;
        }
        let us: i64 = val.trim().parse().ok()?;
        Some(us.max(0) as f64 / 1_000_000.0)
    }

    /// Returns `true` on the final progress block (`"progress=end"`).
    pub fn is_end(line: &str) -> bool {
        line.trim() == "progress=end"
    }

    /// Progress fraction in `0.0..=1.0` from position and duration; `None` if duration is unknown.
    pub fn fraction(seconds: f64, duration: Option<f64>) -> Option<f32> {
        let d = duration?;
        if d <= 0.0 {
            return None;
        }
        Some(((seconds / d) as f32).clamp(0.0, 1.0))
    }
}

/// Short French error messages extracted from the tail of FFmpeg's stderr log.
pub struct FfmpegErrors;

impl FfmpegErrors {
    /// Generic fallback error message.
    pub const GENERIC: &'static str = "La conversion a échoué.";

    /// Maps the trailing lines of FFmpeg stderr output to a user-friendly French error message.
    pub fn message<S: AsRef<str>>(log: &[S], target: Option<Target>) -> &'static str {
        let text = log
            .iter()
            .map(AsRef::as_ref)
            .collect::<Vec<_>>()
            .join("\n")
            .to_lowercase();
        let no_streams =
            text.contains("matches no streams") || text.contains("does not contain any stream");

        if text.contains("no space left") {
            "Plus assez d'espace libre sur le téléphone."
        } else if no_streams && target.map(Target::family) == Some(Family::Audio) {
            "Ce fichier n'a pas de son à extraire."
        } else if no_streams {
            "Aucune image ni aucun son utilisable dans ce fichier."
        } else if text.contains("invalid data found when processing input")
            || text.contains("moov atom not found")
        {
            "Ce fichier est illisible ou abîmé."
        } else if (text.contains("decoder")
            && (text.contains("not found") || text.contains("unknown")))
            || text.contains("unsupported codec")
        {
            "Ce fichier utilise un codec que Gulp ne sait pas lire."
        } else if text.contains("could not find tag for codec")
            || text.contains("not supported in container")
            || text.contains("codec not currently supported")
        {
            "Ce format ne peut pas contenir ces pistes : essayez MP4 ou MKV."
        } else if text.contains("permission denied") {
            "Gulp n'a pas pu lire ou écrire le fichier."
        } else if text.contains("cannot allocate memory") || text.contains("out of memory") {
            "Pas assez de mémoire : essayez une résolution plus basse."
        } else if text.contains("error while opening encoder")
            || text.contains("error initializing output stream")
        {
            "Ces réglages ne conviennent pas à ce fichier : essayez une autre qualité ou résolution."
        } else {
            Self::GENERIC
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/user/0/app/cache/gulp-work";

    fn w(sub: &str) -> String {
        format!("{ROOT}/abc/{sub}")
    }

    fn expected_prefix(input: &str) -> Vec<String> {
        [
            "-nostdin",
            "-hide_banner",
            "-y",
            "-nostats",
            "-progress",
            "pipe:1",
            "-protocol_whitelist",
            "file,pipe",
            "-format_whitelist",
            FfmpegArgs::FORMAT_WHITELIST,
            "-i",
            input,
        ]
        .into_iter()
        .map(String::from)
        .collect()
    }

    fn svec(items: &[&str]) -> Vec<String> {
        items.iter().map(|s| (*s).to_string()).collect()
    }

    // ---- FormatsTest ----

    #[test]
    fn categories_from_kinds() {
        assert_eq!(Some(Category::Video), Category::of(FileKind::Video));
        assert_eq!(Some(Category::Audio), Category::of(FileKind::Audio));
        assert_eq!(Some(Category::Image), Category::of(FileKind::Image));
        assert_eq!(Some(Category::Pdf), Category::of(FileKind::Pdf));
        assert_eq!(Some(Category::Markdown), Category::of(FileKind::Markdown));
        assert_eq!(Some(Category::Csv), Category::of(FileKind::Csv));
        assert_eq!(Some(Category::Json), Category::of(FileKind::Json));
        assert_eq!(None, Category::of(FileKind::Text));
        assert_eq!(None, Category::of(FileKind::Code));
        assert_eq!(None, Category::of(FileKind::Zip));
        assert_eq!(None, Category::of(FileKind::Other));
    }

    #[test]
    fn targets_per_category() {
        assert_eq!(
            vec![
                Target::Mp4,
                Target::Mkv,
                Target::Webm,
                Target::Mov,
                Target::Avi,
                Target::Gif,
                Target::Mp3,
                Target::M4a,
                Target::Opus,
                Target::Ogg,
                Target::Flac,
                Target::Wav,
            ],
            Formats::targets(Category::Video, false)
        );
        assert_eq!(
            vec![
                Target::Mp3,
                Target::M4a,
                Target::Opus,
                Target::Ogg,
                Target::Flac,
                Target::Wav,
            ],
            Formats::targets(Category::Audio, false)
        );
        assert_eq!(
            vec![
                Target::Jpg,
                Target::Png,
                Target::Webp,
                Target::Bmp,
                Target::Tiff,
                Target::Pdf,
            ],
            Formats::targets(Category::Image, false)
        );
        assert_eq!(
            vec![
                Target::Pdf,
                Target::Jpg,
                Target::Png,
                Target::Webp,
                Target::Bmp,
                Target::Tiff,
            ],
            Formats::targets(Category::Image, true)
        );
        assert_eq!(
            vec![Target::Jpg, Target::Png],
            Formats::targets(Category::Pdf, false)
        );
        assert_eq!(
            vec![Target::Html],
            Formats::targets(Category::Markdown, false)
        );
        assert_eq!(vec![Target::Json], Formats::targets(Category::Csv, false));
        assert_eq!(vec![Target::Csv], Formats::targets(Category::Json, false));
    }

    #[test]
    fn every_target_has_a_method() {
        for &c in Category::ALL {
            for multiple in [false, true] {
                for t in Formats::targets(c, multiple) {
                    assert!(Formats::method(c, t).is_ok());
                }
            }
        }
        assert_eq!(
            Method::Ffmpeg,
            Formats::method(Category::Video, Target::Mp3).unwrap()
        );
        assert_eq!(
            Method::Bitmap,
            Formats::method(Category::Image, Target::Webp).unwrap()
        );
        assert_eq!(
            Method::BitmapFfmpeg,
            Formats::method(Category::Image, Target::Tiff).unwrap()
        );
        assert_eq!(
            Method::ImagesToPdf,
            Formats::method(Category::Image, Target::Pdf).unwrap()
        );
        assert_eq!(
            Method::PdfToImages,
            Formats::method(Category::Pdf, Target::Png).unwrap()
        );
        assert_eq!(
            Method::MarkdownToHtml,
            Formats::method(Category::Markdown, Target::Html).unwrap()
        );
        assert_eq!(
            Method::CsvToJson,
            Formats::method(Category::Csv, Target::Json).unwrap()
        );
        assert_eq!(
            Method::JsonToCsv,
            Formats::method(Category::Json, Target::Csv).unwrap()
        );
    }

    #[test]
    fn default_target_changes_the_format() {
        assert_eq!(
            Target::Mkv,
            Formats::default_target(Category::Video, "clip.mp4", false)
        );
        assert_eq!(
            Target::Mp4,
            Formats::default_target(Category::Video, "clip.mkv", false)
        );
        assert_eq!(
            Target::M4a,
            Formats::default_target(Category::Audio, "song.mp3", false)
        );
        assert_eq!(
            Target::Png,
            Formats::default_target(Category::Image, "IMG.JPEG", false)
        );
        assert_eq!(
            Target::Jpg,
            Formats::default_target(Category::Image, "IMG_001.heic", false)
        );
        assert_eq!(
            Target::Pdf,
            Formats::default_target(Category::Image, "3 photos", true)
        );
        assert_eq!(
            Target::Html,
            Formats::default_target(Category::Markdown, "notes.md", false)
        );
    }

    #[test]
    fn options_only_where_they_apply() {
        let o = ConvertOptions::default();
        assert!(Formats::uses_resolution(Target::Mp4, o));
        assert!(Formats::uses_quality(Category::Video, Target::Webm, o));
        assert!(Formats::uses_audio_bitrate(Target::Avi, o));
        assert!(!Formats::uses_resolution(Target::Gif, o));
        assert!(Formats::uses_quality(Category::Video, Target::Gif, o));
        assert!(!Formats::uses_audio_bitrate(Target::Gif, o));
        assert!(Formats::uses_audio_bitrate(Target::Mp3, o));
        assert!(!Formats::uses_audio_bitrate(Target::Flac, o));
        assert!(!Formats::uses_audio_bitrate(Target::Wav, o));
        assert!(Formats::uses_quality(Category::Image, Target::Jpg, o));
        assert!(Formats::uses_quality(Category::Pdf, Target::Jpg, o));
        assert!(!Formats::uses_quality(Category::Image, Target::Png, o));
        assert!(!Formats::uses_quality(Category::Image, Target::Pdf, o));
        let copy = ConvertOptions {
            copy_streams: true,
            ..o
        };
        assert!(Formats::allows_copy(Target::Mkv));
        assert!(!Formats::allows_copy(Target::Mp4));
        assert!(!Formats::uses_resolution(Target::Mkv, copy));
        assert!(!Formats::uses_quality(Category::Video, Target::Mkv, copy));
        assert!(!Formats::uses_audio_bitrate(Target::Mkv, copy));
        assert!(Formats::uses_resolution(Target::Mp4, copy));
    }

    #[test]
    fn summaries() {
        assert_eq!(
            Some("1080p · Qualité moyenne · 192 kbps".to_string()),
            Formats::summary(
                Category::Video,
                Target::Mp4,
                ConvertOptions {
                    resolution: Resolution::P1080,
                    ..Default::default()
                },
            )
        );
        assert_eq!(
            Some("Copie rapide".to_string()),
            Formats::summary(
                Category::Video,
                Target::Mkv,
                ConvertOptions {
                    copy_streams: true,
                    ..Default::default()
                },
            )
        );
        assert_eq!(
            Some("320 kbps".to_string()),
            Formats::summary(
                Category::Audio,
                Target::Mp3,
                ConvertOptions {
                    audio_bitrate: AudioBitrate::K320,
                    ..Default::default()
                },
            )
        );
        assert_eq!(
            None,
            Formats::summary(Category::Audio, Target::Flac, ConvertOptions::default())
        );
        assert_eq!(
            None,
            Formats::summary(Category::Csv, Target::Json, ConvertOptions::default())
        );
    }

    #[test]
    fn details() {
        assert_eq!(
            "Une image par page",
            Formats::detail(Category::Pdf, Target::Jpg, false)
        );
        assert_eq!(
            "24 photos au plus",
            Formats::detail(Category::Image, Target::Pdf, true)
        );
        assert_eq!(
            "H.264 · AAC",
            Formats::detail(Category::Video, Target::Mp4, false)
        );
    }

    #[test]
    fn output_names() {
        assert_eq!(
            "Vacances.mp4",
            Formats::output_name("Vacances.mkv", Target::Mp4)
        );
        assert_eq!(
            "IMG_001.jpg",
            Formats::output_name("IMG_001.HEIC", Target::Jpg)
        );
        assert_eq!("notes.html", Formats::output_name("notes.md", Target::Html));
        assert_eq!(
            "sans extension.csv",
            Formats::output_name("sans extension", Target::Csv)
        );
    }

    #[test]
    fn refusals() {
        assert_eq!(None, Formats::refusal(FileKind::Video, "a.mp4"));
        assert_eq!(None, Formats::refusal(FileKind::Csv, "a.csv"));
        assert!(Formats::refusal(FileKind::Zip, "rapport.docx")
            .unwrap()
            .contains("Word"));
        assert!(Formats::refusal(FileKind::Other, "budget.xls")
            .unwrap()
            .contains("Excel"));
        assert!(Formats::refusal(FileKind::Zip, "cours.pptx")
            .unwrap()
            .contains("PowerPoint"));
        assert!(Formats::refusal(FileKind::Image, "IMG_1.DNG")
            .unwrap()
            .contains("RAW"));
        assert!(Formats::refusal(FileKind::Other, "photo.cr2")
            .unwrap()
            .contains("RAW"));
        assert!(Formats::refusal(FileKind::Zip, "archive.zip")
            .unwrap()
            .contains("Aperçu"));
        assert!(Formats::refusal(FileKind::Text, "lisez-moi.txt")
            .unwrap()
            .contains("Aperçu"));
        assert!(Formats::refusal(FileKind::Other, "programme.exe").is_some());
    }

    #[test]
    fn quality_scales_go_from_best_to_lightest() {
        let q = Quality::ALL;
        assert!(q.windows(2).all(|w| w[0].x264_crf() < w[1].x264_crf()
            && w[0].x265_crf() < w[1].x265_crf()
            && w[0].vp9_crf() < w[1].vp9_crf()));
        assert!(q.windows(2).all(|w| w[0].mpeg4_q() < w[1].mpeg4_q()
            && w[0].image_quality() > w[1].image_quality()
            && w[0].gif_side() > w[1].gif_side()));
        assert_eq!(
            vec![320, 192, 128],
            AudioBitrate::ALL
                .iter()
                .map(|b| b.kbps())
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![None, Some(2160), Some(1080), Some(720), Some(480)],
            Resolution::ALL
                .iter()
                .map(|r| r.height())
                .collect::<Vec<_>>()
        );
    }

    #[test]
    fn pdf_page_names_stay_within_the_cap() {
        assert_eq!(
            "Cours - page 007.jpg",
            Formats::page_name("Cours", "007", "jpg")
        );
        let long = "x".repeat(119);
        let a = Formats::page_name(&long, "001", "png");
        let b = Formats::page_name(&long, "002", "png");
        assert!(a.chars().count() <= 120);
        assert!(a.ends_with(" - page 001.png"));
        assert_ne!(a, b);
        assert_eq!("page - page 001.jpg", Formats::page_name("", "001", "jpg"));
    }

    #[test]
    fn legacy_sample_size_keeps_the_longest_side_within_the_bound() {
        assert_eq!(1, ImageMath::sample_size(4096, 3000, 4096));
        assert_eq!(2, ImageMath::sample_size(4097, 3000, 4096));
        assert_eq!(2, ImageMath::sample_size(8000, 6000, 4096));
        assert_eq!(2, ImageMath::sample_size(6000, 8192, 4096));
        assert_eq!(4, ImageMath::sample_size(8194, 100, 4096));
        assert_eq!(8, ImageMath::sample_size(30000, 20000, 4096));
        for side in [1, 4095, 4097, 8191, 8193, 12000, 16385, 65000] {
            let s = ImageMath::sample_size(side, side / 2, 4096);
            assert!(side / s <= 4096, "{side} / {s}");
        }
    }

    // ---- FfmpegArgsTest ----

    #[test]
    fn mp4_h264_aac() {
        let input = w("input.mkv");
        let out = w("output.mp4");
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map",
            "0:v:0",
            "-map",
            "0:a:0?",
            "-vf",
            "scale='if(gt(iw,ih),-2,trunc(min(1080,iw)/2)*2)':'if(gt(iw,ih),trunc(min(1080,ih)/2)*2,-2)'",
            "-c:v",
            "libx264",
            "-preset",
            "veryfast",
            "-crf",
            "23",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "aac",
            "-b:a",
            "192k",
            "-movflags",
            "+faststart",
            &out,
        ]));
        let opts = ConvertOptions {
            resolution: Resolution::P1080,
            ..Default::default()
        };
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Mp4, opts).unwrap()
        );
    }

    #[test]
    fn mov_is_h264_in_quicktime() {
        let input = w("input.mkv");
        let out = w("out/a.mov");
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map",
            "0:v:0",
            "-map",
            "0:a:0?",
            "-vf",
            "scale=trunc(iw/2)*2:trunc(ih/2)*2",
            "-c:v",
            "libx264",
            "-preset",
            "veryfast",
            "-crf",
            "18",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "aac",
            "-b:a",
            "320k",
            "-movflags",
            "+faststart",
            &out,
        ]));
        let opts = ConvertOptions {
            quality: Quality::High,
            audio_bitrate: AudioBitrate::K320,
            ..Default::default()
        };
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Mov, opts).unwrap()
        );
    }

    #[test]
    fn mkv_h265() {
        let input = w("input.mkv");
        let out = w("out/a.mkv");
        let scale_720 = FfmpegArgs::scale(Resolution::P720);
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map", "0:v:0", "-map", "0:a:0?", "-vf", &scale_720, "-c:v", "libx265", "-preset",
            "veryfast", "-crf", "30", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", &out,
        ]));
        let opts = ConvertOptions {
            resolution: Resolution::P720,
            quality: Quality::Light,
            audio_bitrate: AudioBitrate::K128,
            copy_streams: false,
        };
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Mkv, opts).unwrap()
        );
    }

    #[test]
    fn mkv_copy_remuxes_without_encoding() {
        let input = w("input.mkv");
        let out = w("out/a.mkv");
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&["-map", "0:v", "-map", "0:a?", "-c", "copy", &out]));
        let opts = ConvertOptions {
            copy_streams: true,
            resolution: Resolution::P480,
            ..Default::default()
        };
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Mkv, opts).unwrap()
        );
    }

    #[test]
    fn webm_vp9_opus() {
        let input = w("input.mkv");
        let out = w("out/a.webm");
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map",
            "0:v:0",
            "-map",
            "0:a:0?",
            "-vf",
            "scale=trunc(iw/2)*2:trunc(ih/2)*2",
            "-c:v",
            "libvpx-vp9",
            "-crf",
            "33",
            "-b:v",
            "0",
            "-deadline",
            "good",
            "-cpu-used",
            "5",
            "-row-mt",
            "1",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "libopus",
            "-b:a",
            "192k",
            "-ac",
            "2",
            &out,
        ]));
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Webm, ConvertOptions::default()).unwrap()
        );
    }

    #[test]
    fn avi_mpeg4_mp3() {
        let input = w("input.mkv");
        let out = w("out/a.avi");
        let scale_480 = FfmpegArgs::scale(Resolution::P480);
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map",
            "0:v:0",
            "-map",
            "0:a:0?",
            "-vf",
            &scale_480,
            "-c:v",
            "mpeg4",
            "-vtag",
            "xvid",
            "-q:v",
            "5",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "libmp3lame",
            "-b:a",
            "192k",
            "-ac",
            "2",
            &out,
        ]));
        let opts = ConvertOptions {
            resolution: Resolution::P480,
            ..Default::default()
        };
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Avi, opts).unwrap()
        );
    }

    #[test]
    fn gif_palette_frame_by_frame_and_capped() {
        let input = w("input.mkv");
        let out = w("out/a.gif");
        let mut expected = expected_prefix(&input);
        expected.extend(svec(&[
            "-map",
            "0:v:0",
            "-an",
            "-t",
            "30",
            "-vf",
            "fps=12,scale='if(gt(iw,ih),min(480,iw),-2)':'if(gt(iw,ih),-2,min(480,ih))':flags=lanczos,split[a][b];[a]palettegen=stats_mode=single[p];[b][p]paletteuse=new=1:dither=bayer:bayer_scale=4",
            "-loop",
            "0",
            &out,
        ]));
        assert_eq!(
            expected,
            FfmpegArgs::build(ROOT, &input, &out, Target::Gif, ConvertOptions::default()).unwrap()
        );
        assert_eq!(Some(30), FfmpegArgs::max_seconds(Target::Gif));
        assert_eq!(None, FfmpegArgs::max_seconds(Target::Mp4));
    }

    #[test]
    fn audio_targets() {
        let input = w("input.mkv");
        let defaults = ConvertOptions::default();

        let check = |target: Target, opts: ConvertOptions, out_name: &str, tail: &[&str]| {
            let out = w(out_name);
            let mut expected = expected_prefix(&input);
            expected.extend(svec(&["-map", "0:a:0"]));
            expected.extend(svec(tail));
            expected.push(out.clone());
            assert_eq!(
                expected,
                FfmpegArgs::build(ROOT, &input, &out, target, opts).unwrap()
            );
        };

        check(
            Target::Mp3,
            defaults,
            "a.mp3",
            &["-c:a", "libmp3lame", "-b:a", "192k", "-ac", "2"],
        );
        check(
            Target::M4a,
            ConvertOptions {
                audio_bitrate: AudioBitrate::K320,
                ..defaults
            },
            "a.m4a",
            &["-c:a", "aac", "-b:a", "320k", "-movflags", "+faststart"],
        );
        check(
            Target::Opus,
            ConvertOptions {
                audio_bitrate: AudioBitrate::K128,
                ..defaults
            },
            "a.opus",
            &["-c:a", "libopus", "-b:a", "128k", "-ac", "2"],
        );
        check(
            Target::Ogg,
            defaults,
            "a.ogg",
            &["-c:a", "libvorbis", "-b:a", "192k"],
        );
        check(Target::Flac, defaults, "a.flac", &["-c:a", "flac"]);
        check(Target::Wav, defaults, "a.wav", &["-c:a", "pcm_s16le"]);
    }

    #[test]
    fn still_images_from_png() {
        let png = w("input.png");
        let defaults = ConvertOptions::default();

        let bmp = w("out/photo.bmp");
        let mut expected_bmp = expected_prefix(&png);
        expected_bmp.extend(svec(&[
            "-frames:v",
            "1",
            "-update",
            "1",
            "-c:v",
            "bmp",
            &bmp,
        ]));
        assert_eq!(
            expected_bmp,
            FfmpegArgs::build(ROOT, &png, &bmp, Target::Bmp, defaults).unwrap()
        );

        let tiff = w("out/photo.tiff");
        let mut expected_tiff = expected_prefix(&png);
        expected_tiff.extend(svec(&[
            "-frames:v",
            "1",
            "-update",
            "1",
            "-c:v",
            "tiff",
            "-compression_algo",
            "lzw",
            &tiff,
        ]));
        assert_eq!(
            expected_tiff,
            FfmpegArgs::build(ROOT, &png, &tiff, Target::Tiff, defaults).unwrap()
        );
    }

    #[test]
    fn every_resolution_keeps_even_sides_and_never_upscales() {
        for &r in Resolution::ALL {
            if let Some(h) = r.height() {
                let f = FfmpegArgs::scale(r);
                assert!(
                    f.contains(&format!("min({h},iw)")) && f.contains(&format!("min({h},ih)")),
                    "{f}"
                );
                assert!(f.contains("trunc(") && f.contains("/2)*2"), "{f}");
            }
        }
    }

    #[test]
    fn refuses_paths_outside_the_work_dir() {
        let input = w("input.mkv");
        let out = w("output.mp4");
        let d = ConvertOptions::default();
        assert!(FfmpegArgs::build(ROOT, "-i", &out, Target::Mp4, d).is_err());
        assert!(FfmpegArgs::build(ROOT, "video.mkv", &out, Target::Mp4, d).is_err());
        assert!(FfmpegArgs::build(ROOT, &input, "-f", Target::Mp4, d).is_err());
        assert!(FfmpegArgs::build(ROOT, &input, &input, Target::Mp4, d).is_err());
        assert!(FfmpegArgs::build(ROOT, "/sdcard/DCIM/a.mp4", &out, Target::Mp4, d).is_err());
        assert!(
            FfmpegArgs::build(ROOT, &input, "/data/user/0/app/files/x.mp4", Target::Mp4, d)
                .is_err()
        );
        assert!(
            FfmpegArgs::build(ROOT, &w("../../files/secret.db"), &out, Target::Mp4, d).is_err()
        );
        assert!(
            FfmpegArgs::build(ROOT, &input, &format!("{ROOT}-2/x.mp4"), Target::Mp4, d).is_err()
        );
        assert!(FfmpegArgs::build(ROOT, &input, &out, Target::Jpg, d).is_err());
        assert!(FfmpegArgs::build(ROOT, &input, &out, Target::Html, d).is_err());
    }

    #[test]
    fn inside_checks() {
        assert!(FfmpegArgs::is_inside(ROOT, &w("input.mkv")));
        assert!(FfmpegArgs::is_inside(&format!("{ROOT}/"), &w("out/a.mp4")));
        assert!(!FfmpegArgs::is_inside(ROOT, ROOT));
        assert!(!FfmpegArgs::is_inside(ROOT, &format!("{ROOT}/")));
        assert!(!FfmpegArgs::is_inside(ROOT, &w("./input.mkv")));
        assert!(!FfmpegArgs::is_inside(
            ROOT,
            &format!("{ROOT}/abc//input.mkv")
        ));
        assert!(!FfmpegArgs::is_inside(ROOT, &w("../abc/input.mkv")));
        assert!(!FfmpegArgs::is_inside("relative/root", "relative/root/a"));
        assert!(!FfmpegArgs::is_inside("/", "/etc/passwd"));
    }

    #[test]
    fn only_media_demuxers_are_whitelisted_before_the_input() {
        let a = FfmpegArgs::build(
            ROOT,
            &w("input.mkv"),
            &w("output.mp3"),
            Target::Mp3,
            ConvertOptions::default(),
        )
        .unwrap();
        let at = a.iter().position(|s| s == "-format_whitelist").unwrap();
        let inp = a.iter().position(|s| s == "-i").unwrap();
        assert!(at < inp);
        let demuxers: Vec<&str> = a[at + 1].split(',').collect();
        assert_eq!(
            FfmpegArgs::FORMAT_WHITELIST.split(',').collect::<Vec<_>>(),
            demuxers
        );
        assert_eq!(27, demuxers.len());
        for forbidden in [
            "hls",
            "applehttp",
            "dash",
            "concat",
            "sdp",
            "rtsp",
            "imf",
            "ffmetadata",
            "lavfi",
            "tee",
            "data",
            "rawvideo",
        ] {
            assert!(!demuxers.contains(&forbidden), "{forbidden}");
        }
        for allowed in ["mov", "matroska", "mp3", "png_pipe"] {
            assert!(demuxers.contains(&allowed), "{allowed}");
        }
        let proto = a.iter().position(|s| s == "-protocol_whitelist").unwrap();
        assert_eq!("file,pipe", a[proto + 1]);
    }

    #[test]
    fn text_and_playlists_never_reach_ffmpeg() {
        let m3u8 = b"#EXTM3U\n#EXTINF:1,\nfile:///data/user/0/com.powermaxv2.ytdownloader/cache/jobs/x.mp4\n";
        assert_eq!(Some(FfmpegInput::TEXT_REFUSED), FfmpegInput::refusal(m3u8));
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(b"ffconcat version 1.0\nfile 'a.mp4'\n")
        );
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(b"v=0\no=- 0 0 IN IP4 127.0.0.1\n")
        );
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(b"<?xml version=\"1.0\"?><MPD></MPD>")
        );
        let mut with_bom = vec![0xEF, 0xBB, 0xBF];
        with_bom.extend_from_slice(m3u8);
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(&with_bom)
        );
        let mut padded_playlist = b"  #EXTM3U\n".to_vec();
        padded_playlist.extend_from_slice(&[0u8; 64]);
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(&padded_playlist)
        );
        assert_eq!(
            Some(FfmpegInput::TEXT_REFUSED),
            FfmpegInput::refusal(b"plain words, nothing else")
        );
        assert!(FfmpegInput::refusal(&[]).is_some());

        let mut id3 = b"ID3".to_vec();
        id3.extend_from_slice(&[0u8; 64]);
        assert_eq!(None, FfmpegInput::refusal(&id3));

        let mut mkv = vec![0x1A, 0x45, 0xDF, 0xA3];
        mkv.extend_from_slice(&[0u8; 60]);
        assert_eq!(None, FfmpegInput::refusal(&mkv));

        let ts: Vec<u8> = (0..376)
            .map(|i| if i % 188 == 0 { 0x47 } else { 0 })
            .collect();
        assert_eq!(None, FfmpegInput::refusal(&ts));
    }

    #[test]
    fn work_name_extension_comes_from_the_bytes_or_a_media_name() {
        let mut mkv = vec![0x1A, 0x45, 0xDF, 0xA3];
        mkv.extend_from_slice(&[0u8; 60]);
        assert_eq!("mkv", FfmpegInput::work_ext(&mkv, "liste.m3u8"));

        let unknown_binary: Vec<u8> = (0..64).map(|i| if i % 2 == 0 { 0x47 } else { 0 }).collect();
        assert_eq!("bin", FfmpegInput::work_ext(&unknown_binary, "liste.m3u8"));
        assert_eq!("bin", FfmpegInput::work_ext(&unknown_binary, "notes.txt"));
        assert_eq!("wma", FfmpegInput::work_ext(&unknown_binary, "chanson.WMA"));
        assert_eq!("bin", FfmpegInput::work_ext(&unknown_binary, "clip.mp%d"));
    }

    #[test]
    fn fixed_work_names_use_safe_extensions() {
        assert_eq!("mkv", FfmpegArgs::safe_ext("MKV"));
        assert_eq!("bin", FfmpegArgs::safe_ext("mp%d"));
        assert_eq!("bin", FfmpegArgs::safe_ext(""));
        assert_eq!("bin", FfmpegArgs::safe_ext("toolongext"));
    }

    // ---- FfmpegOutputTest ----

    #[test]
    fn duration_from_the_log() {
        assert!(
            (FfmpegProgress::parse_duration(
                "  Duration: 00:03:12.48, start: 0.000000, bitrate: 1411 kb/s"
            )
            .unwrap()
                - 192.48)
                .abs()
                < 1e-9
        );
        assert!(
            (FfmpegProgress::parse_duration("  Duration: 01:02:03.50, start: 0.0").unwrap()
                - 3723.5)
                .abs()
                < 1e-9
        );
        assert_eq!(
            None,
            FfmpegProgress::parse_duration("  Duration: N/A, bitrate: N/A")
        );
        assert_eq!(
            None,
            FfmpegProgress::parse_duration("  Duration: 00:00:00.00, start: 0")
        );
        assert_eq!(
            None,
            FfmpegProgress::parse_duration("Stream #0:0: Video: h264")
        );
    }

    #[test]
    fn position_from_progress_lines() {
        assert!(
            (FfmpegProgress::parse_out_time("out_time_us=12345678").unwrap() - 12.345678).abs()
                < 1e-9
        );
        assert!(
            (FfmpegProgress::parse_out_time("out_time_ms=1500000").unwrap() - 1.5).abs() < 1e-9
        );
        assert_eq!(
            Some(0.0),
            FfmpegProgress::parse_out_time("out_time_us=-23000")
        );
        assert_eq!(None, FfmpegProgress::parse_out_time("out_time_us=N/A"));
        assert_eq!(
            None,
            FfmpegProgress::parse_out_time("out_time=00:00:12.345678")
        );
        assert_eq!(None, FfmpegProgress::parse_out_time("frame=120"));
        assert!(FfmpegProgress::is_end("progress=end"));
        assert!(!FfmpegProgress::is_end("progress=continue"));
    }

    #[test]
    fn fractions() {
        assert!((FfmpegProgress::fraction(30.0, Some(60.0)).unwrap() - 0.5).abs() < 1e-6);
        assert!((FfmpegProgress::fraction(90.0, Some(60.0)).unwrap() - 1.0).abs() < 1e-6);
        assert_eq!(None, FfmpegProgress::fraction(30.0, None));
        assert_eq!(None, FfmpegProgress::fraction(30.0, Some(0.0)));
    }

    #[test]
    fn error_messages() {
        assert_eq!(
            "Ce fichier n'a pas de son à extraire.",
            FfmpegErrors::message(
                &[
                    "Stream map '0:a:0' matches no streams.",
                    "To ignore this, add a trailing '?' to the map.",
                ],
                Some(Target::Mp3),
            )
        );
        assert_eq!(
            "Ce fichier est illisible ou abîmé.",
            FfmpegErrors::message(
                &["/w/a.mp4: Invalid data found when processing input"],
                Some(Target::Mkv),
            )
        );
        assert_eq!(
            "Plus assez d'espace libre sur le téléphone.",
            FfmpegErrors::message(
                &["av_interleaved_write_frame(): No space left on device"],
                Some(Target::Mp4),
            )
        );
        assert_eq!(
            "Ce format ne peut pas contenir ces pistes : essayez MP4 ou MKV.",
            FfmpegErrors::message(
                &["[avi @ 0x7] Could not find tag for codec opus in stream #1, codec not currently supported in container"],
                Some(Target::Avi),
            )
        );
        assert_eq!(
            FfmpegErrors::GENERIC,
            FfmpegErrors::message(&["Conversion failed!"], Some(Target::Mp4))
        );
        assert_eq!(
            FfmpegErrors::GENERIC,
            FfmpegErrors::message::<&str>(&[], None)
        );
    }
}
