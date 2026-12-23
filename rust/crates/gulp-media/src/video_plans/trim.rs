//! The Découpeur's arithmetic: what can come out of a video or a sound, the passage kept (clamped
//! to the file and to the limits of each output) and the exact FFmpeg command. Pure.

use gulp_foundation::{safe_names, GulpError};

use crate::formats::{FfmpegArgs, Formats, Quality};

/// What the Découpeur writes from the kept passage.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum TrimOutput {
    /// The passage as a video, streams copied unless the cut must be exact.
    Video,
    /// Only the sound: copied when the source is already a sound file, else AAC (M4A).
    Audio,
    /// MP3 with a short fade in and out, 40 s at most.
    Ringtone,
    /// Animated GIF, muted, 30 s at most.
    Gif,
}

impl TrimOutput {
    /// Every output, in declaration order.
    pub const ALL: &'static [Self] = &[Self::Video, Self::Audio, Self::Ringtone, Self::Gif];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Video => "Vidéo",
            Self::Audio => "Son seul",
            Self::Ringtone => "Sonnerie",
            Self::Gif => "GIF",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Video => "même qualité",
            Self::Audio => "M4A ou d'origine",
            Self::Ringtone => "MP3 · 40 s max",
            Self::Gif => "muet · 30 s max",
        }
    }
}

/// The kept passage, in milliseconds from the start of the file.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TrimRange {
    pub start_ms: i64,
    pub end_ms: i64,
}

impl TrimRange {
    pub const fn new(start_ms: i64, end_ms: i64) -> Self {
        Self { start_ms, end_ms }
    }

    pub const fn duration_ms(&self) -> i64 {
        let d = self.end_ms - self.start_ms;
        if d < 0 {
            0
        } else {
            d
        }
    }
}

/// Non-panicking `coerceIn`.
fn coerce(x: i64, lo: i64, hi: i64) -> i64 {
    x.max(lo).min(hi)
}

/// Namespace for the Découpeur's planning functions.
pub struct TrimPlan;

impl TrimPlan {
    /// Shortest passage.
    pub const MIN_MS: i64 = 500;
    pub const RINGTONE_MAX_MS: i64 = 40_000;
    pub const GIF_MAX_MS: i64 = Formats::GIF_MAX_SECONDS as i64 * 1_000;

    const COPYABLE_AUDIO: &'static [&'static str] =
        &["mp3", "m4a", "aac", "ogg", "opus", "flac", "wav"];

    /// Video containers a copied passage can stay in (mov / m4v / 3gp become MP4).
    fn copyable_video(ext: &str) -> Option<&'static str> {
        match ext {
            "mp4" | "m4v" | "mov" | "3gp" => Some("mp4"),
            "mkv" => Some("mkv"),
            "webm" => Some("webm"),
            _ => None,
        }
    }

    /// The outputs offered for a file with or without pictures.
    pub fn outputs(has_video: bool) -> Vec<TrimOutput> {
        if has_video {
            TrimOutput::ALL.to_vec()
        } else {
            vec![TrimOutput::Audio, TrimOutput::Ringtone]
        }
    }

    /// Longest passage for `output`, or `None`.
    pub const fn max_ms(output: TrimOutput) -> Option<i64> {
        match output {
            TrimOutput::Ringtone => Some(Self::RINGTONE_MAX_MS),
            TrimOutput::Gif => Some(Self::GIF_MAX_MS),
            _ => None,
        }
    }

    /// First passage shown for a file of `duration_ms`.
    pub fn initial(duration_ms: i64, output: TrimOutput) -> TrimRange {
        Self::clamp(TrimRange::new(0, duration_ms), duration_ms, output)
    }

    /// `range` brought inside the file and the limits of `output`.
    pub fn clamp(range: TrimRange, duration_ms: i64, output: TrimOutput) -> TrimRange {
        let total = duration_ms.max(0);
        let min = Self::MIN_MS.min(total);
        let start = coerce(range.start_ms, 0, (total - min).max(0));
        let mut end = coerce(range.end_ms, start + min, total);
        if let Some(max) = Self::max_ms(output) {
            if end - start > max {
                end = start + max;
            }
        }
        TrimRange::new(start, end)
    }

    /// The start handle dragged to `start_ms`.
    pub fn move_start(
        range: TrimRange,
        start_ms: i64,
        duration_ms: i64,
        output: TrimOutput,
    ) -> TrimRange {
        let lowest = Self::max_ms(output).map_or(0, |m| range.end_ms - m);
        let start = coerce(
            start_ms,
            lowest.max(0),
            (range.end_ms - Self::MIN_MS).max(0),
        );
        Self::clamp(TrimRange::new(start, range.end_ms), duration_ms, output)
    }

    /// The end handle dragged to `end_ms`.
    pub fn move_end(
        range: TrimRange,
        end_ms: i64,
        duration_ms: i64,
        output: TrimOutput,
    ) -> TrimRange {
        let highest = Self::max_ms(output).map_or(duration_ms, |m| range.start_ms + m);
        let low = range.start_ms + Self::MIN_MS;
        let end = coerce(end_ms, low, highest.min(duration_ms).max(low));
        Self::clamp(TrimRange::new(range.start_ms, end), duration_ms, output)
    }

    /// Whether the streams are copied (no re-encoding).
    pub fn copies(output: TrimOutput, source_ext: &str, has_video: bool, exact: bool) -> bool {
        let ext = source_ext.to_lowercase();
        match output {
            TrimOutput::Video => !exact && Self::copyable_video(&ext).is_some(),
            TrimOutput::Audio => !has_video && Self::COPYABLE_AUDIO.contains(&ext.as_str()),
            TrimOutput::Ringtone | TrimOutput::Gif => false,
        }
    }

    /// Extension of the result.
    pub fn output_ext(
        output: TrimOutput,
        source_ext: &str,
        has_video: bool,
        exact: bool,
    ) -> String {
        let ext = source_ext.to_lowercase();
        let copied = Self::copies(output, &ext, has_video, exact);
        match output {
            TrimOutput::Video => match (copied, Self::copyable_video(&ext)) {
                (true, Some(c)) => c.to_string(),
                _ => "mp4".to_string(),
            },
            TrimOutput::Audio => {
                if copied {
                    ext
                } else {
                    "m4a".to_string()
                }
            }
            TrimOutput::Ringtone => "mp3".to_string(),
            TrimOutput::Gif => "gif".to_string(),
        }
    }

    /// FFmpeg arguments writing the passage `range` of `input` into `output` as `kind`.
    /// Both paths are absolute and inside `root`; the seek comes before the input.
    #[allow(clippy::too_many_arguments)]
    pub fn args(
        root: &str,
        input: &str,
        output: &str,
        range: TrimRange,
        kind: TrimOutput,
        source_ext: &str,
        has_video: bool,
        exact: bool,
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
        if range.duration_ms() <= 0 {
            return Err(GulpError::InvalidInput("Passage vide".into()));
        }
        let copy = Self::copies(kind, source_ext, has_video, exact);
        let ext = Self::output_ext(kind, source_ext, has_video, exact);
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
            "-ss",
        ]
        .iter()
        .map(|s| (*s).to_string())
        .collect();
        a.push(Self::seconds(range.start_ms));
        a.push("-i".into());
        a.push(input.to_string());
        a.push("-t".into());
        a.push(Self::seconds(range.duration_ms()));
        let mp4: &[&str] = &["-movflags", "+faststart"];
        let body: Vec<String> = {
            let v: Vec<&str> = match kind {
                TrimOutput::Video => {
                    if copy {
                        let mut v = vec![
                            "-map",
                            "0:v:0",
                            "-map",
                            "0:a?",
                            "-c",
                            "copy",
                            "-avoid_negative_ts",
                            "make_zero",
                        ];
                        if ext == "mp4" {
                            v.extend_from_slice(mp4);
                        }
                        v
                    } else {
                        let mut v = vec![
                            "-map",
                            "0:v:0",
                            "-map",
                            "0:a:0?",
                            "-c:v",
                            "libx264",
                            "-preset",
                            "veryfast",
                            "-crf",
                            "20",
                            "-pix_fmt",
                            "yuv420p",
                            "-vf",
                            "scale=trunc(iw/2)*2:trunc(ih/2)*2",
                            "-c:a",
                            "aac",
                            "-b:a",
                            "192k",
                        ];
                        v.extend_from_slice(mp4);
                        v
                    }
                }
                TrimOutput::Audio => {
                    if copy {
                        let mut v = vec!["-map", "0:a:0", "-vn", "-c:a", "copy"];
                        if ext == "m4a" {
                            v.extend_from_slice(mp4);
                        }
                        v
                    } else {
                        let mut v = vec!["-map", "0:a:0", "-vn", "-c:a", "aac", "-b:a", "192k"];
                        v.extend_from_slice(mp4);
                        v
                    }
                }
                TrimOutput::Ringtone => {
                    let fade = Self::fades(range.duration_ms());
                    let mut b: Vec<String> = ["-map", "0:a:0", "-vn", "-af"]
                        .iter()
                        .map(|s| (*s).to_string())
                        .collect();
                    b.push(fade);
                    b.extend(
                        ["-c:a", "libmp3lame", "-b:a", "192k", "-ac", "2"]
                            .iter()
                            .map(|s| (*s).to_string()),
                    );
                    a.extend(b);
                    a.push(output.to_string());
                    return Ok(a);
                }
                TrimOutput::Gif => {
                    let mut b: Vec<String> = ["-map", "0:v:0", "-an", "-vf"]
                        .iter()
                        .map(|s| (*s).to_string())
                        .collect();
                    b.push(FfmpegArgs::gif_filter(Quality::Medium));
                    b.extend(["-loop", "0"].iter().map(|s| (*s).to_string()));
                    a.extend(b);
                    a.push(output.to_string());
                    return Ok(a);
                }
            };
            v.into_iter().map(str::to_string).collect()
        };
        a.extend(body);
        a.push(output.to_string());
        Ok(a)
    }

    /// Fade in over 0.3 s, fade out over the last second (only the fade in under 3 s).
    pub fn fades(duration_ms: i64) -> String {
        let fade_in = "afade=t=in:st=0:d=0.3";
        if duration_ms < 3_000 {
            return fade_in.to_string();
        }
        format!(
            "{fade_in},afade=t=out:st={}:d=1",
            Self::seconds(duration_ms - 1_000)
        )
    }

    /// "12.345" (FFmpeg seconds).
    pub fn seconds(ms: i64) -> String {
        let v = ms.max(0);
        format!("{}.{:03}", v / 1_000, v % 1_000)
    }

    /// "0:50.0", "12:03.4", "1:02:03.4" (tenths of a second).
    pub fn timecode(ms: i64) -> String {
        let tenths = (ms.max(0) as f64 / 100.0 + 0.5).floor() as i64;
        let total_seconds = tenths / 10;
        let h = total_seconds / 3_600;
        let m = (total_seconds / 60) % 60;
        let s = total_seconds % 60;
        let t = tenths % 10;
        if h > 0 {
            format!("{h}:{m:02}:{s:02}.{t}")
        } else {
            format!("{m}:{s:02}.{t}")
        }
    }

    /// "0m50s", "1h02m03s": the passage's bounds in a file name.
    pub fn stamp(ms: i64) -> String {
        let total = ms.max(0) / 1_000;
        let h = total / 3_600;
        let m = (total / 60) % 60;
        let s = total % 60;
        if h > 0 {
            format!("{h}h{m:02}m{s:02}s")
        } else {
            format!("{m}m{s:02}s")
        }
    }

    /// "concert (0m50s-2m25s).mp4", "concert (sonnerie).mp3".
    pub fn output_name(source_name: &str, range: TrimRange, kind: TrimOutput, ext: &str) -> String {
        let sanitized = safe_names::sanitize_default(source_name);
        let mut base = safe_names::base_of(&sanitized);
        if base.trim().is_empty() {
            base = "passage";
        }
        let tag = if kind == TrimOutput::Ringtone {
            "sonnerie".to_string()
        } else {
            format!(
                "{}-{}",
                Self::stamp(range.start_ms),
                Self::stamp(range.end_ms)
            )
        };
        let suffix = format!(" ({tag}).{ext}");
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let head: String = base.chars().take(keep).collect();
        head + &suffix
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/cache/gulp-work";
    const INPUT: &str = "/data/cache/gulp-work/job/input.mp4";
    const OUT: &str = "/data/cache/gulp-work/job/output.mp4";

    fn r(a: i64, b: i64) -> TrimRange {
        TrimRange::new(a, b)
    }

    fn pos(args: &[String], s: &str) -> usize {
        args.iter().position(|x| x == s).unwrap()
    }

    fn has_all(args: &[String], items: &[&str]) -> bool {
        items.iter().all(|i| args.iter().any(|a| a == i))
    }

    #[test]
    fn sound_files_offer_no_video_nor_gif() {
        assert_eq!(
            TrimPlan::outputs(false),
            vec![TrimOutput::Audio, TrimOutput::Ringtone]
        );
        assert_eq!(TrimPlan::outputs(true), TrimOutput::ALL.to_vec());
    }

    #[test]
    fn initial_range_is_the_whole_file_or_the_limit() {
        assert_eq!(TrimPlan::initial(227_000, TrimOutput::Video), r(0, 227_000));
        assert_eq!(
            TrimPlan::initial(227_000, TrimOutput::Ringtone),
            r(0, 40_000)
        );
        assert_eq!(TrimPlan::initial(227_000, TrimOutput::Gif), r(0, 30_000));
        assert_eq!(TrimPlan::initial(12_000, TrimOutput::Gif), r(0, 12_000));
    }

    #[test]
    fn clamp_keeps_the_passage_inside_the_file() {
        let v = TrimOutput::Video;
        assert_eq!(TrimPlan::clamp(r(-5_000, 20_000), 10_000, v), r(0, 10_000));
        assert_eq!(TrimPlan::clamp(r(4_000, 4_100), 10_000, v), r(4_000, 4_500));
        assert_eq!(
            TrimPlan::clamp(r(10_000, 10_000), 10_000, v),
            r(9_500, 10_000)
        );
        assert_eq!(
            TrimPlan::clamp(r(50_000, 145_000), 227_000, TrimOutput::Ringtone),
            r(50_000, 90_000)
        );
        assert_eq!(TrimPlan::clamp(r(0, 300), 300, v), r(0, 300));
    }

    #[test]
    fn handles_never_cross() {
        let v = TrimOutput::Video;
        let x = r(50_000, 145_500);
        assert_eq!(
            TrimPlan::move_start(x, 200_000, 227_000, v),
            r(145_000, 145_500)
        );
        assert_eq!(TrimPlan::move_end(x, 0, 227_000, v), r(50_000, 50_500));
        assert_eq!(TrimPlan::move_start(x, -10, 227_000, v), r(0, 145_500));
        assert_eq!(
            TrimPlan::move_end(x, 999_000, 227_000, v),
            r(50_000, 227_000)
        );
    }

    #[test]
    fn handles_respect_the_maximum() {
        let x = r(60_000, 80_000);
        assert_eq!(
            TrimPlan::move_start(x, 0, 227_000, TrimOutput::Gif),
            r(50_000, 80_000)
        );
        assert_eq!(
            TrimPlan::move_end(x, 200_000, 227_000, TrimOutput::Gif),
            r(60_000, 90_000)
        );
    }

    #[test]
    fn video_is_copied_unless_exact() {
        let v = TrimOutput::Video;
        assert!(TrimPlan::copies(v, "mp4", true, false));
        assert!(!TrimPlan::copies(v, "mp4", true, true));
        assert!(!TrimPlan::copies(v, "avi", true, false));
        assert_eq!(TrimPlan::output_ext(v, "MOV", true, false), "mp4");
        assert_eq!(TrimPlan::output_ext(v, "mkv", true, false), "mkv");
        assert_eq!(TrimPlan::output_ext(v, "mkv", true, true), "mp4");
        assert_eq!(TrimPlan::output_ext(v, "avi", true, false), "mp4");
    }

    #[test]
    fn sound_keeps_its_format_when_it_can() {
        let a = TrimOutput::Audio;
        assert_eq!(TrimPlan::output_ext(a, "mp3", false, false), "mp3");
        assert_eq!(TrimPlan::output_ext(a, "wma", false, false), "m4a");
        assert_eq!(TrimPlan::output_ext(a, "mp4", true, false), "m4a");
        assert_eq!(
            TrimPlan::output_ext(TrimOutput::Ringtone, "mp4", true, false),
            "mp3"
        );
        assert_eq!(
            TrimPlan::output_ext(TrimOutput::Gif, "mp4", true, false),
            "gif"
        );
    }

    #[test]
    fn copied_video_seeks_before_the_input() {
        let args = TrimPlan::args(
            ROOT,
            INPUT,
            OUT,
            r(50_000, 145_500),
            TrimOutput::Video,
            "mp4",
            true,
            false,
        )
        .unwrap();
        let i = pos(&args, "-i");
        assert_eq!(args[i - 2], "-ss");
        assert_eq!(args[i - 1], "50.000");
        assert_eq!(args[i + 1], INPUT);
        assert_eq!(&args[i + 2..i + 4], ["-t", "95.500"]);
        assert!(has_all(&args, &["-c", "copy", "+faststart"]));
        assert_eq!(args.last().unwrap(), OUT);
        assert!(has_all(
            &args,
            &["-protocol_whitelist", "file,pipe", "-format_whitelist"]
        ));
    }

    #[test]
    fn exact_video_is_reencoded() {
        let args = TrimPlan::args(
            ROOT,
            INPUT,
            OUT,
            r(0, 1_000),
            TrimOutput::Video,
            "mp4",
            true,
            true,
        )
        .unwrap();
        assert!(has_all(&args, &["libx264", "aac"]));
        assert!(!args.iter().any(|a| a == "copy"));
    }

    #[test]
    fn ringtone_fades_and_gif_is_muted() {
        let ring = TrimPlan::args(
            ROOT,
            INPUT,
            "/data/cache/gulp-work/job/output.mp3",
            r(0, 40_000),
            TrimOutput::Ringtone,
            "mp4",
            true,
            false,
        )
        .unwrap();
        assert_eq!(
            ring[pos(&ring, "-af") + 1],
            "afade=t=in:st=0:d=0.3,afade=t=out:st=39.000:d=1"
        );
        assert!(ring.iter().any(|a| a == "libmp3lame"));
        let gif = TrimPlan::args(
            ROOT,
            INPUT,
            "/data/cache/gulp-work/job/output.gif",
            r(0, 5_000),
            TrimOutput::Gif,
            "mp4",
            true,
            false,
        )
        .unwrap();
        assert!(gif.iter().any(|a| a == "-an"));
        assert!(gif[pos(&gif, "-vf") + 1].starts_with("fps="));
        assert_eq!(TrimPlan::fades(2_000), "afade=t=in:st=0:d=0.3");
    }

    #[test]
    fn paths_must_stay_in_the_work_dir() {
        let res = TrimPlan::args(
            ROOT,
            "/sdcard/x.mp4",
            OUT,
            r(0, 1_000),
            TrimOutput::Video,
            "mp4",
            true,
            false,
        );
        assert!(res.is_err());
    }

    #[test]
    fn times_and_names() {
        assert_eq!(TrimPlan::timecode(50_000), "0:50.0");
        assert_eq!(TrimPlan::timecode(95_500), "1:35.5");
        assert_eq!(TrimPlan::timecode(3_723_400), "1:02:03.4");
        assert_eq!(TrimPlan::stamp(50_000), "0m50s");
        assert_eq!(TrimPlan::stamp(3_723_999), "1h02m03s");
        assert_eq!(
            TrimPlan::output_name(
                "concert-lyon.mp4",
                r(50_000, 145_500),
                TrimOutput::Video,
                "mp4"
            ),
            "concert-lyon (0m50s-2m25s).mp4"
        );
        assert_eq!(
            TrimPlan::output_name("concert-lyon.mp4", r(0, 1), TrimOutput::Ringtone, "mp3"),
            "concert-lyon (sonnerie).mp3"
        );
        let long = format!("{}.mp4", "a".repeat(300));
        assert!(
            TrimPlan::output_name(&long, r(0, 1_000), TrimOutput::Video, "mp4")
                .chars()
                .count()
                <= 120
        );
    }
}
