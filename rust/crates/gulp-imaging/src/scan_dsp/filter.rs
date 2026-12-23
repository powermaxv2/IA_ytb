//! Document cleaning filters on ARGB (`0xAARRGGBB`) pixel arrays,
//! mirroring `core/scan/ScanFilter.kt`.

/// How darker than its neighborhood (in %) a pixel must be to count as ink in [`ScanFilter::Bw`].
const BW_MARGIN: u64 = 12;

/// Page cleaning filter applied before PDF export.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ScanFilter {
    /// Original photo, only cropped and straightened.
    Original,
    /// Colours kept, paper whitened and ink darkened.
    Sharp,
    /// Contrast-stretched grayscale.
    Gray,
    /// Adaptive Bradley pure black ink on white paper.
    Bw,
}

impl ScanFilter {
    pub const DEFAULT: Self = Self::Sharp;

    pub const fn label(self) -> &'static str {
        match self {
            Self::Original => "Original",
            Self::Sharp => "Net",
            Self::Gray => "Gris",
            Self::Bw => "N & B",
        }
    }
}

/// Applies `filter` in place to an ARGB (`0xAARRGGBB`) pixel array of `width × height`.
pub fn apply(filter: ScanFilter, pixels: &mut [u32], width: usize, height: usize) {
    match filter {
        ScanFilter::Original => {}
        ScanFilter::Sharp => sharp(pixels),
        ScanFilter::Gray => gray(pixels),
        ScanFilter::Bw => black_and_white(pixels, width, height),
    }
}

/// ITU-R BT.601 integer luminance (`0..=255`) using truncating integer division.
pub const fn luma(c: u32) -> u8 {
    let r = (c >> 16) & 0xFF;
    let g = (c >> 8) & 0xFF;
    let b = c & 0xFF;
    ((r * 299 + g * 587 + b * 114) / 1000) as u8
}

/// 2nd and 98th percentile luminance levels; returns `(0, 255)` if the span is under `16`.
pub fn levels(pixels: &[u32]) -> (u8, u8) {
    let mut hist = [0usize; 256];
    for &c in pixels {
        hist[usize::from(luma(c))] += 1;
    }
    let threshold = (pixels.len() as f64) * 0.02;

    let mut acc = 0usize;
    let mut lo = 0u8;
    for (v, &count) in hist.iter().enumerate() {
        acc += count;
        if (acc as f64) >= threshold {
            lo = v as u8;
            break;
        }
    }

    acc = 0;
    let mut hi = 255u8;
    for (v, &count) in hist.iter().enumerate().rev() {
        acc += count;
        if (acc as f64) >= threshold {
            hi = v as u8;
            break;
        }
    }

    if i32::from(hi) - i32::from(lo) < 16 {
        (0, 255)
    } else {
        (lo, hi)
    }
}

fn stretch(v: i32, lo: i32, hi: i32) -> u8 {
    let raw = (v - lo) as f32 * 255.0 / (hi - lo) as f32;
    ((raw + 0.5).floor() as i32).clamp(0, 255) as u8
}

fn sharp(pixels: &mut [u32]) {
    let (lo, hi) = levels(pixels);
    let lo_i = i32::from(lo);
    let hi_i = i32::from(hi);
    let top = (lo_i + 16).max(hi_i - 12);
    let mut curve = [0u32; 256];
    for (v, slot) in curve.iter_mut().enumerate() {
        let s = f32::from(stretch(v as i32, lo_i, top)) / 255.0;
        let curved = 255.0 * s * s * (3.0 - 2.0 * s) * 0.5 + 255.0 * s * 0.5;
        *slot = ((curved + 0.5).floor() as i32).clamp(0, 255) as u32;
    }
    for p in pixels.iter_mut() {
        let c = *p;
        let r = curve[((c >> 16) & 0xFF) as usize];
        let g = curve[((c >> 8) & 0xFF) as usize];
        let b = curve[(c & 0xFF) as usize];
        *p = (c & 0xFF00_0000) | (r << 16) | (g << 8) | b;
    }
}

fn gray(pixels: &mut [u32]) {
    let (lo, hi) = levels(pixels);
    let lo_i = i32::from(lo);
    let hi_i = i32::from(hi);
    for p in pixels.iter_mut() {
        let c = *p;
        let v = u32::from(stretch(i32::from(luma(c)), lo_i, hi_i));
        *p = (c & 0xFF00_0000) | (v << 16) | (v << 8) | v;
    }
}

/// Adaptive Bradley threshold using an integral image (window ~1/16 of page, preserving alpha).
fn black_and_white(pixels: &mut [u32], width: usize, height: usize) {
    if width == 0 || height == 0 || pixels.len() < width * height {
        return;
    }
    let total = width * height;
    let lum: Vec<u64> = pixels[..total]
        .iter()
        .map(|&c| u64::from(luma(c)))
        .collect();
    let stride = width + 1;
    let mut integral = vec![0u64; stride * (height + 1)];
    for y in 0..height {
        let mut row = 0u64;
        for x in 0..width {
            row += lum[y * width + x];
            integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + row;
        }
    }

    let half = 4usize.max(width.max(height) / 32);
    for y in 0..height {
        let y0 = y.saturating_sub(half);
        let y1 = (height - 1).min(y + half);
        for x in 0..width {
            let x0 = x.saturating_sub(half);
            let x1 = (width - 1).min(x + half);
            let count = (x1 - x0 + 1) as u64 * (y1 - y0 + 1) as u64;
            let sum = integral[(y1 + 1) * stride + x1 + 1] + integral[y0 * stride + x0]
                - integral[y0 * stride + x1 + 1]
                - integral[(y1 + 1) * stride + x0];
            let i = y * width + x;
            let ink = lum[i] * count * 100 < sum * (100 - BW_MARGIN);
            pixels[i] = (pixels[i] & 0xFF00_0000) | if ink { 0 } else { 0x00FF_FFFF };
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rgb(r: u32, g: u32, b: u32) -> u32 {
        (0xFF << 24) | (r << 16) | (g << 8) | b
    }

    fn r(c: u32) -> u32 {
        (c >> 16) & 0xFF
    }

    fn g(c: u32) -> u32 {
        (c >> 8) & 0xFF
    }

    fn b(c: u32) -> u32 {
        c & 0xFF
    }

    fn page(w: usize, h: usize) -> Vec<u32> {
        (0..w * h)
            .map(|i| {
                let x = i % w;
                let y = i / w;
                let shade: i32 = if x < w / 2 { -45 } else { 0 };
                let ink = y % 10 == 5 && (3..=15).contains(&(x % 20));
                let v = (if ink { 70 } else { 190 }) + shade;
                rgb(v as u32, (v - 4) as u32, (v - 10) as u32)
            })
            .collect()
    }

    #[test]
    fn original_changes_nothing() {
        let mut px = page(40, 40);
        let copy = px.clone();
        apply(ScanFilter::Original, &mut px, 40, 40);
        assert_eq!(copy, px);
    }

    #[test]
    fn gray_has_equal_channels_and_full_range() {
        let mut px = page(40, 40);
        apply(ScanFilter::Gray, &mut px, 40, 40);
        for &c in &px {
            assert!(r(c) == g(c) && g(c) == b(c));
        }
        assert_eq!(0, px.iter().map(|&c| r(c)).min().unwrap());
        assert_eq!(255, px.iter().map(|&c| r(c)).max().unwrap());
    }

    #[test]
    fn sharp_makes_paper_white_and_keeps_ink_dark() {
        let mut px = page(40, 40);
        apply(ScanFilter::Sharp, &mut px, 40, 40);
        let paper = px[2 * 40 + 30];
        assert!(r(paper) > 245);
        let ink = px[5 * 40 + 25];
        assert!(r(ink) < 90);
    }

    #[test]
    fn black_and_white_ignores_the_shadow() {
        let w = 80;
        let h = 40;
        let mut px = page(w, h);
        apply(ScanFilter::Bw, &mut px, w, h);
        for &c in &px {
            assert!(c & 0x00FF_FFFF == 0 || c & 0x00FF_FFFF == 0x00FF_FFFF);
        }
        assert_eq!(0x00FF_FFFF, px[2 * w + 10] & 0x00FF_FFFF);
        assert_eq!(0, px[5 * w + 8] & 0x00FF_FFFF);
        assert_eq!(0, px[5 * w + 48] & 0x00FF_FFFF);
        assert_eq!(0xFF, px[0] >> 24);
    }

    #[test]
    fn levels_of_a_flat_picture_are_the_full_range() {
        assert_eq!((0, 255), levels(&vec![rgb(120, 120, 120); 100]));
    }
}
