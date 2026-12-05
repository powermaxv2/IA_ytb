//! Pure geometry of the Signature PDF tool: signature placement, drag/resize/pinch clamping,
//! PDF `/Rotate` + crop-box affine coordinate transforms, stroke simplification, gesture
//! validation, and ink trimming.
//!
//! Mirrors `core/signpdf/SignPlan.kt`.

use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Serialize};

/// Calendar date passed to [`SignPlan::caption`] (formatted as `dd/MM/yyyy`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct SignDate {
    pub year: i32,
    pub month: u32,
    pub day: u32,
}

impl SignDate {
    pub const fn new(year: i32, month: u32, day: u32) -> Self {
        Self { year, month, day }
    }
}

/// A 2D point in caller-defined units.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct SignPoint {
    pub x: f32,
    pub y: f32,
}

impl SignPoint {
    pub const fn new(x: f32, y: f32) -> Self {
        Self { x, y }
    }
}

/// A rectangle (`left`, `top`, `width`, `height`) with Y pointing down.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct SignRect {
    pub left: f32,
    pub top: f32,
    pub width: f32,
    pub height: f32,
}

impl SignRect {
    pub const fn new(left: f32, top: f32, width: f32, height: f32) -> Self {
        Self {
            left,
            top,
            width,
            height,
        }
    }

    pub fn right(self) -> f32 {
        self.left + self.width
    }

    pub fn bottom(self) -> f32 {
        self.top + self.height
    }
}

/// Signature placement on the shown page in fractional coordinates (`0..=1`).
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct SignBox {
    pub x: f32,
    pub y: f32,
    pub width: f32,
}

impl SignBox {
    pub const fn new(x: f32, y: f32, width: f32) -> Self {
        Self { x, y, width }
    }
}

/// Optional text stamped under the signature (date, initials, and paraph on other pages).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct SignStamp {
    pub date: bool,
    pub initials: String,
    /// Repeat initials in the bottom-right corner of every other page ("paraphe").
    pub initials_everywhere: bool,
}

impl SignStamp {
    /// Cleaned Latin-1 initials capped to [`SignPlan::INITIALS_MAX`] characters.
    pub fn clean_initials(&self) -> String {
        SignPlan::clean_text(&self.initials)
            .chars()
            .take(SignPlan::INITIALS_MAX)
            .collect()
    }
}

/// PDF affine transform: `(x, y) -> (a*x + c*y + e, b*x + d*y + f)`.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct PdfMatrix {
    pub a: f32,
    pub b: f32,
    pub c: f32,
    pub d: f32,
    pub e: f32,
    pub f: f32,
}

impl PdfMatrix {
    pub fn apply(self, x: f32, y: f32) -> SignPoint {
        SignPoint {
            x: self.a * x + self.c * y + self.e,
            y: self.b * x + self.d * y + self.f,
        }
    }
}

/// A PDF page in PDF user space: crop box origin/size (points, Y up) and `/Rotate`.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct PdfPageFrame {
    pub x0: f32,
    pub y0: f32,
    pub width: f32,
    pub height: f32,
    pub rotation: i32,
}

impl PdfPageFrame {
    pub const fn new(x0: f32, y0: f32, width: f32, height: f32, rotation: i32) -> Self {
        Self {
            x0,
            y0,
            width,
            height,
            rotation,
        }
    }

    /// Clockwise quarter turns (`0..=3`); non-multiples of 90 default to `0`.
    pub const fn quarter(self) -> i32 {
        if self.rotation % 90 != 0 {
            0
        } else {
            (self.rotation / 90).rem_euclid(4)
        }
    }

    /// Width of the page as displayed after applying `/Rotate`.
    pub const fn shown_width(self) -> f32 {
        if self.quarter() % 2 == 1 {
            self.height
        } else {
            self.width
        }
    }

    /// Height of the page as displayed after applying `/Rotate`.
    pub const fn shown_height(self) -> f32 {
        if self.quarter() % 2 == 1 {
            self.width
        } else {
            self.height
        }
    }
}

/// Transform mapping pad strokes into the cropped signature bitmap.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct TrimmedInk {
    pub width: i32,
    pub height: i32,
    pub scale_x: f32,
    pub scale_y: f32,
    pub offset_x: f32,
    pub offset_y: f32,
    pub stroke_width: f32,
}

impl TrimmedInk {
    pub fn aspect(self) -> f32 {
        self.width as f32 / self.height as f32
    }

    pub fn map(self, p: SignPoint) -> SignPoint {
        SignPoint {
            x: p.x * self.scale_x + self.offset_x,
            y: p.y * self.scale_y + self.offset_y,
        }
    }
}

/// Pure geometry and validation helpers for PDF signing.
pub struct SignPlan;

impl SignPlan {
    /// Smallest and largest signature width as a fraction of page width.
    pub const MIN_WIDTH: f32 = 0.08;
    pub const MAX_WIDTH: f32 = 0.9;

    /// Initial signature width fraction.
    pub const START_WIDTH: f32 = 0.34;

    /// Caption height as a fraction of signature width.
    pub const CAPTION_RATIO: f32 = 0.11;

    /// Vertical gap between signature and caption as a fraction of signature width.
    pub const CAPTION_GAP: f32 = 0.02;

    /// Paraph width fraction and edge margin fraction.
    pub const PARAPH_WIDTH: f32 = 0.12;
    pub const PARAPH_MARGIN: f32 = 0.04;

    pub const INITIALS_MAX: usize = 6;

    /// Padding around ink strokes when trimming, as a multiple of stroke width.
    pub const TRIM_PAD: f32 = 1.5;

    /// Minimum step distance (pad fraction) retained by [`Self::simplify`].
    pub const MIN_STEP: f32 = 0.0025;

    fn ascii_ws_regex() -> &'static Regex {
        static RE: OnceLock<Regex> = OnceLock::new();
        RE.get_or_init(|| Regex::new(r"[ \t\n\x0B\x0C\r]+").expect("valid ws regex"))
    }

    /// Caption line under the signature (`"MG, le 13/10/2026"`), or `None` when empty.
    pub fn caption(stamp: &SignStamp, today: SignDate) -> Option<String> {
        let mut parts = Vec::new();
        let initials = stamp.clean_initials();
        if !initials.is_empty() {
            parts.push(initials);
        }
        if stamp.date {
            parts.push(format!(
                "le {:02}/{:02}/{:04}",
                today.day, today.month, today.year
            ));
        }
        if parts.is_empty() {
            None
        } else {
            Some(parts.join(", "))
        }
    }

    /// Keeps printable Latin-1 characters (`0x20..=0x7E` and `0xA0..=0xFF`), folds ASCII
    /// whitespace runs to a single space, and trims.
    pub fn clean_text(text: &str) -> String {
        let filtered: String = text
            .chars()
            .filter(|&c| {
                let code = c as u32;
                (0x20..=0x7E).contains(&code) || (0xA0..=0xFF).contains(&code)
            })
            .collect();
        Self::ascii_ws_regex()
            .replace_all(&filtered, " ")
            .trim()
            .to_string()
    }

    /// Height of the full stamp (signature + optional caption) as a fraction of page height.
    pub fn footprint_height(
        width: f32,
        signature_aspect: f32,
        page_aspect: f32,
        captioned: bool,
    ) -> f32 {
        let sig = width / signature_aspect.max(0.05);
        let caption = if captioned {
            width * (Self::CAPTION_RATIO + Self::CAPTION_GAP)
        } else {
            0.0
        };
        (sig + caption) * page_aspect
    }

    /// Initial placement of a signature: bottom-right corner of the page.
    pub fn start_box(signature_aspect: f32, page_aspect: f32, captioned: bool) -> SignBox {
        let width = Self::START_WIDTH;
        let h = Self::footprint_height(width, signature_aspect, page_aspect, captioned);
        Self::clamp(
            SignBox::new(1.0 - width - 0.08, 1.0 - h - 0.1, width),
            signature_aspect,
            page_aspect,
            captioned,
        )
    }

    /// Clamps `box_` within width limits and fully inside the page bounds.
    pub fn clamp(
        box_: SignBox,
        signature_aspect: f32,
        page_aspect: f32,
        captioned: bool,
    ) -> SignBox {
        let mut width = box_.width.clamp(Self::MIN_WIDTH, Self::MAX_WIDTH);
        let tall = Self::footprint_height(width, signature_aspect, page_aspect, captioned);
        if tall > 1.0 {
            width = (width / tall).max(0.01);
        }
        let h = Self::footprint_height(width, signature_aspect, page_aspect, captioned);
        SignBox {
            x: box_.x.clamp(0.0, (1.0 - width).max(0.0)),
            y: box_.y.clamp(0.0, (1.0 - h).max(0.0)),
            width,
        }
    }

    /// Translates `box_` by `(dx, dy)` page fractions, clamped inside the page.
    pub fn moved(
        box_: SignBox,
        dx: f32,
        dy: f32,
        signature_aspect: f32,
        page_aspect: f32,
        captioned: bool,
    ) -> SignBox {
        Self::clamp(
            SignBox::new(box_.x + dx, box_.y + dy, box_.width),
            signature_aspect,
            page_aspect,
            captioned,
        )
    }

    /// Resizes `box_` from its bottom-right corner by `dx` page widths while keeping `(x, y)`.
    pub fn resized(
        box_: SignBox,
        dx: f32,
        signature_aspect: f32,
        page_aspect: f32,
        captioned: bool,
    ) -> SignBox {
        let room = 1.0 - box_.x;
        let max_w = Self::MAX_WIDTH.min(room).max(Self::MIN_WIDTH);
        let width = (box_.width + dx).clamp(Self::MIN_WIDTH, max_w);
        Self::clamp(
            SignBox::new(box_.x, box_.y, width),
            signature_aspect,
            page_aspect,
            captioned,
        )
    }

    /// Scales `box_` around its center by `factor` (two-finger pinch).
    pub fn scaled(
        box_: SignBox,
        factor: f32,
        signature_aspect: f32,
        page_aspect: f32,
        captioned: bool,
    ) -> SignBox {
        let width = (box_.width * factor).clamp(Self::MIN_WIDTH, Self::MAX_WIDTH);
        let old_h = Self::footprint_height(box_.width, signature_aspect, page_aspect, captioned);
        let new_h = Self::footprint_height(width, signature_aspect, page_aspect, captioned);
        let moved = SignBox::new(
            box_.x - (width - box_.width) / 2.0,
            box_.y - (new_h - old_h) / 2.0,
            width,
        );
        Self::clamp(moved, signature_aspect, page_aspect, captioned)
    }

    /// Signature and caption rectangles on the shown page, in points.
    pub fn shown_rects(
        box_: SignBox,
        signature_aspect: f32,
        frame: PdfPageFrame,
    ) -> (SignRect, SignRect) {
        let w = box_.width * frame.shown_width();
        let h = w / signature_aspect.max(0.05);
        let left = box_.x * frame.shown_width();
        let top = box_.y * frame.shown_height();
        let signature = SignRect::new(left, top, w, h);
        let caption = SignRect::new(
            left,
            top + h + w * Self::CAPTION_GAP,
            w,
            w * Self::CAPTION_RATIO,
        );
        (signature, caption)
    }

    /// Paraph rectangle in the bottom-right corner of other pages (shown page points).
    pub fn paraph_rect(frame: PdfPageFrame) -> SignRect {
        let w = Self::PARAPH_WIDTH * frame.shown_width();
        let h = w * 0.4;
        let margin = Self::PARAPH_MARGIN * frame.shown_width().min(frame.shown_height());
        SignRect::new(
            frame.shown_width() - w - margin,
            frame.shown_height() - h - margin,
            w,
            h,
        )
    }

    /// Maps shown-page coordinates `(u, v)` (top-left origin, Y down) to PDF user space
    /// (crop-box origin, Y up) accounting for `/Rotate`.
    pub fn to_pdf(u: f32, v: f32, frame: PdfPageFrame) -> SignPoint {
        match frame.quarter() {
            1 => SignPoint::new(frame.x0 + v, frame.y0 + u),
            2 => SignPoint::new(frame.x0 + frame.width - u, frame.y0 + v),
            3 => SignPoint::new(frame.x0 + frame.width - v, frame.y0 + frame.height - u),
            _ => SignPoint::new(frame.x0 + u, frame.y0 + frame.height - v),
        }
    }

    /// PDF image CTM mapping the unit square `(0..1, 0..1)` upright into `rect` regardless of `/Rotate`.
    pub fn image_matrix(rect: SignRect, frame: PdfPageFrame) -> PdfMatrix {
        let bl = Self::to_pdf(rect.left, rect.bottom(), frame);
        let br = Self::to_pdf(rect.right(), rect.bottom(), frame);
        let tl = Self::to_pdf(rect.left, rect.top, frame);
        PdfMatrix {
            a: br.x - bl.x,
            b: br.y - bl.y,
            c: tl.x - bl.x,
            d: tl.y - bl.y,
            e: bl.x,
            f: bl.y,
        }
    }

    /// PDF text matrix writing upright text of `font_size` pt from shown baseline start `(u, v)`.
    pub fn text_matrix(u: f32, v: f32, font_size: f32, frame: PdfPageFrame) -> PdfMatrix {
        let origin = Self::to_pdf(u, v, frame);
        let right = Self::to_pdf(u + 1.0, v, frame);
        let up = Self::to_pdf(u, v - 1.0, frame);
        PdfMatrix {
            a: (right.x - origin.x) * font_size,
            b: (right.y - origin.y) * font_size,
            c: (up.x - origin.x) * font_size,
            d: (up.y - origin.y) * font_size,
            e: origin.x,
            f: origin.y,
        }
    }

    /// Font size (clamped to `4.0..=28.0`) fitting text of unit-width `advance` inside `rect`.
    pub fn fit_font(rect: SignRect, advance: f32) -> f32 {
        let by_height = rect.height * 0.86;
        let by_width = if advance > 0.0 {
            rect.width / advance
        } else {
            by_height
        };
        by_height.min(by_width).clamp(4.0, 28.0)
    }

    /// Drops intermediate points closer than `min_step` to the previous kept point, always keeping ends.
    pub fn simplify(stroke: &[SignPoint], min_step: f32) -> Vec<SignPoint> {
        if stroke.len() <= 2 {
            return stroke.to_vec();
        }
        let mut out = Vec::with_capacity(stroke.len());
        out.push(stroke[0]);
        for &p in &stroke[1..stroke.len() - 1] {
            let last = *out.last().unwrap();
            if (p.x - last.x).hypot(p.y - last.y) >= min_step {
                out.push(p);
            }
        }
        out.push(*stroke.last().unwrap());
        out
    }

    /// Bounding rectangle of all points in `strokes`, or `None` if empty.
    pub fn bounds(strokes: &[Vec<SignPoint>]) -> Option<SignRect> {
        let mut iter = strokes.iter().flat_map(|s| s.iter());
        let first = *iter.next()?;
        let (mut min_x, mut max_x, mut min_y, mut max_y) = (first.x, first.x, first.y, first.y);
        for p in iter {
            if p.x < min_x {
                min_x = p.x;
            }
            if p.x > max_x {
                max_x = p.x;
            }
            if p.y < min_y {
                min_y = p.y;
            }
            if p.y > max_y {
                max_y = p.y;
            }
        }
        Some(SignRect::new(min_x, min_y, max_x - min_x, max_y - min_y))
    }

    /// Returns `true` when `strokes` represent a genuine signature (not an accidental tap).
    pub fn is_signature(strokes: &[Vec<SignPoint>]) -> bool {
        let Some(b) = Self::bounds(strokes) else {
            return false;
        };
        let length: f64 = strokes
            .iter()
            .map(|s| {
                s.windows(2)
                    .map(|w| (w[1].x - w[0].x).hypot(w[1].y - w[0].y) as f64)
                    .sum::<f64>()
            })
            .sum();
        b.width.max(b.height) >= 0.04 && length >= 0.08
    }

    /// Computes tight crop dimensions and pad->pixel mapping for saving drawn strokes.
    pub fn trim(
        strokes: &[Vec<SignPoint>],
        pad_aspect: f32,
        stroke_width: f32,
        max_side: i32,
    ) -> Option<TrimmedInk> {
        let raw = Self::bounds(strokes)?;
        let b = SignRect::new(
            raw.left * pad_aspect,
            raw.top,
            raw.width * pad_aspect,
            raw.height,
        );
        let pad = stroke_width * Self::TRIM_PAD;
        let w = b.width + 2.0 * pad;
        let h = b.height + 2.0 * pad;
        let scale = max_side as f32 / w.max(h);
        let pw = ((w * scale) as i32).max(1);
        let ph = ((h * scale) as i32).max(1);
        Some(TrimmedInk {
            width: pw,
            height: ph,
            scale_x: scale * pad_aspect,
            scale_y: scale,
            offset_x: (pad - b.left) * scale,
            offset_y: (pad - b.top) * scale,
            stroke_width: stroke_width * scale,
        })
    }

    /// Float proximity check within `eps`.
    pub fn near(a: f32, b: f32, eps: f32) -> bool {
        (a - b).abs() <= eps
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const A4: f32 = 595.0 / 842.0;
    const SIG: f32 = 3.0;

    fn assert_near(expected: f32, actual: f32, eps: f32) {
        assert!(
            (expected - actual).abs() <= eps,
            "expected {expected} ± {eps}, got {actual}"
        );
    }

    #[test]
    fn start_box_sits_bottom_right_inside_the_page() {
        let box_ = SignPlan::start_box(SIG, A4, true);
        assert_near(SignPlan::START_WIDTH, box_.width, 1e-3);
        assert!(box_.x > 0.5);
        assert!(box_.y > 0.6);
        let h = SignPlan::footprint_height(box_.width, SIG, A4, true);
        assert!(box_.x + box_.width <= 1.0);
        assert!(box_.y + h <= 1.0);
    }

    #[test]
    fn drag_stops_at_the_edges() {
        let box_ = SignPlan::start_box(SIG, A4, false);
        let far = SignPlan::moved(box_, 5.0, 5.0, SIG, A4, false);
        assert_near(1.0 - far.width, far.x, 1e-3);
        assert_near(
            1.0 - SignPlan::footprint_height(far.width, SIG, A4, false),
            far.y,
            1e-3,
        );
        let back = SignPlan::moved(box_, -5.0, -5.0, SIG, A4, false);
        assert_near(0.0, back.x, 1e-3);
        assert_near(0.0, back.y, 1e-3);
    }

    #[test]
    fn resize_keeps_the_corner_and_the_limits() {
        let box_ = SignBox::new(0.2, 0.3, 0.3);
        let bigger = SignPlan::resized(box_, 0.1, SIG, A4, false);
        assert_near(0.2, bigger.x, 1e-3);
        assert_near(0.3, bigger.y, 1e-3);
        assert_near(0.4, bigger.width, 1e-3);
        let tiny = SignPlan::resized(box_, -1.0, SIG, A4, false);
        assert_near(SignPlan::MIN_WIDTH, tiny.width, 1e-3);
        let huge = SignPlan::resized(box_, 5.0, SIG, A4, false);
        assert_near(0.8, huge.width, 1e-3);
    }

    #[test]
    fn pinch_scales_around_the_centre() {
        let box_ = SignBox::new(0.3, 0.4, 0.2);
        let twice = SignPlan::scaled(box_, 2.0, SIG, A4, false);
        assert_near(0.4, twice.width, 1e-3);
        assert_near(box_.x + box_.width / 2.0, twice.x + twice.width / 2.0, 1e-3);
    }

    #[test]
    fn a_tall_signature_shrinks_to_fit_a_wide_page() {
        let landscape = 842.0 / 595.0;
        let box_ = SignPlan::clamp(SignBox::new(0.0, 0.0, 0.9), 0.5, landscape, true);
        assert!(SignPlan::footprint_height(box_.width, 0.5, landscape, true) <= 1.0001);
    }

    #[test]
    fn caption_joins_initials_and_date() {
        let day = SignDate::new(2026, 10, 13);
        assert_eq!(None, SignPlan::caption(&SignStamp::default(), day));
        assert_eq!(
            Some("le 13/10/2026".to_string()),
            SignPlan::caption(
                &SignStamp {
                    date: true,
                    ..Default::default()
                },
                day
            )
        );
        assert_eq!(
            Some("M.G.".to_string()),
            SignPlan::caption(
                &SignStamp {
                    initials: " M.G. ".into(),
                    ..Default::default()
                },
                day
            )
        );
        assert_eq!(
            Some("MG, le 13/10/2026".to_string()),
            SignPlan::caption(
                &SignStamp {
                    date: true,
                    initials: "MG".into(),
                    ..Default::default()
                },
                day
            )
        );
    }

    #[test]
    fn clean_text_keeps_what_pdf_fonts_can_write() {
        assert_eq!("Éloïse", SignPlan::clean_text("Éloïse"));
        assert_eq!("MG", SignPlan::clean_text("M😀G"));
        assert_eq!("a b", SignPlan::clean_text(" a \n  b "));
        assert_eq!(
            "ABCDEF",
            SignStamp {
                initials: "ABCDEFGH".into(),
                ..Default::default()
            }
            .clean_initials()
        );
    }

    #[test]
    fn unrotated_page_flips_y() {
        let frame = PdfPageFrame::new(0.0, 0.0, 595.0, 842.0, 0);
        assert_eq!(
            SignPoint::new(10.0, 832.0),
            SignPlan::to_pdf(10.0, 10.0, frame)
        );
        let m = SignPlan::image_matrix(SignRect::new(100.0, 700.0, 200.0, 50.0), frame);
        assert_eq!(
            PdfMatrix {
                a: 200.0,
                b: 0.0,
                c: 0.0,
                d: 50.0,
                e: 100.0,
                f: 92.0,
            },
            m
        );
    }

    #[test]
    fn crop_box_origin_is_added() {
        let frame = PdfPageFrame::new(20.0, 30.0, 500.0, 700.0, 0);
        assert_eq!(
            SignPoint::new(20.0, 730.0),
            SignPlan::to_pdf(0.0, 0.0, frame)
        );
    }

    #[test]
    fn every_rotation_keeps_the_picture_upright() {
        for rotation in [0, 90, 180, 270, -90, 450] {
            let frame = PdfPageFrame::new(0.0, 0.0, 600.0, 800.0, rotation);
            let rect = SignRect::new(50.0, 60.0, 120.0, 40.0);
            let m = SignPlan::image_matrix(rect, frame);
            let bl = m.apply(0.0, 0.0);
            let tr = m.apply(1.0, 1.0);
            assert_eq!(
                SignPlan::to_pdf(rect.left, rect.bottom(), frame),
                bl,
                "{rotation}"
            );
            assert_eq!(
                SignPlan::to_pdf(rect.right(), rect.top, frame),
                tr,
                "{rotation}"
            );
            assert_near(120.0 * 40.0, (m.a * m.d - m.b * m.c).abs(), 1e-3);
        }
    }

    #[test]
    fn quarter_turn_swaps_the_shown_size() {
        let frame = PdfPageFrame::new(0.0, 0.0, 600.0, 800.0, 90);
        assert_near(800.0, frame.shown_width(), 1e-3);
        assert_near(600.0, frame.shown_height(), 1e-3);
        assert_eq!(SignPoint::new(0.0, 0.0), SignPlan::to_pdf(0.0, 0.0, frame));
        assert_eq!(
            SignPoint::new(0.0, 800.0),
            SignPlan::to_pdf(800.0, 0.0, frame)
        );
        assert_eq!(0, PdfPageFrame::new(0.0, 0.0, 1.0, 1.0, 45).quarter());
    }

    #[test]
    fn text_matrix_runs_along_the_shown_baseline() {
        let frame = PdfPageFrame::new(0.0, 0.0, 600.0, 800.0, 90);
        let m = SignPlan::text_matrix(100.0, 200.0, 12.0, frame);
        assert_near(0.0, m.a, 1e-3);
        assert_near(12.0, m.b, 1e-3);
        assert_near(-12.0, m.c, 1e-3);
        assert_near(0.0, m.d, 1e-3);
    }

    #[test]
    fn caption_rect_sits_under_the_signature() {
        let frame = PdfPageFrame::new(0.0, 0.0, 600.0, 800.0, 0);
        let (s, c) = SignPlan::shown_rects(SignBox::new(0.5, 0.5, 0.25), 3.0, frame);
        assert_near(300.0, s.left, 1e-3);
        assert_near(400.0, s.top, 1e-3);
        assert_near(150.0, s.width, 1e-3);
        assert_near(50.0, s.height, 1e-3);
        assert!(c.top > s.bottom());
        assert_near(150.0 * SignPlan::CAPTION_RATIO, c.height, 1e-3);
    }

    #[test]
    fn paraph_stays_in_the_corner() {
        let frame = PdfPageFrame::new(0.0, 0.0, 600.0, 800.0, 0);
        let r = SignPlan::paraph_rect(frame);
        assert!(r.right() < 600.0 && r.bottom() < 800.0);
        assert!(r.left > 450.0 && r.top > 700.0);
    }

    #[test]
    fn fit_font_respects_height_and_width() {
        assert_near(
            8.6,
            SignPlan::fit_font(SignRect::new(0.0, 0.0, 1000.0, 10.0), 2.0),
            1e-3,
        );
        assert_near(
            5.0,
            SignPlan::fit_font(SignRect::new(0.0, 0.0, 50.0, 10.0), 10.0),
            1e-3,
        );
    }

    #[test]
    fn simplify_drops_jitter_but_keeps_ends() {
        let stroke = vec![
            SignPoint::new(0.0, 0.0),
            SignPoint::new(0.0001, 0.0),
            SignPoint::new(0.0002, 0.0),
            SignPoint::new(0.1, 0.0),
            SignPoint::new(0.1001, 0.0),
        ];
        let out = SignPlan::simplify(&stroke, SignPlan::MIN_STEP);
        assert_eq!(
            vec![
                SignPoint::new(0.0, 0.0),
                SignPoint::new(0.1, 0.0),
                SignPoint::new(0.1001, 0.0),
            ],
            out
        );
    }

    #[test]
    fn a_tap_is_not_a_signature() {
        assert!(!SignPlan::is_signature(&[]));
        assert!(!SignPlan::is_signature(&[vec![SignPoint::new(0.5, 0.5)]]));
        assert!(SignPlan::is_signature(&[vec![
            SignPoint::new(0.1, 0.5),
            SignPoint::new(0.3, 0.4),
            SignPoint::new(0.5, 0.6),
        ]]));
    }

    #[test]
    fn trim_cuts_to_the_ink_and_keeps_its_shape() {
        let strokes = vec![vec![SignPoint::new(0.25, 0.25), SignPoint::new(0.75, 0.75)]];
        let ink = SignPlan::trim(&strokes, 2.0, 0.02, 1000).unwrap();
        assert_eq!(1000, ink.width);
        assert!(ink.aspect() > 1.8 && ink.aspect() < 2.0);
        let start = ink.map(SignPoint::new(0.25, 0.25));
        let end = ink.map(SignPoint::new(0.75, 0.75));
        assert_near(ink.stroke_width * SignPlan::TRIM_PAD, start.x, 0.5);
        assert_near(
            ink.width as f32 - ink.stroke_width * SignPlan::TRIM_PAD,
            end.x,
            1.5,
        );
        assert_near(ink.stroke_width * SignPlan::TRIM_PAD, start.y, 0.5);
        assert_eq!(None, SignPlan::trim(&[], 2.0, 0.02, 1000));
    }
}
