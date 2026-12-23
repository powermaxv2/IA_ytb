//! UniFFI bindings for `gulp-foundation`: `safe_names`, `file_kind`, `mime_types`, `links`, `hub`.

use gulp_foundation::{file_kind, hub, links, mime_types, safe_names};

/// High-level file category used by preview, conversion, and media tools.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiFileKind {
    Image,
    Video,
    Audio,
    Pdf,
    Text,
    Code,
    Json,
    Markdown,
    Csv,
    Zip,
    Other,
}

impl From<file_kind::FileKind> for FfiFileKind {
    fn from(k: file_kind::FileKind) -> Self {
        match k {
            file_kind::FileKind::Image => Self::Image,
            file_kind::FileKind::Video => Self::Video,
            file_kind::FileKind::Audio => Self::Audio,
            file_kind::FileKind::Pdf => Self::Pdf,
            file_kind::FileKind::Text => Self::Text,
            file_kind::FileKind::Code => Self::Code,
            file_kind::FileKind::Json => Self::Json,
            file_kind::FileKind::Markdown => Self::Markdown,
            file_kind::FileKind::Csv => Self::Csv,
            file_kind::FileKind::Zip => Self::Zip,
            file_kind::FileKind::Other => Self::Other,
        }
    }
}

/// Result of magic-byte sniffing: detected [`FfiFileKind`] and canonical extension.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSniffed {
    pub kind: FfiFileKind,
    pub ext: String,
}

/// Recognized social/media platform for a URL.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPlatform {
    YouTube,
    Instagram,
    Twitter,
    TikTok,
    Snapchat,
    Facebook,
    BeReal,
    Other,
}

impl From<links::Platform> for FfiPlatform {
    fn from(p: links::Platform) -> Self {
        match p {
            links::Platform::YouTube => Self::YouTube,
            links::Platform::Instagram => Self::Instagram,
            links::Platform::Twitter => Self::Twitter,
            links::Platform::TikTok => Self::TikTok,
            links::Platform::Snapchat => Self::Snapchat,
            links::Platform::Facebook => Self::Facebook,
            links::Platform::BeReal => Self::BeReal,
            links::Platform::Other => Self::Other,
        }
    }
}

#[uniffi::export]
pub fn safe_names_sanitize(name: String, fallback: String) -> String {
    safe_names::sanitize(&name, &fallback)
}

#[uniffi::export]
pub fn safe_names_extension_of(name: String) -> String {
    safe_names::extension_of(&name)
}

#[uniffi::export]
pub fn safe_names_base_of(name: String) -> String {
    safe_names::base_of(&name).to_string()
}

#[uniffi::export]
pub fn safe_names_with_extension(base: String, ext: String) -> String {
    safe_names::with_extension(&base, &ext)
}

#[uniffi::export]
pub fn file_kind_detect(name: String, mime: Option<String>, head: Vec<u8>) -> FfiFileKind {
    file_kind::detect(&name, mime.as_deref(), &head).into()
}

#[uniffi::export]
pub fn file_kind_sniff(head: Vec<u8>) -> Option<FfiSniffed> {
    file_kind::sniff(&head).map(|s| FfiSniffed {
        kind: s.kind.into(),
        ext: s.ext,
    })
}

#[uniffi::export]
pub fn file_kind_looks_like_text(head: Vec<u8>) -> bool {
    file_kind::looks_like_text(&head)
}

#[uniffi::export]
pub fn mime_from_extension(ext: String) -> Option<String> {
    mime_types::from_extension(&ext).map(str::to_string)
}

#[uniffi::export]
pub fn mime_resolve(mime: Option<String>, name: String) -> String {
    mime_types::resolve(mime.as_deref(), &name)
}

#[uniffi::export]
pub fn links_extract(text: Option<String>) -> Option<String> {
    links::extract(text.as_deref())
}

#[uniffi::export]
pub fn links_normalize(input: String) -> Option<String> {
    links::normalize(&input)
}

#[uniffi::export]
pub fn links_platform(url: Option<String>) -> FfiPlatform {
    links::platform(url.as_deref()).into()
}

#[uniffi::export]
pub fn hub_fold_search_text(parts: Vec<String>) -> String {
    let refs: Vec<&str> = parts.iter().map(String::as_str).collect();
    hub::fold_search_text(&refs)
}

#[uniffi::export]
pub fn hub_favorites_decode(text: Option<String>) -> Vec<String> {
    hub::favorites::decode(text.as_deref())
}

#[uniffi::export]
pub fn hub_favorites_encode(ids: Vec<String>) -> String {
    hub::favorites::encode(&ids)
}

#[uniffi::export]
pub fn hub_favorites_toggle(ids: Vec<String>, id: String) -> Vec<String> {
    hub::favorites::toggle(&ids, &id)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn foundation_roundtrips() {
        assert_eq!(
            "photo.jpg",
            safe_names_with_extension("photo.HEIC".into(), "jpg".into())
        );
        assert_eq!("jpg", safe_names_extension_of("IMG.JPG".into()));
        assert_eq!("IMG", safe_names_base_of("IMG.JPG".into()));
        assert_eq!(
            "fallback",
            safe_names_sanitize("..".into(), "fallback".into())
        );

        let png = vec![0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];
        assert_eq!(
            Some(FfiSniffed {
                kind: FfiFileKind::Image,
                ext: "png".into()
            }),
            file_kind_sniff(png.clone())
        );
        assert_eq!(
            FfiFileKind::Image,
            file_kind_detect("a.bin".into(), None, png)
        );
        assert!(file_kind_looks_like_text(b"Bonjour le monde\n".to_vec()));

        assert_eq!(Some("image/jpeg".into()), mime_from_extension("jpg".into()));
        assert_eq!("image/png", mime_resolve(None, "shot.png".into()));

        assert_eq!(
            Some("https://youtu.be/abc".into()),
            links_extract(Some("regarde https://youtu.be/abc !".into()))
        );
        assert_eq!(
            FfiPlatform::YouTube,
            links_platform(Some("https://youtu.be/abc".into()))
        );
        assert_eq!(
            Some("https://youtu.be/abc".into()),
            links_normalize("youtu.be/abc".into())
        );

        assert_eq!(
            "ete a paris",
            hub_fold_search_text(vec!["Été à Paris".into()])
        );
        let favs = hub_favorites_toggle(vec![], "wipe".into());
        assert_eq!(vec!["wipe".to_string()], favs);
        let encoded = hub_favorites_encode(favs.clone());
        assert_eq!(favs, hub_favorites_decode(Some(encoded)));
    }
}
