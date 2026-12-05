//! Batch file rename rules, natural ordering, collision/detour detection, and EXIF date parsing
//! mirroring `core/rename/RenameRule.kt`.

use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use gulp_foundation::safe_names;
use regex::Regex;
use serde::{Deserialize, Serialize};

use crate::unicode_util::{civil_from_days, days_from_civil};

/// Longest counter padding offered (`000001`).
pub const MAX_DIGITS: u32 = 6;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum NameDateFormat {
    Day,
    Compact,
    Stamp,
    French,
    Month,
}

impl NameDateFormat {
    pub fn label(self) -> &'static str {
        match self {
            Self::Day => "2026-10-13",
            Self::Compact => "20261013",
            Self::Stamp => "20261013_184207",
            Self::French => "13-10-2026",
            Self::Month => "2026-10",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum NameCase {
    Keep,
    Lower,
    Upper,
    Title,
}

impl NameCase {
    pub fn label(self) -> &'static str {
        match self {
            Self::Keep => "Tel quel",
            Self::Lower => "minuscules",
            Self::Upper => "MAJUSCULES",
            Self::Title => "Première Lettre",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum RenameOrder {
    Picked,
    Name,
    Date,
}

impl RenameOrder {
    pub fn label(self) -> &'static str {
        match self {
            Self::Picked => "Choix",
            Self::Name => "Nom",
            Self::Date => "Date",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum NameBlock {
    Text(String),
    Counter { start: i32, step: i32, digits: u32 },
    Date(NameDateFormat),
    Original,
}

impl NameBlock {
    pub fn default_counter() -> Self {
        Self::Counter {
            start: 1,
            step: 1,
            digits: 3,
        }
    }

    pub fn default_date() -> Self {
        Self::Date(NameDateFormat::Day)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RenameRule {
    pub blocks: Vec<NameBlock>,
    pub find: String,
    pub replace: String,
    pub ignore_case: bool,
    pub case: NameCase,
    pub order: RenameOrder,
}

impl Default for RenameRule {
    fn default() -> Self {
        Self {
            blocks: vec![NameBlock::Original],
            find: String::new(),
            replace: String::new(),
            ignore_case: true,
            case: NameCase::Keep,
            order: RenameOrder::Picked,
        }
    }
}

impl RenameRule {
    /// Ready-made rename rule presets shown as chips.
    pub fn presets() -> Vec<(String, Self)> {
        vec![
            (
                "Date + n°".to_string(),
                Self {
                    blocks: vec![
                        NameBlock::default_date(),
                        NameBlock::Text("_".to_string()),
                        NameBlock::default_counter(),
                    ],
                    ..Self::default()
                },
            ),
            (
                "Texte + n°".to_string(),
                Self {
                    blocks: vec![
                        NameBlock::Text("Vacances_".to_string()),
                        NameBlock::default_counter(),
                    ],
                    ..Self::default()
                },
            ),
            (
                "Remplacer".to_string(),
                Self {
                    find: "IMG_".to_string(),
                    replace: "Photo_".to_string(),
                    ..Self::default()
                },
            ),
            (
                "Minuscules".to_string(),
                Self {
                    case: NameCase::Lower,
                    ..Self::default()
                },
            ),
        ]
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RenameSource {
    pub key: String,
    pub name: String,
    pub taken_at: Option<i64>,
    pub modified_at: Option<i64>,
    pub renamable: bool,
}

impl RenameSource {
    pub fn date(&self) -> Option<i64> {
        self.taken_at.or(self.modified_at)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum RowStatus {
    Ready,
    Same,
    Clash,
    Empty,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RenameRow {
    pub source: RenameSource,
    pub new_name: String,
    pub status: RowStatus,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RenamePreview {
    pub rows: Vec<RenameRow>,
}

impl RenamePreview {
    pub fn ready(&self) -> Vec<&RenameRow> {
        self.rows
            .iter()
            .filter(|r| r.status == RowStatus::Ready)
            .collect()
    }

    pub fn clashes(&self) -> usize {
        self.rows
            .iter()
            .filter(|r| r.status == RowStatus::Clash)
            .count()
    }

    pub fn unchanged(&self) -> usize {
        self.rows
            .iter()
            .filter(|r| r.status == RowStatus::Same)
            .count()
    }

    pub fn empty(&self) -> usize {
        self.rows
            .iter()
            .filter(|r| r.status == RowStatus::Empty)
            .count()
    }

    pub fn copies(&self) -> usize {
        self.ready()
            .into_iter()
            .filter(|r| !r.source.renamable)
            .count()
    }
}

fn norm_key(name: &str) -> String {
    name.to_lowercase()
}

/// Computes the rename preview for `files` under `rule`, detecting case-insensitive clashes
/// against both other batch outputs and untouched `taken` folder names.
pub fn preview(
    files: &[RenameSource],
    rule: &RenameRule,
    taken: &HashSet<String>,
    utc_offset_seconds: i32,
) -> RenamePreview {
    let sorted = sort_files(files, rule.order);
    let pairs: Vec<(RenameSource, Option<String>)> = sorted
        .into_iter()
        .enumerate()
        .map(|(idx, file)| {
            let next = new_name(&file, idx, rule, utc_offset_seconds);
            (file, next)
        })
        .collect();

    let mut counts: HashMap<String, usize> = HashMap::new();
    for (_, name) in &pairs {
        if let Some(n) = name {
            *counts.entry(norm_key(n)).or_insert(0) += 1;
        }
    }
    let blocked: HashSet<String> = taken.iter().map(|t| norm_key(t)).collect();

    let mut rows: Vec<RenameRow> = pairs
        .into_iter()
        .map(|(file, name)| {
            let status = match &name {
                None => RowStatus::Empty,
                Some(n) if n == &file.name => RowStatus::Same,
                Some(n) if counts.get(&norm_key(n)).copied().unwrap_or(0) > 1 => RowStatus::Clash,
                Some(n) if blocked.contains(&norm_key(n)) => RowStatus::Clash,
                Some(_) => RowStatus::Ready,
            };
            let new_name = name.unwrap_or_else(|| file.name.clone());
            RenameRow {
                source: file,
                new_name,
                status,
            }
        })
        .collect();

    let kept: HashSet<String> = rows
        .iter()
        .filter(|r| r.status != RowStatus::Ready)
        .map(|r| norm_key(&r.source.name))
        .collect();
    for row in &mut rows {
        if row.status == RowStatus::Ready && kept.contains(&norm_key(&row.new_name)) {
            row.status = RowStatus::Clash;
        }
    }
    RenamePreview { rows }
}

/// Returns keys of ready rows whose target name collides (case-insensitively) with an existing
/// source name in the batch and therefore needs a temporary-name detour during in-place rename.
pub fn needs_detour(rows: &[RenameRow]) -> HashSet<String> {
    let current: HashSet<String> = rows.iter().map(|r| norm_key(&r.source.name)).collect();
    rows.iter()
        .filter(|r| r.status == RowStatus::Ready && current.contains(&norm_key(&r.new_name)))
        .map(|r| r.source.key.clone())
        .collect()
}

/// Sorts `files` according to `order`.
pub fn sort_files(files: &[RenameSource], order: RenameOrder) -> Vec<RenameSource> {
    let mut out = files.to_vec();
    match order {
        RenameOrder::Picked => {}
        RenameOrder::Name => out.sort_by(|a, b| natural_cmp(&a.name, &b.name)),
        RenameOrder::Date => out.sort_by(|a, b| match (a.date(), b.date()) {
            (Some(da), Some(db)) => da.cmp(&db).then_with(|| natural_cmp(&a.name, &b.name)),
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (None, None) => natural_cmp(&a.name, &b.name),
        }),
    }
    out
}

/// Computes the new sanitized filename for `file` at sorted `index`, or `None` if empty.
pub fn new_name(
    file: &RenameSource,
    index: usize,
    rule: &RenameRule,
    utc_offset_seconds: i32,
) -> Option<String> {
    let original = safe_names::base_of(&file.name);
    let ext = extension_preserving_case(&file.name);
    let mut built = String::new();
    for block in &rule.blocks {
        match block {
            NameBlock::Text(t) => built.push_str(t),
            NameBlock::Original => built.push_str(original),
            NameBlock::Counter {
                start,
                step,
                digits,
            } => built.push_str(&format_counter(*start, *step, *digits, index)),
            NameBlock::Date(fmt) => match file.date() {
                Some(ms) => built.push_str(&format_date(ms, *fmt, utc_offset_seconds)),
                None => built.push_str("sans-date"),
            },
        }
    }
    let replaced = if rule.find.is_empty() {
        built
    } else if rule.ignore_case {
        replace_ignore_case(&built, &rule.find, &rule.replace)
    } else {
        built.replace(&rule.find, &rule.replace)
    };
    let cased = apply_case(&replaced, rule.case);
    let cleaned = clean_base(&cased)?;
    let full = if ext.is_empty() {
        cleaned
    } else {
        format!("{cleaned}.{ext}")
    };
    Some(safe_names::sanitize_default(&full))
}

fn replace_ignore_case(haystack: &str, needle: &str, replacement: &str) -> String {
    if needle.is_empty() {
        return haystack.to_string();
    }
    let pat = format!("(?i){}", regex::escape(needle));
    match Regex::new(&pat) {
        Ok(re) => re
            .replace_all(haystack, regex::NoExpand(replacement))
            .into_owned(),
        Err(_) => haystack.to_string(),
    }
}

/// Formats one counter value (`start + step * index`) padded to `digits.clamp(1, MAX_DIGITS)`.
pub fn format_counter(start: i32, step: i32, digits: u32, index: usize) -> String {
    let value = i64::from(start) + i64::from(step) * (index as i64);
    let width = digits.clamp(1, MAX_DIGITS) as usize;
    let abs_str = value.unsigned_abs().to_string();
    let padded = if abs_str.len() < width {
        format!("{}{abs_str}", "0".repeat(width - abs_str.len()))
    } else {
        abs_str
    };
    if value < 0 {
        format!("-{padded}")
    } else {
        padded
    }
}

/// Formats `epoch_ms` in local time shifted by `utc_offset_seconds`.
pub fn format_date(epoch_ms: i64, format: NameDateFormat, utc_offset_seconds: i32) -> String {
    let local_sec = epoch_ms.div_euclid(1000) + i64::from(utc_offset_seconds);
    let days = local_sec.div_euclid(86_400);
    let rem = local_sec.rem_euclid(86_400) as u32;
    let (y, m, d) = civil_from_days(days);
    let h = rem / 3600;
    let mi = (rem % 3600) / 60;
    let s = rem % 60;
    match format {
        NameDateFormat::Day => format!("{y:04}-{m:02}-{d:02}"),
        NameDateFormat::Compact => format!("{y:04}{m:02}{d:02}"),
        NameDateFormat::Stamp => format!("{y:04}{m:02}{d:02}_{h:02}{mi:02}{s:02}"),
        NameDateFormat::French => format!("{d:02}-{m:02}-{y:04}"),
        NameDateFormat::Month => format!("{y:04}-{m:02}"),
    }
}

/// Parses an EXIF date (`"2026:10:13 18:42:07"` or ISO `"2026-10-13T18:42:07"`) into epoch ms
/// using `utc_offset_seconds`.
pub fn parse_exif_date(text: Option<&str>, utc_offset_seconds: i32) -> Option<i64> {
    static RE: OnceLock<Regex> = OnceLock::new();
    let raw = text?;
    let caps = RE
        .get_or_init(|| {
            Regex::new(r"^\s*(\d{4})[:\-](\d{2})[:\-](\d{2})[ T](\d{2}):(\d{2}):(\d{2})").unwrap()
        })
        .captures(raw)?;
    let year: i32 = caps[1].parse().ok()?;
    let month: u8 = caps[2].parse().ok()?;
    let day: u8 = caps[3].parse().ok()?;
    let hour: u32 = caps[4].parse().ok()?;
    let minute: u32 = caps[5].parse().ok()?;
    let second: u32 = caps[6].parse().ok()?;
    if year < 1900
        || !(1..=12).contains(&month)
        || !(1..=31).contains(&day)
        || hour > 23
        || minute > 59
        || second > 60
    {
        return None;
    }
    let days = days_from_civil(year, month, day);
    let local_sec =
        days * 86_400 + i64::from(hour) * 3600 + i64::from(minute) * 60 + i64::from(second.min(59));
    let utc_sec = local_sec - i64::from(utc_offset_seconds);
    Some(utc_sec * 1000)
}

/// Applies `case` transformation to a filename base.
pub fn apply_case(text: &str, case: NameCase) -> String {
    match case {
        NameCase::Keep => text.to_string(),
        NameCase::Lower => text.to_lowercase(),
        NameCase::Upper => text.to_uppercase(),
        NameCase::Title => {
            let mut out = String::with_capacity(text.len());
            let mut start = true;
            for ch in text.chars() {
                if start {
                    for u in ch.to_uppercase() {
                        out.push(u);
                    }
                } else {
                    for l in ch.to_lowercase() {
                        out.push(l);
                    }
                }
                start = !ch.is_alphanumeric();
            }
            out
        }
    }
}

/// Returns the extension preserving original case (`"photo.JPG"` -> `"JPG"`, `".bashrc"` -> `""`).
pub fn extension_preserving_case(name: &str) -> &str {
    match name.rfind('.') {
        Some(dot) if dot > 0 && dot < name.len() - 1 => &name[dot + 1..],
        _ => "",
    }
}

fn clean_base(base: &str) -> Option<String> {
    let replaced: String = base
        .chars()
        .map(|c| {
            if matches!(
                c,
                '\\' | '/'
                    | ':'
                    | '*'
                    | '?'
                    | '"'
                    | '<'
                    | '>'
                    | '|'
                    | '\u{0000}'..='\u{001F}'
                    | '\u{007F}'
                    | '\u{200E}'
                    | '\u{200F}'
                    | '\u{202A}'..='\u{202E}'
                    | '\u{2066}'..='\u{2069}'
            ) {
                '_'
            } else {
                c
            }
        })
        .collect();
    let trimmed = replaced
        .trim()
        .trim_start_matches('.')
        .trim_end_matches(['.', ' '])
        .trim();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

/// Natural filename comparator (`"IMG_2"` before `"IMG_10"`, case-insensitive text chunks).
pub fn natural_cmp(a: &str, b: &str) -> Ordering {
    fn chunks(s: &str) -> Vec<&str> {
        let mut out = Vec::new();
        let mut iter = s.char_indices().peekable();
        while let Some(&(start, first)) = iter.peek() {
            let is_num = first.is_ascii_digit();
            iter.next();
            let mut end = s.len();
            while let Some(&(idx, ch)) = iter.peek() {
                if ch.is_ascii_digit() != is_num {
                    end = idx;
                    break;
                }
                iter.next();
            }
            out.push(&s[start..end]);
        }
        out
    }

    let x = chunks(a);
    let y = chunks(b);
    for (p, q) in x.iter().zip(y.iter()) {
        let p_num = p.as_bytes()[0].is_ascii_digit();
        let q_num = q.as_bytes()[0].is_ascii_digit();
        let diff = if p_num && q_num {
            let n = p.trim_start_matches('0');
            let n = if n.is_empty() { "0" } else { n };
            let m = q.trim_start_matches('0');
            let m = if m.is_empty() { "0" } else { m };
            n.len().cmp(&m.len()).then_with(|| n.cmp(m))
        } else {
            p.to_lowercase().cmp(&q.to_lowercase())
        };
        if diff != Ordering::Equal {
            return diff;
        }
    }
    x.len().cmp(&y.len())
}

#[cfg(test)]
mod tests {
    use super::*;

    // Europe/Paris UTC+2 on 2026-10-13 18:42:07.
    const PARIS_OFFSET: i32 = 7_200;
    const OCT13: i64 = 1_791_909_727_000;

    fn file(name: &str, taken: Option<i64>, modified: Option<i64>) -> RenameSource {
        RenameSource {
            key: format!("k:{name}"),
            name: name.to_string(),
            taken_at: taken,
            modified_at: modified,
            renamable: true,
        }
    }

    fn names(files: &[RenameSource], rule: &RenameRule) -> Vec<String> {
        preview(files, rule, &HashSet::new(), PARIS_OFFSET)
            .rows
            .into_iter()
            .map(|r| r.new_name)
            .collect()
    }

    #[test]
    fn text_counter_dates_and_case() {
        let files = vec![
            file("IMG_1.jpg", None, None),
            file("IMG_2.HEIC", None, None),
            file("clip.mp4", None, None),
        ];
        let rule = RenameRule {
            blocks: vec![
                NameBlock::Text("Vacances_".into()),
                NameBlock::default_counter(),
            ],
            ..RenameRule::default()
        };
        assert_eq!(
            vec!["Vacances_001.jpg", "Vacances_002.HEIC", "Vacances_003.mp4"],
            names(&files, &rule)
        );

        assert_eq!("10", format_counter(10, 5, 2, 0));
        assert_eq!("20", format_counter(10, 5, 2, 2));
        assert_eq!("1000", format_counter(1, 1, 3, 999));
        assert_eq!("000001", format_counter(1, 1, 40, 0));
        assert_eq!("-1", format_counter(0, -1, 1, 1));

        assert_eq!(
            "2026-10-13",
            format_date(OCT13, NameDateFormat::Day, PARIS_OFFSET)
        );
        assert_eq!(
            "20261013",
            format_date(OCT13, NameDateFormat::Compact, PARIS_OFFSET)
        );
        assert_eq!(
            "20261013_184207",
            format_date(OCT13, NameDateFormat::Stamp, PARIS_OFFSET)
        );
        assert_eq!(
            "13-10-2026",
            format_date(OCT13, NameDateFormat::French, PARIS_OFFSET)
        );
        assert_eq!(
            "2026-10",
            format_date(OCT13, NameDateFormat::Month, PARIS_OFFSET)
        );

        let day_before = OCT13 - 86_400_000;
        let date_rule = RenameRule {
            blocks: vec![
                NameBlock::default_date(),
                NameBlock::Text("_".into()),
                NameBlock::Counter {
                    start: 1,
                    step: 1,
                    digits: 2,
                },
            ],
            ..RenameRule::default()
        };
        let dfiles = vec![
            file("a.jpg", Some(OCT13), Some(day_before)),
            file("b.pdf", None, Some(day_before)),
            file("c.txt", None, None),
        ];
        assert_eq!(
            vec!["2026-10-13_01.jpg", "2026-10-12_02.pdf", "sans-date_03.txt"],
            names(&dfiles, &date_rule)
        );

        let rfiles = vec![
            file("img_0042 copie.JPG", None, None),
            file("IMG_0043.jpg", None, None),
        ];
        assert_eq!(
            vec!["Photo 0042 copie.JPG", "Photo 0043.jpg"],
            names(
                &rfiles,
                &RenameRule {
                    find: "IMG_".into(),
                    replace: "Photo ".into(),
                    ignore_case: true,
                    ..RenameRule::default()
                }
            )
        );
        assert_eq!(
            vec!["img_0042 copie.JPG", "0043.jpg"],
            names(
                &rfiles,
                &RenameRule {
                    find: "IMG_".into(),
                    replace: String::new(),
                    ignore_case: false,
                    ..RenameRule::default()
                }
            )
        );
        assert_eq!(
            vec!["Img 0042 Copie.JPG", "Img 0043.jpg"],
            names(
                &rfiles,
                &RenameRule {
                    find: "_".into(),
                    replace: " ".into(),
                    case: NameCase::Title,
                    ..RenameRule::default()
                }
            )
        );
        assert_eq!("ÉTÉ À ROME", apply_case("été à Rome", NameCase::Upper));
        assert_eq!("été à rome", apply_case("ÉTÉ À ROME", NameCase::Lower));
    }

    #[test]
    fn sorting_clashes_swaps_detours_exif_and_natural_order() {
        let files = vec![
            file("IMG_10.jpg", Some(3), None),
            file("IMG_2.jpg", Some(1), None),
            file("img_1.jpg", None, None),
        ];
        assert_eq!(
            vec!["img_1.jpg", "IMG_2.jpg", "IMG_10.jpg"],
            sort_files(&files, RenameOrder::Name)
                .iter()
                .map(|f| f.name.as_str())
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec!["IMG_2.jpg", "IMG_10.jpg", "img_1.jpg"],
            sort_files(&files, RenameOrder::Date)
                .iter()
                .map(|f| f.name.as_str())
                .collect::<Vec<_>>()
        );

        let clash_files = vec![
            file("a.jpg", None, None),
            file("b.JPG", None, None),
            file("c.png", None, None),
        ];
        let p = preview(
            &clash_files,
            &RenameRule {
                blocks: vec![NameBlock::Text("photo".into())],
                ..RenameRule::default()
            },
            &HashSet::new(),
            PARIS_OFFSET,
        );
        assert_eq!(
            vec![RowStatus::Clash, RowStatus::Clash, RowStatus::Ready],
            p.rows.iter().map(|r| r.status).collect::<Vec<_>>()
        );
        assert_eq!(2, p.clashes());

        let taken = HashSet::from(["photo.jpg".to_string()]);
        let blocked = preview(
            &[file("a.jpg", None, None)],
            &RenameRule {
                blocks: vec![NameBlock::Text("Photo".into())],
                ..RenameRule::default()
            },
            &taken,
            PARIS_OFFSET,
        );
        assert_eq!(RowStatus::Clash, blocked.rows[0].status);

        let kept_blocks = preview(
            &[file("a.jpg", None, None), file("b.jpg", None, None)],
            &RenameRule {
                find: "a".into(),
                replace: "b".into(),
                ..RenameRule::default()
            },
            &HashSet::new(),
            PARIS_OFFSET,
        );
        assert_eq!(
            vec![RowStatus::Clash, RowStatus::Same],
            kept_blocks
                .rows
                .iter()
                .map(|r| r.status)
                .collect::<Vec<_>>()
        );

        let swap = preview(
            &[
                file("1.jpg", None, None),
                file("2.jpg", None, None),
                file("3.jpg", None, None),
            ],
            &RenameRule {
                blocks: vec![NameBlock::Counter {
                    start: 2,
                    step: 1,
                    digits: 1,
                }],
                ..RenameRule::default()
            },
            &HashSet::new(),
            PARIS_OFFSET,
        );
        assert_eq!(
            HashSet::from(["k:1.jpg".to_string(), "k:2.jpg".to_string()]),
            needs_detour(&swap.rows)
        );

        assert_eq!(
            Some(OCT13),
            parse_exif_date(Some("2026:10:13 18:42:07"), PARIS_OFFSET)
        );
        assert_eq!(
            Some(OCT13),
            parse_exif_date(Some("2026-10-13T18:42:07"), PARIS_OFFSET)
        );
        assert_eq!(
            None,
            parse_exif_date(Some("0000:00:00 00:00:00"), PARIS_OFFSET)
        );
        assert_eq!(None, parse_exif_date(Some("   "), PARIS_OFFSET));
        assert_eq!(None, parse_exif_date(None, PARIS_OFFSET));

        let mut nat = vec!["b10", "B2", "a", "b02", "b1"];
        nat.sort_by(|x, y| natural_cmp(x, y));
        assert_eq!(vec!["a", "b1", "B2", "b02", "b10"], nat);

        let presets_files = vec![
            file("IMG_0001.jpg", Some(OCT13), None),
            file("IMG_0002.jpg", Some(OCT13), None),
        ];
        for (label, rule) in RenameRule::presets() {
            let pr = preview(&presets_files, &rule, &HashSet::new(), PARIS_OFFSET);
            assert_eq!(2, pr.ready().len(), "preset {label}");
        }
    }
}
