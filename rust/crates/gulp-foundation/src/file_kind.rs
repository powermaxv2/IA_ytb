//! File type sniffing and detection mirroring `core/files/FileKind.kt`.
//!
//! Detection order in [`detect`]: magic bytes ([`sniff`]) beat file extension, extension beats
//! sender MIME type, and byte-level text detection ([`looks_like_text`]) separates text from
//! binary (including playlists mislabeled as audio/video).

use serde::{Deserialize, Serialize};

use crate::mime_types;
use crate::safe_names;

/// Number of leading bytes to read from a file for [`detect`].
pub const HEAD_SIZE: usize = 4096;

/// High-level file category used by preview, conversion, and media tools.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum FileKind {
    Image,
    Video,
    Audio,
    Pdf,
    Text,
    Code,
    Json,
    Markdown,
    Csv,
    Zip,
    Other,
}

impl FileKind {
    /// Text-like kinds shown as text in Aperçu.
    pub fn is_text(self) -> bool {
        matches!(
            self,
            Self::Text | Self::Code | Self::Json | Self::Markdown | Self::Csv
        )
    }

    /// Audio, video, or image kinds handled by FFmpeg or image decoders.
    pub fn is_media(self) -> bool {
        matches!(self, Self::Image | Self::Video | Self::Audio)
    }
}

/// Result of [`sniff`]: detected [`FileKind`] and canonical extension (`"jpg"`, `"heic"`, `"mkv"`, …).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Sniffed {
    pub kind: FileKind,
    pub ext: String,
}

fn is_image_ext(ext: &str) -> bool {
    matches!(
        ext,
        "png"
            | "jpg"
            | "jpeg"
            | "jpe"
            | "gif"
            | "webp"
            | "bmp"
            | "dib"
            | "tif"
            | "tiff"
            | "heic"
            | "heif"
            | "avif"
            | "ico"
    )
}

fn is_video_ext(ext: &str) -> bool {
    matches!(
        ext,
        "mp4"
            | "m4v"
            | "mov"
            | "mkv"
            | "webm"
            | "avi"
            | "3gp"
            | "3g2"
            | "wmv"
            | "flv"
            | "mpg"
            | "mpeg"
            | "m2ts"
            | "mts"
            | "ogv"
            | "vob"
    )
}

fn is_audio_ext(ext: &str) -> bool {
    matches!(
        ext,
        "mp3"
            | "m4a"
            | "m4b"
            | "aac"
            | "wav"
            | "flac"
            | "ogg"
            | "oga"
            | "opus"
            | "wma"
            | "aif"
            | "aiff"
            | "amr"
            | "mka"
            | "weba"
            | "mid"
            | "midi"
    )
}

fn is_zip_ext(ext: &str) -> bool {
    matches!(
        ext,
        "zip"
            | "apk"
            | "jar"
            | "aar"
            | "docx"
            | "xlsx"
            | "pptx"
            | "odt"
            | "ods"
            | "odp"
            | "epub"
            | "xapk"
            | "apks"
    )
}

fn is_text_ext(ext: &str) -> bool {
    matches!(
        ext,
        "txt"
            | "text"
            | "log"
            | "ini"
            | "cfg"
            | "conf"
            | "srt"
            | "vtt"
            | "ass"
            | "nfo"
            | "env"
            | "rtf"
    )
}

fn is_code_ext(ext: &str) -> bool {
    matches!(
        ext,
        "kt" | "kts"
            | "java"
            | "c"
            | "h"
            | "cpp"
            | "hpp"
            | "cc"
            | "cs"
            | "go"
            | "rs"
            | "swift"
            | "py"
            | "rb"
            | "php"
            | "js"
            | "mjs"
            | "cjs"
            | "jsx"
            | "tsx"
            | "html"
            | "htm"
            | "xhtml"
            | "css"
            | "scss"
            | "less"
            | "xml"
            | "svg"
            | "yaml"
            | "yml"
            | "toml"
            | "sh"
            | "bash"
            | "zsh"
            | "fish"
            | "sql"
            | "gradle"
            | "properties"
            | "lua"
            | "dart"
            | "r"
            | "pl"
            | "ps1"
            | "bat"
            | "cmd"
            | "vue"
            | "m"
            | "mm"
            | "scala"
            | "groovy"
            | "dockerfile"
            | "makefile"
            | "tex"
    )
}

/// Detects [`FileKind`] from leading bytes `head`, file `name`, and optional sender `mime`.
pub fn detect(name: &str, mime: Option<&str>, head: &[u8]) -> FileKind {
    let ext = safe_names::extension_of(name);
    if let Some(sniffed) = sniff(head) {
        if sniffed.kind == FileKind::Video && is_audio_ext(&ext) {
            return FileKind::Audio;
        }
        if sniffed.kind == FileKind::Audio && sniffed.ext == "ogg" && ext == "ogv" {
            return FileKind::Video;
        }
        return sniffed.kind;
    }
    if ext == "ts" {
        return if looks_like_text(head) {
            FileKind::Code
        } else {
            FileKind::Video
        };
    }
    let named = from_extension(&ext).or_else(|| from_mime(mime));
    if matches!(named, Some(FileKind::Audio | FileKind::Video)) {
        return if looks_like_text(head) {
            FileKind::Text
        } else {
            named.unwrap()
        };
    }
    if let Some(kind) = named {
        return kind;
    }
    if looks_like_text(head) {
        FileKind::Text
    } else {
        FileKind::Other
    }
}

/// Infers [`FileKind`] from an extension (`"jpg"`, no dot, any ASCII case).
pub fn from_extension(ext: &str) -> Option<FileKind> {
    let lower = ext.to_ascii_lowercase();
    let e = lower.as_str();
    match e {
        _ if is_image_ext(e) => Some(FileKind::Image),
        _ if is_video_ext(e) => Some(FileKind::Video),
        _ if is_audio_ext(e) => Some(FileKind::Audio),
        "pdf" => Some(FileKind::Pdf),
        "json" | "geojson" | "jsonl" | "ndjson" => Some(FileKind::Json),
        "md" | "markdown" | "mdown" | "mkd" => Some(FileKind::Markdown),
        "csv" | "tsv" => Some(FileKind::Csv),
        _ if is_zip_ext(e) => Some(FileKind::Zip),
        _ if is_text_ext(e) => Some(FileKind::Text),
        _ if is_code_ext(e) => Some(FileKind::Code),
        _ => None,
    }
}

/// Infers [`FileKind`] from a MIME type, returning `None` for missing or generic types.
pub fn from_mime(mime: Option<&str>) -> Option<FileKind> {
    let raw = mime?;
    let m = raw
        .to_ascii_lowercase()
        .split(';')
        .next()
        .unwrap_or("")
        .trim()
        .to_string();
    let m = m.as_str();
    if m.is_empty() || m == mime_types::OCTET_STREAM || m == "*/*" {
        return None;
    }
    if m.starts_with("image/svg") {
        Some(FileKind::Code)
    } else if m.starts_with("image/") {
        Some(FileKind::Image)
    } else if m.starts_with("video/") {
        Some(FileKind::Video)
    } else if m.starts_with("audio/") {
        Some(FileKind::Audio)
    } else if m == "application/pdf" {
        Some(FileKind::Pdf)
    } else if m == "application/json" || m.ends_with("+json") {
        Some(FileKind::Json)
    } else if m == "text/markdown" || m == "text/x-markdown" {
        Some(FileKind::Markdown)
    } else if matches!(
        m,
        "text/csv" | "text/comma-separated-values" | "text/tab-separated-values"
    ) {
        Some(FileKind::Csv)
    } else if matches!(
        m,
        "application/zip"
            | "application/x-zip-compressed"
            | "application/vnd.android.package-archive"
            | "application/java-archive"
            | "application/epub+zip"
    ) || m.starts_with("application/vnd.openxmlformats")
        || m.starts_with("application/vnd.oasis.opendocument")
    {
        Some(FileKind::Zip)
    } else if matches!(
        m,
        "text/html"
            | "text/css"
            | "text/xml"
            | "application/xml"
            | "application/javascript"
            | "text/javascript"
            | "application/x-sh"
            | "application/x-yaml"
            | "application/yaml"
    ) || m.ends_with("+xml")
        || m.starts_with("text/x-")
    {
        Some(FileKind::Code)
    } else if m.starts_with("text/") {
        Some(FileKind::Text)
    } else {
        None
    }
}

/// Sniffs magic numbers from leading file bytes `head`.
pub fn sniff(head: &[u8]) -> Option<Sniffed> {
    let at = |offset: usize, bytes: &[u8]| -> bool {
        head.len() >= offset + bytes.len() && &head[offset..offset + bytes.len()] == bytes
    };

    // Text BOMs first: FF FE (UTF-16LE) would otherwise pass as an MPEG audio frame sync.
    if at(0, &[0xFF, 0xFE]) || at(0, &[0xFE, 0xFF]) || at(0, &[0xEF, 0xBB, 0xBF]) {
        return None;
    }

    if at(0, &[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]) {
        Some(sniffed(FileKind::Image, "png"))
    } else if at(0, &[0xFF, 0xD8, 0xFF]) {
        Some(sniffed(FileKind::Image, "jpg"))
    } else if at(0, b"GIF87a") || at(0, b"GIF89a") {
        Some(sniffed(FileKind::Image, "gif"))
    } else if at(0, b"RIFF") && at(8, b"WEBP") {
        Some(sniffed(FileKind::Image, "webp"))
    } else if at(0, b"RIFF") && at(8, b"AVI ") {
        Some(sniffed(FileKind::Video, "avi"))
    } else if at(0, b"RIFF") && at(8, b"WAVE") {
        Some(sniffed(FileKind::Audio, "wav"))
    } else if at(0, b"BM") && at(6, &[0, 0, 0, 0]) {
        Some(sniffed(FileKind::Image, "bmp"))
    } else if at(0, &[0x49, 0x49, 0x2A, 0x00]) || at(0, &[0x4D, 0x4D, 0x00, 0x2A]) {
        Some(sniffed(FileKind::Image, "tif"))
    } else if at(4, b"ftyp") {
        Some(sniff_ftyp(head))
    } else if at(0, &[0x1A, 0x45, 0xDF, 0xA3]) {
        let ext = if contains_bytes(head, b"webm", 64) {
            "webm"
        } else {
            "mkv"
        };
        Some(sniffed(FileKind::Video, ext))
    } else if at(0, b"%PDF") {
        Some(sniffed(FileKind::Pdf, "pdf"))
    } else if at(0, &[0x50, 0x4B, 0x03, 0x04]) || at(0, &[0x50, 0x4B, 0x05, 0x06]) {
        let ext = if at(30, b"mimetypeapplication/epub+zip") {
            "epub"
        } else {
            "zip"
        };
        Some(sniffed(FileKind::Zip, ext))
    } else if at(0, b"fLaC") {
        Some(sniffed(FileKind::Audio, "flac"))
    } else if at(0, b"OggS") {
        let ext = if contains_bytes(head, b"OpusHead", 128) {
            "opus"
        } else {
            "ogg"
        };
        Some(sniffed(FileKind::Audio, ext))
    } else if at(0, b"ID3") {
        Some(sniffed(FileKind::Audio, "mp3"))
    } else if head.len() >= 2 && head[0] == 0xFF && (head[1] & 0xF6) == 0xF0 {
        Some(sniffed(FileKind::Audio, "aac"))
    } else if head.len() >= 2
        && head[0] == 0xFF
        && (head[1] & 0xE0) == 0xE0
        && (head[1] & 0x06) != 0
    {
        Some(sniffed(FileKind::Audio, "mp3"))
    } else {
        None
    }
}

fn sniffed(kind: FileKind, ext: &str) -> Sniffed {
    Sniffed {
        kind,
        ext: ext.to_string(),
    }
}

fn is_heic_brand(brand: &[u8; 4]) -> bool {
    matches!(
        brand,
        b"heic"
            | b"heix"
            | b"hevc"
            | b"hevx"
            | b"heim"
            | b"heis"
            | b"hevm"
            | b"hevs"
            | b"mif1"
            | b"msf1"
    )
}

fn sniff_ftyp(head: &[u8]) -> Sniffed {
    let box_size = if head.len() >= 4 {
        u32::from_be_bytes([head[0], head[1], head[2], head[3]]) as usize
    } else {
        0
    };
    let end = box_size.max(12).min(head.len()).min(256);
    let mut brands: Vec<[u8; 4]> = Vec::new();
    if head.len() >= 12 {
        brands.push([head[8], head[9], head[10], head[11]]);
    }
    let mut i = 16;
    while i + 4 <= end {
        brands.push([head[i], head[i + 1], head[i + 2], head[i + 3]]);
        i += 4;
    }
    let Some(major) = brands.first() else {
        return sniffed(FileKind::Video, "mp4");
    };
    if major == b"avif" || major == b"avis" {
        sniffed(FileKind::Image, "avif")
    } else if is_heic_brand(major) {
        let ext = if brands.iter().any(|b| b == b"avif") {
            "avif"
        } else {
            "heic"
        };
        sniffed(FileKind::Image, ext)
    } else if major == b"qt  " {
        sniffed(FileKind::Video, "mov")
    } else if matches!(major, b"M4A " | b"M4B " | b"M4P " | b"F4A ") {
        sniffed(FileKind::Audio, "m4a")
    } else if major.starts_with(b"3g") {
        sniffed(FileKind::Video, "3gp")
    } else {
        sniffed(FileKind::Video, "mp4")
    }
}

fn contains_bytes(haystack: &[u8], needle: &[u8], limit: usize) -> bool {
    let end = haystack.len().min(limit);
    if needle.is_empty() || end < needle.len() {
        return false;
    }
    haystack[..end].windows(needle.len()).any(|w| w == needle)
}

/// Returns `true` when `head` reads like text (empty, UTF-16 BOM, or no NUL and <= 5%
/// non-whitespace control bytes).
pub fn looks_like_text(head: &[u8]) -> bool {
    if head.is_empty() {
        return true;
    }
    if head.len() >= 2
        && ((head[0] == 0xFF && head[1] == 0xFE) || (head[0] == 0xFE && head[1] == 0xFF))
    {
        return true;
    }
    let mut suspicious = 0usize;
    for &c in head {
        match c {
            0 => return false,
            0x08 | 0x09 | 0x0A | 0x0C | 0x0D | 0x1B => {}
            b if b < 0x20 || b == 0x7F => suspicious += 1,
            _ => {}
        }
    }
    suspicious * 20 <= head.len()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pad(head: &[u8], size: usize) -> Vec<u8> {
        let mut out = vec![0u8; size.max(head.len())];
        out[..head.len()].copy_from_slice(head);
        out
    }

    fn ftyp(major: &[u8; 4], compatible: &[u8; 4]) -> Vec<u8> {
        let mut v = Vec::new();
        v.extend_from_slice(&[0, 0, 0, 24]);
        v.extend_from_slice(b"ftyp");
        v.extend_from_slice(major);
        v.extend_from_slice(&[0, 0, 0, 0]);
        v.extend_from_slice(compatible);
        v.extend_from_slice(&[0u8; 16]);
        v
    }

    fn riff(form: &[u8; 4]) -> Vec<u8> {
        let mut v = Vec::new();
        v.extend_from_slice(b"RIFF");
        v.extend_from_slice(&[0x24, 0, 0, 0]);
        v.extend_from_slice(form);
        v.extend_from_slice(&[0u8; 20]);
        v
    }

    #[test]
    fn images() {
        assert_eq!(
            Some(sniffed(FileKind::Image, "png")),
            sniff(&pad(&[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "jpg")),
            sniff(&pad(&[0xFF, 0xD8, 0xFF, 0xE0], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "gif")),
            sniff(&pad(b"GIF89a", 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "webp")),
            sniff(&riff(b"WEBP"))
        );
        let mut bmp = b"BM".to_vec();
        bmp.extend_from_slice(&[0x36, 0x10, 0, 0, 0, 0, 0, 0, 0x36, 0, 0, 0]);
        assert_eq!(Some(sniffed(FileKind::Image, "bmp")), sniff(&pad(&bmp, 64)));
        assert_eq!(
            Some(sniffed(FileKind::Image, "tif")),
            sniff(&pad(&[0x49, 0x49, 0x2A, 0x00], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "tif")),
            sniff(&pad(&[0x4D, 0x4D, 0x00, 0x2A], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "heic")),
            sniff(&ftyp(b"heic", b"mif1"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "heic")),
            sniff(&ftyp(b"mif1", b"heic"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "avif")),
            sniff(&ftyp(b"avif", b"mif1"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Image, "avif")),
            sniff(&ftyp(b"mif1", b"avif"))
        );
    }

    #[test]
    fn video_and_audio_containers() {
        assert_eq!(
            Some(sniffed(FileKind::Video, "mp4")),
            sniff(&ftyp(b"isom", b"isom"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Video, "mp4")),
            sniff(&ftyp(b"mp42", b"isom"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Video, "mov")),
            sniff(&ftyp(b"qt  ", b"isom"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Video, "3gp")),
            sniff(&ftyp(b"3gp5", b"isom"))
        );
        assert_eq!(
            Some(sniffed(FileKind::Audio, "m4a")),
            sniff(&ftyp(b"M4A ", b"isom"))
        );

        let mut mkv = vec![0x1A, 0x45, 0xDF, 0xA3, 0x93, b'B', 0x82, 0x88];
        mkv.extend_from_slice(b"matroska");
        assert_eq!(Some(sniffed(FileKind::Video, "mkv")), sniff(&pad(&mkv, 64)));

        let mut webm = vec![0x1A, 0x45, 0xDF, 0xA3, 0x93, b'B', 0x82, 0x84];
        webm.extend_from_slice(b"webm");
        assert_eq!(
            Some(sniffed(FileKind::Video, "webm")),
            sniff(&pad(&webm, 64))
        );

        assert_eq!(Some(sniffed(FileKind::Video, "avi")), sniff(&riff(b"AVI ")));
        assert_eq!(Some(sniffed(FileKind::Audio, "wav")), sniff(&riff(b"WAVE")));
        assert_eq!(
            Some(sniffed(FileKind::Audio, "mp3")),
            sniff(&pad(b"ID3\x04\x00\x00", 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Audio, "mp3")),
            sniff(&pad(&[0xFF, 0xFB, 0x90, 0x64], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Audio, "aac")),
            sniff(&pad(&[0xFF, 0xF1, 0x50, 0x80], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Audio, "flac")),
            sniff(&pad(b"fLaC", 64))
        );

        let mut ogg = b"OggS".to_vec();
        ogg.extend_from_slice(&[0u8; 24]);
        ogg.extend_from_slice(b"\x01vorbis");
        assert_eq!(Some(sniffed(FileKind::Audio, "ogg")), sniff(&pad(&ogg, 64)));

        let mut opus = b"OggS".to_vec();
        opus.extend_from_slice(&[0u8; 24]);
        opus.extend_from_slice(b"OpusHead");
        assert_eq!(
            Some(sniffed(FileKind::Audio, "opus")),
            sniff(&pad(&opus, 64))
        );
    }

    #[test]
    fn documents_and_archives() {
        assert_eq!(
            Some(sniffed(FileKind::Pdf, "pdf")),
            sniff(&pad(b"%PDF-1.7\n", 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Zip, "zip")),
            sniff(&pad(&[0x50, 0x4B, 0x03, 0x04], 64))
        );
        assert_eq!(
            Some(sniffed(FileKind::Zip, "zip")),
            sniff(&pad(&[0x50, 0x4B, 0x05, 0x06], 64))
        );
        let mut epub = vec![0x50, 0x4B, 0x03, 0x04];
        epub.extend_from_slice(&[0u8; 26]);
        epub.extend_from_slice(b"mimetypeapplication/epub+zip");
        assert_eq!(Some(sniffed(FileKind::Zip, "epub")), sniff(&epub));

        let zip_head = pad(&[0x50, 0x4B, 0x03, 0x04], 64);
        assert_eq!(
            FileKind::Zip,
            detect(
                "rapport.docx",
                Some("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
                &zip_head
            )
        );
        assert_eq!(FileKind::Zip, detect("budget.xlsx", None, &zip_head));
        assert_eq!(
            FileKind::Zip,
            detect(
                "app.apk",
                Some("application/vnd.android.package-archive"),
                &zip_head
            )
        );
    }

    #[test]
    fn short_or_unknown_heads_do_not_match() {
        assert_eq!(None, sniff(&[]));
        assert_eq!(None, sniff(&[0xFF]));
        assert_eq!(None, sniff(b"hello world"));
        assert_eq!(
            Some(FileKind::Video),
            sniff(&[0, 0, 0, 24, b'f', b't', b'y', b'p']).map(|s| s.kind)
        );
        assert_eq!(
            Some(FileKind::Video),
            sniff(&[0, 0, 0, 24, b'f', b't', b'y', b'p', b'i', b's']).map(|s| s.kind)
        );
    }

    #[test]
    fn magic_beats_name_and_mime() {
        let png = pad(&[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A], 64);
        assert_eq!(
            FileKind::Image,
            detect("photo.txt", Some("text/plain"), &png)
        );
        assert_eq!(
            FileKind::Pdf,
            detect("download", None, &pad(b"%PDF-1.4", 64))
        );
        assert_eq!(
            FileKind::Audio,
            detect("song.mka", None, &pad(&[0x1A, 0x45, 0xDF, 0xA3], 64))
        );
        assert_eq!(FileKind::Video, detect("clip.ogv", None, &pad(b"OggS", 64)));
    }

    #[test]
    fn extension_then_mime_then_bytes() {
        let text = b"{\"a\": 1}\n";
        assert_eq!(FileKind::Json, detect("data.json", None, text));
        assert_eq!(FileKind::Markdown, detect("README.md", None, b"# Titre\n"));
        assert_eq!(FileKind::Csv, detect("t.csv", None, b"a,b\n1,2\n"));
        assert_eq!(FileKind::Code, detect("Main.kt", None, b"fun main() {}\n"));
        assert_eq!(
            FileKind::Code,
            detect("index.html", None, b"<!doctype html>")
        );
        assert_eq!(FileKind::Text, detect("notes.txt", None, b"bonjour"));
        assert_eq!(
            FileKind::Code,
            detect("app.ts", None, b"const a: number = 1\n")
        );
        assert_eq!(
            FileKind::Video,
            detect(
                "film.ts",
                None,
                &[0x47, 0x40, 0x00, 0x10, 0x00, 0x00, 0xB0, 0x0D]
            )
        );
        assert_eq!(
            FileKind::Json,
            detect("data", Some("application/json"), text)
        );
        assert_eq!(
            FileKind::Csv,
            detect("export", Some("text/comma-separated-values"), b"a;b")
        );
        assert_eq!(
            FileKind::Markdown,
            detect("x", Some("text/markdown; charset=utf-8"), b"# a")
        );
        assert_eq!(FileKind::Text, detect("LICENSE", None, b"MIT License\n"));
        assert_eq!(
            FileKind::Text,
            detect("vide", Some("application/octet-stream"), &[])
        );
        assert_eq!(
            FileKind::Other,
            detect(
                "blob",
                Some("application/octet-stream"),
                &[0x00, 0x01, 0x02, 0x03, 0x10]
            )
        );
    }

    #[test]
    fn byte_order_marks_are_text_not_audio() {
        let mut utf16le = vec![0xFF, 0xFE];
        for cu in "a,b\n1,2\n".encode_utf16() {
            utf16le.extend_from_slice(&cu.to_le_bytes());
        }
        let mut utf16be = vec![0xFE, 0xFF];
        for cu in "bonjour".encode_utf16() {
            utf16be.extend_from_slice(&cu.to_be_bytes());
        }
        let mut utf8 = vec![0xEF, 0xBB, 0xBF];
        utf8.extend_from_slice(b"hello");

        assert_eq!(None, sniff(&utf16le));
        assert_eq!(None, sniff(&utf16be));
        assert_eq!(None, sniff(&utf8));
        assert_eq!(FileKind::Csv, detect("table.csv", None, &utf16le));
        assert_eq!(FileKind::Text, detect("notes.txt", None, &utf16le));
        assert_eq!(FileKind::Text, detect("notes", None, &utf16le));
        assert_eq!(FileKind::Text, detect("notes.txt", None, &utf16be));
        assert_eq!(FileKind::Text, detect("notes", None, &utf16be));
        assert_eq!(FileKind::Text, detect("notes", None, &utf8));

        assert_eq!(
            FileKind::Audio,
            detect("song.mp3", None, &pad(&[0xFF, 0xFB, 0x90, 0x64], 64))
        );
        assert_eq!(
            FileKind::Audio,
            detect("unknown", None, &pad(&[0xFF, 0xFB, 0x90, 0x64], 64))
        );
        assert_eq!(
            FileKind::Audio,
            detect("unknown", None, &pad(&[0xFF, 0xF3, 0x90, 0x64], 64))
        );
    }

    #[test]
    fn text_bytes_win_over_audio_or_video_name_or_type() {
        let playlist = b"#EXTM3U\n#EXTINF:1,\nfile:///data/user/0/x/cache/jobs/a.mp4\n";
        assert_eq!(
            FileKind::Text,
            detect("liste.m3u8", Some("audio/x-mpegurl"), playlist)
        );
        assert_eq!(
            FileKind::Text,
            detect("liste.m3u", Some("audio/mpegurl"), playlist)
        );
        assert_eq!(FileKind::Text, detect("faux.mp3", None, playlist));
        assert_eq!(
            FileKind::Text,
            detect("faux.mkv", Some("video/x-matroska"), playlist)
        );

        let asf = pad(
            &[
                0x30, 0x26, 0xB2, 0x75, 0x8E, 0x66, 0xCF, 0x11, 0xA6, 0xD9, 0x00, 0xAA, 0x00, 0x62,
                0xCE, 0x6C,
            ],
            64,
        );
        assert_eq!(FileKind::Audio, detect("chanson.wma", None, &asf));
        assert_eq!(
            FileKind::Video,
            detect("film", Some("video/x-ms-wmv"), &asf)
        );
    }

    #[test]
    fn text_detection_and_flags() {
        assert!(looks_like_text(b"Bonjour\t\xc3\xa0 tous\r\n"));
        assert!(looks_like_text("Été déjà là — ok".as_bytes()));
        assert!(looks_like_text(&[b'L', b'a', b't', b' ', 0xE9]));
        assert!(looks_like_text(&[0xFF, 0xFE, 0x41, 0x00]));
        assert!(looks_like_text(&[]));
        assert!(!looks_like_text(&[0x41, 0x00, 0x42]));
        let control_heavy: Vec<u8> = (0..40).map(|i| (i % 8 + 1) as u8).collect();
        assert!(!looks_like_text(&control_heavy));

        assert!(FileKind::Json.is_text());
        assert!(FileKind::Code.is_text());
        assert!(!FileKind::Pdf.is_text());
        assert!(FileKind::Video.is_media());
        assert!(!FileKind::Zip.is_media());
    }
}
