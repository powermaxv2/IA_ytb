//! Whole-photo profile-picture framing (geometry, backdrop colour, separable box blur, output
//! name), mirroring `core/profilefit/ProfileFit.kt`.
//!
//! Pixel buffers are packed `0xAARRGGBB` (`u32`).

use std::f64::consts::FRAC_PI_4;

use gulp_foundation::safe_names;

/// Side of the saved photo: WhatsApp keeps 640 px, 1080 leaves room for its own compression.
pub const OUTPUT_SIDE: i32 = 1080;

/// Side of the live preview.
pub const PREVIEW_SIDE: i32 = 640;

/// Side of the tiny copy that gets blurred, then stretched back (a cheap, very soft blur).
pub const BLUR_SIDE: i32 = 72;
pub const BLUR_RADIUS: usize = 5;

/// Fallback colour when no opaque pixels exist for [`backdrop_color`].
pub const FALLBACK_BACKDROP_COLOR: u32 = 0xFF20_2020;

/// Where the whole photo has to fit.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FitShape {
    /// Inside the circle WhatsApp shows: nothing of the photo is ever hidden.
    Circle,
    /// Inside the square file: bigger, the round only nibbles the photo's corners.
    Square,
}

impl FitShape {
    pub fn label(self) -> &'static str {
        match self {
            Self::Circle => "Dans le rond",
            Self::Square => "Dans le carré",
        }
    }
}

/// What fills the space around the photo.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Backdrop {
    Blur,
    Color,
    White,
    Black,
}

impl Backdrop {
    pub fn label(self) -> &'static str {
        match self {
            Self::Blur => "Flou",
            Self::Color => "Sa couleur",
            Self::White => "Blanc",
            Self::Black => "Noir",
        }
    }
}

/// Breathing room between the photo and the edge of the round (or of the square), in % of the side.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FitMargin {
    Tight,
    Normal,
    Wide,
}

impl FitMargin {
    pub fn label(self) -> &'static str {
        match self {
            Self::Tight => "Serré",
            Self::Normal => "Normal",
            Self::Wide => "Large",
        }
    }

    pub fn percent(self) -> i32 {
        match self {
            Self::Tight => 0,
            Self::Normal => 4,
            Self::Wide => 10,
        }
    }
}

/// User options for profile-picture framing.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FitOptions {
    pub shape: FitShape,
    pub backdrop: Backdrop,
    pub margin: FitMargin,
}

impl Default for FitOptions {
    fn default() -> Self {
        Self {
            shape: FitShape::Circle,
            backdrop: Backdrop::Blur,
            margin: FitMargin::Normal,
        }
    }
}

/// A rectangle in pixels of the square output.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct FitBox {
    pub left: f32,
    pub top: f32,
    pub width: f32,
    pub height: f32,
}

impl FitBox {
    pub fn right(&self) -> f32 {
        self.left + self.width
    }

    pub fn bottom(&self) -> f32 {
        self.top + self.height
    }
}

/// Kotlin `Float.roundToInt()` (half towards +∞).
fn round_i32(x: f32) -> i32 {
    (x + 0.5).floor() as i32
}

/// Where a `width` × `height` photo is drawn in a `side` × `side` square: centred, as big as it
/// can be while staying whole inside the round ([`FitShape::Circle`]: its diagonal is the circle's
/// diameter) or inside the square ([`FitShape::Square`]), minus `margin` on each side.
pub fn placement(width: i32, height: i32, side: i32, shape: FitShape, margin: FitMargin) -> FitBox {
    assert!(
        width > 0 && height > 0 && side > 0,
        "width, height, and side must be positive"
    );
    let room = side as f32 * (1.0 - 2.0 * margin.percent() as f32 / 100.0);
    let span = match shape {
        FitShape::Circle => (f64::from(width) * f64::from(width)
            + f64::from(height) * f64::from(height))
        .sqrt() as f32,
        FitShape::Square => width.max(height) as f32,
    };
    let scale = room / span;
    let w = width as f32 * scale;
    let h = height as f32 * scale;
    FitBox {
        left: (side as f32 - w) / 2.0,
        top: (side as f32 - h) / 2.0,
        width: w,
        height: h,
    }
}

/// Where the photo is drawn to cover the whole square (cut on its long side): the blurred backdrop.
pub fn cover(width: i32, height: i32, side: i32) -> FitBox {
    assert!(
        width > 0 && height > 0 && side > 0,
        "width, height, and side must be positive"
    );
    let scale = side as f32 / width.min(height) as f32;
    let w = width as f32 * scale;
    let h = height as f32 * scale;
    FitBox {
        left: (side as f32 - w) / 2.0,
        top: (side as f32 - h) / 2.0,
        width: w,
        height: h,
    }
}

/// Share of a `width` × `height` photo that WhatsApp hides on its own: it keeps the centred square
/// (`min(width, height)^2`) and shows the circle inside it (`π/4` of that square).
pub fn hidden_by_whatsapp(width: i32, height: i32) -> f32 {
    assert!(width > 0 && height > 0, "width and height must be positive");
    let m = f64::from(width.min(height));
    let shown = FRAC_PI_4 * m * m / (f64::from(width) * f64::from(height));
    ((1.0 - shown) as f32).clamp(0.0, 1.0)
}

/// Share of the photo that stays visible in the round once Gulp fitted it.
pub fn shown_by_gulp(shape: FitShape, width: i32, height: i32) -> f32 {
    match shape {
        FitShape::Circle => 1.0,
        FitShape::Square => {
            let long = f64::from(width.max(height));
            let short = f64::from(width.min(height));
            let r = 0.5_f64;
            let a = short / long / 2.0;
            let inside = 2.0
                * (a * (r * r - a * a).max(0.0).sqrt() + r * r * (a / r).clamp(-1.0, 1.0).asin());
            ((inside / (2.0 * a)) as f32).clamp(0.0, 1.0)
        }
    }
}

/// `"43 %"`: a share as a whole percentage.
pub fn percent(share: f32) -> String {
    format!("{} %", round_i32(share * 100.0).clamp(0, 100))
}

/// The photo's main colour for [`Backdrop::Color`]: the mean of its opaque (`alpha >= 128`) pixels,
/// darkened by 82% in two-step integer division `(sum / n) * 82 / 100`. Transparent pixels are
/// skipped; an empty or fully transparent photo returns [`FALLBACK_BACKDROP_COLOR`].
pub fn backdrop_color(pixels: &[u32]) -> u32 {
    let mut r = 0u64;
    let mut g = 0u64;
    let mut b = 0u64;
    let mut n = 0u64;
    for &p in pixels {
        if (p >> 24) < 128 {
            continue;
        }
        r += u64::from((p >> 16) & 0xFF);
        g += u64::from((p >> 8) & 0xFF);
        b += u64::from(p & 0xFF);
        n += 1;
    }
    if n == 0 {
        return FALLBACK_BACKDROP_COLOR;
    }
    let shade = |sum: u64| ((sum / n) * 82 / 100).min(255) as u32;
    0xFF00_0000 | (shade(r) << 16) | (shade(g) << 8) | shade(b)
}

/// Box blur of a `width` × `height` ARGB picture, `passes` times (three passes approximate a
/// gaussian). Edges are clamped so the picture does not darken at its borders.
pub fn blur(pixels: &[u32], width: usize, height: usize, radius: usize, passes: usize) -> Vec<u32> {
    assert_eq!(
        pixels.len(),
        width * height,
        "pixels length must equal width * height"
    );
    if radius == 0 || width == 0 || height == 0 {
        return pixels.to_vec();
    }
    let mut src = pixels.to_vec();
    let mut dst = vec![0u32; src.len()];
    for _ in 0..passes {
        pass(&src, &mut dst, width, height, radius, true);
        pass(&dst, &mut src, width, height, radius, false);
    }
    src
}

fn pass(
    src: &[u32],
    dst: &mut [u32],
    width: usize,
    height: usize,
    radius: usize,
    horizontal: bool,
) {
    let lines = if horizontal { height } else { width };
    let length = if horizontal { width } else { height };
    let window = (2 * radius + 1) as i64;
    let r_isize = radius as isize;
    let max_idx = (length - 1) as isize;

    for line in 0..lines {
        let at = |i: isize| -> u32 {
            let c = i.clamp(0, max_idx) as usize;
            if horizontal {
                src[line * width + c]
            } else {
                src[c * width + line]
            }
        };

        let mut a = 0i64;
        let mut r = 0i64;
        let mut g = 0i64;
        let mut b = 0i64;
        for i in -r_isize..=r_isize {
            let p = at(i);
            a += i64::from(p >> 24);
            r += i64::from((p >> 16) & 0xFF);
            g += i64::from((p >> 8) & 0xFF);
            b += i64::from(p & 0xFF);
        }

        for i in 0..length {
            let out = (((a / window) as u32) << 24)
                | (((r / window) as u32) << 16)
                | (((g / window) as u32) << 8)
                | ((b / window) as u32);
            if horizontal {
                dst[line * width + i] = out;
            } else {
                dst[i * width + line] = out;
            }
            let leaving = at(i as isize - r_isize);
            let entering = at(i as isize + r_isize + 1);
            a += i64::from(entering >> 24) - i64::from(leaving >> 24);
            r += i64::from((entering >> 16) & 0xFF) - i64::from((leaving >> 16) & 0xFF);
            g += i64::from((entering >> 8) & 0xFF) - i64::from((leaving >> 8) & 0xFF);
            b += i64::from(entering & 0xFF) - i64::from(leaving & 0xFF);
        }
    }
}

/// Name of the saved photo: `"vacances.heic"` → `"vacances-profil.jpg"`.
pub fn output_name(source: &str) -> String {
    let sanitized = safe_names::sanitize(source, "photo");
    let base = safe_names::base_of(&sanitized);
    let base = if base.trim().is_empty() {
        "photo"
    } else {
        base
    };
    safe_names::sanitize(&format!("{base}-profil.jpg"), "photo-profil.jpg")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn corners(b: FitBox) -> [(f32, f32); 4] {
        [
            (b.left, b.top),
            (b.right(), b.top),
            (b.left, b.bottom()),
            (b.right(), b.bottom()),
        ]
    }

    #[test]
    fn circle_keeps_every_corner_inside_the_round() {
        for (w, h) in [
            (3000, 4000),
            (4000, 3000),
            (1080, 1080),
            (1080, 2400),
            (5000, 800),
        ] {
            let side = 1080;
            let b = placement(w, h, side, FitShape::Circle, FitMargin::Tight);
            for (x, y) in corners(b) {
                let d = (f64::from(x) - f64::from(side) / 2.0)
                    .hypot(f64::from(y) - f64::from(side) / 2.0);
                assert!(d <= f64::from(side) / 2.0 + 0.01, "{w}×{h} corner at {d}");
            }
            let corner_d = (f64::from(b.left) - f64::from(side) / 2.0)
                .hypot(f64::from(b.top) - f64::from(side) / 2.0);
            assert!((corner_d - f64::from(side) / 2.0).abs() <= 0.5);
        }
    }

    #[test]
    fn placement_is_centred_and_keeps_the_ratio() {
        let b = placement(3000, 4000, 1000, FitShape::Circle, FitMargin::Tight);
        assert!((b.width - 600.0).abs() < 0.01);
        assert!((b.height - 800.0).abs() < 0.01);
        assert!((b.left - 200.0).abs() < 0.01);
        assert!((b.top - 100.0).abs() < 0.01);
        assert!((b.width / b.height - 3.0 / 4.0).abs() < 0.001);
    }

    #[test]
    fn square_fills_the_long_side() {
        let b = placement(3000, 4000, 1000, FitShape::Square, FitMargin::Tight);
        assert!((b.height - 1000.0).abs() < 0.01);
        assert!((b.width - 750.0).abs() < 0.01);
        assert!(b.top.abs() < 0.01);
        assert!((b.left - 125.0).abs() < 0.01);
    }

    #[test]
    fn margin_shrinks_the_photo() {
        let tight = placement(1000, 1000, 1000, FitShape::Square, FitMargin::Tight);
        let wide = placement(1000, 1000, 1000, FitShape::Square, FitMargin::Wide);
        assert!((tight.width - 1000.0).abs() < 0.01);
        assert!((wide.width - 800.0).abs() < 0.01);
        assert!((wide.left - 100.0).abs() < 0.01);
        assert!(
            placement(1000, 1000, 1000, FitShape::Circle, FitMargin::Normal).width
                < placement(1000, 1000, 1000, FitShape::Circle, FitMargin::Tight).width
        );
    }

    #[test]
    fn cover_fills_the_square() {
        let b = cover(4000, 3000, 90);
        assert!((b.height - 90.0).abs() < 0.01);
        assert!((b.width - 120.0).abs() < 0.01);
        assert!((b.left - (-15.0)).abs() < 0.01);
        assert!(b.top.abs() < 0.01);
    }

    #[test]
    fn whatsapp_hides_the_corners_and_the_long_side() {
        assert!((hidden_by_whatsapp(1000, 1000) - 0.2146).abs() < 0.001);
        assert!((hidden_by_whatsapp(3000, 4000) - 0.4110).abs() < 0.001);
        assert!((hidden_by_whatsapp(3000, 4000) - hidden_by_whatsapp(4000, 3000)).abs() < 0.0001);
        assert!(hidden_by_whatsapp(1080, 2400) > 0.6);
        assert_eq!("41 %", percent(hidden_by_whatsapp(3000, 4000)));
    }

    #[test]
    fn gulp_shows_the_whole_photo_in_the_round() {
        assert_eq!(1.0, shown_by_gulp(FitShape::Circle, 3000, 4000));
        assert!(
            (shown_by_gulp(FitShape::Square, 1000, 1000) - std::f32::consts::FRAC_PI_4).abs()
                < 0.001
        );
        let portrait = shown_by_gulp(FitShape::Square, 3000, 4000);
        assert!(portrait > std::f32::consts::FRAC_PI_4 && portrait < 1.0);
        assert!(shown_by_gulp(FitShape::Square, 1000, 5000) > 0.95);
    }

    #[test]
    fn backdrop_color_is_the_darkened_mean_of_opaque_pixels() {
        let red = 0xFFC8_0000;
        let blue = 0xFF00_00C8;
        let clear = 0x00FF_FFFF;
        let color = backdrop_color(&[red, blue, clear]);
        assert_eq!(0xFF, color >> 24);
        assert_eq!(82, (color >> 16) & 0xFF);
        assert_eq!(0, (color >> 8) & 0xFF);
        assert_eq!(82, color & 0xFF);
        assert_eq!(0xFF20_2020, backdrop_color(&[]));
        assert_eq!(0xFF20_2020, backdrop_color(&[clear]));
    }

    #[test]
    fn blur_spreads_a_dot_and_keeps_a_flat_picture() {
        let w = 9;
        let h = 9;
        let flat = vec![0xFF33_6699; w * h];
        assert!(blur(&flat, w, h, 2, 3)
            .into_iter()
            .all(|p| p == 0xFF33_6699));

        let mut dot = vec![0xFF00_0000; w * h];
        dot[4 * w + 4] = 0xFFFF_FFFF;
        let out = blur(&dot, w, h, 1, 1);
        let centre = (out[4 * w + 4] >> 16) & 0xFF;
        let near = (out[3 * w + 4] >> 16) & 0xFF;
        let far = (out[0] >> 16) & 0xFF;
        assert!((1..255).contains(&centre));
        assert_eq!(centre, near);
        assert_eq!(0, far);
        assert_eq!(0xFFFF_FFFF, dot[4 * w + 4]);
        assert_eq!(0xFF, out[0] >> 24);
    }

    #[test]
    fn saved_name_ends_in_profil_jpg() {
        assert_eq!("vacances-profil.jpg", output_name("vacances.heic"));
        assert_eq!("IMG_2024-profil.jpg", output_name("IMG_2024.JPG"));
        assert_eq!("a_b-profil.jpg", output_name("a/b.png"));
        assert_eq!("photo-profil.jpg", output_name(""));
        let long = output_name(&format!("{}.jpg", "x".repeat(300)));
        assert!(long.chars().count() <= 120 && long.ends_with(".jpg"));
    }

    #[test]
    fn defaults_show_the_whole_photo_on_a_blur() {
        let o = FitOptions::default();
        assert_eq!(FitShape::Circle, o.shape);
        assert_eq!(Backdrop::Blur, o.backdrop);
        assert_eq!(FitMargin::Normal, o.margin);
    }
}
