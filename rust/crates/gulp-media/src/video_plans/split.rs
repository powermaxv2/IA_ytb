//! The Découpe statut's arithmetic: where a long video is cut so each part fits in one WhatsApp
//! status, and how the parts are named. The cut itself is the Découpeur's. Pure.

use gulp_foundation::safe_names;

use super::trim::{TrimPlan, TrimRange};

/// Longest status a part must fit in (1 min per status, 30 s on older versions).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SplitLength {
    HalfMinute,
    Minute,
}

impl SplitLength {
    pub const ALL: &'static [Self] = &[Self::HalfMinute, Self::Minute];

    pub const fn ms(self) -> i64 {
        match self {
            Self::HalfMinute => 30_000,
            Self::Minute => 60_000,
        }
    }

    pub const fn label(self) -> &'static str {
        match self {
            Self::HalfMinute => "30 s",
            Self::Minute => "1 min",
        }
    }
}

/// Namespace for the Découpe statut's planning functions.
pub struct SplitPlan;

impl SplitPlan {
    /// More parts than this is not a status series any more.
    pub const MAX_PARTS: usize = 60;
    /// A last part shorter than this (fixed lengths) is dropped.
    pub const MIN_LAST_MS: i64 = 1_000;
    /// A copied part may run a little past its end; beyond this it is cut again exactly.
    pub const TOLERANCE_MS: i64 = 250;

    /// Number of parts for a video of `duration_ms`.
    pub fn count(duration_ms: i64, length: SplitLength) -> usize {
        if duration_ms <= 0 {
            return 0;
        }
        ((duration_ms + length.ms() - 1) / length.ms()) as usize
    }

    /// The parts of a video of `duration_ms`, in order, end to end.
    pub fn parts(duration_ms: i64, length: SplitLength, equal: bool) -> Vec<TrimRange> {
        let n = Self::count(duration_ms, length);
        if n == 0 {
            return Vec::new();
        }
        let n64 = n as i64;
        if equal {
            return (0..n64)
                .map(|i| TrimRange::new(duration_ms * i / n64, duration_ms * (i + 1) / n64))
                .collect();
        }
        let mut parts: Vec<TrimRange> = (0..n64)
            .map(|i| TrimRange::new(i * length.ms(), ((i + 1) * length.ms()).min(duration_ms)))
            .collect();
        if parts.len() > 1
            && parts
                .last()
                .is_some_and(|p| p.duration_ms() < Self::MIN_LAST_MS)
        {
            parts.pop();
        }
        parts
    }

    /// Why a video of `duration_ms` cannot be cut, or `None` when it can.
    pub fn refusal(duration_ms: i64, length: SplitLength) -> Option<String> {
        if duration_ms <= length.ms() {
            return Some(format!(
                "Cette vidéo tient déjà dans un seul statut ({}) : pas besoin de la couper.",
                Self::short(duration_ms)
            ));
        }
        let count = Self::count(duration_ms, length);
        if count > Self::MAX_PARTS {
            return Some(format!(
                "Il faudrait {count} statuts : {} au plus. Gardez d'abord le passage voulu avec le Découpeur.",
                Self::MAX_PARTS
            ));
        }
        None
    }

    /// Whether a part that came out `actual_ms` long must be cut again to fit in `length`.
    pub fn too_long(actual_ms: i64, length: SplitLength) -> bool {
        actual_ms > length.ms() + Self::TOLERANCE_MS
    }

    /// "1", or "01" in a series of ten or more (so the Gallery sorts the names in order).
    pub fn number(index: usize, count: usize) -> String {
        let width = count.to_string().len();
        format!("{:0>width$}", index + 1)
    }

    /// "vacances (statut 1 sur 3).mp4", "vacances (statut 04 sur 12).mp4".
    pub fn output_name(source_name: &str, index: usize, count: usize, ext: &str) -> String {
        let sanitized = safe_names::sanitize_default(source_name);
        let mut base = safe_names::base_of(&sanitized);
        if base.trim().is_empty() {
            base = "statut";
        }
        let suffix = format!(
            " (statut {} sur {count}).{}",
            Self::number(index, count),
            ext.to_lowercase()
        );
        let keep = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .max(1);
        let head: String = base.chars().take(keep).collect();
        head + &suffix
    }

    /// "0:43" (whole seconds, rounded down).
    pub fn short(ms: i64) -> String {
        let t = TrimPlan::timecode(ms);
        match t.rsplit_once('.') {
            Some((head, _)) => head.to_string(),
            None => t,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn r(a: i64, b: i64) -> TrimRange {
        TrimRange::new(a, b)
    }

    #[test]
    fn count_rounds_up() {
        assert_eq!(SplitPlan::count(0, SplitLength::Minute), 0);
        assert_eq!(SplitPlan::count(60_000, SplitLength::Minute), 1);
        assert_eq!(SplitPlan::count(60_001, SplitLength::Minute), 2);
        assert_eq!(SplitPlan::count(130_000, SplitLength::Minute), 3);
        assert_eq!(SplitPlan::count(130_000, SplitLength::HalfMinute), 5);
    }

    #[test]
    fn equal_parts_are_the_same_length_and_end_to_end() {
        let parts = SplitPlan::parts(130_000, SplitLength::Minute, true);
        assert_eq!(
            parts,
            vec![r(0, 43_333), r(43_333, 86_666), r(86_666, 130_000)]
        );
        for w in parts.windows(2) {
            assert_eq!(w[0].end_ms, w[1].start_ms);
        }
        assert!(parts.iter().all(|p| p.duration_ms() <= 60_000));
    }

    #[test]
    fn fixed_parts_leave_the_rest_at_the_end() {
        assert_eq!(
            SplitPlan::parts(130_000, SplitLength::Minute, false),
            vec![r(0, 60_000), r(60_000, 120_000), r(120_000, 130_000)]
        );
        assert_eq!(
            SplitPlan::parts(60_400, SplitLength::HalfMinute, false),
            vec![r(0, 30_000), r(30_000, 60_000)]
        );
    }

    #[test]
    fn every_part_fits_in_a_status() {
        for duration in [61_000i64, 119_999, 600_000, 3_599_999] {
            for &length in SplitLength::ALL {
                for equal in [true, false] {
                    let parts = SplitPlan::parts(duration, length, equal);
                    assert_eq!(parts.first().unwrap().start_ms, 0);
                    assert!(duration - parts.last().unwrap().end_ms < SplitPlan::MIN_LAST_MS);
                    for p in &parts {
                        assert!(
                            (1..=length.ms()).contains(&p.duration_ms()),
                            "{duration} {length:?} {equal}"
                        );
                    }
                }
            }
        }
    }

    #[test]
    fn short_or_huge_videos_are_refused() {
        assert!(SplitPlan::refusal(45_000, SplitLength::Minute).is_some());
        assert!(SplitPlan::refusal(60_000, SplitLength::Minute).is_some());
        assert!(SplitPlan::refusal(61_000, SplitLength::Minute).is_none());
        assert!(SplitPlan::refusal(45_000, SplitLength::HalfMinute).is_none());
        assert!(SplitPlan::refusal(60 * 60_000, SplitLength::Minute).is_none());
        assert!(SplitPlan::refusal(60 * 60_000 + 1, SplitLength::Minute).is_some());
    }

    #[test]
    fn a_copy_running_past_the_limit_is_cut_again() {
        assert!(!SplitPlan::too_long(60_000, SplitLength::Minute));
        assert!(!SplitPlan::too_long(60_250, SplitLength::Minute));
        assert!(SplitPlan::too_long(61_500, SplitLength::Minute));
    }

    #[test]
    fn names_sort_in_order() {
        assert_eq!(
            SplitPlan::output_name("vacances.mp4", 0, 3, "mp4"),
            "vacances (statut 1 sur 3).mp4"
        );
        assert_eq!(
            SplitPlan::output_name("vacances.MOV", 3, 12, "MP4"),
            "vacances (statut 04 sur 12).mp4"
        );
        assert_eq!(
            SplitPlan::output_name("", 1, 2, "mkv"),
            "fichier (statut 2 sur 2).mkv"
        );
        let long = SplitPlan::output_name(&format!("{}.mp4", "x".repeat(400)), 0, 2, "mp4");
        assert!(long.ends_with(" (statut 1 sur 2).mp4"));
    }

    #[test]
    fn short_time() {
        assert_eq!(SplitPlan::short(43_333), "0:43");
        assert_eq!(SplitPlan::short(60_000), "1:00");
    }
}
