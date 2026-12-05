//! Minimal Big-Endian TIFF APP1 EXIF builder, mirroring `core/wipe/ExifWriter.kt`.
//!
//! Writes back only orientation (`2..=8`) and the fields explicitly chosen by the user.

const BYTE: u16 = 1;
const ASCII: u16 = 2;
const SHORT: u16 = 3;
const LONG: u16 = 4;
const RATIONAL: u16 = 5;

/// Metadata explicitly preserved when rewriting a cleaned photo.
#[derive(Debug, Clone, PartialEq)]
pub struct KeptExif {
    /// EXIF orientation `1..=8` (`1` = normal, omitted).
    pub orientation: u16,
    pub make: Option<String>,
    pub model: Option<String>,
    pub artist: Option<String>,
    pub copyright: Option<String>,
    /// EXIF timestamp `"YYYY:MM:DD HH:MM:SS"`.
    pub date_time_original: Option<String>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

impl Default for KeptExif {
    fn default() -> Self {
        Self {
            orientation: 1,
            make: None,
            model: None,
            artist: None,
            copyright: None,
            date_time_original: None,
            latitude: None,
            longitude: None,
        }
    }
}

struct Entry {
    tag: u16,
    typ: u16,
    count: u32,
    data: Vec<u8>,
}

/// Builds a JPEG APP1 EXIF payload (`"Exif\0\0"` + big-endian TIFF structure), or `None` when
/// there is nothing to write (normal orientation and no valid kept fields).
pub fn build(kept: &KeptExif) -> Option<Vec<u8>> {
    let mut ifd0 = Vec::new();
    let mut exif = Vec::new();
    let mut gps = Vec::new();

    if let Some(make) = kept.make.as_deref().and_then(clean) {
        ifd0.push(ascii_entry(0x010F, &make));
    }
    if let Some(model) = kept.model.as_deref().and_then(clean) {
        ifd0.push(ascii_entry(0x0110, &model));
    }
    if (2..=8).contains(&kept.orientation) {
        let o = kept.orientation.to_be_bytes();
        ifd0.push(Entry {
            tag: 0x0112,
            typ: SHORT,
            count: 1,
            data: vec![o[0], o[1], 0, 0],
        });
    }
    if let Some(artist) = kept.artist.as_deref().and_then(clean) {
        ifd0.push(ascii_entry(0x013B, &artist));
    }
    if let Some(copyright) = kept.copyright.as_deref().and_then(clean) {
        ifd0.push(ascii_entry(0x8298, &copyright));
    }
    if let Some(dt) = kept.date_time_original.as_deref().and_then(clean_date) {
        ifd0.push(ascii_entry(0x0132, dt));
        exif.push(ascii_entry(0x9003, dt));
    }
    if let (Some(lat), Some(lon)) = (kept.latitude, kept.longitude) {
        if lat.is_finite() && lon.is_finite() && lat.abs() <= 90.0 && lon.abs() <= 180.0 {
            gps.push(Entry {
                tag: 0x0000,
                typ: BYTE,
                count: 4,
                data: vec![2, 2, 0, 0],
            });
            gps.push(ascii_entry(0x0001, if lat < 0.0 { "S" } else { "N" }));
            gps.push(Entry {
                tag: 0x0002,
                typ: RATIONAL,
                count: 3,
                data: degrees(lat.abs()),
            });
            gps.push(ascii_entry(0x0003, if lon < 0.0 { "W" } else { "E" }));
            gps.push(Entry {
                tag: 0x0004,
                typ: RATIONAL,
                count: 3,
                data: degrees(lon.abs()),
            });
        }
    }

    if ifd0.is_empty() && exif.is_empty() && gps.is_empty() {
        return None;
    }

    if !exif.is_empty() {
        ifd0.push(Entry {
            tag: 0x8769,
            typ: LONG,
            count: 1,
            data: vec![0; 4],
        });
    }
    if !gps.is_empty() {
        ifd0.push(Entry {
            tag: 0x8825,
            typ: LONG,
            count: 1,
            data: vec![0; 4],
        });
    }
    ifd0.sort_by_key(|e| e.tag);

    let ifd0_offset = 8u32;
    let exif_offset = ifd0_offset + ifd_size(&ifd0);
    let gps_offset = exif_offset + if exif.is_empty() { 0 } else { ifd_size(&exif) };

    for entry in &mut ifd0 {
        match entry.tag {
            0x8769 => entry.data = exif_offset.to_be_bytes().to_vec(),
            0x8825 => entry.data = gps_offset.to_be_bytes().to_vec(),
            _ => {}
        }
    }

    let mut out = Vec::new();
    out.extend_from_slice(b"Exif\0\0");
    out.extend_from_slice(&[b'M', b'M', 0, 42]);
    out.extend_from_slice(&ifd0_offset.to_be_bytes());
    write_ifd(&mut out, &ifd0, ifd0_offset);
    if !exif.is_empty() {
        write_ifd(&mut out, &exif, exif_offset);
    }
    if !gps.is_empty() {
        write_ifd(&mut out, &gps, gps_offset);
    }
    Some(out)
}

/// Formats coordinates with dot decimals (`"48.8650, 2.3780"`).
pub fn coordinates(lat: f64, lon: f64) -> String {
    format!("{lat:.4}, {lon:.4}")
}

fn pad(n: usize) -> usize {
    n + (n & 1)
}

fn ifd_size(entries: &[Entry]) -> u32 {
    let tail: usize = entries
        .iter()
        .map(|e| {
            if e.data.len() > 4 {
                pad(e.data.len())
            } else {
                0
            }
        })
        .sum();
    (2 + entries.len() * 12 + 4 + tail) as u32
}

fn write_ifd(out: &mut Vec<u8>, entries: &[Entry], offset: u32) {
    out.extend_from_slice(&(entries.len() as u16).to_be_bytes());
    let mut data_offset = offset + 2 + (entries.len() as u32) * 12 + 4;
    let mut tail = Vec::new();
    for e in entries {
        out.extend_from_slice(&e.tag.to_be_bytes());
        out.extend_from_slice(&e.typ.to_be_bytes());
        out.extend_from_slice(&e.count.to_be_bytes());
        if e.data.len() <= 4 {
            out.extend_from_slice(&e.data);
            out.resize(out.len() + (4 - e.data.len()), 0);
        } else {
            out.extend_from_slice(&data_offset.to_be_bytes());
            tail.extend_from_slice(&e.data);
            if e.data.len() & 1 == 1 {
                tail.push(0);
            }
            data_offset += pad(e.data.len()) as u32;
        }
    }
    out.extend_from_slice(&0u32.to_be_bytes());
    out.extend_from_slice(&tail);
}

fn ascii_entry(tag: u16, text: &str) -> Entry {
    let mut bytes = Vec::with_capacity(text.len() + 1);
    bytes.extend_from_slice(text.as_bytes());
    bytes.push(0);
    Entry {
        tag,
        typ: ASCII,
        count: bytes.len() as u32,
        data: bytes,
    }
}

/// Keeps printable ASCII (`0x20..=0x7E`), trims, caps to 64 characters; returns `None` when empty.
fn clean(text: &str) -> Option<String> {
    let filtered: String = text.chars().filter(|&c| (' '..='~').contains(&c)).collect();
    let trimmed = filtered.trim();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.chars().take(64).collect())
    }
}

/// Validates `"YYYY:MM:DD HH:MM:SS"`.
fn clean_date(text: &str) -> Option<&str> {
    let s = text.trim();
    let b = s.as_bytes();
    if b.len() != 19 {
        return None;
    }
    let digits = [0, 1, 2, 3, 5, 6, 8, 9, 11, 12, 14, 15, 17, 18];
    let colons = [4, 7, 13, 16];
    if digits.iter().all(|&i| b[i].is_ascii_digit())
        && colons.iter().all(|&i| b[i] == b':')
        && b[10] == b' '
    {
        Some(s)
    } else {
        None
    }
}

/// Encodes non-negative decimal degrees as three big-endian RATIONALs `(d/1, m/1, s*10000/10000)`.
fn degrees(value: f64) -> Vec<u8> {
    let d = value as u32;
    let minutes_full = (value - f64::from(d)) * 60.0;
    let m = minutes_full as u32;
    let s = ((minutes_full - f64::from(m)) * 60.0 * 10_000.0 + 0.5).floor() as u32;
    let mut out = Vec::with_capacity(24);
    out.extend_from_slice(&d.to_be_bytes());
    out.extend_from_slice(&1u32.to_be_bytes());
    out.extend_from_slice(&m.to_be_bytes());
    out.extend_from_slice(&1u32.to_be_bytes());
    out.extend_from_slice(&s.to_be_bytes());
    out.extend_from_slice(&10_000u32.to_be_bytes());
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn coordinates_use_dot_decimal() {
        assert_eq!("48.8650, 2.3780", coordinates(48.865, 2.378));
        assert_eq!("-33.8688, -74.0060", coordinates(-33.8688, -74.006));
    }

    #[test]
    fn rejects_out_of_range_gps_and_orientation() {
        assert!(build(&KeptExif {
            orientation: 9,
            latitude: Some(91.0),
            longitude: Some(0.0),
            ..KeptExif::default()
        })
        .is_none());
        assert!(build(&KeptExif {
            latitude: Some(f64::NAN),
            longitude: Some(2.0),
            ..KeptExif::default()
        })
        .is_none());
    }
}
