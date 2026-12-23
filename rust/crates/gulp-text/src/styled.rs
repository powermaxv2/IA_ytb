//! Styled text and 24 Unicode/WhatsApp text styles mirroring `core/styled/{Alphabets,StyledText}.kt`.

use serde::{Deserialize, Serialize};

use crate::text_counter;
use crate::unicode_util::{is_combining_mark, nfc_latin, strip_accents};

/// Longest text styled in the UI.
pub const MAX_LENGTH: usize = 2_000;

/// Sample text shown when the input field is empty.
pub const SAMPLE: &str = "Rendez-vous à 20h";

/// One way of styling text (6 WhatsApp markdown markers + 18 Unicode styles).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum TextStyleKind {
    Bold,
    Italic,
    Strike,
    Mono,
    BoldItalic,
    Quote,
    SerifBold,
    SansBold,
    SerifItalic,
    Script,
    ScriptBold,
    Gothic,
    GothicBold,
    Double,
    Typewriter,
    Bubbles,
    BubblesDark,
    Squares,
    SquaresDark,
    Wide,
    SmallCaps,
    StrikeAll,
    Underline,
    UpsideDown,
}

impl TextStyleKind {
    /// All 24 styles in display order.
    pub const ALL: &'static [Self] = &[
        Self::Bold,
        Self::Italic,
        Self::Strike,
        Self::Mono,
        Self::BoldItalic,
        Self::Quote,
        Self::SerifBold,
        Self::SansBold,
        Self::SerifItalic,
        Self::Script,
        Self::ScriptBold,
        Self::Gothic,
        Self::GothicBold,
        Self::Double,
        Self::Typewriter,
        Self::Bubbles,
        Self::BubblesDark,
        Self::Squares,
        Self::SquaresDark,
        Self::Wide,
        Self::SmallCaps,
        Self::StrikeAll,
        Self::Underline,
        Self::UpsideDown,
    ];

    /// French display label.
    pub fn label(self) -> &'static str {
        match self {
            Self::Bold => "Gras",
            Self::Italic => "Italique",
            Self::Strike => "Barré",
            Self::Mono => "Monospace",
            Self::BoldItalic => "Gras italique",
            Self::Quote => "Citation",
            Self::SerifBold => "Gras partout",
            Self::SansBold => "Gras moderne",
            Self::SerifItalic => "Italique partout",
            Self::Script => "Manuscrit",
            Self::ScriptBold => "Manuscrit gras",
            Self::Gothic => "Gothique",
            Self::GothicBold => "Gothique gras",
            Self::Double => "Contour",
            Self::Typewriter => "Machine à écrire",
            Self::Bubbles => "Bulles",
            Self::BubblesDark => "Bulles noires",
            Self::Squares => "Carrés",
            Self::SquaresDark => "Carrés noirs",
            Self::Wide => "Large",
            Self::SmallCaps => "Petites capitales",
            Self::StrikeAll => "Barré partout",
            Self::Underline => "Souligné",
            Self::UpsideDown => "À l'envers",
        }
    }

    /// True for WhatsApp native markdown markers, false for Unicode look-alike fonts/transforms.
    pub fn is_whatsapp(self) -> bool {
        matches!(
            self,
            Self::Bold | Self::Italic | Self::Strike | Self::Mono | Self::BoldItalic | Self::Quote
        )
    }
}

/// How a variant renders inside WhatsApp.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ShownText {
    pub text: String,
    pub bold: bool,
    pub italic: bool,
    pub strike: bool,
    pub mono: bool,
    pub quote: bool,
}

impl ShownText {
    pub fn plain(text: String) -> Self {
        Self {
            text,
            bold: false,
            italic: false,
            strike: false,
            mono: false,
            quote: false,
        }
    }
}

/// One styled variant ready to copy (`text`) and preview (`shown`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StyledVariant {
    pub kind: TextStyleKind,
    pub text: String,
    pub shown: ShownText,
}

/// The 6 WhatsApp marker styles.
pub fn whatsapp_kinds() -> Vec<TextStyleKind> {
    TextStyleKind::ALL
        .iter()
        .copied()
        .filter(|k| k.is_whatsapp())
        .collect()
}

/// The 18 Unicode font/effect styles.
pub fn font_kinds() -> Vec<TextStyleKind> {
    TextStyleKind::ALL
        .iter()
        .copied()
        .filter(|k| !k.is_whatsapp())
        .collect()
}

/// Computes variants for all requested `kinds`.
pub fn variants(input: &str, kinds: &[TextStyleKind]) -> Vec<StyledVariant> {
    kinds.iter().map(|&k| variant(input, k)).collect()
}

/// Computes one [`StyledVariant`] for `kind`.
pub fn variant(input: &str, kind: TextStyleKind) -> StyledVariant {
    let text = apply(input, kind);
    let shown = match kind {
        TextStyleKind::Bold => ShownText {
            bold: true,
            ..ShownText::plain(input.to_string())
        },
        TextStyleKind::Italic => ShownText {
            italic: true,
            ..ShownText::plain(input.to_string())
        },
        TextStyleKind::Strike => ShownText {
            strike: true,
            ..ShownText::plain(input.to_string())
        },
        TextStyleKind::Mono => ShownText {
            mono: true,
            ..ShownText::plain(input.to_string())
        },
        TextStyleKind::BoldItalic => ShownText {
            bold: true,
            italic: true,
            ..ShownText::plain(input.to_string())
        },
        TextStyleKind::Quote => ShownText {
            quote: true,
            ..ShownText::plain(input.to_string())
        },
        _ => ShownText::plain(text.clone()),
    };
    StyledVariant { kind, text, shown }
}

/// Applies `kind` to `input`.
pub fn apply(input: &str, kind: TextStyleKind) -> String {
    match kind {
        TextStyleKind::Bold => mark_lines(input, "*", "*"),
        TextStyleKind::Italic => mark_lines(input, "_", "_"),
        TextStyleKind::Strike => mark_lines(input, "~", "~"),
        TextStyleKind::Mono => mono(input),
        TextStyleKind::BoldItalic => mark_lines(input, "*_", "_*"),
        TextStyleKind::Quote => kotlin_lines(input)
            .into_iter()
            .map(|l| format!("> {l}"))
            .collect::<Vec<_>>()
            .join("\n"),
        TextStyleKind::SerifBold => map_alphabet(input, |c| {
            block_char(c, Some(0x1D400), Some(0x1D41A), Some(0x1D7CE), &[])
        }),
        TextStyleKind::SansBold => map_alphabet(input, |c| {
            block_char(c, Some(0x1D5D4), Some(0x1D5EE), Some(0x1D7EC), &[])
        }),
        TextStyleKind::SerifItalic => map_alphabet(input, |c| {
            block_char(c, Some(0x1D434), Some(0x1D44E), None, &[('h', 0x210E)])
        }),
        TextStyleKind::Script => map_alphabet(input, |c| {
            block_char(
                c,
                Some(0x1D49C),
                Some(0x1D4B6),
                None,
                &[
                    ('B', 0x212C),
                    ('E', 0x2130),
                    ('F', 0x2131),
                    ('H', 0x210B),
                    ('I', 0x2110),
                    ('L', 0x2112),
                    ('M', 0x2133),
                    ('R', 0x211B),
                    ('e', 0x212F),
                    ('g', 0x210A),
                    ('o', 0x2134),
                ],
            )
        }),
        TextStyleKind::ScriptBold => map_alphabet(input, |c| {
            block_char(c, Some(0x1D4D0), Some(0x1D4EA), None, &[])
        }),
        TextStyleKind::Gothic => map_alphabet(input, |c| {
            block_char(
                c,
                Some(0x1D504),
                Some(0x1D51E),
                None,
                &[
                    ('C', 0x212D),
                    ('H', 0x210C),
                    ('I', 0x2111),
                    ('R', 0x211C),
                    ('Z', 0x2128),
                ],
            )
        }),
        TextStyleKind::GothicBold => map_alphabet(input, |c| {
            block_char(c, Some(0x1D56C), Some(0x1D586), None, &[])
        }),
        TextStyleKind::Double => map_alphabet(input, |c| {
            block_char(
                c,
                Some(0x1D538),
                Some(0x1D552),
                Some(0x1D7D8),
                &[
                    ('C', 0x2102),
                    ('H', 0x210D),
                    ('N', 0x2115),
                    ('P', 0x2119),
                    ('Q', 0x211A),
                    ('R', 0x211D),
                    ('Z', 0x2124),
                ],
            )
        }),
        TextStyleKind::Typewriter => map_alphabet(input, |c| {
            block_char(c, Some(0x1D670), Some(0x1D68A), Some(0x1D7F6), &[])
        }),
        TextStyleKind::Bubbles => map_alphabet(input, bubbles_char),
        TextStyleKind::BubblesDark => map_alphabet(input, bubbles_dark_char),
        TextStyleKind::Squares => map_alphabet(input, |c| square_char(c, 0x1F130)),
        TextStyleKind::SquaresDark => map_alphabet(input, |c| square_char(c, 0x1F170)),
        TextStyleKind::Wide => wide(input),
        TextStyleKind::SmallCaps => map_alphabet(input, small_caps_char),
        TextStyleKind::StrikeAll => combine(input, '\u{0336}'),
        TextStyleKind::Underline => combine(input, '\u{0332}'),
        TextStyleKind::UpsideDown => upside_down(input),
    }
}

/// Splits lines matching Kotlin `String.lines()` (keeps trailing empty line after `\n`,
/// splits on `\r\n`, `\n`, `\r`).
fn kotlin_lines(input: &str) -> Vec<&str> {
    let mut out = Vec::new();
    let bytes = input.as_bytes();
    let mut start = 0;
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'\n' || bytes[i] == b'\r' {
            out.push(&input[start..i]);
            if bytes[i] == b'\r' && i + 1 < bytes.len() && bytes[i + 1] == b'\n' {
                i += 1;
            }
            start = i + 1;
        }
        i += 1;
    }
    out.push(&input[start..]);
    out
}

/// Wraps each non-blank line with `open`..`close`, keeping leading/trailing spaces outside.
pub fn mark_lines(input: &str, open: &str, close: &str) -> String {
    kotlin_lines(input)
        .into_iter()
        .map(|line| {
            let Some(start) = line.find(|c: char| !c.is_whitespace()) else {
                return line.to_string();
            };
            let last_non_ws = line
                .char_indices()
                .rev()
                .find(|&(_, c)| !c.is_whitespace())
                .map(|(idx, c)| idx + c.len_utf8())
                .unwrap_or(start);
            format!(
                "{}{open}{}{close}{}",
                &line[..start],
                &line[start..last_non_ws],
                &line[last_non_ws..]
            )
        })
        .collect::<Vec<_>>()
        .join("\n")
}

fn mono(input: &str) -> String {
    if input.trim().is_empty() {
        return input.to_string();
    }
    if input.contains("```") {
        mark_lines(input, "```", "```")
    } else {
        format!("```{input}```")
    }
}

fn block_char(
    c: char,
    upper: Option<u32>,
    lower: Option<u32>,
    digits: Option<u32>,
    holes: &[(char, u32)],
) -> Option<char> {
    if let Some(&(_, cp)) = holes.iter().find(|&&(k, _)| k == c) {
        return char::from_u32(cp);
    }
    match c {
        'A'..='Z' => upper.and_then(|u| char::from_u32(u + (c as u32 - 'A' as u32))),
        'a'..='z' => lower.and_then(|l| char::from_u32(l + (c as u32 - 'a' as u32))),
        '0'..='9' => digits.and_then(|d| char::from_u32(d + (c as u32 - '0' as u32))),
        _ => None,
    }
}

fn bubbles_char(c: char) -> Option<char> {
    match c {
        'A'..='Z' => char::from_u32(0x24B6 + (c as u32 - 'A' as u32)),
        'a'..='z' => char::from_u32(0x24D0 + (c as u32 - 'a' as u32)),
        '0' => char::from_u32(0x24EA),
        '1'..='9' => char::from_u32(0x2460 + (c as u32 - '1' as u32)),
        _ => None,
    }
}

fn bubbles_dark_char(c: char) -> Option<char> {
    match c {
        'A'..='Z' => char::from_u32(0x1F150 + (c as u32 - 'A' as u32)),
        'a'..='z' => char::from_u32(0x1F150 + (c as u32 - 'a' as u32)),
        '0' => char::from_u32(0x24FF),
        '1'..='9' => char::from_u32(0x2776 + (c as u32 - '1' as u32)),
        _ => None,
    }
}

fn square_char(c: char, base: u32) -> Option<char> {
    match c {
        'A'..='Z' => char::from_u32(base + (c as u32 - 'A' as u32)),
        'a'..='z' => char::from_u32(base + (c as u32 - 'a' as u32)),
        _ => None,
    }
}

fn small_caps_char(c: char) -> Option<char> {
    const TABLE: [char; 26] = [
        'ᴀ', 'ʙ', 'ᴄ', 'ᴅ', 'ᴇ', 'ꜰ', 'ɢ', 'ʜ', 'ɪ', 'ᴊ', 'ᴋ', 'ʟ', 'ᴍ', 'ɴ', 'ᴏ', 'ᴘ', 'ǫ', 'ʀ',
        'ꜱ', 'ᴛ', 'ᴜ', 'ᴠ', 'ᴡ', 'x', 'ʏ', 'ᴢ',
    ];
    if c.is_ascii_lowercase() {
        Some(TABLE[(c as u8 - b'a') as usize])
    } else {
        None
    }
}

fn map_alphabet<F: Fn(char) -> Option<char>>(input: &str, f: F) -> String {
    let text = nfc_latin(input);
    text.chars().map(|c| f(c).unwrap_or(c)).collect()
}

fn wide(input: &str) -> String {
    let text = nfc_latin(input);
    text.chars()
        .map(|c| match c {
            ' ' => '\u{3000}',
            '!'..='~' => char::from_u32(c as u32 + 0xFEE0).unwrap_or(c),
            other => other,
        })
        .collect()
}

fn combine(input: &str, mark: char) -> String {
    let text = nfc_latin(input);
    let mut out = String::with_capacity(text.len() * 2);
    for c in text.chars() {
        out.push(c);
        if !c.is_whitespace() && !is_combining_mark(c) {
            out.push(mark);
        }
    }
    out
}

fn flipped_char(c: char) -> Option<char> {
    const LOWER: [char; 26] = [
        'ɐ', 'q', 'ɔ', 'p', 'ǝ', 'ɟ', 'ƃ', 'ɥ', 'ᴉ', 'ɾ', 'ʞ', 'l', 'ɯ', 'u', 'o', 'd', 'b', 'ɹ',
        's', 'ʇ', 'n', 'ʌ', 'ʍ', 'x', 'ʎ', 'z',
    ];
    const UPPER: [char; 26] = [
        '∀', 'ꓭ', 'Ɔ', 'ꓷ', 'Ǝ', 'Ⅎ', '⅁', 'H', 'I', 'ſ', 'ꓘ', '˥', 'W', 'N', 'O', 'Ԁ', 'Ό', 'ꓤ',
        'S', 'ꓕ', '∩', 'Λ', 'M', 'X', '⅄', 'Z',
    ];
    const DIGITS: [char; 10] = ['0', 'Ɩ', 'ᄅ', 'Ɛ', 'ㄣ', 'ϛ', '9', 'ㄥ', '8', '6'];
    match c {
        'a'..='z' => Some(LOWER[(c as u8 - b'a') as usize]),
        'A'..='Z' => Some(UPPER[(c as u8 - b'A') as usize]),
        '0'..='9' => Some(DIGITS[(c as u8 - b'0') as usize]),
        '.' => Some('˙'),
        ',' => Some('\''),
        '\'' => Some(','),
        '"' => Some('„'),
        '?' => Some('¿'),
        '!' => Some('¡'),
        '(' => Some(')'),
        ')' => Some('('),
        '[' => Some(']'),
        ']' => Some('['),
        '{' => Some('}'),
        '}' => Some('{'),
        '<' => Some('>'),
        '>' => Some('<'),
        '&' => Some('⅋'),
        '_' => Some('‾'),
        _ => None,
    }
}

fn upside_down(input: &str) -> String {
    kotlin_lines(input)
        .into_iter()
        .rev()
        .map(|line| {
            let plain = strip_accents(line);
            text_counter::graphemes(&plain)
                .into_iter()
                .rev()
                .map(|g| {
                    let mut chars = g.chars();
                    match (chars.next(), chars.next()) {
                        (Some(ch), None) => flipped_char(ch).map(|f| f.to_string()).unwrap_or(g),
                        _ => g,
                    }
                })
                .collect::<String>()
        })
        .collect::<Vec<_>>()
        .join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    #[test]
    fn whatsapp_markers() {
        assert_eq!("*Salut*", apply("Salut", TextStyleKind::Bold));
        assert_eq!("_Salut_", apply("Salut", TextStyleKind::Italic));
        assert_eq!("~Salut~", apply("Salut", TextStyleKind::Strike));
        assert_eq!("```Salut```", apply("Salut", TextStyleKind::Mono));
        assert_eq!("*_Salut_*", apply("Salut", TextStyleKind::BoldItalic));
        assert_eq!("> Salut", apply("Salut", TextStyleKind::Quote));
    }

    #[test]
    fn markers_hug_words_and_each_line_is_marked() {
        assert_eq!(
            "  *Salut toi*  ",
            apply("  Salut toi  ", TextStyleKind::Bold)
        );
        assert_eq!(
            "*Ligne 1*\n\n*Ligne 2*",
            apply("Ligne 1\n\nLigne 2", TextStyleKind::Bold)
        );
        assert_eq!("> a\n> b", apply("a\nb", TextStyleKind::Quote));
    }

    #[test]
    fn mono_and_blank_text() {
        assert_eq!("```a\nb```", apply("a\nb", TextStyleKind::Mono));
        assert_eq!("```x ``` y```", apply("x ``` y", TextStyleKind::Mono));
        for &kind in TextStyleKind::ALL {
            if kind != TextStyleKind::Quote {
                assert_eq!("", apply("", kind), "{kind:?}");
            }
        }
        assert_eq!("   ", apply("   ", TextStyleKind::Bold));
    }

    #[test]
    fn math_alphabets_and_unicode_holes() {
        assert_eq!("𝐆𝐮𝐥𝐩 𝟐𝟎", apply("Gulp 20", TextStyleKind::SerifBold));
        assert_eq!("𝗚𝘂𝗹𝗽", apply("Gulp", TextStyleKind::SansBold));
        assert_eq!("𝙶𝚞𝚕𝚙 𝟷", apply("Gulp 1", TextStyleKind::Typewriter));
        assert_eq!("𝔾𝕦𝕝𝕡 𝟘", apply("Gulp 0", TextStyleKind::Double));
        assert_eq!("𝕲𝖚𝖑𝖕", apply("Gulp", TextStyleKind::GothicBold));
        assert_eq!("𝓖𝓾𝓵𝓹", apply("Gulp", TextStyleKind::ScriptBold));

        assert_eq!("ℎ", apply("h", TextStyleKind::SerifItalic));
        assert_eq!("ℋℯ𝓁𝓁ℴ", apply("Hello", TextStyleKind::Script));
        assert_eq!("ℭℌℑℜℨ", apply("CHIRZ", TextStyleKind::Gothic));
        assert_eq!("ℂℍℕℙℚℝℤ", apply("CHNPQRZ", TextStyleKind::Double));
    }

    #[test]
    fn bubbles_squares_wide_small_caps() {
        assert_eq!("Ⓖⓤⓛⓟ ⓪①⑨", apply("Gulp 019", TextStyleKind::Bubbles));
        assert_eq!("🅖🅤🅛🅟 ⓿❶", apply("Gulp 01", TextStyleKind::BubblesDark));
        assert_eq!("🄶🅄🄻🄿", apply("Gulp", TextStyleKind::Squares));
        assert_eq!("🅶🆄🅻🅿", apply("Gulp", TextStyleKind::SquaresDark));
        assert_eq!("Ｇｕｌｐ！　２０", apply("Gulp! 20", TextStyleKind::Wide));
        assert_eq!("Gᴜʟᴘ ᴇxᴛʀᴀ", apply("Gulp extra", TextStyleKind::SmallCaps));
    }

    #[test]
    fn accents_emoji_combining_and_upside_down() {
        assert_eq!("𝐒𝐨𝐢𝐫é𝐞", apply("Soirée", TextStyleKind::SerifBold));
        assert_eq!(
            "Ⓒ'ⓔⓢⓣ ⓛ'éⓣéⓢ",
            apply("C'est l'étés", TextStyleKind::Bubbles)
        );
        assert_eq!("é", apply("e\u{0301}", TextStyleKind::Gothic));
        assert_eq!("ｃａｆé", apply("café", TextStyleKind::Wide));
        assert_eq!(
            "𝐎𝐊 🎉 привет",
            apply("OK 🎉 привет", TextStyleKind::SerifBold)
        );
        assert_eq!(
            "a\u{0336}b\u{0336} c\u{0336}",
            apply("ab c", TextStyleKind::StrikeAll)
        );
        assert_eq!("a\u{0332}", apply("a", TextStyleKind::Underline));
        assert_eq!("é\u{0336}", apply("e\u{0301}", TextStyleKind::StrikeAll));
        assert_eq!("¡dln⅁", apply("Gulp!", TextStyleKind::UpsideDown));
        assert_eq!("ǝɯɯoɔ", apply("comme", TextStyleKind::UpsideDown));
        assert_eq!("q\n🎉 ɐ", apply("a 🎉\nb", TextStyleKind::UpsideDown));
        assert_eq!("ǝʇǝ", apply("été", TextStyleKind::UpsideDown));
    }

    #[test]
    fn variants_and_style_catalog() {
        let bold = variant("Salut", TextStyleKind::Bold);
        assert_eq!("*Salut*", bold.text);
        assert!(bold.shown.bold);
        assert_eq!("Salut", bold.shown.text);

        let gothic = variant("Salut", TextStyleKind::Gothic);
        assert_eq!(gothic.text, gothic.shown.text);
        assert!(!gothic.shown.bold);

        assert_eq!(6, whatsapp_kinds().len());
        assert_eq!(18, font_kinds().len());
        let labels: HashSet<_> = TextStyleKind::ALL.iter().map(|k| k.label()).collect();
        assert_eq!(TextStyleKind::ALL.len(), labels.len());
    }
}
