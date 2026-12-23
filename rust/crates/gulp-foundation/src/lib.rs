//! Shared pure-Rust foundation primitives for Gulp:
//! safe file names, filesystem containment, file kind sniffing, MIME types,
//! URL/platform helpers, French formatting, yt-dlp error & JSON models,
//! home-screen hub search/categories/favorites, and shared errors.

pub mod error;
pub mod errors;
pub mod file_kind;
pub mod fmt;
pub mod fs_safe;
pub mod hub;
pub mod links;
pub mod mime_types;
pub mod safe_names;
pub mod ytdlp_models;

pub use error::GulpError;
pub use file_kind::{FileKind, Sniffed};
pub use hub::{ToolCategory, ToolMeta};
pub use links::Platform;
