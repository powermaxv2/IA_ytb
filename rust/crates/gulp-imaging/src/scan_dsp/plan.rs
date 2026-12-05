//! PDF page placement, pixel budget, size estimation, naming, and page reordering,
//! mirroring `core/scan/ScanPlan.kt` and `ScanOrder` from `ScanController.kt`.

use gulp_foundation::{safe_names, GulpError};

/// Maximum pages allowed in one scanned PDF.
pub const MAX_PAGES: usize = 60;

/// Page width in PDF points for [`PageSize::Fit`] (height follows the photo).
pub const FIT_WIDTH: f32 = 595.28;

/// White border around the picture on A4/Letter pages.
pub const MARGIN: f32 = 0.0;

/// PDF page size presets in portrait points (`1/72` inch); `0.0` means fit to photo.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PageSize {
    A4,
    Letter,
    Fit,
}

impl PageSize {
    pub const fn label(self) -> &'static str {
        match self {
            Self::A4 => "A4",
            Self::Letter => "Lettre US",
            Self::Fit => "Comme la photo",
        }
    }

    pub const fn width_pt(self) -> f32 {
        match self {
            Self::A4 => 595.28,
            Self::Letter => 612.0,
            Self::Fit => 0.0,
        }
    }

    pub const fn height_pt(self) -> f32 {
        match self {
            Self::A4 => 841.89,
            Self::Letter => 792.0,
            Self::Fit => 0.0,
        }
    }
}

/// Resolution and JPEG quality presets for scanned PDFs.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ScanQuality {
    Light,
    Normal,
    High,
}

impl ScanQuality {
    pub const fn label(self) -> &'static str {
        match self {
            Self::Light => "Légère",
            Self::Normal => "Normale",
            Self::High => "Haute",
        }
    }

    pub const fn dpi(self) -> u32 {
        match self {
            Self::Light => 110,
            Self::Normal => 150,
            Self::High => 220,
        }
    }

    pub const fn jpeg(self) -> u8 {
        match self {
            Self::Light => 60,
            Self::Normal => 75,
            Self::High => 88,
        }
    }

    pub const fn bw_jpeg(self) -> u8 {
        match self {
            Self::Light => 50,
            Self::Normal => 65,
            Self::High => 80,
        }
    }
}

/// Where a page's picture sits on its PDF page in points (bottom-left origin).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Placement {
    pub page_width: f32,
    pub page_height: f32,
    pub x: f32,
    pub y: f32,
    pub width: f32,
    pub height: f32,
}

/// Places a `pixel_width × pixel_height` image onto a PDF page of `size`.
/// Landscape images rotate A4/Letter pages to landscape; image is centred without cropping.
pub fn place(pixel_width: u32, pixel_height: u32, size: PageSize) -> Result<Placement, GulpError> {
    if pixel_width == 0 || pixel_height == 0 {
        return Err(GulpError::InvalidInput(
            "Dimensions de la page invalides.".to_string(),
        ));
    }
    let ratio = pixel_width as f32 / pixel_height as f32;
    if size == PageSize::Fit {
        let w = FIT_WIDTH;
        let h = w / ratio;
        return Ok(Placement {
            page_width: w,
            page_height: h,
            x: 0.0,
            y: 0.0,
            width: w,
            height: h,
        });
    }
    let landscape = pixel_width > pixel_height;
    let pw = if landscape {
        size.height_pt()
    } else {
        size.width_pt()
    };
    let ph = if landscape {
        size.width_pt()
    } else {
        size.height_pt()
    };
    let k =
        ((pw - 2.0 * MARGIN) / pixel_width as f32).min((ph - 2.0 * MARGIN) / pixel_height as f32);
    let w = pixel_width as f32 * k;
    let h = pixel_height as f32 * k;
    Ok(Placement {
        page_width: pw,
        page_height: ph,
        x: (pw - w) / 2.0,
        y: (ph - h) / 2.0,
        width: w,
        height: h,
    })
}

/// Target pixel dimensions matching `quality.dpi()` at the printed placement width, never upscaling.
pub fn target_pixels(
    pixel_width: u32,
    pixel_height: u32,
    placement: Placement,
    quality: ScanQuality,
) -> (u32, u32) {
    let wanted = placement.width / 72.0 * quality.dpi() as f32;
    let k = 1.0f32.min(wanted / pixel_width as f32);
    let w = (((pixel_width as f32 * k) + 0.5).floor() as i64).max(1) as u32;
    let h = (((pixel_height as f32 * k) + 0.5).floor() as i64).max(1) as u32;
    (w, h)
}

/// Rough PDF byte weight estimate for `pages` pages (`bw_pages` in black & white).
pub fn estimate(pages: usize, size: PageSize, quality: ScanQuality, bw_pages: usize) -> u64 {
    let area = if size == PageSize::Fit {
        595.28f32 * 841.89f32
    } else {
        size.width_pt() * size.height_pt()
    };
    let dpi = quality.dpi() as f32;
    let pixels = area / (72.0 * 72.0) * dpi * dpi;
    let bits_per_pixel = match quality {
        ScanQuality::Light => 0.7f32,
        ScanQuality::Normal => 0.9f32,
        ScanQuality::High => 1.3f32,
    };
    let colour = pages.saturating_sub(bw_pages) as f32;
    let per_page = pixels * bits_per_pixel / 8.0;
    (colour * per_page + (bw_pages as f32) * per_page * 0.5 + 1_200.0) as u64
}

/// Formats `"Scan 10-10-2026 14h32"` from calendar components.
pub fn default_name(day: u32, month: u32, year: i32, hour: u32, minute: u32) -> String {
    format!("Scan {day:02}-{month:02}-{year:04} {hour:02}h{minute:02}")
}

/// Safe `.pdf` file name from user input (`fallback` when blank), preserving inner dots like `"Rapport v1.2"`.
pub fn file_name(typed: &str, fallback: &str) -> String {
    let trimmed = typed.trim();
    let stripped = trimmed.strip_suffix(".pdf").unwrap_or(trimmed);
    let stripped = stripped.strip_suffix(".PDF").unwrap_or(stripped).trim();
    let base = if stripped.is_empty() {
        fallback
    } else {
        stripped
    };
    let safe = safe_names::sanitize(base, fallback);
    safe_names::with_extension(&format!("{safe}.pdf"), "pdf")
}

/// Moves the item at `index` by `delta` places (clamped to `[0, len - 1]`), mirroring `ScanOrder.move`.
pub fn move_page<T: Clone>(list: &[T], index: isize, delta: isize) -> Vec<T> {
    if index < 0 || index as usize >= list.len() || delta == 0 {
        return list.to_vec();
    }
    let idx = index as usize;
    let target = (index + delta).clamp(0, (list.len() - 1) as isize) as usize;
    if target == idx {
        return list.to_vec();
    }
    let mut out = list.to_vec();
    let item = out.remove(idx);
    out.insert(target, item);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn portrait_picture_fills_an_a4_page_centred() {
        let p = place(1000, 1500, PageSize::A4).unwrap();
        assert!((p.page_width - 595.28).abs() <= 0.01);
        assert!((p.page_height - 841.89).abs() <= 0.01);
        assert!((p.height - 841.89).abs() <= 0.01);
        assert!(((595.28 - p.width) / 2.0 - p.x).abs() <= 0.01);
        assert!(p.y.abs() <= 0.01);
    }

    #[test]
    fn landscape_picture_turns_the_page() {
        let p = place(1600, 1000, PageSize::Letter).unwrap();
        assert!((p.page_width - 792.0).abs() <= 0.01);
        assert!((p.page_height - 612.0).abs() <= 0.01);
        assert!(p.width <= p.page_width + 0.01 && p.height <= p.page_height + 0.01);
    }

    #[test]
    fn fit_page_follows_the_picture() {
        let p = place(1000, 2000, PageSize::Fit).unwrap();
        assert!((p.page_width * 2.0 - p.page_height).abs() <= 0.01);
        assert_eq!(0.0, p.x);
        assert_eq!(p.page_width, p.width);
    }

    #[test]
    fn pixels_follow_the_dpi_but_never_grow() {
        let placement = place(2480, 3508, PageSize::A4).unwrap();
        let (w, h) = target_pixels(2480, 3508, placement, ScanQuality::Normal);
        assert!((1235..=1245).contains(&w));
        assert!((3508.0f32 / 2480.0 - h as f32 / w as f32).abs() <= 0.01);

        let small = target_pixels(
            400,
            560,
            place(400, 560, PageSize::A4).unwrap(),
            ScanQuality::High,
        );
        assert_eq!((400, 560), small);
    }

    #[test]
    fn estimate_grows_with_pages_and_quality() {
        let one = estimate(1, PageSize::A4, ScanQuality::Normal, 0);
        let three = estimate(3, PageSize::A4, ScanQuality::Normal, 0);
        assert!(three > one * 2);
        assert!(estimate(3, PageSize::A4, ScanQuality::High, 0) > three);
        assert!(estimate(3, PageSize::A4, ScanQuality::Normal, 3) < three);
        assert!((150_000..=700_000).contains(&one));
    }

    #[test]
    fn names() {
        assert_eq!("Scan 10-10-2026 14h32", default_name(10, 10, 2026, 14, 32));
        assert_eq!(
            "Scan 10-10-2026 14h32.pdf",
            file_name("  ", "Scan 10-10-2026 14h32")
        );
        assert_eq!("Facture EDF.pdf", file_name("Facture EDF.pdf", "x"));
        assert_eq!("Rapport v1.2.pdf", file_name("Rapport v1.2", "x"));
        assert_eq!("_etc_passwd.pdf", file_name("../etc/passwd", "x"));
    }

    #[test]
    fn move_clamps_at_the_ends() {
        let list = ["a", "b", "c"];
        assert_eq!(vec!["b", "a", "c"], move_page(&list, 0, 1));
        assert_eq!(vec!["a", "c", "b"], move_page(&list, 2, -1));
        assert_eq!(vec!["a", "b", "c"], move_page(&list, 0, -1));
        assert_eq!(vec!["b", "c", "a"], move_page(&list, 0, 5));
        assert_eq!(vec!["a", "b", "c"], move_page(&list, 9, 1));
    }
}
