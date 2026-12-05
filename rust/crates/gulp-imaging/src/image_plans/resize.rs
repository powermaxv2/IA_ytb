//! Photo resize planning: crop box, target dimensions, decode budget, output format/name,
//! and binary-search weight fitting, mirroring `core/resize/ResizePlan.kt`.

use std::fmt;

use gulp_foundation::safe_names;

/// Most photos at once.
pub const MAX_PHOTOS: usize = 50;

/// Biggest side Gulp decodes or writes (4096 × 4096 × 4 ≈ 64 MB).
pub const MAX_SIDE: i32 = 4096;

/// Most pixels decoded at once (≈ 96 MB in ARGB).
pub const MAX_DECODE_PIXELS: i64 = 24_000_000;

/// Smallest side of a copy: under it the result is a smudge.
pub const MIN_SIDE: i32 = 16;

/// Weight mode aims a little under the goal: EXIF and encoder rounding add some bytes.
pub const WEIGHT_MARGIN: f64 = 0.97;

/// Lowest JPEG / WebP quality tried for a weight before the photo is made smaller instead.
pub const MIN_QUALITY: i32 = 40;
pub const MAX_QUALITY: i32 = 92;

/// Each round of the weight search keeps this share of the sides when no quality fits.
pub const SHRINK_STEP: f64 = 0.8;

/// How the new size is chosen.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResizeMode {
    /// The longest side is brought down to a number of pixels.
    Side,
    /// Both sides are multiplied by a percentage.
    Percent,
    /// The copy must weigh less than a size.
    Weight,
}

impl ResizeMode {
    pub fn label(self) -> &'static str {
        match self {
            Self::Side => "Taille",
            Self::Percent => "Pourcentage",
            Self::Weight => "Poids",
        }
    }
}

/// Longest side of the copy, in pixels.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SidePreset {
    Uhd,
    FullHd,
    Hd,
    Post,
    Web,
    Small,
}

impl SidePreset {
    pub fn px(self) -> i32 {
        match self {
            Self::Uhd => 3840,
            Self::FullHd => 1920,
            Self::Hd => 1280,
            Self::Post => 1080,
            Self::Web => 800,
            Self::Small => 480,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Uhd => "3840",
            Self::FullHd => "1920",
            Self::Hd => "1280",
            Self::Post => "1080",
            Self::Web => "800",
            Self::Small => "480",
        }
    }

    pub fn detail(self) -> &'static str {
        match self {
            Self::Uhd => "4K",
            Self::FullHd => "Full HD",
            Self::Hd => "HD",
            Self::Post => "Réseaux",
            Self::Web => "Web",
            Self::Small => "Mini",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PercentPreset {
    P75,
    P50,
    P33,
    P25,
}

impl PercentPreset {
    pub fn percent(self) -> i32 {
        match self {
            Self::P75 => 75,
            Self::P50 => 50,
            Self::P33 => 33,
            Self::P25 => 25,
        }
    }

    pub fn label(self) -> String {
        format!("{} %", self.percent())
    }
}

/// Heaviest copy allowed (decimal units, like the sizes the screen shows).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WeightGoal {
    Kb100,
    Kb200,
    Kb500,
    Mb1,
    Mb2,
}

impl WeightGoal {
    pub fn bytes(self) -> i64 {
        match self {
            Self::Kb100 => 100_000,
            Self::Kb200 => 200_000,
            Self::Kb500 => 500_000,
            Self::Mb1 => 1_000_000,
            Self::Mb2 => 2_000_000,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Kb100 => "100 Ko",
            Self::Kb200 => "200 Ko",
            Self::Kb500 => "500 Ko",
            Self::Mb1 => "1 Mo",
            Self::Mb2 => "2 Mo",
        }
    }
}

/// A shape the photo is cut to, from its centre (`0 × 0` = no crop).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CropRatio {
    None,
    Square,
    Portrait,
    Photo,
    Wide,
    Story,
}

impl CropRatio {
    pub fn w(self) -> i32 {
        match self {
            Self::None => 0,
            Self::Square => 1,
            Self::Portrait => 4,
            Self::Photo => 3,
            Self::Wide => 16,
            Self::Story => 9,
        }
    }

    pub fn h(self) -> i32 {
        match self {
            Self::None => 0,
            Self::Square => 1,
            Self::Portrait => 5,
            Self::Photo => 4,
            Self::Wide => 9,
            Self::Story => 16,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::None => "Libre",
            Self::Square => "1:1",
            Self::Portrait => "4:5",
            Self::Photo => "3:4",
            Self::Wide => "16:9",
            Self::Story => "9:16",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OutFormat {
    Jpeg,
    Png,
    Webp,
}

impl OutFormat {
    pub fn label(self) -> &'static str {
        match self {
            Self::Jpeg => "JPG",
            Self::Png => "PNG",
            Self::Webp => "WebP",
        }
    }

    pub fn ext(self) -> &'static str {
        match self {
            Self::Jpeg => "jpg",
            Self::Png => "png",
            Self::Webp => "webp",
        }
    }

    pub fn mime(self) -> &'static str {
        match self {
            Self::Jpeg => "image/jpeg",
            Self::Png => "image/png",
            Self::Webp => "image/webp",
        }
    }
}

/// `"Identique"` keeps JPG / PNG / WebP; anything else (HEIC, BMP…) becomes JPG (or WebP if
/// transparent).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FormatChoice {
    Same,
    Jpeg,
    Png,
    Webp,
}

impl FormatChoice {
    pub fn label(self) -> &'static str {
        match self {
            Self::Same => "Identique",
            Self::Jpeg => "JPG",
            Self::Png => "PNG",
            Self::Webp => "WebP",
        }
    }

    pub fn format(self) -> Option<OutFormat> {
        match self {
            Self::Same => None,
            Self::Jpeg => Some(OutFormat::Jpeg),
            Self::Png => Some(OutFormat::Png),
            Self::Webp => Some(OutFormat::Webp),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum QualityPreset {
    Best,
    High,
    Medium,
}

impl QualityPreset {
    pub fn quality(self) -> i32 {
        match self {
            Self::Best => 95,
            Self::High => 85,
            Self::Medium => 72,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Best => "Max",
            Self::High => "Haute",
            Self::Medium => "Moyenne",
        }
    }
}

/// User settings for photo resizing.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ResizeSettings {
    pub mode: ResizeMode,
    pub side: SidePreset,
    pub percent: PercentPreset,
    pub weight: WeightGoal,
    pub crop: CropRatio,
    pub format: FormatChoice,
    pub quality: QualityPreset,
    /// Date, phone and place written back into the copy; `false` = strip EXIF.
    pub keep_exif: bool,
}

impl Default for ResizeSettings {
    fn default() -> Self {
        Self {
            mode: ResizeMode::Side,
            side: SidePreset::FullHd,
            percent: PercentPreset::P50,
            weight: WeightGoal::Mb1,
            crop: CropRatio::None,
            format: FormatChoice::Same,
            quality: QualityPreset::High,
            keep_exif: false,
        }
    }
}

/// A part of a picture, in pixels: `left`, `top` and its size.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CropBox {
    pub left: i32,
    pub top: i32,
    pub width: i32,
    pub height: i32,
}

/// Width × height of a picture, as shown (`"1920 × 1080"`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Dims {
    pub width: i32,
    pub height: i32,
}

impl Dims {
    pub fn longest(self) -> i32 {
        self.width.max(self.height)
    }
}

impl fmt::Display for Dims {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{} × {}", self.width, self.height)
    }
}

/// One try of the weight search: these `dims` at this `quality` (ignored for PNG).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Attempt {
    pub dims: Dims,
    pub quality: i32,
}

/// Kotlin `Double.roundToInt()` (half towards +∞).
fn round_f64_i32(x: f64) -> i32 {
    (x + 0.5).floor() as i32
}

/// The centred part of a `width` × `height` picture that has the `crop` shape (the whole picture
/// when `CropRatio::None`).
pub fn crop_box(width: i32, height: i32, crop: CropRatio) -> CropBox {
    if crop == CropRatio::None || width <= 0 || height <= 0 {
        return CropBox {
            left: 0,
            top: 0,
            width: width.max(0),
            height: height.max(0),
        };
    }
    let cw = i64::from(crop.w());
    let ch = i64::from(crop.h());
    if i64::from(width) * ch > i64::from(height) * cw {
        let w = (i64::from(height) * cw / ch).max(1) as i32;
        CropBox {
            left: (width - w) / 2,
            top: 0,
            width: w,
            height,
        }
    } else {
        let h = (i64::from(width) * ch / cw).max(1) as i32;
        CropBox {
            left: 0,
            top: (height - h) / 2,
            width,
            height: h,
        }
    }
}

/// Size of the copy of an upright `source` (EXIF rotation applied) after the crop and the resize.
/// A photo is never made bigger, and never over [`MAX_SIDE`]. In [`ResizeMode::Weight`] it is the
/// size the search starts from.
pub fn target(source: Dims, settings: &ResizeSettings) -> Dims {
    let b = crop_box(source.width, source.height, settings.crop);
    let longest = b.width.max(b.height);
    if longest <= 0 {
        return Dims {
            width: 0,
            height: 0,
        };
    }
    let wanted = match settings.mode {
        ResizeMode::Side => settings.side.px(),
        ResizeMode::Percent => {
            round_f64_i32(f64::from(longest) * f64::from(settings.percent.percent()) / 100.0)
        }
        ResizeMode::Weight => longest,
    };
    let side = wanted.min(longest).min(MAX_SIDE).max(MIN_SIDE.min(longest));
    scaled(
        Dims {
            width: b.width,
            height: b.height,
        },
        side,
    )
}

/// `dims` with its longest side at `side`, the shape kept (each side at least 1 px).
pub fn scaled(dims: Dims, side: i32) -> Dims {
    let longest = dims.longest();
    if longest <= 0 || side >= longest {
        return dims;
    }
    let scale = f64::from(side) / f64::from(longest);
    Dims {
        width: round_f64_i32(f64::from(dims.width) * scale).max(1),
        height: round_f64_i32(f64::from(dims.height) * scale).max(1),
    }
}

/// Longest side to decode an upright `source` at, when the copy is `scale` times the size of its
/// crop: just big enough (a little over, the rest is done by a smooth scale), within
/// [`MAX_DECODE_PIXELS`].
pub fn decode_side(source: Dims, scale: f64) -> i32 {
    let longest = source.longest();
    if longest <= 0 {
        return MAX_SIDE;
    }
    let wanted = (f64::from(longest) * scale.clamp(0.0, 1.0)).ceil() as i32 + 2;
    let area = f64::from(source.width) * f64::from(source.height);
    let by_pixels = if area <= 0.0 {
        longest
    } else {
        (f64::from(longest) * (MAX_DECODE_PIXELS as f64 / area).sqrt()) as i32
    };
    wanted.min(longest).min(by_pixels).max(1)
}

/// Whether the copy keeps the photo's pixels as they are (same size, no crop).
pub fn unchanged(source: Dims, settings: &ResizeSettings) -> bool {
    settings.mode != ResizeMode::Weight && target(source, settings) == source
}

/// The format of the copy of `name`; `has_alpha` = it has see-through pixels.
pub fn format(name: &str, choice: FormatChoice, has_alpha: bool) -> OutFormat {
    if let Some(f) = choice.format() {
        return f;
    }
    match safe_names::extension_of(name).as_str() {
        "png" => OutFormat::Png,
        "webp" => OutFormat::Webp,
        "jpg" | "jpeg" | "jpe" => OutFormat::Jpeg,
        _ => {
            if has_alpha {
                OutFormat::Webp
            } else {
                OutFormat::Jpeg
            }
        }
    }
}

/// In weight mode PNG cannot choose its weight (it is lossless): it only gets smaller with fewer
/// pixels. JPG and WebP play with quality first.
pub fn lossy(fmt: OutFormat) -> bool {
    fmt != OutFormat::Png
}

/// `"Vacances.HEIC"` at `1920 × 1440` → `"Vacances_1920x1440.jpg"`.
pub fn output_name(input_name: &str, dims: Dims, fmt: OutFormat) -> String {
    let sanitized = safe_names::sanitize(input_name, "photo");
    let base = safe_names::base_of(&sanitized);
    safe_names::with_extension(&format!("{base}_{}x{}", dims.width, dims.height), fmt.ext())
}

/// What a `goal` lets the encoder write, once [`WEIGHT_MARGIN`] and `extra_bytes` are taken.
pub fn weight_limit(goal: WeightGoal, extra_bytes: i32) -> i64 {
    (goal.bytes() as f64 * WEIGHT_MARGIN) as i64 - i64::from(extra_bytes)
}

/// The best copy under `limit` bytes. `encode` writes the photo at a size and quality and returns
/// its weight. For each size (starting at `start`, then shrinking longest side by [`SHRINK_STEP`]
/// each round down to [`MIN_SIDE`]), a binary search finds the highest quality in
/// `MIN_QUALITY..=MAX_QUALITY` that fits; the first size where one fits wins. Returns the attempt
/// and its weight, or the smallest try when nothing fits.
pub fn fit<F>(
    start: Dims,
    is_lossy: bool,
    limit: i64,
    max_rounds: usize,
    mut encode: F,
) -> (Attempt, i64)
where
    F: FnMut(Attempt) -> i64,
{
    assert!(max_rounds > 0, "max_rounds must be positive");
    let mut dims = start;
    let mut last: Option<(Attempt, i64)> = None;
    for _ in 0..max_rounds {
        if is_lossy {
            let mut lo = MIN_QUALITY;
            let mut hi = MAX_QUALITY;
            let mut best: Option<(Attempt, i64)> = None;
            while lo <= hi {
                let q = (lo + hi) / 2;
                let attempt = Attempt { dims, quality: q };
                let size = encode(attempt);
                last = Some((attempt, size));
                if size <= limit {
                    best = Some((attempt, size));
                    lo = q + 1;
                } else {
                    hi = q - 1;
                }
            }
            if let Some(found) = best {
                return found;
            }
        } else {
            let attempt = Attempt { dims, quality: 100 };
            let size = encode(attempt);
            last = Some((attempt, size));
            if size <= limit {
                return (attempt, size);
            }
        }
        if dims.longest() <= MIN_SIDE {
            return last.expect("at least one attempt was made");
        }
        let next_side = round_f64_i32(f64::from(dims.longest()) * SHRINK_STEP).max(MIN_SIDE);
        dims = scaled(dims, next_side);
    }
    last.expect("at least one attempt was made")
}

/// `"−62 %"` of `after` against `before`, `0` when the copy is not lighter.
pub fn gain_percent(before: i64, after: i64) -> i32 {
    if before <= 0 || after >= before {
        0
    } else {
        round_f64_i32((before - after) as f64 * 100.0 / before as f64).clamp(0, 100)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const PHOTO: Dims = Dims {
        width: 4032,
        height: 3024,
    };

    fn weight(attempt: Attempt) -> i64 {
        (i64::from(attempt.dims.width) as f64
            * i64::from(attempt.dims.height) as f64
            * (0.02 + f64::from(attempt.quality) / 100.0 * 0.3)) as i64
    }

    #[test]
    fn crop_keeps_the_centre() {
        assert_eq!(
            CropBox {
                left: 504,
                top: 0,
                width: 3024,
                height: 3024,
            },
            crop_box(4032, 3024, CropRatio::Square)
        );
        assert_eq!(
            CropBox {
                left: 0,
                top: 0,
                width: 4032,
                height: 3024,
            },
            crop_box(4032, 3024, CropRatio::None)
        );
        assert_eq!(
            CropBox {
                left: 0,
                top: 378,
                width: 4032,
                height: 2268,
            },
            crop_box(4032, 3024, CropRatio::Wide)
        );
        assert_eq!(
            CropBox {
                left: 0,
                top: 126,
                width: 3024,
                height: 3780,
            },
            crop_box(3024, 4032, CropRatio::Portrait)
        );
        let story = crop_box(4032, 3024, CropRatio::Story);
        assert_eq!(3024, story.height);
        assert_eq!(1701, story.width);
        assert_eq!((4032 - 1701) / 2, story.left);
    }

    #[test]
    fn side_mode_brings_the_longest_side_down() {
        assert_eq!(
            Dims {
                width: 1920,
                height: 1440,
            },
            target(
                PHOTO,
                &ResizeSettings {
                    side: SidePreset::FullHd,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 1440,
                height: 1920,
            },
            target(
                Dims {
                    width: 3024,
                    height: 4032,
                },
                &ResizeSettings {
                    side: SidePreset::FullHd,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 1080,
                height: 1080,
            },
            target(
                PHOTO,
                &ResizeSettings {
                    side: SidePreset::Post,
                    crop: CropRatio::Square,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 1536,
                height: 1920,
            },
            target(
                Dims {
                    width: 3024,
                    height: 4032,
                },
                &ResizeSettings {
                    side: SidePreset::FullHd,
                    crop: CropRatio::Portrait,
                    ..ResizeSettings::default()
                }
            )
        );
    }

    #[test]
    fn never_made_bigger() {
        let small = Dims {
            width: 800,
            height: 600,
        };
        assert_eq!(
            small,
            target(
                small,
                &ResizeSettings {
                    side: SidePreset::Uhd,
                    ..ResizeSettings::default()
                }
            )
        );
        assert!(unchanged(
            small,
            &ResizeSettings {
                side: SidePreset::FullHd,
                ..ResizeSettings::default()
            }
        ));
        assert!(!unchanged(
            small,
            &ResizeSettings {
                side: SidePreset::Small,
                ..ResizeSettings::default()
            }
        ));
        assert!(!unchanged(
            small,
            &ResizeSettings {
                side: SidePreset::FullHd,
                crop: CropRatio::Square,
                ..ResizeSettings::default()
            }
        ));
    }

    #[test]
    fn percent_mode() {
        assert_eq!(
            Dims {
                width: 2016,
                height: 1512,
            },
            target(
                PHOTO,
                &ResizeSettings {
                    mode: ResizeMode::Percent,
                    percent: PercentPreset::P50,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 1008,
                height: 756,
            },
            target(
                PHOTO,
                &ResizeSettings {
                    mode: ResizeMode::Percent,
                    percent: PercentPreset::P25,
                    ..ResizeSettings::default()
                }
            )
        );
    }

    #[test]
    fn caps_at_the_maximum_side() {
        let huge = Dims {
            width: 12000,
            height: 9000,
        };
        assert_eq!(
            Dims {
                width: 4096,
                height: 3072,
            },
            target(
                huge,
                &ResizeSettings {
                    mode: ResizeMode::Percent,
                    percent: PercentPreset::P75,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 4096,
                height: 3072,
            },
            target(
                huge,
                &ResizeSettings {
                    mode: ResizeMode::Weight,
                    ..ResizeSettings::default()
                }
            )
        );
    }

    #[test]
    fn weight_mode_starts_from_the_whole_crop() {
        assert_eq!(
            PHOTO,
            target(
                PHOTO,
                &ResizeSettings {
                    mode: ResizeMode::Weight,
                    ..ResizeSettings::default()
                }
            )
        );
        assert_eq!(
            Dims {
                width: 3024,
                height: 3024,
            },
            target(
                PHOTO,
                &ResizeSettings {
                    mode: ResizeMode::Weight,
                    crop: CropRatio::Square,
                    ..ResizeSettings::default()
                }
            )
        );
        assert!(!unchanged(
            PHOTO,
            &ResizeSettings {
                mode: ResizeMode::Weight,
                ..ResizeSettings::default()
            }
        ));
    }

    #[test]
    fn decode_just_big_enough() {
        assert_eq!(2018, decode_side(PHOTO, 0.5));
        assert_eq!(4032, decode_side(PHOTO, 1.0));
        let big = Dims {
            width: 8160,
            height: 6120,
        };
        let side = decode_side(big, 1.0);
        let h = f64::from(side) * 6120.0 / 8160.0;
        assert!(f64::from(side) * h <= MAX_DECODE_PIXELS as f64);
        assert!(side > 5000);
    }

    #[test]
    fn formats() {
        assert_eq!(
            OutFormat::Jpeg,
            format("IMG.JPG", FormatChoice::Same, false)
        );
        assert_eq!(
            OutFormat::Png,
            format("capture.png", FormatChoice::Same, false)
        );
        assert_eq!(OutFormat::Webp, format("a.webp", FormatChoice::Same, false));
        assert_eq!(
            OutFormat::Jpeg,
            format("Vacances.HEIC", FormatChoice::Same, false)
        );
        assert_eq!(
            OutFormat::Webp,
            format("logo.bmp", FormatChoice::Same, true)
        );
        assert_eq!(OutFormat::Png, format("IMG.JPG", FormatChoice::Png, false));
        assert!(!lossy(OutFormat::Png));
        assert!(lossy(OutFormat::Webp));
    }

    #[test]
    fn names() {
        assert_eq!(
            "Vacances_1920x1440.jpg",
            output_name(
                "Vacances.HEIC",
                Dims {
                    width: 1920,
                    height: 1440,
                },
                OutFormat::Jpeg
            )
        );
        assert_eq!(
            "photo_10x10.png",
            output_name(
                "",
                Dims {
                    width: 10,
                    height: 10,
                },
                OutFormat::Png
            )
        );
        assert_eq!(
            "_etc_passwd_800x600.webp",
            output_name(
                "../etc/passwd",
                Dims {
                    width: 800,
                    height: 600,
                },
                OutFormat::Webp
            )
        );
        let long = output_name(
            &format!("{}.jpg", "a".repeat(300)),
            Dims {
                width: 1,
                height: 1,
            },
            OutFormat::Jpeg,
        );
        assert!(long.chars().count() <= 120);
    }

    #[test]
    fn weight_search_takes_the_best_quality_first() {
        let limit = 2_500_000;
        let (attempt, size) = fit(PHOTO, true, limit, 30, weight);
        assert!(size <= limit);
        assert_eq!(PHOTO, attempt.dims);
        assert!(
            weight(Attempt {
                quality: attempt.quality + 1,
                ..attempt
            }) > limit
        );
    }

    #[test]
    fn weight_search_shrinks_when_no_quality_fits() {
        let limit = 100_000;
        let (attempt, size) = fit(PHOTO, true, limit, 30, weight);
        assert!(size <= limit);
        assert!(attempt.dims.width < 4032);
        assert!(
            (f64::from(attempt.dims.width) / f64::from(attempt.dims.height) - 4032.0 / 3024.0)
                .abs()
                < 0.01
        );
    }

    #[test]
    fn png_only_shrinks() {
        let mut tries = Vec::new();
        let (attempt, size) = fit(
            Dims {
                width: 2000,
                height: 1000,
            },
            false,
            200_000,
            30,
            |a| {
                tries.push(a);
                i64::from(a.dims.width) * i64::from(a.dims.height) / 2
            },
        );
        assert!(size <= 200_000);
        assert!(tries.iter().all(|t| t.quality == 100));
        assert!(attempt.dims.width < 2000);
    }

    #[test]
    fn impossible_goal_ends_on_the_smallest_try() {
        let (attempt, size) = fit(
            Dims {
                width: 400,
                height: 300,
            },
            true,
            10,
            30,
            |_| 1_000,
        );
        assert!(size > 10);
        assert!(attempt.dims.longest() <= MIN_SIDE);
    }

    #[test]
    fn gain() {
        assert_eq!(75, gain_percent(4_000_000, 1_000_000));
        assert_eq!(0, gain_percent(1_000, 2_000));
        assert_eq!(0, gain_percent(0, 0));
        assert_eq!(
            1_000_000 * 97 / 100 - 300,
            weight_limit(WeightGoal::Mb1, 300)
        );
    }
}
