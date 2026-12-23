//! Speakable text prep, TTS voice ranking, and Vosk voice transcription formatting
//! mirroring `core/readaloud/{SpeechText,VoiceList}.kt` and `core/voice/{VoiceText,VoiceModelFiles,VoiceArgs}.kt`.

use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;

use gulp_foundation::{fmt, safe_names, GulpError};
use regex::Regex;
use serde::{Deserialize, Serialize};

use crate::unicode_util::{decode_utf8_or_cp1252, hex_lower};

// MARK: - SpeechText (Lecture à voix haute)

pub const MAX_CHARS: usize = 200_000;
pub const MAX_TYPED: usize = 20_000;
pub const CHUNK_MAX: usize = 360;
pub const BLOCK_MAX: usize = 3_000;
const CHARS_PER_SECOND: f64 = 14.5;
pub const SAMPLE: &str = "Bonjour ! Je suis la voix de ton téléphone. Colle un texte ou ouvre un fichier, et je te le lis à voix haute, phrase par phrase.";

/// Supported read-aloud input formats.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SpeechSource {
    Text,
    Markdown,
    Subtitles,
    Html,
    Docx,
    Odt,
    Epub,
    Pdf,
}

impl SpeechSource {
    pub fn label(self) -> &'static str {
        match self {
            Self::Text => "Texte",
            Self::Markdown => "Markdown",
            Self::Subtitles => "Sous-titres",
            Self::Html => "Page web",
            Self::Docx => "Word",
            Self::Odt => "OpenDocument",
            Self::Epub => "Livre EPUB",
            Self::Pdf => "PDF",
        }
    }
}

/// One sentence/piece read in a single TTS utterance (`[start, end)` UTF-16 code-unit offsets).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct SpeechChunk {
    pub start: usize,
    pub end: usize,
}

impl SpeechChunk {
    pub fn len(self) -> usize {
        self.end.saturating_sub(self.start)
    }

    pub fn is_empty(self) -> bool {
        self.len() == 0
    }
}

/// Identifies readable [`SpeechSource`] from file name extension, then MIME type.
pub fn kind_of(name: &str, mime: Option<&str>) -> Option<SpeechSource> {
    match safe_names::extension_of(name).as_str() {
        "txt" | "text" | "log" | "csv" => Some(SpeechSource::Text),
        "md" | "markdown" => Some(SpeechSource::Markdown),
        "srt" | "vtt" => Some(SpeechSource::Subtitles),
        "html" | "htm" | "xhtml" => Some(SpeechSource::Html),
        "docx" => Some(SpeechSource::Docx),
        "odt" => Some(SpeechSource::Odt),
        "epub" => Some(SpeechSource::Epub),
        "pdf" => Some(SpeechSource::Pdf),
        _ => {
            let m = mime?;
            match m {
                "application/pdf" => Some(SpeechSource::Pdf),
                "text/html" => Some(SpeechSource::Html),
                "text/markdown" => Some(SpeechSource::Markdown),
                "application/epub+zip" => Some(SpeechSource::Epub),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" => {
                    Some(SpeechSource::Docx)
                }
                "application/vnd.oasis.opendocument.text" => Some(SpeechSource::Odt),
                other if other.starts_with("text/") => Some(SpeechSource::Text),
                _ => None,
            }
        }
    }
}

/// Decodes bytes as UTF-8 (BOM dropped), UTF-16 with BOM, else Windows-1252.
pub fn decode(bytes: &[u8]) -> String {
    decode_utf8_or_cp1252(bytes)
}

/// Strips Markdown syntax into plain speakable prose (preserving `snake_case`).
pub fn from_markdown(markdown: &str) -> String {
    static RE_RULE: OnceLock<Regex> = OnceLock::new();
    static RE_HEADING: OnceLock<Regex> = OnceLock::new();
    static RE_QUOTE: OnceLock<Regex> = OnceLock::new();
    static RE_LIST: OnceLock<Regex> = OnceLock::new();
    static RE_TABLE_SEP: OnceLock<Regex> = OnceLock::new();
    static RE_IMG: OnceLock<Regex> = OnceLock::new();
    static RE_LINK: OnceLock<Regex> = OnceLock::new();
    static RE_AUTOLINK: OnceLock<Regex> = OnceLock::new();
    static RE_HTML: OnceLock<Regex> = OnceLock::new();
    static RE_INLINE_MARKS: OnceLock<Regex> = OnceLock::new();

    let mut out = String::new();
    let mut fenced = false;
    for raw in markdown.lines() {
        let line = raw.trim_end();
        let trimmed_start = line.trim_start();
        if trimmed_start.starts_with("```") || trimmed_start.starts_with("~~~") {
            fenced = !fenced;
            out.push('\n');
            continue;
        }
        if fenced {
            continue;
        }
        let mut l = trimmed_start.to_string();
        if RE_RULE
            .get_or_init(|| Regex::new(r"^([-*_]\s*){3,}$").unwrap())
            .is_match(&l)
        {
            out.push('\n');
            continue;
        }
        l = RE_HEADING
            .get_or_init(|| Regex::new(r"^#{1,6}\s+").unwrap())
            .replace(&l, "")
            .into_owned();
        l = RE_QUOTE
            .get_or_init(|| Regex::new(r"^(>\s?)+").unwrap())
            .replace(&l, "")
            .into_owned();
        l = RE_LIST
            .get_or_init(|| Regex::new(r"^[-*+]\s+(\[[ xX]\]\s+)?").unwrap())
            .replace(&l, "")
            .into_owned();
        if l.starts_with('|') {
            if RE_TABLE_SEP
                .get_or_init(|| Regex::new(r"^\|?[\s:|-]+\|?$").unwrap())
                .is_match(&l)
            {
                continue;
            }
            l = l
                .trim_matches('|')
                .split('|')
                .map(str::trim)
                .collect::<Vec<_>>()
                .join(", ");
        }
        l = RE_IMG
            .get_or_init(|| Regex::new(r"!\[([^\]]*)\]\([^)]*\)").unwrap())
            .replace_all(&l, "$1")
            .into_owned();
        l = RE_LINK
            .get_or_init(|| Regex::new(r"\[([^\]]+)\]\([^)]*\)").unwrap())
            .replace_all(&l, "$1")
            .into_owned();
        l = RE_AUTOLINK
            .get_or_init(|| Regex::new(r"<https?://[^>]+>").unwrap())
            .replace_all(&l, "")
            .into_owned();
        l = RE_HTML
            .get_or_init(|| Regex::new(r"<[^>]+>").unwrap())
            .replace_all(&l, "")
            .into_owned();
        l = RE_INLINE_MARKS
            .get_or_init(|| Regex::new(r"(\*\*|__|~~|`)").unwrap())
            .replace_all(&l, "")
            .into_owned();
        l = strip_emphasis_markers(&l);
        out.push_str(&l);
        out.push('\n');
    }
    out
}

/// Drops `*` and `_` emphasis markers at word boundaries while preserving `snake_case`.
fn strip_emphasis_markers(line: &str) -> String {
    let chars: Vec<char> = line.chars().collect();
    let mut out = String::with_capacity(line.len());
    for (i, &c) in chars.iter().enumerate() {
        if c == '*' || c == '_' {
            let prev = i.checked_sub(1).map(|idx| chars[idx]);
            let next = chars.get(i + 1).copied();
            let opening = prev.map(|p| !p.is_alphanumeric()).unwrap_or(true)
                && next.is_some_and(|n| !n.is_whitespace());
            let closing = prev.is_some_and(|p| !p.is_whitespace())
                && next.map(|n| !n.is_alphanumeric()).unwrap_or(true);
            if opening || closing {
                continue;
            }
        }
        out.push(c);
    }
    out
}

/// Converts SRT / WebVTT subtitles into flowing spoken text.
pub fn from_subtitles(subtitles: &str) -> String {
    static RE_ASS: OnceLock<Regex> = OnceLock::new();
    static RE_TAG: OnceLock<Regex> = OnceLock::new();

    let mut words = Vec::new();
    let mut skip_block = false;
    for raw in subtitles.lines() {
        let line = raw.trim();
        if line.is_empty() {
            skip_block = false;
            continue;
        }
        if skip_block {
            continue;
        }
        if line.starts_with("WEBVTT") {
            continue;
        }
        if line.starts_with("NOTE") || line.starts_with("STYLE") || line.starts_with("REGION") {
            skip_block = true;
            continue;
        }
        if line.contains("-->") || line.chars().all(|c| c.is_ascii_digit()) {
            continue;
        }
        let s = RE_ASS
            .get_or_init(|| Regex::new(r"\{\\[^}]*\}").unwrap())
            .replace_all(line, "");
        let s = RE_TAG
            .get_or_init(|| Regex::new(r"<[^>]+>").unwrap())
            .replace_all(&s, "");
        let clean = s.strip_prefix("- ").unwrap_or(&s).trim();
        if !clean.is_empty() {
            words.push(clean.to_string());
        }
    }
    words.join(" ")
}

/// Extracts visible text from HTML (stripping scripts/styles/head/comments, decoding entities).
pub fn from_html(html: &str) -> String {
    static SKIP_TAGS: OnceLock<Vec<Regex>> = OnceLock::new();
    static RE_COMMENT: OnceLock<Regex> = OnceLock::new();
    static RE_BR: OnceLock<Regex> = OnceLock::new();
    static RE_BLOCK: OnceLock<Regex> = OnceLock::new();
    static RE_CELL: OnceLock<Regex> = OnceLock::new();
    static RE_TAG: OnceLock<Regex> = OnceLock::new();
    static RE_NEWLINES: OnceLock<Regex> = OnceLock::new();

    let skip_regexes = SKIP_TAGS.get_or_init(|| {
        ["script", "style", "head", "template", "svg", "noscript"]
            .into_iter()
            .map(|t| Regex::new(&format!(r"(?is)<{t}\b.*?</{t}\s*>")).unwrap())
            .collect()
    });

    let mut text = html.to_string();
    for re in skip_regexes {
        text = re.replace_all(&text, " ").into_owned();
    }
    text = RE_COMMENT
        .get_or_init(|| Regex::new(r"(?s)<!--.*?-->").unwrap())
        .replace_all(&text, " ")
        .into_owned();
    text = RE_BR
        .get_or_init(|| Regex::new(r"(?i)<br\s*/?>").unwrap())
        .replace_all(&text, "\n")
        .into_owned();
    text = RE_BLOCK
        .get_or_init(|| {
            Regex::new(r"(?i)</?(?:p|div|h[1-6]|li|ul|ol|tr|table|section|article|blockquote|header|footer|pre|dd|dt|figcaption)\b[^>]*>")
                .unwrap()
        })
        .replace_all(&text, "\n")
        .into_owned();
    text = RE_CELL
        .get_or_init(|| Regex::new(r"(?i)</t[dh]\s*>").unwrap())
        .replace_all(&text, ", ")
        .into_owned();
    text = RE_TAG
        .get_or_init(|| Regex::new(r"<[^>]*>").unwrap())
        .replace_all(&text, "")
        .into_owned();
    text = RE_NEWLINES
        .get_or_init(|| Regex::new(r"\n[ \t]*(\n[ \t]*)+").unwrap())
        .replace_all(&text, "\n")
        .into_owned();
    entities(&text)
}

fn named_entity(name: &str) -> Option<&'static str> {
    match name {
        "nbsp" => Some(" "),
        "amp" => Some("&"),
        "lt" => Some("<"),
        "gt" => Some(">"),
        "quot" => Some("\""),
        "apos" => Some("'"),
        "rsquo" => Some("’"),
        "lsquo" => Some("‘"),
        "rdquo" => Some("”"),
        "ldquo" => Some("“"),
        "laquo" => Some("«"),
        "raquo" => Some("»"),
        "hellip" => Some("…"),
        "mdash" => Some("—"),
        "ndash" => Some("–"),
        "euro" => Some("€"),
        "copy" => Some("©"),
        "deg" => Some("°"),
        "eacute" => Some("é"),
        "egrave" => Some("è"),
        "ecirc" => Some("ê"),
        "euml" => Some("ë"),
        "agrave" => Some("à"),
        "acirc" => Some("â"),
        "ccedil" => Some("ç"),
        "ugrave" => Some("ù"),
        "ucirc" => Some("û"),
        "icirc" => Some("î"),
        "iuml" => Some("ï"),
        "ocirc" => Some("ô"),
        "oelig" => Some("œ"),
        "Eacute" => Some("É"),
        "Egrave" => Some("È"),
        "Agrave" => Some("À"),
        "Ccedil" => Some("Ç"),
        _ => None,
    }
}

/// Decodes HTML/XML named and numeric entities, preserving unknown or invalid ones untouched.
pub fn entities(text: &str) -> String {
    static RE: OnceLock<Regex> = OnceLock::new();
    let re = RE.get_or_init(|| {
        Regex::new(r"&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});").unwrap()
    });
    re.replace_all(text, |caps: &regex::Captures<'_>| {
        let name = &caps[1];
        if let Some(hex) = name.strip_prefix("#x").or_else(|| name.strip_prefix("#X")) {
            if let Some(ch) = u32::from_str_radix(hex, 16)
                .ok()
                .filter(|&cp| cp >= 1)
                .and_then(char::from_u32)
            {
                return ch.to_string();
            }
        } else if let Some(dec) = name.strip_prefix('#') {
            if let Some(ch) = dec
                .parse::<u32>()
                .ok()
                .filter(|&cp| cp >= 1)
                .and_then(char::from_u32)
            {
                return ch.to_string();
            }
        } else if let Some(rep) = named_entity(name) {
            return rep.to_string();
        }
        caps[0].to_string()
    })
    .into_owned()
}

/// Normalizes line endings, invisible characters, whitespace runs, paragraph spacing, and length cap.
pub fn normalize(raw: &str, max: usize) -> String {
    let cleaned: String = raw
        .replace("\r\n", "\n")
        .replace('\r', "\n")
        .chars()
        .filter(|&c| {
            !matches!(
                c,
                '\u{0000}'..='\u{0008}'
                    | '\u{000B}'
                    | '\u{000C}'
                    | '\u{000E}'..='\u{001F}'
                    | '\u{007F}'
                    | '\u{200B}'..='\u{200D}'
                    | '\u{FEFF}'
                    | '\u{00AD}'
            )
        })
        .map(|c| {
            if matches!(c, '\t' | '\u{00A0}' | '\u{202F}' | '\u{2007}') {
                ' '
            } else {
                c
            }
        })
        .collect();

    let mut out = String::new();
    let mut blank = 0usize;
    for raw_line in cleaned.split('\n') {
        let mut line = String::new();
        let mut prev_space = false;
        for c in raw_line.trim().chars() {
            if c == ' ' {
                if !prev_space {
                    line.push(' ');
                    prev_space = true;
                }
            } else {
                line.push(c);
                prev_space = false;
            }
        }
        if line.is_empty() {
            blank += 1;
            continue;
        }
        if !out.is_empty() {
            out.push_str(if blank > 0 { "\n\n" } else { "\n" });
        }
        blank = 0;
        out.push_str(&line);
    }

    let chars: Vec<(usize, char)> = out.char_indices().collect();
    if chars.len() <= max {
        return out;
    }
    let max_byte = chars[max].0;
    let cut_char = (0..=max)
        .rev()
        .find(|&idx| idx < chars.len() && chars[idx].1 == ' ')
        .filter(|&idx| idx > max / 2);
    let cut_byte = cut_char.map(|idx| chars[idx].0).unwrap_or(max_byte);
    out[..cut_byte].trim_end().to_string()
}

/// True if `text` contains at least one letter or digit.
pub fn has_words(text: &str) -> bool {
    text.chars().any(char::is_alphanumeric)
}

fn is_sentence_end(c: char) -> bool {
    matches!(c, '.' | '!' | '?' | '…' | '。' | '؟')
}

fn is_closer(c: char) -> bool {
    matches!(c, '"' | '»' | '”' | '’' | ')' | ']' | '\'' | ' ')
}

/// Splits `text` into sentence-aligned [`SpeechChunk`] offsets (UTF-16 code units).
pub fn chunks(text: &str, max: usize) -> Vec<SpeechChunk> {
    let chars: Vec<char> = text.chars().collect();
    let mut utf16 = Vec::with_capacity(chars.len() + 1);
    let mut off = 0usize;
    for &c in &chars {
        utf16.push(off);
        off += c.len_utf16();
    }
    utf16.push(off);

    let n = chars.len();
    let mut out = Vec::new();
    let mut i = 0;
    while i < n {
        while i < n && chars[i].is_whitespace() {
            i += 1;
        }
        if i >= n {
            break;
        }
        let mut j = i;
        let mut end = None;
        while j < n {
            let c = chars[j];
            if c == '\n' {
                end = Some(j);
                break;
            }
            if is_sentence_end(c) {
                let mut k = j + 1;
                while k < n {
                    if is_sentence_end(chars[k]) || (is_closer(chars[k]) && chars[k] != ' ') {
                        k += 1;
                    } else if chars[k] == ' ' && k + 1 < n && matches!(chars[k + 1], '»' | '”') {
                        k += 2;
                    } else {
                        break;
                    }
                }
                if k >= n || chars[k].is_whitespace() {
                    let mut next = k;
                    while next < n && chars[next] == ' ' {
                        next += 1;
                    }
                    let goes_on = chars[k - 1] == '…' && next < n && chars[next].is_lowercase();
                    if !goes_on {
                        end = Some(k);
                        break;
                    }
                }
                j = k;
                continue;
            }
            j += 1;
        }
        let sent_end = end.unwrap_or(n);
        add_sentence(&chars, &utf16, i, sent_end, max, &mut out);
        i = sent_end;
    }
    out
}

fn add_sentence(
    chars: &[char],
    utf16: &[usize],
    from: usize,
    to: usize,
    max: usize,
    out: &mut Vec<SpeechChunk>,
) {
    let mut start = from;
    while start < to {
        while start < to && chars[start].is_whitespace() {
            start += 1;
        }
        if start >= to {
            return;
        }
        let mut end = to;
        if utf16[end] - utf16[start] > max {
            // Find largest char index within `max` UTF-16 code units.
            let mut limit = start;
            while limit < to && utf16[limit + 1] - utf16[start] <= max {
                limit += 1;
            }
            if limit == start {
                limit = (start + 1).min(to);
            }
            let min_pos = start + max / 3;
            let comma = (min_pos.min(limit)..=limit).rev().find(|&k| {
                k < to
                    && k > start
                    && matches!(chars[k - 1], ',' | ';' | ':')
                    && chars[k].is_whitespace()
            });
            let space = (min_pos.min(limit)..=limit)
                .rev()
                .find(|&k| k < to && chars[k].is_whitespace());
            end = comma.or(space).unwrap_or(limit);
        }
        let mut e = end;
        while e > start && chars[e - 1].is_whitespace() {
            e -= 1;
        }
        if e > start && chars[start..e].iter().any(|c| c.is_alphanumeric()) {
            out.push(SpeechChunk {
                start: utf16[start],
                end: utf16[e],
            });
        }
        start = end;
    }
}

/// Groups whole chunks into audio synthesis blocks of up to `max` characters.
pub fn blocks(chunks: &[SpeechChunk], max: usize) -> Vec<SpeechChunk> {
    let mut out = Vec::new();
    let mut current: Option<SpeechChunk> = None;
    for &c in chunks {
        current = match current {
            None => Some(c),
            Some(cur) if c.end - cur.start <= max => Some(SpeechChunk {
                start: cur.start,
                end: c.end,
            }),
            Some(cur) => {
                out.push(cur);
                Some(c)
            }
        };
    }
    if let Some(cur) = current {
        out.push(cur);
    }
    out
}

/// Index of the chunk containing or following `offset`.
pub fn chunk_at(chunks: &[SpeechChunk], offset: usize) -> usize {
    if chunks.is_empty() {
        return 0;
    }
    chunks
        .iter()
        .position(|c| offset < c.end)
        .unwrap_or(chunks.len() - 1)
}

/// Sum of chunk lengths preceding `index`.
pub fn read_before(chunks: &[SpeechChunk], index: usize) -> usize {
    chunks
        .iter()
        .take(index.min(chunks.len()))
        .map(|c| c.len())
        .sum()
}

/// Estimates reading duration in seconds for `chars` characters at speed `rate`.
pub fn estimate_seconds(chars: usize, rate: f32) -> i32 {
    if chars == 0 {
        0
    } else {
        let r = f64::from(rate.clamp(0.25, 4.0));
        ((chars as f64) / (CHARS_PER_SECOND * r)).round().max(1.0) as i32
    }
}

/// Formats read-aloud duration: `"45 s"`, `"3 min"`, `"1 h 05"`.
pub fn duration(seconds: i32) -> String {
    if seconds < 60 {
        format!("{seconds} s")
    } else if seconds < 3_600 {
        format!("{} min", (seconds + 30) / 60)
    } else {
        let minutes = (seconds + 30) / 60;
        format!("{} h {:02}", minutes / 60, minutes % 60)
    }
}

/// Output filename for exported spoken audio (`"Cours v1.2 (lu).mp3"`, `"Texte lu.m4a"`).
pub fn output_name(source_name: Option<&str>, ext: &str) -> String {
    let base = source_name
        .map(safe_names::base_of)
        .filter(|b| !b.trim().is_empty())
        .map(|b| format!("{b} (lu)"))
        .unwrap_or_else(|| "Texte lu".to_string());
    let sanitized = safe_names::sanitize(&base, "Texte lu");
    safe_names::with_extension(&format!("{sanitized}.x"), ext)
}

// MARK: - VoiceList (TTS voice sorting & French labels)

pub const MAX_LANGUAGES: usize = 14;
pub const MAX_VOICES: usize = 10;

const PREFERRED_LANGS: &[&str] = &["fr", "en", "es", "de", "it", "pt", "ar", "nl"];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VoiceInfo {
    pub name: String,
    pub tag: String,
    pub offline: bool,
    pub quality: i32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LanguageChoice {
    pub code: String,
    pub label: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VoiceChoice {
    pub name: String,
    pub label: String,
    pub offline: bool,
}

fn parse_bcp47(tag: &str) -> (String, String) {
    let mut parts = tag.split(['-', '_']);
    let lang = parts.next().unwrap_or("").to_ascii_lowercase();
    let mut region = String::new();
    for p in parts {
        if (p.len() == 2 && p.bytes().all(|b| b.is_ascii_alphabetic()))
            || (p.len() == 3 && p.bytes().all(|b| b.is_ascii_digit()))
        {
            region = p.to_ascii_uppercase();
            break;
        }
    }
    (lang, region)
}

/// French display name of an ISO 639-1 language code (`"fr"` -> `"Français"`, `"ja"` -> `"Japonais"`).
pub fn language_label(code: &str) -> String {
    let lower = code.to_ascii_lowercase();
    match lower.as_str() {
        "fr" => "Français",
        "en" => "Anglais",
        "es" => "Espagnol",
        "de" => "Allemand",
        "it" => "Italien",
        "pt" => "Portugais",
        "ar" => "Arabe",
        "nl" => "Néerlandais",
        "ja" => "Japonais",
        "zh" => "Chinois",
        "ko" => "Coréen",
        "ru" => "Russe",
        "pl" => "Polonais",
        "tr" => "Turc",
        "sv" => "Suédois",
        "da" => "Danois",
        "no" | "nb" => "Norvégien",
        "fi" => "Finnois",
        "cs" => "Tchèque",
        "ro" => "Roumain",
        "hu" => "Hongrois",
        "el" => "Grec",
        "he" | "iw" => "Hébreu",
        "hi" => "Hindi",
        "id" | "in" => "Indonésien",
        "vi" => "Vietnamien",
        "th" => "Thaï",
        "uk" => "Ukrainien",
        "ca" => "Catalan",
        "hr" => "Croate",
        "sk" => "Slovaque",
        "bg" => "Bulgare",
        _ => return code.to_string(),
    }
    .to_string()
}

fn region_label(lang: &str, country: &str) -> String {
    match country.to_ascii_uppercase().as_str() {
        "FR" => "France",
        "CA" => "Canada",
        "BE" => "Belgique",
        "CH" => "Suisse",
        "US" => "États-Unis",
        "GB" => "Royaume-Uni",
        "AU" => "Australie",
        "IN" => "Inde",
        "IE" => "Irlande",
        "ES" => "Espagne",
        "MX" => "Mexique",
        "AR" => "Argentine",
        "CO" => "Colombie",
        "DE" => "Allemagne",
        "AT" => "Autriche",
        "IT" => "Italie",
        "PT" => "Portugal",
        "BR" => "Brésil",
        "NL" => "Pays-Bas",
        "JP" => "Japon",
        "CN" => "Chine",
        "TW" => "Taïwan",
        "HK" => "Hong Kong",
        "KR" => "Corée du Sud",
        "RU" => "Russie",
        "PL" => "Pologne",
        "TR" => "Turquie",
        "SA" => "Arabie saoudite",
        "EG" => "Égypte",
        "MA" => "Maroc",
        "SE" => "Suède",
        "DK" => "Danemark",
        "NO" => "Norvège",
        "FI" => "Finlande",
        "CZ" => "Tchéquie",
        "RO" => "Roumanie",
        "HU" => "Hongrie",
        "GR" => "Grèce",
        "IL" => "Israël",
        "ID" => "Indonésie",
        "VN" => "Vietnam",
        "TH" => "Thaïlande",
        "UA" => "Ukraine",
        "" => return language_label(lang),
        other => return other.to_string(),
    }
    .to_string()
}

fn home_region(language: &str) -> &'static str {
    match language {
        "fr" => "FR",
        "en" => "US",
        "es" => "ES",
        "pt" => "BR",
        "de" => "DE",
        "it" => "IT",
        "nl" => "NL",
        "ar" => "SA",
        _ => "",
    }
}

/// Returns up to [`MAX_LANGUAGES`] available languages sorted by device/French/preferred/alphabetical.
pub fn voice_languages(voices: &[VoiceInfo], device: &str) -> Vec<LanguageChoice> {
    let mut codes = Vec::new();
    let mut seen = HashSet::new();
    for v in voices {
        let (lang, _) = parse_bcp47(&v.tag);
        if !lang.is_empty() && seen.insert(lang.clone()) {
            codes.push(lang);
        }
    }

    let mut order = Vec::new();
    let mut order_seen = HashSet::new();
    for candidate in std::iter::once(device.to_ascii_lowercase())
        .chain(std::iter::once("fr".to_string()))
        .chain(PREFERRED_LANGS.iter().map(|s| (*s).to_string()))
    {
        if order_seen.insert(candidate.clone()) {
            order.push(candidate);
        }
    }

    let first: Vec<String> = order.into_iter().filter(|c| seen.contains(c)).collect();
    let first_set: HashSet<&str> = first.iter().map(String::as_str).collect();
    let mut rest: Vec<String> = codes
        .into_iter()
        .filter(|c| !first_set.contains(c.as_str()))
        .collect();
    rest.sort_by_key(|c| language_label(c));

    first
        .into_iter()
        .chain(rest)
        .take(MAX_LANGUAGES)
        .map(|code| {
            let label = language_label(&code);
            LanguageChoice { code, label }
        })
        .collect()
}

/// Returns up to [`MAX_VOICES`] voices for `language` sorted by offline, region priority, quality, name.
pub fn voice_choices(
    voices: &[VoiceInfo],
    language: &str,
    device_region: &str,
) -> Vec<VoiceChoice> {
    let home = home_region(language);
    let mut mine: Vec<&VoiceInfo> = voices
        .iter()
        .filter(|v| parse_bcp47(&v.tag).0 == language)
        .collect();
    mine.sort_by(|a, b| {
        let (_, ca) = parse_bcp47(&a.tag);
        let (_, cb) = parse_bcp47(&b.tag);
        let rank = |c: &str| {
            if c.eq_ignore_ascii_case(device_region) {
                0
            } else if !home.is_empty() && c.eq_ignore_ascii_case(home) {
                1
            } else {
                2
            }
        };
        (!a.offline)
            .cmp(&!b.offline)
            .then_with(|| rank(&ca).cmp(&rank(&cb)))
            .then_with(|| ca.cmp(&cb))
            .then_with(|| b.quality.cmp(&a.quality))
            .then_with(|| a.name.cmp(&b.name))
    });
    mine.truncate(MAX_VOICES);

    let mut counts: HashMap<String, usize> = HashMap::new();
    mine.into_iter()
        .map(|v| {
            let (lang, country) = parse_bcp47(&v.tag);
            let region = region_label(&lang, &country);
            let n = counts.entry(region.clone()).or_insert(0);
            *n += 1;
            VoiceChoice {
                name: v.name.clone(),
                label: format!("{region} · voix {n}"),
                offline: v.offline,
            }
        })
        .collect()
}

/// Picks the initial language: device language if present, else `"fr"`, else first available.
pub fn default_voice_language(languages: &[LanguageChoice], device: &str) -> Option<String> {
    let dev = device.to_ascii_lowercase();
    languages
        .iter()
        .find(|l| l.code == dev)
        .or_else(|| languages.iter().find(|l| l.code == "fr"))
        .or_else(|| languages.first())
        .map(|l| l.code.clone())
}

// MARK: - VoiceText & VoiceModelFiles (Vocaux en texte / Vosk)

pub const VOICE_UNSURE_THRESHOLD: f32 = 0.6;
pub const VOICE_PARAGRAPH_GAP_MS: i64 = 2_500;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VoiceWord {
    pub text: String,
    pub start_ms: i64,
    pub end_ms: i64,
    pub confidence: f32,
}

impl VoiceWord {
    pub fn unsure(&self) -> bool {
        self.confidence < VOICE_UNSURE_THRESHOLD
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct VoiceSentence {
    pub words: Vec<VoiceWord>,
}

impl VoiceSentence {
    pub fn start_ms(&self) -> i64 {
        self.words.first().map(|w| w.start_ms).unwrap_or(0)
    }

    pub fn end_ms(&self) -> i64 {
        self.words.last().map(|w| w.end_ms).unwrap_or(0)
    }

    pub fn text(&self) -> String {
        let raw: Vec<&str> = self.words.iter().map(|w| w.text.as_str()).collect();
        voice_sentence(&raw)
    }
}

/// Parses a Vosk final JSON result into [`VoiceWord`]s (falling back to `"text"` without timings).
pub fn parse_vosk_result(json: &str) -> Vec<VoiceWord> {
    let Ok(val) = serde_json::from_str::<serde_json::Value>(json) else {
        return Vec::new();
    };
    let Some(root) = val.as_object() else {
        return Vec::new();
    };
    if let Some(arr) = root.get("result").and_then(|v| v.as_array()) {
        let words: Vec<VoiceWord> = arr
            .iter()
            .filter_map(|item| {
                let w = item.as_object()?;
                let text = w.get("word")?.as_str()?.trim();
                if text.is_empty() || text == "<unk>" || text == "[unk]" {
                    return None;
                }
                let start = w.get("start").and_then(|v| v.as_f64()).unwrap_or(0.0);
                let end = w.get("end").and_then(|v| v.as_f64()).unwrap_or(0.0);
                let conf = w.get("conf").and_then(|v| v.as_f64()).unwrap_or(1.0) as f32;
                Some(VoiceWord {
                    text: text.to_string(),
                    start_ms: (start * 1000.0) as i64,
                    end_ms: (end * 1000.0) as i64,
                    confidence: conf.clamp(0.0, 1.0),
                })
            })
            .collect();
        if !words.is_empty() {
            return words;
        }
    }
    root.get("text")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .split(' ')
        .map(str::trim)
        .filter(|w| !w.is_empty() && *w != "<unk>" && *w != "[unk]")
        .map(|w| VoiceWord {
            text: w.to_string(),
            start_ms: 0,
            end_ms: 0,
            confidence: 1.0,
        })
        .collect()
}

/// Extracts `"partial"` text from a live Vosk partial JSON message.
pub fn parse_vosk_partial(json: &str) -> String {
    serde_json::from_str::<serde_json::Value>(json)
        .ok()
        .and_then(|v| v.get("partial")?.as_str().map(|s| s.trim().to_string()))
        .unwrap_or_default()
}

/// Joins recognized words into a capitalized, punctuated French sentence (`["t'", "es", "où"]` -> `"T'es où."`).
pub fn voice_sentence(words: &[&str]) -> String {
    if words.is_empty() {
        return String::new();
    }
    let mut joined = String::new();
    for &word in words {
        if !joined.is_empty()
            && !joined.ends_with('\'')
            && !joined.ends_with('’')
            && !word.starts_with('-')
        {
            joined.push(' ');
        }
        joined.push_str(word);
    }
    let collapsed: String = joined.split_whitespace().collect::<Vec<_>>().join(" ");
    if collapsed.is_empty() {
        return String::new();
    }
    let mut chars = collapsed.chars();
    let first = chars.next().unwrap();
    let mut capital = String::with_capacity(collapsed.len() + 1);
    if first.is_lowercase() {
        for u in first.to_uppercase() {
            capital.push(u);
        }
    } else {
        capital.push(first);
    }
    capital.push_str(chars.as_str());
    if capital
        .chars()
        .last()
        .is_some_and(|c| matches!(c, '.' | '!' | '?' | '…'))
    {
        capital
    } else {
        capital.push('.');
        capital
    }
}

/// Splits sentences into paragraphs whenever a pause exceeds [`VOICE_PARAGRAPH_GAP_MS`].
pub fn voice_paragraphs(sentences: &[VoiceSentence]) -> Vec<String> {
    let mut out = Vec::new();
    let mut current = String::new();
    let mut last_end = -1i64;
    for s in sentences.iter().filter(|s| !s.words.is_empty()) {
        let timed = s.start_ms() > 0 || s.end_ms() > 0;
        if !current.is_empty()
            && timed
            && last_end >= 0
            && s.start_ms() - last_end > VOICE_PARAGRAPH_GAP_MS
        {
            out.push(std::mem::take(&mut current));
        }
        if !current.is_empty() {
            current.push(' ');
        }
        current.push_str(&s.text());
        last_end = s.end_ms();
    }
    if !current.is_empty() {
        out.push(current);
    }
    out
}

pub fn voice_plain_text(sentences: &[VoiceSentence]) -> String {
    voice_paragraphs(sentences).join("\n\n")
}

pub fn voice_word_count(sentences: &[VoiceSentence]) -> usize {
    sentences.iter().map(|s| s.words.len()).sum()
}

pub fn voice_unsure_share(sentences: &[VoiceSentence]) -> f32 {
    let total = voice_word_count(sentences);
    if total == 0 {
        return 0.0;
    }
    let unsure: usize = sentences
        .iter()
        .flat_map(|s| s.words.iter())
        .filter(|w| w.unsure())
        .count();
    unsure as f32 / total as f32
}

/// Clock display rounding milliseconds to nearest second (`7_200` -> `"0:07"`, `65_000` -> `"1:05"`).
pub fn voice_clock(ms: i64) -> String {
    let total = (ms.max(0) + 500) / 1000;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

pub fn voice_words_label(count: usize) -> String {
    if count <= 1 {
        format!("{count} mot")
    } else {
        format!("{count} mots")
    }
}

/// Real-time factor string (`"× 3,5"`), or `None` when audio is < 1 s or `took_ms <= 0`.
pub fn voice_speed(sound_ms: i64, took_ms: i64) -> Option<String> {
    if sound_ms < 1_000 || took_ms <= 0 {
        return None;
    }
    let x = sound_ms as f64 / took_ms as f64;
    Some(format!("× {}", fmt::french_decimal(x, 1)))
}

pub fn voice_output_name(source_name: &str) -> String {
    let base = safe_names::base_of(source_name);
    let base = if base.trim().is_empty() {
        "vocal"
    } else {
        base
    };
    safe_names::with_extension(&format!("{base} (texte).txt"), "txt")
}

pub fn voice_file_text(source_name: &str, duration_ms: i64, sentences: &[VoiceSentence]) -> String {
    format!(
        "Vocal : {source_name} ({})\nTranscrit hors ligne par Gulp. Relis-le : la reconnaissance peut se tromper.\n\n{}\n",
        voice_clock(duration_ms),
        voice_plain_text(sentences)
    )
}

/// Vosk French small model pinned metadata & safe ZIP extraction rules (`VoiceModelFiles.kt`).
pub mod voice_model {
    use super::*;

    pub const ID: &str = "vosk-model-small-fr-0.22";
    pub const URL: &str = "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip";
    pub const ZIP_BYTES: u64 = 42_233_323;
    pub const ZIP_SHA256: &str = "cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad";
    pub const UNPACKED_BYTES: u64 = 68_483_807;
    pub const NEEDED_FREE_BYTES: u64 = ZIP_BYTES + UNPACKED_BYTES + 20_000_000;
    pub const MAX_ENTRY_BYTES: u64 = 40_000_000;

    pub const REQUIRED: &[&str] = &[
        "am/final.mdl",
        "graph/HCLr.fst",
        "graph/Gr.fst",
        "conf/mfcc.conf",
        "conf/model.conf",
        "ivector/final.ie",
    ];

    const FORMAT_WHITELIST: &str = "mov,mp4,m4a,3gp,3g2,mj2,matroska,webm,avi,asf,flv,mpegts,mpeg,mpegvideo,ogg,wav,w64,mp3,aac,flac,aiff,amr,ac3,eac3,dts,image2,png_pipe";

    /// Relative extraction target inside the model directory, or `None` if skipped/unsafe.
    pub fn target(entry_name: &str) -> Option<String> {
        let name = entry_name.replace('\\', "/");
        if name.ends_with('/') {
            return None;
        }
        let prefix = format!("{ID}/");
        let inside = name.strip_prefix(&prefix)?;
        let parts: Vec<&str> = inside.split('/').collect();
        if parts.len() > 4
            || parts
                .iter()
                .any(|p| p.is_empty() || *p == "." || *p == ".." || p.contains('\0'))
        {
            return None;
        }
        Some(inside.to_string())
    }

    /// True when every file in [`REQUIRED`] is present.
    pub fn complete(present: &[String]) -> bool {
        REQUIRED.iter().all(|req| present.iter().any(|p| p == req))
    }

    pub fn hex(bytes: &[u8]) -> String {
        hex_lower(bytes)
    }

    pub fn download_label() -> String {
        format!("{} Mo", (ZIP_BYTES + 500_000) / 1_000_000)
    }

    fn is_inside_work_root(root: &str, path: &str) -> bool {
        let base = root.trim_end_matches('/');
        if !base.starts_with('/') || base.len() < 2 || !path.starts_with(&format!("{base}/")) {
            return false;
        }
        path[1..]
            .split('/')
            .all(|seg| !seg.is_empty() && seg != "." && seg != "..")
    }

    /// FFmpeg arguments to decode a voice note inside `root` to 16 kHz mono signed 16-bit PCM.
    pub fn decode_args(root: &str, input: &str, output: &str) -> Result<Vec<String>, GulpError> {
        if !is_inside_work_root(root, input) || !is_inside_work_root(root, output) {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".to_string(),
            ));
        }
        if input == output {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".to_string(),
            ));
        }
        Ok(vec![
            "-nostdin",
            "-hide_banner",
            "-y",
            "-nostats",
            "-progress",
            "pipe:1",
            "-protocol_whitelist",
            "file,pipe",
            "-format_whitelist",
            FORMAT_WHITELIST,
            "-i",
            input,
            "-map",
            "0:a:0",
            "-vn",
            "-sn",
            "-dn",
            "-ac",
            "1",
            "-ar",
            "16000",
            "-c:a",
            "pcm_s16le",
            "-f",
            "s16le",
            output,
        ]
        .into_iter()
        .map(str::to_string)
        .collect())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn slice_utf16(text: &str, start: usize, end: usize) -> String {
        let units: Vec<u16> = text.encode_utf16().collect();
        String::from_utf16_lossy(&units[start..end])
    }

    fn pieces(text: &str, max: usize) -> Vec<String> {
        chunks(text, max)
            .into_iter()
            .map(|c| slice_utf16(text, c.start, c.end))
            .collect()
    }

    #[test]
    fn speech_text_kinds_decode_chunks_blocks_and_formats() {
        assert_eq!(Some(SpeechSource::Text), kind_of("notes.TXT", None));
        assert_eq!(
            Some(SpeechSource::Pdf),
            kind_of("cours.pdf", Some("application/octet-stream"))
        );
        assert_eq!(Some(SpeechSource::Docx), kind_of("lettre.docx", None));
        assert_eq!(
            Some(SpeechSource::Epub),
            kind_of("livre", Some("application/epub+zip"))
        );
        assert_eq!(Some(SpeechSource::Subtitles), kind_of("film.srt", None));
        assert_eq!(
            Some(SpeechSource::Text),
            kind_of("sans-extension", Some("text/plain"))
        );
        assert_eq!(None, kind_of("photo.jpg", Some("image/jpeg")));
        assert_eq!(None, kind_of("inconnu", None));

        assert_eq!("été", decode("été".as_bytes()));
        assert_eq!("été", decode(&[0xE9, 0x74, 0xE9]));

        assert_eq!(
            vec!["Bonjour !", "Comment vas-tu ?", "Moi, ça va… merci.", "Fin"],
            pieces(
                "Bonjour ! Comment vas-tu ? Moi, ça va… merci.\nFin",
                CHUNK_MAX
            )
        );
        assert_eq!(
            vec!["Il coûte 3.50 € sur gulp.app ce mois-ci."],
            pieces("Il coûte 3.50 € sur gulp.app ce mois-ci.", CHUNK_MAX)
        );
        assert_eq!(
            vec!["« Viens ! »", "Il vint."],
            pieces("« Viens ! » Il vint.", CHUNK_MAX)
        );

        let text = "  Un.   Deux.\n\nTrois.";
        let cs = chunks(text, CHUNK_MAX);
        assert_eq!(
            vec!["Un.", "Deux.", "Trois."],
            cs.iter()
                .map(|c| slice_utf16(text, c.start, c.end))
                .collect::<Vec<_>>()
        );
        assert_eq!(0, chunk_at(&cs, 0));
        assert_eq!(1, chunk_at(&cs, 9));
        assert_eq!(2, chunk_at(&cs, 999));
        assert_eq!(8, read_before(&cs, 2));

        let long = "aaaa bbbb cccc, dddd eeee ffff gggg hhhh iiii";
        let parts = pieces(long, 20);
        assert_eq!("aaaa bbbb cccc,", parts[0]);
        assert!(parts.iter().all(|p| p.len() <= 20));
        assert_eq!(
            vec!["x".repeat(10), "x".repeat(10), "xxx".to_string()],
            pieces(&"x".repeat(23), 10)
        );
        assert_eq!(
            vec!["Avant.", "Après."],
            pieces("Avant.\n***\n— —\nAprès.", CHUNK_MAX)
        );
        assert!(chunks("   \n  ", CHUNK_MAX).is_empty());

        let blk_text = "Un. Deux. Trois. Quatre.";
        let bcs = chunks(blk_text, CHUNK_MAX);
        let blks = blocks(&bcs, 10);
        assert_eq!(
            vec!["Un. Deux.", "Trois.", "Quatre."],
            blks.iter()
                .map(|b| slice_utf16(blk_text, b.start, b.end))
                .collect::<Vec<_>>()
        );

        assert_eq!(
            "Un deux\ntrois\n\nquatre",
            normalize(
                "Un\t  deux \r\n  trois\r\n\r\n\r\n\nquatre  \u{200B}",
                MAX_CHARS
            )
        );
        let cut = normalize(&"mot ".repeat(100), 50);
        assert!(cut.len() <= 50 && !cut.ends_with(' ') && cut.ends_with("mot"));

        let md = "# Titre\nUn **gras**, un *italique* et un [lien](https://x.fr).\n- point ~~barré~~\n> citation `code`\n```\nval x = 1\n```\n| a | b |\n|---|---|\n| 1 | 2 |\nsnake_case reste";
        assert_eq!(
            "Titre\nUn gras, un italique et un lien.\npoint barré\ncitation code\n\na, b\n1, 2\nsnake_case reste",
            normalize(&from_markdown(md), MAX_CHARS)
        );

        let srt = "1\n00:00:01,000 --> 00:00:02,000\n<i>Bonjour</i> à tous.\n\n2\n00:00:03,000 --> 00:00:04,000\n{\\an8}- On commence ?\n";
        assert_eq!("Bonjour à tous. On commence ?", from_subtitles(srt));
        let vtt = "WEBVTT\n\nNOTE une note\nsur deux lignes\n\n00:01.000 --> 00:02.000\nSalut.\n";
        assert_eq!("Salut.", from_subtitles(vtt));

        let html = "<html><head><title>T</title><style>p{}</style></head><body><h1>Titre</h1><p>Un &amp; deux&nbsp;: &eacute;t&#233; &#x2014; fin</p><script>alert(1)</script><table><tr><td>a</td><td>b</td></tr></table></body></html>";
        assert_eq!(
            "Titre\nUn & deux : été — fin\na, b,",
            normalize(&from_html(html), MAX_CHARS)
        );
        assert_eq!("&bogus; &#0;", entities("&bogus; &#0;"));

        assert_eq!(0, estimate_seconds(0, 1.0));
        assert_eq!(10, estimate_seconds(145, 1.0));
        assert_eq!(5, estimate_seconds(145, 2.0));
        assert_eq!("45 s", duration(45));
        assert_eq!("3 min", duration(170));
        assert_eq!("1 h 05", duration(3_900));
        assert_eq!("Texte lu.m4a", output_name(None, "m4a"));
        assert_eq!(
            "Cours v1.2 (lu).mp3",
            output_name(Some("Cours v1.2.pdf"), "mp3")
        );
        assert_eq!(
            "_etc_passwd (lu).wav",
            output_name(Some("/etc/passwd"), "wav")
        );
    }

    #[test]
    fn voice_list_ordering_and_labels() {
        let all = vec![
            VoiceInfo {
                name: "en-us-x-sfg-local".into(),
                tag: "en-US".into(),
                offline: true,
                quality: 300,
            },
            VoiceInfo {
                name: "fr-ca-x-caa-network".into(),
                tag: "fr-CA".into(),
                offline: false,
                quality: 400,
            },
            VoiceInfo {
                name: "fr-fr-x-frd-local".into(),
                tag: "fr-FR".into(),
                offline: true,
                quality: 300,
            },
            VoiceInfo {
                name: "fr-fr-x-vlf-local".into(),
                tag: "fr-FR".into(),
                offline: true,
                quality: 400,
            },
            VoiceInfo {
                name: "fr-ca-x-cab-local".into(),
                tag: "fr-CA".into(),
                offline: true,
                quality: 300,
            },
            VoiceInfo {
                name: "ja-jp-x-htm-local".into(),
                tag: "ja-JP".into(),
                offline: true,
                quality: 300,
            },
            VoiceInfo {
                name: "de-de-x-deb-local".into(),
                tag: "de-DE".into(),
                offline: true,
                quality: 300,
            },
        ];
        assert_eq!(
            vec!["fr", "en", "de", "ja"],
            voice_languages(&all, "fr")
                .iter()
                .map(|l| l.code.as_str())
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec!["en", "fr", "de", "ja"],
            voice_languages(&all, "en")
                .iter()
                .map(|l| l.code.as_str())
                .collect::<Vec<_>>()
        );
        assert_eq!("Français", voice_languages(&all, "fr")[0].label);
        assert_eq!("Japonais", language_label("ja"));

        let fr = voice_choices(&all, "fr", "FR");
        assert_eq!(
            vec![
                "fr-fr-x-vlf-local",
                "fr-fr-x-frd-local",
                "fr-ca-x-cab-local",
                "fr-ca-x-caa-network"
            ],
            fr.iter().map(|v| v.name.as_str()).collect::<Vec<_>>()
        );
        assert_eq!(
            vec![
                "France · voix 1",
                "France · voix 2",
                "Canada · voix 1",
                "Canada · voix 2"
            ],
            fr.iter().map(|v| v.label.as_str()).collect::<Vec<_>>()
        );
        assert!(!fr.last().unwrap().offline);
        assert_eq!("fr-ca-x-cab-local", voice_choices(&all, "fr", "CA")[0].name);

        let langs = voice_languages(&all, "fr");
        assert_eq!(Some("de".to_string()), default_voice_language(&langs, "DE"));
        assert_eq!(Some("fr".to_string()), default_voice_language(&langs, "it"));
        assert_eq!(None, default_voice_language(&[], "fr"));
    }

    #[test]
    fn vosk_voice_text_and_model_files() {
        let json = r#"{
          "result" : [
            {"conf": 1.0, "end": 0.45, "start": 0.0, "word": "salut"},
            {"conf": 0.972726, "end": 0.81, "start": 0.51, "word": "c'est"},
            {"conf": 0.364109, "end": 1.17, "start": 0.81, "word": "moi"}
          ],
          "text": "salut c'est moi"
        }"#;
        let words = parse_vosk_result(json);
        assert_eq!(
            vec!["salut", "c'est", "moi"],
            words.iter().map(|w| w.text.as_str()).collect::<Vec<_>>()
        );
        assert_eq!(510, words[1].start_ms);
        assert_eq!(1170, words[2].end_ms);
        assert!(!words[0].unsure());
        assert!(words[2].unsure());

        assert_eq!(
            vec!["bonjour", "à", "tous"],
            parse_vosk_result(r#"{"text": "bonjour à tous"}"#)
                .iter()
                .map(|w| w.text.as_str())
                .collect::<Vec<_>>()
        );
        assert!(parse_vosk_result(r#"{"text": ""}"#).is_empty());
        assert!(parse_vosk_result("not json").is_empty());
        assert_eq!(
            "salut c'est",
            parse_vosk_partial(r#"{"partial": "salut c'est"}"#)
        );
        assert_eq!("é\"\\", parse_vosk_partial(r#"{"partial":"é\"\\"}"#));

        assert_eq!(
            "Salut c'est moi.",
            voice_sentence(&["salut", "c'est", "moi"])
        );
        assert_eq!("T'es où.", voice_sentence(&["t'", "es", "où"]));
        assert_eq!("Éric arrive.", voice_sentence(&["éric", "arrive"]));

        let sents = vec![
            VoiceSentence {
                words: vec![VoiceWord {
                    text: "bonjour".into(),
                    start_ms: 0,
                    end_ms: 500,
                    confidence: 1.0,
                }],
            },
            VoiceSentence {
                words: vec![
                    VoiceWord {
                        text: "ça".into(),
                        start_ms: 1_000,
                        end_ms: 1_200,
                        confidence: 1.0,
                    },
                    VoiceWord {
                        text: "va".into(),
                        start_ms: 1_200,
                        end_ms: 1_500,
                        confidence: 1.0,
                    },
                ],
            },
            VoiceSentence {
                words: vec![VoiceWord {
                    text: "bisous".into(),
                    start_ms: 6_000,
                    end_ms: 6_600,
                    confidence: 1.0,
                }],
            },
        ];
        assert_eq!(vec!["Bonjour. Ça va.", "Bisous."], voice_paragraphs(&sents));
        assert_eq!("Bonjour. Ça va.\n\nBisous.", voice_plain_text(&sents));
        assert_eq!(4, voice_word_count(&sents));

        assert_eq!("0:07", voice_clock(7_200));
        assert_eq!("1:05", voice_clock(65_000));
        assert_eq!("1:02:03", voice_clock(3_723_000));
        assert_eq!("1 mot", voice_words_label(1));
        assert_eq!("12 mots", voice_words_label(12));
        assert_eq!(Some("× 3,5".to_string()), voice_speed(7_000, 2_000));
        assert_eq!(None, voice_speed(500, 100));
        assert_eq!(
            "PTT-20261011-WA0003 (texte).txt",
            voice_output_name("PTT-20261011-WA0003.opus")
        );

        assert_eq!(
            Some("am/final.mdl".to_string()),
            voice_model::target("vosk-model-small-fr-0.22/am/final.mdl")
        );
        assert_eq!(None, voice_model::target("vosk-model-small-fr-0.22/"));
        assert_eq!(None, voice_model::target("other/am/final.mdl"));
        assert_eq!(
            None,
            voice_model::target("vosk-model-small-fr-0.22/../../shared_prefs/x.xml")
        );
        assert_eq!(None, voice_model::target("vosk-model-small-fr-0.22//x"));
        assert_eq!("42 Mo", voice_model::download_label());
        assert_eq!("00ff10", voice_model::hex(&[0, 0xFF, 16]));

        let root = "/data/cache/gulp-work";
        let args = voice_model::decode_args(
            root,
            &format!("{root}/a/input.opus"),
            &format!("{root}/a/voice.pcm"),
        )
        .unwrap();
        assert_eq!(format!("{root}/a/voice.pcm"), *args.last().unwrap());
        assert!(args.contains(&"16000".to_string()));
        assert!(voice_model::decode_args(
            root,
            "/sdcard/input.opus",
            &format!("{root}/a/voice.pcm")
        )
        .is_err());
        assert!(
            voice_model::decode_args(root, &format!("{root}/a/x"), &format!("{root}/a/x")).is_err()
        );
    }
}
