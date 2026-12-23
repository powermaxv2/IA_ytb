//! RIFF/ANMF animated WebP parser and assembler, mirroring `core/sticker/AnimatedWebp.kt`.

use gulp_foundation::GulpError;

/// One image chunk (`ALPH`, `VP8 `, or `VP8L`) extracted from a still WebP.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Chunk {
    pub four_cc: [u8; 4],
    pub data: Vec<u8>,
}

impl Chunk {
    pub fn four_cc_str(&self) -> &str {
        std::str::from_utf8(&self.four_cc).unwrap_or("")
    }
}

/// Parsed still WebP metadata and image chunks ready to pack into an `ANMF` frame.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Still {
    pub width: u32,
    pub height: u32,
    pub chunks: Vec<Chunk>,
    pub has_alpha: bool,
}

/// Parses a still WebP (simple `VP8 `, simple `VP8L`, or `VP8X` + `ALPH` + `VP8 `).
/// Rejects animated WebP (`ANIM`/`ANMF`), truncated files, and non-WebP streams.
pub fn parse(bytes: &[u8]) -> Result<Still, GulpError> {
    if bytes.len() < 20 || &bytes[0..4] != b"RIFF" || &bytes[8..12] != b"WEBP" {
        return Err(GulpError::InvalidInput("Pas un fichier WebP".to_string()));
    }
    let riff_declared = u32_le(bytes, 4) as u64;
    let end = (bytes.len() as u64).min(8u64.saturating_add(riff_declared)) as usize;

    let mut at = 12usize;
    let mut width = 0u32;
    let mut height = 0u32;
    let mut alpha = false;
    let mut chunks = Vec::new();

    while at + 8 <= end {
        let four_cc: [u8; 4] = [bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]];
        let raw_size =
            i32::from_le_bytes([bytes[at + 4], bytes[at + 5], bytes[at + 6], bytes[at + 7]]);
        let start = at + 8;
        if raw_size < 0 || (start as u64) + (raw_size as u64) > end as u64 {
            return Err(GulpError::ParseError("WebP tronqué".to_string()));
        }
        let size = raw_size as usize;
        let data = &bytes[start..start + size];

        match &four_cc {
            b"VP8X" => {
                if size < 10 {
                    return Err(GulpError::ParseError("VP8X trop court".to_string()));
                }
                alpha = (data[0] & 0x10) != 0;
                width = u24_le(data, 4) + 1;
                height = u24_le(data, 7) + 1;
            }
            b"ANIM" | b"ANMF" => {
                return Err(GulpError::InvalidInput(
                    "Cette image est déjà animée".to_string(),
                ));
            }
            b"ALPH" => {
                alpha = true;
                chunks.push(Chunk {
                    four_cc,
                    data: data.to_vec(),
                });
            }
            b"VP8 " => {
                if width == 0 {
                    if size < 10 {
                        return Err(GulpError::ParseError("VP8 trop court".to_string()));
                    }
                    width = u32::from(u16_le(data, 6) & 0x3FFF);
                    height = u32::from(u16_le(data, 8) & 0x3FFF);
                }
                chunks.push(Chunk {
                    four_cc,
                    data: data.to_vec(),
                });
            }
            b"VP8L" => {
                if size < 5 || data[0] != 0x2F {
                    return Err(GulpError::ParseError("VP8L invalide".to_string()));
                }
                let bits = u32_le(data, 1);
                if width == 0 {
                    width = (bits & 0x3FFF) + 1;
                    height = ((bits >> 14) & 0x3FFF) + 1;
                }
                alpha |= ((bits >> 28) & 1) != 0;
                chunks.push(Chunk {
                    four_cc,
                    data: data.to_vec(),
                });
            }
            // ICCP, EXIF, XMP and unknown chunks are dropped.
            _ => {}
        }

        at = start + size + (size & 1);
    }

    if !chunks
        .iter()
        .any(|c| &c.four_cc == b"VP8 " || &c.four_cc == b"VP8L")
    {
        return Err(GulpError::ParseError("WebP sans image".to_string()));
    }
    if width == 0 || height == 0 {
        return Err(GulpError::ParseError(
            "Taille de l'image inconnue".to_string(),
        ));
    }

    Ok(Still {
        width,
        height,
        chunks,
        has_alpha: alpha,
    })
}

/// Assembles an animated WebP container looping forever with transparent background,
/// no-blend (`0x02`), and dispose-to-background (`0x01`) flags on every frame (`0x03`).
pub fn assemble(
    frames: &[&[u8]],
    durations_ms: &[u32],
    width: u32,
    height: u32,
) -> Result<Vec<u8>, GulpError> {
    if frames.is_empty() {
        return Err(GulpError::InvalidInput("Aucune image".to_string()));
    }
    if frames.len() != durations_ms.len() {
        return Err(GulpError::InvalidInput("Une durée par image".to_string()));
    }
    if !(1..=16384).contains(&width) || !(1..=16384).contains(&height) {
        return Err(GulpError::InvalidInput("Taille invalide".to_string()));
    }

    let stills: Vec<Still> = frames
        .iter()
        .map(|f| parse(f))
        .collect::<Result<Vec<_>, _>>()?;
    let alpha = stills.iter().any(|s| s.has_alpha);

    let mut body = Vec::new();
    body.extend_from_slice(b"WEBP");

    let mut vp8x = [0u8; 10];
    vp8x[0] = (if alpha { 0x10 } else { 0 }) | 0x02;
    put24_le(&mut vp8x, 4, width - 1);
    put24_le(&mut vp8x, 7, height - 1);
    write_chunk(&mut body, *b"VP8X", &vp8x);

    // ANIM: transparent background (4 zero bytes), loop count 0 = forever (2 zero bytes).
    write_chunk(&mut body, *b"ANIM", &[0u8; 6]);

    for (index, still) in stills.iter().enumerate() {
        if still.width > width || still.height > height {
            return Err(GulpError::InvalidInput(format!(
                "Image {} plus grande que la toile",
                index + 1
            )));
        }
        let mut frame = Vec::new();
        let mut header = [0u8; 16];
        put24_le(&mut header, 6, still.width - 1);
        put24_le(&mut header, 9, still.height - 1);
        put24_le(&mut header, 12, durations_ms[index].clamp(1, 0x00FF_FFFF));
        header[15] = 0x03;
        frame.extend_from_slice(&header);
        for chunk in &still.chunks {
            write_chunk(&mut frame, chunk.four_cc, &chunk.data);
        }
        write_chunk(&mut body, *b"ANMF", &frame);
    }

    let mut out = Vec::with_capacity(body.len() + 8);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&(body.len() as u32).to_le_bytes());
    out.extend_from_slice(&body);
    Ok(out)
}

/// Returns `(frame_count, total_duration_ms)` of an animated WebP, or `None` if not animated.
pub fn describe(bytes: &[u8]) -> Option<(usize, u32)> {
    if bytes.len() < 20 || &bytes[0..4] != b"RIFF" || &bytes[8..12] != b"WEBP" {
        return None;
    }
    let riff_declared = u32_le(bytes, 4) as u64;
    let end = (bytes.len() as u64).min(8u64.saturating_add(riff_declared)) as usize;
    let mut at = 12usize;
    let mut frames = 0usize;
    let mut total = 0u32;

    while at + 8 <= end {
        let raw_size =
            i32::from_le_bytes([bytes[at + 4], bytes[at + 5], bytes[at + 6], bytes[at + 7]]);
        if raw_size < 0 || (at as u64) + 8 + (raw_size as u64) > end as u64 {
            return None;
        }
        let size = raw_size as usize;
        if &bytes[at..at + 4] == b"ANMF" && size >= 16 {
            frames += 1;
            total = total.saturating_add(u24_le(bytes, at + 8 + 12));
        }
        at += 8 + size + (size & 1);
    }

    if frames == 0 {
        None
    } else {
        Some((frames, total))
    }
}

fn write_chunk(out: &mut Vec<u8>, four_cc: [u8; 4], data: &[u8]) {
    out.extend_from_slice(&four_cc);
    out.extend_from_slice(&(data.len() as u32).to_le_bytes());
    out.extend_from_slice(data);
    if data.len() & 1 == 1 {
        out.push(0);
    }
}

fn u16_le(b: &[u8], at: usize) -> u16 {
    u16::from_le_bytes([b[at], b[at + 1]])
}

fn u24_le(b: &[u8], at: usize) -> u32 {
    u32::from(b[at]) | (u32::from(b[at + 1]) << 8) | (u32::from(b[at + 2]) << 16)
}

fn u32_le(b: &[u8], at: usize) -> u32 {
    u32::from_le_bytes([b[at], b[at + 1], b[at + 2], b[at + 3]])
}

fn put24_le(b: &mut [u8], at: usize, v: u32) {
    b[at] = (v & 0xFF) as u8;
    b[at + 1] = ((v >> 8) & 0xFF) as u8;
    b[at + 2] = ((v >> 16) & 0xFF) as u8;
}

#[cfg(test)]
mod tests {
    use super::*;
    use base64::{engine::general_purpose::STANDARD, Engine as _};

    fn alpha_webp() -> Vec<u8> {
        STANDARD.decode(
            "UklGRs4AAABXRUJQVlA4WAoAAAAQAAAADwAADwAAQUxQSCcAAAABDzD/ERFCUSSp0VQhAAkrBetI4nnlGRER/Q+AtPJW68XfapWnAQAAVlA4IIAAAACQBACdASoQABAAAUAmJbACdLoBRAPkA3gDYAN8A6wD0APAA+AD9mf0A9oAJUAA/vLrf80DtcllaSSGtXgHfX/77PukmTTHbqR+v/2HXNeG+qPub1wxWrf/Q61tw32JHS6LYxCx/6HXNdNexL7ySxIb2P1k4xxP4FHsJpZIsaAAAA==",
        ).unwrap()
    }

    fn opaque_webp() -> Vec<u8> {
        STANDARD
            .decode("UklGRjoAAABXRUJQVlA4IC4AAACQAQCdASoQABAAAUAmJaACdLoAA5gA/vtV4/+lwf/S4P/pcH/pcH8bss4bpAAA")
            .unwrap()
    }

    fn lossless_webp() -> Vec<u8> {
        STANDARD
            .decode("UklGRjgAAABXRUJQVlA4TCwAAAAvD8ADEA8wyBHzHwxFkaRGU4UAJKwUrCOJ55VnRET0PwDSylutF3+rVZ4GAA==")
            .unwrap()
    }

    fn top_chunks(b: &[u8]) -> Vec<(&str, usize)> {
        let mut out = Vec::new();
        let mut at = 12usize;
        while at + 8 <= b.len() {
            let size = u32_le(b, at + 4) as usize;
            out.push((std::str::from_utf8(&b[at..at + 4]).unwrap(), size));
            at += 8 + size + (size & 1);
        }
        out
    }

    #[test]
    fn reads_the_three_kinds_of_still_webp() {
        let a = parse(&alpha_webp()).unwrap();
        assert_eq!((16, 16), (a.width, a.height));
        assert!(a.has_alpha);
        assert_eq!(
            vec!["ALPH", "VP8 "],
            a.chunks.iter().map(Chunk::four_cc_str).collect::<Vec<_>>()
        );

        let o = parse(&opaque_webp()).unwrap();
        assert_eq!((16, 16), (o.width, o.height));
        assert!(!o.has_alpha);
        assert_eq!(
            vec!["VP8 "],
            o.chunks.iter().map(Chunk::four_cc_str).collect::<Vec<_>>()
        );

        let l = parse(&lossless_webp()).unwrap();
        assert_eq!((16, 16), (l.width, l.height));
        assert!(l.has_alpha);
        assert_eq!(
            vec!["VP8L"],
            l.chunks.iter().map(Chunk::four_cc_str).collect::<Vec<_>>()
        );
    }

    #[test]
    fn assembles_a_valid_animated_riff() {
        let a = alpha_webp();
        let o = opaque_webp();
        let l = lossless_webp();
        let out = assemble(&[&a, &o, &l], &[83, 83, 100], 16, 16).unwrap();
        assert_eq!(b"RIFF", &out[0..4]);
        assert_eq!((out.len() - 8) as u32, u32_le(&out, 4));
        assert_eq!(b"WEBP", &out[8..12]);
        assert_eq!(
            vec!["VP8X", "ANIM", "ANMF", "ANMF", "ANMF"],
            top_chunks(&out)
                .into_iter()
                .map(|(cc, _)| cc)
                .collect::<Vec<_>>()
        );
        assert_eq!(0x12, out[20]);
        assert_eq!(15, out[24]);
        assert_eq!(15, out[27]);
        assert_eq!(0, u32_le(&out, 38));
        assert_eq!(Some((3, 266)), describe(&out));
    }

    #[test]
    fn frames_keep_their_image_chunks_and_do_not_blend() {
        let a = alpha_webp();
        let out = assemble(&[&a], &[100], 16, 16).unwrap();
        assert_eq!(b"ANMF", &out[44..48]);
        let payload = 52;
        assert_eq!(15, out[payload + 6]);
        assert_eq!(100, out[payload + 12]);
        assert_eq!(0x03, out[payload + 15]);
        assert_eq!(b"ALPH", &out[payload + 16..payload + 20]);
        let alph_size = u32_le(&out, payload + 20) as usize;
        let next = payload + 24 + alph_size + (alph_size & 1);
        assert_eq!(b"VP8 ", &out[next..next + 4]);
    }

    #[test]
    fn all_opaque_frames_have_no_alpha_flag() {
        let o = opaque_webp();
        let out = assemble(&[&o, &o], &[50, 50], 16, 16).unwrap();
        assert_eq!(0x02, out[20]);
    }

    #[test]
    fn refuses_what_is_not_a_still_webp() {
        let a = alpha_webp();
        let o = opaque_webp();
        let animated = assemble(&[&o], &[50], 16, 16).unwrap();
        assert!(parse(&animated).is_err());
        assert!(parse(b"RIFF0000WAVEfmt ").is_err());
        assert!(parse(&a[..60]).is_err());
        assert!(assemble(&[], &[], 16, 16).is_err());
        assert!(assemble(&[&o], &[1, 2], 16, 16).is_err());
        assert!(assemble(&[&o], &[1], 8, 8).is_err());
        assert_eq!(None, describe(&o));
    }
}
