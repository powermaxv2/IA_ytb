//! The Créateur de GIF's arithmetic: the passage of a video (or the order of photos), the size
//! and shape of the GIF, how long it may last so FFmpeg stays within the phone's memory, its
//! estimated weight, and the exact FFmpeg command. Pure.

use gulp_foundation::{safe_names, GulpError};

use crate::formats::FfmpegArgs;

/// Where the frames come from.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifSource {
    Video,
    Photos,
}

impl GifSource {
    pub const ALL: &'static [Self] = &[Self::Video, Self::Photos];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Video => "Vidéo",
            Self::Photos => "Photos",
        }
    }
}

/// Longest side of the GIF and how many colours its palette has.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifSize {
    Small,
    Medium,
    Large,
}

impl GifSize {
    pub const ALL: &'static [Self] = &[Self::Small, Self::Medium, Self::Large];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Small => "Petit",
            Self::Medium => "Moyen",
            Self::Large => "Grand",
        }
    }

    pub const fn side(self) -> i32 {
        match self {
            Self::Small => 320,
            Self::Medium => 480,
            Self::Large => 640,
        }
    }

    pub const fn colors(self) -> i32 {
        match self {
            Self::Small => 128,
            Self::Medium => 256,
            Self::Large => 256,
        }
    }
}

/// Frames per second of a GIF made from a video.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifSmooth {
    Choppy,
    Normal,
    Smooth,
}

impl GifSmooth {
    pub const ALL: &'static [Self] = &[Self::Choppy, Self::Normal, Self::Smooth];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Choppy => "Saccadé",
            Self::Normal => "Normal",
            Self::Smooth => "Fluide",
        }
    }

    pub const fn fps(self) -> i32 {
        match self {
            Self::Choppy => 8,
            Self::Normal => 12,
            Self::Smooth => 20,
        }
    }
}

/// Playback speed of the passage.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifSpeed {
    Half,
    Normal,
    Fast,
    Double,
}

impl GifSpeed {
    pub const ALL: &'static [Self] = &[Self::Half, Self::Normal, Self::Fast, Self::Double];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Half => "×0,5",
            Self::Normal => "×1",
            Self::Fast => "×1,5",
            Self::Double => "×2",
        }
    }

    pub const fn factor(self) -> f32 {
        match self {
            Self::Half => 0.5,
            Self::Normal => 1.0,
            Self::Fast => 1.5,
            Self::Double => 2.0,
        }
    }
}

/// How the frames follow each other.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifEffect {
    Normal,
    Boomerang,
    Reverse,
}

impl GifEffect {
    pub const ALL: &'static [Self] = &[Self::Normal, Self::Boomerang, Self::Reverse];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Normal => "En boucle",
            Self::Boomerang => "Boomerang",
            Self::Reverse => "À l'envers",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Normal => "du début à la fin",
            Self::Boomerang => "aller puis retour",
            Self::Reverse => "rembobine",
        }
    }
}

/// Shape of the GIF; `ratio()` is width / height, `None` keeps the source's.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifShape {
    Original,
    Square,
    Portrait,
}

impl GifShape {
    pub const ALL: &'static [Self] = &[Self::Original, Self::Square, Self::Portrait];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Original => "Originale",
            Self::Square => "Carrée",
            Self::Portrait => "Portrait 4:5",
        }
    }

    pub const fn ratio(self) -> Option<f32> {
        match self {
            Self::Original => None,
            Self::Square => Some(1.0),
            Self::Portrait => Some(0.8),
        }
    }
}

/// How long each photo stays, for a GIF made from photos.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum GifPace {
    Fast,
    Normal,
    Slow,
}

impl GifPace {
    pub const ALL: &'static [Self] = &[Self::Fast, Self::Normal, Self::Slow];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Fast => "Rapide",
            Self::Normal => "Normal",
            Self::Slow => "Lent",
        }
    }

    pub const fn frame_ms(self) -> i64 {
        match self {
            Self::Fast => 150,
            Self::Normal => 400,
            Self::Slow => 800,
        }
    }
}

/// The passage of the video, in milliseconds from its start.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct GifRange {
    pub start_ms: i64,
    pub end_ms: i64,
}

impl GifRange {
    pub const fn new(start_ms: i64, end_ms: i64) -> Self {
        Self { start_ms, end_ms }
    }

    pub const fn duration_ms(&self) -> i64 {
        let d = self.end_ms - self.start_ms;
        if d < 0 {
            0
        } else {
            d
        }
    }
}

/// Every choice of the GIF creator screen.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GifSettings {
    pub size: GifSize,
    pub smooth: GifSmooth,
    pub speed: GifSpeed,
    pub effect: GifEffect,
    pub shape: GifShape,
    pub pace: GifPace,
    pub caption: String,
}

impl Default for GifSettings {
    fn default() -> Self {
        Self {
            size: GifSize::Medium,
            smooth: GifSmooth::Normal,
            speed: GifSpeed::Normal,
            effect: GifEffect::Normal,
            shape: GifShape::Original,
            pace: GifPace::Normal,
            caption: String::new(),
        }
    }
}

/// Part of the source kept (centred), in source pixels.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct GifCrop {
    pub x: i32,
    pub y: i32,
    pub width: i32,
    pub height: i32,
}

impl GifCrop {
    pub const fn new(x: i32, y: i32, width: i32, height: i32) -> Self {
        Self {
            x,
            y,
            width,
            height,
        }
    }
}

/// The crop of the source and the GIF's size in pixels.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct GifGeometry {
    pub crop: GifCrop,
    pub width: i32,
    pub height: i32,
}

impl GifGeometry {
    pub const fn new(crop: GifCrop, width: i32, height: i32) -> Self {
        Self {
            crop,
            width,
            height,
        }
    }

    pub const fn pixels(&self) -> i64 {
        self.width as i64 * self.height as i64
    }
}

fn coerce_i64(x: i64, lo: i64, hi: i64) -> i64 {
    x.max(lo).min(hi)
}

fn coerce_i32(x: i32, lo: i32, hi: i32) -> i32 {
    x.max(lo).min(hi)
}

fn round_half_up_i32(v: f64) -> i32 {
    (v + 0.5).floor() as i32
}

fn round_half_up_i64(v: f64) -> i64 {
    (v + 0.5).floor() as i64
}

/// Namespace for the Créateur de GIF's planning functions.
pub struct GifPlan;

impl GifPlan {
    /// Shortest passage.
    pub const MIN_MS: i64 = 500;

    /// Longest passage taken from a video.
    pub const MAX_SOURCE_MS: i64 = 15_000;

    /// Longest GIF (output time, after speed and boomerang).
    pub const MAX_OUTPUT_MS: i64 = 30_000;

    /// First passage offered: the first 3 seconds.
    pub const DEFAULT_MS: i64 = 3_000;

    /// Photos in one GIF.
    pub const MIN_PHOTOS: usize = 2;
    pub const MAX_PHOTOS: usize = 40;

    /// Characters of the caption.
    pub const CAPTION_MAX: usize = 40;

    /// Height of the frames shown in the preview (from `GifFrames.PREVIEW_SIDE`).
    pub const PREVIEW_SIDE: i32 = 320;

    /// Pixels of all the frames together (width × height × frames). FFmpeg keeps every frame until
    /// the palette is computed (and the reversed half of a boomerang), as RGBA: 40 M px ≈ 160 MB
    /// at worst, in FFmpeg's own process.
    pub const FRAME_PIXEL_BUDGET: i64 = 40_000_000;

    const PHOTO_REFERENCE: i64 = 4_096;

    // MARK: - Geometry

    /// The centred crop of a `source_w` × `source_h` picture to `shape`, then shrunk so its
    /// longest side is at most `side` (never enlarged). Both sides even and at least 2 px.
    pub fn geometry(source_w: i32, source_h: i32, shape: GifShape, side: i32) -> GifGeometry {
        let crop = Self::cover(source_w, source_h, shape.ratio());
        let scale = (side as f64 / crop.width.max(crop.height) as f64).min(1.0);
        GifGeometry::new(
            crop,
            Self::even(crop.width as f64 * scale),
            Self::even(crop.height as f64 * scale),
        )
    }

    /// Geometry of a GIF made from photos: the first photo's proportions (`first_w` × `first_h`,
    /// any scale, e.g. its thumbnail) or `shape`'s, at `side` px on the longest side (photos are
    /// always larger than a GIF).
    pub fn photo_geometry(first_w: i32, first_h: i32, shape: GifShape, side: i32) -> GifGeometry {
        let longest = first_w.max(first_h).max(1) as i64;
        let w = ((first_w as i64 * Self::PHOTO_REFERENCE / longest) as i32).max(2);
        let h = ((first_h as i64 * Self::PHOTO_REFERENCE / longest) as i32).max(2);
        Self::geometry(w, h, shape, side)
    }

    /// The largest centred part of a `source_w` × `source_h` picture with the proportions `ratio`
    /// (all of it when `None`).
    pub fn cover(source_w: i32, source_h: i32, ratio: Option<f32>) -> GifCrop {
        let sw = source_w.max(2);
        let sh = source_h.max(2);
        let mut cw = sw;
        let mut ch = sh;
        if let Some(r) = ratio {
            if r > 0.0 {
                if sw as f64 / sh as f64 > r as f64 {
                    cw = coerce_i32(round_half_up_i32((sh as f32 * r) as f64), 2, sw);
                } else {
                    ch = coerce_i32(round_half_up_i32((sw as f32 / r) as f64), 2, sh);
                }
            }
        }
        GifCrop::new((sw - cw) / 2, (sh - ch) / 2, cw, ch)
    }

    fn even(v: f64) -> i32 {
        (((v + 1e-6) / 2.0) as i32 * 2).max(2)
    }

    // MARK: - Durations

    /// Output length of a passage of `source_ms` at `speed`, doubled by a boomerang.
    pub fn output_ms(source_ms: i64, speed: GifSpeed, effect: GifEffect) -> i64 {
        let played = round_half_up_i64(source_ms as f64 / speed.factor() as f64);
        if effect == GifEffect::Boomerang {
            played * 2
        } else {
            played
        }
    }

    /// Longest passage of the video for these choices: `MAX_SOURCE_MS`, no more than
    /// `MAX_OUTPUT_MS` once played, and within `FRAME_PIXEL_BUDGET` for a GIF of `geometry`.
    /// Rounded down to a tenth of a second, at least `MIN_MS`.
    pub fn max_source_ms(
        geometry: GifGeometry,
        smooth: GifSmooth,
        speed: GifSpeed,
        effect: GifEffect,
    ) -> i64 {
        let frames = Self::FRAME_PIXEL_BUDGET / geometry.pixels().max(1);
        let output_ms = Self::MAX_OUTPUT_MS.min(frames * 1_000 / smooth.fps() as i64);
        let per_play = if effect == GifEffect::Boomerang {
            output_ms as f64 / 2.0
        } else {
            output_ms as f64
        };
        let source = (Self::MAX_SOURCE_MS as f64).min(per_play * speed.factor() as f64);
        Self::MIN_MS.max(((source / 100.0).floor() * 100.0) as i64)
    }

    /// First passage for a video of `duration_ms`: its first `DEFAULT_MS`, within `max_ms`.
    pub fn initial(duration_ms: i64, max_ms: i64) -> GifRange {
        Self::clamp(
            GifRange::new(0, Self::DEFAULT_MS.min(duration_ms)),
            duration_ms,
            max_ms,
        )
    }

    /// `range` inside the video, at least `MIN_MS` (when the video is) and at most `max_ms` long.
    pub fn clamp(range: GifRange, duration_ms: i64, max_ms: i64) -> GifRange {
        let total = duration_ms.max(0);
        let min = Self::MIN_MS.min(total);
        let start = coerce_i64(range.start_ms, 0, (total - min).max(0));
        let mut end = coerce_i64(range.end_ms, start + min, total);
        if end - start > max_ms {
            end = start + max_ms.max(min);
        }
        GifRange::new(start, end)
    }

    /// The start handle dragged to `start_ms`: the end stays, unless the passage would become too
    /// long or too short.
    pub fn move_start(range: GifRange, start_ms: i64, duration_ms: i64, max_ms: i64) -> GifRange {
        let start = coerce_i64(
            start_ms,
            (range.end_ms - max_ms).max(0),
            (range.end_ms - Self::MIN_MS).max(0),
        );
        Self::clamp(GifRange::new(start, range.end_ms), duration_ms, max_ms)
    }

    /// The end handle dragged to `end_ms`: the start stays.
    pub fn move_end(range: GifRange, end_ms: i64, duration_ms: i64, max_ms: i64) -> GifRange {
        let low = range.start_ms + Self::MIN_MS;
        let highest = (range.start_ms + max_ms).min(duration_ms).max(low);
        let end = coerce_i64(end_ms, low, highest);
        Self::clamp(GifRange::new(range.start_ms, end), duration_ms, max_ms)
    }

    // MARK: - Frames

    /// Order in which `count` pictures play: as they come, backwards, or there and back without
    /// repeating the two ends (`0 1 2 3 2 1`, so the loop is seamless).
    pub fn order(count: usize, effect: GifEffect) -> Vec<usize> {
        if count == 0 {
            return Vec::new();
        }
        let forward: Vec<usize> = (0..count).collect();
        match effect {
            GifEffect::Normal => forward,
            GifEffect::Reverse => forward.into_iter().rev().collect(),
            GifEffect::Boomerang => {
                let mut out = forward;
                if count > 2 {
                    for i in (1..=(count - 2)).rev() {
                        out.push(i);
                    }
                }
                out
            }
        }
    }

    /// Frames of a GIF made from a video.
    pub fn video_frames(range: GifRange, settings: &GifSettings) -> i32 {
        let out = Self::output_ms(range.duration_ms(), settings.speed, settings.effect);
        round_half_up_i32(out as f64 * settings.smooth.fps() as f64 / 1_000.0).max(1)
    }

    /// Times (ms) of `count` preview pictures spread over `range`, each in the middle of its
    /// share.
    pub fn preview_times(range: GifRange, count: usize) -> Vec<i64> {
        (0..count)
            .map(|i| range.start_ms + range.duration_ms() * (2 * i as i64 + 1) / (2 * count as i64))
            .collect()
    }

    /// Milliseconds each preview picture stays on screen so `count` of them last as long as the
    /// GIF's one play.
    pub fn preview_frame_ms(range: GifRange, count: usize, speed: GifSpeed) -> i64 {
        let c = count.max(1) as f64;
        round_half_up_i64(range.duration_ms() as f64 / speed.factor() as f64 / c).max(40)
    }

    // MARK: - Weight

    /// Rough weight of the GIF: frames × pixels × bytes per pixel. A video's frames look alike
    /// and the palette is shared, so they compress better than photos following each other; fewer
    /// colours make a lighter file.
    pub fn estimate_bytes(geometry: GifGeometry, frames: i32, colors: i32, photos: bool) -> i64 {
        let per_pixel =
            (if photos { 0.55 } else { 0.30 }) * (if colors <= 128 { 0.8 } else { 1.0 });
        round_half_up_i64(geometry.pixels() as f64 * frames.max(1) as f64 * per_pixel) + 1_024
    }

    // MARK: - Caption

    /// The caption as drawn: one line, no control characters, spaces collapsed, at most
    /// `CAPTION_MAX` characters.
    pub fn clean_caption(text: &str) -> String {
        let mut collapsed = String::with_capacity(text.len());
        let mut prev_space = false;
        for c in text.chars() {
            if c.is_control() || c.is_whitespace() {
                if !prev_space {
                    collapsed.push(' ');
                    prev_space = true;
                }
            } else {
                collapsed.push(c);
                prev_space = false;
            }
        }
        let taken: String = collapsed.trim().chars().take(Self::CAPTION_MAX).collect();
        taken.trim().to_string()
    }

    /// Starting text size of the caption (shrunk to fit the width when drawn): 12 % of the GIF's
    /// short side.
    pub fn caption_size(width: i32, height: i32) -> f32 {
        (width.min(height) as f32 * 0.12).max(10.0)
    }

    // MARK: - FFmpeg

    /// The colour chain shared by both sources: one palette for the whole GIF, frames only
    /// redrawn where they change.
    pub fn palette_chain(input: &str, colors: i32) -> String {
        format!(
            "{input} split[pa][pb];[pa]palettegen=max_colors={colors}:stats_mode=diff[pal];\
             [pb][pal]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle[gif]"
        )
    }

    /// Filter graph for a video: speed, frame rate, crop, size, effect, caption, palette.
    pub fn video_graph(geometry: GifGeometry, settings: &GifSettings, caption: bool) -> String {
        let c = geometry.crop;
        let speed_step = if settings.speed == GifSpeed::Normal {
            "setpts=PTS-STARTPTS".to_string()
        } else {
            format!(
                "setpts=(PTS-STARTPTS)/{}",
                Self::factor(settings.speed.factor())
            )
        };
        let steps = format!(
            "{speed_step},fps={},crop={}:{}:{}:{},scale={}:{}:flags=lanczos,setsar=1",
            settings.smooth.fps(),
            c.width,
            c.height,
            c.x,
            c.y,
            geometry.width,
            geometry.height,
        );
        let mut graph = format!("[0:v]{steps}");
        match settings.effect {
            GifEffect::Normal => graph.push_str("[v]"),
            GifEffect::Reverse => graph.push_str(",reverse[v]"),
            GifEffect::Boomerang => {
                graph.push_str(",split[fw][bw];[bw]reverse[rv];[fw][rv]concat=n=2:v=1:a=0[v]")
            }
        }
        let last = if caption {
            graph.push_str(";[1:v]format=rgba[cap];[v][cap]overlay=0:0:eof_action=repeat[t]");
            "[t]"
        } else {
            "[v]"
        };
        graph.push(';');
        graph.push_str(&Self::palette_chain(last, settings.size.colors()));
        graph
    }

    fn factor(f: f32) -> String {
        if f == (f as i32) as f32 {
            (f as i32).to_string()
        } else {
            format!("{f:.2}").trim_end_matches('0').to_string()
        }
    }

    /// FFmpeg arguments writing the passage `range` of the video `input` as the GIF `output`,
    /// with the transparent caption picture `caption` (drawn at the GIF's size) laid over it.
    /// Every path is absolute and inside `root`.
    pub fn video_args(
        root: &str,
        input: &str,
        caption: Option<&str>,
        output: &str,
        range: GifRange,
        geometry: GifGeometry,
        settings: &GifSettings,
    ) -> Result<Vec<String>, GulpError> {
        let all_inside = FfmpegArgs::is_inside(root, input)
            && FfmpegArgs::is_inside(root, output)
            && caption.is_none_or(|c| FfmpegArgs::is_inside(root, c));
        if !all_inside {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if output == input || caption == Some(output) {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        if range.duration_ms() <= 0 {
            return Err(GulpError::InvalidInput("Passage vide".into()));
        }
        let mut args: Vec<String> = [
            "-nostdin",
            "-hide_banner",
            "-y",
            "-nostats",
            "-progress",
            "pipe:1",
            "-protocol_whitelist",
            "file",
            "-format_whitelist",
            FfmpegArgs::FORMAT_WHITELIST,
            "-ss",
        ]
        .iter()
        .map(|s| (*s).to_string())
        .collect();
        args.push(Self::seconds(range.start_ms));
        args.push("-t".into());
        args.push(Self::seconds(range.duration_ms()));
        args.push("-i".into());
        args.push(input.to_string());
        if let Some(cap) = caption {
            args.extend(
                [
                    "-protocol_whitelist",
                    "file",
                    "-format_whitelist",
                    FfmpegArgs::FORMAT_WHITELIST,
                    "-f",
                    "image2",
                    "-pattern_type",
                    "none",
                    "-i",
                ]
                .iter()
                .map(|s| (*s).to_string()),
            );
            args.push(cap.to_string());
        }
        args.push("-filter_complex".into());
        args.push(Self::video_graph(geometry, settings, caption.is_some()));
        args.extend(
            ["-map", "[gif]", "-an", "-loop", "0", "-f", "gif"]
                .iter()
                .map(|s| (*s).to_string()),
        );
        args.push(output.to_string());
        Ok(args)
    }

    /// FFmpeg arguments turning the numbered pictures `pattern` ("…/frame%03d.png", already
    /// sized, ordered and captioned) into the GIF `output`, each shown `frame_ms`.
    pub fn photo_args(
        root: &str,
        pattern: &str,
        output: &str,
        frame_ms: i64,
        colors: i32,
    ) -> Result<Vec<String>, GulpError> {
        if !(FfmpegArgs::is_inside(root, pattern) && FfmpegArgs::is_inside(root, output)) {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if pattern == output {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        if frame_ms <= 0 {
            return Err(GulpError::InvalidInput("Durée vide".into()));
        }
        Ok(vec![
            "-nostdin".into(),
            "-hide_banner".into(),
            "-y".into(),
            "-nostats".into(),
            "-progress".into(),
            "pipe:1".into(),
            "-protocol_whitelist".into(),
            "file".into(),
            "-format_whitelist".into(),
            FfmpegArgs::FORMAT_WHITELIST.into(),
            "-f".into(),
            "image2".into(),
            "-start_number".into(),
            "1".into(),
            "-framerate".into(),
            format!("1000/{frame_ms}"),
            "-i".into(),
            pattern.to_string(),
            "-filter_complex".into(),
            Self::palette_chain("[0:v]", colors),
            "-map".into(),
            "[gif]".into(),
            "-loop".into(),
            "0".into(),
            "-f".into(),
            "gif".into(),
            output.to_string(),
        ])
    }

    /// "12.345" (FFmpeg seconds).
    pub fn seconds(ms: i64) -> String {
        let v = ms.max(0);
        format!("{}.{:03}", v / 1_000, v % 1_000)
    }

    /// "3,4 s", "12 s" (French decimal comma, tenths only under 10 s).
    pub fn short_duration(ms: i64) -> String {
        let tenths = round_half_up_i64(ms.max(0) as f64 / 100.0);
        if tenths < 100 && tenths % 10 != 0 {
            format!("{},{} s", tenths / 10, tenths % 10)
        } else {
            format!("{} s", (tenths + 5) / 10)
        }
    }

    /// "0:03.4" (minutes, seconds and tenths).
    pub fn timecode(ms: i64) -> String {
        let tenths = round_half_up_i64(ms.max(0) as f64 / 100.0);
        let s = tenths / 10;
        format!("{}:{:02}.{}", s / 60, s % 60, tenths % 10)
    }

    /// "chat qui saute (GIF).gif" from a video, "GIF 14-10-2026 21h05.gif" from photos.
    pub fn output_name(
        source_name: Option<&str>,
        day: i32,
        month: i32,
        year: i32,
        hour: i32,
        minute: i32,
    ) -> String {
        let base = source_name.and_then(|s| {
            let sanitized = safe_names::sanitize_default(s);
            let b = safe_names::base_of(&sanitized);
            if b.trim().is_empty() {
                None
            } else {
                Some(b.to_string())
            }
        });
        let Some(base) = base else {
            return format!("GIF {day:02}-{month:02}-{year:04} {hour:02}h{minute:02}.gif");
        };
        let suffix = " (GIF).gif";
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let head: String = base.chars().take(keep).collect();
        head + suffix
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/user/0/app/cache/gulp-work";

    fn has_all(args: &[String], items: &[&str]) -> bool {
        items.iter().all(|i| args.iter().any(|a| a == i))
    }

    #[test]
    fn original_shape_keeps_the_whole_picture_and_shrinks_the_longest_side() {
        let g = GifPlan::geometry(1920, 1080, GifShape::Original, 480);
        assert_eq!(g.crop, GifCrop::new(0, 0, 1920, 1080));
        assert_eq!(g.width, 480);
        assert_eq!(g.height, 270);
    }

    #[test]
    fn square_and_portrait_crop_the_centre() {
        let square = GifPlan::geometry(1920, 1080, GifShape::Square, 480);
        assert_eq!(square.crop, GifCrop::new(420, 0, 1080, 1080));
        assert_eq!((square.width, square.height), (480, 480));

        let portrait = GifPlan::geometry(1080, 1920, GifShape::Portrait, 640);
        assert_eq!(portrait.crop.width, 1080);
        assert_eq!(portrait.crop.height, 1350);
        assert_eq!(portrait.crop.y, (1920 - 1350) / 2);
        assert_eq!((portrait.width, portrait.height), (512, 640));
    }

    #[test]
    fn never_enlarges_a_small_video_and_keeps_even_sides() {
        let g = GifPlan::geometry(301, 199, GifShape::Original, 640);
        assert_eq!(g.width, 300);
        assert_eq!(g.height, 198);
    }

    #[test]
    fn photo_geometry_uses_the_first_photo_proportions_at_full_side() {
        let g = GifPlan::photo_geometry(240, 320, GifShape::Original, 480);
        assert_eq!((g.width, g.height), (360, 480));
        let sq = GifPlan::photo_geometry(240, 320, GifShape::Square, 480);
        assert_eq!((sq.width, sq.height), (480, 480));
    }

    #[test]
    fn boomerang_doubles_and_speed_divides_the_output() {
        assert_eq!(
            GifPlan::output_ms(3_000, GifSpeed::Normal, GifEffect::Normal),
            3_000
        );
        assert_eq!(
            GifPlan::output_ms(3_000, GifSpeed::Half, GifEffect::Normal),
            6_000
        );
        assert_eq!(
            GifPlan::output_ms(3_000, GifSpeed::Double, GifEffect::Boomerang),
            3_000
        );
        assert_eq!(
            GifPlan::output_ms(3_000, GifSpeed::Fast, GifEffect::Reverse),
            2_000
        );
    }

    #[test]
    fn max_source_follows_the_memory_budget_and_the_caps() {
        let small = GifPlan::geometry(1920, 1080, GifShape::Original, 320);
        // 320 × 180 at 12 i/s fits 15 s easily.
        assert_eq!(
            GifPlan::max_source_ms(
                small,
                GifSmooth::Normal,
                GifSpeed::Normal,
                GifEffect::Normal
            ),
            GifPlan::MAX_SOURCE_MS
        );
        // Slow motion doubles the output: 30 s of GIF is 15 s of video at ×0,5... capped by 30 s of output.
        assert_eq!(
            GifPlan::max_source_ms(small, GifSmooth::Normal, GifSpeed::Half, GifEffect::Normal),
            15_000
        );
        assert_eq!(
            GifPlan::max_source_ms(
                small,
                GifSmooth::Normal,
                GifSpeed::Half,
                GifEffect::Boomerang
            ),
            7_500
        );
        // 640 × 640 at 20 i/s: 40 M / 409 600 = 97 frames = 4,85 s.
        let big = GifPlan::geometry(1080, 1080, GifShape::Square, 640);
        assert_eq!(
            GifPlan::max_source_ms(big, GifSmooth::Smooth, GifSpeed::Normal, GifEffect::Normal),
            4_800
        );
        assert_eq!(
            GifPlan::max_source_ms(
                big,
                GifSmooth::Smooth,
                GifSpeed::Normal,
                GifEffect::Boomerang
            ),
            2_400
        );
        // Every case leaves at least the shortest passage.
        let huge = GifGeometry::new(GifCrop::new(0, 0, 8000, 8000), 8000, 8000);
        assert_eq!(
            GifPlan::max_source_ms(
                huge,
                GifSmooth::Smooth,
                GifSpeed::Normal,
                GifEffect::Boomerang
            ),
            GifPlan::MIN_MS
        );
    }

    #[test]
    fn passage_stays_inside_the_video_and_the_limit() {
        assert_eq!(GifPlan::initial(60_000, 15_000), GifRange::new(0, 3_000));
        assert_eq!(GifPlan::initial(2_000, 15_000), GifRange::new(0, 2_000));
        assert_eq!(GifPlan::initial(60_000, 2_400), GifRange::new(0, 2_400));
        assert_eq!(
            GifPlan::clamp(GifRange::new(10_000, 40_000), 60_000, 5_000),
            GifRange::new(10_000, 15_000)
        );
        assert_eq!(
            GifPlan::clamp(GifRange::new(70_000, 80_000), 60_000, 5_000),
            GifRange::new(59_500, 60_000)
        );
    }

    #[test]
    fn handles_keep_the_minimum_and_the_maximum() {
        let r = GifRange::new(10_000, 13_000);
        assert_eq!(
            GifPlan::move_start(r, 12_900, 60_000, 5_000),
            GifRange::new(12_500, 13_000)
        );
        assert_eq!(
            GifPlan::move_start(r, 0, 60_000, 5_000),
            GifRange::new(8_000, 13_000)
        );
        assert_eq!(
            GifPlan::move_end(r, 50_000, 60_000, 5_000),
            GifRange::new(10_000, 15_000)
        );
        assert_eq!(
            GifPlan::move_end(r, 9_000, 60_000, 5_000),
            GifRange::new(10_000, 10_500)
        );
    }

    #[test]
    fn frames_play_forward_backward_or_there_and_back() {
        assert_eq!(GifPlan::order(4, GifEffect::Normal), vec![0, 1, 2, 3]);
        assert_eq!(GifPlan::order(4, GifEffect::Reverse), vec![3, 2, 1, 0]);
        assert_eq!(
            GifPlan::order(4, GifEffect::Boomerang),
            vec![0, 1, 2, 3, 2, 1]
        );
        assert_eq!(GifPlan::order(2, GifEffect::Boomerang), vec![0, 1]);
        assert_eq!(GifPlan::order(0, GifEffect::Boomerang), Vec::<usize>::new());
    }

    #[test]
    fn video_frames_and_preview_timing() {
        let settings = GifSettings {
            smooth: GifSmooth::Normal,
            speed: GifSpeed::Half,
            effect: GifEffect::Boomerang,
            ..GifSettings::default()
        };
        // 2 s at ×0,5 = 4 s, there and back = 8 s, 12 i/s.
        assert_eq!(
            GifPlan::video_frames(GifRange::new(0, 2_000), &settings),
            96
        );
        assert_eq!(
            GifPlan::preview_times(GifRange::new(1_000, 3_000), 4),
            vec![1_250, 1_750, 2_250, 2_750]
        );
        assert_eq!(
            GifPlan::preview_frame_ms(GifRange::new(1_000, 3_000), 4, GifSpeed::Half),
            1_000
        );
    }

    #[test]
    fn estimate_grows_with_pixels_frames_and_colours() {
        let g = GifPlan::geometry(1920, 1080, GifShape::Original, 480);
        let base = GifPlan::estimate_bytes(g, 36, 256, false);
        assert!((1_000_000..=1_600_000).contains(&base));
        assert!(GifPlan::estimate_bytes(g, 36, 128, false) < base);
        assert!(GifPlan::estimate_bytes(g, 72, 256, false) > base);
        assert!(GifPlan::estimate_bytes(g, 36, 256, true) > base);
    }

    #[test]
    fn caption_is_one_clean_short_line() {
        assert_eq!(
            GifPlan::clean_caption("  Quand le\ncafé \t fait   effet "),
            "Quand le café fait effet"
        );
        assert_eq!(
            GifPlan::clean_caption(&"x".repeat(100)).chars().count(),
            GifPlan::CAPTION_MAX
        );
        assert_eq!(GifPlan::clean_caption("\n\t "), "");
        assert!((GifPlan::caption_size(480, 480) - 57.6).abs() < 0.01);
    }

    #[test]
    fn video_graph_chains_speed_crop_effect_caption_and_palette() {
        let g = GifPlan::geometry(1920, 1080, GifShape::Square, 480);
        let graph = GifPlan::video_graph(
            g,
            &GifSettings {
                speed: GifSpeed::Double,
                effect: GifEffect::Boomerang,
                smooth: GifSmooth::Smooth,
                size: GifSize::Medium,
                ..GifSettings::default()
            },
            true,
        );
        assert!(graph.starts_with(
            "[0:v]setpts=(PTS-STARTPTS)/2,fps=20,crop=1080:1080:420:0,scale=480:480:flags=lanczos,setsar=1"
        ));
        assert!(graph.contains("split[fw][bw];[bw]reverse[rv];[fw][rv]concat=n=2:v=1:a=0[v]"));
        assert!(graph.contains("[v][cap]overlay=0:0:eof_action=repeat[t];[t] split[pa][pb]"));
        assert!(graph.contains("palettegen=max_colors=256:stats_mode=diff"));
        assert!(graph.ends_with("paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle[gif]"));

        let plain = GifPlan::video_graph(
            g,
            &GifSettings {
                speed: GifSpeed::Fast,
                size: GifSize::Small,
                ..GifSettings::default()
            },
            false,
        );
        assert!(plain.starts_with("[0:v]setpts=(PTS-STARTPTS)/1.5,"));
        assert!(plain.contains("[v];[v] split"));
        assert!(plain.contains("max_colors=128"));
        assert!(!plain.contains("reverse"));
        assert!(!plain.contains("overlay"));

        let rev = GifPlan::video_graph(
            g,
            &GifSettings {
                effect: GifEffect::Reverse,
                ..GifSettings::default()
            },
            false,
        );
        assert!(rev.contains("setsar=1,reverse[v]"));
    }

    #[test]
    fn video_args_seek_before_the_input_and_stay_in_the_work_dir() {
        let g = GifPlan::geometry(1280, 720, GifShape::Original, 480);
        let input_path = format!("{ROOT}/a/input.mp4");
        let caption_path = format!("{ROOT}/a/caption.png");
        let output_path = format!("{ROOT}/a/out/output.gif");
        let args = GifPlan::video_args(
            ROOT,
            &input_path,
            Some(&caption_path),
            &output_path,
            GifRange::new(1_500, 4_000),
            g,
            &GifSettings::default(),
        )
        .unwrap();
        let input = args.iter().position(|a| a == &input_path).unwrap();
        assert_eq!(args[input - 1], "-i");
        assert_eq!(&args[input - 5..input - 1], ["-ss", "1.500", "-t", "2.500"]);
        assert!(has_all(&args, &["-pattern_type", "none", &caption_path]));
        assert_eq!(
            &args[args.len() - 8..],
            [
                "-map",
                "[gif]",
                "-an",
                "-loop",
                "0",
                "-f",
                "gif",
                &output_path
            ]
        );
        assert!(GifPlan::video_args(
            ROOT,
            "/sdcard/x.mp4",
            None,
            &format!("{ROOT}/a/o.gif"),
            GifRange::new(0, 1_000),
            g,
            &GifSettings::default(),
        )
        .is_err());
        assert!(GifPlan::video_args(
            ROOT,
            &format!("{ROOT}/a/x.mp4"),
            None,
            &format!("{ROOT}/a/x.mp4"),
            GifRange::new(0, 1_000),
            g,
            &GifSettings::default(),
        )
        .is_err());
        assert!(GifPlan::video_args(
            ROOT,
            &format!("{ROOT}/a/x.mp4"),
            None,
            &format!("{ROOT}/a/o.gif"),
            GifRange::new(1_000, 1_000),
            g,
            &GifSettings::default(),
        )
        .is_err());
    }

    #[test]
    fn photo_args_read_the_numbered_frames_at_the_pace() {
        let pattern = format!("{ROOT}/b/frame%03d.png");
        let out = format!("{ROOT}/b/out/output.gif");
        let args = GifPlan::photo_args(ROOT, &pattern, &out, 400, 256).unwrap();
        assert!(has_all(
            &args,
            &["-start_number", "1", "-framerate", "1000/400", &pattern]
        ));
        assert!(args.iter().any(|a| {
            a == "[0:v] split[pa][pb];[pa]palettegen=max_colors=256:stats_mode=diff[pal];\
                  [pb][pal]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle[gif]"
        }));
        assert_eq!(args.last().unwrap(), &out);
        assert!(GifPlan::photo_args(
            ROOT,
            &format!("{ROOT}/../frame%03d.png"),
            &format!("{ROOT}/b/o.gif"),
            400,
            256
        )
        .is_err());
    }

    #[test]
    fn names_and_durations() {
        assert_eq!(
            GifPlan::output_name(Some("chat qui saute.mp4"), 14, 10, 2026, 21, 5),
            "chat qui saute (GIF).gif"
        );
        assert_eq!(
            GifPlan::output_name(None, 14, 10, 2026, 21, 5),
            "GIF 14-10-2026 21h05.gif"
        );
        assert_eq!(GifPlan::short_duration(3_400), "3,4 s");
        assert_eq!(GifPlan::short_duration(3_000), "3 s");
        assert_eq!(GifPlan::short_duration(12_300), "12 s");
        assert_eq!(GifPlan::short_duration(150), "0,2 s");
        assert_eq!(GifPlan::timecode(62_500), "1:02.5");
        assert_eq!(GifPlan::seconds(1_050), "1.050");
    }
}
