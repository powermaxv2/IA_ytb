//! MIME type lookup and resolution mirroring `core/files/MimeTypes.kt`.

use crate::safe_names;

/// Generic fallback MIME type.
pub const OCTET_STREAM: &str = "application/octet-stream";

/// Looks up the MIME type for a file extension (without dot, any ASCII case).
pub fn from_extension(ext: &str) -> Option<&'static str> {
    match ext.to_ascii_lowercase().as_str() {
        // Video
        "mp4" | "m4v" => Some("video/mp4"),
        "mkv" => Some("video/x-matroska"),
        "webm" => Some("video/webm"),
        "mov" => Some("video/quicktime"),
        "avi" => Some("video/x-msvideo"),
        "3gp" => Some("video/3gpp"),
        // Audio
        "m4a" => Some("audio/mp4"),
        "mp3" => Some("audio/mpeg"),
        "opus" | "ogg" => Some("audio/ogg"),
        "flac" => Some("audio/flac"),
        "wav" => Some("audio/wav"),
        "aac" => Some("audio/aac"),
        // Images
        "jpg" | "jpeg" => Some("image/jpeg"),
        "png" => Some("image/png"),
        "webp" => Some("image/webp"),
        "heic" => Some("image/heic"),
        "heif" => Some("image/heif"),
        "avif" => Some("image/avif"),
        "gif" => Some("image/gif"),
        "bmp" => Some("image/bmp"),
        "tif" | "tiff" => Some("image/tiff"),
        // Documents
        "pdf" => Some("application/pdf"),
        "html" | "htm" => Some("text/html"),
        "json" => Some("application/json"),
        "csv" => Some("text/csv"),
        "md" | "markdown" => Some("text/markdown"),
        "txt" => Some("text/plain"),
        "zip" => Some("application/zip"),
        _ => None,
    }
}

/// MIME type of a file name inferred from its extension, or `None` when unknown.
pub fn from_name(name: &str) -> Option<&'static str> {
    let ext = safe_names::extension_of(name);
    if ext.is_empty() {
        None
    } else {
        from_extension(&ext)
    }
}

/// Resolves a usable MIME type: prefers `mime` unless missing or `application/octet-stream`
/// (or lacking `/`), then falls back to `name`'s extension, then [`OCTET_STREAM`].
pub fn resolve(mime: Option<&str>, name: &str) -> String {
    if let Some(given) = mime {
        let cleaned = given
            .trim()
            .to_ascii_lowercase()
            .split(';')
            .next()
            .unwrap_or("")
            .trim()
            .to_string();
        if !cleaned.is_empty() && cleaned != OCTET_STREAM && cleaned.contains('/') {
            return cleaned;
        }
    }
    from_name(name).unwrap_or(OCTET_STREAM).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn documents_and_media_have_types() {
        assert_eq!(Some("application/pdf"), from_name("a.PDF"));
        assert_eq!(Some("text/markdown"), from_name("notes.md"));
        assert_eq!(Some("text/csv"), from_name("t.csv"));
        assert_eq!(Some("application/json"), from_name("d.json"));
        assert_eq!(Some("text/html"), from_name("page.html"));
        assert_eq!(Some("text/plain"), from_name("a.txt"));
        assert_eq!(Some("image/gif"), from_name("a.gif"));
        assert_eq!(Some("image/bmp"), from_name("a.bmp"));
        assert_eq!(Some("image/tiff"), from_name("a.tiff"));
        assert_eq!(Some("video/x-msvideo"), from_name("a.avi"));
        assert_eq!(Some("application/zip"), from_name("a.zip"));
        assert_eq!(None, from_name("a.unknownext"));
    }

    #[test]
    fn resolve_prefers_a_precise_given_type() {
        assert_eq!("image/png", resolve(Some("image/png"), "x.jpg"));
        assert_eq!(
            "text/plain",
            resolve(Some("text/plain; charset=utf-8"), "x")
        );
        assert_eq!(
            "image/jpeg",
            resolve(Some("application/octet-stream"), "x.jpg")
        );
        assert_eq!("image/jpeg", resolve(None, "x.jpeg"));
        assert_eq!(OCTET_STREAM, resolve(Some(""), "x"));
    }
}
