//! Watermark layout, WinAnsi filtering, PDF `/Rotate` coordinate transforms, and output naming,
//! mirroring `core/watermark/WatermarkPlan.kt`.

use std::f32::consts::PI;

use gulp_foundation::safe_names;

pub const DEFAULT_TEXT: &str = "Copie pour location";
pub const MAX_TEXT: usize = 80;
pub const MIN_OPACITY: f32 = 0.1;
pub const MAX_OPACITY: f32 = 0.9;
pub const MIN_SIZE: f32 = 0.025;
pub const MAX_SIZE: f32 = 0.16;

/// More copies than this on one page are never drawn (a tiny text on a huge page).
pub const MAX_STAMPS: usize = 400;

/// Space between rows, in text heights.
pub const ROW_GAP: f32 = 3.4;

/// Space between two copies on a row, in text heights.
pub const COL_GAP: f32 = 2.2;

/// Ready-made texts offered as chips.
pub const PRESETS: [&str; 5] = [
    "Copie pour location",
    "Copie pour dossier",
    "Document confidentiel",
    "Ne pas diffuser",
    "Copie pour la banque",
];

const WIN_ANSI_EXTRA: &str = "€‚ƒ„…†‡ˆ‰Š‹ŒŽ‘’“”•–—˜™š›œžŸ";

/// Text written once in the middle, or repeated in staggered rows over the whole page.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WatermarkMode {
    Tiled,
    Single,
}

impl WatermarkMode {
    pub fn label(self) -> &'static str {
        match self {
            Self::Tiled => "Répété",
            Self::Single => "Une fois",
        }
    }
}

/// Colour of the text (`0xAARRGGBB`, alpha given separately by [`WatermarkStyle::opacity`]).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WatermarkInk {
    Grey,
    Red,
    Blue,
    Black,
    White,
}

impl WatermarkInk {
    pub fn label(self) -> &'static str {
        match self {
            Self::Grey => "Gris",
            Self::Red => "Rouge",
            Self::Blue => "Bleu",
            Self::Black => "Noir",
            Self::White => "Blanc",
        }
    }

    pub fn argb(self) -> u32 {
        match self {
            Self::Grey => 0xFF5F_6368,
            Self::Red => 0xFFD9_3025,
            Self::Blue => 0xFF1A_56DB,
            Self::Black => 0xFF11_1111,
            Self::White => 0xFFFF_FFFF,
        }
    }
}

/// Visual configuration of a watermark.
#[derive(Debug, Clone, PartialEq)]
pub struct WatermarkStyle {
    pub text: String,
    /// Adds `" – 13/10/2026"` after the text.
    pub with_date: bool,
    /// `0.1` (barely there) … `0.9` (almost solid).
    pub opacity: f32,
    /// Degrees, clockwise on screen: `-30` is a line rising to the right, `0` is flat.
    pub angle: f32,
    /// Height of the letters as a fraction of the page's shorter side.
    pub size: f32,
    pub mode: WatermarkMode,
    pub ink: WatermarkInk,
}

impl Default for WatermarkStyle {
    fn default() -> Self {
        Self {
            text: DEFAULT_TEXT.to_string(),
            with_date: true,
            opacity: 0.32,
            angle: -30.0,
            size: 0.055,
            mode: WatermarkMode::Tiled,
            ink: WatermarkInk::Grey,
        }
    }
}

impl WatermarkStyle {
    /// The same style with every number brought back into its range and text capped to [`MAX_TEXT`].
    pub fn clamped(&self) -> Self {
        Self {
            text: self.text.chars().take(MAX_TEXT).collect(),
            with_date: self.with_date,
            opacity: self.opacity.clamp(MIN_OPACITY, MAX_OPACITY),
            angle: self.angle.clamp(-90.0, 90.0),
            size: self.size.clamp(MIN_SIZE, MAX_SIZE),
            mode: self.mode,
            ink: self.ink,
        }
    }
}

/// Centre of one copy of the text, in page units (origin top-left, y down).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Stamp {
    pub x: f32,
    pub y: f32,
}

/// `"13/10/2026"`. `month` goes from 1 to 12.
pub fn date_text(day: u32, month: u32, year: i32) -> String {
    format!("{day:02}/{month:02}/{year}")
}

/// The line that is stamped: the text on one line (default text when empty), then `date` if asked.
pub fn label(style: &WatermarkStyle, date: &str) -> String {
    let collapsed: String = style
        .text
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .chars()
        .take(MAX_TEXT)
        .collect();
    let text = if collapsed.is_empty() {
        DEFAULT_TEXT.to_string()
    } else {
        collapsed
    };
    if style.with_date {
        format!("{text} – {date}")
    } else {
        text
    }
}

/// Height of the letters, in the same unit as `page_width` / `page_height`.
pub fn font_size(page_width: f32, page_height: f32, style: &WatermarkStyle) -> f32 {
    page_width.min(page_height) * style.size.clamp(MIN_SIZE, MAX_SIZE)
}

/// Where the copies of a text `text_width` × `text_height` go on a page `page_width` ×
/// `page_height` (each copy is turned by `style.angle` around its own centre).
/// [`WatermarkMode::Single`]: one copy in the middle.
/// [`WatermarkMode::Tiled`]: staggered brick rows following the slant, kept only where a copy
/// touches the page, sorted centre-out and capped at [`MAX_STAMPS`].
pub fn stamps(
    page_width: f32,
    page_height: f32,
    text_width: f32,
    text_height: f32,
    style: &WatermarkStyle,
) -> Vec<Stamp> {
    if page_width <= 0.0 || page_height <= 0.0 {
        return Vec::new();
    }
    let cx = page_width / 2.0;
    let cy = page_height / 2.0;
    if style.mode == WatermarkMode::Single {
        return vec![Stamp { x: cx, y: cy }];
    }
    let h = text_height.max(1e-3 * page_width.min(page_height));
    let w = text_width.max(h);
    let row_gap = h * ROW_GAP;
    let col_gap = w + h * COL_GAP;
    let radius = page_width.hypot(page_height) / 2.0;
    let reach = w.hypot(h) / 2.0;
    let rows = ((radius + reach) / row_gap).ceil() as i32 + 1;
    let cols = ((radius + reach) / col_gap).ceil() as i32 + 1;
    let theta = style.angle * PI / 180.0;
    let c = theta.cos();
    let s = theta.sin();

    let mut out = Vec::new();
    for j in -rows..=rows {
        let shift = if j.abs() % 2 == 1 { col_gap / 2.0 } else { 0.0 };
        for i in -cols..=cols {
            let u = i as f32 * col_gap + shift;
            let v = j as f32 * row_gap;
            let x = cx + u * c - v * s;
            let y = cy + u * s + v * c;
            if x < -reach || x > page_width + reach || y < -reach || y > page_height + reach {
                continue;
            }
            out.push(Stamp { x, y });
        }
    }
    out.sort_by(|a, b| {
        let da = (a.x - cx).hypot(a.y - cy);
        let db = (b.x - cx).hypot(b.y - cy);
        da.total_cmp(&db)
    });
    out.truncate(MAX_STAMPS);
    out
}

/// Name of the stamped copy: `"Carte identité.jpg"` → `"Carte identité - filigrane.jpg"`.
pub fn output_name(name: &str, ext: &str) -> String {
    let stem = format!("{} - filigrane", safe_names::base_of(name).trim_end());
    safe_names::with_extension(&stem, ext)
}

/// Extension of a stamped photo: PNG stays PNG (transparency, screenshots), anything else becomes
/// JPG.
pub fn photo_extension(name: &str, mime: Option<&str>) -> &'static str {
    let png = mime.is_some_and(|m| m.eq_ignore_ascii_case("image/png"))
        || safe_names::extension_of(name).eq_ignore_ascii_case("png");
    if png {
        "png"
    } else {
        "jpg"
    }
}

/// `text` limited to what PDF's built-in Helvetica can write (WinAnsi: Latin-1 and the 27 extra
/// characters in `WIN_ANSI_EXTRA`), anything else replaced by `'?'`.
pub fn win_ansi(text: &str) -> String {
    text.chars()
        .map(|ch| {
            let code = ch as u32;
            if (0x20..=0x7E).contains(&code)
                || (0xA0..=0xFF).contains(&code)
                || WIN_ANSI_EXTRA.contains(ch)
            {
                ch
            } else {
                '?'
            }
        })
        .collect()
}

/// Matrix `[a, b, c, d, e, f]` (PDF order) that maps the page as it is shown (origin bottom-left,
/// after its `/Rotate` of `rotation` degrees clockwise) to the page's own space, for a visible box
/// at `(left, bottom)` of `width` × `height` in the page's own space.
pub fn shown_to_page(rotation: i32, left: f32, bottom: f32, width: f32, height: f32) -> [f32; 6] {
    match rotation.rem_euclid(360) {
        90 => [0.0, 1.0, -1.0, 0.0, left + width, bottom],
        180 => [-1.0, 0.0, 0.0, -1.0, left + width, bottom + height],
        270 => [0.0, -1.0, 1.0, 0.0, left, bottom + height],
        _ => [1.0, 0.0, 0.0, 1.0, left, bottom],
    }
}

/// Size of the page as shown: width and height swap for a page turned a quarter.
pub fn shown_size(rotation: i32, width: f32, height: f32) -> (f32, f32) {
    if rotation.rem_euclid(360) % 180 == 90 {
        (height, width)
    } else {
        (width, height)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn apply_matrix(m: [f32; 6], x: f32, y: f32) -> [f32; 2] {
        [m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5]]
    }

    #[test]
    fn label_adds_the_date_and_keeps_one_line() {
        let style = WatermarkStyle {
            text: "  Copie   pour\nlocation ".to_string(),
            ..WatermarkStyle::default()
        };
        assert_eq!(
            "Copie pour location – 13/10/2026",
            label(&style, "13/10/2026")
        );
        assert_eq!(
            "Copie pour location",
            label(
                &WatermarkStyle {
                    with_date: false,
                    ..style
                },
                "13/10/2026"
            )
        );
        assert_eq!(
            "Copie pour location – 01/02/2026",
            label(
                &WatermarkStyle {
                    text: String::new(),
                    ..WatermarkStyle::default()
                },
                &date_text(1, 2, 2026)
            )
        );
        assert_eq!(
            MAX_TEXT,
            label(
                &WatermarkStyle {
                    text: "x".repeat(300),
                    with_date: false,
                    ..WatermarkStyle::default()
                },
                ""
            )
            .chars()
            .count()
        );
    }

    #[test]
    fn clamped_keeps_every_number_in_range() {
        let wild = WatermarkStyle {
            opacity: 3.0,
            angle: -400.0,
            size: 0.0,
            text: "y".repeat(200),
            ..WatermarkStyle::default()
        }
        .clamped();
        assert_eq!(MAX_OPACITY, wild.opacity);
        assert_eq!(-90.0, wild.angle);
        assert_eq!(MIN_SIZE, wild.size);
        assert_eq!(MAX_TEXT, wild.text.chars().count());
    }

    #[test]
    fn single_is_one_stamp_in_the_middle() {
        let s = stamps(
            1000.0,
            600.0,
            400.0,
            40.0,
            &WatermarkStyle {
                mode: WatermarkMode::Single,
                ..WatermarkStyle::default()
            },
        );
        assert_eq!(vec![Stamp { x: 500.0, y: 300.0 }], s);
    }

    #[test]
    fn tiled_covers_the_whole_page_from_the_centre_out() {
        let w = 1240.0_f32;
        let h = 1754.0_f32;
        let style = WatermarkStyle::default();
        let sz = font_size(w, h, &style);
        let text_width = sz * 14.0;
        let s = stamps(w, h, text_width, sz, &style);
        assert!((10..=MAX_STAMPS).contains(&s.len()));
        assert_eq!(
            Stamp {
                x: w / 2.0,
                y: h / 2.0
            },
            s[0]
        );

        let distances: Vec<f32> = s
            .iter()
            .map(|p| (p.x - w / 2.0).hypot(p.y - h / 2.0))
            .collect();
        let mut sorted = distances.clone();
        sorted.sort_by(f32::total_cmp);
        assert_eq!(sorted, distances);

        let reach = text_width.hypot(sz * ROW_GAP);
        for (x, y) in [
            (0.0, 0.0),
            (w, 0.0),
            (0.0, h),
            (w, h),
            (w / 2.0, 0.0),
            (0.0, h / 2.0),
            (w, h / 2.0),
            (w / 2.0, h),
        ] {
            assert!(
                s.iter().any(|p| (p.x - x).hypot(p.y - y) <= reach),
                "point {x},{y}"
            );
        }

        let half = text_width.hypot(sz) / 2.0;
        for p in &s {
            assert!(p.x >= -half && p.x <= w + half && p.y >= -half && p.y <= h + half);
        }
    }

    #[test]
    fn tiled_rows_follow_the_slant() {
        let style = WatermarkStyle {
            angle: -45.0,
            ..WatermarkStyle::default()
        };
        let s = stamps(1000.0, 1000.0, 200.0, 20.0, &style);
        let centre = s[0];
        let step = 200.0 + 20.0 * COL_GAP;
        let along = s
            .iter()
            .min_by(|a, b| {
                let sa = ((a.x - centre.x).hypot(a.y - centre.y) - step).abs()
                    + if a.x > centre.x { 0.0 } else { 1e6 };
                let sb = ((b.x - centre.x).hypot(b.y - centre.y) - step).abs()
                    + if b.x > centre.x { 0.0 } else { 1e6 };
                sa.total_cmp(&sb)
            })
            .copied()
            .unwrap();
        assert!(((along.y - centre.y) / (along.x - centre.x) - (-1.0)).abs() < 0.01);
    }

    #[test]
    fn huge_pages_stop_at_the_cap() {
        let s = stamps(100_000.0, 100_000.0, 30.0, 3.0, &WatermarkStyle::default());
        assert_eq!(MAX_STAMPS, s.len());
        assert!(stamps(0.0, 500.0, 10.0, 10.0, &WatermarkStyle::default()).is_empty());
    }

    #[test]
    fn font_size_follows_the_shorter_side() {
        assert!(
            (font_size(
                2000.0,
                1000.0,
                &WatermarkStyle {
                    size: 0.06,
                    ..WatermarkStyle::default()
                }
            ) - 60.0)
                .abs()
                < 0.001
        );
        assert!(
            (font_size(
                1000.0,
                3000.0,
                &WatermarkStyle {
                    size: 1.0,
                    ..WatermarkStyle::default()
                }
            ) - 1000.0 * MAX_SIZE)
                .abs()
                < 0.001
        );
    }

    #[test]
    fn output_names() {
        assert_eq!(
            "Carte identité - filigrane.jpg",
            output_name("Carte identité.HEIC", "jpg")
        );
        assert_eq!(
            "bulletin - filigrane.pdf",
            output_name("bulletin.pdf", "pdf")
        );
        assert_eq!("png", photo_extension("capture.PNG", None));
        assert_eq!("png", photo_extension("x", Some("image/png")));
        assert_eq!("jpg", photo_extension("IMG_1.heic", Some("image/heic")));
    }

    #[test]
    fn win_ansi_keeps_french_and_replaces_the_rest() {
        assert_eq!(
            "Copie pour location – 13/10/2026 «é» €",
            win_ansi("Copie pour location – 13/10/2026 «é» €")
        );
        assert_eq!("Copie ? ??", win_ansi("Copie ✅ 中文"));
        assert_eq!(27, WIN_ANSI_EXTRA.chars().count());
    }

    #[test]
    fn shown_page_maps_back_to_the_page() {
        let m = shown_to_page(90, 10.0, 20.0, 600.0, 800.0);
        assert_eq!((800.0, 600.0), shown_size(90, 600.0, 800.0));
        let tl = apply_matrix(m, 0.0, 600.0);
        assert!((tl[0] - 10.0).abs() < 0.001 && (tl[1] - 20.0).abs() < 0.001);
        let bl = apply_matrix(m, 0.0, 0.0);
        assert!((bl[0] - 610.0).abs() < 0.001 && (bl[1] - 20.0).abs() < 0.001);

        let r0 = apply_matrix(shown_to_page(0, 10.0, 20.0, 600.0, 800.0), 5.0, 5.0);
        assert!((r0[0] - 15.0).abs() < 0.001 && (r0[1] - 25.0).abs() < 0.001);

        let r180 = apply_matrix(shown_to_page(180, 10.0, 20.0, 600.0, 800.0), 0.0, 0.0);
        assert!((r180[0] - 610.0).abs() < 0.001 && (r180[1] - 820.0).abs() < 0.001);

        let q = shown_to_page(270, 0.0, 0.0, 600.0, 800.0);
        assert_eq!(q, shown_to_page(-90, 0.0, 0.0, 600.0, 800.0));
        let r270 = apply_matrix(q, 0.0, 0.0);
        assert!(r270[0].abs() < 0.001 && (r270[1] - 800.0).abs() < 0.001);

        for r in [0, 90, 180, 270] {
            let (sw, sh) = shown_size(r, 600.0, 800.0);
            let mm = shown_to_page(r, 0.0, 0.0, 600.0, 800.0);
            for (x, y) in [(0.0, 0.0), (sw, 0.0), (0.0, sh), (sw, sh)] {
                let p = apply_matrix(mm, x, y);
                assert!(
                    (p[0].abs() < 0.01 || (p[0] - 600.0).abs() < 0.01)
                        && (p[1].abs() < 0.01 || (p[1] - 800.0).abs() < 0.01),
                    "r={r}"
                );
            }
        }
    }
}
