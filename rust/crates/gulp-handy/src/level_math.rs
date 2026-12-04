//! Pure bubble-level math: screen axis rotation, flat/edge slope projection,
//! mode hysteresis, zero calibration, mm/m slope, flatness advice, and low-pass smoothing.
//!
//! Mirrors `core/level/LevelMath.kt`.

use std::f64::consts::PI;

use serde::{Deserialize, Serialize};

/// Within this many degrees the surface is considered level ("droit" / "de niveau").
pub const TOLERANCE: f32 = 0.5;

/// Calibration offsets beyond this angle (in degrees) are refused.
pub const MAX_CALIBRATION: f32 = 6.0;

/// Minimum usable gravity vector norm (below this indicates free fall or invalid sensor data).
const MIN_NORM: f32 = 2.0;

/// Auto mode hysteresis: enters `Flat` below this angle from horizontal.
pub const FLAT_ENTER: f32 = 40.0;

/// Auto mode hysteresis: leaves `Flat` for `Edge` above this angle from horizontal.
pub const FLAT_LEAVE: f32 = 50.0;

/// Default full-scale tilt range (degrees) for [`bubble_share`].
pub const DEFAULT_BUBBLE_RANGE: f32 = 10.0;

/// "Up" gravity vector in phone/screen axes (`x` right, `y` up, `z` out of screen, in m/s²).
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct Gravity {
    pub x: f32,
    pub y: f32,
    pub z: f32,
}

impl Gravity {
    pub const fn new(x: f32, y: f32, z: f32) -> Self {
        Self { x, y, z }
    }

    /// Euclidean norm of the gravity vector.
    pub fn norm(self) -> f32 {
        (self.x * self.x + self.y * self.y + self.z * self.z).sqrt()
    }
}

/// Operating mode of the bubble level.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
pub enum LevelMode {
    #[default]
    Auto,
    Flat,
    Edge,
}

/// Reading computed for one gravity sample.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub enum LevelReading {
    /// Phone lying on its back: `tilt_x > 0` means right side higher, `tilt_y > 0` means top higher (degrees).
    Flat {
        tilt_x: f32,
        tilt_y: f32,
        level: bool,
    },
    /// Phone standing on an edge: `angle > 0` means right end higher (degrees), `snap` is `0 | 90 | 180 | 270`.
    Edge { angle: f32, snap: i32, level: bool },
}

impl LevelReading {
    /// Whether the reading is within [`TOLERANCE`].
    pub const fn is_level(self) -> bool {
        match self {
            Self::Flat { level, .. } | Self::Edge { level, .. } => level,
        }
    }

    /// Total slope in degrees (`hypot(tilt_x, tilt_y)` for `Flat`, `angle.abs()` for `Edge`).
    pub fn tilt(self) -> f32 {
        match self {
            Self::Flat { tilt_x, tilt_y, .. } => tilt_x.hypot(tilt_y),
            Self::Edge { angle, .. } => angle.abs(),
        }
    }
}

/// Zero-offset calibration values (e.g. to compensate for a camera bump).
#[derive(Debug, Clone, Copy, PartialEq, Default, Serialize, Deserialize)]
pub struct Calibration {
    pub flat_x: f32,
    pub flat_y: f32,
    pub edge: f32,
}

impl Calibration {
    pub const fn new(flat_x: f32, flat_y: f32, edge: f32) -> Self {
        Self {
            flat_x,
            flat_y,
            edge,
        }
    }

    /// Returns `true` when any offset is non-zero.
    pub fn is_set(self) -> bool {
        self.flat_x != 0.0 || self.flat_y != 0.0 || self.edge != 0.0
    }

    /// Encodes offsets as `"flatX;flatY;edge"`.
    pub fn encode(self) -> String {
        format!("{};{};{}", self.flat_x, self.flat_y, self.edge)
    }

    /// Decodes a string produced by [`Self::encode`]; invalid or out-of-range inputs yield default zero calibration.
    pub fn decode(text: Option<&str>) -> Self {
        let Some(text) = text else {
            return Self::default();
        };
        let parts: Vec<f32> = text
            .split(';')
            .filter_map(|p| p.parse::<f32>().ok())
            .collect();
        if parts.len() != 3
            || parts
                .iter()
                .any(|&v| v.is_nan() || v.abs() > MAX_CALIBRATION)
        {
            return Self::default();
        }
        Self {
            flat_x: parts[0],
            flat_y: parts[1],
            edge: parts[2],
        }
    }
}

/// Rotates sensor-axis gravity `g` into display-axis coordinates for screen `rotation` (`0`, `90`, `180`, `270`).
pub const fn to_screen(g: Gravity, rotation: i32) -> Gravity {
    match rotation.rem_euclid(360) {
        90 => Gravity::new(-g.y, g.x, g.z),
        180 => Gravity::new(-g.x, -g.y, g.z),
        270 => Gravity::new(g.y, -g.x, g.z),
        _ => g,
    }
}

/// Angle in degrees between the phone's back and horizontal (`0°` flat, `90°` upright).
pub fn angle_from_flat(g: Gravity) -> f32 {
    if g.norm() < MIN_NORM {
        return 0.0;
    }
    deg(g.x.hypot(g.y).atan2(g.z.abs()))
}

/// Resolves `mode` (`LevelMode::Auto` selects `Flat` or `Edge` with hysteresis using `previous`).
pub fn resolve(mode: LevelMode, g: Gravity, previous: Option<LevelMode>) -> LevelMode {
    if mode != LevelMode::Auto {
        return mode;
    }
    let a = angle_from_flat(g);
    match previous {
        Some(LevelMode::Flat) => {
            if a > FLAT_LEAVE {
                LevelMode::Edge
            } else {
                LevelMode::Flat
            }
        }
        Some(LevelMode::Edge) => {
            if a < FLAT_ENTER {
                LevelMode::Flat
            } else {
                LevelMode::Edge
            }
        }
        _ => {
            if a < 45.0 {
                LevelMode::Flat
            } else {
                LevelMode::Edge
            }
        }
    }
}

/// Computes the [`LevelReading`] for screen-axis gravity `g` in `mode`, subtracting `calibration`.
pub fn read(g: Gravity, mode: LevelMode, calibration: Calibration) -> Option<LevelReading> {
    if g.norm() < MIN_NORM || g.x.is_nan() || g.y.is_nan() || g.z.is_nan() {
        return None;
    }
    match mode {
        LevelMode::Edge => {
            let raw = deg(g.x.atan2(g.y));
            let snapped = snap(raw);
            let angle = wrap(raw - snapped as f32) - calibration.edge;
            Some(LevelReading::Edge {
                angle,
                snap: snapped,
                level: angle.abs() <= TOLERANCE,
            })
        }
        LevelMode::Flat | LevelMode::Auto => {
            let z = g.z.abs().max(0.0001);
            let tilt_x = deg(g.x.atan2(z)) - calibration.flat_x;
            let tilt_y = deg(g.y.atan2(z)) - calibration.flat_y;
            Some(LevelReading::Flat {
                tilt_x,
                tilt_y,
                level: tilt_x.hypot(tilt_y) <= TOLERANCE,
            })
        }
    }
}

/// Computes updated calibration so `g` reads `0°` in `mode`, or `None` if tilted beyond [`MAX_CALIBRATION`].
pub fn calibrate(g: Gravity, mode: LevelMode, current: Calibration) -> Option<Calibration> {
    let raw = read(g, mode, Calibration::default())?;
    match raw {
        LevelReading::Flat { tilt_x, tilt_y, .. } => {
            if tilt_x.abs() > MAX_CALIBRATION || tilt_y.abs() > MAX_CALIBRATION {
                None
            } else {
                Some(Calibration {
                    flat_x: tilt_x,
                    flat_y: tilt_y,
                    ..current
                })
            }
        }
        LevelReading::Edge { angle, .. } => {
            if angle.abs() > MAX_CALIBRATION {
                None
            } else {
                Some(Calibration {
                    edge: angle,
                    ..current
                })
            }
        }
    }
}

/// Nearest quarter turn of `angle` (`0`, `90`, `180`, `270`).
pub fn snap(angle: f32) -> i32 {
    // Match Kotlin's Float.roundToInt() (floor(x + 0.5)).
    let quarter = (angle / 90.0 + 0.5).floor() as i32;
    (quarter * 90).rem_euclid(360)
}

/// Wraps `angle` into `[-180, 180]`.
pub fn wrap(angle: f32) -> f32 {
    let mut a = angle % 360.0;
    if a > 180.0 {
        a -= 360.0;
    }
    if a < -180.0 {
        a += 360.0;
    }
    a
}

/// Height difference over one metre for a slope of `degrees`, in millimetres.
pub fn mm_per_metre(degrees: f32) -> i32 {
    ((f64::from(degrees.abs()) * PI / 180.0).tan() * 1000.0).round() as i32
}

/// Formats an angle in French style (`"0,4°"`, always one decimal, no minus sign).
pub fn degrees(value: f32) -> String {
    let tenths = (value.abs() * 10.0).round() as i32;
    format!("{},{}°", tenths / 10, tenths % 10)
}

/// French user-facing adjustment advice for `reading`.
pub fn advice(reading: LevelReading) -> &'static str {
    match reading {
        LevelReading::Edge { angle, level, .. } => {
            if level {
                "C'est droit"
            } else if angle > 0.0 {
                "Le côté droit est trop haut"
            } else {
                "Le côté gauche est trop haut"
            }
        }
        LevelReading::Flat {
            tilt_x,
            tilt_y,
            level,
        } => {
            if level {
                "C'est de niveau"
            } else if tilt_x.abs() >= tilt_y.abs() {
                if tilt_x > 0.0 {
                    "Ça penche vers la gauche"
                } else {
                    "Ça penche vers la droite"
                }
            } else if tilt_y > 0.0 {
                "Ça penche vers toi"
            } else {
                "Ça penche vers le haut de l'écran"
            }
        }
    }
}

/// Normalized bubble position in `[-1.0, 1.0]` for `tilt` degrees over `range` (default `10.0`).
pub fn bubble_share(tilt: f32, range: f32) -> f32 {
    (tilt / range).clamp(-1.0, 1.0)
}

fn deg(rad: f32) -> f32 {
    (f64::from(rad) * 180.0 / PI) as f32
}

/// Adaptive exponential low-pass filter for noisy accelerometer readings.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LowPass {
    calm: f32,
    quick: f32,
    last: Option<Gravity>,
}

impl Default for LowPass {
    fn default() -> Self {
        Self::new(0.12, 0.5)
    }
}

impl LowPass {
    pub const fn new(calm: f32, quick: f32) -> Self {
        Self {
            calm,
            quick,
            last: None,
        }
    }

    /// Feeds one gravity sample and returns the smoothed gravity vector.
    pub fn push(&mut self, g: Gravity) -> Gravity {
        let Some(prev) = self.last else {
            self.last = Some(g);
            return g;
        };
        let jump = (g.x - prev.x).hypot(g.y - prev.y).hypot(g.z - prev.z);
        let a = if jump > 1.5 { self.quick } else { self.calm };
        let next = Gravity::new(
            prev.x + a * (g.x - prev.x),
            prev.y + a * (g.y - prev.y),
            prev.z + a * (g.z - prev.z),
        );
        self.last = Some(next);
        next
    }

    /// Clears filter history so the next sample initializes immediately.
    pub fn reset(&mut self) {
        self.last = None;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const G: f32 = 9.81;

    fn assert_close(expected: f32, actual: f32, tol: f32) {
        assert!(
            (expected - actual).abs() <= tol,
            "expected {expected} ± {tol}, got {actual}"
        );
    }

    fn flat(right: f32, top: f32) -> Gravity {
        let r = f64::from(right).to_radians();
        let t = f64::from(top).to_radians();
        Gravity::new(
            (f64::from(G) * r.sin()) as f32,
            (f64::from(G) * t.sin()) as f32,
            (f64::from(G) * r.cos() * t.cos()) as f32,
        )
    }

    fn upright(right: f32) -> Gravity {
        let r = f64::from(right).to_radians();
        Gravity::new(
            (f64::from(G) * r.sin()) as f32,
            (f64::from(G) * r.cos()) as f32,
            0.0,
        )
    }

    #[test]
    fn flat_phone_on_a_table_reads_zero_and_level() {
        let reading = read(flat(0.0, 0.0), LevelMode::Flat, Calibration::default()).unwrap();
        let LevelReading::Flat {
            tilt_x,
            tilt_y,
            level,
        } = reading
        else {
            panic!("expected Flat");
        };
        assert_close(0.0, tilt_x, 0.01);
        assert_close(0.0, tilt_y, 0.01);
        assert!(level);
        assert_eq!("C'est de niveau", advice(reading));
    }

    #[test]
    fn flat_tilt_has_the_right_side_and_size() {
        let reading = read(flat(3.0, 0.0), LevelMode::Flat, Calibration::default()).unwrap();
        let LevelReading::Flat {
            tilt_x,
            tilt_y,
            level,
        } = reading
        else {
            panic!("expected Flat");
        };
        assert_close(3.0, tilt_x, 0.05);
        assert_close(0.0, tilt_y, 0.05);
        assert!(!level);
        assert_eq!("Ça penche vers la gauche", advice(reading));
        assert!(bubble_share(tilt_x, DEFAULT_BUBBLE_RANGE) > 0.0);

        let top = read(flat(0.0, -2.0), LevelMode::Flat, Calibration::default()).unwrap();
        let LevelReading::Flat { tilt_y: ty, .. } = top else {
            panic!("expected Flat");
        };
        assert_close(-2.0, ty, 0.05);
        assert_eq!("Ça penche vers le haut de l'écran", advice(top));
    }

    #[test]
    fn tolerance_is_half_a_degree() {
        assert!(
            read(flat(0.4, 0.0), LevelMode::Flat, Calibration::default())
                .unwrap()
                .is_level()
        );
        assert!(
            !read(flat(0.6, 0.0), LevelMode::Flat, Calibration::default())
                .unwrap()
                .is_level()
        );
        assert!(read(upright(0.3), LevelMode::Edge, Calibration::default())
            .unwrap()
            .is_level());
        assert!(!read(upright(0.8), LevelMode::Edge, Calibration::default())
            .unwrap()
            .is_level());
    }

    #[test]
    fn edge_reads_the_slope_of_the_edge_that_touches() {
        let reading = read(upright(2.0), LevelMode::Edge, Calibration::default()).unwrap();
        let LevelReading::Edge { angle, snap: s, .. } = reading else {
            panic!("expected Edge");
        };
        assert_close(2.0, angle, 0.05);
        assert_eq!(0, s);
        assert_eq!("Le côté droit est trop haut", advice(reading));

        let other = read(upright(-1.5), LevelMode::Edge, Calibration::default()).unwrap();
        let LevelReading::Edge { angle: a2, .. } = other else {
            panic!("expected Edge");
        };
        assert_close(-1.5, a2, 0.05);
        assert_eq!("Le côté gauche est trop haut", advice(other));
    }

    #[test]
    fn edge_snaps_to_the_edge_that_is_down() {
        let sideways = read(
            Gravity::new(G, 0.2, 0.0),
            LevelMode::Edge,
            Calibration::default(),
        )
        .unwrap();
        let LevelReading::Edge { angle, snap: s, .. } = sideways else {
            panic!("expected Edge");
        };
        assert_eq!(90, s);
        assert!(angle.abs() < 2.0);

        let upside_down = read(
            Gravity::new(0.1, -G, 0.0),
            LevelMode::Edge,
            Calibration::default(),
        )
        .unwrap();
        let LevelReading::Edge { snap: s2, .. } = upside_down else {
            panic!("expected Edge");
        };
        assert_eq!(180, s2);

        let right_edge = read(
            Gravity::new(-G, 0.0, 0.0),
            LevelMode::Edge,
            Calibration::default(),
        )
        .unwrap();
        let LevelReading::Edge { snap: s3, .. } = right_edge else {
            panic!("expected Edge");
        };
        assert_eq!(270, s3);
    }

    #[test]
    fn auto_mode_follows_how_the_phone_is_held_with_a_margin() {
        assert_eq!(
            LevelMode::Flat,
            resolve(LevelMode::Auto, flat(0.0, 0.0), None)
        );
        assert_eq!(
            LevelMode::Edge,
            resolve(LevelMode::Auto, upright(0.0), None)
        );
        let half = flat(0.0, 45.0);
        assert_eq!(
            LevelMode::Flat,
            resolve(LevelMode::Auto, half, Some(LevelMode::Flat))
        );
        assert_eq!(
            LevelMode::Edge,
            resolve(LevelMode::Auto, half, Some(LevelMode::Edge))
        );
        assert_eq!(
            LevelMode::Edge,
            resolve(LevelMode::Auto, flat(0.0, 60.0), Some(LevelMode::Flat))
        );
        // A chosen mode is never changed.
        assert_eq!(
            LevelMode::Flat,
            resolve(LevelMode::Flat, upright(0.0), None)
        );
        assert_eq!(
            LevelMode::Edge,
            resolve(LevelMode::Edge, flat(0.0, 0.0), None)
        );
    }

    #[test]
    fn calibration_makes_the_current_position_zero() {
        let bump = flat(0.0, 1.2);
        let zero = calibrate(bump, LevelMode::Flat, Calibration::default()).unwrap();
        let reading = read(bump, LevelMode::Flat, zero).unwrap();
        let LevelReading::Flat { tilt_y, level, .. } = reading else {
            panic!("expected Flat");
        };
        assert_close(0.0, tilt_y, 0.01);
        assert!(level);

        let both = calibrate(upright(0.9), LevelMode::Edge, zero).unwrap();
        assert_eq!(zero.flat_y, both.flat_y);
        let edge = read(upright(0.9), LevelMode::Edge, both).unwrap();
        let LevelReading::Edge { angle, .. } = edge else {
            panic!("expected Edge");
        };
        assert_close(0.0, angle, 0.01);
    }

    #[test]
    fn too_tilted_is_no_zero() {
        assert!(calibrate(flat(12.0, 0.0), LevelMode::Flat, Calibration::default()).is_none());
        assert!(calibrate(upright(20.0), LevelMode::Edge, Calibration::default()).is_none());
    }

    #[test]
    fn calibration_survives_saving_and_refuses_junk() {
        let c = Calibration::new(0.5, -1.25, 2.0);
        assert_eq!(c, Calibration::decode(Some(&c.encode())));
        assert_eq!(Calibration::default(), Calibration::decode(None));
        assert_eq!(Calibration::default(), Calibration::decode(Some("abc")));
        assert_eq!(Calibration::default(), Calibration::decode(Some("1;2")));
        assert_eq!(Calibration::default(), Calibration::decode(Some("40;0;0")));
        assert!(!Calibration::default().is_set());
        assert!(c.is_set());
    }

    #[test]
    fn screen_rotation_brings_values_into_screen_axes() {
        let raw = Gravity::new(1.0, 2.0, 3.0);
        assert_eq!(raw, to_screen(raw, 0));
        assert_eq!(Gravity::new(-2.0, 1.0, 3.0), to_screen(raw, 90));
        assert_eq!(Gravity::new(-1.0, -2.0, 3.0), to_screen(raw, 180));
        assert_eq!(Gravity::new(2.0, -1.0, 3.0), to_screen(raw, 270));

        let landscape = Gravity::new(G, 0.0, 0.0);
        let reading = read(
            to_screen(landscape, 90),
            LevelMode::Edge,
            Calibration::default(),
        )
        .unwrap();
        let LevelReading::Edge { snap: s, .. } = reading else {
            panic!("expected Edge");
        };
        assert_eq!(0, s);
    }

    #[test]
    fn broken_values_give_no_reading() {
        assert!(read(
            Gravity::new(0.0, 0.0, 0.0),
            LevelMode::Flat,
            Calibration::default()
        )
        .is_none());
        assert!(read(
            Gravity::new(f32::NAN, 9.0, 0.0),
            LevelMode::Edge,
            Calibration::default()
        )
        .is_none());
    }

    #[test]
    fn words_and_numbers() {
        assert_eq!("0,4°", degrees(0.43));
        assert_eq!("2,0°", degrees(-1.96));
        assert_eq!("12,5°", degrees(12.5));
        assert_eq!(17, mm_per_metre(1.0));
        assert_eq!(0, mm_per_metre(0.0));
        assert_eq!(1.0, bubble_share(30.0, DEFAULT_BUBBLE_RANGE));
        assert_close(-0.5, bubble_share(-5.0, DEFAULT_BUBBLE_RANGE), 0.0001);
        assert_eq!(0, snap(-44.0));
        assert_eq!(90, snap(46.0));
        assert_close(170.0, wrap(-190.0), 0.001);
    }

    #[test]
    fn smoothing_calms_shakes_but_follows_real_moves() {
        let mut lp = LowPass::default();
        let start = lp.push(Gravity::new(0.0, 0.0, G));
        assert_eq!(G, start.z);
        let shake = lp.push(Gravity::new(1.0, 0.0, G));
        assert!((0.05..=0.2).contains(&shake.x));
        let mut last = shake;
        for _ in 0..80 {
            last = lp.push(Gravity::new(1.0, 0.0, G));
        }
        assert_close(1.0, last.x, 0.01);
        lp.reset();
        assert_eq!(5.0, lp.push(Gravity::new(5.0, 0.0, 0.0)).x);
    }
}
