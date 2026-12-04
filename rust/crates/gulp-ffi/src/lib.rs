//! UniFFI foreign-language bridge for the Gulp Rust core (`libgulp_core.so`).

uniffi::setup_scaffolding!();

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
}
