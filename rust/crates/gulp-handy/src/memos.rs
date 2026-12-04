//! Voice memo naming, deduplication, sorting, French date/size/duration formatting,
//! decibel level mapping, waveform peak downsampling, and `.wave` sidecar metadata codec.
//!
//! Mirrors `core/recorder/Memos.kt`.

use std::collections::HashSet;

use chrono::{DateTime, Datelike, FixedOffset, NaiveDateTime, Timelike, Utc};
use gulp_foundation::fmt::{duration_clock_ms, french_decimal};
use gulp_foundation::safe_names;
use serde::{Deserialize, Serialize};

/// Audio container extension for saved voice memos.
pub const EXTENSION: &str = "m4a";

/// Maximum user-entered memo title length (excluding `.m4a`).
pub const MAX_TITLE: usize = 60;

/// Maximum number of waveform bars persisted in the `.wave` sidecar.
pub const MAX_WAVE: usize = 240;

/// Quietest drawn level in dB below full scale.
const FLOOR_DB: f32 = 48.0;

/// Playback speed cycle order.
pub const SPEEDS: &[f32] = &[1.0, 1.5, 2.0, 0.75];

const MONTHS: [&str; 12] = [
    "janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.",
    "déc.",
];

/// Metadata of one saved voice memo.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MemoInfo {
    pub file_name: String,
    pub duration_ms: i64,
    pub size: i64,
    pub created_at: i64,
    pub wave: Vec<f32>,
}

impl MemoInfo {
    /// Memo title without its `.m4a` extension.
    pub fn title(&self) -> &str {
        safe_names::base_of(&self.file_name)
    }
}

/// Default French title for a memo saved at `at` (`"Mémo 14 oct. 19h20"`).
pub fn default_title(at: NaiveDateTime) -> String {
    format!(
        "Mémo {} {} {}",
        at.day(),
        MONTHS[(at.month() - 1) as usize],
        hour(at)
    )
}

/// Sanitizes a user-typed memo title for filesystem safety, returning `None` if nothing remains.
pub fn clean_title(input: &str) -> Option<String> {
    let collapsed = input.split_whitespace().collect::<Vec<_>>().join(" ");
    if collapsed.is_empty() {
        return None;
    }
    let sanitized = safe_names::sanitize(&collapsed, "");
    let capped: String = sanitized.chars().take(MAX_TITLE).collect();
    let trimmed = capped.trim().trim_end_matches('.');
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

/// Builds a safe `.m4a` filename for `title` (`"Mémo 14 oct. 19h20"` -> `"Mémo 14 oct. 19h20.m4a"`).
pub fn file_name(title: &str) -> String {
    safe_names::sanitize(
        &format!("{title}.{EXTENSION}"),
        &format!("Mémo.{EXTENSION}"),
    )
}

/// Returns `name`, or `"<base> (2).m4a"`, `"<base> (3).m4a"`, ... avoiding case-insensitive collisions with `taken`.
pub fn unique<S: AsRef<str>>(name: &str, taken: &[S]) -> String {
    let used: HashSet<String> = taken.iter().map(|s| s.as_ref().to_lowercase()).collect();
    if !used.contains(&name.to_lowercase()) {
        return name.to_string();
    }
    let base = safe_names::base_of(name);
    let ext = safe_names::extension_of(name);
    let mut n = 2_u32;
    loop {
        let raw = if ext.is_empty() {
            format!("{base} ({n})")
        } else {
            format!("{base} ({n}).{ext}")
        };
        let candidate = safe_names::sanitize_default(&raw);
        if !used.contains(&candidate.to_lowercase()) {
            return candidate;
        }
        n += 1;
    }
}

/// Formats memo duration in clock form (`"0:07"`, `"12:03"`, `"1:02:03"`), truncating whole seconds.
pub fn duration(ms: i64) -> String {
    duration_clock_ms(ms)
}

/// Formats the tenths digit of a running recording timer (`7_450` -> `"4"`).
pub fn tenths(ms: i64) -> String {
    ((ms.max(0) / 100) % 10).to_string()
}

/// Formats memo file size using binary 1024 units matching `Memos.size` (`"900 o"`, `"47 Ko"`, `"1,2 Mo"`).
pub fn size(bytes: i64) -> String {
    if bytes < 1024 {
        format!("{bytes} o")
    } else if bytes < 1024 * 1024 {
        format!("{} Ko", (bytes as f64 / 1024.0).round() as i64)
    } else {
        format!("{} Mo", french_decimal(bytes as f64 / (1024.0 * 1024.0), 1))
    }
}

/// Formats a relative French date string (`"Aujourd'hui, 19h20"`, `"Hier, 08h05"`, `"2 oct., 10h00"`, `"2 oct. 2025"`).
///
/// `created_at_ms` is epoch milliseconds; `offset_secs` is the timezone offset east of UTC in seconds.
pub fn when_text(created_at_ms: i64, now: NaiveDateTime, offset_secs: i32) -> String {
    let dt_utc =
        DateTime::<Utc>::from_timestamp_millis(created_at_ms).unwrap_or(DateTime::UNIX_EPOCH);
    let at = FixedOffset::east_opt(offset_secs).map_or_else(
        || dt_utc.naive_utc(),
        |off| dt_utc.with_timezone(&off).naive_local(),
    );
    let day = at.date();
    let today = now.date();
    if day == today {
        format!("Aujourd'hui, {}", hour(at))
    } else if Some(day) == today.pred_opt() {
        format!("Hier, {}", hour(at))
    } else if day.year() == today.year() {
        format!(
            "{} {}, {}",
            day.day(),
            MONTHS[(day.month() - 1) as usize],
            hour(at)
        )
    } else {
        format!(
            "{} {} {}",
            day.day(),
            MONTHS[(day.month() - 1) as usize],
            day.year()
        )
    }
}

/// Convenience wrapper for [`when_text`] using UTC (`offset_secs = 0`).
pub fn when_text_utc(created_at_ms: i64, now: NaiveDateTime) -> String {
    when_text(created_at_ms, now, 0)
}

fn hour(at: NaiveDateTime) -> String {
    format!("{:02}h{:02}", at.hour(), at.minute())
}

/// Converts a `MediaRecorder` peak amplitude (`0..=32767`) to a `0.0..=1.0` bar level on a dB scale.
pub fn level(amplitude: i32) -> f32 {
    if amplitude <= 0 {
        return 0.0;
    }
    let db = 20.0 * (amplitude.min(32_767) as f32 / 32_767.0).log10();
    ((db + FLOOR_DB) / FLOOR_DB).clamp(0.0, 1.0)
}

/// Downsamples `levels` into at most `bars` peak values (empty input stays empty; shorter lists are preserved).
pub fn downsample(levels: &[f32], bars: usize) -> Vec<f32> {
    if bars == 0 || levels.is_empty() {
        return Vec::new();
    }
    if levels.len() <= bars {
        return levels.to_vec();
    }
    let len = levels.len() as u64;
    let b = bars as u64;
    (0..bars)
        .map(|i| {
            let from = ((i as u64) * len / b) as usize;
            let to = ((((i + 1) as u64) * len / b) as usize)
                .max(from + 1)
                .min(levels.len());
            let mut max = 0.0_f32;
            for &v in &levels[from..to] {
                if v > max {
                    max = v;
                }
            }
            max
        })
        .collect()
}

/// Encodes `.wave` sidecar metadata: big-endian 8-byte `duration_ms` followed by 1 byte (`0..=255`) per waveform bar.
pub fn encode_meta(duration_ms: i64, wave: &[f32]) -> Vec<u8> {
    let bars = downsample(wave, MAX_WAVE);
    let mut out = Vec::with_capacity(8 + bars.len());
    out.extend_from_slice(&duration_ms.max(0).to_be_bytes());
    for v in bars {
        out.push((v.clamp(0.0, 1.0) * 255.0).round() as u8);
    }
    out
}

/// Decodes `.wave` sidecar metadata produced by [`encode_meta`], returning `None` on missing or corrupt data.
pub fn decode_meta(bytes: Option<&[u8]>) -> Option<(i64, Vec<f32>)> {
    let bytes = bytes?;
    if bytes.len() < 8 {
        return None;
    }
    let duration = i64::from_be_bytes(bytes[..8].try_into().ok()?);
    if duration < 0 {
        return None;
    }
    let wave = bytes[8..]
        .iter()
        .take(MAX_WAVE)
        .map(|&b| f32::from(b) / 255.0)
        .collect();
    Some((duration, wave))
}

/// Returns memos sorted newest first, breaking ties by case-insensitive file name.
pub fn sorted(memos: &[MemoInfo]) -> Vec<MemoInfo> {
    let mut out = memos.to_vec();
    out.sort_by(|a, b| {
        b.created_at
            .cmp(&a.created_at)
            .then_with(|| a.file_name.to_lowercase().cmp(&b.file_name.to_lowercase()))
    });
    out
}

/// Formats the memo count and total duration summary (`"Aucun mémo"`, `"1 mémo · 0:42"`, `"3 mémos · 12:05"`).
pub fn count_text(memos: &[MemoInfo]) -> String {
    match memos.len() {
        0 => "Aucun mémo".to_string(),
        1 => format!("1 mémo · {}", duration(memos[0].duration_ms)),
        n => format!(
            "{n} mémos · {}",
            duration(memos.iter().map(|m| m.duration_ms).sum())
        ),
    }
}

/// Maps a normalized waveform tap `fraction` (`0.0..=1.0`) to playback position in milliseconds.
pub fn seek_to(fraction: f32, duration_ms: i64) -> i64 {
    (fraction.clamp(0.0, 1.0) * duration_ms.max(0) as f32) as i64
}

/// Advances playback speed to the next entry in [`SPEEDS`].
pub fn next_speed(current: f32) -> f32 {
    let idx = SPEEDS.iter().position(|&s| s == current).unwrap_or(0);
    SPEEDS[(idx + 1) % SPEEDS.len()]
}

/// Formats playback speed in French style (`1.5` -> `"1,5×"`, `2.0` -> `"2×"`, `0.75` -> `"0,75×"`).
pub fn speed_text(speed: f32) -> String {
    if speed == (speed as i32) as f32 {
        format!("{}×", speed as i32)
    } else {
        format!("{}×", speed.to_string().replace('.', ","))
    }
}

#[cfg(test)]
mod tests {
    use chrono::NaiveDate;

    use super::*;

    fn dt(y: i32, m: u32, d: u32, h: u32, min: u32) -> NaiveDateTime {
        NaiveDate::from_ymd_opt(y, m, d)
            .unwrap()
            .and_hms_opt(h, min, 0)
            .unwrap()
    }

    fn ms(t: NaiveDateTime) -> i64 {
        t.and_utc().timestamp_millis()
    }

    #[test]
    fn default_title_says_day_and_hour() {
        assert_eq!(
            "Mémo 14 oct. 19h20",
            default_title(dt(2026, 10, 14, 19, 20))
        );
        assert_eq!("Mémo 3 mai 08h05", default_title(dt(2026, 5, 3, 8, 5)));
        assert_eq!(
            "Mémo 14 oct. 19h20.m4a",
            file_name(&default_title(dt(2026, 10, 14, 19, 20)))
        );
    }

    #[test]
    fn typed_names_are_made_safe() {
        assert_eq!(
            Some("Idée cadeau".to_string()),
            clean_title("  Idée   cadeau ")
        );
        assert_eq!(Some("a_b".to_string()), clean_title("a/b"));
        assert_eq!(Some("cache".to_string()), clean_title("..cache"));
        assert!(clean_title("   ").is_none());
        assert!(clean_title("...").is_none());
        assert_eq!(MAX_TITLE, clean_title(&"x".repeat(200)).unwrap().len());
    }

    #[test]
    fn taken_names_get_a_number() {
        assert_eq!("Note.m4a", unique("Note.m4a", &["Autre.m4a"]));
        assert_eq!("Note (2).m4a", unique("Note.m4a", &["note.M4A"]));
        assert_eq!(
            "Note (3).m4a",
            unique("Note.m4a", &["Note.m4a", "Note (2).m4a"])
        );
        assert_eq!(
            "Mémo 14 oct. 19h20 (2).m4a",
            unique("Mémo 14 oct. 19h20.m4a", &["Mémo 14 oct. 19h20.m4a"])
        );
        assert_eq!(
            "Mémo 14 oct. 19h20",
            MemoInfo {
                file_name: "Mémo 14 oct. 19h20.m4a".into(),
                duration_ms: 0,
                size: 0,
                created_at: 0,
                wave: Vec::new(),
            }
            .title()
        );
    }

    #[test]
    fn durations() {
        assert_eq!("0:00", duration(0));
        assert_eq!("0:07", duration(7_400));
        assert_eq!("12:03", duration(723_000));
        assert_eq!("1:02:03", duration(3_723_000));
        assert_eq!("0:00", duration(-5));
        assert_eq!("4", tenths(7_450));
    }

    #[test]
    fn sizes() {
        assert_eq!("900 o", size(900));
        assert_eq!("47 Ko", size(48_200));
        assert_eq!("1,2 Mo", size(1_260_000));
    }

    #[test]
    fn when_text_is_relative() {
        let now = dt(2026, 10, 14, 20, 0);
        assert_eq!(
            "Aujourd'hui, 19h20",
            when_text_utc(ms(dt(2026, 10, 14, 19, 20)), now)
        );
        assert_eq!(
            "Hier, 08h05",
            when_text_utc(ms(dt(2026, 10, 13, 8, 5)), now)
        );
        assert_eq!(
            "2 oct., 10h00",
            when_text_utc(ms(dt(2026, 10, 2, 10, 0)), now)
        );
        assert_eq!(
            "2 oct. 2025",
            when_text_utc(ms(dt(2025, 10, 2, 10, 0)), now)
        );
    }

    #[test]
    fn levels_follow_decibels() {
        assert_eq!(0.0, level(0));
        assert_eq!(0.0, level(-3));
        assert_eq!(1.0, level(32_767));
        assert_eq!(1.0, level(90_000));
        let whisper = level(300);
        let talk = level(5_000);
        assert!(whisper > 0.0 && whisper < talk && talk < 1.0);
    }

    #[test]
    fn downsample_keeps_peaks() {
        assert!(downsample(&[], 10).is_empty());
        assert_eq!(vec![0.1, 0.2], downsample(&[0.1, 0.2], 10));
        assert_eq!(vec![0.9, 0.5], downsample(&[0.1, 0.9, 0.2, 0.5], 2));
        assert_eq!(240, downsample(&vec![0.5; 10_000], 240).len());
    }

    #[test]
    fn meta_round_trips() {
        let wave: Vec<f32> = (0..1_000).map(|i| (i % 10) as f32 / 9.0).collect();
        let (dur, back) = decode_meta(Some(&encode_meta(42_500, &wave))).unwrap();
        assert_eq!(42_500, dur);
        assert_eq!(MAX_WAVE, back.len());
        assert!(back.iter().all(|&v| (0.0..=1.0).contains(&v)));
        assert!(decode_meta(None).is_none());
        assert!(decode_meta(Some(&[0; 3])).is_none());
        assert_eq!(
            Some((0, Vec::new())),
            decode_meta(Some(&encode_meta(0, &[])))
        );
    }

    #[test]
    fn newest_first_and_counts() {
        let a = MemoInfo {
            file_name: "a.m4a".into(),
            duration_ms: 2_000,
            size: 10,
            created_at: 1,
            wave: Vec::new(),
        };
        let b = MemoInfo {
            file_name: "b.m4a".into(),
            duration_ms: 40_000,
            size: 10,
            created_at: 5,
            wave: Vec::new(),
        };
        assert_eq!(
            vec!["b.m4a", "a.m4a"],
            sorted(&[a.clone(), b.clone()])
                .iter()
                .map(|m| m.file_name.as_str())
                .collect::<Vec<_>>()
        );
        assert_eq!("Aucun mémo", count_text(&[]));
        assert_eq!("1 mémo · 0:02", count_text(std::slice::from_ref(&a)));
        assert_eq!("2 mémos · 0:42", count_text(&[a, b.clone()]));
        assert_eq!("b", b.title());
    }

    #[test]
    fn seek_and_speed() {
        assert_eq!(5_000, seek_to(0.5, 10_000));
        assert_eq!(10_000, seek_to(3.0, 10_000));
        assert_eq!(0, seek_to(-1.0, 10_000));
        assert_eq!(1.5, next_speed(1.0));
        assert_eq!(1.0, next_speed(0.75));
        assert_eq!(1.5, next_speed(3.0));
        assert_eq!("1,5×", speed_text(1.5));
        assert_eq!("2×", speed_text(2.0));
        assert_eq!("0,75×", speed_text(0.75));
    }
}
