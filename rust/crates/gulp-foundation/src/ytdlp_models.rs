//! yt-dlp JSON parsing, quality selection, and CLI argument construction mirroring `core/Models.kt`.

use std::collections::{BTreeMap, HashSet};
use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::error::GulpError;
use crate::fmt;
use crate::links::{self, Platform};

/// Options shared by every yt-dlp invocation: no user config or plugins can alter behavior.
pub const COMMON_ARGUMENTS: &[&str] = &["--ignore-config", "--no-plugin-dirs"];

/// Python-compatible regex passed to yt-dlp `--replace-in-metadata` to strip Facebook counters
/// (`"9.8K views · 341 reactions | Title"`).
pub const FACEBOOK_COUNTERS: &str = r"(?i)^(?:[\d.,]+\s?[KMB]?\s(?:views?|reactions?|comments?|shares?|plays?)\s*·?\s*)+\|\s*(?=\S)";

const VIDEO_EXTENSIONS: &[&str] = &[
    "mp4",
    "m4v",
    "mov",
    "webm",
    "mkv",
    "flv",
    "avi",
    "ts",
    "3gp",
    "mpg",
    "mpeg",
    "ogv",
    "wmv",
    "unknown_video",
];

const IMAGE_EXTENSIONS: &[&str] = &[
    "jpg", "jpeg", "png", "gif", "webp", "heic", "avif", "bmp", "svg",
];

fn facebook_counters_prefix_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)^(?:[\d.,]+\s?[KMB]?\s(?:views?|reactions?|comments?|shares?|plays?)\s*·?\s*)+\|\s*")
            .expect("valid facebook counter regex")
    })
}

/// Strips leading Facebook counter prefixes when followed by non-whitespace title text
/// (implements the `(?=\S)` lookahead from [`FACEBOOK_COUNTERS`] without backtracking regexes).
pub fn strip_facebook_counters(title: &str) -> String {
    if let Some(m) = facebook_counters_prefix_regex().find(title) {
        let rest = &title[m.end()..];
        if rest.chars().next().is_some_and(|c| !c.is_whitespace()) {
            return rest.to_string();
        }
    }
    title.to_string()
}

fn json_str(obj: &serde_json::Map<String, Value>, key: &str) -> Option<String> {
    match obj.get(key)? {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        Value::Bool(b) => Some(b.to_string()),
        _ => None,
    }
}

fn json_num(obj: &serde_json::Map<String, Value>, key: &str) -> Option<f64> {
    match obj.get(key)? {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.parse::<f64>().ok(),
        _ => None,
    }
}

fn last_thumbnail(obj: &serde_json::Map<String, Value>) -> Option<String> {
    let thumbs = obj.get("thumbnails")?.as_array()?;
    for item in thumbs.iter().rev() {
        if let Some(map) = item.as_object() {
            if let Some(url) = json_str(map, "url") {
                return Some(url);
            }
        }
    }
    None
}

/// One stream format reported by yt-dlp.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VideoFormat {
    pub format_id: String,
    pub ext: Option<String>,
    pub vcodec: Option<String>,
    pub acodec: Option<String>,
    pub width: Option<i32>,
    pub height: Option<i32>,
    pub fps: Option<f64>,
    pub tbr: Option<f64>,
    pub filesize: Option<f64>,
    pub dynamic_range: Option<String>,
}

impl VideoFormat {
    /// True if this stream carries video (falls back to height or extension for direct links).
    pub fn has_video(&self) -> bool {
        if self.ext.as_deref() == Some("mhtml") {
            return false;
        }
        if let Some(vcodec) = self.vcodec.as_deref() {
            vcodec != "none"
        } else {
            self.height.is_some()
                || self
                    .ext
                    .as_deref()
                    .is_some_and(|e| VIDEO_EXTENSIONS.contains(&e))
        }
    }

    /// True if `acodec` explicitly indicates an audio stream.
    pub fn has_audio(&self) -> bool {
        self.acodec.as_deref().is_some_and(|a| a != "none")
    }

    /// False only when known to be silent (`acodec == "none"`).
    pub fn may_have_audio(&self) -> bool {
        self.acodec.as_deref() != Some("none")
    }

    /// True if `dynamic_range` is present and not `"SDR"` (case-insensitive).
    pub fn is_hdr(&self) -> bool {
        self.dynamic_range
            .as_deref()
            .is_some_and(|dr| !dr.eq_ignore_ascii_case("SDR"))
    }

    fn from_map(obj: &serde_json::Map<String, Value>, fallback_id: String) -> Self {
        Self {
            format_id: json_str(obj, "format_id").unwrap_or(fallback_id),
            ext: json_str(obj, "ext"),
            vcodec: json_str(obj, "vcodec"),
            acodec: json_str(obj, "acodec"),
            width: json_num(obj, "width").map(|n| n as i32),
            height: json_num(obj, "height").map(|n| n as i32),
            fps: json_num(obj, "fps"),
            tbr: json_num(obj, "tbr"),
            filesize: json_num(obj, "filesize").or_else(|| json_num(obj, "filesize_approx")),
            dynamic_range: json_str(obj, "dynamic_range"),
        }
    }
}

/// Parsed metadata for a single video returned by yt-dlp `--dump-json`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VideoInfo {
    pub id: String,
    pub title: String,
    pub uploader: Option<String>,
    pub duration: Option<f64>,
    pub thumbnail: Option<String>,
    pub view_count: Option<f64>,
    pub webpage_url: Option<String>,
    pub formats: Vec<VideoFormat>,
}

impl VideoInfo {
    /// Parses a yt-dlp JSON object string into [`VideoInfo`].
    pub fn from_json(json: &str) -> Result<Self, GulpError> {
        let value: Value =
            serde_json::from_str(json).map_err(|e| GulpError::ParseError(e.to_string()))?;
        let obj = value
            .as_object()
            .ok_or_else(|| GulpError::ParseError("JSON root is not an object".to_string()))?;
        Ok(Self::from_map(obj))
    }

    fn from_map(obj: &serde_json::Map<String, Value>) -> Self {
        let mut formats = Vec::new();
        if let Some(arr) = obj.get("formats").and_then(Value::as_array) {
            for (idx, item) in arr.iter().enumerate() {
                if let Some(map) = item.as_object() {
                    formats.push(VideoFormat::from_map(map, format!("fmt-{idx}")));
                }
            }
        }
        if formats.is_empty()
            && json_str(obj, "url").is_some()
            && !json_str(obj, "ext")
                .as_deref()
                .is_some_and(|e| IMAGE_EXTENSIONS.contains(&e))
        {
            formats.push(VideoFormat::from_map(obj, "fmt-0".to_string()));
        }

        let raw_title = json_str(obj, "title")
            .or_else(|| json_str(obj, "fulltitle"))
            .unwrap_or_else(|| "Sans titre".to_string());
        let from_facebook = json_str(obj, "extractor_key")
            .as_deref()
            .is_some_and(|k| k.starts_with("Facebook"));
        let title = if from_facebook {
            strip_facebook_counters(&raw_title)
        } else {
            raw_title
        };

        Self {
            id: json_str(obj, "id").unwrap_or_default(),
            title,
            uploader: json_str(obj, "channel").or_else(|| json_str(obj, "uploader")),
            duration: json_num(obj, "duration"),
            thumbnail: json_str(obj, "thumbnail").or_else(|| last_thumbnail(obj)),
            view_count: json_num(obj, "view_count"),
            webpage_url: json_str(obj, "webpage_url"),
            formats,
        }
    }

    /// Highest-bitrate audio-only format, if any.
    pub fn best_audio(&self) -> Option<&VideoFormat> {
        self.formats
            .iter()
            .filter(|f| f.has_audio() && !f.has_video())
            .max_by(|a, b| a.tbr.unwrap_or(0.0).total_cmp(&b.tbr.unwrap_or(0.0)))
    }

    /// Estimated byte size of `format` from `filesize` or `tbr * duration`.
    pub fn estimated_size(&self, format: &VideoFormat) -> Option<f64> {
        if let Some(fs) = format.filesize.filter(|&v| v > 0.0) {
            return Some(fs);
        }
        let tbr = format.tbr?;
        let duration = self.duration?;
        Some(tbr * 1000.0 / 8.0 * duration)
    }

    /// Estimated byte size of [`Self::best_audio`].
    pub fn audio_estimated_size(&self) -> Option<f64> {
        self.best_audio().and_then(|f| self.estimated_size(f))
    }

    /// Deduplicated quality choices sorted highest-first, mirroring `VideoInfo.qualityOptions`.
    pub fn quality_options(&self) -> Vec<QualityOption> {
        let audio_size = self.audio_estimated_size().unwrap_or(0.0);
        let sized: Vec<&VideoFormat> = self
            .formats
            .iter()
            .filter(|f| f.has_video() && f.height.is_some())
            .collect();
        let with_sound: Vec<&VideoFormat> = if self.best_audio().is_some() {
            sized.clone()
        } else {
            sized
                .iter()
                .copied()
                .filter(|f| f.may_have_audio())
                .collect()
        };

        let offered: Vec<&VideoFormat> = if !with_sound.is_empty() {
            with_sound
        } else if self
            .formats
            .iter()
            .any(|f| f.has_video() && f.height.is_none() && f.may_have_audio())
        {
            Vec::new()
        } else {
            sized
        };

        let mut grouped: BTreeMap<i32, Vec<&VideoFormat>> = BTreeMap::new();
        for f in offered {
            grouped.entry(f.height.unwrap_or(0)).or_default().push(f);
        }

        let mut by_height: Vec<QualityOption> = grouped
            .into_iter()
            .rev()
            .map(|(height, group)| {
                let best = group
                    .iter()
                    .copied()
                    .max_by(|a, b| a.tbr.unwrap_or(0.0).total_cmp(&b.tbr.unwrap_or(0.0)));
                let width = group.iter().filter_map(|f| f.width).max().unwrap_or(height);
                let fps = group
                    .iter()
                    .filter_map(|f| f.fps)
                    .fold(0.0_f64, f64::max)
                    .round() as i32;
                let size = best.and_then(|b| {
                    self.estimated_size(b)
                        .map(|s| s + if b.has_audio() { 0.0 } else { audio_size })
                });
                QualityOption {
                    height: Some(height),
                    display_p: width.min(height),
                    max_fps: fps,
                    hdr: group.iter().any(|f| f.is_hdr()),
                    estimated_size: size,
                }
            })
            .collect();

        if !by_height.is_empty() {
            return by_height;
        }

        let mut unsized_formats: Vec<&VideoFormat> = self
            .formats
            .iter()
            .filter(|f| f.has_video() && f.may_have_audio())
            .collect();
        if unsized_formats.is_empty() {
            unsized_formats = self.formats.iter().filter(|f| f.has_video()).collect();
        }
        if unsized_formats.is_empty() {
            return Vec::new();
        }
        let best = unsized_formats
            .iter()
            .copied()
            .max_by(|a, b| a.tbr.unwrap_or(0.0).total_cmp(&b.tbr.unwrap_or(0.0)));
        let size = best.and_then(|b| {
            self.estimated_size(b)
                .map(|s| s + if b.has_audio() { 0.0 } else { audio_size })
        });
        by_height.push(QualityOption {
            height: None,
            display_p: 0,
            max_fps: 0,
            hdr: false,
            estimated_size: size,
        });
        by_height
    }
}

/// One item in a playlist or Instagram carousel.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PlaylistEntry {
    pub id: String,
    pub title: String,
    pub url: Option<String>,
    pub position: i32,
    pub duration: Option<f64>,
    pub thumbnail: Option<String>,
}

impl PlaylistEntry {
    /// True for private, deleted, or unavailable playlist placeholders.
    pub fn is_unavailable(&self) -> bool {
        matches!(
            self.title.to_ascii_lowercase().as_str(),
            "[private video]" | "[deleted video]" | "[unavailable video]"
        )
    }
}

/// Parsed playlist / carousel metadata returned by yt-dlp `--flat-playlist --dump-single-json`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PlaylistInfo {
    pub id: String,
    pub title: String,
    pub uploader: Option<String>,
    pub source_url: String,
    pub entries: Vec<PlaylistEntry>,
}

impl PlaylistInfo {
    /// Parses yt-dlp playlist JSON into [`PlaylistInfo`].
    pub fn from_json(json: &str, source_url: &str) -> Result<Self, GulpError> {
        let value: Value =
            serde_json::from_str(json).map_err(|e| GulpError::ParseError(e.to_string()))?;
        let obj = value
            .as_object()
            .ok_or_else(|| GulpError::ParseError("JSON root is not an object".to_string()))?;

        let mut seen = HashSet::new();
        let mut entries = Vec::new();
        if let Some(arr) = obj.get("entries").and_then(Value::as_array) {
            for (index, item) in arr.iter().enumerate() {
                let Some(e) = item.as_object() else {
                    continue;
                };
                let ie_key = json_str(e, "ie_key");
                if json_str(e, "_type").as_deref() == Some("playlist")
                    || ie_key.as_deref() == Some("YoutubeTab")
                {
                    continue;
                }
                let id = json_str(e, "id")
                    .or_else(|| json_str(e, "url"))
                    .unwrap_or_else(|| format!("item-{index}"));
                if !seen.insert(id.clone()) {
                    continue;
                }
                let is_youtube = ie_key.as_deref() == Some("Youtube");
                let entry_type = json_str(e, "_type");
                let watch_url = format!("https://www.youtube.com/watch?v={id}");
                let direct = if matches!(entry_type.as_deref(), Some("url" | "url_transparent")) {
                    json_str(e, "url")
                        .filter(|u| u.starts_with("http"))
                        .or_else(|| is_youtube.then_some(watch_url))
                } else if is_youtube {
                    Some(watch_url)
                } else {
                    None
                };
                let thumbnail = if is_youtube && json_str(e, "id").is_some() {
                    Some(format!("https://i.ytimg.com/vi/{id}/mqdefault.jpg"))
                } else {
                    json_str(e, "thumbnail").or_else(|| last_thumbnail(e))
                };
                let title = json_str(e, "title")
                    .or_else(|| direct.clone())
                    .unwrap_or_else(|| format!("Élément {}", index + 1));
                entries.push(PlaylistEntry {
                    id,
                    title,
                    url: direct,
                    position: (index + 1) as i32,
                    duration: json_num(e, "duration"),
                    thumbnail,
                });
            }
        }

        Ok(Self {
            id: json_str(obj, "id").unwrap_or_default(),
            title: json_str(obj, "title").unwrap_or_else(|| "Playlist".to_string()),
            uploader: json_str(obj, "channel").or_else(|| json_str(obj, "uploader")),
            source_url: json_str(obj, "webpage_url").unwrap_or_else(|| source_url.to_string()),
            entries,
        })
    }
}

/// Fixed quality ladder used for playlists.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaylistQuality {
    pub height: Option<i32>,
}

impl PlaylistQuality {
    pub fn ladder() -> Vec<Self> {
        [
            None,
            Some(2160),
            Some(1440),
            Some(1080),
            Some(720),
            Some(480),
            Some(360),
        ]
        .into_iter()
        .map(|height| Self { height })
        .collect()
    }

    pub fn title(self) -> String {
        match self.height {
            Some(h) => format!("{h}p"),
            None => "Max".to_string(),
        }
    }

    pub fn badge(self) -> &'static str {
        match self.height {
            None => "MAX",
            Some(h) if h >= 2160 => "4K",
            Some(h) if h >= 1440 => "2K",
            Some(h) if h >= 1080 => "Full HD",
            Some(h) if h >= 720 => "HD",
            Some(_) => "SD",
        }
    }

    pub fn detail(self) -> &'static str {
        if self.height.is_none() {
            "Meilleure qualité"
        } else {
            "Ou la meilleure en dessous"
        }
    }

    pub fn summary_label(self) -> String {
        match self.height {
            Some(h) => format!("≤ {h}p"),
            None => "Max".to_string(),
        }
    }
}

/// One selectable video quality derived from [`VideoInfo::quality_options`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct QualityOption {
    pub height: Option<i32>,
    pub display_p: i32,
    pub max_fps: i32,
    pub hdr: bool,
    pub estimated_size: Option<f64>,
}

impl QualityOption {
    pub fn label(&self) -> String {
        if self.height.is_none() {
            "Max".to_string()
        } else {
            format!("{}p", self.display_p)
        }
    }

    pub fn badge(&self) -> &'static str {
        if self.height.is_none() {
            "Original"
        } else if self.display_p >= 4320 {
            "8K"
        } else if self.display_p >= 2160 {
            "4K"
        } else if self.display_p >= 1440 {
            "2K"
        } else if self.display_p >= 1080 {
            "Full HD"
        } else if self.display_p >= 720 {
            "HD"
        } else {
            "SD"
        }
    }

    pub fn detail(&self) -> String {
        let mut parts = Vec::new();
        if self.max_fps > 0 {
            parts.push(format!("{} fps", self.max_fps));
        }
        if self.hdr {
            parts.push("HDR".to_string());
        }
        if let Some(size) = self.estimated_size {
            parts.push(format!("~{}", fmt::bytes_si(size)));
        }
        if parts.is_empty() {
            "—".to_string()
        } else {
            parts.join(" · ")
        }
    }
}

/// Video + audio vs audio-only download mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum MediaMode {
    Video,
    Audio,
}

impl MediaMode {
    pub fn title(self) -> &'static str {
        match self {
            Self::Video => "Vidéo + son",
            Self::Audio => "Audio seul",
        }
    }
}

/// Output video container preference.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum VideoContainer {
    Mp4,
    Compat,
    Mkv,
}

impl VideoContainer {
    pub fn title(self) -> &'static str {
        match self {
            Self::Mp4 => "MP4",
            Self::Compat => "MP4 · H.264",
            Self::Mkv => "MKV",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            Self::Mp4 => "Qualité maximale (VP9 / AV1 au-delà de 1080p).",
            Self::Compat => "Lisible partout, même sur les vieux téléphones (souvent ≤ 1080p).",
            Self::Mkv => "Qualité maximale — conteneur le plus flexible.",
        }
    }

    pub fn file_extension(self) -> &'static str {
        match self {
            Self::Mp4 | Self::Compat => "mp4",
            Self::Mkv => "mkv",
        }
    }
}

/// Output audio extraction format preference.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum AudioFormat {
    M4a,
    Mp3,
    Opus,
    Flac,
}

impl AudioFormat {
    pub fn title(self) -> &'static str {
        match self {
            Self::M4a => "M4A",
            Self::Mp3 => "MP3",
            Self::Opus => "Opus",
            Self::Flac => "FLAC",
        }
    }

    pub fn badge(self) -> &'static str {
        match self {
            Self::M4a => "AAC",
            Self::Mp3 => "V0",
            Self::Opus => "Original",
            Self::Flac => "Lossless",
        }
    }

    pub fn subtitle(self) -> &'static str {
        match self {
            Self::M4a => "Compatible partout",
            Self::Mp3 => "Compatible partout, haute qualité",
            Self::Opus => "Flux d'origine, sans réencodage",
            Self::Flac => "Sans perte, fichier plus lourd",
        }
    }

    pub fn ext(self) -> &'static str {
        match self {
            Self::M4a => "m4a",
            Self::Mp3 => "mp3",
            Self::Opus => "opus",
            Self::Flac => "flac",
        }
    }
}

/// Parameters of a yt-dlp download job.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DownloadRequest {
    pub url: String,
    pub mode: MediaMode,
    pub height: Option<i32>,
    pub quality_label: String,
    pub container: VideoContainer,
    pub audio_format: AudioFormat,
    pub embed_thumbnail: bool,
    pub embed_metadata: bool,
    pub embed_chapters: bool,
    pub subtitles: bool,
    pub subtitle_langs: String,
    pub playlist_item: Option<i32>,
}

impl DownloadRequest {
    pub fn summary(&self) -> String {
        match self.mode {
            MediaMode::Video => format!("{} · {}", self.quality_label, self.container.title()),
            MediaMode::Audio => format!("Audio · {}", self.audio_format.title()),
        }
    }

    /// Builds the exact yt-dlp argv array matching `DownloadRequest.arguments`.
    pub fn arguments(&self, output_dir: &str) -> Vec<String> {
        let mut args: Vec<String> = COMMON_ARGUMENTS.iter().map(|s| (*s).to_string()).collect();
        args.extend(
            [
                "--newline",
                "--progress",
                "--no-colors",
                "--no-mtime",
                "--no-simulate",
            ]
            .into_iter()
            .map(str::to_string),
        );
        if let Some(item) = self.playlist_item {
            args.push("--yes-playlist".to_string());
            args.push("--playlist-items".to_string());
            args.push(item.to_string());
        } else {
            args.push("--no-playlist".to_string());
        }
        args.extend(
            [
                "--concurrent-fragments",
                "4",
                "--progress-template",
                "download:[PROG]%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s|%(info.format_id)s|%(info.vcodec)s|%(info.acodec)s",
                "--progress-template",
                "postprocess:[POST]%(progress.postprocessor)s|%(progress.status)s",
                "--print",
                "video:[FMT]%(format_id)s",
                "--print",
                "after_move:[FILE]%(filepath)s",
            ]
            .into_iter()
            .map(str::to_string),
        );

        match self.mode {
            MediaMode::Audio => {
                let selector = if self.audio_format == AudioFormat::M4a {
                    "ba[ext=m4a]/ba/b"
                } else {
                    "ba/b"
                };
                args.extend(
                    [
                        "-f",
                        selector,
                        "-x",
                        "--audio-format",
                        self.audio_format.ext(),
                        "--audio-quality",
                        "0",
                        "-o",
                        "%(title).150B.%(ext)s",
                    ]
                    .into_iter()
                    .map(str::to_string),
                );
            }
            MediaMode::Video => {
                let h = self
                    .height
                    .map(|val| format!("[height<={val}]"))
                    .unwrap_or_default();
                let selector = match self.container {
                    VideoContainer::Mp4 => {
                        format!("bv*{h}+ba[ext=m4a]/bv*{h}+ba/b{h}/bv*+ba/b")
                    }
                    VideoContainer::Mkv => format!("bv*{h}+ba/b{h}/bv*+ba/b"),
                    VideoContainer::Compat => format!(
                        "bv*[vcodec^=avc]{h}+ba[ext=m4a]/b[ext=mp4]{h}/bv*{h}+ba[ext=m4a]/bv*{h}+ba/b{h}/bv*+ba/b"
                    ),
                };
                args.push("-f".to_string());
                args.push(selector);
                args.push("--merge-output-format".to_string());
                args.push(self.container.file_extension().to_string());
                args.push("-o".to_string());
                args.push("%(title).150B%(height& [{}p]|)s.%(ext)s".to_string());
                if self.embed_chapters {
                    args.push("--embed-chapters".to_string());
                }
                if self.subtitles {
                    let langs = self.subtitle_langs.trim();
                    let langs = if langs.is_empty() { "fr,en" } else { langs };
                    args.push("--write-subs".to_string());
                    args.push("--sub-langs".to_string());
                    args.push(langs.to_string());
                    args.push("--embed-subs".to_string());
                }
            }
        }

        if links::platform(Some(&self.url)) == Platform::Facebook {
            args.push("--replace-in-metadata".to_string());
            args.push("title".to_string());
            args.push(FACEBOOK_COUNTERS.to_string());
            args.push(String::new());
        }
        if self.embed_metadata {
            args.push("--embed-metadata".to_string());
        }
        if self.embed_thumbnail {
            args.push("--embed-thumbnail".to_string());
        }
        args.push("-P".to_string());
        args.push(output_dir.to_string());
        args.push("--".to_string());
        args.push(self.url.clone());
        args
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_facebook_counters_only_when_title_follows() {
        assert_eq!(
            "Mon titre",
            strip_facebook_counters("9.8K views · 341 reactions | Mon titre")
        );
        assert_eq!(
            "1.2M plays |   ",
            strip_facebook_counters("1.2M plays |   ")
        );
        assert_eq!("Normal title", strip_facebook_counters("Normal title"));
    }

    #[test]
    fn parses_video_info_and_computes_quality_options() {
        let json = r#"{
            "id": "vid1",
            "title": "9.8K views · 341 reactions | Demo Reel",
            "extractor_key": "FacebookReel",
            "uploader": "Alice",
            "duration": 60,
            "thumbnails": [{"url": "https://a/1.jpg"}, {"url": "https://a/2.jpg"}],
            "formats": [
                {"format_id": "a1", "ext": "m4a", "vcodec": "none", "acodec": "mp4a", "tbr": 128, "filesize": 1000000},
                {"format_id": "v1080", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "width": 1080, "height": 1920, "fps": 59.94, "tbr": 4000, "filesize": 5000000, "dynamic_range": "HDR10"},
                {"format_id": "v720", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "width": 720, "height": 1280, "fps": 30, "tbr": 1500, "filesize": 2000000, "dynamic_range": "SDR"}
            ]
        }"#;
        let info = VideoInfo::from_json(json).unwrap();
        assert_eq!("Demo Reel", info.title);
        assert_eq!(Some("https://a/2.jpg".to_string()), info.thumbnail);
        let opts = info.quality_options();
        assert_eq!(2, opts.len());
        assert_eq!(Some(1920), opts[0].height);
        assert_eq!(1080, opts[0].display_p);
        assert_eq!("1080p", opts[0].label());
        assert_eq!("Full HD", opts[0].badge());
        assert_eq!(60, opts[0].max_fps);
        assert!(opts[0].hdr);
        assert_eq!(Some(6_000_000.0), opts[0].estimated_size);
        assert_eq!("60 fps · HDR · ~6,0 Mo", opts[0].detail());

        assert_eq!(Some(1280), opts[1].height);
        assert_eq!("720p", opts[1].label());
        assert_eq!("HD", opts[1].badge());
        assert_eq!(Some(2_000_000.0), opts[1].estimated_size);
    }

    #[test]
    fn parses_playlist_skipping_tabs_and_duplicates() {
        let json = r#"{
            "id": "pl1",
            "title": "Mix",
            "entries": [
                {"_type": "playlist", "id": "tab1", "ie_key": "YoutubeTab"},
                {"_type": "url", "id": "abc", "ie_key": "Youtube", "title": "Song 1", "duration": 180},
                {"_type": "url", "id": "abc", "ie_key": "Youtube", "title": "Song 1 dup"},
                {"id": "slide2", "title": "[Private video]"}
            ]
        }"#;
        let pl = PlaylistInfo::from_json(json, "https://youtube.com/playlist?list=pl1").unwrap();
        assert_eq!(2, pl.entries.len());
        assert_eq!(2, pl.entries[0].position);
        assert_eq!(
            Some("https://www.youtube.com/watch?v=abc".to_string()),
            pl.entries[0].url
        );
        assert_eq!(
            Some("https://i.ytimg.com/vi/abc/mqdefault.jpg".to_string()),
            pl.entries[0].thumbnail
        );
        assert!(!pl.entries[0].is_unavailable());
        assert_eq!(4, pl.entries[1].position);
        assert!(pl.entries[1].is_unavailable());
        assert_eq!(None, pl.entries[1].url);
    }

    #[test]
    fn builds_ytdlp_arguments_for_video_and_audio() {
        let req = DownloadRequest {
            url: "https://www.facebook.com/watch/?v=42".to_string(),
            mode: MediaMode::Video,
            height: Some(1080),
            quality_label: "1080p".to_string(),
            container: VideoContainer::Mp4,
            audio_format: AudioFormat::M4a,
            embed_thumbnail: true,
            embed_metadata: true,
            embed_chapters: true,
            subtitles: true,
            subtitle_langs: "  ".to_string(),
            playlist_item: None,
        };
        let args = req.arguments("/tmp/out");
        assert!(args.starts_with(&[
            "--ignore-config".to_string(),
            "--no-plugin-dirs".to_string()
        ]));
        assert!(args.contains(&"--no-playlist".to_string()));
        assert!(args.contains(&"--embed-chapters".to_string()));
        assert!(args.contains(&"--sub-langs".to_string()));
        assert!(args.contains(&"fr,en".to_string()));
        assert!(args.contains(&"--replace-in-metadata".to_string()));
        assert!(args.contains(&FACEBOOK_COUNTERS.to_string()));
        assert_eq!(
            &[
                "-P",
                "/tmp/out",
                "--",
                "https://www.facebook.com/watch/?v=42"
            ],
            &args[args.len() - 4..]
        );

        let audio = DownloadRequest {
            url: "https://youtu.be/xyz".to_string(),
            mode: MediaMode::Audio,
            height: None,
            quality_label: "Max".to_string(),
            container: VideoContainer::Mp4,
            audio_format: AudioFormat::Mp3,
            embed_thumbnail: false,
            embed_metadata: false,
            embed_chapters: false,
            subtitles: false,
            subtitle_langs: String::new(),
            playlist_item: Some(3),
        };
        let aargs = audio.arguments("/tmp/a");
        assert!(aargs.contains(&"--yes-playlist".to_string()));
        assert!(aargs.contains(&"3".to_string()));
        assert!(aargs.contains(&"mp3".to_string()));
        assert!(!aargs.contains(&"--replace-in-metadata".to_string()));
    }

    #[test]
    fn handles_single_file_and_unsized_fallbacks_and_playlist_ladder() {
        let direct = r#"{"id": "d1", "url": "https://cdn/video.mp4", "ext": "mp4"}"#;
        let info = VideoInfo::from_json(direct).unwrap();
        assert_eq!(1, info.formats.len());
        let opts = info.quality_options();
        assert_eq!(1, opts.len());
        assert_eq!(None, opts[0].height);
        assert_eq!("Max", opts[0].label());
        assert_eq!("Original", opts[0].badge());
        assert_eq!("—", opts[0].detail());

        let photo_only = r#"{"id": "p1", "url": "https://cdn/pic.jpg", "ext": "jpg"}"#;
        let pinfo = VideoInfo::from_json(photo_only).unwrap();
        assert!(pinfo.formats.is_empty());
        assert!(pinfo.quality_options().is_empty());

        let ladder = PlaylistQuality::ladder();
        assert_eq!(7, ladder.len());
        assert_eq!("Max", ladder[0].title());
        assert_eq!("MAX", ladder[0].badge());
        assert_eq!("≤ 1080p", ladder[3].summary_label());
        assert_eq!("Full HD", ladder[3].badge());
    }
}
