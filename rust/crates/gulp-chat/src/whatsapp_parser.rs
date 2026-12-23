//! Android and iOS WhatsApp chat export parser mirroring `core/chat/WhatsAppChat.kt`.
//!
//! Parses one message per dated line (`"15/09/2026 18:02 - Inès: Moi !!"` on Android,
//! `"[15/09/2026 18:02:41] Inès: Moi !!"` on iPhone) in DMY, MDY, or YMD date order with
//! optional AM/PM and seconds. Continuation lines attach to the preceding message.
//! Media, stickers, calls, polls, locations, deleted and edited messages are recognized
//! in French, English, and Spanish, exported with or without media.

use std::collections::HashSet;
use std::path::Path;
use std::sync::OnceLock;

use chrono::{Datelike, NaiveDate, NaiveDateTime};
use regex::Regex;
use serde::{Deserialize, Serialize};

/// What a message is: written text, or what WhatsApp wrote in its place.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Kind {
    Text,
    Photo,
    Video,
    Voice,
    Audio,
    Sticker,
    Gif,
    Document,
    Contact,
    Location,
    Poll,
    Call,
    /// `"<Médias omis>"`: an Android export without media does not specify which kind.
    Media,
    Deleted,
}

impl Kind {
    /// Total number of [`Kind`] variants.
    pub const COUNT: usize = 14;

    /// All variants in ordinal order matching Kotlin's `Kind.entries`.
    pub const ALL: &'static [Kind] = &[
        Self::Text,
        Self::Photo,
        Self::Video,
        Self::Voice,
        Self::Audio,
        Self::Sticker,
        Self::Gif,
        Self::Document,
        Self::Contact,
        Self::Location,
        Self::Poll,
        Self::Call,
        Self::Media,
        Self::Deleted,
    ];

    /// Zero-based ordinal matching Kotlin's `Kind.ordinal`.
    pub const fn as_index(self) -> usize {
        match self {
            Self::Text => 0,
            Self::Photo => 1,
            Self::Video => 2,
            Self::Voice => 3,
            Self::Audio => 4,
            Self::Sticker => 5,
            Self::Gif => 6,
            Self::Document => 7,
            Self::Contact => 8,
            Self::Location => 9,
            Self::Poll => 10,
            Self::Call => 11,
            Self::Media => 12,
            Self::Deleted => 13,
        }
    }

    /// French plural label matching `Kind.label`.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Text => "textes",
            Self::Photo => "photos",
            Self::Video => "vidéos",
            Self::Voice => "vocaux",
            Self::Audio => "audios",
            Self::Sticker => "stickers",
            Self::Gif => "GIF",
            Self::Document => "documents",
            Self::Contact => "contacts",
            Self::Location => "positions",
            Self::Poll => "sondages",
            Self::Call => "appels",
            Self::Media => "médias",
            Self::Deleted => "supprimés",
        }
    }

    /// Something sent instead of written (not counted as words, refrains, or emojis).
    pub const fn is_media(self) -> bool {
        !matches!(self, Self::Text | Self::Deleted | Self::Call | Self::Poll)
    }
}

/// One message of the discussion.
///
/// - `time` is in seconds and only its differences matter: real elapsed seconds (DST transitions
///   accounted for when parsed with a [`TimeZone`]).
/// - `clock` is the wall-clock date and time as written in the export, as UTC epoch seconds
///   (days, hours, and calendars come from it).
/// - `with_seconds` is `true` when the export wrote seconds (iPhone), else minute-precision (Android).
/// - `file` is the attached file's basename in an export "with media" (looked up in the `.zip`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ChatMessage {
    pub time: i64,
    pub hour: i32,
    pub author: String,
    pub text: String,
    pub kind: Kind,
    pub edited: bool,
    pub with_seconds: bool,
    pub clock: i64,
    pub file: Option<String>,
}

/// Time zone used when parsing exports so DST transitions are not counted in answer times.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum TimeZone {
    /// UTC (no DST).
    Utc,
    /// Fixed offset east of UTC in seconds (no DST).
    FixedOffset(i32),
    /// IANA time zone name (e.g. `"Europe/Paris"`, `"America/New_York"`).
    ///
    /// Resolves transitions from system TZif files when available (`/usr/share/zoneinfo/...`)
    /// and falls back to built-in DST rules for standard EU, UK, and North American zones.
    Iana(String),
}

impl TimeZone {
    /// Creates an IANA time zone descriptor (e.g. `TimeZone::iana("Europe/Paris")`).
    pub fn iana(name: impl Into<String>) -> Self {
        Self::Iana(name.into())
    }

    /// Returns the DST-adjusted timestamp matching Kotlin's:
    /// `local.atZone(zone).toEpochSecond() + standardOffset(zone, local)`.
    fn resolve_time(&self, local: NaiveDateTime, clock: i64) -> i64 {
        match self {
            Self::Utc | Self::FixedOffset(_) => clock,
            Self::Iana(name) => {
                if let Some(tzif) = load_tzif(name) {
                    return tzif.resolve_time(clock);
                }
                if let Some(dst_saving) = builtin_dst_saving(name, local) {
                    return clock - dst_saving;
                }
                clock
            }
        }
    }
}

/// Left-to-right mark placed by iPhone WhatsApp right before system-generated notices/media.
const LRM: char = '\u{200E}';
/// Private-use placeholder surviving invisible-character stripping while parsing.
const MARK: char = '\u{E000}';
const MARK_STR: &str = "\u{E000}";

fn is_invisible(c: char) -> bool {
    matches!(
        c,
        '\u{200E}' | '\u{200F}' | '\u{202A}'..='\u{202E}' | '\u{2066}'..='\u{2069}' | '\u{FEFF}'
    )
}

fn line_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"^\[?([0-9]{1,4})[/.\-]([0-9]{1,2})[/.\-]([0-9]{1,4}),?\s*(?:à\s*)?([0-9]{1,2})[:h.]([0-9]{2})(?:[:.]([0-9]{2}))?\s*([AaPp]\.?\s?[Mm]\.?)?\]?\s*(?:[-\u{2013}]\s*)?(.*)$",
        )
        .expect("valid LINE regex")
    })
}

fn author_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^([^:]{1,60}?):\s?([\s\S]*)$").expect("valid AUTHOR regex"))
}

fn notice_author_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r#"(?i)\s(?:a|vous a|avez|s'est|est|ont) (?:créé|ajouté|retiré|quitté|changé|rejoint|épinglé|supprimé|modifié|été|parti|activé|désactivé)|\s(?:added|created|changed|removed|left|joined|pinned|deleted|turned|was|is now)\s|\s(?:añadió|creó|cambió|eliminó|salió|se unió|fijó|te añadió)\s|[«»"\u{201C}\u{201D}]"#,
        )
        .expect("valid NOTICE_AUTHOR regex")
    })
}

fn ios_notice_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)chiffrés de bout en bout|end-to-end encrypted|cifrados de extremo a extremo|code de sécurité|security code|código de seguridad|messages éphémères|disappearing messages|mensajes temporales|\b(?:a|vous a|avez|s'est|est|ont) (?:créé|ajouté|retiré|quitté|changé|rejoint|épinglé|bloqué|débloqué|activé|désactivé)\b|\b(?:created|added|removed|left|changed|joined|pinned|blocked|unblocked|turned on|turned off)\b|\b(?:creó|añadió|eliminó|salió|cambió|se unió|bloqueaste|desbloqueaste)\b|administrat|\badmin\b",
        )
        .expect("valid IOS_NOTICE regex")
    })
}

fn edited_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)\s*\u{E000}?<(?:ce message a été modifié|this message was edited|message modifié|se editó este mensaje\.?)>\s*$",
        )
        .expect("valid EDITED regex")
    })
}

fn deleted_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(?:ce message a été supprimé|vous avez supprimé ce message|this message was deleted|you deleted this message|message supprimé|ce message a été supprimé par un administrateur|this message was deleted by admin.*|se eliminó este mensaje|eliminaste este mensaje|este mensaje fue eliminado)\.?$",
        )
        .expect("valid DELETED regex")
    })
}

fn omitted_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^<?\s*(?:médias? omis|media omitted|fichier omis|multimedia omitido|archivo omitido|null)\s*>?$",
        )
        .expect("valid OMITTED regex")
    })
}

fn ios_omitted_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)(?:^|\s)(image|photo|vid[ée]o|audio|sticker|autocollant|gif|document|carte de contact|contact card)\s+(?:omise?s?|absente?|omitted|retirée?)$",
        )
        .expect("valid IOS_OMITTED regex")
    })
}

fn android_file_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(\S.*?\.[A-Za-z0-9]{2,5})\s+\((?:fichier joint|file attached|pièce jointe|archivo adjunto)\)",
        )
        .expect("valid ANDROID_FILE regex")
    })
}

fn ios_file_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)^<(?:attached|pièce jointe|joint|adjunto)\s*:\s*(.+?)>")
            .expect("valid IOS_FILE regex")
    })
}

fn call_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(?:appel (?:vocal|vidéo)(?: de groupe)?(?: manqué)?|(?:missed )?(?:group )?(?:voice|video) call|appel manqué|(?:llamada|videollamada)(?: de voz| grupal)?(?: perdida)?)\b.*$",
        )
        .expect("valid CALL regex")
    })
}

fn poll_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)^(?:SONDAGE|POLL)\s*:").expect("valid POLL regex"))
}

fn location_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(?:localisation|location|position)\s*:\s*https?://(?:maps\.google|www\.google\.com/maps|maps\.apple)|^(?:position en direct partagée|live location shared|position en direct)",
        )
        .expect("valid LOCATION regex")
    })
}

fn call_h_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)([0-9]+)\s*(?:h|hr|hrs|heures?|hours?|horas?)\b")
            .expect("valid CALL_H regex")
    })
}

fn call_min_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)([0-9]+)\s*(?:min|mins|minutes?|minutos?)\b")
            .expect("valid CALL_MIN regex")
    })
}

fn call_s_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)([0-9]+)\s*(?:s|sec|secs|secondes?|seconds?|segundos?)\b")
            .expect("valid CALL_S regex")
    })
}

fn nice_name_ext_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)\.(?:txt|zip)$").expect("valid ext regex"))
}

fn nice_name_prefix_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)^WhatsApp Chat(?: with| -)?\s*|^Discussion WhatsApp avec\s*")
            .expect("valid prefix regex")
    })
}

/// Classifies what `text` is as WhatsApp wrote it (case and final dot ignored).
pub fn kind_of(text: &str) -> Kind {
    let ios = text.starts_with(MARK);
    let cleaned = text.replace(MARK_STR, "");
    let t = cleaned.trim();
    if t.is_empty() {
        return Kind::Text;
    }
    if deleted_regex().is_match(t) {
        return Kind::Deleted;
    }
    if omitted_regex().is_match(t) {
        return Kind::Media;
    }
    if let Some(cap) = android_file_regex().captures(t) {
        return file_kind(&cap[1]);
    }
    if let Some(cap) = ios_file_regex().captures(t) {
        return file_kind(&cap[1]);
    }
    if poll_regex().is_match(t) {
        return Kind::Poll;
    }
    if location_regex().is_match(t) {
        return Kind::Location;
    }
    if ios {
        if call_regex().is_match(t) {
            return Kind::Call;
        }
        if let Some(cap) = ios_omitted_regex().captures(t) {
            return omitted_kind(&cap[1]);
        }
    } else if t.chars().count() <= 40 {
        if let Some(cap) = ios_omitted_regex().captures(t) {
            if let Some(full) = cap.get(0) {
                if full.start() == 0 && full.end() == t.len() {
                    return omitted_kind(&cap[1]);
                }
            }
        }
    }
    Kind::Text
}

/// The attached file's basename of a message "with media"
/// (`"IMG-…jpg (fichier joint)"`, `"<attached: …>"`), or `None`.
pub fn file_of(text: &str) -> Option<String> {
    let cleaned = text.replace(MARK_STR, "");
    let t = cleaned.trim();
    let name = android_file_regex()
        .captures(t)
        .or_else(|| ios_file_regex().captures(t))
        .map(|cap| cap[1].trim().to_string())?;
    let base = name.rsplit('/').next().unwrap_or(&name);
    Some(base.to_string())
}

/// Length of a call in seconds when the export includes it
/// (`"Appel vocal • 12 min"`, `"Voice call, 1 hr 3 min"`), else `None`.
pub fn call_seconds(text: &str) -> Option<i64> {
    let mut total = 0_i64;
    let mut found = false;
    if let Some(cap) = call_h_regex().captures(text) {
        if let Ok(v) = cap[1].parse::<i64>() {
            total += v * 3_600;
            found = true;
        }
    }
    if let Some(cap) = call_min_regex().captures(text) {
        if let Ok(v) = cap[1].parse::<i64>() {
            total += v * 60;
            found = true;
        }
    }
    if let Some(cap) = call_s_regex().captures(text) {
        if let Ok(v) = cap[1].parse::<i64>() {
            total += v;
            found = true;
        }
    }
    found.then_some(total)
}

/// Returns `true` when `text` is not plain written text (`kind_of(text) != Kind::Text`).
pub fn is_media(text: &str) -> bool {
    kind_of(text) != Kind::Text
}

fn omitted_kind(word: &str) -> Kind {
    let lower = word.to_lowercase();
    match lower.as_str() {
        "image" | "photo" => Kind::Photo,
        "vidéo" | "video" => Kind::Video,
        "audio" => Kind::Voice,
        "sticker" | "autocollant" => Kind::Sticker,
        "gif" => Kind::Gif,
        "carte de contact" | "contact card" => Kind::Contact,
        _ if lower.starts_with("vid") => Kind::Video,
        _ => Kind::Document,
    }
}

/// Classifies an attached file by WhatsApp prefix first (`STK-`, `PTT-`, `-STICKER-`…), then extension.
pub fn file_kind(name: &str) -> Kind {
    let n = name.to_uppercase();
    if n.starts_with("STK-") || n.contains("-STICKER-") {
        Kind::Sticker
    } else if n.starts_with("PTT-") || (n.contains("-AUDIO-") && n.ends_with(".OPUS")) {
        Kind::Voice
    } else if n.contains("-GIF-") {
        Kind::Gif
    } else if n.starts_with("IMG-") || n.contains("-PHOTO-") {
        Kind::Photo
    } else if n.starts_with("VID-") || n.contains("-VIDEO-") {
        Kind::Video
    } else if n.starts_with("AUD-") || n.contains("-AUDIO-") {
        Kind::Audio
    } else if n.ends_with(".VCF") {
        Kind::Contact
    } else if n.ends_with(".WEBP") {
        Kind::Sticker
    } else if n.ends_with(".JPG")
        || n.ends_with(".JPEG")
        || n.ends_with(".PNG")
        || n.ends_with(".HEIC")
    {
        Kind::Photo
    } else if n.ends_with(".MP4")
        || n.ends_with(".MOV")
        || n.ends_with(".3GP")
        || n.ends_with(".MKV")
    {
        Kind::Video
    } else if n.ends_with(".OPUS") {
        Kind::Voice
    } else if n.ends_with(".MP3")
        || n.ends_with(".M4A")
        || n.ends_with(".AAC")
        || n.ends_with(".WAV")
        || n.ends_with(".OGG")
    {
        Kind::Audio
    } else if n.ends_with(".GIF") {
        Kind::Gif
    } else {
        Kind::Document
    }
}

struct RawMessage {
    a: i32,
    b: i32,
    c: i32,
    h: i32,
    mi: i32,
    s: i32,
    with_seconds: bool,
    ampm: Option<String>,
    author: String,
    text: String,
    marked: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum DateOrder {
    Dmy,
    Mdy,
    Ymd,
}

/// Parses a WhatsApp export into messages (oldest first), or returns `None` when `text`
/// does not look like a WhatsApp export.
pub fn parse(text: &str) -> Option<Vec<ChatMessage>> {
    parse_with_zone(text, None)
}

/// Parses a WhatsApp export using an optional [`TimeZone`] so DST transitions are not counted
/// in answer times.
pub fn parse_with_zone(text: &str, zone: Option<&TimeZone>) -> Option<Vec<ChatMessage>> {
    parse_with_time_resolver(text, |local, clock| match zone {
        Some(z) => z.resolve_time(local, clock),
        None => clock,
    })
}

/// Parses a WhatsApp export using a custom DST time resolver mapping `(local, clock)` to real
/// shifted seconds (`clock - dst_saving_seconds`).
pub fn parse_with_time_resolver<F>(text: &str, mut resolve_time: F) -> Option<Vec<ChatMessage>>
where
    F: FnMut(NaiveDateTime, i64) -> i64,
{
    let normalized = text
        .replace('\r', "")
        .replace(['\u{00A0}', '\u{202F}'], " ");
    let mut raw: Vec<RawMessage> = Vec::new();
    let mut has_current = false;

    let lrm_pat = format!(": {LRM}");
    let mark_pat = format!(": {MARK}");
    let line_re = line_regex();
    let author_re = author_regex();
    let notice_author_re = notice_author_regex();

    for raw_line in normalized.split('\n') {
        let with_mark = raw_line.replace(&lrm_pat, &mark_pat);
        let line: String = with_mark.chars().filter(|&c| !is_invisible(c)).collect();

        if let Some(m) = line_re.captures(&line) {
            let rest = m.get(8).map_or("", |g| g.as_str());
            let am = author_re.captures(rest);
            let author = am
                .as_ref()
                .map(|c| {
                    let raw_author = &c[1];
                    raw_author
                        .strip_prefix('~')
                        .unwrap_or(raw_author)
                        .trim()
                        .to_string()
                })
                .unwrap_or_default();
            let body = am.as_ref().map(|c| c[2].to_string()).unwrap_or_default();

            if am.is_none() || author.is_empty() || notice_author_re.is_match(&author) {
                has_current = false;
                continue;
            }

            let Ok(a) = m[1].parse::<i32>() else {
                continue;
            };
            let Ok(b) = m[2].parse::<i32>() else {
                continue;
            };
            let Ok(c) = m[3].parse::<i32>() else {
                continue;
            };
            let Ok(h) = m[4].parse::<i32>() else {
                continue;
            };
            let Ok(mi) = m[5].parse::<i32>() else {
                continue;
            };
            let sec_match = m.get(6).map(|g| g.as_str()).filter(|s| !s.is_empty());
            let with_seconds = sec_match.is_some();
            let s = sec_match.and_then(|v| v.parse::<i32>().ok()).unwrap_or(0);
            let ampm = m
                .get(7)
                .map(|g| g.as_str())
                .filter(|v| !v.is_empty())
                .map(str::to_string);
            let marked = body.starts_with(MARK) && kind_of(&body) == Kind::Text;

            raw.push(RawMessage {
                a,
                b,
                c,
                h,
                mi,
                s,
                with_seconds,
                ampm,
                author,
                text: body,
                marked,
            });
            has_current = true;
        } else if has_current && !line.is_empty() {
            if let Some(last) = raw.last_mut() {
                last.text.push('\n');
                last.text.push_str(&line);
            }
        }
    }

    let typing: HashSet<String> = raw
        .iter()
        .filter(|r| !r.marked)
        .map(|r| r.author.clone())
        .collect();
    let ios_notice_re = ios_notice_regex();
    raw.retain(|r| !(r.marked && (!typing.contains(&r.author) || ios_notice_re.is_match(&r.text))));
    if raw.is_empty() {
        return None;
    }

    let order = date_order(&raw);
    let edited_re = edited_regex();
    let mut messages = Vec::with_capacity(raw.len());

    for r in raw {
        let (day, month, year0) = match order {
            DateOrder::Ymd => (r.c, r.b, r.a),
            DateOrder::Mdy => (r.b, r.a, r.c),
            DateOrder::Dmy => (r.a, r.b, r.c),
        };
        let year = if year0 < 100 { year0 + 2000 } else { year0 };
        let mut hour = r.h;
        if let Some(ap) = &r.ampm {
            let pm = ap.contains('p') || ap.contains('P');
            if pm && hour < 12 {
                hour += 12;
            }
            if !pm && hour == 12 {
                hour = 0;
            }
        }
        let Ok(month_u32) = u32::try_from(month) else {
            continue;
        };
        let Ok(day_u32) = u32::try_from(day) else {
            continue;
        };
        let Ok(hour_u32) = u32::try_from(hour) else {
            continue;
        };
        let Ok(min_u32) = u32::try_from(r.mi) else {
            continue;
        };
        let Ok(sec_u32) = u32::try_from(r.s) else {
            continue;
        };
        let Some(date) = NaiveDate::from_ymd_opt(year, month_u32, day_u32) else {
            continue;
        };
        let Some(local) = date.and_hms_opt(hour_u32, min_u32, sec_u32) else {
            continue;
        };
        let clock = local.and_utc().timestamp();
        let time = resolve_time(local, clock);

        let mut body = r.text;
        let edited = edited_re.is_match(&body);
        if edited {
            body = edited_re.replace_all(&body, "").into_owned();
        }
        let kind = kind_of(body.trim());
        let file = if kind.is_media() {
            file_of(&body)
        } else {
            None
        };
        let clean_text = body.replace(MARK_STR, "").trim().to_string();

        messages.push(ChatMessage {
            time,
            hour,
            author: r.author,
            text: clean_text,
            kind,
            edited,
            with_seconds: r.with_seconds,
            clock,
            file,
        });
    }

    if messages.is_empty() {
        None
    } else {
        Some(messages)
    }
}

fn date_order(raw: &[RawMessage]) -> DateOrder {
    if raw.iter().any(|r| r.a > 31) {
        return DateOrder::Ymd;
    }
    if raw.iter().any(|r| r.a > 12) {
        return DateOrder::Dmy;
    }
    if raw.iter().any(|r| r.b > 12) {
        return DateOrder::Mdy;
    }
    let score = |key: fn(&RawMessage) -> i32| -> (usize, i64) {
        let mut back = 0usize;
        let mut distance = 0_i64;
        let mut prev = 0_i32;
        for r in raw {
            let v = r.c * 400 + key(r);
            if v < prev {
                back += 1;
                distance += i64::from(prev - v);
            }
            prev = v;
        }
        (back, distance)
    };
    let dmy = score(|r| r.b * 32 + r.a);
    let mdy = score(|r| r.a * 32 + r.b);
    match mdy.cmp(&dmy) {
        std::cmp::Ordering::Less => DateOrder::Mdy,
        std::cmp::Ordering::Equal if raw.iter().any(|r| r.ampm.is_some()) => DateOrder::Mdy,
        _ => DateOrder::Dmy,
    }
}

/// Cleans an export file name into a discussion title:
/// `"WhatsApp Chat with Coloc.txt"` -> `"Coloc"`.
pub fn nice_name(file_name: Option<&str>) -> String {
    let name = file_name.unwrap_or("");
    let no_ext = nice_name_ext_regex().replace(name, "");
    let no_prefix = nice_name_prefix_regex().replace(&no_ext, "");
    let nice = no_prefix.replace('_', " ").trim().to_string();
    if !nice.is_empty() {
        nice
    } else if !name.is_empty() {
        name.to_string()
    } else {
        "Discussion".to_string()
    }
}

// ---------------------------------------------------------------------------
// Pure-Rust TZif loader + built-in EU/NA DST fallback (no external tz crate)
// ---------------------------------------------------------------------------

struct TzifData {
    transitions: Vec<(i64, i32, bool)>,
    initial: (i32, bool),
}

impl TzifData {
    fn resolve_time(&self, clock: i64) -> i64 {
        if self.transitions.is_empty() {
            return clock;
        }
        // Find the transition active at wall-clock `clock`.
        // For transition i at UTC instant `t_i` with offset `off_i`, local time is `t_i + off_i`.
        let mut idx: Option<usize> = None;
        for (i, &(t_utc, off, _)) in self.transitions.iter().enumerate() {
            let local_start = t_utc + i64::from(off);
            if clock >= local_start {
                idx = Some(i);
            } else {
                break;
            }
        }
        let (utoff, is_dst) = match idx {
            Some(i) => {
                let (_, off, dst) = self.transitions[i];
                (off, dst)
            }
            None => self.initial,
        };
        if !is_dst {
            return clock;
        }
        let std_off = self.standard_offset_near(idx);
        clock - i64::from(utoff - std_off)
    }

    fn standard_offset_near(&self, idx: Option<usize>) -> i32 {
        if let Some(i) = idx {
            for &(_, off, dst) in self.transitions[..=i].iter().rev() {
                if !dst {
                    return off;
                }
            }
            for &(_, off, dst) in &self.transitions[i + 1..] {
                if !dst {
                    return off;
                }
            }
        }
        if !self.initial.1 {
            self.initial.0
        } else {
            self.initial.0 - 3_600
        }
    }
}

fn load_tzif(name: &str) -> Option<TzifData> {
    if name.is_empty()
        || name.starts_with('/')
        || name.contains("..")
        || !name
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'/' | b'_' | b'-' | b'+' | b'.'))
    {
        return None;
    }
    let path = Path::new("/usr/share/zoneinfo").join(name);
    let bytes = std::fs::read(path).ok()?;
    parse_tzif(&bytes)
}

fn parse_tzif(bytes: &[u8]) -> Option<TzifData> {
    if bytes.len() < 44 || &bytes[0..4] != b"TZif" {
        return None;
    }
    let version = bytes[4];
    let header_counts = |off: usize| -> Option<[usize; 6]> {
        if off + 44 > bytes.len() || &bytes[off..off + 4] != b"TZif" {
            return None;
        }
        let mut out = [0usize; 6];
        for (i, slot) in out.iter_mut().enumerate() {
            let start = off + 20 + i * 4;
            *slot = u32::from_be_bytes(bytes[start..start + 4].try_into().ok()?) as usize;
        }
        Some(out)
    };

    let v1 = header_counts(0)?;
    let (data_start, counts, wide) = if version == b'2' || version == b'3' {
        let v1_body = v1[3] * 5 + v1[4] * 6 + v1[5] + v1[2] * 8 + v1[1] + v1[0];
        let v2_off = 44 + v1_body;
        let v2 = header_counts(v2_off)?;
        (v2_off + 44, v2, true)
    } else {
        (44, v1, false)
    };

    let time_count = counts[3];
    let type_count = counts[4];
    if type_count == 0 {
        return None;
    }
    let time_size = if wide { 8 } else { 4 };
    let times_end = data_start.checked_add(time_count.checked_mul(time_size)?)?;
    let types_idx_end = times_end.checked_add(time_count)?;
    let ttinfo_end = types_idx_end.checked_add(type_count.checked_mul(6)?)?;
    if ttinfo_end > bytes.len() {
        return None;
    }

    let mut ttinfos = Vec::with_capacity(type_count);
    for i in 0..type_count {
        let base = types_idx_end + i * 6;
        let utoff = i32::from_be_bytes(bytes[base..base + 4].try_into().ok()?);
        let is_dst = bytes[base + 4] != 0;
        ttinfos.push((utoff, is_dst));
    }

    let mut transitions = Vec::with_capacity(time_count);
    for i in 0..time_count {
        let t_off = data_start + i * time_size;
        let t_utc = if wide {
            i64::from_be_bytes(bytes[t_off..t_off + 8].try_into().ok()?)
        } else {
            i64::from(i32::from_be_bytes(bytes[t_off..t_off + 4].try_into().ok()?))
        };
        let type_idx = bytes[times_end + i] as usize;
        let &(utoff, is_dst) = ttinfos.get(type_idx)?;
        transitions.push((t_utc, utoff, is_dst));
    }

    let initial = ttinfos
        .iter()
        .copied()
        .find(|&(_, dst)| !dst)
        .unwrap_or(ttinfos[0]);

    Some(TzifData {
        transitions,
        initial,
    })
}

/// Built-in DST rule fallback for environments without `/usr/share/zoneinfo` (e.g. Android).
fn builtin_dst_saving(iana: &str, local: NaiveDateTime) -> Option<i64> {
    let year = local.year();
    match iana {
        // Central European Time (UTC+1 / UTC+2): last Sunday of March 02:00 -> last Sunday of October 03:00
        "Europe/Paris" | "Europe/Brussels" | "Europe/Zurich" | "Europe/Luxembourg"
        | "Europe/Madrid" | "Europe/Berlin" | "Europe/Rome" | "Europe/Amsterdam"
        | "Europe/Vienna" => Some(eu_dst_saving(year, local, 2, 3)),
        // Western European Time (UTC+0 / UTC+1): last Sunday of March 01:00 -> last Sunday of October 02:00
        "Europe/London" | "Europe/Lisbon" | "Europe/Dublin" => {
            Some(eu_dst_saving(year, local, 1, 2))
        }
        // North America (2nd Sunday of March 02:00 -> 1st Sunday of November 02:00)
        "America/New_York"
        | "America/Toronto"
        | "America/Montreal"
        | "America/Chicago"
        | "America/Denver"
        | "America/Los_Angeles"
        | "America/Vancouver" => Some(na_dst_saving(year, local)),
        "UTC" | "Etc/UTC" | "GMT" | "Etc/GMT" => Some(0),
        _ => None,
    }
}

fn last_sunday(year: i32, month: u32) -> NaiveDate {
    let next_month = if month == 12 {
        NaiveDate::from_ymd_opt(year + 1, 1, 1)
    } else {
        NaiveDate::from_ymd_opt(year, month + 1, 1)
    }
    .expect("valid date");
    let last_day = next_month.pred_opt().expect("valid date");
    let offset = last_day.weekday().num_days_from_sunday();
    last_day - chrono::Duration::days(i64::from(offset))
}

fn nth_sunday(year: i32, month: u32, n: u32) -> NaiveDate {
    let first = NaiveDate::from_ymd_opt(year, month, 1).expect("valid date");
    let days_to_sun = (7 - first.weekday().num_days_from_sunday()) % 7;
    first + chrono::Duration::days(i64::from(days_to_sun + 7 * (n - 1)))
}

fn eu_dst_saving(year: i32, local: NaiveDateTime, start_hour: u32, end_hour: u32) -> i64 {
    let start = last_sunday(year, 3)
        .and_hms_opt(start_hour, 0, 0)
        .expect("valid hms");
    let end = last_sunday(year, 10)
        .and_hms_opt(end_hour, 0, 0)
        .expect("valid hms");
    if local >= start && local < end {
        3_600
    } else {
        0
    }
}

fn na_dst_saving(year: i32, local: NaiveDateTime) -> i64 {
    let start = nth_sunday(year, 3, 2)
        .and_hms_opt(2, 0, 0)
        .expect("valid hms");
    let end = nth_sunday(year, 11, 1)
        .and_hms_opt(2, 0, 0)
        .expect("valid hms");
    if local >= start && local < end {
        3_600
    } else {
        0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn android_french_export() {
        let text = "\
15/09/2026 18:02 - Les messages et les appels sont chiffrés de bout en bout.
15/09/2026 21:02 - Hugo: Quelqu'un est dispo ce soir ?
15/09/2026 21:02 - Inès: Moi !!
sur deux lignes
15/09/2026 21:06 - ~ Camille: Grave, 21h30 ?";
        let m = parse(text).unwrap();
        let authors: Vec<&str> = m.iter().map(|msg| msg.author.as_str()).collect();
        assert_eq!(vec!["Hugo", "Inès", "Camille"], authors);
        assert_eq!("Moi !!\nsur deux lignes", m[1].text);
        assert_eq!(21, m[0].hour);
        assert_eq!(4 * 60, m[2].time - m[1].time);
    }

    #[test]
    fn iphone_export_with_seconds_and_invisible_marks() {
        let text = "[15/09/2026 21:02:10] Hugo: Salut\n\u{200E}[15/09/2026 21:02:28] \u{202A}Inès\u{202C}: Yo\u{200E}";
        let m = parse(text).unwrap();
        assert_eq!(2, m.len());
        assert_eq!(18, m[1].time - m[0].time);
        assert_eq!("Yo", m[1].text);
    }

    #[test]
    fn us_export_with_am_pm() {
        let text = "9/15/26, 11:58 PM - Hugo: late\n9/16/26, 12:03 AM - Inès: still up";
        let m = parse(text).unwrap();
        assert_eq!(23, m[0].hour);
        assert_eq!(0, m[1].hour);
        assert_eq!(5 * 60, m[1].time - m[0].time);
    }

    #[test]
    fn year_first() {
        let m = parse("2026-09-15 08:00 - A: a\n2026-09-15 08:01 - B: b").unwrap();
        assert_eq!(60, m[1].time - m[0].time);
    }

    #[test]
    fn not_an_export() {
        assert!(parse("bonjour\nceci n'est pas une discussion").is_none());
    }

    #[test]
    fn media_detection() {
        assert!(is_media("<Médias omis>"));
        assert!(is_media("Ce message a été supprimé"));
        assert!(is_media("IMG-001.jpg (fichier joint)"));
        assert!(!is_media("Une photo de vacances"));
    }

    #[test]
    fn nice_names() {
        assert_eq!("Coloc", nice_name(Some("WhatsApp Chat with Coloc.txt")));
        assert_eq!(
            "Famille",
            nice_name(Some("Discussion WhatsApp avec Famille.zip"))
        );
        assert_eq!("Discussion", nice_name(None));
    }

    #[test]
    fn kinds_classification() {
        assert_eq!(
            Kind::Sticker,
            kind_of("STK-20260101-WA0000.webp (fichier joint)")
        );
        assert_eq!(Kind::Media, kind_of("<Médias omis>"));
        assert_eq!(
            Kind::Poll,
            kind_of("SONDAGE :\nOn mange où ?\nOPTION : Pizza (2 votes)")
        );
        assert_eq!(
            Kind::Location,
            kind_of("localisation : https://maps.google.com/?q=48.8,2.3")
        );
        assert_eq!(
            Kind::Text,
            kind_of("Une image absente de mon téléphone depuis hier, bizarre non ?")
        );
        assert_eq!(Kind::Text, kind_of("Appel vidéo ce soir ?"));
        assert!(parse("pas un export").is_none());
    }

    #[test]
    fn iphone_attachment() {
        let m = parse(
            "[15/09/2026 21:02:10] Hugo: \u{200E}<attached: 00000012-STICKER-2026-09-15-21-02-10.webp>\n[15/09/2026 21:02:28] Inès: Yo",
        )
        .unwrap();
        assert_eq!(
            Some("00000012-STICKER-2026-09-15-21-02-10.webp"),
            m[0].file.as_deref()
        );
        assert_eq!(Kind::Sticker, m[0].kind);
        assert!(m[1].file.is_none());
    }

    #[test]
    fn summer_time_hour_is_not_counted() {
        // 29 March 2026, Paris: 2:00 becomes 3:00. Written 1:50 then 3:10 = 20 minutes really.
        let text = "29/03/2026 01:50 - A: dodo ?\n29/03/2026 03:10 - B: oui";
        let m = parse_with_zone(text, Some(&TimeZone::iana("Europe/Paris"))).unwrap();
        assert_eq!(20 * 60, m[1].time - m[0].time);
        assert_eq!(3, m[1].hour);
        let plain = parse(text).unwrap();
        assert_eq!(80 * 60, plain[1].time - plain[0].time);
    }

    #[test]
    fn spanish_export() {
        let text = "\
15/09/26 21:00 - Los mensajes y las llamadas están cifrados de extremo a extremo.
15/09/26 21:00 - Ana: Hola
15/09/26 21:01 - Luis: <Multimedia omitido>
15/09/26 21:02 - Ana: Se eliminó este mensaje.
15/09/26 21:03 - Luis: STK-20260915-WA0001.webp (archivo adjunto)
15/09/26 21:04 - Ana: vale <Se editó este mensaje.>";
        let m = parse(text).unwrap();
        let kinds: Vec<Kind> = m.iter().map(|msg| msg.kind).collect();
        assert_eq!(
            vec![
                Kind::Text,
                Kind::Media,
                Kind::Deleted,
                Kind::Sticker,
                Kind::Text
            ],
            kinds
        );
        assert!(m[4].edited);
        assert_eq!("vale", m[4].text);
    }

    #[test]
    fn call_length() {
        assert_eq!(Some(12 * 60), call_seconds("Appel vocal • 12 min"));
        assert_eq!(Some(3_600 + 180), call_seconds("Voice call, 1 hr 3 min"));
        assert_eq!(None, call_seconds("Appel vocal manqué"));
    }
}
