//! Shared error types for Gulp's pure-Rust domain crates.

use crate::fmt;

/// Common error variants shared across Gulp domain crates and FFI boundaries.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum GulpError {
    /// Invalid caller argument or malformed user input.
    #[error("{0}")]
    InvalidInput(String),

    /// Failed to parse structured data (JSON, text format, metadata, etc.).
    #[error("{0}")]
    ParseError(String),

    /// Input exceeded a configured safety byte limit.
    #[error("Fichier trop volumineux : {limit_display} au maximum.")]
    FileTooLarge { limit: u64, limit_display: String },

    /// Unsupported file format, media container, or scheme.
    #[error("{0}")]
    UnsupportedFormat(String),

    /// Rejected due to a security invariant (path traversal, non-HTTPS URL, etc.).
    #[error("{0}")]
    SecurityViolation(String),

    /// Filesystem or stream I/O failure.
    #[error("{0}")]
    Io(String),
}

impl GulpError {
    /// Constructs [`GulpError::FileTooLarge`] with the French SI size display matching `FileTooLarge`.
    pub fn file_too_large(limit: u64) -> Self {
        Self::FileTooLarge {
            limit,
            limit_display: fmt::bytes_si(limit as f64),
        }
    }
}

impl From<std::io::Error> for GulpError {
    fn from(err: std::io::Error) -> Self {
        Self::Io(err.to_string())
    }
}
