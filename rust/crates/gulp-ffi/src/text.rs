//! UniFFI bindings for `gulp-text`: styled text, text counter, Markdown, CSV/JSON, and documents.

use std::path::Path;

use gulp_text::{
    csv_json, document_text, markdown,
    styled::{self, TextStyleKind},
    text_counter,
};

use crate::FfiError;

/// One of the 24 Unicode/WhatsApp text style transformations.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiTextStyleKind {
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

impl From<FfiTextStyleKind> for TextStyleKind {
    fn from(k: FfiTextStyleKind) -> Self {
        match k {
            FfiTextStyleKind::Bold => Self::Bold,
            FfiTextStyleKind::Italic => Self::Italic,
            FfiTextStyleKind::Strike => Self::Strike,
            FfiTextStyleKind::Mono => Self::Mono,
            FfiTextStyleKind::BoldItalic => Self::BoldItalic,
            FfiTextStyleKind::Quote => Self::Quote,
            FfiTextStyleKind::SerifBold => Self::SerifBold,
            FfiTextStyleKind::SansBold => Self::SansBold,
            FfiTextStyleKind::SerifItalic => Self::SerifItalic,
            FfiTextStyleKind::Script => Self::Script,
            FfiTextStyleKind::ScriptBold => Self::ScriptBold,
            FfiTextStyleKind::Gothic => Self::Gothic,
            FfiTextStyleKind::GothicBold => Self::GothicBold,
            FfiTextStyleKind::Double => Self::Double,
            FfiTextStyleKind::Typewriter => Self::Typewriter,
            FfiTextStyleKind::Bubbles => Self::Bubbles,
            FfiTextStyleKind::BubblesDark => Self::BubblesDark,
            FfiTextStyleKind::Squares => Self::Squares,
            FfiTextStyleKind::SquaresDark => Self::SquaresDark,
            FfiTextStyleKind::Wide => Self::Wide,
            FfiTextStyleKind::SmallCaps => Self::SmallCaps,
            FfiTextStyleKind::StrikeAll => Self::StrikeAll,
            FfiTextStyleKind::Underline => Self::Underline,
            FfiTextStyleKind::UpsideDown => Self::UpsideDown,
        }
    }
}

/// Frequency entry for a repeated word.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiWordCount {
    pub word: String,
    pub count: u32,
}

/// Text statistics summary.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiTextStats {
    pub characters: u32,
    pub characters_no_spaces: u32,
    pub words: u32,
    pub sentences: u32,
    pub paragraphs: u32,
    pub lines: u32,
    pub reading_seconds: u32,
    pub speaking_seconds: u32,
    pub longest_word: String,
    pub top_words: Vec<FfiWordCount>,
}

/// Supported office/ebook container formats for [`document_extract_text`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiDocumentKind {
    Docx,
    Odt,
    Epub,
}

#[uniffi::export]
pub fn styled_apply(input: String, kind: FfiTextStyleKind) -> String {
    styled::apply(&input, kind.into())
}

#[uniffi::export]
pub fn text_counter_stats(text: String) -> FfiTextStats {
    let s = text_counter::stats(&text);
    FfiTextStats {
        characters: s.characters,
        characters_no_spaces: s.characters_no_spaces,
        words: s.words,
        sentences: s.sentences,
        paragraphs: s.paragraphs,
        lines: s.lines,
        reading_seconds: s.reading_seconds,
        speaking_seconds: s.speaking_seconds,
        longest_word: s.longest_word,
        top_words: s
            .top_words
            .into_iter()
            .map(|w| FfiWordCount {
                word: w.word,
                count: w.count,
            })
            .collect(),
    }
}

#[uniffi::export]
pub fn markdown_to_html(md: String, title: String) -> Result<String, FfiError> {
    Ok(markdown::render_markdown_html(&md, &title)?)
}

#[uniffi::export]
pub fn csv_to_json(text: String) -> Result<String, FfiError> {
    Ok(csv_json::csv_to_json(&text)?)
}

#[uniffi::export]
pub fn json_to_csv(text: String) -> Result<String, FfiError> {
    Ok(csv_json::json_to_csv(&text)?)
}

#[uniffi::export]
pub fn format_json_pretty(text: String, indent: u32) -> Option<String> {
    csv_json::format_json_pretty(&text, indent as usize)
}

#[uniffi::export]
pub fn document_extract_text(path: String, kind: FfiDocumentKind) -> Result<String, FfiError> {
    let p = Path::new(&path);
    let out = match kind {
        FfiDocumentKind::Docx => document_text::docx(p)?,
        FfiDocumentKind::Odt => document_text::odt(p)?,
        FfiDocumentKind::Epub => document_text::epub(p)?,
    };
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn text_helpers_work() {
        assert_eq!(
            "*salut*",
            styled_apply("salut".into(), FfiTextStyleKind::Bold)
        );
        let st = text_counter_stats("Bonjour le monde.".into());
        assert_eq!(3, st.words);
        assert_eq!(1, st.sentences);

        let html = markdown_to_html("# Titre\n\nTexte".into(), "Doc".into()).unwrap();
        assert!(html.contains("<h1>Titre</h1>"));

        let json = csv_to_json("a,b\n1,2\n".into()).unwrap();
        assert!(json.contains("\"a\""));
        let csv = json_to_csv(json.clone()).unwrap();
        assert!(csv.contains("a,b"));
        assert!(format_json_pretty("{\"a\":1}".into(), 2).is_some());
    }
}
