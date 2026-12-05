//! WhatsApp sticker pack rules, variant planning, frame subsampling, and validation,
//! mirroring `core/sticker/StickerRules.kt`.

use super::cutout::DEFAULT_TOLERANCE;
use gulp_foundation::GulpError;

pub const SIZE: u32 = 512;
pub const TRAY_SIZE: u32 = 96;
pub const STATIC_MAX_BYTES: usize = 100 * 1024;
pub const ANIMATED_MAX_BYTES: usize = 500 * 1024;
pub const TRAY_MAX_BYTES: usize = 50 * 1024;
pub const MIN_STICKERS: usize = 3;
pub const MAX_STICKERS: usize = 30;
pub const MAX_ANIMATED_MS: u64 = 10_000;
pub const MIN_FRAME_MS: u32 = 8;
pub const NAME_MAX: usize = 128;

pub const SOURCE_FPS: u32 = 12;
pub const DEFAULT_CLIP_MS: i64 = 3_000;
pub const CLIP_CHOICES: [i64; 3] = [1_000, 2_000, 3_000];

pub const PUBLISHER: &str = "Gulp";
pub const DEFAULT_NAME: &str = "Mes stickers Gulp";
pub const EMOJIS: [&str; 8] = ["😂", "❤️", "😍", "🔥", "👍", "😎", "😭", "🎉"];
pub const DEFAULT_EMOJI: &str = EMOJIS[0];
pub const TRAY_FILE: &str = "tray.png";

pub const STATIC_QUALITIES: [u8; 9] = [92, 85, 75, 65, 55, 45, 35, 25, 15];

/// `(fps, quality)` compression ladder for animated stickers.
pub const ANIMATED_LADDER: [(u32, u8); 24] = [
    (12, 70),
    (12, 55),
    (12, 40),
    (12, 28),
    (10, 70),
    (10, 55),
    (10, 40),
    (10, 28),
    (8, 70),
    (8, 55),
    (8, 40),
    (8, 28),
    (6, 70),
    (6, 55),
    (6, 40),
    (6, 28),
    (5, 70),
    (5, 55),
    (5, 40),
    (5, 28),
    (4, 70),
    (4, 55),
    (4, 40),
    (4, 28),
];

/// Outline shape of a 512 px sticker.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StickerShape {
    Square,
    Rounded,
    Round,
    Heart,
    Star,
}

impl StickerShape {
    pub const fn label(self) -> &'static str {
        match self {
            Self::Square => "Carré",
            Self::Rounded => "Arrondi",
            Self::Round => "Rond",
            Self::Heart => "Cœur",
            Self::Star => "Étoile",
        }
    }
}

/// White border thickness around a sticker.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StickerOutline {
    None,
    Thin,
    Thick,
}

impl StickerOutline {
    pub const fn label(self) -> &'static str {
        match self {
            Self::None => "Aucun",
            Self::Thin => "Fin",
            Self::Thick => "Épais",
        }
    }

    pub const fn px(self) -> u32 {
        match self {
            Self::None => 0,
            Self::Thin => 7,
            Self::Thick => 14,
        }
    }
}

/// Styling options shared across a sticker pack.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StickerStyle {
    pub shape: StickerShape,
    pub outline: StickerOutline,
    pub text: String,
    pub text_on_top: bool,
    pub cutout: bool,
    pub tolerance: i32,
    pub mirror: bool,
}

impl Default for StickerStyle {
    fn default() -> Self {
        Self {
            shape: StickerShape::Rounded,
            outline: StickerOutline::Thick,
            text: String::new(),
            text_on_top: false,
            cutout: false,
            tolerance: DEFAULT_TOLERANCE,
            mirror: false,
        }
    }
}

impl StickerStyle {
    pub fn has_text(&self) -> bool {
        !self.text.trim().is_empty()
    }
}

/// Variant used to pad packs with fewer than [`MIN_STICKERS`] source images.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StickerVariant {
    Normal,
    Mirror,
    Tilt,
    NoText,
    Reverse,
}

/// Video clip selection (`start_ms`, `length_ms`, `boomerang`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct StickerClip {
    pub start_ms: i64,
    pub length_ms: i64,
    pub boomerang: bool,
}

impl Default for StickerClip {
    fn default() -> Self {
        Self {
            start_ms: 0,
            length_ms: DEFAULT_CLIP_MS,
            boomerang: false,
        }
    }
}

/// Plans `(source_index, variant)` pairs for a pack of `count` inputs (`1..=MAX_STICKERS`),
/// padding up to [`MIN_STICKERS`] when `count < 3`.
pub fn plan(
    count: usize,
    has_text: bool,
    animated: bool,
) -> Result<Vec<(usize, StickerVariant)>, GulpError> {
    if !(1..=MAX_STICKERS).contains(&count) {
        return Err(GulpError::InvalidInput(format!(
            "1 à {MAX_STICKERS} images"
        )));
    }
    let mut base: Vec<(usize, StickerVariant)> =
        (0..count).map(|i| (i, StickerVariant::Normal)).collect();
    if count >= MIN_STICKERS {
        return Ok(base);
    }
    let third = if has_text {
        StickerVariant::NoText
    } else if animated {
        StickerVariant::Reverse
    } else {
        StickerVariant::Tilt
    };
    if count == 2 {
        base.push((0, StickerVariant::Mirror));
    } else {
        base.push((0, StickerVariant::Mirror));
        base.push((0, third));
    }
    Ok(base)
}

/// Evenly thinned indices of `count` frames sampled at `from_fps` down to `to_fps`.
pub fn subsample(count: usize, from_fps: u32, to_fps: u32) -> Vec<usize> {
    if count == 0 {
        return Vec::new();
    }
    if to_fps >= from_fps {
        return (0..count).collect();
    }
    let kept = 1usize.max(((count as u64) * u64::from(to_fps) / u64::from(from_fps)) as usize);
    let mut out = Vec::with_capacity(kept);
    for k in 0..kept {
        let idx = (((k as u64) * u64::from(from_fps) / u64::from(to_fps)) as usize).min(count - 1);
        if out.last().copied() != Some(idx) {
            out.push(idx);
        }
    }
    out
}

/// Applies `reverse` and/or `boomerang` (without repeating the endpoints) to frame indices.
pub fn order(indices: &[usize], boomerang: bool, reverse: bool) -> Vec<usize> {
    let mut base: Vec<usize> = if reverse {
        indices.iter().rev().copied().collect()
    } else {
        indices.to_vec()
    };
    if !boomerang || base.len() < 3 {
        return base;
    }
    let middle_rev: Vec<usize> = base[1..base.len() - 1].iter().rev().copied().collect();
    base.extend(middle_rev);
    base
}

/// Frame duration in ms for `fps`, at least [`MIN_FRAME_MS`].
pub fn frame_ms(fps: u32) -> u32 {
    let f = fps.max(1);
    let ms = ((1000.0 / f64::from(f)) + 0.5).floor() as u32;
    MIN_FRAME_MS.max(ms)
}

/// Clamps `clip` to a source of `duration_ms` (`200ms..=min(3000ms, max(200ms, duration_ms))`).
pub fn clamp(clip: StickerClip, duration_ms: i64) -> StickerClip {
    let max_len = DEFAULT_CLIP_MS.min(200i64.max(duration_ms));
    let length = clip.length_ms.clamp(200, max_len);
    let start = clip.start_ms.clamp(0, 0i64.max(duration_ms - length));
    StickerClip {
        start_ms: start,
        length_ms: length,
        ..clip
    }
}

/// Empty border around the sticker picture in pixels of the 512 px canvas.
pub const fn margin(style: &StickerStyle) -> u32 {
    let px = style.outline.px();
    if px > 0 {
        px + 3
    } else if matches!(style.shape, StickerShape::Square) && !style.cutout {
        0
    } else {
        2
    }
}

/// Maps a normalized touch `(x, y)` on a rendered sticker back to `(u, v)` on its source image,
/// or `None` if outside the picture or on a [`StickerVariant::Tilt`] sticker.
pub fn to_source(
    style: &StickerStyle,
    variant: StickerVariant,
    x: f32,
    y: f32,
) -> Option<(f32, f32)> {
    if variant == StickerVariant::Tilt {
        return None;
    }
    let m = margin(style) as f32 / SIZE as f32;
    let span = 1.0 - 2.0 * m;
    let mut u = (x - m) / span;
    let v = (y - m) / span;
    if !(0.0..=1.0).contains(&u) || !(0.0..=1.0).contains(&v) {
        return None;
    }
    if style.mirror != (variant == StickerVariant::Mirror) {
        u = 1.0 - u;
    }
    Some((u, v))
}

/// Whether `bytes` satisfies WhatsApp's static (100 KiB) or animated (500 KiB) size cap.
pub const fn fits(bytes: usize, animated: bool) -> bool {
    bytes
        <= if animated {
            ANIMATED_MAX_BYTES
        } else {
            STATIC_MAX_BYTES
        }
}

/// Cleans a pack name into one line of at most [`NAME_MAX`] characters, defaulting to [`DEFAULT_NAME`].
pub fn pack_name(input: &str) -> String {
    let replaced: String = input
        .chars()
        .map(|c| if c.is_control() { ' ' } else { c })
        .collect();
    let collapsed = replaced.split_whitespace().collect::<Vec<_>>().join(" ");
    let truncated: String = collapsed.chars().take(NAME_MAX).collect();
    let trimmed = truncated.trim();
    if trimmed.is_empty() {
        DEFAULT_NAME.to_string()
    } else {
        trimmed.to_string()
    }
}

/// Builds a WhatsApp-safe pack ID (`gulp_<millis_base36>_<salt_base36>`).
pub fn pack_id(millis: i64, salt: i32) -> String {
    let millis_str = to_radix36(millis);
    let salt_pos = i64::from(salt & 0x7FFF_FFFF);
    let salt_str = to_radix36(salt_pos);
    format!("gulp_{millis_str}_{salt_str}")
}

fn to_radix36(mut value: i64) -> String {
    const DIGITS: &[u8; 36] = b"0123456789abcdefghijklmnopqrstuvwxyz";
    if value == 0 {
        return "0".to_string();
    }
    let negative = value < 0;
    let mut mag = value.unsigned_abs();
    let mut buf = Vec::new();
    while mag > 0 {
        buf.push(DIGITS[(mag % 36) as usize] as char);
        mag /= 36;
    }
    if negative {
        buf.push('-');
    }
    buf.reverse();
    let _ = &mut value;
    buf.into_iter().collect()
}

/// Validates a pack identifier generated by [`pack_id`] (`6..=64` ASCII `[A-Za-z0-9_]` starting with `"gulp_"`).
pub fn is_pack_id(id: Option<&str>) -> bool {
    let Some(s) = id else {
        return false;
    };
    (6..=64).contains(&s.len())
        && s.starts_with("gulp_")
        && s.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
}

/// Validates a sticker or tray asset filename (`"tray.png"` or `"01.webp"`..`"99.webp"`).
pub fn is_asset_name(name: Option<&str>) -> bool {
    let Some(s) = name else {
        return false;
    };
    if s == TRAY_FILE {
        return true;
    }
    let b = s.as_bytes();
    b.len() == 7 && b[0].is_ascii_digit() && b[1].is_ascii_digit() && &b[2..] == b".webp"
}

/// Formats a zero-based sticker index as `"01.webp"`, `"30.webp"`, etc.
pub fn sticker_file(index: usize) -> String {
    format!("{:02}.webp", index + 1)
}

/// French count label: `"3 stickers"`, `"1 sticker animé"`, etc.
pub fn count_text(count: usize, animated: bool) -> String {
    let noun = if count > 1 { "stickers" } else { "sticker" };
    let kind = if animated {
        if count > 1 {
            " animés"
        } else {
            " animé"
        }
    } else {
        ""
    };
    format!("{count} {noun}{kind}")
}

/// Rounded KiB label (`(bytes + 512) / 1024`), e.g. `"45 Ko"`.
pub fn kilo_text(bytes: usize) -> String {
    format!("{} Ko", (bytes + 512) / 1024)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::sticker_webp::{cutout, gif_info};
    use base64::{engine::general_purpose::STANDARD, Engine as _};

    #[test]
    fn a_pack_always_has_at_least_three_stickers() {
        assert_eq!(
            vec![
                (0, StickerVariant::Normal),
                (0, StickerVariant::Mirror),
                (0, StickerVariant::Tilt),
            ],
            plan(1, false, false).unwrap()
        );
        assert_eq!(StickerVariant::NoText, plan(1, true, false).unwrap()[2].1);
        assert_eq!(StickerVariant::Reverse, plan(1, false, true).unwrap()[2].1);
        assert_eq!(
            vec![
                (0, StickerVariant::Normal),
                (1, StickerVariant::Normal),
                (0, StickerVariant::Mirror),
            ],
            plan(2, false, false).unwrap()
        );
        assert_eq!(
            (0..7)
                .map(|i| (i, StickerVariant::Normal))
                .collect::<Vec<_>>(),
            plan(7, true, false).unwrap()
        );
        assert_eq!(30, plan(30, false, false).unwrap().len());
        assert!(plan(31, false, false).is_err());
        assert!(plan(0, false, false).is_err());
    }

    #[test]
    fn frames_are_thinned_evenly() {
        assert_eq!((0..36).collect::<Vec<_>>(), subsample(36, 12, 12));
        assert_eq!(vec![0, 2, 4, 6, 8, 10], subsample(12, 12, 6));
        assert_eq!(24, subsample(36, 12, 8).len());
        assert_eq!(vec![0], subsample(1, 12, 4));
        assert!(subsample(0, 12, 4).is_empty());
        assert!(subsample(36, 12, 5).into_iter().all(|i| i < 36));
    }

    #[test]
    fn boomerang_and_reverse() {
        assert_eq!(vec![0, 1, 2, 3, 2, 1], order(&[0, 1, 2, 3], true, false));
        assert_eq!(vec![3, 2, 1, 0], order(&[0, 1, 2, 3], false, true));
        assert_eq!(vec![0, 1], order(&[0, 1], true, false));
    }

    #[test]
    fn animations_stay_inside_whatsapp_limits() {
        assert_eq!(83, frame_ms(12));
        assert_eq!(250, frame_ms(4));
        assert!(frame_ms(1000) >= MIN_FRAME_MS);
        let frames = order(&subsample(37, 12, 12), true, false).len() as u64;
        assert!(frames * u64::from(frame_ms(12)) <= MAX_ANIMATED_MS);
        assert_eq!((12, 70), ANIMATED_LADDER[0]);
        assert!(fits(100 * 1024, false));
        assert!(!fits(100 * 1024 + 1, false));
        assert!(fits(500 * 1024, true));
    }

    #[test]
    fn clips_stay_inside_the_file() {
        assert_eq!(
            StickerClip {
                start_ms: 0,
                length_ms: 3_000,
                boomerang: false
            },
            clamp(
                StickerClip {
                    start_ms: 0,
                    length_ms: 3_000,
                    boomerang: false
                },
                60_000
            )
        );
        assert_eq!(
            StickerClip {
                start_ms: 0,
                length_ms: 1_500,
                boomerang: false
            },
            clamp(
                StickerClip {
                    start_ms: 0,
                    length_ms: 3_000,
                    boomerang: false
                },
                1_500
            )
        );
        assert_eq!(
            StickerClip {
                start_ms: 57_000,
                length_ms: 3_000,
                boomerang: false
            },
            clamp(
                StickerClip {
                    start_ms: 59_000,
                    length_ms: 3_000,
                    boomerang: false
                },
                60_000
            )
        );
        assert_eq!(
            StickerClip {
                start_ms: 0,
                length_ms: 3_000,
                boomerang: false
            },
            clamp(
                StickerClip {
                    start_ms: -5,
                    length_ms: 9_000,
                    boomerang: false
                },
                60_000
            )
        );
        assert_eq!(
            200,
            clamp(
                StickerClip {
                    start_ms: 0,
                    length_ms: 10,
                    boomerang: false
                },
                60_000
            )
            .length_ms
        );
    }

    #[test]
    fn names_and_ids() {
        assert_eq!(DEFAULT_NAME, pack_name("   "));
        assert_eq!("Les potes du lycée", pack_name("  Les potes\n du   lycée "));
        assert_eq!(128, pack_name(&"a".repeat(300)).chars().count());
        let id = pack_id(1_760_000_000_000, -42);
        assert!(is_pack_id(Some(&id)), "bad id: {id}");
        assert!(!is_pack_id(Some("../gulp_x")));
        assert!(!is_pack_id(Some(".tmp-gulp_abc")));
        assert!(!is_pack_id(Some("gulp_é1")));
        assert!(!is_pack_id(None));
        assert_eq!("01.webp", sticker_file(0));
        assert_eq!("30.webp", sticker_file(29));
        assert!(is_asset_name(Some("07.webp")));
        assert!(is_asset_name(Some("tray.png")));
        assert!(!is_asset_name(Some("../pack.json")));
        assert!(!is_asset_name(Some("pack.json")));
        assert_eq!("3 stickers", count_text(3, false));
        assert_eq!("1 sticker animé", count_text(1, true));
        assert_eq!("45 Ko", kilo_text(45 * 1024));
    }

    #[test]
    fn gif_length() {
        let gif = STANDARD.decode(
            "R0lGODlhBAAEAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQABQAAACwAAAAABAAEAAAICQABCBxIsCCAgAAh+QQBAQABACwAAAAABAAEAIEA/wAAAAAAAAAAAAAICQABCBxIsCCAgAAh+QQBFAABACwAAAAABAAEAIEAAP8AAAAAAAAAAAAICQABCBxIsCCAgAA7",
        ).unwrap();
        assert_eq!(
            Some(gif_info::GifInfo {
                width: 4,
                height: 4,
                frames: 3,
                duration_ms: 350
            }),
            gif_info::read(&gif)
        );
        assert_eq!(None, gif_info::read(b"GIF89a"));
        assert_eq!(None, gif_info::read(&[0u8; 40]));
    }

    #[test]
    fn magic_wand_takes_the_plain_background_only() {
        let w = 6;
        let white = 0xFFFF_FFFFu32;
        let red = 0xFFE0_1010u32;
        let mut pixels = vec![white; 36];
        for idx in [14, 15, 20, 21] {
            pixels[idx] = red;
        }
        pixels[0] = 0xFFF4_F4F4;
        let removed = cutout::mask(&pixels, w, w, DEFAULT_TOLERANCE, true, &[]).unwrap();
        assert_eq!(32, removed.iter().filter(|&&b| b).count());
        for idx in [14, 15, 20, 21] {
            assert!(!removed[idx]);
        }

        cutout::apply(&mut pixels, w, w, &removed);
        assert_eq!(0, pixels[0]);
        assert_eq!(0x7F, pixels[14] >> 24);
        assert_eq!(red & 0x00FF_FFFF, pixels[14] & 0x00FF_FFFF);
    }

    #[test]
    fn magic_wand_from_a_touch_only() {
        let w = 4;
        let pixels: Vec<u32> = (0..16)
            .map(|i| if i % w < 2 { 0xFF00_00FF } else { 0xFF00_FF00 })
            .collect();
        let removed = cutout::mask(&pixels, w, w, DEFAULT_TOLERANCE, false, &[(3, 0)]).unwrap();
        assert_eq!(8, removed.iter().filter(|&&b| b).count());
        assert!(removed[3]);
        assert!(!removed[0]);
        assert_eq!(0.5, cutout::share(&removed));
        assert_eq!(
            0,
            cutout::mask(&pixels, w, w, DEFAULT_TOLERANCE, false, &[(9, 9)])
                .unwrap()
                .iter()
                .filter(|&&b| b)
                .count()
        );
    }

    #[test]
    fn colour_closeness() {
        assert!(cutout::close(0xFF80_8080, 0xFF8A_7A80, 10));
        assert!(!cutout::close(0xFF80_8080, 0xFF80_9580, 10));
        assert!(cutout::close(0x00FF_0000, 0x0000_0000, 0));
        assert!(!cutout::close(0x0000_0000, 0xFF00_0000, 40));
    }

    #[test]
    fn touches_land_on_the_source_picture() {
        let plain = StickerStyle {
            shape: StickerShape::Square,
            outline: StickerOutline::None,
            ..StickerStyle::default()
        };
        assert_eq!(0, margin(&plain));
        assert_eq!(
            Some((0.25, 0.5)),
            to_source(&plain, StickerVariant::Normal, 0.25, 0.5)
        );
        assert_eq!(
            Some((0.75, 0.5)),
            to_source(&plain, StickerVariant::Mirror, 0.25, 0.5)
        );
        let mirrored_plain = StickerStyle {
            mirror: true,
            ..plain
        };
        assert_eq!(
            Some((0.25, 0.5)),
            to_source(&mirrored_plain, StickerVariant::Mirror, 0.25, 0.5)
        );
        let outlined = StickerStyle {
            outline: StickerOutline::Thick,
            ..StickerStyle::default()
        };
        assert_eq!(17, margin(&outlined));
        assert_eq!(
            None,
            to_source(&outlined, StickerVariant::Normal, 0.01, 0.5)
        );
        assert_eq!(None, to_source(&outlined, StickerVariant::Tilt, 0.5, 0.5));
        let (u, v) = to_source(&outlined, StickerVariant::Normal, 0.5, 0.5).unwrap();
        assert!((u - 0.5).abs() <= 0.001);
        assert!((v - 0.5).abs() <= 0.001);
    }
}
