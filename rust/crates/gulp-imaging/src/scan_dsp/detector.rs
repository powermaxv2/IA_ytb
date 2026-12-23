//! Automatic document corner detector via Otsu thresholding and 4-connected blob analysis,
//! mirroring `core/scan/DocumentDetector.kt`.

use super::filter::luma;
use super::geometry::{Pt, Quad};

/// Working side length callers scale photos down to before running [`detect`].
pub const WORK_SIDE: usize = 256;

/// Detects a light sheet of paper in a `width × height` grayscale buffer (`0..=255`, row-major).
///
/// Returns the page corners in normalized `0.0..=1.0` coordinates, or `None` when nothing
/// page-like stands out.
pub fn detect(gray: &[u8], width: usize, height: usize) -> Option<Quad> {
    if width < 8 || height < 8 {
        return None;
    }
    let total = width.checked_mul(height)?;
    if gray.len() < total {
        return None;
    }
    let threshold = otsu(gray, total)?;
    let light: Vec<bool> = gray[..total].iter().map(|&v| v > threshold).collect();
    let blob = largest_blob(&light, width, height)?;

    let total_f = total as f32;
    let blob_f = blob.len() as f32;
    if blob_f < total_f * 0.12 || blob_f > total_f * 0.97 {
        return None;
    }

    let mut tl = 0usize;
    let mut br = 0usize;
    let mut tr = 0usize;
    let mut bl = 0usize;
    let mut min_sum = isize::MAX;
    let mut max_sum = isize::MIN;
    let mut max_diff = isize::MIN;
    let mut min_diff = isize::MAX;

    for &p in &blob {
        let x = (p % width) as isize;
        let y = (p / width) as isize;
        let s = x + y;
        let d = x - y;
        if s < min_sum {
            min_sum = s;
            tl = p;
        }
        if s > max_sum {
            max_sum = s;
            br = p;
        }
        if d > max_diff {
            max_diff = d;
            tr = p;
        }
        if d < min_diff {
            min_diff = d;
            bl = p;
        }
    }

    let pt = |p: usize| {
        Pt::new(
            ((p % width) as f32 + 0.5) / width as f32,
            ((p / width) as f32 + 0.5) / height as f32,
        )
    };
    let quad = Quad::new(pt(tl), pt(tr), pt(br), pt(bl));
    if !quad.is_valid() || quad.area() < 0.1 || blob_f < quad.area() * total_f * 0.75 {
        return None;
    }
    Some(quad)
}

/// Convenience wrapper running [`detect`] directly on an ARGB (`0xAARRGGBB`) pixel buffer.
pub fn detect_argb(pixels: &[u32], width: usize, height: usize) -> Option<Quad> {
    let total = width.checked_mul(height)?;
    if pixels.len() < total {
        return None;
    }
    let gray: Vec<u8> = pixels[..total].iter().map(|&c| luma(c)).collect();
    detect(&gray, width, height)
}

/// Computes Otsu's threshold over the first `count` luminance samples (`0..=255`),
/// returning `None` for flat or low-contrast (`light_mean - dark_mean < 24.0`) pictures.
pub fn otsu(gray: &[u8], count: usize) -> Option<u8> {
    let n = count.min(gray.len());
    if n == 0 {
        return None;
    }
    let mut hist = [0usize; 256];
    for &v in &gray[..n] {
        hist[usize::from(v)] += 1;
    }
    let mut sum_all = 0.0f64;
    for (v, &c) in hist.iter().enumerate() {
        sum_all += (v as f64) * (c as f64);
    }

    let mut sum_b = 0.0f64;
    let mut weight_b = 0usize;
    let mut best = -1.0f64;
    let mut threshold: Option<usize> = None;

    for (t, &c) in hist.iter().enumerate().take(255) {
        weight_b += c;
        if weight_b == 0 {
            continue;
        }
        let weight_f = n - weight_b;
        if weight_f == 0 {
            break;
        }
        sum_b += (t as f64) * (c as f64);
        let mean_b = sum_b / (weight_b as f64);
        let mean_f = (sum_all - sum_b) / (weight_f as f64);
        let between = (weight_b as f64) * (weight_f as f64) * (mean_b - mean_f) * (mean_b - mean_f);
        if between > best {
            best = between;
            threshold = Some(t);
        }
    }

    let t = threshold?;
    let dark_mean = mean_of(&hist, 0, t)?;
    let light_mean = mean_of(&hist, t + 1, 255)?;
    if light_mean - dark_mean < 24.0 {
        None
    } else {
        Some(t as u8)
    }
}

fn mean_of(hist: &[usize; 256], from: usize, to: usize) -> Option<f64> {
    let mut sum = 0.0f64;
    let mut n = 0usize;
    for (v, &c) in hist.iter().enumerate().take(to + 1).skip(from) {
        sum += (v as f64) * (c as f64);
        n += c;
    }
    if n == 0 {
        None
    } else {
        Some(sum / (n as f64))
    }
}

/// Returns pixel indices of the largest 4-connected `true` component in `mask`.
fn largest_blob(mask: &[bool], width: usize, height: usize) -> Option<Vec<usize>> {
    let mut label = vec![0u32; mask.len()];
    let mut stack = Vec::with_capacity(mask.len().min(4096));
    let mut best_label = 0u32;
    let mut best_size = 0usize;
    let mut next = 0u32;

    for start in 0..mask.len() {
        if !mask[start] || label[start] != 0 {
            continue;
        }
        next += 1;
        let mut size = 0usize;
        stack.clear();
        stack.push(start);
        label[start] = next;

        while let Some(p) = stack.pop() {
            size += 1;
            let x = p % width;
            let y = p / width;
            if x > 0 && visit(mask, &mut label, p - 1, next) {
                stack.push(p - 1);
            }
            if x + 1 < width && visit(mask, &mut label, p + 1, next) {
                stack.push(p + 1);
            }
            if y > 0 && visit(mask, &mut label, p - width, next) {
                stack.push(p - width);
            }
            if y + 1 < height && visit(mask, &mut label, p + width, next) {
                stack.push(p + width);
            }
        }
        if size > best_size {
            best_size = size;
            best_label = next;
        }
    }

    if best_size == 0 {
        return None;
    }
    let mut out = Vec::with_capacity(best_size);
    for (i, &lbl) in label.iter().enumerate() {
        if lbl == best_label {
            out.push(i);
        }
    }
    Some(out)
}

fn visit(mask: &[bool], label: &mut [u32], p: usize, id: u32) -> bool {
    if !mask[p] || label[p] != 0 {
        return false;
    }
    label[p] = id;
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    const W: usize = 200;
    const H: usize = 260;

    fn inside(poly: &[(f32, f32)], x: f32, y: f32) -> bool {
        let mut c = false;
        let mut j = poly.len() - 1;
        for i in 0..poly.len() {
            let (xi, yi) = poly[i];
            let (xj, yj) = poly[j];
            if (yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi {
                c = !c;
            }
            j = i;
        }
        c
    }

    fn picture(corners: &[(f32, f32)]) -> Vec<u8> {
        let mut px: Vec<u8> = (0..W * H).map(|i| (60 + (i * 7) % 13) as u8).collect();
        for y in 0..H {
            for x in 0..W {
                if inside(corners, x as f32 + 0.5, y as f32 + 0.5) {
                    px[y * W + x] = (225 + (x * 3 + y) % 9) as u8;
                }
            }
        }
        for line in 0..6 {
            let y = 90 + line * 16;
            for x in 70..=130 {
                px[y * W + x] = 40;
            }
        }
        px
    }

    fn near(expected: (f32, f32), actual: Pt) {
        assert!((expected.0 / W as f32 - actual.x).abs() <= 0.03);
        assert!((expected.1 / H as f32 - actual.y).abs() <= 0.03);
    }

    #[test]
    fn finds_a_tilted_page() {
        let corners = [(40.0, 30.0), (170.0, 45.0), (160.0, 235.0), (25.0, 220.0)];
        let quad = detect(&picture(&corners), W, H).unwrap();
        near(corners[0], quad.top_left);
        near(corners[1], quad.top_right);
        near(corners[2], quad.bottom_right);
        near(corners[3], quad.bottom_left);
    }

    #[test]
    fn flat_picture_has_no_page() {
        assert!(detect(&vec![128; W * H], W, H).is_none());
    }

    #[test]
    fn page_filling_everything_is_not_cut() {
        let all = [
            (0.0, 0.0),
            (W as f32, 0.0),
            (W as f32, H as f32),
            (0.0, H as f32),
        ];
        assert!(detect(&picture(&all), W, H).is_none());
    }

    #[test]
    fn small_spot_is_not_a_page() {
        let spot = [(90.0, 120.0), (110.0, 120.0), (110.0, 140.0), (90.0, 140.0)];
        assert!(detect(&picture(&spot), W, H).is_none());
    }

    #[test]
    fn bad_input_is_ignored() {
        assert!(detect(&[0; 10], 4, 4).is_none());
        assert!(detect(&[0; 5], 100, 100).is_none());
    }

    #[test]
    fn otsu_splits_two_levels() {
        let values: Vec<u8> = (0..1000).map(|i| if i < 600 { 50 } else { 200 }).collect();
        let t = otsu(&values, values.len()).unwrap();
        assert!((50..200).contains(&t));
        assert!((i32::from(t) - 125).abs() < 80);
    }
}
