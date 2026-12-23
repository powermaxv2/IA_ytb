//! The Sonneries tool's arithmetic: what a cut is for (ringtone, notification, alarm) and its
//! limits, the passage (clamped, moved by its handles, or guessed: the loudest stretch, usually the
//! chorus), the fades, and the exact FFmpeg command. Pure: no I/O.

use gulp_foundation::safe_names;
use regex::Regex;

use crate::formats::FfmpegArgs;

/// What the cut sound becomes on the phone: each one lands in its own system folder and list.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum RingtoneUse {
    Ringtone,
    Notification,
    Alarm,
}

impl RingtoneUse {
    /// All uses, in declaration order.
    pub const ALL: [RingtoneUse; 3] = [Self::Ringtone, Self::Notification, Self::Alarm];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Ringtone => "Sonnerie",
            Self::Notification => "Notification",
            Self::Alarm => "Réveil",
        }
    }

    /// Folder of the shared storage, as Android's sound pickers read it.
    pub const fn directory(self) -> &'static str {
        match self {
            Self::Ringtone => "Ringtones",
            Self::Notification => "Notifications",
            Self::Alarm => "Alarms",
        }
    }

    pub const fn default_ms(self) -> i64 {
        match self {
            Self::Ringtone => 30_000,
            Self::Notification => 3_000,
            Self::Alarm => 40_000,
        }
    }

    pub const fn max_ms(self) -> i64 {
        match self {
            Self::Ringtone => 40_000,
            Self::Notification => 8_000,
            Self::Alarm => 60_000,
        }
    }

    /// "sonnerie" in "titre (sonnerie).mp3".
    pub const fn tag(self) -> &'static str {
        match self {
            Self::Ringtone => "sonnerie",
            Self::Notification => "notification",
            Self::Alarm => "réveil",
        }
    }
}

/// How the sound comes in and goes out.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum RingtoneFade {
    None,
    Soft,
    Long,
}

impl RingtoneFade {
    pub const ALL: [RingtoneFade; 3] = [Self::None, Self::Soft, Self::Long];

    pub const fn label(self) -> &'static str {
        match self {
            Self::None => "Sec",
            Self::Soft => "Doux",
            Self::Long => "Long",
        }
    }

    pub const fn in_ms(self) -> i64 {
        match self {
            Self::None => 0,
            Self::Soft => 400,
            Self::Long => 2_000,
        }
    }

    pub const fn out_ms(self) -> i64 {
        match self {
            Self::None => 0,
            Self::Soft => 1_200,
            Self::Long => 3_000,
        }
    }
}

/// The kept passage, in milliseconds from the start of the file.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RingRange {
    pub start_ms: i64,
    pub end_ms: i64,
}

impl RingRange {
    pub const fn new(start_ms: i64, end_ms: i64) -> Self {
        Self { start_ms, end_ms }
    }

    pub fn duration_ms(&self) -> i64 {
        (self.end_ms - self.start_ms).max(0)
    }
}

/// Kotlin `coerceIn` (lo <= hi expected).
fn coerce_in(v: i64, lo: i64, hi: i64) -> i64 {
    if v < lo {
        lo
    } else if v > hi {
        hi
    } else {
        v
    }
}

/// Kotlin `roundToLong` on a finite value.
fn round_half_up(x: f64) -> i64 {
    (x + 0.5).floor() as i64
}

pub struct RingtonePlan;

impl RingtonePlan {
    /// Shortest passage.
    pub const MIN_MS: i64 = 500;

    /// Bars of the waveform drawn and searched.
    pub const BARS: i32 = 160;

    /// The passage first offered for a sound of `duration_ms`.
    pub fn initial(duration_ms: i64, use_: RingtoneUse) -> RingRange {
        Self::clamp(RingRange::new(0, use_.default_ms()), duration_ms, use_)
    }

    /// `range` brought inside the file and the use's limits.
    pub fn clamp(range: RingRange, duration_ms: i64, use_: RingtoneUse) -> RingRange {
        let total = duration_ms.max(0);
        let min = Self::MIN_MS.min(total);
        let start = coerce_in(range.start_ms, 0, (total - min).max(0));
        let mut end = coerce_in(range.end_ms, start + min, total);
        if end - start > use_.max_ms() {
            end = start + use_.max_ms();
        }
        RingRange::new(start, end)
    }

    /// The start handle dragged to `start_ms`.
    pub fn move_start(
        range: RingRange,
        start_ms: i64,
        duration_ms: i64,
        use_: RingtoneUse,
    ) -> RingRange {
        let lowest = (range.end_ms - use_.max_ms()).max(0);
        let start = coerce_in(start_ms, lowest, (range.end_ms - Self::MIN_MS).max(lowest));
        Self::clamp(RingRange::new(start, range.end_ms), duration_ms, use_)
    }

    /// The end handle dragged to `end_ms`.
    pub fn move_end(
        range: RingRange,
        end_ms: i64,
        duration_ms: i64,
        use_: RingtoneUse,
    ) -> RingRange {
        let highest = (range.start_ms + use_.max_ms()).min(duration_ms);
        let end = coerce_in(
            end_ms,
            range.start_ms + Self::MIN_MS,
            highest.max(range.start_ms + Self::MIN_MS),
        );
        Self::clamp(RingRange::new(range.start_ms, end), duration_ms, use_)
    }

    /// The whole passage slid so it starts at `start_ms`.
    pub fn slide(
        range: RingRange,
        start_ms: i64,
        duration_ms: i64,
        use_: RingtoneUse,
    ) -> RingRange {
        let length = range.duration_ms();
        let start = coerce_in(start_ms, 0, (duration_ms - length).max(0));
        Self::clamp(RingRange::new(start, start + length), duration_ms, use_)
    }

    /// The use changed: same start, its usual length (or what is left of the file).
    pub fn for_use(range: RingRange, duration_ms: i64, use_: RingtoneUse) -> RingRange {
        Self::clamp(
            RingRange::new(range.start_ms, range.start_ms + use_.default_ms()),
            duration_ms,
            use_,
        )
    }

    /// The most catching passage of `length_ms`: the window with the most energy. None when there
    /// is no waveform.
    pub fn best_start(bars: &[f32], duration_ms: i64, length_ms: i64) -> Option<i64> {
        let n = bars.len();
        if n == 0 || duration_ms <= 0 {
            return None;
        }
        if length_ms >= duration_ms {
            return Some(0);
        }
        let window = coerce_in(
            round_half_up((length_ms as f64 / duration_ms as f64) * n as f64),
            1,
            n as i64,
        ) as usize;
        let mut best = -1.0f64;
        let mut best_index = 0usize;
        let mut sum = 0.0f64;
        let weight: Vec<f64> = (0..n)
            .map(|i| {
                let v = f64::from(bars[i].clamp(0.0, 1.0));
                let edge = i.min(n - 1 - i) as f64 / n as f64;
                v * v * if edge < 0.06 { 0.75 } else { 1.0 }
            })
            .collect();
        for i in 0..n {
            sum += weight[i];
            if i >= window {
                sum -= weight[i - window];
            }
            if i + 1 >= window {
                let from = i + 1 - window;
                if sum > best + 1e-9 {
                    best = sum;
                    best_index = from;
                }
            }
        }
        let start = round_half_up(best_index as f64 / n as f64 * duration_ms as f64);
        Some(coerce_in(start, 0, (duration_ms - length_ms).max(0)))
    }

    /// Fades (ms) that fit a passage of `duration_ms`: together never more than two thirds of it.
    pub fn fades_for(fade: RingtoneFade, duration_ms: i64) -> (i64, i64) {
        let total = fade.in_ms() + fade.out_ms();
        if total == 0 {
            return (0, 0);
        }
        let room = duration_ms * 2 / 3;
        if total <= room {
            return (fade.in_ms(), fade.out_ms());
        }
        (fade.in_ms() * room / total, fade.out_ms() * room / total)
    }

    /// The audio filters: louder (EBU R128 to -12 LUFS) when asked, then the fades, then back to
    /// 44.1 kHz.
    pub fn filters(duration_ms: i64, fade: RingtoneFade, louder: bool) -> String {
        let (fade_in, fade_out) = Self::fades_for(fade, duration_ms);
        let mut parts: Vec<String> = Vec::new();
        if louder {
            parts.push("loudnorm=I=-12:TP=-1:LRA=11".to_string());
        }
        if fade_in > 0 {
            parts.push(format!("afade=t=in:st=0:d={}", Self::seconds(fade_in)));
        }
        if fade_out > 0 {
            parts.push(format!(
                "afade=t=out:st={}:d={}",
                Self::seconds(duration_ms - fade_out),
                Self::seconds(fade_out)
            ));
        }
        parts.push("aresample=44100".to_string());
        parts.join(",")
    }

    /// FFmpeg arguments writing the passage `range` of `input` as an MP3 `output`. Both paths are
    /// absolute and inside `root`.
    pub fn args(
        root: &str,
        input: &str,
        output: &str,
        range: RingRange,
        fade: RingtoneFade,
        louder: bool,
        title: &str,
    ) -> Result<Vec<String>, String> {
        if !(FfmpegArgs::is_inside(root, input) && FfmpegArgs::is_inside(root, output)) {
            return Err("Chemins hors du dossier de travail".to_string());
        }
        if input == output {
            return Err("Entrée et sortie identiques".to_string());
        }
        if range.duration_ms() <= 0 {
            return Err("Passage vide".to_string());
        }
        let mut v: Vec<String> = [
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
        .map(|s| s.to_string())
        .collect();
        v.push(Self::seconds(range.start_ms));
        v.push("-i".to_string());
        v.push(input.to_string());
        v.push("-t".to_string());
        v.push(Self::seconds(range.duration_ms()));
        v.extend(
            [
                "-map",
                "0:a:0",
                "-vn",
                "-sn",
                "-dn",
                "-map_metadata",
                "-1",
                "-af",
            ]
            .iter()
            .map(|s| s.to_string()),
        );
        v.push(Self::filters(range.duration_ms(), fade, louder));
        v.extend(
            [
                "-c:a",
                "libmp3lame",
                "-b:a",
                "192k",
                "-ac",
                "2",
                "-id3v2_version",
                "3",
                "-metadata",
            ]
            .iter()
            .map(|s| s.to_string()),
        );
        v.push(format!("title={title}"));
        v.push(output.to_string());
        Ok(v)
    }

    /// The sound's name in the phone's list: the file name without extension, tidied.
    pub fn title(source_name: &str) -> String {
        let sanitized = safe_names::sanitize_default(source_name);
        let base = safe_names::base_of(&sanitized).replace('_', " ");
        let ws = Regex::new("[ \t\n\u{0B}\u{0C}\r]+").expect("static regex");
        let collapsed = ws.replace_all(&base, " ");
        let t: String = collapsed.trim().chars().take(60).collect();
        if t.trim().is_empty() {
            "Gulp".to_string()
        } else {
            t
        }
    }

    /// "Bohemian Rhapsody (sonnerie).mp3".
    pub fn output_name(source_name: &str, use_: RingtoneUse) -> String {
        let sanitized = safe_names::sanitize_default(source_name);
        let mut base = safe_names::base_of(&sanitized).to_string();
        if base.trim().is_empty() {
            base = "son".to_string();
        }
        let suffix = format!(" ({}).mp3", use_.tag());
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let mut out: String = base.chars().take(keep).collect();
        out.push_str(&suffix);
        out
    }

    /// "12.345" (FFmpeg seconds).
    pub fn seconds(ms: i64) -> String {
        let v = ms.max(0);
        format!("{}.{:03}", v / 1_000, v % 1_000)
    }

    /// "0:50.0", "12:03.4" (tenths of a second).
    pub fn timecode(ms: i64) -> String {
        let tenths = round_half_up(ms.max(0) as f64 / 100.0);
        let total_seconds = tenths / 10;
        format!(
            "{}:{:02}.{}",
            total_seconds / 60,
            total_seconds % 60,
            tenths % 10
        )
    }

    /// "30 s", "3,5 s", "1 min".
    pub fn length(ms: i64) -> String {
        let tenths = round_half_up(ms.max(0) as f64 / 100.0);
        if tenths >= 600 && tenths % 600 == 0 {
            return format!("{} min", tenths / 600);
        }
        if tenths % 10 == 0 {
            format!("{} s", tenths / 10)
        } else {
            format!("{},{} s", tenths / 10, tenths % 10)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/cache/gulp-work";
    const INPUT: &str = "/data/cache/gulp-work/job/input.m4a";
    const OUT: &str = "/data/cache/gulp-work/job/output.mp3";

    fn r(a: i64, b: i64) -> RingRange {
        RingRange::new(a, b)
    }

    #[test]
    fn each_use_has_its_folder_and_length() {
        assert_eq!("Ringtones", RingtoneUse::Ringtone.directory());
        assert_eq!("Notifications", RingtoneUse::Notification.directory());
        assert_eq!("Alarms", RingtoneUse::Alarm.directory());
        for u in RingtoneUse::ALL {
            assert!(
                (RingtonePlan::MIN_MS..=u.max_ms()).contains(&u.default_ms()),
                "{u:?}"
            );
        }
    }

    #[test]
    fn initial_passage_is_the_usual_length() {
        assert_eq!(
            r(0, 30_000),
            RingtonePlan::initial(214_000, RingtoneUse::Ringtone)
        );
        assert_eq!(
            r(0, 3_000),
            RingtonePlan::initial(214_000, RingtoneUse::Notification)
        );
        assert_eq!(
            r(0, 1_800),
            RingtonePlan::initial(1_800, RingtoneUse::Alarm)
        );
    }

    #[test]
    fn clamp_keeps_limits() {
        let u = RingtoneUse::Ringtone;
        assert_eq!(
            r(10_000, 50_000),
            RingtonePlan::clamp(r(10_000, 90_000), 214_000, u)
        );
        assert_eq!(
            r(10_000, 18_000),
            RingtonePlan::clamp(r(10_000, 90_000), 214_000, RingtoneUse::Notification)
        );
        assert_eq!(
            r(4_000, 4_500),
            RingtonePlan::clamp(r(4_000, 4_100), 10_000, u)
        );
        assert_eq!(
            r(0, 10_000),
            RingtonePlan::clamp(r(-3_000, 12_000), 10_000, u)
        );
    }

    #[test]
    fn handles_stop_at_the_max_and_never_cross() {
        let u = RingtoneUse::Ringtone;
        let x = r(60_000, 90_000);
        assert_eq!(
            r(50_000, 90_000),
            RingtonePlan::move_start(x, 0, 214_000, u)
        );
        assert_eq!(
            r(89_500, 90_000),
            RingtonePlan::move_start(x, 120_000, 214_000, u)
        );
        assert_eq!(
            r(60_000, 100_000),
            RingtonePlan::move_end(x, 200_000, 214_000, u)
        );
        assert_eq!(r(60_000, 60_500), RingtonePlan::move_end(x, 0, 214_000, u));
    }

    #[test]
    fn slide_keeps_the_length() {
        let u = RingtoneUse::Ringtone;
        let x = r(10_000, 40_000);
        assert_eq!(
            r(100_000, 130_000),
            RingtonePlan::slide(x, 100_000, 214_000, u)
        );
        assert_eq!(
            r(184_000, 214_000),
            RingtonePlan::slide(x, 200_000, 214_000, u)
        );
        assert_eq!(r(0, 30_000), RingtonePlan::slide(x, -5, 214_000, u));
    }

    #[test]
    fn changing_use_resets_the_length() {
        let x = r(62_000, 92_000);
        assert_eq!(
            r(62_000, 65_000),
            RingtonePlan::for_use(x, 214_000, RingtoneUse::Notification)
        );
        assert_eq!(
            r(62_000, 102_000),
            RingtonePlan::for_use(x, 214_000, RingtoneUse::Alarm)
        );
    }

    #[test]
    fn best_start_finds_the_loud_stretch() {
        let bars: Vec<f32> = (0..100)
            .map(|i| if (60..80).contains(&i) { 0.9 } else { 0.2 })
            .collect();
        assert_eq!(
            Some(60_000),
            RingtonePlan::best_start(&bars, 100_000, 20_000)
        );
        let start = RingtonePlan::best_start(&bars, 100_000, 30_000).unwrap();
        assert!((50_000..=60_000).contains(&start));
        let tail: Vec<f32> = (0..100).map(|i| if i >= 90 { 1.0 } else { 0.1 }).collect();
        assert_eq!(
            Some(70_000),
            RingtonePlan::best_start(&tail, 100_000, 30_000)
        );
    }

    #[test]
    fn best_start_edges() {
        assert_eq!(None, RingtonePlan::best_start(&[], 100_000, 20_000));
        assert_eq!(None, RingtonePlan::best_start(&[1.0; 10], 0, 20_000));
        assert_eq!(
            Some(0),
            RingtonePlan::best_start(&[1.0; 10], 10_000, 20_000)
        );
        let flat = RingtonePlan::best_start(&[0.5; 100], 100_000, 10_000).unwrap();
        assert!((0..=90_000).contains(&flat));
    }

    #[test]
    fn fades_shrink_on_short_passages() {
        assert_eq!(
            (400, 1_200),
            RingtonePlan::fades_for(RingtoneFade::Soft, 30_000)
        );
        assert_eq!((0, 0), RingtonePlan::fades_for(RingtoneFade::None, 30_000));
        assert_eq!(
            (800, 1_200),
            RingtonePlan::fades_for(RingtoneFade::Long, 3_000)
        );
    }

    #[test]
    fn filters_chain() {
        assert_eq!(
            "afade=t=in:st=0:d=0.400,afade=t=out:st=28.800:d=1.200,aresample=44100",
            RingtonePlan::filters(30_000, RingtoneFade::Soft, false)
        );
        assert_eq!(
            "loudnorm=I=-12:TP=-1:LRA=11,aresample=44100",
            RingtonePlan::filters(3_000, RingtoneFade::None, true)
        );
    }

    #[test]
    fn args_cut_the_first_sound_to_mp3() {
        let args = RingtonePlan::args(
            ROOT,
            INPUT,
            OUT,
            r(62_000, 92_000),
            RingtoneFade::Soft,
            true,
            "Mon titre",
        )
        .unwrap();
        let joined = args.join(" ");
        assert!(joined.contains(&format!("-ss 62.000 -i {INPUT} -t 30.000")));
        assert!(joined.contains("-map 0:a:0 -vn"));
        assert!(joined.contains("-c:a libmp3lame -b:a 192k"));
        assert!(args.contains(&"title=Mon titre".to_string()));
        assert_eq!(OUT, args.last().unwrap());
        assert!(joined.find("-ss").unwrap() < joined.find("-i ").unwrap());
    }

    #[test]
    fn args_refuse_paths_outside_the_work_dir() {
        let e = RingtonePlan::args(
            ROOT,
            "/sdcard/x.mp3",
            OUT,
            r(0, 1_000),
            RingtoneFade::None,
            false,
            "x",
        );
        assert_eq!(Err("Chemins hors du dossier de travail".to_string()), e);
    }

    #[test]
    fn names_and_titles() {
        assert_eq!(
            "Bohemian Rhapsody (sonnerie).mp3",
            RingtonePlan::output_name("Bohemian Rhapsody.m4a", RingtoneUse::Ringtone)
        );
        assert_eq!(
            "ding (notification).mp3",
            RingtonePlan::output_name("ding.wav", RingtoneUse::Notification)
        );
        assert_eq!("Mon morceau", RingtonePlan::title("Mon_morceau.mp3"));
        assert!(!RingtonePlan::title("   .mp3").trim().is_empty());
    }

    #[test]
    fn readouts() {
        assert_eq!("1:02.0", RingtonePlan::timecode(62_000));
        assert_eq!("30 s", RingtonePlan::length(30_000));
        assert_eq!("3,5 s", RingtonePlan::length(3_500));
        assert_eq!("1 min", RingtonePlan::length(60_000));
    }
}
