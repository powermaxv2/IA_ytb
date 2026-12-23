//! The Vitesse vidéo's arithmetic: the speeds offered, the length of the result, the sound
//! filters and the exact FFmpeg command. Pure.

use gulp_foundation::{safe_names, GulpError};

use crate::formats::FfmpegArgs;

/// What happens to the sound of the video.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SpeedSound {
    /// The sound follows the speed but keeps its pitch (atempo).
    Natural,
    /// The sound is played faster or slower like a tape (asetrate).
    Tape,
    /// No sound at all.
    Mute,
}

impl SpeedSound {
    pub const ALL: &'static [Self] = &[Self::Natural, Self::Tape, Self::Mute];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Natural => "Voix normale",
            Self::Tape => "Voix déformée",
            Self::Mute => "Sans le son",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Natural => "le son suit, même ton",
            Self::Tape => "aiguë ou grave",
            Self::Mute => "vidéo muette",
        }
    }
}

/// Kotlin `roundToLong`: half rounds up.
fn round_half_up(x: f64) -> i64 {
    (x + 0.5).floor() as i64
}

/// Namespace for the Vitesse vidéo's planning functions.
pub struct SpeedPlan;

impl SpeedPlan {
    /// The speeds offered, slowest first (1 = unchanged is not one of them).
    pub const SPEEDS: &'static [f64] = &[0.25, 0.5, 0.75, 1.25, 1.5, 2.0, 3.0, 4.0, 8.0];

    pub const DEFAULT_SPEED: f64 = 0.5;
    pub const SLOWEST: f64 = 0.25;
    pub const FASTEST: f64 = 8.0;
    /// Frame rate written when the source's is unknown, and the highest one written.
    pub const DEFAULT_FPS: f64 = 30.0;
    pub const MAX_FPS: f64 = 60.0;
    /// Sample rate assumed when the source's is unknown.
    pub const DEFAULT_SAMPLE_RATE: i32 = 48_000;

    const ATEMPO_MIN: f64 = 0.5;
    const ATEMPO_MAX: f64 = 2.0;

    pub fn is_slow(speed: f64) -> bool {
        speed < 1.0
    }

    fn coerce_speed(speed: f64) -> f64 {
        speed.clamp(Self::SLOWEST, Self::FASTEST)
    }

    /// The offered speed closest to `speed` (on a log scale).
    pub fn nearest(speed: f64) -> f64 {
        let target = Self::coerce_speed(speed).ln();
        let mut best = Self::DEFAULT_SPEED;
        let mut best_d = f64::INFINITY;
        for &s in Self::SPEEDS {
            let d = (s.ln() - target).abs();
            if d < best_d {
                best_d = d;
                best = s;
            }
        }
        best
    }

    /// Where `speed` sits on the dial, 0 (×0.25) to 1 (×8): a log scale.
    pub fn dial(speed: f64) -> f32 {
        ((Self::coerce_speed(speed).ln() - Self::SLOWEST.ln())
            / (Self::FASTEST.ln() - Self::SLOWEST.ln())) as f32
    }

    /// The speed at `position` (0..1) on the dial, snapped to the offered ones.
    pub fn at_dial(position: f32) -> f64 {
        let p = f64::from(position.clamp(0.0, 1.0));
        Self::nearest((Self::SLOWEST.ln() + p * (Self::FASTEST.ln() - Self::SLOWEST.ln())).exp())
    }

    /// "×0,25", "×2", "×1,5".
    pub fn label(speed: f64) -> String {
        format!("×{}", Self::number(speed))
    }

    /// "0,25", "2", "1,5" (French decimals, no trailing zero).
    pub fn number(speed: f64) -> String {
        let hundredths = round_half_up(speed * 100.0);
        let whole = hundredths / 100;
        let rest = hundredths % 100;
        if rest == 0 {
            format!("{whole}")
        } else if rest % 10 == 0 {
            format!("{whole},{}", rest / 10)
        } else {
            format!("{whole},{rest:02}")
        }
    }

    /// "Ralenti" or "Accéléré".
    pub fn mood(speed: f64) -> &'static str {
        if Self::is_slow(speed) {
            "Ralenti"
        } else {
            "Accéléré"
        }
    }

    /// Length of the result for a source of `duration_ms`.
    pub fn output_ms(duration_ms: i64, speed: f64) -> i64 {
        round_half_up(duration_ms.max(0) as f64 / speed)
    }

    /// atempo factors, each within 0.5..2, whose product is `speed`.
    pub fn atempo_chain(speed: f64) -> Vec<f64> {
        let mut factors = Vec::new();
        let mut rest = speed;
        while rest < Self::ATEMPO_MIN - 1e-9 {
            factors.push(Self::ATEMPO_MIN);
            rest /= Self::ATEMPO_MIN;
        }
        while rest > Self::ATEMPO_MAX + 1e-9 {
            factors.push(Self::ATEMPO_MAX);
            rest /= Self::ATEMPO_MAX;
        }
        if (rest - 1.0).abs() > 1e-9 || factors.is_empty() {
            factors.push(rest);
        }
        factors
    }

    /// The audio filter for `sound` at `speed`, or `None` when the result is muted.
    pub fn audio_filter(speed: f64, sound: SpeedSound, sample_rate: Option<i32>) -> Option<String> {
        let rate = sample_rate
            .filter(|r| (8_000..=192_000).contains(r))
            .unwrap_or(Self::DEFAULT_SAMPLE_RATE);
        match sound {
            SpeedSound::Natural => Some(
                Self::atempo_chain(speed)
                    .iter()
                    .map(|f| format!("atempo={}", Self::decimal(*f)))
                    .collect::<Vec<_>>()
                    .join(","),
            ),
            SpeedSound::Tape => Some(format!(
                "asetrate={},aresample={rate}",
                round_half_up(f64::from(rate) * speed) as i32
            )),
            SpeedSound::Mute => None,
        }
    }

    /// Frame rate of the result: the source's (unknown → 30), at most 60.
    pub fn output_fps(source_fps: Option<f64>) -> f64 {
        source_fps
            .filter(|f| (1.0..=1_000.0).contains(f))
            .unwrap_or(Self::DEFAULT_FPS)
            .min(Self::MAX_FPS)
    }

    /// setpts (new timing), fps (steady frame rate), even sides for H.264.
    pub fn video_filter(speed: f64, source_fps: Option<f64>) -> String {
        format!(
            "setpts=PTS/{},fps={},scale=trunc(iw/2)*2:trunc(ih/2)*2",
            Self::decimal(speed),
            Self::decimal(Self::output_fps(source_fps))
        )
    }

    /// FFmpeg arguments writing `input` at `speed` into `output` (MP4, H.264 + AAC). Both paths
    /// are absolute and inside `root`.
    #[allow(clippy::too_many_arguments)]
    pub fn args(
        root: &str,
        input: &str,
        output: &str,
        speed: f64,
        sound: SpeedSound,
        has_audio: bool,
        source_fps: Option<f64>,
        sample_rate: Option<i32>,
    ) -> Result<Vec<String>, GulpError> {
        if !(FfmpegArgs::is_inside(root, input) && FfmpegArgs::is_inside(root, output)) {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if input == output {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        if !((Self::SLOWEST..=Self::FASTEST).contains(&speed) && speed != 1.0) {
            return Err(GulpError::InvalidInput("Vitesse hors limites".into()));
        }
        let mut a: Vec<String> = [
            "-nostdin",
            "-hide_banner",
            "-y",
            "-nostats",
            "-progress",
            "pipe:1",
            "-protocol_whitelist",
            "file,pipe",
            "-format_whitelist",
            FfmpegArgs::FORMAT_WHITELIST,
            "-i",
            input,
            "-map",
            "0:v:0",
            "-vf",
        ]
        .iter()
        .map(|s| (*s).to_string())
        .collect();
        a.push(Self::video_filter(speed, source_fps));
        a.extend(
            [
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
            ]
            .iter()
            .map(|s| (*s).to_string()),
        );
        let filter = if has_audio {
            Self::audio_filter(speed, sound, sample_rate)
        } else {
            None
        };
        match filter {
            None => a.push("-an".into()),
            Some(f) => {
                a.extend(["-map", "0:a:0", "-af"].iter().map(|s| (*s).to_string()));
                a.push(f);
                a.extend(
                    ["-c:a", "aac", "-b:a", "192k"]
                        .iter()
                        .map(|s| (*s).to_string()),
                );
            }
        }
        a.push("-movflags".into());
        a.push("+faststart".into());
        a.push(output.to_string());
        Ok(a)
    }

    /// "concert (ralenti ×0,5).mp4", "concert (accéléré ×4).mp4".
    pub fn output_name(source_name: &str, speed: f64) -> String {
        let sanitized = safe_names::sanitize(source_name, "video");
        let mut base = safe_names::base_of(&sanitized);
        if base.trim().is_empty() {
            base = "video";
        }
        let suffix = format!(
            " ({} {}).mp4",
            Self::mood(speed).to_lowercase(),
            Self::label(speed)
        );
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let head: String = base.chars().take(keep).collect();
        head + &suffix
    }

    /// "0:50", "12:03", "1:02:03".
    pub fn clock(ms: i64) -> String {
        let total = (ms.max(0) + 500) / 1_000;
        let h = total / 3_600;
        let m = (total / 60) % 60;
        let s = total % 60;
        if h > 0 {
            format!("{h}:{m:02}:{s:02}")
        } else {
            format!("{m}:{s:02}")
        }
    }

    /// "0.5", "2", "1.33333" (FFmpeg numbers).
    pub fn decimal(value: f64) -> String {
        let text = format!("{value:.5}");
        let text = text.trim_end_matches('0').trim_end_matches('.');
        if text.is_empty() {
            "0".to_string()
        } else {
            text.to_string()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/cache/gulp-work";
    const INPUT: &str = "/data/cache/gulp-work/job/input.mp4";
    const OUT: &str = "/data/cache/gulp-work/job/output.mp4";

    fn pos(args: &[String], s: &str) -> usize {
        args.iter().position(|x| x == s).unwrap()
    }

    fn has(args: &[String], s: &str) -> bool {
        args.iter().any(|x| x == s)
    }

    #[test]
    fn speeds_go_from_quarter_to_eight_times() {
        assert_eq!(SpeedPlan::SPEEDS[0], 0.25);
        assert_eq!(*SpeedPlan::SPEEDS.last().unwrap(), 8.0);
        assert!(!SpeedPlan::SPEEDS.contains(&1.0));
        assert!(SpeedPlan::SPEEDS.windows(2).all(|w| w[0] <= w[1]));
        assert!(SpeedPlan::SPEEDS.contains(&SpeedPlan::DEFAULT_SPEED));
    }

    #[test]
    fn labels_use_french_decimals() {
        assert_eq!(SpeedPlan::label(0.25), "×0,25");
        assert_eq!(SpeedPlan::label(0.5), "×0,5");
        assert_eq!(SpeedPlan::label(1.5), "×1,5");
        assert_eq!(SpeedPlan::label(2.0), "×2");
        assert_eq!(SpeedPlan::mood(0.75), "Ralenti");
        assert_eq!(SpeedPlan::mood(1.25), "Accéléré");
    }

    #[test]
    fn length_of_the_result() {
        assert_eq!(SpeedPlan::output_ms(227_000, 0.5), 454_000);
        assert_eq!(SpeedPlan::output_ms(227_000, 0.25), 908_000);
        assert_eq!(SpeedPlan::output_ms(227_000, 8.0), 28_375);
        assert_eq!(SpeedPlan::output_ms(-5, 2.0), 0);
    }

    #[test]
    fn dial_is_logarithmic_and_snaps() {
        assert!((SpeedPlan::dial(0.25) - 0.0).abs() < 1e-6);
        assert!((SpeedPlan::dial(8.0) - 1.0).abs() < 1e-6);
        assert!((SpeedPlan::dial(4.0) / 2.0 - SpeedPlan::dial(1.0)).abs() < 1e-6);
        for &s in SpeedPlan::SPEEDS {
            assert_eq!(SpeedPlan::at_dial(SpeedPlan::dial(s)), s);
        }
        assert_eq!(SpeedPlan::at_dial(-3.0), 0.25);
        assert_eq!(SpeedPlan::at_dial(9.0), 8.0);
        assert_eq!(SpeedPlan::nearest(2.2), 2.0);
        assert_eq!(SpeedPlan::nearest(0.8), 0.75);
    }

    #[test]
    fn atempo_is_chained_within_its_limits() {
        for &speed in SpeedPlan::SPEEDS {
            let chain = SpeedPlan::atempo_chain(speed);
            assert!(chain.iter().all(|f| (0.5..=2.0).contains(f)));
            let product = chain.iter().fold(1.0, |a, b| a * b);
            assert!((speed - product).abs() < 1e-9);
        }
        assert_eq!(SpeedPlan::atempo_chain(0.25), vec![0.5, 0.5]);
        assert_eq!(SpeedPlan::atempo_chain(8.0), vec![2.0, 2.0, 2.0]);
        assert_eq!(SpeedPlan::atempo_chain(3.0), vec![2.0, 1.5]);
        assert_eq!(SpeedPlan::atempo_chain(0.75), vec![0.75]);
    }

    #[test]
    fn sound_filters() {
        assert_eq!(
            SpeedPlan::audio_filter(0.25, SpeedSound::Natural, Some(44_100)).as_deref(),
            Some("atempo=0.5,atempo=0.5")
        );
        assert_eq!(
            SpeedPlan::audio_filter(2.0, SpeedSound::Tape, Some(44_100)).as_deref(),
            Some("asetrate=88200,aresample=44100")
        );
        assert_eq!(
            SpeedPlan::audio_filter(0.75, SpeedSound::Tape, None).as_deref(),
            Some("asetrate=36000,aresample=48000")
        );
        assert_eq!(
            SpeedPlan::audio_filter(0.5, SpeedSound::Tape, Some(3)).as_deref(),
            Some("asetrate=24000,aresample=48000")
        );
        assert_eq!(
            SpeedPlan::audio_filter(2.0, SpeedSound::Mute, Some(44_100)),
            None
        );
    }

    #[test]
    fn frame_rate_is_the_sources_up_to_sixty() {
        assert_eq!(SpeedPlan::output_fps(None), 30.0);
        assert_eq!(SpeedPlan::output_fps(Some(29.97)), 29.97);
        assert_eq!(SpeedPlan::output_fps(Some(240.0)), 60.0);
        assert_eq!(SpeedPlan::output_fps(Some(0.0)), 30.0);
        assert_eq!(
            SpeedPlan::video_filter(0.5, Some(29.97)),
            "setpts=PTS/0.5,fps=29.97,scale=trunc(iw/2)*2:trunc(ih/2)*2"
        );
        assert_eq!(
            SpeedPlan::video_filter(0.75, None),
            "setpts=PTS/0.75,fps=30,scale=trunc(iw/2)*2:trunc(ih/2)*2"
        );
    }

    #[test]
    fn args_with_sound() {
        let args = SpeedPlan::args(
            ROOT,
            INPUT,
            OUT,
            2.0,
            SpeedSound::Natural,
            true,
            Some(30.0),
            Some(48_000),
        )
        .unwrap();
        assert_eq!(args.last().unwrap(), OUT);
        assert_eq!(args[pos(&args, "-i") + 1], INPUT);
        assert_eq!(
            args[pos(&args, "-vf") + 1],
            "setpts=PTS/2,fps=30,scale=trunc(iw/2)*2:trunc(ih/2)*2"
        );
        assert_eq!(args[pos(&args, "-af") + 1], "atempo=2");
        assert_eq!(args[pos(&args, "-af") - 1], "0:a:0");
        assert_eq!(args[pos(&args, "-c:v") + 1], "libx264");
        assert!(has(&args, "+faststart"));
        assert!(!has(&args, "-an"));
    }

    #[test]
    fn args_muted_or_without_sound_track() {
        let muted = SpeedPlan::args(
            ROOT,
            INPUT,
            OUT,
            4.0,
            SpeedSound::Mute,
            true,
            Some(60.0),
            Some(48_000),
        )
        .unwrap();
        assert!(has(&muted, "-an"));
        assert!(!has(&muted, "-af"));
        let silent = SpeedPlan::args(
            ROOT,
            INPUT,
            OUT,
            0.5,
            SpeedSound::Natural,
            false,
            None,
            None,
        )
        .unwrap();
        assert!(has(&silent, "-an"));
        assert!(!has(&silent, "0:a:0"));
    }

    #[test]
    fn args_stay_in_the_work_dir() {
        assert!(SpeedPlan::args(
            ROOT,
            "/sdcard/DCIM/a.mp4",
            OUT,
            2.0,
            SpeedSound::Natural,
            true,
            None,
            None
        )
        .is_err());
    }

    #[test]
    fn args_refuse_unchanged_speed() {
        assert!(
            SpeedPlan::args(ROOT, INPUT, OUT, 1.0, SpeedSound::Natural, true, None, None).is_err()
        );
    }

    #[test]
    fn output_names() {
        assert_eq!(
            SpeedPlan::output_name("concert.mov", 0.5),
            "concert (ralenti ×0,5).mp4"
        );
        assert_eq!(
            SpeedPlan::output_name("concert.mp4", 4.0),
            "concert (accéléré ×4).mp4"
        );
        assert_eq!(SpeedPlan::output_name("", 2.0), "video (accéléré ×2).mp4");
        let long = format!("{}.mp4", "a".repeat(300));
        assert!(SpeedPlan::output_name(&long, 8.0).chars().count() <= 120);
    }

    #[test]
    fn clock_and_decimals() {
        assert_eq!(SpeedPlan::clock(227_000), "3:47");
        assert_eq!(SpeedPlan::clock(3_723_000), "1:02:03");
        assert_eq!(SpeedPlan::clock(-4), "0:00");
        assert_eq!(SpeedPlan::decimal(4.0 / 3.0), "1.33333");
        assert_eq!(SpeedPlan::decimal(2.0), "2");
    }
}
