//! 4-connected magic-wand flood-fill background cutout on ARGB (`0xAARRGGBB`) pixels,
//! mirroring `core/sticker/Cutout.kt`.

use gulp_foundation::GulpError;

/// Default per-channel colour tolerance (`0..=255`).
pub const DEFAULT_TOLERANCE: i32 = 42;

/// Computes the background removal mask (`true` = remove) of `pixels` (`width × height`, ARGB).
///
/// Flood-fills 4-connected pixels matching each seed's reference colour within `tolerance`
/// from all border pixels (when `from_edges` is true) and each in-bounds point in `seeds`.
pub fn mask(
    pixels: &[u32],
    width: usize,
    height: usize,
    tolerance: i32,
    from_edges: bool,
    seeds: &[(i32, i32)],
) -> Result<Vec<bool>, GulpError> {
    let total = width
        .checked_mul(height)
        .ok_or_else(|| GulpError::InvalidInput("Taille incohérente".to_string()))?;
    if pixels.len() != total {
        return Err(GulpError::InvalidInput("Taille incohérente".to_string()));
    }
    let mut removed = vec![false; total];
    let mut stack = Vec::with_capacity(total.min(4096));

    let mut flood = |start: usize| {
        if removed[start] {
            return;
        }
        let reference = pixels[start];
        stack.clear();
        stack.push(start);
        removed[start] = true;
        while let Some(i) = stack.pop() {
            let x = i % width;
            let y = i / width;
            if x > 0 && visit(i - 1, reference, pixels, &mut removed, tolerance) {
                stack.push(i - 1);
            }
            if x + 1 < width && visit(i + 1, reference, pixels, &mut removed, tolerance) {
                stack.push(i + 1);
            }
            if y > 0 && visit(i - width, reference, pixels, &mut removed, tolerance) {
                stack.push(i - width);
            }
            if y + 1 < height && visit(i + width, reference, pixels, &mut removed, tolerance) {
                stack.push(i + width);
            }
        }
    };

    if from_edges && width > 0 && height > 0 {
        for x in 0..width {
            flood(x);
            flood((height - 1) * width + x);
        }
        for y in 0..height {
            flood(y * width);
            flood(y * width + width - 1);
        }
    }

    for &(sx, sy) in seeds {
        if sx >= 0 && sy >= 0 && (sx as usize) < width && (sy as usize) < height {
            flood((sy as usize) * width + sx as usize);
        }
    }

    Ok(removed)
}

fn visit(i: usize, reference: u32, pixels: &[u32], removed: &mut [bool], tolerance: i32) -> bool {
    if removed[i] || !close(pixels[i], reference, tolerance) {
        return false;
    }
    removed[i] = true;
    true
}

/// Returns whether two ARGB colours are within `tolerance` per channel (two pixels with
/// `alpha < 16` are always considered close).
pub const fn close(a: u32, b: u32, tolerance: i32) -> bool {
    let alpha_a = (a >> 24) as i32;
    let alpha_b = (b >> 24) as i32;
    if alpha_a < 16 && alpha_b < 16 {
        return true;
    }
    if (alpha_a - alpha_b).abs() > tolerance {
        return false;
    }
    let dr = (((a >> 16) & 0xFF) as i32 - ((b >> 16) & 0xFF) as i32).abs();
    let dg = (((a >> 8) & 0xFF) as i32 - ((b >> 8) & 0xFF) as i32).abs();
    let db = ((a & 0xFF) as i32 - (b & 0xFF) as i32).abs();
    let max_rg = if dr >= dg { dr } else { dg };
    let max_rgb = if max_rg >= db { max_rg } else { db };
    max_rgb <= tolerance
}

/// Applies `removed` to `pixels` in place: removed pixels become `0`, and kept 4-neighbors
/// touching the removed area get half their alpha (`(alpha / 2)`) to soften the cut edge.
pub fn apply(pixels: &mut [u32], width: usize, height: usize, removed: &[bool]) {
    if pixels.len() != width.saturating_mul(height) || removed.len() != pixels.len() {
        return;
    }
    let mut edge = vec![false; pixels.len()];
    for i in 0..pixels.len() {
        if removed[i] {
            continue;
        }
        let x = i % width;
        let y = i / width;
        edge[i] = (x > 0 && removed[i - 1])
            || (x + 1 < width && removed[i + 1])
            || (y > 0 && removed[i - width])
            || (y + 1 < height && removed[i + width]);
    }
    for i in 0..pixels.len() {
        if removed[i] {
            pixels[i] = 0;
        } else if edge[i] {
            pixels[i] = (((pixels[i] >> 24) / 2) << 24) | (pixels[i] & 0x00FF_FFFF);
        }
    }
}

/// Fraction (`0.0..=1.0`) of pixels marked removed.
pub fn share(removed: &[bool]) -> f32 {
    if removed.is_empty() {
        return 0.0;
    }
    let count = removed.iter().filter(|&&b| b).count();
    count as f32 / removed.len() as f32
}
