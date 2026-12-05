//! Pure chat bubble reader model, day headers, author grouping, month jump index,
//! accent-insensitive search, and media captions mirroring `core/reader/ChatReader.kt`.

use std::collections::HashMap;
use std::ops::Range;
use std::sync::OnceLock;

use chrono::{DateTime, Datelike, NaiveDate, Timelike};
use gulp_foundation::fmt;
use regex::Regex;
use serde::{Deserialize, Serialize};

use crate::chat_stats::{MONTH_NAMES, WEEKDAY_NAMES};
use crate::whatsapp_parser::{ChatMessage, Kind};

const FULL_MONTH_NAMES: [&str; 12] = [
    "janvier",
    "février",
    "mars",
    "avril",
    "mai",
    "juin",
    "juillet",
    "août",
    "septembre",
    "octobre",
    "novembre",
    "décembre",
];

/// Two messages by the same person strictly less than this apart share one bubble run.
const RUN_SECONDS: i64 = 10 * 60;

/// Shortest search query length (single letters are ignored).
pub const MIN_QUERY: usize = 2;

/// One row of the chat reader: a day separator header, or a message bubble.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ReaderRow {
    Day {
        /// ISO date `"YYYY-MM-DD"`.
        date: String,
        label: String,
    },
    Message {
        index: usize,
        message: ChatMessage,
        mine: bool,
        show_author: bool,
        last: bool,
        time: String,
    },
}

impl ReaderRow {
    /// Stable list key (`"d2026-09-15"` or `"m4"`).
    pub fn key(&self) -> String {
        match self {
            Self::Day { date, .. } => format!("d{date}"),
            Self::Message { index, .. } => format!("m{index}"),
        }
    }
}

/// One calendar month jump target (`year`, `month` `1..=12`, French label, first message index).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ReaderMonth {
    pub year: i32,
    pub month: u32,
    pub label: String,
    pub first_index: usize,
}

fn mine_deleted_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(?:vous avez supprimé ce message|you deleted this message|eliminaste este mensaje)",
        )
        .expect("valid MINE regex")
    })
}

/// Authors sorted most talkative first, then alphabetically on ties.
pub fn authors(messages: &[ChatMessage]) -> Vec<String> {
    let mut counts: HashMap<&str, usize> = HashMap::new();
    for m in messages {
        *counts.entry(m.author.as_str()).or_insert(0) += 1;
    }
    let mut entries: Vec<(&str, usize)> = counts.into_iter().collect();
    entries.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(b.0)));
    entries
        .into_iter()
        .map(|(name, _)| name.to_string())
        .collect()
}

/// Guesses who exported the chat (`"Vous avez supprimé ce message"` author, else most talkative).
pub fn guess_me(messages: &[ChatMessage]) -> Option<String> {
    let re = mine_deleted_regex();
    if let Some(m) = messages
        .iter()
        .find(|m| m.kind == Kind::Deleted && re.is_match(&m.text))
    {
        return Some(m.author.clone());
    }
    authors(messages).into_iter().next()
}

/// Calendar date of a message from its wall-clock timestamp.
pub fn date_of(message: &ChatMessage) -> NaiveDate {
    DateTime::from_timestamp(message.clock, 0)
        .expect("valid clock")
        .date_naive()
}

/// `"18:02"` wall-clock time as written in the export.
pub fn time_of(message: &ChatMessage) -> String {
    let dt = DateTime::from_timestamp(message.clock, 0)
        .expect("valid clock")
        .naive_utc();
    format!("{:02}:{:02}", dt.hour(), dt.minute())
}

/// `"Mardi 15 septembre 2026"`.
pub fn day_label(date: NaiveDate) -> String {
    let weekday = WEEKDAY_NAMES[date.weekday().num_days_from_monday() as usize];
    let mut chars = weekday.chars();
    let capitalized_weekday = match chars.next() {
        Some(first) => format!("{}{}", first.to_uppercase(), chars.as_str()),
        None => String::new(),
    };
    let month = FULL_MONTH_NAMES[(date.month() - 1) as usize];
    format!(
        "{capitalized_weekday} {} {month} {}",
        date.day(),
        date.year()
    )
}

/// `"15 sept. 2026"`.
pub fn short_date(date: NaiveDate) -> String {
    let month = MONTH_NAMES[(date.month() - 1) as usize];
    format!("{} {month} {}", date.day(), date.year())
}

/// Lays messages out into [`ReaderRow`] items (group mode inferred from `authors(messages).len() > 2`).
pub fn rows(messages: &[ChatMessage], me: Option<&str>) -> Vec<ReaderRow> {
    rows_with_group(messages, me, authors(messages).len() > 2)
}

/// Lays messages out into [`ReaderRow`] items with an explicit `group` flag.
pub fn rows_with_group(messages: &[ChatMessage], me: Option<&str>, group: bool) -> Vec<ReaderRow> {
    let mut out = Vec::with_capacity(messages.len() + messages.len() / 8);
    let mut current_day: Option<NaiveDate> = None;

    for (i, m) in messages.iter().enumerate() {
        let d = date_of(m);
        let new_day = current_day != Some(d);
        if new_day {
            out.push(ReaderRow::Day {
                date: format!("{:04}-{:02}-{:02}", d.year(), d.month(), d.day()),
                label: day_label(d),
            });
            current_day = Some(d);
        }
        let prev = i.checked_sub(1).and_then(|idx| messages.get(idx));
        let next = messages.get(i + 1);
        let same_as_prev =
            !new_day && prev.is_some_and(|p| p.author == m.author && m.time - p.time < RUN_SECONDS);
        let same_as_next = next.is_some_and(|n| {
            n.author == m.author && date_of(n) == d && n.time - m.time < RUN_SECONDS
        });
        let mine = me.is_some_and(|owner| owner == m.author);
        out.push(ReaderRow::Message {
            index: i,
            message: m.clone(),
            mine,
            show_author: group && !mine && !same_as_prev,
            last: !same_as_next,
            time: time_of(m),
        });
    }
    out
}

/// Returns the row index holding message `index` (or `0` if absent).
pub fn row_of(rows: &[ReaderRow], index: usize) -> usize {
    rows.iter()
        .position(|r| matches!(r, ReaderRow::Message { index: idx, .. } if *idx == index))
        .unwrap_or(0)
}

/// Distinct consecutive months in the discussion with their first message index.
pub fn months(messages: &[ChatMessage]) -> Vec<ReaderMonth> {
    let mut out: Vec<ReaderMonth> = Vec::new();
    for (i, m) in messages.iter().enumerate() {
        let d = date_of(m);
        let year = d.year();
        let month = d.month();
        if out
            .last()
            .is_none_or(|last| last.year != year || last.month != month)
        {
            let label = format!("{} {year}", MONTH_NAMES[(month - 1) as usize]);
            out.push(ReaderMonth {
                year,
                month,
                label,
                first_index: i,
            });
        }
    }
    out
}

/// Indices of messages whose text, author, or file name contains `query`
/// (accents and case ignored; oldest first).
pub fn search(messages: &[ChatMessage], query: &str) -> Vec<usize> {
    let q_folded = fold(query);
    let q = q_folded.trim();
    if q.chars().count() < MIN_QUERY {
        return Vec::new();
    }
    messages
        .iter()
        .enumerate()
        .filter_map(|(i, m)| {
            let matched = fold(&m.text).contains(q)
                || fold(&m.author).contains(q)
                || m.file.as_deref().is_some_and(|f| fold(f).contains(q));
            matched.then_some(i)
        })
        .collect()
}

/// Non-overlapping character-index ranges (`start..end`, half-open) where `query` matches `text`,
/// accents and case ignored.
pub fn matches(text: &str, query: &str) -> Vec<Range<usize>> {
    let q_folded = fold(query);
    let q: Vec<char> = q_folded.trim().chars().collect();
    if q.len() < MIN_QUERY {
        return Vec::new();
    }
    let t: Vec<char> = fold(text).chars().collect();
    if t.len() != text.chars().count() || q.len() > t.len() {
        return Vec::new();
    }
    let mut out = Vec::new();
    let mut from = 0usize;
    while from + q.len() <= t.len() {
        if let Some(pos) = t[from..].windows(q.len()).position(|w| w == q.as_slice()) {
            let start = from + pos;
            let end = start + q.len();
            out.push(start..end);
            from = end;
        } else {
            break;
        }
    }
    out
}

/// Lowercases and strips accents strictly 1 character to 1 character (`"Élodie"` -> `"elodie"`),
/// preserving character counts (`text.chars().count() == fold(text).chars().count()`).
pub fn fold(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for ch in text.chars() {
        out.push(fold_char(ch));
    }
    out
}

fn fold_char(ch: char) -> char {
    match ch as u32 {
        0x00C0..=0x00C5
        | 0x00E0..=0x00E5
        | 0x0100..=0x0105
        | 0x01CD..=0x01CE
        | 0x01DE..=0x01E1
        | 0x01FA..=0x01FB
        | 0x0200..=0x0203
        | 0x0226..=0x0227
        | 0x1E00..=0x1E01
        | 0x1EA0..=0x1EB7 => 'a',
        0x1E02..=0x1E07 => 'b',
        0x00C7 | 0x00E7 | 0x0106..=0x010D | 0x1E08..=0x1E09 => 'c',
        0x010E..=0x010F | 0x1E0A..=0x1E13 => 'd',
        0x00C8..=0x00CB
        | 0x00E8..=0x00EB
        | 0x0112..=0x011B
        | 0x0204..=0x0207
        | 0x0228..=0x0229
        | 0x1E14..=0x1E1D
        | 0x1EB8..=0x1EC7 => 'e',
        0x1E1E..=0x1E1F => 'f',
        0x011C..=0x0123 | 0x01E6..=0x01E7 | 0x01F4..=0x01F5 | 0x1E20..=0x1E21 => 'g',
        0x0124..=0x0125 | 0x021E..=0x021F | 0x1E22..=0x1E2B | 0x1E96 => 'h',
        0x00CC..=0x00CF
        | 0x00EC..=0x00EF
        | 0x0128..=0x0130
        | 0x01CF..=0x01D0
        | 0x0208..=0x020B
        | 0x1E2C..=0x1E2F
        | 0x1EC8..=0x1ECB => 'i',
        0x0134..=0x0135 | 0x01F0 => 'j',
        0x0136..=0x0137 | 0x01E8..=0x01E9 | 0x1E30..=0x1E35 => 'k',
        0x0139..=0x013E | 0x1E36..=0x1E3D => 'l',
        0x1E3E..=0x1E43 => 'm',
        0x00D1 | 0x00F1 | 0x0143..=0x0148 | 0x01F8..=0x01F9 | 0x1E44..=0x1E4B => 'n',
        0x00D2..=0x00D6
        | 0x00F2..=0x00F6
        | 0x014C..=0x0151
        | 0x01A0..=0x01A1
        | 0x01D1..=0x01D2
        | 0x01EA..=0x01ED
        | 0x020C..=0x020F
        | 0x022A..=0x0231
        | 0x1E4C..=0x1E53
        | 0x1ECC..=0x1EE3 => 'o',
        0x1E54..=0x1E57 => 'p',
        0x0154..=0x0159 | 0x0210..=0x0213 | 0x1E58..=0x1E5F => 'r',
        0x015A..=0x0161 | 0x0218..=0x0219 | 0x1E60..=0x1E69 => 's',
        0x0162..=0x0165 | 0x021A..=0x021B | 0x1E6A..=0x1E71 | 0x1E97 => 't',
        0x00D9..=0x00DC
        | 0x00F9..=0x00FC
        | 0x0168..=0x0173
        | 0x01AF..=0x01B0
        | 0x01D3..=0x01DC
        | 0x0214..=0x0217
        | 0x1E72..=0x1E7B
        | 0x1EE4..=0x1EF1 => 'u',
        0x1E7C..=0x1E7F => 'v',
        0x0174..=0x0175 | 0x1E80..=0x1E89 | 0x1E98 => 'w',
        0x1E8A..=0x1E8D => 'x',
        0x00DD
        | 0x00FD
        | 0x00FF
        | 0x0176..=0x0178
        | 0x0232..=0x0233
        | 0x1E8E..=0x1E8F
        | 0x1E99
        | 0x1EF2..=0x1EF9 => 'y',
        0x0179..=0x017E | 0x1E90..=0x1E95 => 'z',
        0x01E2..=0x01E3 | 0x01FC..=0x01FD => 'æ',
        0x01FE..=0x01FF => 'ø',
        0x1E9B => 'ſ',
        0x01EE..=0x01EF => 'ʒ',
        _ => ch.to_lowercase().next().unwrap_or(ch),
    }
}

/// `"1 234 messages · 3 personnes · du 15 sept. 2026 au 6 oct. 2026"` or `"Aucun message"`.
pub fn summary(messages: &[ChatMessage]) -> String {
    if messages.is_empty() {
        return "Aucun message".to_string();
    }
    let people = authors(messages).len();
    let first = short_date(date_of(&messages[0]));
    let last = short_date(date_of(messages.last().expect("non-empty")));
    let count =
        fmt::french_thousands(messages.len() as i64).replace(fmt::FRENCH_THOUSANDS_SEP, " ");
    let span = if first == last {
        format!("le {first}")
    } else {
        format!("du {first} au {last}")
    };
    let msg_plural = if messages.len() > 1 { "s" } else { "" };
    let people_plural = if people > 1 { "s" } else { "" };
    format!("{count} message{msg_plural} · {people} personne{people_plural} · {span}")
}

/// Human-friendly media placeholder label (`"📷 Photo"`, `"🎤 Message vocal"`…); `None` for plain text.
pub const fn media_label(kind: Kind) -> Option<&'static str> {
    match kind {
        Kind::Text => None,
        Kind::Photo => Some("📷 Photo"),
        Kind::Video => Some("🎬 Vidéo"),
        Kind::Voice => Some("🎤 Message vocal"),
        Kind::Audio => Some("🎵 Audio"),
        Kind::Sticker => Some("🏷️ Sticker"),
        Kind::Gif => Some("🎞️ GIF"),
        Kind::Document => Some("📄 Document"),
        Kind::Contact => Some("👤 Contact"),
        Kind::Location => Some("📍 Position"),
        Kind::Poll => Some("📊 Sondage"),
        Kind::Call => Some("📞 Appel"),
        Kind::Media => Some("📎 Média non inclus"),
        Kind::Deleted => Some("🚫 Message supprimé"),
    }
}

/// Body text displayed under a media label (attachment line stripped, caption preserved).
pub fn body(message: &ChatMessage) -> String {
    match message.kind {
        Kind::Text | Kind::Poll | Kind::Location | Kind::Call => message.text.clone(),
        Kind::Deleted | Kind::Media => String::new(),
        _ => {
            let mut lines = message.text.split('\n');
            let _ = lines.next();
            lines.collect::<Vec<_>>().join("\n").trim().to_string()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::whatsapp_parser;

    fn sample_messages() -> Vec<ChatMessage> {
        let export = "\
15/09/2026 18:02 - Les messages et les appels sont chiffrés de bout en bout.
15/09/2026 18:02 - Inès: Qui vient ce soir ?
15/09/2026 18:03 - Inès: Il reste de la place
15/09/2026 18:05 - Hugo: Moi !
15/09/2026 18:40 - Hugo: Élodie aussi
16/09/2026 09:00 - Camille: IMG-20260916-WA0001.jpg (fichier joint)
La vue du balcon
16/09/2026 09:01 - Hugo: Vous avez supprimé ce message
02/10/2026 21:15 - Inès: <Médias omis>
02/10/2026 21:16 - Camille: elodie arrive";
        whatsapp_parser::parse(export).unwrap()
    }

    #[test]
    fn authors_by_count() {
        let messages = sample_messages();
        assert_eq!(vec!["Hugo", "Inès", "Camille"], authors(&messages));
    }

    #[test]
    fn me_is_who_deleted_their_own_message_else_the_most_talkative() {
        let messages = sample_messages();
        assert_eq!(Some("Hugo".to_string()), guess_me(&messages));
        let no_hint: Vec<ChatMessage> = messages
            .into_iter()
            .filter(|m| m.kind != Kind::Deleted && m.author != "Hugo")
            .collect();
        assert_eq!(Some("Inès".to_string()), guess_me(&no_hint));
    }

    #[test]
    fn rows_have_a_day_header_each_day_and_runs() {
        let messages = sample_messages();
        let all_rows = rows(&messages, Some("Hugo"));
        let days: Vec<(&str, &str)> = all_rows
            .iter()
            .filter_map(|r| match r {
                ReaderRow::Day { date, label } => Some((date.as_str(), label.as_str())),
                _ => None,
            })
            .collect();
        assert_eq!(
            vec!["2026-09-15", "2026-09-16", "2026-10-02"],
            days.iter().map(|d| d.0).collect::<Vec<_>>()
        );
        assert_eq!("Mardi 15 septembre 2026", days[0].1);

        let msgs: Vec<&ReaderRow> = all_rows
            .iter()
            .filter(|r| matches!(r, ReaderRow::Message { .. }))
            .collect();
        assert_eq!(messages.len(), msgs.len());

        // Inès writes twice in a row: her name once, tail on the second.
        let ReaderRow::Message {
            show_author: s0,
            last: l0,
            ..
        } = msgs[0]
        else {
            panic!()
        };
        assert!(*s0);
        assert!(!*l0);
        let ReaderRow::Message {
            show_author: s1,
            last: l1,
            ..
        } = msgs[1]
        else {
            panic!()
        };
        assert!(!*s1);
        assert!(*l1);

        // Mine: right side, never named; 35 min later -> new run.
        let ReaderRow::Message {
            mine: m2,
            show_author: s2,
            last: l2,
            time: t2,
            ..
        } = msgs[2]
        else {
            panic!()
        };
        assert!(*m2);
        assert!(!*s2);
        assert!(*l2);
        assert_eq!("18:05", t2);

        let expected_row = all_rows.iter().position(|r| r == msgs[4]).unwrap();
        assert_eq!(expected_row, row_of(&all_rows, 4));
    }

    #[test]
    fn two_people_are_never_named() {
        let duo: Vec<ChatMessage> = sample_messages()
            .into_iter()
            .filter(|m| m.author != "Camille")
            .collect();
        let duo_rows = rows(&duo, Some("Hugo"));
        assert!(duo_rows.iter().all(|r| !matches!(
            r,
            ReaderRow::Message {
                show_author: true,
                ..
            }
        )));
    }

    #[test]
    fn months_to_jump_to() {
        let messages = sample_messages();
        let m = months(&messages);
        let labels: Vec<&str> = m.iter().map(|x| x.label.as_str()).collect();
        let indices: Vec<usize> = m.iter().map(|x| x.first_index).collect();
        assert_eq!(vec!["sept. 2026", "oct. 2026"], labels);
        assert_eq!(vec![0, 6], indices);
    }

    #[test]
    fn search_ignores_accents_and_case() {
        let messages = sample_messages();
        assert_eq!(vec![3, 7], search(&messages, "ELODIE"));
        assert_eq!(vec![4], search(&messages, "balcon"));
        assert!(search(&messages, "e").is_empty());
        assert_eq!(vec![0..6], matches("Élodie aussi", "elodie"));
        assert_eq!(vec![0..2, 2..4, 4..6], matches("hahaha", "ha"));
    }

    #[test]
    fn media_and_captions() {
        let messages = sample_messages();
        let photo = &messages[4];
        assert_eq!(Kind::Photo, photo.kind);
        assert_eq!(Some("IMG-20260916-WA0001.jpg"), photo.file.as_deref());
        assert_eq!("La vue du balcon", body(photo));
        assert_eq!(Some("📷 Photo"), media_label(photo.kind));
        assert_eq!("", body(&messages[6]));
        assert_eq!(None, media_label(Kind::Text));
    }

    #[test]
    fn summary_line() {
        let messages = sample_messages();
        assert_eq!(
            "8 messages · 3 personnes · du 15 sept. 2026 au 2 oct. 2026",
            summary(&messages)
        );
        assert_eq!("Aucun message", summary(&[]));
    }

    #[test]
    fn fold_keeps_one_character_per_character() {
        for s in ["Élodie 😂 ça", "Œuvre", "ñandú"] {
            assert_eq!(s.chars().count(), fold(s).chars().count());
        }
        assert_eq!("elodie", fold("ÉLODIE"));
    }
}
