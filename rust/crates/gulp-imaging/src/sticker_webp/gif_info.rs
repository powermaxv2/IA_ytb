//! GIF frame count and duration reader, mirroring `core/sticker/GifInfo.kt`.
//!
//! Delays below `20 ms` are normalized to `100 ms` per browser convention.

/// Dimensions, frame count, and total duration (ms) of a GIF.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct GifInfo {
    pub width: u32,
    pub height: u32,
    pub frames: usize,
    pub duration_ms: u64,
}

/// Reads frame count and total animation length from GIF87a/GIF89a bytes.
pub fn read(bytes: &[u8]) -> Option<GifInfo> {
    if bytes.len() < 13 {
        return None;
    }
    let magic = &bytes[0..6];
    if magic != b"GIF87a" && magic != b"GIF89a" {
        return None;
    }
    let width = u32::from(u16::from_le_bytes([bytes[6], bytes[7]]));
    let height = u32::from(u16::from_le_bytes([bytes[8], bytes[9]]));
    let mut at = 13usize;
    let flags = bytes[10];
    if (flags & 0x80) != 0 {
        at += 3 * (1usize << ((flags & 0x07) + 1));
    }

    let mut frames = 0usize;
    let mut total = 0u64;
    let mut pending_delay: i32 = -1;

    while at < bytes.len() {
        match bytes[at] {
            0x21 => {
                if at + 1 >= bytes.len() {
                    break;
                }
                let label = bytes[at + 1];
                at += 2;
                if label == 0xF9 && at + 5 <= bytes.len() && bytes[at] >= 4 {
                    pending_delay =
                        i32::from(u16::from_le_bytes([bytes[at + 2], bytes[at + 3]])) * 10;
                }
                match skip_sub_blocks(bytes, at) {
                    Some(next) => at = next,
                    None => break,
                }
            }
            0x2C => {
                if at + 10 > bytes.len() {
                    break;
                }
                let local = bytes[at + 9];
                at += 10;
                if (local & 0x80) != 0 {
                    at += 3 * (1usize << ((local & 0x07) + 1));
                }
                at += 1; // LZW minimum code size.
                match skip_sub_blocks(bytes, at) {
                    Some(next) => at = next,
                    None => break,
                }
                frames += 1;
                total += if pending_delay < 20 {
                    100
                } else {
                    pending_delay as u64
                };
                pending_delay = -1;
            }
            0x3B => break,
            _ => break,
        }
    }

    if frames == 0 || width == 0 || height == 0 {
        None
    } else {
        Some(GifInfo {
            width,
            height,
            frames,
            duration_ms: total,
        })
    }
}

fn skip_sub_blocks(b: &[u8], start: usize) -> Option<usize> {
    let mut at = start;
    while at < b.len() {
        let size = usize::from(b[at]);
        at += 1;
        if size == 0 {
            return Some(at);
        }
        at = at.checked_add(size)?;
    }
    None
}
