//! Text counting, grapheme clustering, SMS part calculation, reading time, and case transforms
//! mirroring `core/textcount/{TextCounter,CaseChanger}.kt`.

use std::collections::HashMap;

use gulp_foundation::fmt;
use serde::{Deserialize, Serialize};

use crate::unicode_util::is_combining_mark;

pub const MAX_LENGTH: usize = 50_000;
pub const READING_WPM: usize = 230;
pub const SPEAKING_WPM: usize = 150;
pub const SAMPLE: &str = "Salut ! On se retrouve samedi chez Léa vers 20 h ? Apporte tes jeux, j'apporte le dessert 🎂. Ce sera génial.";

/// Text statistics summary.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TextStats {
    pub characters: u32,
    pub characters_no_spaces: u32,
    pub words: u32,
    pub sentences: u32,
    pub paragraphs: u32,
    pub lines: u32,
    pub reading_seconds: u32,
    pub speaking_seconds: u32,
    pub longest_word: String,
    pub top_words: Vec<WordCount>,
}

impl TextStats {
    pub fn is_empty(&self) -> bool {
        self.characters == 0
    }
}

/// Frequency entry for a repeated word.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct WordCount {
    pub word: String,
    pub count: u32,
}

/// Platform character limit definition.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TextLimit {
    pub label: String,
    pub max: i32,
}

/// How a text fits against one [`TextLimit`].
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LimitFit {
    pub limit: TextLimit,
    pub used: i32,
}

impl LimitFit {
    pub fn left(&self) -> i32 {
        self.limit.max - self.used
    }

    pub fn over(&self) -> bool {
        self.used > self.limit.max
    }

    pub fn fraction(&self) -> f32 {
        if self.limit.max == 0 {
            0.0
        } else {
            self.used as f32 / self.limit.max as f32
        }
    }
}

/// SMS segmentation result (GSM-7 160/153 vs UCS-2/UTF-16 70/67).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SmsFit {
    pub parts: i32,
    pub unicode: bool,
    pub units: i32,
    pub per_part: i32,
}

impl SmsFit {
    pub fn left_in_part(&self) -> i32 {
        if self.parts == 0 {
            self.per_part
        } else {
            self.parts * self.per_part - self.units
        }
    }
}

/// Standard platform limits checked by [`fits`].
pub fn limits() -> Vec<TextLimit> {
    vec![
        TextLimit {
            label: "Post X".to_string(),
            max: 280,
        },
        TextLimit {
            label: "Bio Instagram".to_string(),
            max: 150,
        },
        TextLimit {
            label: "Titre YouTube".to_string(),
            max: 100,
        },
        TextLimit {
            label: "Statut WhatsApp".to_string(),
            max: 700,
        },
    ]
}

/// Computes full [`TextStats`] for `text`.
pub fn stats(text: &str) -> TextStats {
    if text.is_empty() {
        return TextStats {
            characters: 0,
            characters_no_spaces: 0,
            words: 0,
            sentences: 0,
            paragraphs: 0,
            lines: 0,
            reading_seconds: 0,
            speaking_seconds: 0,
            longest_word: String::new(),
            top_words: Vec::new(),
        };
    }
    let clusters = graphemes(text);
    let word_list = words(text);
    let mut longest_word = String::new();
    let mut longest_len = 0usize;
    for w in &word_list {
        let len = graphemes(w).len();
        if len > longest_len {
            longest_len = len;
            longest_word.clone_from(w);
        }
    }
    TextStats {
        characters: clusters.len() as u32,
        characters_no_spaces: clusters.iter().filter(|g| !g.trim().is_empty()).count() as u32,
        words: word_list.len() as u32,
        sentences: sentences(text),
        paragraphs: paragraphs(text),
        lines: text.split('\n').count() as u32,
        reading_seconds: reading_seconds(word_list.len(), READING_WPM),
        speaking_seconds: reading_seconds(word_list.len(), SPEAKING_WPM),
        longest_word,
        top_words: top_words(&word_list, 5),
    }
}

/// Evaluates `text` against all [`limits`].
pub fn fits(text: &str) -> Vec<LimitFit> {
    let count = graphemes(text).len() as i32;
    limits()
        .into_iter()
        .map(|limit| LimitFit { limit, used: count })
        .collect()
}

/// Splits `text` into user-perceived grapheme clusters (accents, skin tones, ZWJ emoji, flags, `\r\n`).
pub fn graphemes(text: &str) -> Vec<String> {
    const ZWJ: u32 = 0x200D;
    let is_regional = |cp: u32| (0x1F1E6..=0x1F1FF).contains(&cp);
    let is_extending = |c: char| -> bool {
        let cp = c as u32;
        cp == ZWJ
            || (0xFE00..=0xFE0F).contains(&cp)
            || (0x1F3FB..=0x1F3FF).contains(&cp)
            || (0xE0020..=0xE007F).contains(&cp)
            || cp == 0x20E3
            || is_combining_mark(c)
    };

    let mut out = Vec::new();
    let mut current = String::new();
    let mut previous: Option<u32> = None;
    let mut regional_run = 0usize;

    for ch in text.chars() {
        let cp = ch as u32;
        let joins = !current.is_empty()
            && (is_extending(ch)
                || previous == Some(ZWJ)
                || (previous == Some('\r' as u32) && cp == '\n' as u32)
                || (is_regional(cp) && previous.is_some_and(is_regional) && regional_run % 2 == 1));
        if !joins && !current.is_empty() {
            out.push(std::mem::take(&mut current));
        }
        regional_run = if is_regional(cp) {
            if joins {
                regional_run + 1
            } else {
                1
            }
        } else {
            0
        };
        current.push(ch);
        previous = Some(cp);
    }
    if !current.is_empty() {
        out.push(current);
    }
    out
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || is_combining_mark(c)
}

fn is_glue(c: char) -> bool {
    matches!(c, '\'' | '’' | '-' | '‑' | ',' | '.')
}

/// Extracts words (preserving internal apostrophes, hyphens, and numeric decimal separators).
pub fn words(text: &str) -> Vec<String> {
    let chars: Vec<(usize, char)> = text.char_indices().collect();
    let mut out = Vec::new();
    let mut start: Option<usize> = None;
    for (idx, &(byte_pos, c)) in chars.iter().enumerate() {
        if is_word_char(c) {
            if start.is_none() {
                start = Some(byte_pos);
            }
        } else if let Some(s) = start {
            let glue = is_glue(c)
                && idx + 1 < chars.len()
                && is_word_char(chars[idx + 1].1)
                && ((c != ',' && c != '.')
                    || (idx > 0 && chars[idx - 1].1.is_numeric() && chars[idx + 1].1.is_numeric()));
            if !glue {
                out.push(text[s..byte_pos].to_string());
                start = None;
            }
        }
    }
    if let Some(s) = start {
        out.push(text[s..].to_string());
    }
    out
}

/// Counts sentences ended by `. ! ? … ‽` (ignoring decimal dots) or blank-line paragraph breaks.
pub fn sentences(text: &str) -> u32 {
    let chars: Vec<char> = text.chars().collect();
    let mut count = 0u32;
    let mut words_since = false;
    for (i, &c) in chars.iter().enumerate() {
        if c.is_alphanumeric() {
            words_since = true;
        } else if matches!(c, '.' | '!' | '?' | '…' | '‽') && words_since {
            let decimal = c == '.'
                && i > 0
                && chars[i - 1].is_numeric()
                && i + 1 < chars.len()
                && chars[i + 1].is_numeric();
            if !decimal {
                count += 1;
                words_since = false;
            }
        } else if c == '\n' && words_since && i + 1 < chars.len() && chars[i + 1] == '\n' {
            count += 1;
            words_since = false;
        }
    }
    if words_since {
        count += 1;
    }
    count
}

/// Counts non-blank text blocks separated by at least one blank line.
pub fn paragraphs(text: &str) -> u32 {
    let normalized = text.replace("\r\n", "\n");
    let mut count = 0u32;
    let mut in_para = false;
    for line in normalized.split('\n') {
        if line.trim().is_empty() {
            in_para = false;
        } else if !in_para {
            count += 1;
            in_para = true;
        }
    }
    count
}

fn reading_seconds(word_count: usize, wpm: usize) -> u32 {
    if word_count == 0 {
        0
    } else {
        ((word_count as f64) * 60.0 / (wpm as f64)).ceil() as u32
    }
}

const STOP_WORDS: &[&str] = &[
    "les", "des", "une", "est", "sont", "pas", "pour", "par", "avec", "dans", "sur", "que", "qui",
    "quoi", "mais", "ou", "donc", "car", "nous", "vous", "ils", "elles", "elle", "lui", "leur",
    "leurs", "mon", "ton", "son", "mes", "tes", "ses", "nos", "vos", "ces", "cet", "cette", "aux",
    "été", "être", "avoir", "fait", "comme", "tout", "tous", "toute", "toutes", "plus", "moins",
    "très", "aussi", "bien", "encore", "alors", "quand", "même", "sans", "sous", "entre", "vers",
    "chez", "the", "and", "you", "for", "that", "this", "with", "are", "was", "c'est", "j'ai",
];

fn top_words(word_list: &[String], limit: usize) -> Vec<WordCount> {
    let mut counts: HashMap<String, u32> = HashMap::new();
    for w in word_list {
        let lower = w.to_lowercase();
        if lower.chars().count() < 3
            || STOP_WORDS.contains(&lower.as_str())
            || lower.chars().all(char::is_numeric)
        {
            continue;
        }
        *counts.entry(lower).or_insert(0) += 1;
    }
    let mut items: Vec<WordCount> = counts
        .into_iter()
        .filter(|&(_, c)| c >= 2)
        .map(|(word, count)| WordCount { word, count })
        .collect();
    items.sort_by(|a, b| b.count.cmp(&a.count).then_with(|| a.word.cmp(&b.word)));
    items.truncate(limit);
    items
}

const GSM_BASIC: &str = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà";
const GSM_EXTENDED: &str = "^{}\\[~]|€\u{000C}";

/// Computes SMS encoding and segment count matching `TextCounter.sms`.
pub fn sms(text: &str) -> SmsFit {
    let unicode = text
        .chars()
        .any(|c| !GSM_BASIC.contains(c) && !GSM_EXTENDED.contains(c));
    let units = if unicode {
        // UCS-2 / UTF-16 code units (emoji = 2 units, matching Kotlin `text.length`).
        text.encode_utf16().count() as i32
    } else {
        let base = text.chars().count();
        let ext = text.chars().filter(|&c| GSM_EXTENDED.contains(c)).count();
        (base + ext) as i32
    };
    let single = if unicode { 70 } else { 160 };
    let multi = if unicode { 67 } else { 153 };
    let parts = if units == 0 {
        0
    } else if units <= single {
        1
    } else {
        (units + multi - 1) / multi
    };
    SmsFit {
        parts,
        unicode,
        units,
        per_part: if parts > 1 { multi } else { single },
    }
}

/// Formats an integer with French narrow no-break space thousands grouping (`"1\u{202F}234"`).
pub fn format_number(n: i32) -> String {
    fmt::french_thousands(i64::from(n))
}

/// Formats reading/speaking duration: `"0 s"`, `"45 s"`, `"1 min 30 s"`, `"2 min"`, `"1 h 05"`.
pub fn duration(seconds: i32) -> String {
    if seconds < 60 {
        format!("{seconds} s")
    } else if seconds < 3_600 {
        let m = seconds / 60;
        let s = seconds % 60;
        if s == 0 {
            format!("{m} min")
        } else {
            format!("{m} min {s} s")
        }
    } else {
        format!("{} h {:02}", seconds / 3_600, (seconds % 3_600) / 60)
    }
}

/// French singular/plural helper (`"1 mot"`, `"1\u{202F}200 mots"`, `"0 mot"`).
pub fn plural(n: i32, one: &str, many: Option<&str>) -> String {
    let plural_word = match many {
        Some(m) => m.to_string(),
        None => format!("{one}s"),
    };
    fmt::plural_fr(i64::from(n), one, &plural_word)
}

/// Case transformation mode mirroring `CaseKind`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum CaseKind {
    Upper,
    Lower,
    Sentence,
    Title,
    Alternate,
    Swap,
}

impl CaseKind {
    pub fn label(self) -> &'static str {
        match self {
            Self::Upper => "MAJUSCULES",
            Self::Lower => "minuscules",
            Self::Sentence => "Début de phrase",
            Self::Title => "Chaque Mot",
            Self::Alternate => "aLtErNé",
            Self::Swap => "iNVERSÉ",
        }
    }
}

/// Applies `kind` case transformation to `text`.
pub fn change_case(text: &str, kind: CaseKind) -> String {
    match kind {
        CaseKind::Upper => text.to_uppercase(),
        CaseKind::Lower => text.to_lowercase(),
        CaseKind::Sentence => {
            let mut out = String::with_capacity(text.len());
            let mut capital = true;
            for c in text.to_lowercase().chars() {
                if capital && c.is_alphabetic() {
                    for u in c.to_uppercase() {
                        out.push(u);
                    }
                    capital = false;
                    continue;
                }
                out.push(c);
                if matches!(c, '.' | '!' | '?' | '…' | '\n') {
                    capital = true;
                } else if c.is_alphanumeric() {
                    capital = false;
                }
            }
            out
        }
        CaseKind::Title => {
            let mut out = String::with_capacity(text.len());
            let mut previous: Option<char> = None;
            for c in text.to_lowercase().chars() {
                let starts = previous.is_none()
                    || previous.is_some_and(|p| {
                        p.is_whitespace() || matches!(p, '-' | '(' | '«' | '"' | '“' | '/')
                    });
                if starts && c.is_alphabetic() {
                    for u in c.to_uppercase() {
                        out.push(u);
                    }
                } else {
                    out.push(c);
                }
                previous = Some(c);
            }
            out
        }
        CaseKind::Alternate => {
            let mut out = String::with_capacity(text.len());
            let mut upper = false;
            for c in text.chars() {
                if c.is_alphabetic() {
                    if upper {
                        for u in c.to_uppercase() {
                            out.push(u);
                        }
                    } else {
                        for l in c.to_lowercase() {
                            out.push(l);
                        }
                    }
                    upper = !upper;
                } else {
                    out.push(c);
                }
            }
            out
        }
        CaseKind::Swap => {
            let mut out = String::with_capacity(text.len());
            for c in text.chars() {
                if c.is_uppercase() {
                    for l in c.to_lowercase() {
                        out.push(l);
                    }
                } else if c.is_lowercase() {
                    for u in c.to_uppercase() {
                        out.push(u);
                    }
                } else {
                    out.push(c);
                }
            }
            out
        }
    }
}

/// True when `text` contains at least one letter and applying `kind` leaves it unchanged.
pub fn is_already_case(text: &str, kind: CaseKind) -> bool {
    text.chars().any(char::is_alphabetic) && change_case(text, kind) == text
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_text_counts_nothing() {
        let s = stats("");
        assert!(s.is_empty());
        assert_eq!(0, s.words);
        assert_eq!(0, s.sentences);
        assert_eq!(0, s.paragraphs);
        assert_eq!(0, s.lines);
        assert_eq!(0, s.reading_seconds);
    }

    #[test]
    fn emoji_accents_and_flags_are_one_character() {
        assert_eq!(1, graphemes("👍🏽").len());
        assert_eq!(1, graphemes("👨‍👩‍👧").len());
        assert_eq!(2, graphemes("🇫🇷🇧🇪").len());
        assert_eq!(1, graphemes("e\u{0301}").len());
        assert_eq!(1, graphemes("❤️").len());
        assert_eq!(1, graphemes("\r\n").len());
        assert_eq!(5, stats("Été 🎉").characters);
        assert_eq!(4, stats("Été 🎉").characters_no_spaces);
    }

    #[test]
    fn words_sentences_paragraphs_and_times() {
        assert_eq!(
            vec!["aujourd'hui", "Jean-Pierre", "paie", "3,5"],
            words("aujourd'hui Jean-Pierre paie 3,5 €")
        );
        assert_eq!(4, words("aujourd’hui, Jean-Pierre paie 3,5 €").len());
        assert_eq!(2, words("salut - toi").len());
        assert_eq!(2, words("fin.Début").len());
        assert_eq!(0, words("🎉 !!! …").len());

        assert_eq!(3, sentences("Salut ! Ça va ? Il fait 3.5 degrés."));
        assert_eq!(1, sentences("Quoi ?!?"));
        assert_eq!(2, sentences("Bonjour. Sans point à la fin"));
        assert_eq!(2, sentences("Titre\n\nUn paragraphe"));
        assert_eq!(0, sentences("..."));

        let text = "Un\ndeux\n\n  \nTrois\n\n\nQuatre";
        assert_eq!(3, paragraphs(text));
        assert_eq!(8, stats(text).lines);
        assert_eq!(1, paragraphs("seul"));

        let many = vec!["mot"; 230].join(" ");
        let s = stats(&many);
        assert_eq!(60, s.reading_seconds);
        assert_eq!(92, s.speaking_seconds);
        assert_eq!(1, stats("un").reading_seconds);
        assert_eq!("0 s", duration(0));
        assert_eq!("45 s", duration(45));
        assert_eq!("1 min 30 s", duration(90));
        assert_eq!("2 min", duration(120));
        assert_eq!("1 h 05", duration(3_900));
    }

    #[test]
    fn top_words_limits_sms_and_french_numbers() {
        let s = stats(
            "Le chat et le chien. Le chat dort, le chien joue avec le chat. Pour les chats !",
        );
        assert_eq!(
            vec![
                WordCount {
                    word: "chat".to_string(),
                    count: 3
                },
                WordCount {
                    word: "chien".to_string(),
                    count: 2
                }
            ],
            s.top_words
        );
        assert_eq!("chien", stats("un chien").longest_word);

        let f = fits(&"a".repeat(120));
        let bio = f.iter().find(|x| x.limit.label == "Bio Instagram").unwrap();
        assert_eq!(30, bio.left());
        assert!(!bio.over());
        let title = f.iter().find(|x| x.limit.label == "Titre YouTube").unwrap();
        assert!(title.over());
        assert_eq!(-20, title.left());
        assert!((title.fraction() - 1.2).abs() < 0.001);

        assert_eq!(
            SmsFit {
                parts: 0,
                unicode: false,
                units: 0,
                per_part: 160
            },
            sms("")
        );
        assert_eq!(1, sms(&"é".repeat(160)).parts);
        assert_eq!(2, sms(&"a".repeat(161)).parts);
        assert_eq!(1, sms(&"€".repeat(80)).parts);
        assert_eq!(2, sms(&"€".repeat(81)).parts);
        let emoji = sms("Salut 🎉");
        assert!(emoji.unicode);
        assert_eq!(1, emoji.parts);
        assert_eq!(62, emoji.left_in_part());
        assert_eq!(3, sms(&format!("ç{}", "a".repeat(140))).parts);

        assert_eq!("1\u{202F}234", format_number(1234));
        assert_eq!("12", format_number(12));
        assert_eq!("1 mot", plural(1, "mot", None));
        assert_eq!("1\u{202F}200 mots", plural(1200, "mot", None));
        assert_eq!("0 mot", plural(0, "mot", None));
    }

    #[test]
    fn case_changes() {
        let text = "salut LÉA, ça va ? jean-pierre arrive.\nà demain l'ami 🎉";
        assert_eq!(
            "SALUT LÉA, ÇA VA ? JEAN-PIERRE ARRIVE.\nÀ DEMAIN L'AMI 🎉",
            change_case(text, CaseKind::Upper)
        );
        assert_eq!(
            "salut léa, ça va ? jean-pierre arrive.\nà demain l'ami 🎉",
            change_case(text, CaseKind::Lower)
        );
        assert_eq!(
            "Salut léa, ça va ? Jean-pierre arrive.\nÀ demain l'ami 🎉",
            change_case(text, CaseKind::Sentence)
        );
        assert_eq!(
            "Salut Léa, Ça Va ? Jean-Pierre Arrive.\nÀ Demain L'ami 🎉",
            change_case(text, CaseKind::Title)
        );
        assert_eq!("sAlUt LéA", change_case("salut léa", CaseKind::Alternate));
        assert_eq!("SALUT léa", change_case("salut LÉA", CaseKind::Swap));
        assert!(is_already_case("BONJOUR !", CaseKind::Upper));
        assert!(!is_already_case("Bonjour", CaseKind::Upper));
        assert!(!is_already_case("123", CaseKind::Upper));
    }
}
