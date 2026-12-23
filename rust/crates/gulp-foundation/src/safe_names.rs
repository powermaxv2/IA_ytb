//! Untrusted file name sanitization mirroring `core/files/SafeNames.kt`.
//!
//! Every external name (shared file, picked document, ZIP entry) goes through [`sanitize`]
//! before becoming a single path segment on disk.

/// Longest name written (extension included), in Unicode scalar values.
pub const MAX_LENGTH: usize = 120;

/// Default fallback name when sanitization leaves nothing usable.
pub const DEFAULT_FALLBACK: &str = "fichier";

/// Longest extension preserved when shortening a name.
const MAX_EXTENSION: usize = 10;

/// Returns `true` for path separators, filesystem-reserved characters, ASCII controls,
/// and Unicode bidirectional override/isolate controls (which can spoof extensions).
fn is_forbidden(c: char) -> bool {
    matches!(
        c,
        '\\' | '/'
            | ':'
            | '*'
            | '?'
            | '"'
            | '<'
            | '>'
            | '|'
            | '\u{0000}'..='\u{001F}'
            | '\u{007F}'
            | '\u{200E}'
            | '\u{200F}'
            | '\u{202A}'..='\u{202E}'
            | '\u{2066}'..='\u{2069}'
    )
}

/// Produces a safe single path segment from `name`.
///
/// - Forbidden, control, and bidi control characters become `_`.
/// - Leading dots are stripped (no hidden files, no `..`).
/// - Surrounding whitespace and trailing dots/spaces are trimmed.
/// - Length is capped to [`MAX_LENGTH`] characters while preserving its extension.
/// - Empty result returns `fallback`.
pub fn sanitize(name: &str, fallback: &str) -> String {
    let replaced: String = name
        .chars()
        .map(|c| if is_forbidden(c) { '_' } else { c })
        .collect();
    let cleaned = replaced
        .trim()
        .trim_start_matches('.')
        .trim_end_matches(['.', ' '])
        .trim();
    if cleaned.is_empty() {
        return fallback.to_string();
    }
    shorten(cleaned)
}

/// Convenience wrapper for [`sanitize`] with [`DEFAULT_FALLBACK`] (`"fichier"`).
pub fn sanitize_default(name: &str) -> String {
    sanitize(name, DEFAULT_FALLBACK)
}

/// Lowercase extension without the dot (`"photo.JPG"` -> `"jpg"`), or `""` when none exists
/// (`".bashrc"`, `"README"`, `"trailing."` all return `""`).
pub fn extension_of(name: &str) -> String {
    match name.rfind('.') {
        Some(dot) if dot > 0 && dot < name.len() - 1 => name[dot + 1..].to_ascii_lowercase(),
        _ => String::new(),
    }
}

/// File name without its last extension (`"photo.jpg"` -> `"photo"`, `"archive.tar.gz"` -> `"archive.tar"`).
pub fn base_of(name: &str) -> &str {
    match name.rfind('.') {
        Some(dot) if dot > 0 => &name[..dot],
        _ => name,
    }
}

/// Replaces `base`'s extension with `ext` (`"png"` or `".png"`), sanitizing both parts and
/// preserving the new extension even when the base is truncated to [`MAX_LENGTH`].
pub fn with_extension(base: &str, ext: &str) -> String {
    let clean_ext: String = ext
        .trim()
        .trim_start_matches('.')
        .to_ascii_lowercase()
        .chars()
        .filter(|c| c.is_ascii_lowercase() || c.is_ascii_digit())
        .take(MAX_EXTENSION)
        .collect();
    let first_pass = sanitize(base, DEFAULT_FALLBACK);
    let stem = sanitize(base_of(&first_pass), DEFAULT_FALLBACK);
    if clean_ext.is_empty() {
        return stem;
    }
    let room = MAX_LENGTH - clean_ext.len() - 1;
    let truncated: String = stem.chars().take(room).collect();
    let trimmed = truncated.trim_end_matches(['.', ' ']);
    let final_stem = if trimmed.is_empty() {
        DEFAULT_FALLBACK
    } else {
        trimmed
    };
    format!("{final_stem}.{clean_ext}")
}

fn shorten(name: &str) -> String {
    if name.chars().count() <= MAX_LENGTH {
        return name.to_string();
    }
    let ext = extension_of(name);
    let ext_len = ext.chars().count();
    if ext.is_empty() || ext_len > MAX_EXTENSION {
        let cut: String = name.chars().take(MAX_LENGTH).collect();
        return cut.trim_end_matches(['.', ' ']).to_string();
    }
    let room = MAX_LENGTH - ext_len - 1;
    let cut: String = base_of(name).chars().take(room).collect();
    format!("{}.{ext}", cut.trim_end_matches(['.', ' ']))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_ordinary_names() {
        assert_eq!("Vacances 2024.jpg", sanitize_default("Vacances 2024.jpg"));
        assert_eq!("été à Paris.mp4", sanitize_default("été à Paris.mp4"));
    }

    #[test]
    fn replaces_separators_and_reserved_characters() {
        assert_eq!(
            "a_b_c_d_e_f_g_h_i_.txt",
            sanitize_default("a/b\\c:d*e?f\"g<h>i|.txt")
        );
        assert_eq!("tab_nul_.txt", sanitize_default("tab\tnul\u{0000}.txt"));
    }

    #[test]
    fn neutralises_bidi_controls() {
        assert_eq!(
            "facture_fdp.exe",
            sanitize_default("facture\u{202E}fdp.exe")
        );
        let all = "a\u{200E}b\u{200F}c\u{202A}d\u{202B}e\u{202C}f\u{202D}g\u{202E}h\u{2066}i\u{2067}j\u{2068}k\u{2069}l.txt";
        assert_eq!("a_b_c_d_e_f_g_h_i_j_k_l.txt", sanitize_default(all));
        assert_eq!("rapport_.pdf", with_extension("rapport\u{2067}.doc", "pdf"));
    }

    #[test]
    fn never_leaves_traversal_or_hidden_names() {
        let traversal = sanitize_default("../../data/data/x/shared_prefs/prefs.xml");
        assert!(!traversal.contains('/'));
        assert!(!traversal.starts_with('.'));
        assert_eq!("fichier", sanitize_default(".."));
        assert_eq!("fichier", sanitize_default("."));
        assert_eq!("bashrc", sanitize_default(".bashrc"));
        assert_eq!("fichier", sanitize_default("   "));
        assert_eq!("doc", sanitize("", "doc"));
        assert_eq!("name", sanitize_default("name. . "));
    }

    #[test]
    fn caps_length_keeping_the_extension() {
        let long = format!("{}.jpeg", "x".repeat(300));
        let safe = sanitize_default(&long);
        assert_eq!(MAX_LENGTH, safe.chars().count());
        assert!(safe.ends_with(".jpeg"));

        let no_ext = sanitize_default(&"y".repeat(200));
        assert_eq!(MAX_LENGTH, no_ext.chars().count());
    }

    #[test]
    fn extensions_and_base() {
        assert_eq!("jpg", extension_of("photo.JPG"));
        assert_eq!("gz", extension_of("a.tar.gz"));
        assert_eq!("", extension_of(".bashrc"));
        assert_eq!("", extension_of("README"));
        assert_eq!("", extension_of("trailing."));
        assert_eq!("photo", base_of("photo.jpg"));
        assert_eq!(".bashrc", base_of(".bashrc"));
    }

    #[test]
    fn with_extension_replaces_the_old_one() {
        assert_eq!("Vacances.jpg", with_extension("Vacances.HEIC", "jpg"));
        assert_eq!("son.mp3", with_extension("son", ".MP3"));
        assert_eq!("a_b.png", with_extension("a/b.webp", "png"));
        assert_eq!("fichier.pdf", with_extension("..", "pdf"));
        assert_eq!("notes", with_extension("notes.txt", ""));
        assert_eq!("x.sh", with_extension("x", "../.sh"));

        let long = with_extension(&"z".repeat(500), "webp");
        assert_eq!(MAX_LENGTH, long.chars().count());
        assert!(long.ends_with(".webp"));
    }
}
