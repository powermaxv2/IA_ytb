//! Selective photo hiding (blur, pixelate, marker bar) geometry and ARGB pixel ops,
//! mirroring `core/blur/BlurPlan.kt`.
//!
//! Zones are normalized in `0.0..=1.0` of the photo; pixel buffers are packed `0xAARRGGBB` (`u32`).

use gulp_foundation::safe_names;

use super::profilefit;

/// Smallest side of a zone, in `0..1` of the photo (a tap-sized zone, still visible).
pub const MIN_SIDE: f32 = 0.04;

/// Zones kept at most on one photo.
pub const MAX_ZONES: usize = 40;

/// Colour of [`BlurEffect::Bar`]: near black, like a marker pen.
pub const BAR_COLOR: u32 = 0xFF11_1214;

/// How a zone is hidden.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BlurEffect {
    /// Soft blur: pixelated first, then blurred, so no detail survives.
    Blur,
    /// Big squares of the zone's colours.
    Pixels,
    /// Plain black: nothing of the zone is left at all.
    Bar,
}

impl BlurEffect {
    pub const ALL: [Self; 3] = [Self::Blur, Self::Pixels, Self::Bar];

    pub fn label(self) -> &'static str {
        match self {
            Self::Blur => "Flou",
            Self::Pixels => "Pixels",
            Self::Bar => "Noir",
        }
    }
}

/// How much is wiped. The cell (square of the pixels, or blur radius) is the larger of a share of
/// the photo's long side and a part of the zone's short side: a zone is at most [`Self::cells`]
/// cells across, whatever its size.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BlurStrength {
    Light,
    Medium,
    Strong,
}

impl BlurStrength {
    pub fn label(self) -> &'static str {
        match self {
            Self::Light => "Léger",
            Self::Medium => "Moyen",
            Self::Strong => "Fort",
        }
    }

    pub fn photo_share(self) -> f32 {
        match self {
            Self::Light => 1.0 / 90.0,
            Self::Medium => 1.0 / 60.0,
            Self::Strong => 1.0 / 40.0,
        }
    }

    pub fn cells(self) -> i32 {
        match self {
            Self::Light => 9,
            Self::Medium => 6,
            Self::Strong => 4,
        }
    }
}

/// Shape of a zone.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ZoneShape {
    Rect,
    Oval,
}

impl ZoneShape {
    pub fn label(self) -> &'static str {
        match self {
            Self::Rect => "Rectangle",
            Self::Oval => "Ovale",
        }
    }
}

/// One hidden part of the photo, in `0..1` of its width and height.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct BlurZone {
    pub id: i32,
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    pub shape: ZoneShape,
}

impl BlurZone {
    pub fn new(id: i32, x: f32, y: f32, w: f32, h: f32, shape: ZoneShape) -> Self {
        Self {
            id,
            x,
            y,
            w,
            h,
            shape,
        }
    }

    pub fn rect(id: i32, x: f32, y: f32, w: f32, h: f32) -> Self {
        Self::new(id, x, y, w, h, ZoneShape::Rect)
    }

    pub fn right(&self) -> f32 {
        self.x + self.w
    }

    pub fn bottom(&self) -> f32 {
        self.y + self.h
    }

    pub fn center_x(&self) -> f32 {
        self.x + self.w / 2.0
    }

    pub fn center_y(&self) -> f32 {
        self.y + self.h / 2.0
    }

    pub fn contains(&self, px: f32, py: f32, slop: f32) -> bool {
        px >= self.x - slop
            && px <= self.right() + slop
            && py >= self.y - slop
            && py <= self.bottom() + slop
    }
}

/// User options for hiding zones.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BlurOptions {
    pub effect: BlurEffect,
    pub strength: BlurStrength,
    /// Shape of the next zone drawn by hand (found faces are always ovals).
    pub shape: ZoneShape,
}

impl Default for BlurOptions {
    fn default() -> Self {
        Self {
            effect: BlurEffect::Blur,
            strength: BlurStrength::Strong,
            shape: ZoneShape::Rect,
        }
    }
}

/// A zone in pixels of a picture: `[left, right)` × `[top, bottom)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PixelBox {
    pub left: usize,
    pub top: usize,
    pub right: usize,
    pub bottom: usize,
}

impl PixelBox {
    pub fn width(&self) -> usize {
        self.right - self.left
    }

    pub fn height(&self) -> usize {
        self.bottom - self.top
    }
}

/// Kotlin `Float.roundToInt()` (half towards +∞).
fn round_i32(x: f32) -> i32 {
    (x + 0.5).floor() as i32
}

/// A zone from the two corners of a finger's drag (any direction), kept inside the photo and not
/// too small.
pub fn from_drag(id: i32, x0: f32, y0: f32, x1: f32, y1: f32, shape: ZoneShape) -> BlurZone {
    let left = x0.min(x1).clamp(0.0, 1.0);
    let top = y0.min(y1).clamp(0.0, 1.0);
    let right = x0.max(x1).clamp(0.0, 1.0);
    let bottom = y0.max(y1).clamp(0.0, 1.0);
    fit(BlurZone::new(
        id,
        left,
        top,
        right - left,
        bottom - top,
        shape,
    ))
}

/// `zone` grown to [`MIN_SIDE`] around its centre if needed, then pushed back inside the photo.
pub fn fit(zone: BlurZone) -> BlurZone {
    let w = zone.w.clamp(MIN_SIDE, 1.0);
    let h = zone.h.clamp(MIN_SIDE, 1.0);
    let x = (zone.center_x() - w / 2.0).clamp(0.0, 1.0 - w);
    let y = (zone.center_y() - h / 2.0).clamp(0.0, 1.0 - h);
    BlurZone { x, y, w, h, ..zone }
}

/// `zone` moved by `(dx, dy)`, stopped at the photo's edges.
pub fn move_zone(zone: BlurZone, dx: f32, dy: f32) -> BlurZone {
    BlurZone {
        x: (zone.x + dx).clamp(0.0, 1.0 - zone.w),
        y: (zone.y + dy).clamp(0.0, 1.0 - zone.h),
        ..zone
    }
}

/// `zone` with its bottom-right corner pulled by `(dw, dh)`; its top-left corner stays.
pub fn resize(zone: BlurZone, dw: f32, dh: f32) -> BlurZone {
    BlurZone {
        w: (zone.w + dw).clamp(MIN_SIDE, 1.0 - zone.x),
        h: (zone.h + dh).clamp(MIN_SIDE, 1.0 - zone.y),
        ..zone
    }
}

/// The zone under the finger (the last drawn wins, it is on top), or `None`.
pub fn hit(zones: &[BlurZone], px: f32, py: f32, slop: f32) -> Option<BlurZone> {
    zones
        .iter()
        .rev()
        .find(|z| z.contains(px, py, slop))
        .copied()
}

/// A face found by the detector, as an oval zone: `eyes` is the distance between the eyes,
/// `(mid_x, mid_y)` the point between them, all in pixels of a `width` × `height` picture.
/// A face is about 2.6 eye distances wide and 3.4 tall, its centre a little under the eyes.
pub fn face_zone(id: i32, mid_x: f32, mid_y: f32, eyes: f32, width: i32, height: i32) -> BlurZone {
    assert!(width > 0 && height > 0, "width and height must be positive");
    let wf = width as f32;
    let hf = height as f32;
    let w = eyes * 2.6 / wf;
    let h = eyes * 3.4 / hf;
    let cx = mid_x / wf;
    let cy = (mid_y + eyes * 0.35) / hf;
    fit(BlurZone::new(
        id,
        cx - w / 2.0,
        cy - h / 2.0,
        w,
        h,
        ZoneShape::Oval,
    ))
}

/// The `found` faces that are not already covered (their centre inside an existing or already
/// accepted zone), with fresh sequential ids starting at `next_id`.
pub fn new_faces(existing: &[BlurZone], found: &[BlurZone], next_id: i32) -> Vec<BlurZone> {
    let mut kept: Vec<BlurZone> = Vec::new();
    for face in found {
        let covered = existing
            .iter()
            .chain(kept.iter())
            .any(|z| z.contains(face.center_x(), face.center_y(), 0.0));
        if covered {
            continue;
        }
        kept.push(BlurZone {
            id: next_id + kept.len() as i32,
            ..*face
        });
    }
    kept
}

/// Where `zone` falls in a `width` × `height` picture; at least one pixel.
pub fn pixel_box(zone: &BlurZone, width: usize, height: usize) -> PixelBox {
    assert!(width > 0 && height > 0, "width and height must be positive");
    let w_i = width as i32;
    let h_i = height as i32;
    let left = round_i32(zone.x * w_i as f32).clamp(0, w_i - 1);
    let top = round_i32(zone.y * h_i as f32).clamp(0, h_i - 1);
    let right = round_i32(zone.right() * w_i as f32).clamp(left + 1, w_i);
    let bottom = round_i32(zone.bottom() * h_i as f32).clamp(top + 1, h_i);
    PixelBox {
        left: left as usize,
        top: top as usize,
        right: right as usize,
        bottom: bottom as usize,
    }
}

/// Side of a pixel square (or blur radius) for a `b` of a `width` × `height` picture.
pub fn cell(strength: BlurStrength, width: usize, height: usize, b: PixelBox) -> usize {
    let by_photo = width.max(height) as f32 * strength.photo_share();
    let by_zone = b.width().min(b.height()) as f32 / strength.cells() as f32;
    round_i32(by_photo.max(by_zone)).max(3) as usize
}

/// Hides every zone of a `width` × `height` ARGB picture, in place. Zones are applied in order,
/// each one on the pixels left by the ones before.
pub fn apply(
    pixels: &mut [u32],
    width: usize,
    height: usize,
    zones: &[BlurZone],
    effect: BlurEffect,
    strength: BlurStrength,
) {
    assert_eq!(
        pixels.len(),
        width * height,
        "pixels length must equal width * height"
    );
    for zone in zones {
        let b = pixel_box(zone, width, height);
        let bw = b.width();
        let bh = b.height();
        let mut region = vec![0u32; bw * bh];
        for row in 0..bh {
            let src_start = (b.top + row) * width + b.left;
            region[row * bw..(row + 1) * bw].copy_from_slice(&pixels[src_start..src_start + bw]);
        }
        let c = cell(strength, width, height, b);
        hide_region(&mut region, bw, bh, effect, c, zone.shape);
        for row in 0..bh {
            let dst_start = (b.top + row) * width + b.left;
            pixels[dst_start..dst_start + bw].copy_from_slice(&region[row * bw..(row + 1) * bw]);
        }
    }
}

/// Hides a whole `w` × `h` region (an oval keeps its corners as they were).
pub fn hide_region(
    region: &mut [u32],
    w: usize,
    h: usize,
    effect: BlurEffect,
    cell_size: usize,
    shape: ZoneShape,
) {
    assert_eq!(region.len(), w * h, "region length must equal w * h");
    let hidden = match effect {
        BlurEffect::Bar => vec![BAR_COLOR; region.len()],
        BlurEffect::Pixels => pixelate(region, w, h, cell_size),
        BlurEffect::Blur => {
            let coarse = pixelate(region, w, h, (cell_size / 2).max(2));
            profilefit::blur(&coarse, w, h, cell_size, 3)
        }
    };
    if shape == ZoneShape::Rect {
        region.copy_from_slice(&hidden);
        return;
    }
    let rx = w as f32 / 2.0;
    let ry = h as f32 / 2.0;
    for y in 0..h {
        let dy = (y as f32 + 0.5 - ry) / ry;
        for x in 0..w {
            let dx = (x as f32 + 0.5 - rx) / rx;
            if dx * dx + dy * dy <= 1.0 {
                region[y * w + x] = hidden[y * w + x];
            }
        }
    }
}

/// Each `cell_size` × `cell_size` square of a `w` × `h` picture filled with its mean colour
/// (truncating integer division; alpha kept as its mean).
pub fn pixelate(pixels: &[u32], w: usize, h: usize, cell_size: usize) -> Vec<u32> {
    assert!(
        pixels.len() == w * h && cell_size > 0,
        "pixels length must equal w * h and cell_size > 0"
    );
    let mut out = vec![0u32; pixels.len()];
    let mut top = 0;
    while top < h {
        let bottom = (top + cell_size).min(h);
        let mut left = 0;
        while left < w {
            let right = (left + cell_size).min(w);
            let mut a = 0u64;
            let mut r = 0u64;
            let mut g = 0u64;
            let mut b = 0u64;
            for y in top..bottom {
                for x in left..right {
                    let p = pixels[y * w + x];
                    a += u64::from(p >> 24);
                    r += u64::from((p >> 16) & 0xFF);
                    g += u64::from((p >> 8) & 0xFF);
                    b += u64::from(p & 0xFF);
                }
            }
            let n = ((bottom - top) * (right - left)) as u64;
            let mean = (((a / n) as u32) << 24)
                | (((r / n) as u32) << 16)
                | (((g / n) as u32) << 8)
                | ((b / n) as u32);
            for y in top..bottom {
                out[y * w + left..y * w + right].fill(mean);
            }
            left = right;
        }
        top = bottom;
    }
    out
}

/// `"0 zone"` is never shown: `"Aucune zone"`, `"1 zone cachée"`, `"3 zones cachées"`.
pub fn zones_text(count: usize) -> String {
    match count {
        0 => "Aucune zone".to_string(),
        1 => "1 zone cachée".to_string(),
        _ => format!("{count} zones cachées"),
    }
}

/// Name of the saved photo: `"vacances.heic"` → `"vacances-floute.jpg"`.
pub fn output_name(source: &str) -> String {
    let sanitized = safe_names::sanitize(source, "photo");
    let base = safe_names::base_of(&sanitized);
    let base = if base.trim().is_empty() {
        "photo"
    } else {
        base
    };
    safe_names::sanitize(&format!("{base}-floute.jpg"), "photo-floute.jpg")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn noisy(w: usize, h: usize) -> Vec<u32> {
        (0..w * h)
            .map(|i| {
                let v = ((i * 37 + (i / w) * 91) & 0xFF) as u32;
                (0xFF << 24) | (v << 16) | ((255 - v) << 8) | ((v * 3) & 0xFF)
            })
            .collect()
    }

    fn detail(pixels: &[u32], w: usize, b: PixelBox) -> u64 {
        let mut sum = 0u64;
        for y in b.top..b.bottom {
            for x in b.left..b.right - 1 {
                let c0 = ((pixels[y * w + x] >> 16) & 0xFF) as i32;
                let c1 = ((pixels[y * w + x + 1] >> 16) & 0xFF) as i32;
                sum += (c0 - c1).unsigned_abs() as u64;
            }
        }
        sum
    }

    #[test]
    fn drag_in_any_direction_gives_the_same_zone_inside_the_photo() {
        let a = from_drag(1, 0.2, 0.3, 0.6, 0.5, ZoneShape::Rect);
        let b = from_drag(1, 0.6, 0.5, 0.2, 0.3, ZoneShape::Rect);
        assert_eq!(a, b);
        assert!((a.x - 0.2).abs() < 1e-6);
        assert!((a.w - 0.4).abs() < 1e-6);
        let out = from_drag(2, -0.5, 0.9, 0.3, 1.7, ZoneShape::Oval);
        assert!(out.x >= 0.0 && out.right() <= 1.0 && out.y >= 0.0 && out.bottom() <= 1.0);
        assert_eq!(ZoneShape::Oval, out.shape);
    }

    #[test]
    fn a_tap_still_makes_a_zone_of_the_smallest_size() {
        let tap = from_drag(1, 0.99, 0.5, 0.99, 0.5, ZoneShape::Rect);
        assert!((tap.w - MIN_SIDE).abs() < 1e-6);
        assert!((tap.h - MIN_SIDE).abs() < 1e-6);
        assert!((tap.right() - 1.0).abs() < 1e-6);
    }

    #[test]
    fn move_and_resize_stop_at_the_edges() {
        let zone = BlurZone::rect(1, 0.5, 0.5, 0.3, 0.2);
        let moved = move_zone(zone, 0.9, -0.9);
        assert!((moved.x - 0.7).abs() < 1e-6);
        assert!(moved.y.abs() < 1e-6);
        let big = resize(zone, 1.0, 1.0);
        assert!((big.right() - 1.0).abs() < 1e-6);
        assert!((big.bottom() - 1.0).abs() < 1e-6);
        let small = resize(zone, -1.0, -1.0);
        assert!((small.w - MIN_SIDE).abs() < 1e-6);
        assert!((small.x - 0.5).abs() < 1e-6);
    }

    #[test]
    fn the_last_drawn_zone_is_on_top() {
        let under = BlurZone::rect(1, 0.1, 0.1, 0.5, 0.5);
        let over = BlurZone::rect(2, 0.3, 0.3, 0.5, 0.5);
        let zones = [under, over];
        assert_eq!(Some(2), hit(&zones, 0.4, 0.4, 0.0).map(|z| z.id));
        assert_eq!(Some(1), hit(&zones, 0.15, 0.15, 0.0).map(|z| z.id));
        assert_eq!(None, hit(&zones, 0.95, 0.05, 0.0));
        assert_eq!(Some(2), hit(&zones, 0.82, 0.5, 0.03).map(|z| z.id));
    }

    #[test]
    fn face_zone_covers_the_face_around_the_eyes() {
        let face = face_zone(7, 500.0, 400.0, 100.0, 1000, 1000);
        assert_eq!(ZoneShape::Oval, face.shape);
        assert!((face.center_x() - 0.5).abs() < 1e-4);
        assert!(face.center_y() > 0.4);
        assert!(face.contains(0.45, 0.4, 0.0) && face.contains(0.55, 0.4, 0.0));
        assert!(face.contains(0.5, 0.55, 0.0));
        assert!((face.w - 0.26).abs() < 1e-4);
        let edge = face_zone(8, 5.0, 5.0, 100.0, 1000, 1000);
        assert!(edge.x >= 0.0 && edge.y >= 0.0);
    }

    #[test]
    fn faces_already_hidden_are_not_added_twice() {
        let mine = BlurZone::rect(1, 0.4, 0.3, 0.2, 0.3);
        let found = [
            BlurZone::new(0, 0.45, 0.35, 0.1, 0.1, ZoneShape::Oval),
            BlurZone::new(0, 0.05, 0.05, 0.1, 0.1, ZoneShape::Oval),
            BlurZone::new(0, 0.06, 0.06, 0.1, 0.1, ZoneShape::Oval),
        ];
        let added = new_faces(&[mine], &found, 10);
        assert_eq!(vec![10], added.iter().map(|z| z.id).collect::<Vec<_>>());
        assert!((added[0].x - 0.05).abs() < 1e-6);
    }

    #[test]
    fn box_is_always_at_least_one_pixel_inside_the_picture() {
        assert_eq!(
            PixelBox {
                left: 0,
                top: 0,
                right: 25,
                bottom: 10,
            },
            pixel_box(&BlurZone::rect(1, 0.0, 0.0, 0.25, 0.1), 100, 100)
        );
        let last = pixel_box(&BlurZone::rect(1, 1.0, 1.0, 0.0, 0.0), 100, 50);
        assert_eq!(
            PixelBox {
                left: 99,
                top: 49,
                right: 100,
                bottom: 50,
            },
            last
        );
    }

    #[test]
    fn stronger_hides_with_bigger_cells() {
        let b = PixelBox {
            left: 0,
            top: 0,
            right: 200,
            bottom: 200,
        };
        let light = cell(BlurStrength::Light, 1000, 800, b);
        let medium = cell(BlurStrength::Medium, 1000, 800, b);
        let strong = cell(BlurStrength::Strong, 1000, 800, b);
        assert!(light < medium && medium < strong);
        assert_eq!(50, strong);
        assert!(
            cell(
                BlurStrength::Light,
                10,
                10,
                PixelBox {
                    left: 0,
                    top: 0,
                    right: 2,
                    bottom: 2,
                }
            ) >= 3
        );
    }

    #[test]
    fn pixels_make_squares_of_the_mean_colour() {
        let w = 4;
        let px = [
            0xFF00_0000,
            0xFF00_00FF,
            0xFFFF_FFFF,
            0xFFFF_FFFF,
            0xFF00_00FF,
            0xFF00_0000,
            0xFFFF_FFFF,
            0xFFFF_FFFF,
        ];
        let out = pixelate(&px, w, 2, 2);
        assert_eq!(0xFF00_007F, out[0]);
        assert_eq!(out[0], out[5]);
        assert_eq!(0xFFFF_FFFF, out[2]);

        let odd = pixelate(&[0xFF10_2030; 3], 3, 1, 2);
        assert!(odd.into_iter().all(|p| p == 0xFF10_2030));
    }

    #[test]
    fn every_effect_wipes_the_detail_and_only_inside_the_zone() {
        let w = 120;
        let h = 90;
        let zone = BlurZone::rect(1, 0.25, 0.2, 0.5, 0.5);
        let b = pixel_box(&zone, w, h);
        for effect in BlurEffect::ALL {
            let original = noisy(w, h);
            let mut pixels = original.clone();
            apply(&mut pixels, w, h, &[zone], effect, BlurStrength::Strong);
            let before = detail(&original, w, b);
            let after = detail(&pixels, w, b);
            assert!(after <= before / 10, "{effect:?}: {before} -> {after}");
            for y in 0..h {
                for x in 0..w {
                    let inside = (b.left..b.right).contains(&x) && (b.top..b.bottom).contains(&y);
                    if !inside {
                        assert_eq!(
                            original[y * w + x],
                            pixels[y * w + x],
                            "{effect:?} at {x},{y}"
                        );
                    }
                }
            }
        }
        let mut bar = noisy(w, h);
        apply(
            &mut bar,
            w,
            h,
            &[zone],
            BlurEffect::Bar,
            BlurStrength::Light,
        );
        assert_eq!(BAR_COLOR, bar[(b.top + 3) * w + b.left + 3]);
    }

    #[test]
    fn an_oval_leaves_its_corners_alone() {
        let w = 40;
        let h = 40;
        let original = noisy(w, h);
        let mut region = original.clone();
        hide_region(&mut region, w, h, BlurEffect::Bar, 8, ZoneShape::Oval);
        assert_eq!(original[0], region[0]);
        assert_eq!(original[w - 1], region[w - 1]);
        assert_eq!(BAR_COLOR, region[20 * w + 20]);
        assert_ne!(region, original);
    }

    #[test]
    fn wording() {
        assert_eq!("Aucune zone", zones_text(0));
        assert_eq!("1 zone cachée", zones_text(1));
        assert_eq!("3 zones cachées", zones_text(3));
        assert_eq!("vacances-floute.jpg", output_name("vacances.heic"));
        assert_eq!("photo-floute.jpg", output_name(""));
    }
}
