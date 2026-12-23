//! Lossless metadata stripper for JPEG, PNG, and WebP photos, mirroring `core/wipe/MetaStrip.kt`.
//!
//! Copies compressed picture data byte for byte while dropping metadata blocks (EXIF, XMP,
//! comments, IPTC, PNG text/time chunks, WebP EXIF/XMP chunks, and trailing MPF/motion-photo
//! payloads). An optional minimal EXIF block built by [`crate::exif_writer::build`] can be
//! written back cleanly.

use gulp_foundation::GulpError;

/// PNG 8-byte file signature.
const PNG_SIGNATURE: [u8; 8] = [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A];

/// Error returned when a file cannot be stripped losslessly (unsupported format or malformed data).
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
#[error("{0}")]
pub struct NotStrippable(pub String);

impl From<NotStrippable> for GulpError {
    fn from(err: NotStrippable) -> Self {
        Self::UnsupportedFormat(err.0)
    }
}

/// Image container formats supported by [`strip`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Format {
    Jpeg,
    Png,
    Webp,
}

/// Detects the strippable image format from the file header bytes, or `None` if unsupported.
pub fn format_of(head: &[u8]) -> Option<Format> {
    if head.len() >= 3 && head[0] == 0xFF && head[1] == 0xD8 && head[2] == 0xFF {
        Some(Format::Jpeg)
    } else if head.len() >= 8 && head[..8] == PNG_SIGNATURE {
        Some(Format::Png)
    } else if head.len() >= 12 && &head[0..4] == b"RIFF" && &head[8..12] == b"WEBP" {
        Some(Format::Webp)
    } else {
        None
    }
}

/// Losslessly strips metadata from `data`.
///
/// When `exif` is `Some`, it must be an APP1 EXIF payload (`"Exif\0\0..."`, e.g. from
/// [`crate::exif_writer::build`]). For JPEG it is inserted as the first APP1 segment; for PNG it
/// is written as an `eXIf` chunk before the first `IDAT`/`IEND`; for WebP it is appended as an
/// `EXIF` chunk when a `VP8X` header is present.
pub fn strip(data: &[u8], exif: Option<&[u8]>) -> Result<Vec<u8>, NotStrippable> {
    match format_of(data) {
        Some(Format::Jpeg) => jpeg(data, exif),
        Some(Format::Png) => {
            let tiff = exif.map(tiff_of).transpose()?;
            png(data, tiff)
        }
        Some(Format::Webp) => {
            let tiff = exif.map(tiff_of).transpose()?;
            webp(data, tiff)
        }
        None => Err(NotStrippable(
            "Ce fichier n'est pas une photo JPEG, PNG ou WebP.".to_string(),
        )),
    }
}

/// Strips metadata from a JPEG stream, optionally prepending `exif` (`"Exif\0\0..."`) as the
/// first APP1 segment and truncating everything after EOI (`0xFFD9`).
pub fn jpeg(data: &[u8], exif: Option<&[u8]>) -> Result<Vec<u8>, NotStrippable> {
    let mut out = Vec::with_capacity(data.len());
    out.push(0xFF);
    out.push(0xD8);
    if let Some(exif) = exif {
        if exif.len() + 2 > 0xFFFF {
            return Err(NotStrippable("EXIF trop long".to_string()));
        }
        let seg_len = (exif.len() + 2) as u16;
        out.push(0xFF);
        out.push(0xE1);
        out.extend_from_slice(&seg_len.to_be_bytes());
        out.extend_from_slice(exif);
    }

    let mut i = 2usize;
    let mut saw_image = false;
    loop {
        if i >= data.len() {
            return Err(NotStrippable(
                "Photo JPEG incomplète ou abîmée.".to_string(),
            ));
        }
        if data[i] != 0xFF {
            return Err(NotStrippable("Photo JPEG abîmée.".to_string()));
        }
        // Fill bytes (0xFF 0xFF...) before a marker.
        while i + 1 < data.len() && data[i + 1] == 0xFF {
            i += 1;
        }
        if i + 1 >= data.len() {
            return Err(NotStrippable("Photo JPEG incomplète.".to_string()));
        }
        let marker = data[i + 1];
        match marker {
            0xD9 => {
                // End of image: anything appended after EOI is discarded.
                if !saw_image {
                    return Err(NotStrippable("Photo JPEG sans image.".to_string()));
                }
                out.push(0xFF);
                out.push(0xD9);
                return Ok(out);
            }
            0x01 | 0xD0..=0xD7 => {
                // Standalone markers without a length field.
                out.extend_from_slice(&data[i..i + 2]);
                i += 2;
            }
            _ => {
                if i + 4 > data.len() {
                    return Err(NotStrippable("Photo JPEG incomplète.".to_string()));
                }
                let length = u16::from_be_bytes([data[i + 2], data[i + 3]]) as usize;
                if length < 2 || i + 2 + length > data.len() {
                    return Err(NotStrippable("Photo JPEG abîmée.".to_string()));
                }
                let end = i + 2 + length;
                if keep_jpeg_segment(marker, &data[i + 4..end]) {
                    out.extend_from_slice(&data[i..end]);
                }
                i = end;
                if marker == 0xDA {
                    // Start of scan: copy entropy-coded data until the next real marker.
                    saw_image = true;
                    let end_of_scan = scan_end(data, i)?;
                    out.extend_from_slice(&data[i..end_of_scan]);
                    i = end_of_scan;
                }
            }
        }
    }
}

/// Returns whether a JPEG segment (`marker` + payload) should be kept.
fn keep_jpeg_segment(marker: u8, payload: &[u8]) -> bool {
    match marker {
        0xE0 => payload.len() >= 4 && &payload[..4] == b"JFIF",
        0xE2 => payload.len() >= 12 && &payload[..11] == b"ICC_PROFILE",
        0xEE => payload.len() >= 5 && &payload[..5] == b"Adobe",
        0xE1..=0xEF | 0xFE => false,
        _ => true,
    }
}

/// Finds the index of the first real marker after entropy-coded data starting at `from`.
/// Stuffed `0xFF 0x00`, restart markers `0xFF 0xD0..=0xD7`, and fill `0xFF 0xFF` are skipped.
fn scan_end(data: &[u8], from: usize) -> Result<usize, NotStrippable> {
    let mut i = from;
    while i + 1 < data.len() {
        if data[i] == 0xFF {
            let next = data[i + 1];
            if next != 0x00 && !(0xD0..=0xD7).contains(&next) && next != 0xFF {
                return Ok(i);
            }
        }
        i += 1;
    }
    Err(NotStrippable("Photo JPEG incomplète.".to_string()))
}

/// Strips the 6-byte `"Exif\0\0"` prefix from a JPEG APP1 payload to obtain raw TIFF bytes.
fn tiff_of(app1: &[u8]) -> Result<&[u8], NotStrippable> {
    if app1.len() < 6 {
        return Err(NotStrippable("EXIF invalide.".to_string()));
    }
    Ok(&app1[6..])
}

/// Strips metadata chunks (`eXIf`, `tEXt`, `zTXt`, `iTXt`, `tIME`) from a PNG file,
/// inserting `tiff` as an `eXIf` chunk immediately before the first `IDAT` or `IEND` when given.
pub fn png(data: &[u8], tiff: Option<&[u8]>) -> Result<Vec<u8>, NotStrippable> {
    let mut out = Vec::with_capacity(data.len());
    out.extend_from_slice(&PNG_SIGNATURE);
    let mut i = 8usize;
    let mut exif_written = tiff.is_none();

    while i + 12 <= data.len() {
        let raw_len = i32::from_be_bytes([data[i], data[i + 1], data[i + 2], data[i + 3]]);
        if raw_len < 0 || (i as u64) + 12 + (raw_len as u64) > data.len() as u64 {
            return Err(NotStrippable("Image PNG abîmée.".to_string()));
        }
        let length = raw_len as usize;
        let chunk_type = &data[i + 4..i + 8];
        let total = 12 + length;

        if !exif_written && (chunk_type == b"IDAT" || chunk_type == b"IEND") {
            if let Some(tiff_bytes) = tiff {
                write_png_chunk(&mut out, *b"eXIf", tiff_bytes);
            }
            exif_written = true;
        }
        if !matches!(chunk_type, b"eXIf" | b"tEXt" | b"zTXt" | b"iTXt" | b"tIME") {
            out.extend_from_slice(&data[i..i + total]);
        }
        i += total;
        if chunk_type == b"IEND" {
            return Ok(out);
        }
    }

    Err(NotStrippable("Image PNG incomplète.".to_string()))
}

fn write_png_chunk(out: &mut Vec<u8>, chunk_type: [u8; 4], payload: &[u8]) {
    let mut hasher = crc32fast::Hasher::new();
    hasher.update(&chunk_type);
    hasher.update(payload);
    let crc = hasher.finalize();
    out.extend_from_slice(&(payload.len() as u32).to_be_bytes());
    out.extend_from_slice(&chunk_type);
    out.extend_from_slice(payload);
    out.extend_from_slice(&crc.to_be_bytes());
}

/// Strips `EXIF` and `XMP ` chunks from a WebP container and updates `VP8X` flags.
///
/// When `tiff` is `Some` and the file has a `VP8X` header, appends an `EXIF` chunk and sets the
/// EXIF flag bit (`0x08`). Plain `VP8 `/`VP8L` WebP files without `VP8X` cannot carry EXIF and
/// drop `tiff`.
pub fn webp(data: &[u8], tiff: Option<&[u8]>) -> Result<Vec<u8>, NotStrippable> {
    if data.len() < 12 {
        return Err(NotStrippable("Image WebP abîmée.".to_string()));
    }
    let riff_declared = u32::from_le_bytes([data[4], data[5], data[6], data[7]]) as u64;
    let riff_end = (data.len() as u64).min(8u64.saturating_add(riff_declared)) as usize;
    let mut body = Vec::with_capacity(data.len());
    let mut vp8x_flags_pos: Option<usize> = None;
    let mut i = 12usize;

    while i + 8 <= riff_end {
        let chunk_type = &data[i..i + 4];
        let raw_len = i32::from_le_bytes([data[i + 4], data[i + 5], data[i + 6], data[i + 7]]);
        if raw_len < 0 || (i as u64) + 8 + (raw_len as u64) > data.len() as u64 {
            return Err(NotStrippable("Image WebP abîmée.".to_string()));
        }
        let length = raw_len as usize;
        if chunk_type != b"EXIF" && chunk_type != b"XMP " {
            if chunk_type == b"VP8X" {
                vp8x_flags_pos = Some(body.len() + 8);
            }
            body.extend_from_slice(&data[i..i + 8 + length]);
            if length & 1 == 1 {
                body.push(0);
            }
        }
        i += 8 + length + (length & 1);
    }

    let with_exif = tiff.is_some() && vp8x_flags_pos.is_some();
    if let (Some(tiff_bytes), true) = (tiff, with_exif) {
        body.extend_from_slice(b"EXIF");
        body.extend_from_slice(&(tiff_bytes.len() as u32).to_le_bytes());
        body.extend_from_slice(tiff_bytes);
        if tiff_bytes.len() & 1 == 1 {
            body.push(0);
        }
    }

    // VP8X flags: bit 3 (0x08) = EXIF present, bit 2 (0x04) = XMP present.
    if let Some(pos) = vp8x_flags_pos {
        if pos < body.len() {
            body[pos] = (body[pos] & !0x0C) | if with_exif { 0x08 } else { 0 };
        }
    }

    let mut out = Vec::with_capacity(body.len() + 12);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&((body.len() + 4) as u32).to_le_bytes());
    out.extend_from_slice(b"WEBP");
    out.extend_from_slice(&body);
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::exif_writer::{self, KeptExif};
    use base64::{engine::general_purpose::STANDARD, Engine as _};
    use std::collections::HashMap;

    const PLAIN_JPEG_BASE64: &str = concat!(
        "/9j/4AAQSkZJRgABAgAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAx",
        "NDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIy",
        "MjIyMjIyMjL/wAARCAAYACADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUF",
        "BAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVW",
        "V1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi",
        "4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAEC",
        "AxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVm",
        "Z2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq",
        "8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDyODTeny1pwab0+WtyDTeny1pwab0+Woq43zMcvzHbUw4NN6fLWpBpvT5a24NN6fLWpBpv",
        "T5a8yrjfM+5y/MdtSpBpvT5a04NN6fLRRXl1asj8Uy+vPTU04NN6fLWpBpvT5aKK8utVkfc5fXnpqf/Z"
    );

    const PLAIN_PNG_BASE64: &str = "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAYAAADED76LAAAADUlEQVR4XmNgGAUgAAABCAABPnZNkgAAAABJRU5ErkJggg==";

    fn plain_jpeg() -> Vec<u8> {
        STANDARD.decode(PLAIN_JPEG_BASE64).unwrap()
    }

    fn plain_png() -> Vec<u8> {
        STANDARD.decode(PLAIN_PNG_BASE64).unwrap()
    }

    fn segment(marker: u8, payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(4 + payload.len());
        out.push(0xFF);
        out.push(marker);
        out.extend_from_slice(&((payload.len() + 2) as u16).to_be_bytes());
        out.extend_from_slice(payload);
        out
    }

    fn phone_jpeg() -> Vec<u8> {
        let plain = plain_jpeg();
        let exif = b"Exif\0\0MM\0*GPS Paris 48.8650 2.3780 SERIAL-123";
        let xmp = b"http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>Maxime</x:xmpmeta>";
        let mpf = b"MPF\0secret preview";
        let icc = b"ICC_PROFILE\0\x01\x01fakeprofile";
        let trailer = b"ftypmp42 VIDEO WITH GPS";
        let mut out = Vec::new();
        out.extend_from_slice(&plain[..2]);
        out.extend_from_slice(&segment(0xE1, exif));
        out.extend_from_slice(&segment(0xE1, xmp));
        out.extend_from_slice(&segment(0xE2, mpf));
        out.extend_from_slice(&segment(0xE2, icc));
        out.extend_from_slice(&segment(0xFE, b"Shot by Maxime"));
        out.extend_from_slice(&plain[2..]);
        out.extend_from_slice(trailer);
        out
    }

    fn contains_ascii(haystack: &[u8], needle: &str) -> bool {
        let n = needle.as_bytes();
        !n.is_empty() && haystack.windows(n.len()).any(|w| w == n)
    }

    fn index_of_ascii(haystack: &[u8], needle: &[u8]) -> Option<usize> {
        haystack.windows(needle.len()).position(|w| w == needle)
    }

    fn index_of_marker(bytes: &[u8], marker: u8) -> Option<usize> {
        bytes
            .windows(2)
            .position(|w| w[0] == 0xFF && w[1] == marker)
    }

    fn decodes(bytes: &[u8]) -> bool {
        if bytes.len() < 4 || index_of_marker(bytes, 0xD8) != Some(0) {
            return false;
        }
        let Some(sof) = index_of_marker(bytes, 0xC0) else {
            return false;
        };
        let Some(scan) = index_of_marker(bytes, 0xDA) else {
            return false;
        };
        if scan < sof {
            return false;
        }
        let height = u16::from_be_bytes([bytes[sof + 5], bytes[sof + 6]]);
        let width = u16::from_be_bytes([bytes[sof + 7], bytes[sof + 8]]);
        let end = bytes[scan..].windows(2).position(|w| w == [0xFF, 0xD9]);
        width == 32 && height == 24 && end.is_some()
    }

    fn valid_png(bytes: &[u8]) -> bool {
        let mut i = 8usize;
        while i + 12 <= bytes.len() {
            let length = i32::from_be_bytes([bytes[i], bytes[i + 1], bytes[i + 2], bytes[i + 3]]);
            if length < 0 || i + 12 + length as usize > bytes.len() {
                return false;
            }
            let len = length as usize;
            let mut hasher = crc32fast::Hasher::new();
            hasher.update(&bytes[i + 4..i + 8 + len]);
            let crc = hasher.finalize();
            let stored = u32::from_be_bytes([
                bytes[i + 8 + len],
                bytes[i + 9 + len],
                bytes[i + 10 + len],
                bytes[i + 11 + len],
            ]);
            if crc != stored {
                return false;
            }
            if &bytes[i + 4..i + 8] == b"IEND" {
                return i + 12 + len == bytes.len();
            }
            i += 12 + len;
        }
        false
    }

    fn make_png_chunk(chunk_type: &[u8; 4], data: &[u8]) -> Vec<u8> {
        let mut out = Vec::new();
        write_png_chunk(&mut out, *chunk_type, data);
        out
    }

    fn riff_chunk(chunk_type: &[u8; 4], data: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(8 + data.len() + (data.len() & 1));
        out.extend_from_slice(chunk_type);
        out.extend_from_slice(&(data.len() as u32).to_le_bytes());
        out.extend_from_slice(data);
        if data.len() & 1 == 1 {
            out.push(0);
        }
        out
    }

    fn wrap_webp(chunks: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(12 + chunks.len());
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&((chunks.len() + 4) as u32).to_le_bytes());
        out.extend_from_slice(b"WEBP");
        out.extend_from_slice(chunks);
        out
    }

    #[derive(Debug, PartialEq)]
    enum TiffVal {
        Str(String),
        Num(u32),
        Rationals(Vec<f64>),
    }

    struct Tiff {
        ifd0: HashMap<u16, TiffVal>,
        exif: HashMap<u16, TiffVal>,
        gps: HashMap<u16, TiffVal>,
        ifd0_order: Vec<u16>,
    }

    impl Tiff {
        fn parse(b: &[u8]) -> Self {
            let mut tiff = Self {
                ifd0: HashMap::new(),
                exif: HashMap::new(),
                gps: HashMap::new(),
                ifd0_order: Vec::new(),
            };
            if b.len() >= 8 {
                let off = Self::u32(b, 4) as usize;
                Self::read(b, off, &mut tiff.ifd0, &mut tiff.ifd0_order);
                if let Some(TiffVal::Num(exif_off)) = tiff.ifd0.get(&0x8769) {
                    let mut order = Vec::new();
                    Self::read(b, *exif_off as usize, &mut tiff.exif, &mut order);
                }
                if let Some(TiffVal::Num(gps_off)) = tiff.ifd0.get(&0x8825) {
                    let mut order = Vec::new();
                    Self::read(b, *gps_off as usize, &mut tiff.gps, &mut order);
                }
            }
            tiff
        }

        fn u16(b: &[u8], at: usize) -> u16 {
            u16::from_be_bytes([b[at], b[at + 1]])
        }

        fn u32(b: &[u8], at: usize) -> u32 {
            u32::from_be_bytes([b[at], b[at + 1], b[at + 2], b[at + 3]])
        }

        fn read(b: &[u8], offset: usize, into: &mut HashMap<u16, TiffVal>, order: &mut Vec<u16>) {
            let n = Self::u16(b, offset) as usize;
            for k in 0..n {
                let e = offset + 2 + k * 12;
                let tag = Self::u16(b, e);
                let typ = Self::u16(b, e + 2);
                let count = Self::u32(b, e + 4) as usize;
                order.push(tag);
                let val = match typ {
                    2 => {
                        let at = if count <= 4 {
                            e + 8
                        } else {
                            Self::u32(b, e + 8) as usize
                        };
                        TiffVal::Str(
                            std::str::from_utf8(&b[at..at + count - 1])
                                .unwrap()
                                .to_string(),
                        )
                    }
                    3 => TiffVal::Num(u32::from(Self::u16(b, e + 8))),
                    4 => TiffVal::Num(Self::u32(b, e + 8)),
                    5 => {
                        let base = Self::u32(b, e + 8) as usize;
                        let vals = (0..count)
                            .map(|i| {
                                let at = base + i * 8;
                                f64::from(Self::u32(b, at)) / f64::from(Self::u32(b, at + 4))
                            })
                            .collect();
                        TiffVal::Rationals(vals)
                    }
                    _ => TiffVal::Num(count as u32),
                };
                into.insert(tag, val);
            }
        }
    }

    #[test]
    fn jpeg_loses_every_secret_but_keeps_the_picture() {
        let dirty = phone_jpeg();
        assert!(decodes(&dirty));
        let clean = strip(&dirty, None).unwrap();
        assert!(decodes(&clean));
        for secret in [
            "GPS", "SERIAL", "Maxime", "xmpmeta", "MPF", "VIDEO", "secret",
        ] {
            assert!(!contains_ascii(&clean, secret), "found {secret}");
        }
        assert!(contains_ascii(&clean, "ICC_PROFILE"));
        let plain = plain_jpeg();
        let scan = index_of_marker(&plain, 0xDA).unwrap();
        let clean_scan = index_of_marker(&clean, 0xDA).unwrap();
        assert_eq!(&plain[scan..], &clean[clean_scan..]);
    }

    #[test]
    fn clean_jpeg_is_unchanged_apart_from_its_metadata() {
        let plain = plain_jpeg();
        let clean = strip(&plain, None).unwrap();
        assert_eq!(plain, clean);
    }

    #[test]
    fn kept_exif_is_written_first() {
        let exif = exif_writer::build(&KeptExif {
            orientation: 6,
            date_time_original: Some("2026:10:10 18:42:07".to_string()),
            ..KeptExif::default()
        })
        .unwrap();
        let clean = strip(&phone_jpeg(), Some(&exif)).unwrap();
        assert!(decodes(&clean));
        assert_eq!(0xE1, clean[3]);
        assert!(contains_ascii(&clean, "2026:10:10 18:42:07"));
        assert!(!contains_ascii(&clean, "GPS"));
        let tiff = Tiff::parse(&clean[4 + 2 + 6..4 + 2 + exif.len()]);
        assert_eq!(Some(&TiffVal::Num(6)), tiff.ifd0.get(&0x0112));
    }

    #[test]
    fn broken_jpeg_is_refused() {
        let plain = plain_jpeg();
        assert!(strip(&plain[..plain.len() / 2], None).is_err());
        assert!(strip(&[0xFF, 0xD8, 0xFF, 0xE1, 0x7F, 0x7F], None).is_err());
        assert!(strip(b"hello world, not a photo", None).is_err());
    }

    #[test]
    fn nothing_kept_means_no_exif() {
        assert!(exif_writer::build(&KeptExif::default()).is_none());
        assert!(exif_writer::build(&KeptExif {
            orientation: 1,
            make: Some("  ".to_string()),
            ..KeptExif::default()
        })
        .is_none());
    }

    #[test]
    fn exif_writer_structure() {
        let exif = exif_writer::build(&KeptExif {
            orientation: 8,
            make: Some("Google".to_string()),
            model: Some("Pixel 8 Pro".to_string()),
            artist: Some("Maxime".to_string()),
            date_time_original: Some("2026:10:10 18:42:07".to_string()),
            latitude: Some(48.865),
            longitude: Some(-2.378),
            ..KeptExif::default()
        })
        .unwrap();
        assert_eq!(b"Exif\0\0", &exif[..6]);
        let tiff = Tiff::parse(&exif[6..]);
        assert_eq!(
            Some(&TiffVal::Str("Google".to_string())),
            tiff.ifd0.get(&0x010F)
        );
        assert_eq!(
            Some(&TiffVal::Str("Pixel 8 Pro".to_string())),
            tiff.ifd0.get(&0x0110)
        );
        assert_eq!(Some(&TiffVal::Num(8)), tiff.ifd0.get(&0x0112));
        assert_eq!(
            Some(&TiffVal::Str("Maxime".to_string())),
            tiff.ifd0.get(&0x013B)
        );
        assert_eq!(
            Some(&TiffVal::Str("2026:10:10 18:42:07".to_string())),
            tiff.exif.get(&0x9003)
        );
        assert_eq!(Some(&TiffVal::Str("N".to_string())), tiff.gps.get(&0x0001));
        assert_eq!(Some(&TiffVal::Str("W".to_string())), tiff.gps.get(&0x0003));
        let Some(TiffVal::Rationals(lat)) = tiff.gps.get(&0x0002) else {
            panic!("expected rationals");
        };
        assert!((48.865 - (lat[0] + lat[1] / 60.0 + lat[2] / 3600.0)).abs() < 1e-6);
        let mut sorted = tiff.ifd0_order.clone();
        sorted.sort();
        assert_eq!(sorted, tiff.ifd0_order);
    }

    #[test]
    fn odd_text_is_cleaned() {
        let exif = exif_writer::build(&KeptExif {
            make: Some("Ça\0va".to_string()),
            date_time_original: Some("hier".to_string()),
            ..KeptExif::default()
        })
        .unwrap();
        let tiff = Tiff::parse(&exif[6..]);
        assert_eq!(
            Some(&TiffVal::Str("ava".to_string())),
            tiff.ifd0.get(&0x010F)
        );
        assert!(!tiff.exif.contains_key(&0x9003));
        assert!(!tiff.ifd0.contains_key(&0x0132));
    }

    #[test]
    fn png_text_chunks_are_dropped() {
        let png_bytes = plain_png();
        let iend = png_bytes.len() - 12;
        let mut dirty = Vec::new();
        dirty.extend_from_slice(&png_bytes[..iend]);
        dirty.extend_from_slice(&make_png_chunk(b"tEXt", b"Author\0Maxime"));
        dirty.extend_from_slice(&make_png_chunk(b"eXIf", b"MM\0*GPS"));
        dirty.extend_from_slice(&png_bytes[iend..]);

        let clean = strip(&dirty, None).unwrap();
        assert!(!contains_ascii(&clean, "Maxime"));
        assert!(!contains_ascii(&clean, "GPS"));
        assert_eq!(png_bytes, clean);
        assert!(valid_png(&clean));
    }

    #[test]
    fn webp_exif_and_xmp_are_dropped_and_flags_cleared() {
        let vp8x = [0x0Cu8, 0, 0, 0, 7, 0, 0, 7, 0, 0];
        let vp8l = [0x2Fu8, 1, 2, 3, 4];
        let mut chunks = Vec::new();
        chunks.extend_from_slice(&riff_chunk(b"VP8X", &vp8x));
        chunks.extend_from_slice(&riff_chunk(b"VP8L", &vp8l));
        chunks.extend_from_slice(&riff_chunk(b"EXIF", b"GPS 48.8"));
        chunks.extend_from_slice(&riff_chunk(b"XMP ", b"<x>Maxime</x>"));
        let dirty = wrap_webp(&chunks);

        let clean = strip(&dirty, None).unwrap();
        assert!(!contains_ascii(&clean, "GPS"));
        assert!(!contains_ascii(&clean, "Maxime"));

        let mut expected_chunks = Vec::new();
        expected_chunks.extend_from_slice(&riff_chunk(b"VP8X", &[0, 0, 0, 0, 7, 0, 0, 7, 0, 0]));
        expected_chunks.extend_from_slice(&riff_chunk(b"VP8L", &vp8l));
        assert_eq!(wrap_webp(&expected_chunks), clean);
    }

    #[test]
    fn kept_exif_goes_back_into_png_before_the_image_data() {
        let png_bytes = plain_png();
        let iend = png_bytes.len() - 12;
        let mut dirty = Vec::new();
        dirty.extend_from_slice(&png_bytes[..iend]);
        dirty.extend_from_slice(&make_png_chunk(b"tEXt", b"Author\0Maxime"));
        dirty.extend_from_slice(&png_bytes[iend..]);

        let exif = exif_writer::build(&KeptExif {
            date_time_original: Some("2026:10:10 18:42:07".to_string()),
            ..KeptExif::default()
        })
        .unwrap();
        let clean = strip(&dirty, Some(&exif)).unwrap();
        assert!(!contains_ascii(&clean, "Maxime"));
        assert!(contains_ascii(&clean, "2026:10:10 18:42:07"));

        let exif_pos = index_of_ascii(&clean, b"eXIf").unwrap();
        let idat_pos = index_of_ascii(&clean, b"IDAT").unwrap();
        assert!(exif_pos < idat_pos);
        assert!(valid_png(&clean));

        let chunk = exif_pos - 4;
        let length = u32::from_be_bytes([
            clean[chunk],
            clean[chunk + 1],
            clean[chunk + 2],
            clean[chunk + 3],
        ]) as usize;
        assert_eq!(&exif[6..], &clean[chunk + 8..chunk + 8 + length]);
        let mut hasher = crc32fast::Hasher::new();
        hasher.update(&clean[chunk + 4..chunk + 8 + length]);
        let stored_crc = u32::from_be_bytes([
            clean[chunk + 8 + length],
            clean[chunk + 9 + length],
            clean[chunk + 10 + length],
            clean[chunk + 11 + length],
        ]);
        assert_eq!(hasher.finalize(), stored_crc);
    }

    #[test]
    fn kept_exif_goes_back_into_an_extended_webp() {
        let vp8x = [0x0Cu8, 0, 0, 0, 7, 0, 0, 7, 0, 0];
        let vp8l = [0x2Fu8, 1, 2, 3, 4];
        let mut chunks = Vec::new();
        chunks.extend_from_slice(&riff_chunk(b"VP8X", &vp8x));
        chunks.extend_from_slice(&riff_chunk(b"VP8L", &vp8l));
        chunks.extend_from_slice(&riff_chunk(b"EXIF", b"GPS 48.8"));
        let dirty = wrap_webp(&chunks);

        let exif = exif_writer::build(&KeptExif {
            date_time_original: Some("2026:10:10 18:42:07".to_string()),
            ..KeptExif::default()
        })
        .unwrap();
        let clean = strip(&dirty, Some(&exif)).unwrap();
        assert!(!contains_ascii(&clean, "GPS"));
        let tiff = &exif[6..];
        let mut expected_chunks = Vec::new();
        expected_chunks.extend_from_slice(&riff_chunk(b"VP8X", &[0x08, 0, 0, 0, 7, 0, 0, 7, 0, 0]));
        expected_chunks.extend_from_slice(&riff_chunk(b"VP8L", &vp8l));
        expected_chunks.extend_from_slice(&riff_chunk(b"EXIF", tiff));
        assert_eq!(wrap_webp(&expected_chunks), clean);
    }

    #[test]
    fn simple_webp_has_no_room_for_exif() {
        let vp8 = [1u8, 2, 3, 4];
        let plain = wrap_webp(&riff_chunk(b"VP8 ", &vp8));
        let exif = exif_writer::build(&KeptExif {
            date_time_original: Some("2026:10:10 18:42:07".to_string()),
            ..KeptExif::default()
        });
        assert_eq!(plain, strip(&plain, exif.as_deref()).unwrap());
    }
}
