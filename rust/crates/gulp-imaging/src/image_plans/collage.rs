//! Photo collage layout, cropping, ordering, and background colour mixing,
//! mirroring `core/collage/CollagePlan.kt`.

use gulp_foundation::safe_names;

pub const MIN_PHOTOS: usize = 2;
pub const MAX_PHOTOS: usize = 9;

/// Long side of the saved picture (a 1:1 collage is 2048 × 2048).
pub const OUTPUT_LONG_SIDE: i32 = 2048;

/// Pêle-mêle prints: white border (share of the print's short side) and the wider bottom band.
pub const PRINT_BORDER: f32 = 0.05;
pub const PRINT_BOTTOM: f32 = 0.16;

/// Corner radius when [`CollageOptions::rounded`] is set, in share of the picture's short side.
pub const ROUND_RADIUS: f32 = 0.028;

/// Cream background colour.
pub const CREAM: u32 = 0xFFF4_ECDD;

/// Fallback colour when mixing an empty list of colours.
pub const FALLBACK_MIX: u32 = 0xFF20_2020;

const HERO_SHARE: f32 = 0.62;
const SCATTER_SCALE: f32 = 0.9;

/// How the photos are laid out.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CollageLayout {
    /// Rows of equal height, as even as possible; the whole picture is filled.
    Grid,
    /// The first photo big, the others in a grid beside it (below it on a tall picture).
    Hero,
    /// One photo after the other: a column on a tall or square picture, a row on a wide one.
    Strip,
    /// Tilted prints with a white border, scattered over the background like on a table.
    Scatter,
}

impl CollageLayout {
    pub const ALL: [Self; 4] = [Self::Grid, Self::Hero, Self::Strip, Self::Scatter];

    pub fn label(self) -> &'static str {
        match self {
            Self::Grid => "Grille",
            Self::Hero => "Une grande",
            Self::Strip => "Bande",
            Self::Scatter => "Pêle-mêle",
        }
    }
}

/// Shape of the picture.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CollageFormat {
    Square,
    Portrait,
    Story,
    Landscape,
}

impl CollageFormat {
    pub const ALL: [Self; 4] = [Self::Square, Self::Portrait, Self::Story, Self::Landscape];

    pub fn label(self) -> &'static str {
        match self {
            Self::Square => "Carré",
            Self::Portrait => "Portrait 4:5",
            Self::Story => "Story 9:16",
            Self::Landscape => "Paysage 16:9",
        }
    }

    pub fn ratio_w(self) -> i32 {
        match self {
            Self::Square => 1,
            Self::Portrait => 4,
            Self::Story => 9,
            Self::Landscape => 16,
        }
    }

    pub fn ratio_h(self) -> i32 {
        match self {
            Self::Square => 1,
            Self::Portrait => 5,
            Self::Story => 16,
            Self::Landscape => 9,
        }
    }

    pub fn tall(self) -> bool {
        self.ratio_h() >= self.ratio_w()
    }
}

/// Space between the photos and around them, in thousandths of the picture's short side.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CollageSpacing {
    None,
    Thin,
    Wide,
}

impl CollageSpacing {
    pub fn label(self) -> &'static str {
        match self {
            Self::None => "Collées",
            Self::Thin => "Fin",
            Self::Wide => "Large",
        }
    }

    pub fn permille(self) -> i32 {
        match self {
            Self::None => 0,
            Self::Thin => 12,
            Self::Wide => 30,
        }
    }
}

/// What shows between the photos.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CollageBackground {
    White,
    Black,
    Cream,
    Color,
}

impl CollageBackground {
    pub fn label(self) -> &'static str {
        match self {
            Self::White => "Blanc",
            Self::Black => "Noir",
            Self::Cream => "Crème",
            Self::Color => "Leurs couleurs",
        }
    }
}

/// User options for collage layout.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CollageOptions {
    pub layout: CollageLayout,
    pub format: CollageFormat,
    pub spacing: CollageSpacing,
    pub background: CollageBackground,
    pub rounded: bool,
    /// Changes the tilt and the jitter of the pêle-mêle prints ("Mélanger").
    pub seed: i32,
}

impl Default for CollageOptions {
    fn default() -> Self {
        Self {
            layout: CollageLayout::Grid,
            format: CollageFormat::Square,
            spacing: CollageSpacing::Thin,
            background: CollageBackground::White,
            rounded: false,
            seed: 7,
        }
    }
}

/// Where photo number `index` is drawn: a rectangle of the picture, in pixels, turned by
/// `rotation` degrees.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CollageCell {
    pub index: usize,
    pub left: f32,
    pub top: f32,
    pub width: f32,
    pub height: f32,
    pub rotation: f32,
}

impl CollageCell {
    pub fn right(&self) -> f32 {
        self.left + self.width
    }

    pub fn bottom(&self) -> f32 {
        self.top + self.height
    }

    pub fn center_x(&self) -> f32 {
        self.left + self.width / 2.0
    }

    pub fn center_y(&self) -> f32 {
        self.top + self.height / 2.0
    }
}

/// The part of a source photo (in its own pixels) that fills a cell: centred, as big as the cell's
/// shape allows.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CollageCrop {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

impl CollageCrop {
    pub fn width(&self) -> i32 {
        self.right - self.left
    }

    pub fn height(&self) -> i32 {
        self.bottom - self.top
    }
}

/// Deterministic seeded PRNG (SplitMix64) for scatter jitter/tilt and shuffle.
struct SplitMix64(u64);

impl SplitMix64 {
    fn new(seed: i64) -> Self {
        Self((seed as u64).wrapping_add(0x9E37_79B9_7F4A_7C15))
    }

    fn next_u64(&mut self) -> u64 {
        self.0 = self.0.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.0;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    /// Uniform `f32` in `[0.0, 1.0)`.
    fn next_f32(&mut self) -> f32 {
        ((self.next_u64() >> 40) as u32) as f32 / ((1u32 << 24) as f32)
    }

    fn next_usize(&mut self, bound: usize) -> usize {
        (self.next_u64() % (bound as u64)) as usize
    }
}

/// Kotlin `Float.roundToInt()` (half towards +∞).
fn round_i32(x: f32) -> i32 {
    (x + 0.5).floor() as i32
}

/// Width and height of the picture for `format`, its long side being `long_side`.
pub fn size(format: CollageFormat, long_side: i32) -> (i32, i32) {
    assert!(long_side > 0, "long_side must be positive");
    let long = format.ratio_w().max(format.ratio_h()) as f32;
    let w = round_i32(long_side as f32 * format.ratio_w() as f32 / long);
    let h = round_i32(long_side as f32 * format.ratio_h() as f32 / long);
    (w, h)
}

/// Space between photos, in pixels, for a `width` × `height` picture.
pub fn gap(spacing: CollageSpacing, width: i32, height: i32) -> f32 {
    width.min(height) as f32 * spacing.permille() as f32 / 1000.0
}

/// Corner radius of each photo, in pixels (`0.0` when not rounded).
pub fn radius(options: &CollageOptions, width: i32, height: i32) -> f32 {
    if options.rounded {
        width.min(height) as f32 * ROUND_RADIUS
    } else {
        0.0
    }
}

/// How many photos go on each row of a grid of `count` photos in a `width` × `height` box: about
/// as many columns as the box's shape asks for, rows as even as possible, and the shorter rows
/// first (a 5-photo grid is `[2, 3]`).
pub fn rows(count: usize, width: f32, height: f32) -> Vec<usize> {
    assert!(
        count > 0 && width > 0.0 && height > 0.0,
        "count, width, and height must be positive"
    );
    let columns = ((count as f64 * f64::from(width) / f64::from(height))
        .sqrt()
        .ceil() as usize)
        .clamp(1, count);
    let row_count = (count as f64 / columns as f64).ceil() as usize;
    let small = count / row_count;
    let big_rows = count % row_count;
    (0..row_count)
        .map(|row| {
            if row >= row_count - big_rows {
                small + 1
            } else {
                small
            }
        })
        .collect()
}

/// Every photo's cell for `count` photos on a `width` × `height` picture laid out with `options`.
pub fn cells(count: usize, options: &CollageOptions, width: i32, height: i32) -> Vec<CollageCell> {
    assert!(
        count > 0 && width > 0 && height > 0,
        "count, width, and height must be positive"
    );
    let w = width as f32;
    let h = height as f32;
    let g = gap(options.spacing, width, height);
    match options.layout {
        CollageLayout::Grid => grid(0, count, g, g, w - 2.0 * g, h - 2.0 * g, g),
        CollageLayout::Strip => strip(count, g, w, h, h >= w),
        CollageLayout::Hero => hero(count, g, w, h),
        CollageLayout::Scatter => scatter(count, w, h, options.seed),
    }
}

fn grid(
    first: usize,
    count: usize,
    left: f32,
    top: f32,
    width: f32,
    height: f32,
    g: f32,
) -> Vec<CollageCell> {
    if count == 0 {
        return Vec::new();
    }
    let row_counts = rows(count, width, height);
    let row_height = (height - g * (row_counts.len() - 1) as f32) / row_counts.len() as f32;
    let mut out = Vec::with_capacity(count);
    let mut index = first;
    for (r, &in_row) in row_counts.iter().enumerate() {
        let cell_width = (width - g * (in_row - 1) as f32) / in_row as f32;
        let y = top + r as f32 * (row_height + g);
        for c in 0..in_row {
            out.push(CollageCell {
                index,
                left: left + c as f32 * (cell_width + g),
                top: y,
                width: cell_width,
                height: row_height,
                rotation: 0.0,
            });
            index += 1;
        }
    }
    out
}

fn strip(count: usize, g: f32, w: f32, h: f32, vertical: bool) -> Vec<CollageCell> {
    let inner = (if vertical { h } else { w }) - g * (count + 1) as f32;
    let step = inner / count as f32;
    (0..count)
        .map(|i| {
            let along = g + i as f32 * (step + g);
            if vertical {
                CollageCell {
                    index: i,
                    left: g,
                    top: along,
                    width: w - 2.0 * g,
                    height: step,
                    rotation: 0.0,
                }
            } else {
                CollageCell {
                    index: i,
                    left: along,
                    top: g,
                    width: step,
                    height: h - 2.0 * g,
                    rotation: 0.0,
                }
            }
        })
        .collect()
}

fn hero(count: usize, g: f32, w: f32, h: f32) -> Vec<CollageCell> {
    let inner_w = w - 2.0 * g;
    let inner_h = h - 2.0 * g;
    if count == 1 {
        return vec![CollageCell {
            index: 0,
            left: g,
            top: g,
            width: inner_w,
            height: inner_h,
            rotation: 0.0,
        }];
    }
    let share = if count <= 4 {
        HERO_SHARE
    } else {
        HERO_SHARE - 0.08
    };
    let mut out = Vec::with_capacity(count);
    if h >= w {
        let big_h = (inner_h - g) * share;
        out.push(CollageCell {
            index: 0,
            left: g,
            top: g,
            width: inner_w,
            height: big_h,
            rotation: 0.0,
        });
        out.extend(grid(
            1,
            count - 1,
            g,
            g + big_h + g,
            inner_w,
            inner_h - big_h - g,
            g,
        ));
    } else {
        let big_w = (inner_w - g) * share;
        out.push(CollageCell {
            index: 0,
            left: g,
            top: g,
            width: big_w,
            height: inner_h,
            rotation: 0.0,
        });
        out.extend(grid(
            1,
            count - 1,
            g + big_w + g,
            g,
            inner_w - big_w - g,
            inner_h,
            g,
        ));
    }
    out
}

fn scatter(count: usize, w: f32, h: f32, seed: i32) -> Vec<CollageCell> {
    let margin = w.min(h) * 0.04;
    let base = grid(
        0,
        count,
        margin,
        margin,
        w - 2.0 * margin,
        h - 2.0 * margin,
        0.0,
    );
    let mut rng = SplitMix64::new(i64::from(seed).wrapping_mul(31).wrapping_add(count as i64));
    base.into_iter()
        .map(|cell| {
            let (shape_w, shape_h) = if cell.width >= cell.height {
                (5.0_f32, 4.0_f32)
            } else {
                (4.0_f32, 5.0_f32)
            };
            let fit =
                (cell.width * SCATTER_SCALE / shape_w).min(cell.height * SCATTER_SCALE / shape_h);
            let pw = shape_w * fit;
            let ph = shape_h * fit;
            let dx = (rng.next_f32() - 0.5) * cell.width * 0.10;
            let dy = (rng.next_f32() - 0.5) * cell.height * 0.10;
            let sign = if cell.index % 2 == 0 { -1.0 } else { 1.0 };
            let angle = sign * (2.5 + rng.next_f32() * 6.0);
            CollageCell {
                index: cell.index,
                left: cell.center_x() - pw / 2.0 + dx,
                top: cell.center_y() - ph / 2.0 + dy,
                width: pw,
                height: ph,
                rotation: angle,
            }
        })
        .collect()
}

/// The photo's place inside a pêle-mêle print (white border, wider at the bottom).
pub fn print_photo(cell: &CollageCell) -> CollageCell {
    let short = cell.width.min(cell.height);
    let border = short * PRINT_BORDER;
    let bottom = short * PRINT_BOTTOM;
    CollageCell {
        left: cell.left + border,
        top: cell.top + border,
        width: cell.width - 2.0 * border,
        height: cell.height - border - bottom,
        ..*cell
    }
}

/// The centred part of a `source_width` × `source_height` photo that has the shape of a
/// `cell_width` × `cell_height` cell.
pub fn crop(
    source_width: i32,
    source_height: i32,
    cell_width: f32,
    cell_height: f32,
) -> CollageCrop {
    assert!(
        source_width > 0 && source_height > 0 && cell_width > 0.0 && cell_height > 0.0,
        "dimensions must be positive"
    );
    let cell_ratio = cell_width / cell_height;
    let source_ratio = source_width as f32 / source_height as f32;
    if source_ratio > cell_ratio {
        let keep = round_i32(source_height as f32 * cell_ratio).clamp(1, source_width);
        let left = (source_width - keep) / 2;
        CollageCrop {
            left,
            top: 0,
            right: left + keep,
            bottom: source_height,
        }
    } else {
        let keep = round_i32(source_width as f32 / cell_ratio).clamp(1, source_height);
        let top = (source_height - keep) / 2;
        CollageCrop {
            left: 0,
            top,
            right: source_width,
            bottom: top + keep,
        }
    }
}

/// `order` after moving the item at `from` to `to` (the others shift, like dragging in a list).
pub fn move_item<T: Clone>(order: &[T], from: usize, to: usize) -> Vec<T> {
    if from >= order.len() || to >= order.len() || from == to {
        return order.to_vec();
    }
    let mut out = order.to_vec();
    let item = out.remove(from);
    out.insert(to, item);
    out
}

/// `order` with the items at `a` and `b` swapped.
pub fn swap_items<T: Clone>(order: &[T], a: usize, b: usize) -> Vec<T> {
    if a >= order.len() || b >= order.len() || a == b {
        return order.to_vec();
    }
    let mut out = order.to_vec();
    out.swap(a, b);
    out
}

/// `order` shuffled with `seed`; never returns the same order when it can avoid it.
pub fn shuffle<T: Clone + PartialEq>(order: &[T], seed: i32) -> Vec<T> {
    if order.len() < 2 {
        return order.to_vec();
    }
    let mut rng = SplitMix64::new(i64::from(seed));
    for _ in 0..8 {
        let mut out = order.to_vec();
        for i in (1..out.len()).rev() {
            let j = rng.next_usize(i + 1);
            out.swap(i, j);
        }
        if out.as_slice() != order {
            return out;
        }
    }
    let mut out = order.to_vec();
    out.rotate_left(1);
    out
}

/// The background for [`CollageBackground::Color`]: the truncating integer mean of each photo's
/// main colour (`0xAARRGGBB`), or [`FALLBACK_MIX`] when empty.
pub fn mix(colors: &[u32]) -> u32 {
    if colors.is_empty() {
        return FALLBACK_MIX;
    }
    let mut r = 0u64;
    let mut g = 0u64;
    let mut b = 0u64;
    for &c in colors {
        r += u64::from((c >> 16) & 0xFF);
        g += u64::from((c >> 8) & 0xFF);
        b += u64::from(c & 0xFF);
    }
    let n = colors.len() as u64;
    0xFF00_0000 | (((r / n) as u32) << 16) | (((g / n) as u32) << 8) | ((b / n) as u32)
}

/// ARGB of a plain `background` ([`CollageBackground::Color`] takes `mixed`).
pub fn background_color(background: CollageBackground, mixed: u32) -> u32 {
    match background {
        CollageBackground::White => 0xFFFF_FFFF,
        CollageBackground::Black => 0xFF00_0000,
        CollageBackground::Cream => CREAM,
        CollageBackground::Color => mixed,
    }
}

/// `"collage-4-photos.jpg"`.
pub fn output_name(count: usize) -> String {
    safe_names::sanitize(&format!("collage-{count}-photos.jpg"), "collage.jpg")
}

/// `"2048 × 2048"` for the button's subtitle.
pub fn size_label(format: CollageFormat) -> String {
    let (w, h) = size(format, OUTPUT_LONG_SIDE);
    format!("{w} × {h}")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn overlaps(a: CollageCell, b: CollageCell) -> bool {
        a.left < b.right() - 0.01
            && b.left < a.right() - 0.01
            && a.top < b.bottom() - 0.01
            && b.top < a.bottom() - 0.01
    }

    #[test]
    fn sizes_keep_the_shape_and_the_long_side() {
        assert_eq!((2048, 2048), size(CollageFormat::Square, OUTPUT_LONG_SIDE));
        assert_eq!(
            (1638, 2048),
            size(CollageFormat::Portrait, OUTPUT_LONG_SIDE)
        );
        assert_eq!((1152, 2048), size(CollageFormat::Story, OUTPUT_LONG_SIDE));
        assert_eq!(
            (2048, 1152),
            size(CollageFormat::Landscape, OUTPUT_LONG_SIDE)
        );
        assert_eq!("1152 × 2048", size_label(CollageFormat::Story));
    }

    #[test]
    fn rows_are_even_with_the_short_ones_first() {
        assert_eq!(vec![1, 1], rows(2, 1000.0, 2000.0));
        assert_eq!(vec![2], rows(2, 1000.0, 1000.0));
        assert_eq!(vec![2, 2], rows(4, 1000.0, 1000.0));
        assert_eq!(vec![2, 3], rows(5, 1000.0, 1000.0));
        assert_eq!(vec![3, 3, 3], rows(9, 1000.0, 1000.0));
        assert!(rows(6, 2000.0, 1000.0).len() < rows(6, 1000.0, 2000.0).len());
        for n in 1..=9 {
            assert_eq!(n, rows(n, 1152.0, 2048.0).into_iter().sum::<usize>());
        }
    }

    #[test]
    fn every_layout_gives_one_cell_per_photo_inside_the_picture() {
        for layout in CollageLayout::ALL {
            for format in CollageFormat::ALL {
                for n in MIN_PHOTOS..=MAX_PHOTOS {
                    let (w, h) = size(format, 1000);
                    let opts = CollageOptions {
                        layout,
                        format,
                        ..CollageOptions::default()
                    };
                    let cs = cells(n, &opts, w, h);
                    assert_eq!(n, cs.len(), "{layout:?} {format:?} {n}");
                    assert_eq!(
                        (0..n).collect::<Vec<_>>(),
                        cs.iter().map(|c| c.index).collect::<Vec<_>>()
                    );
                    for c in &cs {
                        assert!(c.width > 0.0 && c.height > 0.0);
                        if layout != CollageLayout::Scatter {
                            assert!(
                                c.left >= -0.01
                                    && c.top >= -0.01
                                    && c.right() <= w as f32 + 0.01
                                    && c.bottom() <= h as f32 + 0.01
                            );
                            assert_eq!(0.0, c.rotation);
                        }
                    }
                    if layout != CollageLayout::Scatter {
                        for i in 0..cs.len() {
                            for j in i + 1..cs.len() {
                                assert!(
                                    !overlaps(cs[i], cs[j]),
                                    "{layout:?} {format:?} {n} {i}/{j}"
                                );
                            }
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn grid_without_gaps_fills_the_whole_picture() {
        for n in 2..=9 {
            let opts = CollageOptions {
                spacing: CollageSpacing::None,
                ..CollageOptions::default()
            };
            let cs = cells(n, &opts, 1000, 1000);
            let total: f64 = cs
                .iter()
                .map(|c| f64::from(c.width) * f64::from(c.height))
                .sum();
            assert!((total as f32 - 1_000_000.0).abs() < 5.0, "{n}");
        }
    }

    #[test]
    fn gaps_are_kept_between_and_around_the_photos() {
        let opts = CollageOptions {
            spacing: CollageSpacing::Wide,
            ..CollageOptions::default()
        };
        let cs = cells(4, &opts, 1000, 1000);
        let g = gap(CollageSpacing::Wide, 1000, 1000);
        assert!((g - 30.0).abs() < 0.001);
        assert!((cs[0].left - g).abs() < 0.01);
        assert!((cs[0].top - g).abs() < 0.01);
        assert!(((cs[1].left - cs[0].right()) - g).abs() < 0.01);
        assert!(((cs[2].top - cs[0].bottom()) - g).abs() < 0.01);
        assert!((cs[3].right() - (1000.0 - g)).abs() < 0.01);
    }

    #[test]
    fn hero_is_the_biggest_and_on_top_of_a_tall_picture() {
        let (w, h) = size(CollageFormat::Story, 1000);
        let opts = CollageOptions {
            layout: CollageLayout::Hero,
            format: CollageFormat::Story,
            ..CollageOptions::default()
        };
        let cs = cells(4, &opts, w, h);
        let big = cs[0];
        for c in &cs[1..] {
            assert!(big.width * big.height > c.width * c.height);
            assert!(c.top >= big.bottom());
        }
        let wide_opts = CollageOptions {
            layout: CollageLayout::Hero,
            format: CollageFormat::Landscape,
            ..CollageOptions::default()
        };
        let wide = cells(4, &wide_opts, 1000, 562);
        for c in &wide[1..] {
            assert!(c.left >= wide[0].right());
        }
    }

    #[test]
    fn strip_is_a_column_when_tall_and_a_row_when_wide() {
        let col_opts = CollageOptions {
            layout: CollageLayout::Strip,
            ..CollageOptions::default()
        };
        let column = cells(3, &col_opts, 1000, 1000);
        assert!((column[0].left - column[2].left).abs() < 0.01);
        assert!(column[1].top > column[0].top);

        let row_opts = CollageOptions {
            layout: CollageLayout::Strip,
            format: CollageFormat::Landscape,
            ..CollageOptions::default()
        };
        let row = cells(3, &row_opts, 1000, 562);
        assert!((row[0].top - row[2].top).abs() < 0.01);
        assert!(row[1].left > row[0].left);
    }

    #[test]
    fn scatter_is_tilted_stable_and_changes_with_the_seed() {
        let opts3 = CollageOptions {
            layout: CollageLayout::Scatter,
            seed: 3,
            ..CollageOptions::default()
        };
        let opts4 = CollageOptions {
            layout: CollageLayout::Scatter,
            seed: 4,
            ..CollageOptions::default()
        };
        let a = cells(5, &opts3, 1000, 1000);
        let again = cells(5, &opts3, 1000, 1000);
        let other = cells(5, &opts4, 1000, 1000);
        assert_eq!(a, again);
        assert_ne!(a, other);
        for c in &a {
            assert!((2.5..=8.5).contains(&c.rotation.abs()));
        }
        assert!(a[0].rotation * a[1].rotation < 0.0);
        let print = print_photo(&a[0]);
        assert!(print.top - a[0].top < a[0].bottom() - print.bottom());
    }

    #[test]
    fn crop_keeps_the_cell_shape_centred() {
        let wide = crop(4000, 3000, 100.0, 100.0);
        assert_eq!(
            CollageCrop {
                left: 500,
                top: 0,
                right: 3500,
                bottom: 3000,
            },
            wide
        );
        let tall = crop(3000, 4000, 200.0, 100.0);
        assert_eq!(3000, tall.width());
        assert_eq!(1500, tall.height());
        assert_eq!(1250, tall.top);
        let same = crop(1600, 900, 160.0, 90.0);
        assert_eq!(
            CollageCrop {
                left: 0,
                top: 0,
                right: 1600,
                bottom: 900,
            },
            same
        );
    }

    #[test]
    fn order_moves_swaps_and_shuffles() {
        let order = vec![0, 1, 2, 3];
        assert_eq!(vec![1, 2, 0, 3], move_item(&order, 0, 2));
        assert_eq!(vec![3, 1, 2, 0], swap_items(&order, 0, 3));
        assert_eq!(order, swap_items(&order, 1, 1));
        assert_eq!(order, move_item(&order, 0, 9));
        let mut shuffled = shuffle(&order, 1);
        assert_ne!(order, shuffled);
        shuffled.sort_unstable();
        assert_eq!(order, shuffled);
        assert_eq!(vec![5], shuffle(&[5], 1));
    }

    #[test]
    fn backgrounds_and_rounding() {
        assert_eq!(0xFF7F_7F7F, mix(&[0xFFFF_FFFF, 0xFF00_0000]));
        assert_eq!(0xFF7F_007F, mix(&[0xFFFF_0000, 0xFF00_00FF]));
        assert_eq!(0xFF20_2020, mix(&[]));
        assert_eq!(0xFFFF_FFFF, background_color(CollageBackground::White, 0));
        assert_eq!(123, background_color(CollageBackground::Color, 123));
        assert_eq!(
            0.0,
            radius(
                &CollageOptions {
                    rounded: false,
                    ..CollageOptions::default()
                },
                1000,
                2000
            )
        );
        assert!(
            (radius(
                &CollageOptions {
                    rounded: true,
                    ..CollageOptions::default()
                },
                1000,
                2000
            ) - 28.0)
                .abs()
                < 0.01
        );
    }

    #[test]
    fn output_name_formats_count() {
        assert_eq!("collage-4-photos.jpg", output_name(4));
    }
}
