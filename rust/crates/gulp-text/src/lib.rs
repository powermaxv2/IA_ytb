//! Pure-Rust text, document, Markdown, CSV/JSON, syntax highlighting, speech prep,
//! and batch file rename engines for Gulp.

mod unicode_util;

pub mod csv_json;
pub mod document_text;
pub mod highlighter;
pub mod markdown;
pub mod preview_text;
pub mod quick_replies;
pub mod rename_rule;
pub mod speech_text;
pub mod styled;
pub mod text_counter;
