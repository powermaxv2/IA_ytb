//! Named countdown timers and stopwatch with laps, French duration formatting,
//! and line-based persistence.
//!
//! Mirrors `core/timer/Timers.kt`.

use std::collections::HashSet;

use serde::{Deserialize, Serialize};

/// Maximum number of concurrent timers.
pub const MAX_COUNT: usize = 12;

/// Maximum timer name length in characters.
pub const MAX_NAME: usize = 24;

/// Maximum number of laps stored on the stopwatch.
pub const MAX_LAPS: usize = 99;

/// Longest countdown duration: 23 h 59 min 59 s in milliseconds.
pub const MAX_DURATION_MS: i64 = (23 * 3600 + 59 * 60 + 59) * 1000;

/// One-tap duration presets in seconds.
pub const PRESETS: &[i32] = &[60, 3 * 60, 5 * 60, 10 * 60, 15 * 60, 25 * 60, 45 * 60, 3600];

/// Suggested French timer names when the input is blank.
pub const NAME_IDEAS: &[&str] = &[
    "Pâtes", "Œufs", "Four", "Lessive", "Sieste", "Parking", "Thé", "Pause",
];

/// One named countdown.
///
/// When running, `ends_at` is `Some(epoch_ms)`. When paused or waiting, `left_ms` holds remaining time.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TimerItem {
    pub id: i64,
    pub name: String,
    pub duration_ms: i64,
    pub ends_at: Option<i64>,
    pub left_ms: i64,
}

impl TimerItem {
    /// Returns `true` while the timer is actively counting (or ringing).
    pub const fn running(&self) -> bool {
        self.ends_at.is_some()
    }

    /// Time left at `now` (epoch ms), clamped at `0`.
    pub fn left(&self, now: i64) -> i64 {
        self.ends_at.map_or(self.left_ms, |e| (e - now).max(0))
    }

    /// Returns `true` when the timer reached zero while running and has not been silenced yet.
    pub fn ringing(&self, now: i64) -> bool {
        self.ends_at.is_some_and(|e| now >= e)
    }

    /// Returns `true` if started at least once and not reset to full duration.
    pub fn touched(&self, now: i64) -> bool {
        self.running() || self.left(now) != self.duration_ms
    }

    /// Elapsed progress share in `[0.0, 1.0]`.
    pub fn progress(&self, now: i64) -> f32 {
        if self.duration_ms <= 0 {
            1.0
        } else {
            (1.0 - self.left(now) as f32 / self.duration_ms as f32).clamp(0.0, 1.0)
        }
    }
}

/// Stopwatch state stored via wall-clock timestamps (`started_at`) and accumulated `stopped_ms`.
///
/// Each element of `laps` is the cumulative elapsed time at that lap, oldest first.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
pub struct Stopwatch {
    pub started_at: Option<i64>,
    pub stopped_ms: i64,
    pub laps: Vec<i64>,
}

impl Stopwatch {
    /// Returns `true` while the stopwatch is running.
    pub const fn running(&self) -> bool {
        self.started_at.is_some()
    }

    /// Total elapsed milliseconds at `now`.
    pub fn elapsed(&self, now: i64) -> i64 {
        self.stopped_ms + self.started_at.map_or(0, |s| (now - s).max(0))
    }

    /// Returns `true` when stopped at zero with no recorded laps.
    pub fn idle(&self) -> bool {
        !self.running() && self.stopped_ms == 0 && self.laps.is_empty()
    }
}

/// One formatted row in the stopwatch laps list.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct Lap {
    pub number: usize,
    pub split_ms: i64,
    pub total_ms: i64,
    pub best: bool,
    pub worst: bool,
}

// MARK: - Timers

/// Adds a new countdown to `list` (no-op if already at [`MAX_COUNT`]).
pub fn add(
    list: &[TimerItem],
    name: &str,
    duration_ms: i64,
    now: i64,
    start: bool,
) -> Vec<TimerItem> {
    if list.len() >= MAX_COUNT {
        return list.to_vec();
    }
    let duration = duration_ms.clamp(1000, MAX_DURATION_MS);
    let id = list.iter().map(|t| t.id).max().unwrap_or(0) + 1;
    let trimmed: String = name.trim().chars().take(MAX_NAME).collect();
    let clean = if trimmed.is_empty() {
        default_name(list)
    } else {
        trimmed
    };
    let item = TimerItem {
        id,
        name: clean,
        duration_ms: duration,
        ends_at: start.then_some(now + duration),
        left_ms: duration,
    };
    let mut out = list.to_vec();
    out.push(item);
    out
}

/// Generates `"Minuteur N"` avoiding names already present in `list`.
pub fn default_name(list: &[TimerItem]) -> String {
    let used: HashSet<&str> = list.iter().map(|t| t.name.as_str()).collect();
    let mut n = list.len() + 1;
    loop {
        let candidate = format!("Minuteur {n}");
        if !used.contains(candidate.as_str()) {
            return candidate;
        }
        n += 1;
    }
}

/// Starts (or resumes) the timer with `id` at wall-clock `now`.
pub fn start(list: &[TimerItem], id: i64, now: i64) -> Vec<TimerItem> {
    list.iter()
        .map(|t| {
            if t.id != id || t.running() {
                t.clone()
            } else {
                let left = if t.left_ms <= 0 {
                    t.duration_ms
                } else {
                    t.left_ms
                };
                TimerItem {
                    ends_at: Some(now + left),
                    left_ms: left,
                    ..t.clone()
                }
            }
        })
        .collect()
}

/// Pauses a running, non-ringing timer at `now`.
pub fn pause(list: &[TimerItem], id: i64, now: i64) -> Vec<TimerItem> {
    list.iter()
        .map(|t| {
            if t.id != id || !t.running() || t.ringing(now) {
                t.clone()
            } else {
                TimerItem {
                    ends_at: None,
                    left_ms: t.left(now),
                    ..t.clone()
                }
            }
        })
        .collect()
}

/// Resets timer `id` back to its full duration and stops/silences it.
pub fn reset(list: &[TimerItem], id: i64) -> Vec<TimerItem> {
    list.iter()
        .map(|t| {
            if t.id != id {
                t.clone()
            } else {
                TimerItem {
                    ends_at: None,
                    left_ms: t.duration_ms,
                    ..t.clone()
                }
            }
        })
        .collect()
}

/// Adds one minute to timer `id` (snoozes a ringing timer for 1 minute from `now`).
pub fn plus_minute(list: &[TimerItem], id: i64, now: i64) -> Vec<TimerItem> {
    list.iter()
        .map(|t| {
            if t.id != id {
                t.clone()
            } else if t.ringing(now) {
                TimerItem {
                    ends_at: Some(now + 60_000),
                    ..t.clone()
                }
            } else if let Some(ends_at) = t.ends_at {
                TimerItem {
                    ends_at: Some((ends_at + 60_000).min(now + MAX_DURATION_MS)),
                    ..t.clone()
                }
            } else {
                TimerItem {
                    left_ms: (t.left_ms + 60_000).min(MAX_DURATION_MS),
                    ..t.clone()
                }
            }
        })
        .collect()
}

/// Removes timer `id` from `list`.
pub fn remove(list: &[TimerItem], id: i64) -> Vec<TimerItem> {
    list.iter().filter(|t| t.id != id).cloned().collect()
}

/// Renames timer `id` (blank names leave the existing name unchanged).
pub fn rename(list: &[TimerItem], id: i64, name: &str) -> Vec<TimerItem> {
    list.iter()
        .map(|t| {
            if t.id != id {
                t.clone()
            } else {
                let clean: String = name.trim().chars().take(MAX_NAME).collect();
                if clean.is_empty() {
                    t.clone()
                } else {
                    TimerItem {
                        name: clean,
                        ..t.clone()
                    }
                }
            }
        })
        .collect()
}

/// Returns the running, non-ringing timer that will expire soonest, if any.
pub fn next(list: &[TimerItem], now: i64) -> Option<&TimerItem> {
    list.iter()
        .filter(|t| t.running() && !t.ringing(now))
        .min_by_key(|t| t.ends_at.unwrap_or(i64::MAX))
}

// MARK: - Stopwatch

/// Starts or resumes the stopwatch at `now`.
pub fn start_watch(w: &Stopwatch, now: i64) -> Stopwatch {
    if w.running() {
        w.clone()
    } else {
        Stopwatch {
            started_at: Some(now),
            ..w.clone()
        }
    }
}

/// Pauses the stopwatch at `now`.
pub fn pause_watch(w: &Stopwatch, now: i64) -> Stopwatch {
    if !w.running() {
        w.clone()
    } else {
        Stopwatch {
            started_at: None,
            stopped_ms: w.elapsed(now),
            laps: w.laps.clone(),
        }
    }
}

/// Records a lap at `now` while running (up to [`MAX_LAPS`]).
pub fn lap(w: &Stopwatch, now: i64) -> Stopwatch {
    if !w.running() || w.laps.len() >= MAX_LAPS {
        return w.clone();
    }
    let mut laps = w.laps.clone();
    laps.push(w.elapsed(now));
    Stopwatch {
        started_at: w.started_at,
        stopped_ms: w.stopped_ms,
        laps,
    }
}

/// Returns a fresh idle stopwatch.
pub fn reset_watch() -> Stopwatch {
    Stopwatch::default()
}

/// Computes lap entries newest-first, flagging fastest (`best`) and slowest (`worst`) once there are at least 2 distinct splits.
pub fn laps(w: &Stopwatch) -> Vec<Lap> {
    let splits: Vec<i64> = w
        .laps
        .iter()
        .enumerate()
        .map(|(i, &total)| total - if i == 0 { 0 } else { w.laps[i - 1] })
        .collect();

    // Match Kotlin's minByOrNull / maxByOrNull: first index wins ties.
    let (best_idx, worst_idx) = if splits.len() >= 2 {
        let mut best = 0;
        let mut worst = 0;
        for (i, &split) in splits.iter().enumerate().skip(1) {
            if split < splits[best] {
                best = i;
            }
            if split > splits[worst] {
                worst = i;
            }
        }
        (Some(best), Some(worst))
    } else {
        (None, None)
    };

    (0..splits.len())
        .rev()
        .map(|i| Lap {
            number: i + 1,
            split_ms: splits[i],
            total_ms: w.laps[i],
            best: Some(i) == best_idx && best_idx != worst_idx,
            worst: Some(i) == worst_idx && best_idx != worst_idx,
        })
        .collect()
}

/// Formats all recorded laps oldest-first for clipboard export.
pub fn laps_text(w: &Stopwatch) -> String {
    laps(w)
        .into_iter()
        .rev()
        .map(|l| {
            format!(
                "Tour {} : {} (total {})",
                l.number,
                watch(l.split_ms),
                watch(l.total_ms)
            )
        })
        .collect::<Vec<_>>()
        .join("\n")
}

// MARK: - Formatting

/// Formats remaining countdown milliseconds (`"4:05"`, `"1:02:03"`), rounding up so `"0:00"` appears only at `0`.
pub fn clock(ms: i64) -> String {
    let total = ms.max(0).saturating_add(999) / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

/// Formats stopwatch milliseconds to hundredths (`"00:07.42"`, `"1:02:03.40"`), rounded down.
pub fn watch(ms: i64) -> String {
    let v = ms.max(0);
    let cs = (v % 1000) / 10;
    let total = v / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}.{cs:02}")
    } else {
        format!("{m:02}:{s:02}.{cs:02}")
    }
}

/// Formats a duration in short French words (`"1 min"`, `"1 h 30"`, `"45 s"`, `"2 min 30"`).
pub fn words(ms: i64) -> String {
    let total = ms / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 && m > 0 {
        format!("{h} h {m:02}")
    } else if h > 0 {
        format!("{h} h")
    } else if m > 0 && s > 0 {
        format!("{m} min {s:02}")
    } else if m > 0 {
        format!("{m} min")
    } else {
        format!("{s} s")
    }
}

/// Splits `ms` into `(hours, minutes, seconds)`.
pub const fn parts(ms: i64) -> (i32, i32, i32) {
    let total = (ms / 1000) as i32;
    (total / 3600, (total % 3600) / 60, total % 60)
}

/// Combines clamped `(hours, minutes, seconds)` into milliseconds.
pub fn of_parts(h: i32, m: i32, s: i32) -> i64 {
    (i64::from(h.clamp(0, 23)) * 3600 + i64::from(m.clamp(0, 59)) * 60 + i64::from(s.clamp(0, 59)))
        * 1000
}

// MARK: - Storage

/// Encodes timers as newline-separated `id|duration|endsAt|left|name` records.
pub fn encode(list: &[TimerItem]) -> String {
    list.iter()
        .map(|t| {
            let safe_name = t.name.replace('\n', " ").replace('|', "/");
            format!(
                "{}|{}|{}|{}|{}",
                t.id,
                t.duration_ms,
                t.ends_at.unwrap_or(-1),
                t.left_ms,
                safe_name
            )
        })
        .collect::<Vec<_>>()
        .join("\n")
}

/// Decodes records produced by [`encode`], skipping malformed lines and deduplicating by `id`.
pub fn decode(raw: Option<&str>) -> Vec<TimerItem> {
    let Some(raw) = raw else {
        return Vec::new();
    };
    let mut seen_ids: HashSet<i64> = HashSet::new();
    let mut out: Vec<TimerItem> = Vec::new();
    for line in raw.lines() {
        let p: Vec<&str> = line.splitn(5, '|').collect();
        if p.len() < 5 {
            continue;
        }
        let Ok(id) = p[0].parse::<i64>() else {
            continue;
        };
        let Ok(duration) = p[1].parse::<i64>() else {
            continue;
        };
        if !(1000..=MAX_DURATION_MS).contains(&duration) {
            continue;
        }
        let ends_at = p[2].parse::<i64>().ok().filter(|&v| v >= 0);
        let left = p[3]
            .parse::<i64>()
            .map_or(duration, |v| v.clamp(0, duration));
        let raw_name: String = p[4].chars().take(MAX_NAME).collect();
        let name = if raw_name.trim().is_empty() {
            "Minuteur".to_string()
        } else {
            raw_name
        };
        if seen_ids.insert(id) {
            out.push(TimerItem {
                id,
                name,
                duration_ms: duration,
                ends_at,
                left_ms: left,
            });
            if out.len() >= MAX_COUNT {
                break;
            }
        }
    }
    out
}

/// Encodes stopwatch state as `startedAt|stoppedMs|lap1,lap2,...`.
pub fn encode_watch(w: &Stopwatch) -> String {
    let laps_str = w
        .laps
        .iter()
        .map(i64::to_string)
        .collect::<Vec<_>>()
        .join(",");
    format!(
        "{}|{}|{}",
        w.started_at.unwrap_or(-1),
        w.stopped_ms,
        laps_str
    )
}

/// Decodes a stopwatch record produced by [`encode_watch`], returning an idle stopwatch on invalid input.
pub fn decode_watch(raw: Option<&str>) -> Stopwatch {
    let Some(raw) = raw else {
        return Stopwatch::default();
    };
    let p: Vec<&str> = raw.split('|').collect();
    if p.len() < 3 {
        return Stopwatch::default();
    }
    let laps: Vec<i64> = p[2]
        .split(',')
        .filter_map(|s| s.parse::<i64>().ok().filter(|&v| v >= 0))
        .take(MAX_LAPS)
        .collect();
    Stopwatch {
        started_at: p[0].parse::<i64>().ok().filter(|&v| v >= 0),
        stopped_ms: p[1].parse::<i64>().map_or(0, |v| v.max(0)),
        laps,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const T0: i64 = 1_700_000_000_000;

    #[test]
    fn add_starts_and_names_timers() {
        let list = add(&[], "  Pâtes ", 9 * 60_000, T0, true);
        let list = add(&list, "", 60_000, T0, true);
        assert_eq!(
            vec!["Pâtes", "Minuteur 2"],
            list.iter().map(|t| t.name.as_str()).collect::<Vec<_>>()
        );
        assert_eq!(vec![1, 2], list.iter().map(|t| t.id).collect::<Vec<_>>());
        assert_eq!(Some(T0 + 9 * 60_000), list[0].ends_at);
        assert_eq!(9 * 60_000, list[0].left(T0));
        assert_eq!(4 * 60_000, list[0].left(T0 + 5 * 60_000));
    }

    #[test]
    fn duration_is_clamped_and_count_limited() {
        let one = add(&[], "x", 10, T0, true);
        assert_eq!(1000, one[0].duration_ms);
        let big = add(&[], "x", i64::MAX, T0, true);
        assert_eq!(MAX_DURATION_MS, big[0].duration_ms);
        let mut list = Vec::new();
        for i in 0..20 {
            list = add(&list, &format!("t{i}"), 60_000, T0, true);
        }
        assert_eq!(MAX_COUNT, list.len());
    }

    #[test]
    fn pause_keeps_what_is_left_and_start_resumes() {
        let list = add(&[], "Four", 10 * 60_000, T0, true);
        let list = pause(&list, 1, T0 + 3 * 60_000);
        assert!(!list[0].running());
        assert_eq!(7 * 60_000, list[0].left(T0 + 99 * 60_000));
        assert!(list[0].touched(T0));
        let list = start(&list, 1, T0 + 20 * 60_000);
        assert_eq!(Some(T0 + 27 * 60_000), list[0].ends_at);
    }

    #[test]
    fn ringing_then_stop_resets_to_full_duration() {
        let list = add(&[], "Thé", 3 * 60_000, T0, true);
        let after = T0 + 3 * 60_000;
        assert!(list[0].ringing(after));
        assert_eq!(0, list[0].left(after + 5_000));
        assert_eq!(1.0, list[0].progress(after));
        // A ringing timer cannot be "paused" at zero.
        assert_eq!(list, pause(&list, 1, after));
        let list = reset(&list, 1);
        assert!(!list[0].running());
        assert_eq!(3 * 60_000, list[0].left(after));
        assert!(!list[0].touched(after));
    }

    #[test]
    fn plus_minute_snoozes_or_extends() {
        let list = add(&[], "Œufs", 60_000, T0, true);
        let list = plus_minute(&list, 1, T0 + 10_000);
        assert_eq!(Some(T0 + 120_000), list[0].ends_at);
        let ring = T0 + 200_000;
        let list = plus_minute(&list, 1, ring);
        assert_eq!(Some(ring + 60_000), list[0].ends_at);
        let list = pause(&list, 1, ring);
        let list = plus_minute(&list, 1, ring);
        assert_eq!(120_000, list[0].left_ms);
    }

    #[test]
    fn next_is_the_soonest_running() {
        let list = add(&[], "a", 10 * 60_000, T0, true);
        let list = add(&list, "b", 2 * 60_000, T0, true);
        let list = add(&list, "c", 60_000, T0, false);
        assert_eq!(Some("b"), next(&list, T0).map(|t| t.name.as_str()));
        assert_eq!(
            Some("a"),
            next(&list, T0 + 3 * 60_000).map(|t| t.name.as_str())
        );
        assert!(next(&remove(&list, 1), T0 + 3 * 60_000).is_none());
    }

    #[test]
    fn stopwatch_counts_across_pauses() {
        let w = start_watch(&Stopwatch::default(), T0);
        assert_eq!(5_000, w.elapsed(T0 + 5_000));
        let w = pause_watch(&w, T0 + 5_000);
        assert_eq!(5_000, w.elapsed(T0 + 60_000));
        let w = start_watch(&w, T0 + 60_000);
        assert_eq!(7_500, w.elapsed(T0 + 62_500));
        assert!(!w.idle());
        assert!(reset_watch().idle());
    }

    #[test]
    fn laps_mark_fastest_and_slowest() {
        let w = start_watch(&Stopwatch::default(), T0);
        let w = lap(&w, T0 + 30_000); // 30 s
        let w = lap(&w, T0 + 55_000); // 25 s
        let w = lap(&w, T0 + 95_000); // 40 s
        let ls = laps(&w);
        assert_eq!(
            vec![3, 2, 1],
            ls.iter().map(|l| l.number).collect::<Vec<_>>()
        );
        assert_eq!(
            vec![40_000, 25_000, 30_000],
            ls.iter().map(|l| l.split_ms).collect::<Vec<_>>()
        );
        assert!(ls.iter().find(|l| l.number == 2).unwrap().best);
        assert!(ls.iter().find(|l| l.number == 3).unwrap().worst);
        let first = ls.iter().find(|l| l.number == 1).unwrap();
        assert!(!first.best && !first.worst);

        // One lap: neither best nor worst. A paused watch takes no lap.
        let one = laps(&lap(&start_watch(&Stopwatch::default(), T0), T0 + 1000));
        assert!(!one[0].best && !one[0].worst);
        assert_eq!(
            w.laps,
            lap(&pause_watch(&w, T0 + 99_000), T0 + 100_000).laps
        );
        assert_eq!(
            "Tour 1 : 00:30.00 (total 00:30.00)\nTour 2 : 00:25.00 (total 00:55.00)\nTour 3 : 00:40.00 (total 01:35.00)",
            laps_text(&w)
        );

        // Equal laps: neither marked best nor worst.
        let eq_w = lap(
            &lap(&start_watch(&Stopwatch::default(), T0), T0 + 10_000),
            T0 + 20_000,
        );
        assert!(laps(&eq_w).iter().all(|l| !l.best && !l.worst));
    }

    #[test]
    fn formats() {
        assert_eq!("5:00", clock(300_000));
        assert_eq!("4:05", clock(244_001));
        assert_eq!("0:00", clock(0));
        assert_eq!("0:01", clock(1));
        assert_eq!("1:02:03", clock(3_723_000));
        assert_eq!("00:07.42", watch(7_429));
        assert_eq!("1:02:03.40", watch(3_723_400));
        assert_eq!("1 min", words(60_000));
        assert_eq!("2 min 30", words(150_000));
        assert_eq!("1 h 30", words(5_400_000));
        assert_eq!("1 h", words(3_600_000));
        assert_eq!("45 s", words(45_000));
        assert_eq!((1, 2, 3), parts(3_723_000));
        assert_eq!(3_723_000, of_parts(1, 2, 3));
        assert_eq!(of_parts(23, 59, 59), of_parts(40, 99, 99));
    }

    #[test]
    fn storage_round_trips_and_skips_junk() {
        let list = add(&[], "Lessive | couleurs", 45 * 60_000, T0, true);
        let list = pause(&add(&list, "Sieste", 20 * 60_000, T0, true), 2, T0 + 60_000);
        let back = decode(Some(&encode(&list)));
        assert_eq!("Lessive / couleurs", back[0].name);
        assert_eq!(list[0].ends_at, back[0].ends_at);
        assert_eq!(list[1], back[1]);
        assert_eq!(
            1,
            decode(Some("junk\n1|5000|-1|9999999|x\n2|0|-1|0|bad")).len()
        );
        assert_eq!(5000, decode(Some("1|5000|-1|9999999|x"))[0].left_ms);
        assert!(decode(None).is_empty());

        let w = lap(&start_watch(&Stopwatch::default(), T0), T0 + 1234);
        assert_eq!(w, decode_watch(Some(&encode_watch(&w))));
        let paused = pause_watch(&w, T0 + 5000);
        assert_eq!(paused, decode_watch(Some(&encode_watch(&paused))));
        assert!(decode_watch(Some("nope")).idle());
    }
}
