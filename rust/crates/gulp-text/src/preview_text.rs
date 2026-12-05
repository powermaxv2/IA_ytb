//! Preview byte/hex/text decoding helpers mirroring `core/preview/Bytes.kt` and `core/preview/PreviewText.kt`.

use std::fmt::Write;

use gulp_foundation::{file_kind, fmt, safe_names, FileKind};
use serde::{Deserialize, Serialize};

use crate::unicode_util::{decode_utf16_be, decode_utf16_le, hex_lower};

/// Maximum bytes shown in the info sheet hex dump.
pub const HEX_DUMP_MAX_BYTES: usize = 256;

/// Maximum bytes read from a text file in Aperçu (1 MiB).
pub const PREVIEW_TEXT_MAX_BYTES: usize = 1024 * 1024;

/// Longest row drawn in a wrapping text preview.
pub const PREVIEW_TEXT_MAX_LINE_CHARS: usize = 2000;

/// Formats a byte size in SI powers of 1000 matching `HumanSize.format`.
pub fn human_size_format(bytes: i64) -> String {
    fmt::human_size_si(bytes)
}

/// Exact byte count grouped by thousands matching `HumanSize.exact`.
pub fn human_size_exact(bytes: i64) -> String {
    fmt::human_size_exact(bytes)
}

/// Formats a hex dump of up to `max` bytes with `per_line` bytes per row
/// (`0000  89 50 4E 47 0D 0A 1A 0A  .PNG....`).
pub fn hex_dump_lines(bytes: &[u8], per_line: usize, max: usize) -> Vec<String> {
    assert!(per_line > 0, "per_line must be > 0");
    let count = bytes.len().min(max);
    let mut out = Vec::with_capacity(count.div_ceil(per_line));
    let mut offset = 0usize;
    while offset < count {
        let end = (offset + per_line).min(count);
        let mut line = String::new();
        let _ = write!(line, "{offset:04X}  ");
        let row = &bytes[offset..end];
        for &b in row {
            let _ = write!(line, "{b:02X} ");
        }
        for _ in row.len()..per_line {
            line.push_str("   ");
        }
        line.push(' ');
        for &b in row {
            line.push(printable_ascii(b));
        }
        out.push(line.trim_end().to_string());
        offset = end;
    }
    out
}

/// Printable ASCII byte as itself, anything else as `.`.
pub fn printable_ascii(b: u8) -> char {
    if (0x20..=0x7E).contains(&b) {
        b as char
    } else {
        '.'
    }
}

/// Lowercase hex encoding of bytes.
pub fn hex_bytes(bytes: &[u8]) -> String {
    hex_lower(bytes)
}

/// French display name of a [`FileKind`] matching `KindNames.label`.
pub fn kind_label(kind: FileKind) -> &'static str {
    match kind {
        FileKind::Image => "Image",
        FileKind::Video => "Vidéo",
        FileKind::Audio => "Son",
        FileKind::Pdf => "PDF",
        FileKind::Text => "Texte",
        FileKind::Code => "Code",
        FileKind::Json => "JSON",
        FileKind::Markdown => "Markdown",
        FileKind::Csv => "CSV",
        FileKind::Zip => "Archive ZIP",
        FileKind::Other => "Autre",
    }
}

const EXTENSION_FAMILIES: &[&[&str]] = &[
    &["jpg", "jpeg", "jpe", "jfif"],
    &["png", "apng"],
    &["gif"],
    &["webp"],
    &["bmp", "dib"],
    &["tif", "tiff", "dng"],
    &["heic", "heif", "avif"],
    &[
        "mp4", "m4v", "m4a", "m4b", "m4p", "mov", "qt", "3gp", "3g2", "f4v", "f4a",
    ],
    &["mkv", "webm", "mka", "mk3d"],
    &["avi"],
    &["wav", "wave"],
    &["mp3", "mp2", "aac"],
    &["flac"],
    &["ogg", "oga", "ogv", "opus", "spx"],
    &["pdf", "ai"],
    &[
        "zip", "apk", "jar", "aar", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "xapk",
        "apks", "kmz", "cbz", "war", "ipa", "whl", "nupkg", "vsix", "xpi", "3mf", "sketch",
    ],
];

/// Returns the true sniffed extension if `name`'s extension belongs to a different container family.
pub fn extension_mismatch(name: &str, head: &[u8]) -> Option<String> {
    let ext = safe_names::extension_of(name);
    if ext.is_empty() {
        return None;
    }
    let sniffed = file_kind::sniff(head)?;
    let family = EXTENSION_FAMILIES
        .iter()
        .find(|fam| fam.contains(&sniffed.ext.as_str()))?;
    if family.contains(&ext.as_str()) {
        None
    } else {
        Some(sniffed.ext)
    }
}

/// Decoded preview text alongside its detected charset label (`"UTF-8"`, `"UTF-16LE"`, `"UTF-16BE"`, `"ISO-8859-1"`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DecodedText {
    pub text: String,
    pub charset: String,
}

/// Decodes preview bytes as UTF-8 (with or without BOM), UTF-16LE/BE with BOM, else ISO-8859-1.
/// When `cut` is true, drops an incomplete trailing UTF-8 sequence (or trailing odd UTF-16 byte).
pub fn decode_preview_text(bytes: &[u8], cut: bool) -> DecodedText {
    if bytes.len() >= 3 && bytes[0] == 0xEF && bytes[1] == 0xBB && bytes[2] == 0xBF {
        let end = if cut { utf8_end(bytes) } else { bytes.len() };
        let slice = &bytes[3..end.max(3)];
        return DecodedText {
            text: String::from_utf8_lossy(slice).into_owned(),
            charset: "UTF-8".to_string(),
        };
    }
    if bytes.len() >= 2 && bytes[0] == 0xFF && bytes[1] == 0xFE {
        let len = (bytes.len() - 2) & !1usize;
        return DecodedText {
            text: decode_utf16_le(&bytes[2..2 + len]),
            charset: "UTF-16LE".to_string(),
        };
    }
    if bytes.len() >= 2 && bytes[0] == 0xFE && bytes[1] == 0xFF {
        let len = (bytes.len() - 2) & !1usize;
        return DecodedText {
            text: decode_utf16_be(&bytes[2..2 + len]),
            charset: "UTF-16BE".to_string(),
        };
    }
    let end = if cut { utf8_end(bytes) } else { bytes.len() };
    match std::str::from_utf8(&bytes[..end]) {
        Ok(s) => DecodedText {
            text: s.to_string(),
            charset: "UTF-8".to_string(),
        },
        Err(_) => DecodedText {
            text: bytes.iter().map(|&b| b as char).collect(),
            charset: "ISO-8859-1".to_string(),
        },
    }
}

/// Byte length of `bytes` excluding any incomplete trailing UTF-8 sequence (at most 3 bytes dropped).
pub fn utf8_end(bytes: &[u8]) -> usize {
    let n = bytes.len();
    if n == 0 {
        return 0;
    }
    let mut i = n as isize - 1;
    let mut continuation = 0usize;
    while i >= 0 && continuation < 3 && (bytes[i as usize] & 0xC0) == 0x80 {
        continuation += 1;
        i -= 1;
    }
    if i < 0 {
        return n;
    }
    let lead = bytes[i as usize];
    let needed = if (lead & 0x80) == 0 {
        0
    } else if (lead & 0xE0) == 0xC0 {
        1
    } else if (lead & 0xF0) == 0xE0 {
        2
    } else if (lead & 0xF8) == 0xF0 {
        3
    } else {
        return n;
    };
    if continuation < needed {
        i as usize
    } else {
        n
    }
}

/// Splits `text` on CRLF, LF, or lone CR (a trailing line break emits no extra empty line; empty -> `[""]`).
pub fn split_lines(text: &str) -> Vec<String> {
    let bytes = text.as_bytes();
    let mut out = Vec::new();
    let mut start = 0usize;
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] == b'\n' || bytes[i] == b'\r' {
            out.push(text[start..i].to_string());
            if bytes[i] == b'\r' && i + 1 < bytes.len() && bytes[i + 1] == b'\n' {
                i += 1;
            }
            start = i + 1;
        }
        i += 1;
    }
    if start < bytes.len() {
        out.push(text[start..].to_string());
    }
    if out.is_empty() {
        out.push(String::new());
    }
    out
}

/// Splits `text` into display rows of at most `max_chars` characters per row.
pub fn preview_rows(text: &str, max_chars: usize) -> Vec<String> {
    let cap = max_chars.max(1);
    let mut out = Vec::new();
    for line in split_lines(text) {
        let chars: Vec<char> = line.chars().collect();
        if chars.len() <= cap {
            out.push(line);
        } else {
            for chunk in chars.chunks(cap) {
                out.push(chunk.iter().collect());
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hex_dump_and_extension_mismatch() {
        let png = [
            0x89u8, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52,
        ];
        let lines = hex_dump_lines(&png, 8, HEX_DUMP_MAX_BYTES);
        assert_eq!(2, lines.len());
        assert_eq!("0000  89 50 4E 47 0D 0A 1A 0A  .PNG....", lines[0]);
        assert_eq!("0008  00 00 00 0D 49 48 44 52  ....IHDR", lines[1]);

        let abc = hex_dump_lines(b"abc", 8, HEX_DUMP_MAX_BYTES);
        assert_eq!(format!("0000  61 62 63{}abc", " ".repeat(17)), abc[0]);
        let big: Vec<u8> = (0..1000).map(|i| (i & 0xFF) as u8).collect();
        let capped = hex_dump_lines(&big, 8, HEX_DUMP_MAX_BYTES);
        assert_eq!(32, capped.len());
        assert!(capped
            .last()
            .unwrap()
            .starts_with("00F8  F8 F9 FA FB FC FD FE FF"));
        assert!(hex_dump_lines(&[], 8, HEX_DUMP_MAX_BYTES).is_empty());
        assert_eq!("00ff10", hex_bytes(&[0, 0xFF, 16]));

        assert_eq!(
            Some("png".to_string()),
            extension_mismatch("photo.jpg", &png)
        );
        assert_eq!(None, extension_mismatch("photo.png", &png));
        assert_eq!(None, extension_mismatch("photo.PNG", &png));
        assert_eq!(None, extension_mismatch("photo", &png));
        assert_eq!(None, extension_mismatch("notes.txt", b"hello"));

        let zip = [0x50u8, 0x4B, 0x03, 0x04, 0, 0, 0, 0];
        assert_eq!(None, extension_mismatch("rapport.docx", &zip));
        assert_eq!(None, extension_mismatch("app.apk", &zip));
        assert_eq!(
            Some("zip".to_string()),
            extension_mismatch("rapport.pdf", &zip)
        );

        let mut mp4 = vec![0, 0, 0, 0x18];
        mp4.extend_from_slice(b"ftypmp42");
        mp4.extend_from_slice(&[0u8; 12]);
        assert_eq!(None, extension_mismatch("chanson.m4a", &mp4));
        assert_eq!(None, extension_mismatch("clip.mov", &mp4));
        assert_eq!(
            Some("mp4".to_string()),
            extension_mismatch("clip.mkv", &mp4)
        );
    }

    #[test]
    fn preview_text_decoding_and_rows() {
        let d = decode_preview_text("Élève à Noël".as_bytes(), false);
        assert_eq!("Élève à Noël", d.text);
        assert_eq!("UTF-8", d.charset);

        let latin1: Vec<u8> = "Élève".chars().map(|c| c as u8).collect();
        let dl = decode_preview_text(&latin1, false);
        assert_eq!("Élève", dl.text);
        assert_eq!("ISO-8859-1", dl.charset);

        let mut bom8 = vec![0xEF, 0xBB, 0xBF];
        bom8.extend_from_slice("été".as_bytes());
        assert_eq!("été", decode_preview_text(&bom8, false).text);

        let mut le = vec![0xFF, 0xFE];
        for cu in "a;b".encode_utf16() {
            le.extend_from_slice(&cu.to_le_bytes());
        }
        let dle = decode_preview_text(&le, false);
        assert_eq!(
            ("a;b", "UTF-16LE"),
            (dle.text.as_str(), dle.charset.as_str())
        );
        let mut odd = le.clone();
        odd.push(0x41);
        assert_eq!("a;b", decode_preview_text(&odd, true).text);

        let bytes = "abc€".as_bytes();
        let cut = &bytes[..bytes.len() - 1];
        let dc = decode_preview_text(cut, true);
        assert_eq!("abc", dc.text);
        assert_eq!("UTF-8", dc.charset);
        assert_eq!(3, utf8_end(cut));
        assert_eq!(bytes.len(), utf8_end(bytes));
        assert_eq!(2, utf8_end(b"ab"));
        let two = "aé".as_bytes();
        assert_eq!(1, utf8_end(&two[..2]));

        assert_eq!(vec!["a", "b", "c", ""], split_lines("a\r\nb\rc\n\n"));
        assert_eq!(vec![""], split_lines(""));
        assert_eq!(vec!["abcd", "ef", "x"], preview_rows("abcdef\nx", 4));
    }
}
