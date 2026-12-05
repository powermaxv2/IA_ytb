//! UniFFI foreign-language bridge for the Gulp Rust core (`libgulp_core.so`).
//!
//! Exposes clean, 32/64-bit-safe (`u32`/`u64`/`i32`/`i64`, no `usize`) entry points across
//! all 7 Gulp domain crates for Kotlin/Android consumption via UniFFI `0.33.0`.

use gulp_foundation::GulpError;
use gulp_imaging::meta_strip::NotStrippable;
use gulp_security::VaultError;
use gulp_text::csv_json::DocumentError;
use gulp_text::document_text::DocumentTextError;

pub mod chat;
pub mod foundation;
pub mod handy;
pub mod imaging;
pub mod media;
pub mod security;
pub mod text;

uniffi::setup_scaffolding!();

/// Unified error type returned across the UniFFI boundary.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    /// Vault code or key did not match (or sealed blob authentication failed).
    #[error("{message}")]
    WrongCode { message: String },
    /// Malformed, truncated, or tampered binary container/stream.
    #[error("{message}")]
    Corrupt { message: String },
    /// Image format is not a supported strippable JPEG/PNG/WebP container.
    #[error("{message}")]
    NotStrippable { message: String },
    /// Input exceeded a configured safety byte limit.
    #[error("{message}")]
    FileTooLarge { message: String },
    /// Invalid caller argument or malformed user input.
    #[error("{message}")]
    InvalidInput { message: String },
    /// Failed to parse structured data (JSON, CSV, metadata, etc.).
    #[error("{message}")]
    ParseError { message: String },
    /// Unsupported file format, media container, or scheme.
    #[error("{message}")]
    UnsupportedFormat { message: String },
    /// Rejected due to a security invariant (path traversal, non-HTTPS URL, etc.).
    #[error("{message}")]
    SecurityViolation { message: String },
    /// Filesystem or stream I/O failure.
    #[error("{message}")]
    Io { message: String },
}

impl From<GulpError> for FfiError {
    fn from(err: GulpError) -> Self {
        match err {
            GulpError::InvalidInput(message) => Self::InvalidInput { message },
            GulpError::ParseError(message) => Self::ParseError { message },
            GulpError::FileTooLarge { .. } => Self::FileTooLarge {
                message: err.to_string(),
            },
            GulpError::UnsupportedFormat(message) => Self::UnsupportedFormat { message },
            GulpError::SecurityViolation(message) => Self::SecurityViolation { message },
            GulpError::Io(message) => Self::Io { message },
        }
    }
}

impl From<VaultError> for FfiError {
    fn from(err: VaultError) -> Self {
        match err {
            VaultError::WrongCode => Self::WrongCode {
                message: "wrong code".to_string(),
            },
            VaultError::Corrupt(message) => Self::Corrupt { message },
            VaultError::InvalidInput(message) | VaultError::AlreadyExists(message) => {
                Self::InvalidInput { message }
            }
            VaultError::Io(message) => Self::Io { message },
        }
    }
}

impl From<DocumentError> for FfiError {
    fn from(err: DocumentError) -> Self {
        Self::ParseError { message: err.0 }
    }
}

impl From<DocumentTextError> for FfiError {
    fn from(err: DocumentTextError) -> Self {
        Self::ParseError { message: err.0 }
    }
}

impl From<NotStrippable> for FfiError {
    fn from(err: NotStrippable) -> Self {
        Self::NotStrippable { message: err.0 }
    }
}

impl From<std::io::Error> for FfiError {
    fn from(err: std::io::Error) -> Self {
        Self::Io {
            message: err.to_string(),
        }
    }
}

/// Returns the Gulp Rust core version string (mirrors `android/VERSION`).
#[uniffi::export]
pub fn gulp_core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn core_version_matches_manifest() {
        assert_eq!(gulp_core_version(), env!("CARGO_PKG_VERSION"));
        assert!(!gulp_core_version().is_empty());
    }

    #[test]
    fn error_conversions_preserve_variants() {
        assert!(matches!(
            FfiError::from(VaultError::WrongCode),
            FfiError::WrongCode { .. }
        ));
        assert!(matches!(
            FfiError::from(VaultError::Corrupt("bad".into())),
            FfiError::Corrupt { .. }
        ));
        assert!(matches!(
            FfiError::from(NotStrippable("nope".into())),
            FfiError::NotStrippable { .. }
        ));
        assert!(matches!(
            FfiError::from(GulpError::file_too_large(1000)),
            FfiError::FileTooLarge { .. }
        ));
    }
}
