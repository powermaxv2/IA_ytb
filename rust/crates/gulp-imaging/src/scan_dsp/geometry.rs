//! Page quad geometry, output sizing, rotation normalization, and 4-point homography,
//! mirroring `core/scan/ScanGeometry.kt`.

/// Longest side of a straightened page (~300 DPI on A4).
pub const MAX_OUTPUT_SIDE: u32 = 3000;

/// Normalized coordinate in `0.0..=1.0` of photo width/height.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Pt {
    pub x: f32,
    pub y: f32,
}

impl Pt {
    pub const fn new(x: f32, y: f32) -> Self {
        Self { x, y }
    }

    pub fn clamped(self) -> Self {
        Self {
            x: self.x.clamp(0.0, 1.0),
            y: self.y.clamp(0.0, 1.0),
        }
    }
}

/// Four corners of a page inside a photo, clockwise from top-left, in `0.0..=1.0` coordinates.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Quad {
    pub top_left: Pt,
    pub top_right: Pt,
    pub bottom_right: Pt,
    pub bottom_left: Pt,
}

impl Quad {
    /// The whole photo.
    pub const FULL: Self = Self {
        top_left: Pt::new(0.0, 0.0),
        top_right: Pt::new(1.0, 0.0),
        bottom_right: Pt::new(1.0, 1.0),
        bottom_left: Pt::new(0.0, 1.0),
    };

    /// Smallest accepted page area: 2% of the photo.
    pub const MIN_AREA: f32 = 0.02;

    pub const fn new(top_left: Pt, top_right: Pt, bottom_right: Pt, bottom_left: Pt) -> Self {
        Self {
            top_left,
            top_right,
            bottom_right,
            bottom_left,
        }
    }

    pub const fn points(self) -> [Pt; 4] {
        [
            self.top_left,
            self.top_right,
            self.bottom_right,
            self.bottom_left,
        ]
    }

    /// Returns a copy with corner `index` (`0` = top-left, clockwise) moved to `to.clamped()`.
    /// Out-of-range indices leave the quad unchanged.
    pub fn with(self, index: usize, to: Pt) -> Self {
        let p = to.clamped();
        match index {
            0 => Self {
                top_left: p,
                ..self
            },
            1 => Self {
                top_right: p,
                ..self
            },
            2 => Self {
                bottom_right: p,
                ..self
            },
            3 => Self {
                bottom_left: p,
                ..self
            },
            _ => self,
        }
    }

    /// Whether the four corners form a strictly convex non-degenerate page with `area >= MIN_AREA`.
    pub fn is_valid(self) -> bool {
        let pts = self.points();
        let mut sign = 0i8;
        for i in 0..4 {
            let a = pts[i];
            let b = pts[(i + 1) % 4];
            let c = pts[(i + 2) % 4];
            let cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x);
            if cross.abs() < 1e-6 {
                return false;
            }
            let s = if cross > 0.0 { 1 } else { -1 };
            if sign == 0 {
                sign = s;
            } else if s != sign {
                return false;
            }
        }
        self.area() >= Self::MIN_AREA
    }

    /// Area in `0.0..=1.0` via the shoelace formula.
    pub fn area(self) -> f32 {
        let pts = self.points();
        let mut sum = 0.0f32;
        for i in 0..4 {
            let a = pts[i];
            let b = pts[(i + 1) % 4];
            sum += a.x * b.y - b.x * a.y;
        }
        sum.abs() / 2.0
    }

    /// Index of the corner closest to `p` within `radius` (measured on a `w × h` photo), or `None`.
    pub fn nearest_corner(self, p: Pt, radius: f32, w: f32, h: f32) -> Option<usize> {
        let mut best: Option<usize> = None;
        let mut best_dist = f32::MAX;
        for (i, c) in self.points().into_iter().enumerate() {
            let d = ((c.x - p.x) * w).hypot((c.y - p.y) * h);
            if d < best_dist {
                best_dist = d;
                best = Some(i);
            }
        }
        if best_dist <= radius * w.max(h) {
            best
        } else {
            None
        }
    }

    /// Orders four unordered points clockwise from top-left using `x + y` and `x - y`.
    pub fn ordered(points: [Pt; 4]) -> Self {
        let mut tl = points[0];
        let mut br = points[0];
        let mut tr = points[0];
        let mut bl = points[0];
        for &p in &points[1..] {
            if p.x + p.y < tl.x + tl.y {
                tl = p;
            }
            if p.x + p.y > br.x + br.y {
                br = p;
            }
            if p.x - p.y > tr.x - tr.y {
                tr = p;
            }
            if p.x - p.y < bl.x - bl.y {
                bl = p;
            }
        }
        Self {
            top_left: tl,
            top_right: tr,
            bottom_right: br,
            bottom_left: bl,
        }
    }
}

/// Output pixel dimensions of a page cut out of a `width × height` photo along `quad`,
/// using the longest opposite edges and capping the longest side at `max_side`.
pub fn output_size(quad: Quad, width: u32, height: u32, max_side: u32) -> (u32, u32) {
    let wf = width as f32;
    let hf = height as f32;
    let len = |a: Pt, b: Pt| ((a.x - b.x) * wf).hypot((a.y - b.y) * hf);
    let mut w = len(quad.top_left, quad.top_right).max(len(quad.bottom_left, quad.bottom_right));
    let mut h = len(quad.top_left, quad.bottom_left).max(len(quad.top_right, quad.bottom_right));
    let longest = w.max(h);
    let max_f = max_side as f32;
    if longest > max_f {
        let k = max_f / longest;
        w *= k;
        h *= k;
    }
    (
        ((w + 0.5).floor() as i64).max(1) as u32,
        ((h + 0.5).floor() as i64).max(1) as u32,
    )
}

/// Size after rotating by `rotation` degrees (a multiple of 90).
pub fn rotated(w: u32, h: u32, rotation: i32) -> (u32, u32) {
    if normalize_rotation(rotation) % 180 == 0 {
        (w, h)
    } else {
        (h, w)
    }
}

/// Brings `rotation` into `0`, `90`, `180`, or `270`.
pub fn normalize_rotation(rotation: i32) -> i32 {
    rotation.rem_euclid(360) / 90 * 90
}

/// Solves the 3×3 projective homography (row-major `[h0..h8]` with `h8 = 1.0`) mapping the 4
/// source points `src` to `dst`, returning `None` if the configuration is singular/degenerate.
pub fn solve_homography(src: [(f64, f64); 4], dst: [(f64, f64); 4]) -> Option<[f64; 9]> {
    let mut a = [[0.0f64; 9]; 8];
    for i in 0..4 {
        let (x, y) = src[i];
        let (u, v) = dst[i];
        a[2 * i] = [x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u];
        a[2 * i + 1] = [0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v];
    }

    // Gaussian elimination with partial pivoting.
    for col in 0..8 {
        let mut pivot = col;
        let mut best = a[col][col].abs();
        for (row, r_vals) in a.iter().enumerate().skip(col + 1) {
            let val = r_vals[col].abs();
            if val > best {
                best = val;
                pivot = row;
            }
        }
        if best < 1e-12 {
            return None;
        }
        a.swap(col, pivot);
        let div = a[col][col];
        for entry in &mut a[col][col..9] {
            *entry /= div;
        }
        for row in 0..8 {
            if row == col {
                continue;
            }
            let factor = a[row][col];
            if factor == 0.0 {
                continue;
            }
            for c in col..9 {
                a[row][c] -= factor * a[col][c];
            }
        }
    }

    let h = [
        a[0][8], a[1][8], a[2][8], a[3][8], a[4][8], a[5][8], a[6][8], a[7][8], 1.0,
    ];
    if h.iter().all(|v| v.is_finite()) {
        Some(h)
    } else {
        None
    }
}

/// Applies a row-major 3×3 homography `h` to `(x, y)`, returning `None` if `w == 0`.
pub fn apply_homography(h: &[f64; 9], x: f64, y: f64) -> Option<(f64, f64)> {
    let w = h[6] * x + h[7] * y + h[8];
    if w.abs() < 1e-12 {
        return None;
    }
    let u = (h[0] * x + h[1] * y + h[2]) / w;
    let v = (h[3] * x + h[4] * y + h[5]) / w;
    Some((u, v))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn full_photo_is_a_valid_quad() {
        assert!(Quad::FULL.is_valid());
        assert!((Quad::FULL.area() - 1.0).abs() < 1e-6);
    }

    #[test]
    fn crossed_or_flat_quads_are_refused() {
        let crossed = Quad::new(
            Pt::new(1.0, 0.0),
            Pt::new(0.0, 0.0),
            Pt::new(1.0, 1.0),
            Pt::new(0.0, 1.0),
        );
        assert!(!crossed.is_valid());
        let flat = Quad::new(
            Pt::new(0.0, 0.0),
            Pt::new(0.5, 0.0),
            Pt::new(1.0, 0.0),
            Pt::new(0.2, 0.0),
        );
        assert!(!flat.is_valid());
        let tiny = Quad::new(
            Pt::new(0.5, 0.5),
            Pt::new(0.55, 0.5),
            Pt::new(0.55, 0.55),
            Pt::new(0.5, 0.55),
        );
        assert!(!tiny.is_valid());
    }

    #[test]
    fn moving_a_corner_stays_inside_the_photo() {
        let moved = Quad::FULL.with(2, Pt::new(1.4, -0.2));
        assert_eq!(Pt::new(1.0, 0.0), moved.bottom_right);
        assert_eq!(Quad::FULL, Quad::FULL.with(7, Pt::new(0.5, 0.5)));
    }

    #[test]
    fn ordered_corners_are_clockwise_from_top_left() {
        let q = Quad::ordered([
            Pt::new(0.9, 0.85),
            Pt::new(0.1, 0.1),
            Pt::new(0.12, 0.9),
            Pt::new(0.88, 0.08),
        ]);
        assert_eq!(Pt::new(0.1, 0.1), q.top_left);
        assert_eq!(Pt::new(0.88, 0.08), q.top_right);
        assert_eq!(Pt::new(0.9, 0.85), q.bottom_right);
        assert_eq!(Pt::new(0.12, 0.9), q.bottom_left);
        assert!(q.is_valid());
    }

    #[test]
    fn nearest_corner_within_reach() {
        let q = Quad::FULL;
        assert_eq!(
            Some(0),
            q.nearest_corner(Pt::new(0.03, 0.02), 0.08, 1.0, 1.0)
        );
        assert_eq!(
            Some(2),
            q.nearest_corner(Pt::new(0.97, 0.99), 0.08, 1.0, 1.0)
        );
        assert_eq!(None, q.nearest_corner(Pt::new(0.5, 0.5), 0.08, 1.0, 1.0));
        assert_eq!(
            None,
            q.nearest_corner(Pt::new(0.2, 0.0), 0.05, 1000.0, 500.0)
        );
    }

    #[test]
    fn output_keeps_the_longest_edges() {
        let q = Quad::new(
            Pt::new(0.3, 0.1),
            Pt::new(0.7, 0.1),
            Pt::new(0.9, 0.9),
            Pt::new(0.1, 0.9),
        );
        let (w, h) = output_size(q, 1000, 1000, MAX_OUTPUT_SIDE);
        assert_eq!(800, w);
        assert!((820..=830).contains(&h));
    }

    #[test]
    fn output_is_capped() {
        let (w, h) = output_size(Quad::FULL, 8000, 6000, 3000);
        assert_eq!((3000, 2250), (w, h));
    }

    #[test]
    fn rotation_helpers() {
        assert_eq!(0, normalize_rotation(360));
        assert_eq!(270, normalize_rotation(-90));
        assert_eq!(90, normalize_rotation(450));
        assert_eq!((300, 200), rotated(200, 300, 90));
        assert_eq!((200, 300), rotated(200, 300, 180));
    }

    #[test]
    fn homography_maps_quad_corners_to_rectangle() {
        let src = [
            (300.0, 100.0),
            (700.0, 100.0),
            (900.0, 900.0),
            (100.0, 900.0),
        ];
        let dst = [(0.0, 0.0), (800.0, 0.0), (800.0, 825.0), (0.0, 825.0)];
        let h = solve_homography(src, dst).unwrap();
        for (s, d) in src.iter().zip(dst.iter()) {
            let (u, v) = apply_homography(&h, s.0, s.1).unwrap();
            assert!((u - d.0).abs() < 1e-6);
            assert!((v - d.1).abs() < 1e-6);
        }
        // Degenerate collinear points return None.
        let flat = [(0.0, 0.0), (1.0, 0.0), (2.0, 0.0), (3.0, 0.0)];
        assert!(solve_homography(flat, dst).is_none());
    }
}
