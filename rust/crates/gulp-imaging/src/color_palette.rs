//! Pipette colour maths (`ColorMath`, `KeptColors`) and median-cut palette extraction
//! (`PaletteExtractor`), mirroring `core/colors/`.
//!
//! A single colour is a `u32` `0xRRGGBB` (alpha ignored); pixel buffers are `0xAARRGGBB`.

/// One way to write a colour, as shown and copied by the tool (`"HEX"` → `"#E4572E"`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ColorFormat {
    pub label: String,
    pub value: String,
}

/// Kotlin `Float.roundToInt()` (half towards +∞).
fn round_i32(x: f32) -> i32 {
    (x + 0.5).floor() as i32
}

pub fn red(rgb: u32) -> u32 {
    (rgb >> 16) & 0xFF
}

pub fn green(rgb: u32) -> u32 {
    (rgb >> 8) & 0xFF
}

pub fn blue(rgb: u32) -> u32 {
    rgb & 0xFF
}

/// Packs clamped channels into `0xRRGGBB`.
pub fn rgb(r: i64, g: i64, b: i64) -> u32 {
    ((r.clamp(0, 255) as u32) << 16) | ((g.clamp(0, 255) as u32) << 8) | b.clamp(0, 255) as u32
}

/// `"#E4572E"`.
pub fn hex(rgb: u32) -> String {
    format!("#{:06X}", rgb & 0xFFFFFF)
}

/// `"#e4572e"`, `"E4572E"`, `"#e52"` or `"0xFFE4572E"` → the colour; `None` when it is not one.
pub fn parse_hex(text: &str) -> Option<u32> {
    let t = text.trim();
    let mut s: String = t.strip_prefix('#').unwrap_or(t).to_string();
    if s.len() >= 2 && s[..2].eq_ignore_ascii_case("0x") {
        s = s[2..].to_string();
    }
    if s.chars().count() == 8 {
        s = s.chars().skip(2).collect();
    }
    if s.chars().count() == 3 {
        s = s.chars().flat_map(|c| [c, c]).collect();
    }
    if s.chars().count() != 6 || s.chars().any(|c| !c.is_ascii_hexdigit()) {
        return None;
    }
    u32::from_str_radix(&s, 16).ok()
}

fn channels(rgb: u32) -> (f32, f32, f32) {
    (
        red(rgb) as f32 / 255.0,
        green(rgb) as f32 / 255.0,
        blue(rgb) as f32 / 255.0,
    )
}

fn hue(r: f32, g: f32, b: f32, hi: f32, d: f32) -> i32 {
    if d == 0.0 {
        return 0;
    }
    let h = if hi == r {
        60.0 * (((g - b) / d) % 6.0)
    } else if hi == g {
        60.0 * ((b - r) / d + 2.0)
    } else {
        60.0 * ((r - g) / d + 4.0)
    };
    round_i32(h + 360.0) % 360
}

/// Hue 0‥359, saturation and lightness 0‥100 (CSS hsl).
pub fn hsl(rgb: u32) -> [i32; 3] {
    let (r, g, b) = channels(rgb);
    let hi = r.max(g.max(b));
    let lo = r.min(g.min(b));
    let l = (hi + lo) / 2.0;
    let d = hi - lo;
    let s = if d == 0.0 {
        0.0
    } else {
        d / (1.0 - (2.0 * l - 1.0).abs())
    };
    [
        hue(r, g, b, hi, d),
        round_i32(s * 100.0),
        round_i32(l * 100.0),
    ]
}

/// Hue 0‥359, saturation and value 0‥100.
pub fn hsv(rgb: u32) -> [i32; 3] {
    let (r, g, b) = channels(rgb);
    let hi = r.max(g.max(b));
    let d = hi - r.min(g.min(b));
    let s = if hi == 0.0 { 0.0 } else { d / hi };
    [
        hue(r, g, b, hi, d),
        round_i32(s * 100.0),
        round_i32(hi * 100.0),
    ]
}

/// Cyan, magenta, yellow, black in percent (the printer's CMJN).
pub fn cmyk(rgb: u32) -> [i32; 4] {
    let (r, g, b) = channels(rgb);
    let k = 1.0 - r.max(g.max(b));
    if k >= 1.0 {
        return [0, 0, 0, 100];
    }
    let part = |c: f32| round_i32((1.0 - c - k) / (1.0 - k) * 100.0);
    [part(r), part(g), part(b), round_i32(k * 100.0)]
}

/// WCAG relative luminance, 0 (black) ‥ 1 (white).
pub fn luminance(rgb: u32) -> f64 {
    let lin = |c: u32| {
        let v = c as f64 / 255.0;
        if v <= 0.03928 {
            v / 12.92
        } else {
            ((v + 0.055) / 1.055).powf(2.4)
        }
    };
    0.2126 * lin(red(rgb)) + 0.7152 * lin(green(rgb)) + 0.0722 * lin(blue(rgb))
}

/// WCAG contrast ratio between two colours, 1 ‥ 21.
pub fn contrast(a: u32, b: u32) -> f64 {
    let la = luminance(a);
    let lb = luminance(b);
    (la.max(lb) + 0.05) / (la.min(lb) + 0.05)
}

/// True when white text reads better than black on `rgb`.
pub fn wants_white_text(rgb: u32) -> bool {
    contrast(rgb, 0xFFFFFF) >= contrast(rgb, 0x000000)
}

/// The ways the tool writes a colour, in the order of the screen.
pub fn formats(rgb: u32) -> Vec<ColorFormat> {
    let [h, s, l] = hsl(rgb);
    let c = cmyk(rgb);
    let f = |label: &str, value: String| ColorFormat {
        label: label.to_string(),
        value,
    };
    vec![
        f("HEX", hex(rgb)),
        f(
            "RVB",
            format!("rgb({}, {}, {})", red(rgb), green(rgb), blue(rgb)),
        ),
        f("TSL", format!("hsl({h}, {s}%, {l}%)")),
        f(
            "CMJN",
            format!("{} %, {} %, {} %, {} %", c[0], c[1], c[2], c[3]),
        ),
    ]
}

/// Squared "redmean" distance: cheap, and closer to the eye than plain RGB.
pub fn distance(a: u32, b: u32) -> i32 {
    let (ra, rb) = (red(a) as i32, red(b) as i32);
    let rm = (ra + rb) / 2;
    let dr = ra - rb;
    let dg = green(a) as i32 - green(b) as i32;
    let db = blue(a) as i32 - blue(b) as i32;
    (((512 + rm) * dr * dr) >> 8) + 4 * dg * dg + (((767 - rm) * db * db) >> 8)
}

/// Everyday French name of the nearest colour of the table ("Rouge tomate", "Bleu ciel"…).
pub fn name(rgb: u32) -> &'static str {
    let mut best = NAMES[0];
    let mut best_d = distance(best.1, rgb);
    for &(n, c) in &NAMES[1..] {
        let d = distance(c, rgb);
        if d < best_d {
            best = (n, c);
            best_d = d;
        }
    }
    best.0
}

/// The average colour of the pixels within `radius` of (`x`, `y`) in `pixels` (ARGB,
/// `width` × `height`). Transparent pixels (alpha < 128) are left out; all transparent → white.
pub fn sample_average(pixels: &[u32], width: i32, height: i32, x: i32, y: i32, radius: i32) -> u32 {
    let (mut r, mut g, mut b, mut n) = (0i64, 0i64, 0i64, 0i64);
    for yy in (y - radius).max(0)..=(y + radius).min(height - 1) {
        for xx in (x - radius).max(0)..=(x + radius).min(width - 1) {
            let p = pixels[(yy * width + xx) as usize];
            if (p >> 24) < 128 {
                continue;
            }
            r += red(p) as i64;
            g += green(p) as i64;
            b += blue(p) as i64;
            n += 1;
        }
    }
    if n == 0 {
        return 0xFFFFFF;
    }
    rgb((r + n / 2) / n, (g + n / 2) / n, (b + n / 2) / n)
}

const NAMES: [(&str, u32); 40] = [
    ("Noir", 0x000000),
    ("Gris anthracite", 0x303030),
    ("Gris", 0x808080),
    ("Gris clair", 0xC8C8C8),
    ("Blanc", 0xFFFFFF),
    ("Blanc cassé", 0xF4F0E6),
    ("Beige", 0xE8D5B0),
    ("Sable", 0xD8B98A),
    ("Marron", 0x7B4A24),
    ("Chocolat", 0x4A2C1A),
    ("Caramel", 0xB5702D),
    ("Rouge", 0xE02020),
    ("Rouge tomate", 0xE4572E),
    ("Bordeaux", 0x7A1F2B),
    ("Rose", 0xF27BA5),
    ("Rose pâle", 0xF8C8D4),
    ("Fuchsia", 0xD5268F),
    ("Corail", 0xFF7F66),
    ("Saumon", 0xF4A08C),
    ("Orange", 0xFF8A1F),
    ("Abricot", 0xF7B267),
    ("Jaune", 0xFFD60A),
    ("Jaune moutarde", 0xC9A227),
    ("Crème", 0xFFF4C8),
    ("Vert citron", 0xB5E61D),
    ("Vert", 0x2EA043),
    ("Vert sapin", 0x1E5631),
    ("Vert olive", 0x7A7A2E),
    ("Vert d'eau", 0xA8E0C8),
    ("Menthe", 0x5BD6A6),
    ("Turquoise", 0x1BC6C2),
    ("Bleu canard", 0x0F6E74),
    ("Bleu ciel", 0x7EC8F2),
    ("Bleu", 0x2F6FDE),
    ("Bleu marine", 0x1B2A4A),
    ("Bleu nuit", 0x0E1A33),
    ("Indigo", 0x4B3FA6),
    ("Violet", 0x8E44C4),
    ("Lavande", 0xB9A7E8),
    ("Prune", 0x5E2750),
];

/// The colours the user kept, newest first, as saved in the preferences (`"E4572E,2F6FDE"`).
pub mod kept_colors {
    use super::{hex, parse_hex};

    pub const MAX: usize = 12;

    pub fn decode(text: Option<&str>) -> Vec<u32> {
        let mut out: Vec<u32> = Vec::new();
        for c in text.unwrap_or("").split(',').filter_map(parse_hex) {
            if !out.contains(&c) {
                out.push(c);
            }
        }
        out.truncate(MAX);
        out
    }

    pub fn encode(colors: &[u32]) -> String {
        colors
            .iter()
            .map(|&c| hex(c)[1..].to_string())
            .collect::<Vec<_>>()
            .join(",")
    }

    /// `rgb` put first (moved there when already kept), the oldest dropped past [`MAX`].
    pub fn add(colors: &[u32], rgb: u32) -> Vec<u32> {
        let c = rgb & 0xFFFFFF;
        let mut out = vec![c];
        out.extend(colors.iter().copied().filter(|&x| x != c));
        out.truncate(MAX);
        out
    }

    pub fn remove(colors: &[u32], rgb: u32) -> Vec<u32> {
        let c = rgb & 0xFFFFFF;
        colors.iter().copied().filter(|&x| x != c).collect()
    }
}

/// One colour of a photo's palette: `rgb`, its `share` of the photo (0‥1), and where it shows
/// best (`x`, `y` from 0 to 1, the pixel nearest to it).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Swatch {
    pub rgb: u32,
    pub share: f32,
    pub x: f32,
    pub y: f32,
}

pub const DEFAULT_COUNT: usize = 6;

/// Look-alike colours closer than this ([`distance`]) are one colour of the palette.
const MERGE_DISTANCE: i32 = 2_600;
const BINS: usize = 32 * 32 * 32;

struct Cell {
    bins: Vec<usize>,
    population: i64,
    range: i32,
    channel: usize,
}

fn channel_of(bin: usize, channel: usize) -> i32 {
    match channel {
        0 => ((bin >> 10) & 31) as i32,
        1 => ((bin >> 5) & 31) as i32,
        _ => (bin & 31) as i32,
    }
}

fn make_box(bins: Vec<usize>, hist: &[i32]) -> Cell {
    let mut population = 0i64;
    let mut lo = [31i32; 3];
    let mut hi = [0i32; 3];
    for &bin in &bins {
        population += hist[bin] as i64;
        for c in 0..3 {
            let v = channel_of(bin, c);
            lo[c] = lo[c].min(v);
            hi[c] = hi[c].max(v);
        }
    }
    // Green counts a little more: the eye tells greens apart better.
    let ranges = [hi[0] - lo[0], (hi[1] - lo[1]) * 6 / 5, hi[2] - lo[2]];
    let mut channel = 0;
    for c in 1..3 {
        if ranges[c] > ranges[channel] {
            channel = c;
        }
    }
    Cell {
        bins,
        population,
        range: ranges[channel],
        channel,
    }
}

/// Cuts `cell` at the median pixel of its longest channel; both halves keep at least one bin.
fn split(cell: &Cell, hist: &[i32]) -> [Cell; 2] {
    let mut sorted = cell.bins.clone();
    sorted.sort_by_key(|&b| channel_of(b, cell.channel));
    let half = cell.population / 2;
    let mut acc = 0i64;
    let mut cut = 1usize;
    for (i, &b) in sorted.iter().enumerate() {
        acc += hist[b] as i64;
        if acc >= half {
            cut = i + 1;
            break;
        }
    }
    cut = cut.clamp(1, sorted.len() - 1);
    let right = sorted.split_off(cut);
    [make_box(sorted, hist), make_box(right, hist)]
}

/// Centre of the pixel closest to `rgb`, as fractions of the picture.
fn nearest(pixels: &[u32], width: usize, height: usize, rgb: u32) -> (f32, f32) {
    let mut best = i32::MAX;
    let mut at = 0usize;
    for (i, &p) in pixels.iter().enumerate().take(width * height) {
        if (p >> 24) < 128 {
            continue;
        }
        let d = distance(p & 0xFFFFFF, rgb);
        if d < best {
            best = d;
            at = i;
            if d == 0 {
                break;
            }
        }
    }
    (
        ((at % width) as f32 + 0.5) / width as f32,
        ((at / width) as f32 + 0.5) / height as f32,
    )
}

/// Up to `count` colours of `pixels` (ARGB, `width` × `height`), the biggest first. Transparent
/// pixels are left out; nothing but transparent → an empty list.
///
/// # Panics
/// When `pixels` is shorter than `width * height`.
pub fn extract(pixels: &[u32], width: usize, height: usize, count: usize) -> Vec<Swatch> {
    assert!(width * height <= pixels.len(), "pixels too short");
    let mut hist = vec![0i32; BINS];
    let mut sum_r = vec![0i64; BINS];
    let mut sum_g = vec![0i64; BINS];
    let mut sum_b = vec![0i64; BINS];
    let mut total = 0i64;
    for &p in &pixels[..width * height] {
        if (p >> 24) < 128 {
            continue;
        }
        let (r, g, b) = (red(p), green(p), blue(p));
        let bin = (((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3)) as usize;
        hist[bin] += 1;
        sum_r[bin] += r as i64;
        sum_g[bin] += g as i64;
        sum_b[bin] += b as i64;
        total += 1;
    }
    if total == 0 || count == 0 {
        return Vec::new();
    }

    let used: Vec<usize> = (0..BINS).filter(|&i| hist[i] > 0).collect();
    let mut boxes = vec![make_box(used, &hist)];
    let target = count * 3;
    while boxes.len() < target {
        let mut widest: Option<usize> = None;
        for (i, b) in boxes.iter().enumerate() {
            if b.bins.len() <= 1 {
                continue;
            }
            let score = b.population * (b.range as i64 + 1);
            match widest {
                Some(w) if score <= boxes[w].population * (boxes[w].range as i64 + 1) => {}
                _ => widest = Some(i),
            }
        }
        let Some(w) = widest else { break };
        let removed = boxes.remove(w);
        boxes.extend(split(&removed, &hist));
    }

    // Average colour of each box, then look-alikes merged into the bigger one.
    let mut parts: Vec<(u32, i64)> = boxes
        .iter()
        .map(|b| {
            let (mut r, mut g, mut bl) = (0i64, 0i64, 0i64);
            for &bin in &b.bins {
                r += sum_r[bin];
                g += sum_g[bin];
                bl += sum_b[bin];
            }
            let n = b.population;
            (rgb((r + n / 2) / n, (g + n / 2) / n, (bl + n / 2) / n), n)
        })
        .collect();
    parts.sort_by_key(|p| std::cmp::Reverse(p.1));
    let mut kept: Vec<(u32, i64)> = Vec::new();
    for (c, pop) in parts {
        match kept.iter_mut().find(|k| distance(k.0, c) < MERGE_DISTANCE) {
            Some(twin) => twin.1 += pop,
            None => kept.push((c, pop)),
        }
    }
    kept.sort_by_key(|p| std::cmp::Reverse(p.1));
    kept.into_iter()
        .take(count)
        .map(|(c, pop)| {
            let (x, y) = nearest(pixels, width, height, c);
            Swatch {
                rgb: c,
                share: pop as f32 / total as f32,
                x,
                y,
            }
        })
        .collect()
}

/// Share as a whole percent, at least 1 for a colour that is there.
pub fn percent(share: f32) -> i32 {
    let v = share * 100.0;
    if v > 0.0 && v < 1.0 {
        1
    } else {
        round_i32(v)
    }
}

/// `"#E4572E  Rouge tomate  38 %"` lines, for "Partager la palette".
pub fn as_text(swatches: &[Swatch]) -> String {
    swatches
        .iter()
        .map(|s| format!("{}  {}  {} %", hex(s.rgb), name(s.rgb), percent(s.share)))
        .collect::<Vec<_>>()
        .join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    const OPAQUE: u32 = 0xFF000000;

    fn picture(w: usize, h: usize, paint: impl Fn(usize, usize) -> u32) -> Vec<u32> {
        (0..w * h).map(|i| OPAQUE | paint(i % w, i / w)).collect()
    }

    #[test]
    fn hex_writes_and_reads_back() {
        assert_eq!(hex(0xE4572E), "#E4572E");
        assert_eq!(hex(0), "#000000");
        assert_eq!(hex(0xFF0A0B0C), "#0A0B0C");
        assert_eq!(parse_hex("#e4572e"), Some(0xE4572E));
        assert_eq!(parse_hex(" E4572E "), Some(0xE4572E));
        assert_eq!(parse_hex("#e52"), Some(0xEE5522));
        assert_eq!(parse_hex("0xFFE4572E"), Some(0xE4572E));
        assert_eq!(parse_hex("#12345"), None);
        assert_eq!(parse_hex("bonjour"), None);
        assert_eq!(parse_hex(""), None);
    }

    #[test]
    fn hsl_matches_css() {
        assert_eq!(hsl(0xFF0000), [0, 100, 50]);
        assert_eq!(hsl(0x00FF00), [120, 100, 50]);
        assert_eq!(hsl(0x0000FF), [240, 100, 50]);
        assert_eq!(hsl(0xFFFFFF), [0, 0, 100]);
        assert_eq!(hsl(0x808080), [0, 0, 50]);
        assert_eq!(hsl(0xE4572E), [14, 77, 54]);
        assert_eq!(hsl(0xFF0080)[0], 330);
    }

    #[test]
    fn hsv_and_cmyk() {
        assert_eq!(hsv(0xE4572E), [14, 80, 89]);
        assert_eq!(cmyk(0xE4572E), [0, 62, 80, 11]);
        assert_eq!(cmyk(0x000000), [0, 0, 0, 100]);
        assert_eq!(cmyk(0xFFFFFF), [0, 0, 0, 0]);
    }

    #[test]
    fn formats_are_ready_to_paste() {
        let f = formats(0x2F6FDE);
        let labels: Vec<&str> = f.iter().map(|x| x.label.as_str()).collect();
        assert_eq!(labels, ["HEX", "RVB", "TSL", "CMJN"]);
        assert_eq!(f[0].value, "#2F6FDE");
        assert_eq!(f[1].value, "rgb(47, 111, 222)");
        assert_eq!(f[2].value, "hsl(218, 73%, 53%)");
        assert_eq!(f[3].value, "79 %, 50 %, 0 %, 13 %");
    }

    #[test]
    fn contrast_and_text_colour() {
        assert!((contrast(0x000000, 0xFFFFFF) - 21.0).abs() < 0.01);
        assert!((contrast(0x777777, 0x777777) - 1.0).abs() < 0.001);
        assert!(wants_white_text(0x1B2A4A));
        assert!(!wants_white_text(0xFFD60A));
        assert!(!wants_white_text(0xFFFFFF));
    }

    #[test]
    fn names_are_the_nearest_everyday_word() {
        assert_eq!(name(0x050505), "Noir");
        assert_eq!(name(0xFEFEFE), "Blanc");
        assert_eq!(name(0xE4572E), "Rouge tomate");
        assert_eq!(name(0x80C8F0), "Bleu ciel");
        assert_eq!(name(0xFFDD00), "Jaune");
        assert_eq!(name(0x30A040), "Vert");
    }

    #[test]
    fn sample_averages_around_the_touch_and_skips_transparency() {
        let mut px = vec![0xFF000000u32; 9];
        px[4] = 0xFFFFFFFF;
        assert_eq!(sample_average(&px, 3, 3, 1, 1, 0), 0xFFFFFF);
        assert_eq!(sample_average(&px, 3, 3, 1, 1, 1), rgb(28, 28, 28));
        assert_eq!(sample_average(&px, 3, 3, 0, 0, 1), rgb(64, 64, 64));
        let mut glass = vec![0x00FF0000u32; 4];
        glass[3] = 0xFF00FF00;
        assert_eq!(sample_average(&glass, 2, 2, 0, 0, 1), 0x00FF00);
        assert_eq!(sample_average(&[0; 4], 2, 2, 0, 0, 1), 0xFFFFFF);
    }

    #[test]
    fn kept_colors_stay_unique_newest_first_and_bounded() {
        let mut kept = kept_colors::decode(None);
        assert!(kept.is_empty());
        kept = kept_colors::add(&kept, 0xE4572E);
        kept = kept_colors::add(&kept, 0x2F6FDE);
        kept = kept_colors::add(&kept, 0xFFE4572E);
        assert_eq!(kept, [0xE4572E, 0x2F6FDE]);
        assert_eq!(kept_colors::encode(&kept), "E4572E,2F6FDE");
        assert_eq!(
            kept_colors::decode(Some("E4572E,2F6FDE,nimportequoi,")),
            kept
        );
        for i in 0..20u32 {
            kept = kept_colors::add(&kept, i * 0x010101);
        }
        assert_eq!(kept.len(), kept_colors::MAX);
        assert_eq!(kept[0], 19 * 0x010101);
        assert_eq!(
            kept_colors::remove(&[0xE4572E, 0x2F6FDE], 0xE4572E),
            [0x2F6FDE]
        );
    }

    #[test]
    fn one_colour_gives_one_swatch_of_the_whole_picture() {
        let px = picture(20, 10, |_, _| 0x2F6FDE);
        let p = extract(&px, 20, 10, DEFAULT_COUNT);
        assert_eq!(p.len(), 1);
        assert_eq!(p[0].rgb, 0x2F6FDE);
        assert!((p[0].share - 1.0).abs() < 0.0001);
    }

    #[test]
    fn two_blocks_come_out_biggest_first_with_share_and_place() {
        let px = picture(100, 10, |x, _| if x < 70 { 0xE4572E } else { 0x1B2A4A });
        let p = extract(&px, 100, 10, DEFAULT_COUNT);
        assert_eq!(
            p.iter().map(|s| s.rgb).collect::<Vec<_>>(),
            [0xE4572E, 0x1B2A4A]
        );
        assert!((p[0].share - 0.7).abs() < 0.001);
        assert!((p[1].share - 0.3).abs() < 0.001);
        assert!(p[0].x < 0.7);
        assert!(p[1].x > 0.7);
    }

    #[test]
    fn look_alike_shades_merge_into_one_colour() {
        let px = picture(60, 60, |x, y| {
            if y < 40 {
                rgb(
                    220 + ((x * 7 + y * 3) % 13) as i64 - 6,
                    40 + ((x * 5 + y) % 11) as i64 - 5,
                    40,
                )
            } else {
                0x2F6FDE
            }
        });
        let p = extract(&px, 60, 60, DEFAULT_COUNT);
        assert_eq!(p.len(), 2);
        assert!(distance(p[0].rgb, rgb(220, 40, 40)) < 400);
        assert!((p[0].share - 2.0 / 3.0).abs() < 0.01);
        assert_eq!(p[1].rgb, 0x2F6FDE);
    }

    #[test]
    fn many_colours_are_capped_and_shares_add_up() {
        let stripes = [
            0xFF0000,
            0xFF8000,
            0xFFFF00,
            0x80FF00,
            0x00FF00,
            0x00FF80,
            0x00FFFF,
            0x0080FF,
            0x0000FF,
            0x8000FF,
            0xFF00FF,
            0xFF0080u32,
        ];
        let px = picture(120, 12, |x, _| stripes[x / 10]);
        let p = extract(&px, 120, 12, 6);
        assert_eq!(p.len(), 6);
        assert!(p.windows(2).all(|w| w[0].share >= w[1].share));
        let all = extract(&px, 120, 12, 20);
        let sum: f64 = all.iter().map(|s| s.share as f64).sum();
        assert!((sum - 1.0).abs() < 0.001);
        let mut a: Vec<u32> = all.iter().map(|s| s.rgb).collect();
        let mut b = stripes.to_vec();
        a.sort_unstable();
        b.sort_unstable();
        assert_eq!(a, b);
    }

    #[test]
    fn transparency_is_ignored() {
        let px: Vec<u32> = (0..100)
            .map(|i| {
                if i < 90 {
                    0x00FFFFFF
                } else {
                    OPAQUE | 0x5BD6A6
                }
            })
            .collect();
        let p = extract(&px, 10, 10, DEFAULT_COUNT);
        assert_eq!(p.iter().map(|s| s.rgb).collect::<Vec<_>>(), [0x5BD6A6]);
        assert!((p[0].share - 1.0).abs() < 0.0001);
        assert!((p[0].y - 0.95).abs() < 0.001);
        assert!(extract(&[0; 100], 10, 10, DEFAULT_COUNT).is_empty());
    }

    #[test]
    fn text_for_sharing() {
        let text = as_text(&[
            Swatch {
                rgb: 0xE4572E,
                share: 0.384,
                x: 0.0,
                y: 0.0,
            },
            Swatch {
                rgb: 0xFFFFFF,
                share: 0.004,
                x: 0.0,
                y: 0.0,
            },
        ]);
        assert_eq!(text, "#E4572E  Rouge tomate  38 %\n#FFFFFF  Blanc  1 %");
    }
}
