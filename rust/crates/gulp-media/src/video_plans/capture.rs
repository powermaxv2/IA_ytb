//! Capture d'image arithmetic: frames of a video (index <-> time), steps, the frames looked at around
//! the playhead to find the sharpest one, the sharpness score (variance of the Laplacian of the
//! brightness) and photo names. Pure; port of the Kotlin `CapturePlan`.

use gulp_foundation::safe_names;

/// How the photo is written.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum CaptureFormat {
    Jpg,
    Png,
}

impl CaptureFormat {
    pub const ALL: &'static [Self] = &[Self::Jpg, Self::Png];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Jpg => "JPG",
            Self::Png => "PNG",
        }
    }

    pub const fn ext(self) -> &'static str {
        match self {
            Self::Jpg => "jpg",
            Self::Png => "png",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Jpg => "léger, qualité 95",
            Self::Png => "sans aucune perte",
        }
    }
}

/// One photo, or a burst of photos around the playhead.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum CaptureMode {
    Single,
    Burst,
}

impl CaptureMode {
    pub const ALL: &'static [Self] = &[Self::Single, Self::Burst];

    pub fn label(self) -> String {
        match self {
            Self::Single => "Cette image".to_string(),
            Self::Burst => format!("Rafale ×{}", CapturePlan::BURST_COUNT),
        }
    }
}

/// Kotlin `Math.round` for doubles (half up).
fn round_half_up(x: f64) -> i64 {
    (x + 0.5).floor() as i64
}

/// Namespace of the capture arithmetic.
pub struct CapturePlan;

impl CapturePlan {
    /// Frame rate assumed when the file does not tell.
    pub const DEFAULT_FPS: f32 = 30.0;
    /// Frames scored by « Image la plus nette » (the playhead's and five on each side).
    pub const HUNT_COUNT: i32 = 11;
    /// Photos of a burst, [`Self::BURST_SPACING`] frames apart.
    pub const BURST_COUNT: i32 = 5;
    pub const BURST_SPACING: i32 = 3;
    /// JPG quality of the photos.
    pub const JPG_QUALITY: i32 = 95;
    /// Score at which the gauge is half full.
    const SHARP_HALF: f64 = 120.0;

    /// Frame rate of a video: frames counted by the file over its duration, else the capture rate
    /// (slow motion), else [`Self::DEFAULT_FPS`]. Kept between 1 and 240.
    pub fn fps(frame_count: Option<i32>, duration_ms: i64, capture_rate: Option<f32>) -> f32 {
        let counted = match frame_count {
            Some(n) if n > 1 && duration_ms > 0 => Some(n as f32 * 1_000.0 / duration_ms as f32),
            _ => None,
        };
        let rate = counted
            .or(capture_rate.filter(|r| r.is_finite() && *r > 0.0))
            .unwrap_or(Self::DEFAULT_FPS);
        rate.clamp(1.0, 240.0)
    }

    /// Index of the last frame of a video of `duration_ms`.
    pub fn last_index(duration_ms: i64, fps: f32) -> i64 {
        let frames = (duration_ms.max(0) as f32 * fps) as f64 / 1_000.0;
        ((frames.ceil() as i64) - 1).max(0)
    }

    /// Index of the frame shown at `ms`.
    pub fn frame_index(ms: i64, fps: f32) -> i64 {
        ((ms.max(0) as f32 * fps) as f64 / 1_000.0 + 1e-6).floor() as i64
    }

    /// Middle of frame `index` in ms, the time asked to the decoder so it lands on that frame.
    pub fn ms_of_frame(index: i64, fps: f32) -> i64 {
        round_half_up((index.max(0) as f64 + 0.5) * 1_000.0 / fps as f64)
    }

    /// `ms` moved to the middle of its frame, inside the video.
    pub fn snap(ms: i64, fps: f32, duration_ms: i64) -> i64 {
        let index = Self::frame_index(ms, fps).clamp(0, Self::last_index(duration_ms, fps));
        Self::ms_of_frame(index, fps).min((duration_ms - 1).max(0))
    }

    /// `frames` images later (or earlier when negative) than `ms`, stopping at the first and last.
    pub fn step(ms: i64, frames: i64, fps: f32, duration_ms: i64) -> i64 {
        let index =
            (Self::frame_index(ms, fps) + frames).clamp(0, Self::last_index(duration_ms, fps));
        Self::ms_of_frame(index, fps).min((duration_ms - 1).max(0))
    }

    /// `ms` moved by `delta_ms` (one second for the « ±1 s » buttons), on a frame.
    pub fn jump(ms: i64, delta_ms: i64, fps: f32, duration_ms: i64) -> i64 {
        let target = (ms + delta_ms).clamp(0, (duration_ms - 1).max(0));
        Self::snap(target, fps, duration_ms)
    }

    /// `count` frames centred on the one at `ms`, `spacing` frames apart, in time order. Near the
    /// start or the end the window slides inwards; a short video gives each frame once.
    pub fn around(ms: i64, count: i32, spacing: i32, fps: f32, duration_ms: i64) -> Vec<i64> {
        let last = Self::last_index(duration_ms, fps);
        let gap = i64::from(spacing.max(1));
        let n = i64::from(count.max(1));
        let span = (n - 1) * gap;
        let centre = Self::frame_index(ms, fps).clamp(0, last);
        let first = (centre - span / 2).min(last - span).max(0);
        let mut indices: Vec<i64> = Vec::new();
        for i in 0..n {
            let v = (first + i * gap).min(last);
            if !indices.contains(&v) {
                indices.push(v);
            }
        }
        indices
            .into_iter()
            .map(|i| Self::ms_of_frame(i, fps).min((duration_ms - 1).max(0)))
            .collect()
    }

    /// Brightness (0..255) of 0xAARRGGBB pixels.
    pub fn luma(argb: &[u32]) -> Vec<i32> {
        argb.iter()
            .map(|&c| {
                let r = ((c >> 16) & 0xFF) as i32;
                let g = ((c >> 8) & 0xFF) as i32;
                let b = (c & 0xFF) as i32;
                (r * 299 + g * 587 + b * 114) / 1_000
            })
            .collect()
    }

    /// Sharpness of a `width` × `height` brightness picture: the variance of its Laplacian.
    /// Only comparable between pictures of the same size. Returns 0 for pictures under 3 px.
    ///
    /// # Panics
    /// When `luma` holds fewer than `width * height` values (Kotlin `require`).
    pub fn sharpness(luma: &[i32], width: usize, height: usize) -> f64 {
        assert!(luma.len() >= width * height, "Image trop petite");
        if width < 3 || height < 3 {
            return 0.0;
        }
        let mut sum = 0.0f64;
        let mut squares = 0.0f64;
        let mut n = 0u64;
        for y in 1..height - 1 {
            let row = y * width;
            for x in 1..width - 1 {
                let i = row + x;
                let lap =
                    luma[i - 1] + luma[i + 1] + luma[i - width] + luma[i + width] - 4 * luma[i];
                sum += f64::from(lap);
                squares += f64::from(lap) * f64::from(lap);
                n += 1;
            }
        }
        let nf = n as f64;
        let mean = sum / nf;
        (squares / nf - mean * mean).max(0.0)
    }

    /// Index of the sharpest score (the first on a tie). `None` for an empty list.
    pub fn best(scores: &[f64]) -> Option<usize> {
        if scores.is_empty() {
            return None;
        }
        let mut best = 0;
        for (i, s) in scores.iter().enumerate() {
            if *s > scores[best] {
                best = i;
            }
        }
        Some(best)
    }

    /// The frame the hunt keeps: the sharpest, unless the playhead's own frame is within 3 % of it.
    /// `None` when the lists are empty or of different sizes.
    pub fn pick(candidates: &[i64], scores: &[f64], current_ms: i64) -> Option<i64> {
        if candidates.len() != scores.len() || candidates.is_empty() {
            return None;
        }
        let best = Self::best(scores)?;
        if let Some(here) = candidates.iter().position(|&c| c == current_ms) {
            if scores[here] >= scores[best] * 0.97 {
                return Some(current_ms);
            }
        }
        Some(candidates[best])
    }

    /// How much sharper `after` is than `before`, in percent (0 when not sharper).
    pub fn gain_percent(before: f64, after: f64) -> i32 {
        if after <= before {
            return 0;
        }
        if before <= 0.0 {
            return 100;
        }
        (round_half_up((after / before - 1.0) * 100.0) as i32).min(999)
    }

    /// A score on a 0..1 gauge (a frame scored at 320 px: 0 flat, ~0.5 ordinary, near 1 crisp).
    pub fn level(score: f64) -> f32 {
        ((score / (score + Self::SHARP_HALF)) as f32).clamp(0.0, 1.0)
    }

    /// Word under the gauge.
    pub fn verdict(level: f32) -> &'static str {
        if level < 0.25 {
            "Floue"
        } else if level < 0.5 {
            "Un peu floue"
        } else if level < 0.75 {
            "Nette"
        } else {
            "Très nette"
        }
    }

    fn parts(ms: i64) -> (i64, i64, i64, i64) {
        let v = ms.max(0);
        let total = v / 1_000;
        (total / 3_600, (total / 60) % 60, total % 60, v % 1_000)
    }

    /// "0:12.345", "1:02:03.040" (milliseconds).
    pub fn timecode(ms: i64) -> String {
        let (h, m, s, milli) = Self::parts(ms);
        if h > 0 {
            format!("{h}:{m:02}:{s:02}.{milli:03}")
        } else {
            format!("{m}:{s:02}.{milli:03}")
        }
    }

    /// "0m12s345", "1h02m03s040": the moment in a file name.
    pub fn stamp(ms: i64) -> String {
        let (h, m, s, milli) = Self::parts(ms);
        if h > 0 {
            format!("{h}h{m:02}m{s:02}s{milli:03}")
        } else {
            format!("{m}m{s:02}s{milli:03}")
        }
    }

    /// "concert (0m12s345).jpg".
    pub fn output_name(source_name: &str, ms: i64, format: CaptureFormat) -> String {
        let clean = safe_names::sanitize_default(source_name);
        let mut base = safe_names::base_of(&clean).to_string();
        if base.trim().is_empty() {
            base = "video".to_string();
        }
        let suffix = format!(" ({}).{}", Self::stamp(ms), format.ext());
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let head: String = base.chars().take(keep).collect();
        head + &suffix
    }

    /// Size a frame is decoded at to be shown or scored: longest side brought to `max_side`,
    /// never enlarged.
    pub fn fit(width: i32, height: i32, max_side: i32) -> (i32, i32) {
        let w = width.max(1);
        let h = height.max(1);
        let longest = w.max(h);
        if longest <= max_side {
            return (w, h);
        }
        let scale = f64::from(max_side) / f64::from(longest);
        (
            (round_half_up(f64::from(w) * scale) as i32).max(1),
            (round_half_up(f64::from(h) * scale) as i32).max(1),
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn close(a: f32, b: f32) -> bool {
        (a - b).abs() < 0.001
    }

    #[test]
    fn frame_rate_from_the_frame_count_else_capture_rate_else_thirty() {
        assert!(close(CapturePlan::fps(Some(250), 10_000, None), 25.0));
        assert!(close(CapturePlan::fps(None, 10_000, Some(120.0)), 120.0));
        assert!(close(CapturePlan::fps(None, 10_000, None), 30.0));
        assert!(close(
            CapturePlan::fps(Some(0), 10_000, Some(f32::NAN)),
            30.0
        ));
        assert!(close(CapturePlan::fps(Some(100_000), 1_000, None), 240.0));
    }

    #[test]
    fn frames_and_times_match() {
        assert_eq!(CapturePlan::frame_index(0, 30.0), 0);
        assert_eq!(CapturePlan::frame_index(33, 30.0), 0);
        assert_eq!(CapturePlan::frame_index(34, 30.0), 1);
        assert_eq!(CapturePlan::ms_of_frame(0, 30.0), 17);
        let at = CapturePlan::ms_of_frame(30, 30.0);
        assert_eq!(CapturePlan::frame_index(at, 30.0), 30);
        assert_eq!(CapturePlan::last_index(10_000, 30.0), 299);
    }

    #[test]
    fn snap_lands_on_the_middle_of_a_frame_inside_the_video() {
        assert_eq!(CapturePlan::snap(5, 30.0, 10_000), 17);
        assert_eq!(
            CapturePlan::snap(50_000, 30.0, 10_000),
            CapturePlan::ms_of_frame(299, 30.0)
        );
        assert!(CapturePlan::snap(50_000, 30.0, 10_000) < 10_000);
    }

    #[test]
    fn steps_move_one_image_and_stop_at_the_ends() {
        let at = CapturePlan::ms_of_frame(10, 25.0);
        assert_eq!(
            CapturePlan::step(at, 1, 25.0, 10_000),
            CapturePlan::ms_of_frame(11, 25.0)
        );
        assert_eq!(
            CapturePlan::step(at, -1, 25.0, 10_000),
            CapturePlan::ms_of_frame(9, 25.0)
        );
        assert_eq!(
            CapturePlan::step(at, -50, 25.0, 10_000),
            CapturePlan::ms_of_frame(0, 25.0)
        );
        assert_eq!(
            CapturePlan::step(at, 10_000, 25.0, 10_000),
            CapturePlan::ms_of_frame(249, 25.0)
        );
    }

    #[test]
    fn jumps_of_one_second() {
        assert_eq!(
            CapturePlan::jump(500, 1_000, 30.0, 10_000),
            CapturePlan::snap(1_500, 30.0, 10_000)
        );
        assert_eq!(CapturePlan::jump(500, -1_000, 30.0, 10_000), 17);
    }

    #[test]
    fn around_is_centred_and_slides_inward_at_the_edges() {
        let f = |i: i64| CapturePlan::ms_of_frame(i, 30.0);
        let mid = CapturePlan::around(f(100), 5, 1, 30.0, 10_000);
        assert_eq!(mid, (98..=102).map(f).collect::<Vec<_>>());
        let start = CapturePlan::around(0, 5, 3, 30.0, 10_000);
        assert_eq!(start, [0, 3, 6, 9, 12].map(f).to_vec());
        let end = CapturePlan::around(9_999, 3, 2, 30.0, 10_000);
        assert_eq!(end, [295, 297, 299].map(f).to_vec());
        assert_eq!(CapturePlan::around(0, 11, 1, 30.0, 100).len(), 3);
    }

    #[test]
    fn luma_of_primaries() {
        let l = CapturePlan::luma(&[0xFFFF_FFFF, 0xFF00_0000, 0xFFFF_0000, 0xFF00_FF00]);
        assert_eq!(l, vec![255, 0, 76, 149]);
    }

    #[test]
    fn crisp_edges_score_higher_than_blur() {
        let (w, h) = (32usize, 32usize);
        let crisp: Vec<i32> = (0..w * h)
            .map(|i| if (i % w) / 4 % 2 == 0 { 0 } else { 255 })
            .collect();
        let ramp = [0, 64, 128, 192, 255, 192, 128, 64];
        let soft: Vec<i32> = (0..w * h).map(|i| ramp[(i % w) % 8]).collect();
        let flat = vec![128; w * h];
        let s_crisp = CapturePlan::sharpness(&crisp, w, h);
        let s_soft = CapturePlan::sharpness(&soft, w, h);
        assert!(s_crisp > s_soft * 3.0);
        assert!(s_soft > 0.0);
        assert_eq!(CapturePlan::sharpness(&flat, w, h), 0.0);
        assert_eq!(CapturePlan::sharpness(&[0; 4], 2, 2), 0.0);
    }

    #[test]
    fn pick_keeps_the_playhead_unless_clearly_beaten() {
        let frames = [10, 20, 30];
        assert_eq!(
            CapturePlan::pick(&frames, &[50.0, 80.0, 200.0], 20),
            Some(30)
        );
        assert_eq!(
            CapturePlan::pick(&frames, &[50.0, 98.0, 100.0], 20),
            Some(20)
        );
        assert_eq!(CapturePlan::best(&[5.0, 5.0]), Some(0));
        assert_eq!(CapturePlan::best(&[]), None);
        assert_eq!(CapturePlan::pick(&[1], &[], 1), None);
    }

    #[test]
    fn gain_and_gauge() {
        assert_eq!(CapturePlan::gain_percent(100.0, 150.0), 50);
        assert_eq!(CapturePlan::gain_percent(100.0, 90.0), 0);
        assert_eq!(CapturePlan::gain_percent(0.0, 5.0), 100);
        assert_eq!(CapturePlan::level(0.0), 0.0);
        assert!(close(CapturePlan::level(120.0), 0.5));
        assert_eq!(CapturePlan::verdict(0.1), "Floue");
        assert_eq!(CapturePlan::verdict(0.3), "Un peu floue");
        assert_eq!(CapturePlan::verdict(0.6), "Nette");
        assert_eq!(CapturePlan::verdict(0.9), "Très nette");
    }

    #[test]
    fn timecodes_and_names() {
        assert_eq!(CapturePlan::timecode(12_345), "0:12.345");
        assert_eq!(CapturePlan::timecode(3_723_040), "1:02:03.040");
        assert_eq!(CapturePlan::stamp(12_345), "0m12s345");
        assert_eq!(CapturePlan::stamp(3_723_040), "1h02m03s040");
        assert_eq!(
            CapturePlan::output_name("concert lyon.mp4", 125_010, CaptureFormat::Jpg),
            "concert lyon (2m05s010).jpg"
        );
        assert_eq!(
            CapturePlan::output_name("", 17, CaptureFormat::Png),
            "fichier (0m00s017).png"
        );
    }

    #[test]
    fn fit_never_enlarges() {
        assert_eq!(CapturePlan::fit(1920, 1080, 320), (320, 180));
        assert_eq!(CapturePlan::fit(1080, 1920, 320), (180, 320));
        assert_eq!(CapturePlan::fit(200, 100, 320), (200, 100));
    }
}
