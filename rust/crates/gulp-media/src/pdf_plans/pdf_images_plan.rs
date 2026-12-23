//! PDF-to-images page selector, range parser/formatter, sizing caps, and naming planner.
//!
//! Mirrors `core/pdfimages/PdfImagesPlan.kt`.

use std::collections::BTreeSet;

use serde::{Deserialize, Serialize};

/// What comes out of the PDF.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ImagesMode {
    /// Each chosen page rendered as a full image.
    Pages,
    /// Embedded photos/images extracted at native resolution.
    Embedded,
}

impl ImagesMode {
    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Pages => "Pages entières",
            Self::Embedded => "Images contenues",
        }
    }
}

/// Output image format for rendered pages (and non-JPEG embedded images).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ImagesFormat {
    Jpg,
    Png,
}

impl ImagesFormat {
    pub const fn ext(self) -> &'static str {
        match self {
            Self::Jpg => "jpg",
            Self::Png => "png",
        }
    }

    pub const fn label(self) -> &'static str {
        match self {
            Self::Jpg => "JPG",
            Self::Png => "PNG",
        }
    }

    pub const fn mime(self) -> &'static str {
        match self {
            Self::Jpg => "image/jpeg",
            Self::Png => "image/png",
        }
    }
}

/// Page rendering sharpness in DPI.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Sharpness {
    Screen,
    Standard,
    High,
}

impl Sharpness {
    pub const fn label(self) -> &'static str {
        match self {
            Self::Screen => "Écran",
            Self::Standard => "Standard",
            Self::High => "Haute",
        }
    }

    pub const fn dpi(self) -> i32 {
        match self {
            Self::Screen => 110,
            Self::Standard => 160,
            Self::High => 300,
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Screen => "léger, pour lire sur un téléphone",
            Self::Standard => "net, pour envoyer",
            Self::High => "pour imprimer ou zoomer",
        }
    }
}

/// One page of an opened PDF: 0-based index and display size in points.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct PdfPageInfo {
    pub index: usize,
    pub width_pt: f32,
    pub height_pt: f32,
}

/// Pure planning helpers for PDF-to-images extraction.
pub struct PdfImagesPlan;

impl PdfImagesPlan {
    /// Longest side in pixels of a rendered page.
    pub const MAX_SIDE: i32 = 4096;

    /// Pixel cap for one rendered page (~96 MB ARGB).
    pub const MAX_PIXELS: i32 = 24_000_000;

    /// Embedded pictures smaller than this on both sides are skipped.
    pub const MIN_EMBEDDED_SIDE: i32 = 48;

    /// JPEG quality for rendered pages.
    pub const JPEG_QUALITY: i32 = 92;

    /// Threshold above which ZIP export is selected by default.
    pub const MANY: usize = 30;

    /// Pixel dimensions of a page of `width_pt` × `height_pt` rendered at `dpi`,
    /// bounded by [`Self::MAX_SIDE`] and [`Self::MAX_PIXELS`] while preserving aspect ratio.
    pub fn render_size(width_pt: f32, height_pt: f32, dpi: i32) -> (i32, i32) {
        let w = width_pt.max(1.0);
        let h = height_pt.max(1.0);
        let mut scale = (dpi as f32 / 72.0).min(Self::MAX_SIDE as f32 / w.max(h));
        let pixels = w * h * scale * scale;
        if pixels > Self::MAX_PIXELS as f32 {
            scale *= (Self::MAX_PIXELS as f32 / pixels).sqrt();
        }
        (
            ((w * scale).round() as i32).clamp(1, Self::MAX_SIDE),
            ((h * scale).round() as i32).clamp(1, Self::MAX_SIDE),
        )
    }

    /// Parses user-entered 1-based page selections (`"1-3, 7"`, `"2;4"`, `"10-"`, `"-3"`, `"5-2"`,
    /// `"3 à 5"`, `"3–4"`). Returns sorted unique pages or `None` if empty or invalid.
    pub fn parse_pages(text: &str, count: i32) -> Option<Vec<i32>> {
        if count <= 0 {
            return None;
        }
        let cleaned = text
            .to_lowercase()
            .replace(['–', '—'], "-")
            .replace(" à ", "-")
            .replace(" a ", "-");
        let parts: Vec<String> = cleaned
            .split([',', ';'])
            .map(|p| p.replace(' ', ""))
            .filter(|p| !p.is_empty())
            .collect();
        if parts.is_empty() {
            return None;
        }
        let mut pages = BTreeSet::new();
        for part in parts {
            if let Some(dash) = part.find('-') {
                let left = &part[..dash];
                let right = &part[dash + 1..];
                if right.contains('-') {
                    return None;
                }
                let a = if left.is_empty() {
                    1
                } else {
                    left.parse::<i32>().ok()?
                };
                let b = if right.is_empty() {
                    count
                } else {
                    right.parse::<i32>().ok()?
                };
                let from = a.min(b);
                let to = a.max(b);
                if from < 1 || to > count {
                    return None;
                }
                for n in from..=to {
                    pages.insert(n);
                }
            } else {
                let n = part.parse::<i32>().ok()?;
                if !(1..=count).contains(&n) {
                    return None;
                }
                pages.insert(n);
            }
        }
        Some(pages.into_iter().collect())
    }

    /// Formats 1-based page numbers compactly: `"1-3, 7, 9-12"` (or `""` if empty).
    pub fn format_pages(pages: &[i32]) -> String {
        let sorted: Vec<i32> = pages
            .iter()
            .copied()
            .collect::<BTreeSet<_>>()
            .into_iter()
            .collect();
        if sorted.is_empty() {
            return String::new();
        }
        let mut out = Vec::new();
        let mut start = sorted[0];
        let mut last = start;
        let flush = |start: i32, last: i32, out: &mut Vec<String>| {
            if start == last {
                out.push(start.to_string());
            } else if last == start + 1 {
                out.push(format!("{start}, {last}"));
            } else {
                out.push(format!("{start}-{last}"));
            }
        };
        for &n in &sorted[1..] {
            if n == last + 1 {
                last = n;
            } else {
                flush(start, last, &mut out);
                start = n;
                last = n;
            }
        }
        flush(start, last, &mut out);
        out.join(", ")
    }

    /// Adds `page` to `selected` if absent, or removes it if present.
    pub fn toggle(selected: &BTreeSet<i32>, page: i32) -> BTreeSet<i32> {
        let mut out = selected.clone();
        if !out.remove(&page) {
            out.insert(page);
        }
        out
    }

    /// All 1-based page numbers for a PDF with `count` pages.
    pub fn all(count: i32) -> BTreeSet<i32> {
        if count <= 0 {
            BTreeSet::new()
        } else {
            (1..=count).collect()
        }
    }

    /// Name of a rendered page: `"Facture - page 03.jpg"`.
    pub fn page_name(base: &str, page: i32, count: i32, ext: &str) -> String {
        format!(
            "{} - page {}.{ext}",
            Self::clean(base),
            Self::number(page, count)
        )
    }

    /// Name of an extracted embedded image: `"Facture - p02 image 1.jpg"`.
    pub fn embedded_name(base: &str, page: i32, count: i32, rank: i32, ext: &str) -> String {
        format!(
            "{} - p{} image {rank}.{ext}",
            Self::clean(base),
            Self::number(page, count)
        )
    }

    /// Name of the output ZIP archive: `"Facture - images.zip"`.
    pub fn zip_name(base: &str) -> String {
        format!("{} - images.zip", Self::clean(base))
    }

    fn number(n: i32, count: i32) -> String {
        let width = count.to_string().len().max(2);
        format!("{n:0>width$}")
    }

    /// Cleans a PDF base name: strips `.pdf`, replaces invalid filesystem characters with `_`,
    /// trims trailing dots/spaces, caps at 80 chars, falls back to `"document"`.
    pub fn clean(base: &str) -> String {
        let no_ext =
            if base.len() >= 4 && base.as_bytes()[base.len() - 4..].eq_ignore_ascii_case(b".pdf") {
                &base[..base.len() - 4]
            } else {
                base
            };
        let replaced: String = no_ext
            .chars()
            .map(|c| {
                if matches!(
                    c,
                    '\\' | '/' | ':' | '*' | '?' | '"' | '<' | '>' | '|' | '\u{0000}'..='\u{001F}'
                ) {
                    '_'
                } else {
                    c
                }
            })
            .collect();
        let trimmed = replaced.trim().trim_end_matches(['.', ' ']);
        let cut: String = trimmed.chars().take(80).collect();
        let final_name = cut.trim_end_matches(['.', ' ']);
        if final_name.is_empty() {
            "document".to_string()
        } else {
            final_name.to_string()
        }
    }

    /// Whether ZIP export is chosen by default for `pictures` outputs.
    pub const fn zip_by_default(pictures: usize) -> bool {
        pictures > Self::MANY
    }

    /// `"1 image"`, `"12 images"`.
    pub fn images_text(n: usize) -> String {
        if n > 1 {
            format!("{n} images")
        } else {
            format!("{n} image")
        }
    }

    /// `"1 page"`, `"12 pages"`.
    pub fn pages_text(n: usize) -> String {
        if n > 1 {
            format!("{n} pages")
        } else {
            format!("{n} page")
        }
    }

    /// Whether an embedded image of `width` × `height` pixels is large enough to keep.
    pub const fn worth_keeping(width: i32, height: i32) -> bool {
        width >= Self::MIN_EMBEDDED_SIDE || height >= Self::MIN_EMBEDDED_SIDE
    }

    /// Power-of-two downsampling factor so `width` × `height` decodes under [`Self::MAX_PIXELS`].
    pub fn subsampling(width: i32, height: i32) -> i32 {
        let mut factor = 1i32;
        while (width as i64 / factor as i64) * (height as i64 / factor as i64)
            > Self::MAX_PIXELS as i64
        {
            factor = factor.saturating_mul(2);
            if factor == i32::MAX {
                break;
            }
        }
        factor
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a4_at_each_sharpness() {
        assert_eq!((1240, 1754), PdfImagesPlan::render_size(595.0, 842.0, 150));
        assert_eq!((2479, 3508), PdfImagesPlan::render_size(595.0, 842.0, 300));
        let (w, h) = PdfImagesPlan::render_size(595.0, 842.0, Sharpness::Screen.dpi());
        assert_eq!(909, w);
        assert_eq!(1286, h);
    }

    #[test]
    fn huge_pages_stay_under_the_caps() {
        let (w, h) = PdfImagesPlan::render_size(1684.0, 2384.0, 300);
        assert!(w.max(h) <= PdfImagesPlan::MAX_SIDE);
        assert!((w as i64) * (h as i64) <= PdfImagesPlan::MAX_PIXELS as i64 + 10_000);

        let (sw, sh) = PdfImagesPlan::render_size(200.0, 14_400.0, 300);
        assert_eq!(PdfImagesPlan::MAX_SIDE, sh);
        assert!(sw >= 1);

        let (bw, bh) = PdfImagesPlan::render_size(1000.0, 1000.0, 300);
        assert!((bw as i64) * (bh as i64) <= PdfImagesPlan::MAX_PIXELS as i64 + 10_000);
        assert_eq!(bw, bh);
    }

    #[test]
    fn empty_pages_do_not_divide_by_zero() {
        let (w, h) = PdfImagesPlan::render_size(0.0, 0.0, 150);
        assert!(w >= 1 && h >= 1);
    }

    #[test]
    fn parses_the_usual_ways_of_writing_pages() {
        assert_eq!(
            Some(vec![1, 2, 3, 7]),
            PdfImagesPlan::parse_pages("1-3, 7", 10)
        );
        assert_eq!(Some(vec![2, 4]), PdfImagesPlan::parse_pages(" 2 ; 4 ", 10));
        assert_eq!(Some(vec![8, 9, 10]), PdfImagesPlan::parse_pages("8-", 10));
        assert_eq!(Some(vec![1, 2, 3]), PdfImagesPlan::parse_pages("-3", 10));
        assert_eq!(
            Some(vec![2, 3, 4, 5]),
            PdfImagesPlan::parse_pages("5-2", 10)
        );
        assert_eq!(Some(vec![3, 4, 5]), PdfImagesPlan::parse_pages("3 à 5", 10));
        assert_eq!(Some(vec![3, 4]), PdfImagesPlan::parse_pages("3–4", 10));
        assert_eq!(
            Some(vec![1, 2]),
            PdfImagesPlan::parse_pages("1,1,2,2-1", 10)
        );
    }

    #[test]
    fn refuses_pages_that_do_not_exist() {
        assert_eq!(None, PdfImagesPlan::parse_pages("", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages(" , ", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("0", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("11", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("2-12", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("deux", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("1-2-3", 10));
        assert_eq!(None, PdfImagesPlan::parse_pages("1", 0));
    }

    #[test]
    fn writes_pages_short() {
        assert_eq!("", PdfImagesPlan::format_pages(&[]));
        assert_eq!("4", PdfImagesPlan::format_pages(&[4]));
        assert_eq!(
            "1-3, 7, 9, 10",
            PdfImagesPlan::format_pages(&[10, 9, 7, 3, 2, 1])
        );
        let twelve: Vec<i32> = (1..=12).collect();
        assert_eq!("1-12", PdfImagesPlan::format_pages(&twelve));
    }

    #[test]
    fn parse_and_format_agree() {
        let pages = vec![1, 2, 3, 5, 8, 9, 10, 11];
        assert_eq!(
            Some(pages.clone()),
            PdfImagesPlan::parse_pages(&PdfImagesPlan::format_pages(&pages), 12)
        );
    }

    #[test]
    fn toggle_and_all() {
        assert_eq!(
            BTreeSet::from([1, 3]),
            PdfImagesPlan::toggle(&BTreeSet::from([1, 2, 3]), 2)
        );
        assert_eq!(
            BTreeSet::from([1, 2, 3]),
            PdfImagesPlan::toggle(&BTreeSet::from([1, 3]), 2)
        );
        assert_eq!(BTreeSet::from([1, 2, 3]), PdfImagesPlan::all(3));
        assert!(PdfImagesPlan::all(0).is_empty());
    }

    #[test]
    fn names_keep_the_gallery_in_order() {
        assert_eq!(
            "Facture - page 03.jpg",
            PdfImagesPlan::page_name("Facture.pdf", 3, 9, "jpg")
        );
        assert_eq!(
            "Livre - page 007.png",
            PdfImagesPlan::page_name("Livre.PDF", 7, 120, "png")
        );
        assert_eq!(
            "Facture - p02 image 1.jpg",
            PdfImagesPlan::embedded_name("Facture.pdf", 2, 4, 1, "jpg")
        );
        assert_eq!(
            "Facture - images.zip",
            PdfImagesPlan::zip_name("Facture.pdf")
        );
    }

    #[test]
    fn names_are_safe() {
        assert_eq!("a_b_c", PdfImagesPlan::clean("a/b:c.pdf"));
        assert_eq!("document", PdfImagesPlan::clean(".pdf"));
        assert_eq!("document", PdfImagesPlan::clean("  "));
        assert_eq!(
            80,
            PdfImagesPlan::clean(&format!("{}.pdf", "x".repeat(200)))
                .chars()
                .count()
        );
    }

    #[test]
    fn many_pictures_go_in_a_zip() {
        assert!(!PdfImagesPlan::zip_by_default(1));
        assert!(!PdfImagesPlan::zip_by_default(PdfImagesPlan::MANY));
        assert!(PdfImagesPlan::zip_by_default(PdfImagesPlan::MANY + 1));
    }

    #[test]
    fn small_embedded_pictures_are_left_out() {
        assert!(!PdfImagesPlan::worth_keeping(12, 12));
        assert!(!PdfImagesPlan::worth_keeping(47, 30));
        assert!(PdfImagesPlan::worth_keeping(640, 8));
        assert!(PdfImagesPlan::worth_keeping(48, 48));
    }

    #[test]
    fn big_embedded_pictures_decode_smaller() {
        assert_eq!(1, PdfImagesPlan::subsampling(4000, 3000));
        assert_eq!(2, PdfImagesPlan::subsampling(8000, 6000));
        assert_eq!(4, PdfImagesPlan::subsampling(16_000, 12_000));
    }

    #[test]
    fn wording() {
        assert_eq!("1 image", PdfImagesPlan::images_text(1));
        assert_eq!("12 images", PdfImagesPlan::images_text(12));
        assert_eq!("1 page", PdfImagesPlan::pages_text(1));
        assert_eq!("3 pages", PdfImagesPlan::pages_text(3));
    }
}
