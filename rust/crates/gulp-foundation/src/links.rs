//! URL extraction, HTTPS normalization, and platform detection mirroring `core/Links.kt`.

use std::sync::OnceLock;

use regex::Regex;
use serde::{Deserialize, Serialize};
use url::Url;

/// Video / social platforms recognized by Gulp.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum Platform {
    YouTube,
    Instagram,
    Twitter,
    TikTok,
    Snapchat,
    Facebook,
    BeReal,
    Other,
}

impl Platform {
    /// Display label in French matching `Platform.label`.
    pub fn label(self) -> &'static str {
        match self {
            Self::YouTube => "YouTube",
            Self::Instagram => "Instagram",
            Self::Twitter => "X",
            Self::TikTok => "TikTok",
            Self::Snapchat => "Snapchat",
            Self::Facebook => "Facebook",
            Self::BeReal => "BeReal",
            Self::Other => "Lien",
        }
    }
}

fn url_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)https?://[^\s<>"']+"#).expect("valid url regex"))
}

fn bare_link_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?i)^(www\.|m\.|mobile\.|music\.|vm\.|vt\.|web\.)?(youtube\.com|youtu\.be|instagram\.com|x\.com|twitter\.com|tiktok\.com|snapchat\.com|facebook\.com|fb\.watch|bereal\.com|bere\.al)/\S+$",
        )
        .expect("valid bare link regex")
    })
}

/// First `http(s)://` link found inside shared or pasted `text`, with trailing punctuation stripped.
pub fn extract(text: Option<&str>) -> Option<String> {
    let m = url_regex().find(text?)?;
    let trimmed = m
        .as_str()
        .trim_end_matches(['.', ',', ')', ']', '!', '?', ';', '»']);
    Some(trimmed.to_string())
}

/// Returns a clean `https://` URL extracted from `input`, or `None` if no usable web link is present.
pub fn normalize(input: &str) -> Option<String> {
    let trimmed = input.trim();
    let raw = match extract(Some(trimmed)) {
        Some(found) => found,
        None if bare_link_regex().is_match(trimmed) => format!("https://{trimmed}"),
        None => return None,
    };
    let parsed = Url::parse(&raw).ok()?;
    let scheme = parsed.scheme();
    if scheme != "https" && scheme != "http" {
        return None;
    }
    if parsed.host_str().map(str::is_empty).unwrap_or(true) {
        return None;
    }
    if scheme == "http" {
        Some(format!("https{}", &raw[4..]))
    } else {
        Some(raw)
    }
}

/// Identifies the [`Platform`] of `url`, returning [`Platform::Other`] for unknown or invalid URLs.
pub fn platform(url: Option<&str>) -> Platform {
    let Some(raw) = url else {
        return Platform::Other;
    };
    let Ok(parsed) = Url::parse(raw) else {
        return Platform::Other;
    };
    let Some(host) = parsed.host_str() else {
        return Platform::Other;
    };
    let host = host.to_ascii_lowercase();
    let is_host = |domain: &str| host == domain || host.ends_with(&format!(".{domain}"));
    if host == "youtu.be" || is_host("youtube.com") {
        Platform::YouTube
    } else if host == "instagr.am" || is_host("instagram.com") {
        Platform::Instagram
    } else if is_host("x.com") || is_host("twitter.com") {
        Platform::Twitter
    } else if is_host("tiktok.com") {
        Platform::TikTok
    } else if is_host("snapchat.com") {
        Platform::Snapchat
    } else if host == "fb.watch" || is_host("facebook.com") {
        Platform::Facebook
    } else if host == "bere.al" || is_host("bereal.com") {
        Platform::BeReal
    } else {
        Platform::Other
    }
}

/// Normalizes `text` and returns the detected [`Platform`].
pub fn platform_of_text(text: &str) -> Platform {
    let normalized = normalize(text);
    platform(normalized.as_deref())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_and_trims_trailing_punctuation() {
        assert_eq!(
            Some("https://youtu.be/dQw4w9WgXcQ".to_string()),
            extract(Some("Regarde ça : https://youtu.be/dQw4w9WgXcQ!"))
        );
        assert_eq!(
            Some("https://example.com/a".to_string()),
            extract(Some("(https://example.com/a)."))
        );
        assert_eq!(None, extract(Some("pas de lien ici")));
        assert_eq!(None, extract(None));
    }

    #[test]
    fn normalizes_http_bare_domains_and_rejects_bad_schemes() {
        assert_eq!(
            Some("https://youtube.com/watch?v=abc".to_string()),
            normalize("http://youtube.com/watch?v=abc")
        );
        assert_eq!(
            Some("https://youtu.be/abc123".to_string()),
            normalize("  youtu.be/abc123  ")
        );
        assert_eq!(
            Some("https://m.tiktok.com/@u/video/1".to_string()),
            normalize("m.tiktok.com/@u/video/1")
        );
        assert_eq!(None, normalize("file:///etc/passwd"));
        assert_eq!(None, normalize("javascript:alert(1)"));
        assert_eq!(None, normalize("hello world"));
    }

    #[test]
    fn detects_all_platforms() {
        assert_eq!(
            Platform::YouTube,
            platform(Some("https://music.youtube.com/watch?v=1"))
        );
        assert_eq!(Platform::YouTube, platform(Some("https://youtu.be/1")));
        assert_eq!(
            Platform::Instagram,
            platform(Some("https://instagr.am/p/abc"))
        );
        assert_eq!(
            Platform::Instagram,
            platform(Some("https://www.instagram.com/reel/abc"))
        );
        assert_eq!(
            Platform::Twitter,
            platform(Some("https://x.com/u/status/1"))
        );
        assert_eq!(
            Platform::Twitter,
            platform(Some("https://mobile.twitter.com/u/status/1"))
        );
        assert_eq!(
            Platform::TikTok,
            platform(Some("https://vm.tiktok.com/ZM123"))
        );
        assert_eq!(
            Platform::Snapchat,
            platform(Some("https://story.snapchat.com/s/abc"))
        );
        assert_eq!(Platform::Facebook, platform(Some("https://fb.watch/xyz")));
        assert_eq!(
            Platform::Facebook,
            platform(Some("https://www.facebook.com/watch/?v=1"))
        );
        assert_eq!(Platform::BeReal, platform(Some("https://bere.al/abc")));
        assert_eq!(Platform::Other, platform(Some("https://vimeo.com/123")));
        assert_eq!(Platform::Other, platform(Some("https://notyoutube.com/x")));
        assert_eq!(
            Platform::YouTube,
            platform_of_text("Regarde https://youtu.be/xyz »")
        );
        assert_eq!("X", Platform::Twitter.label());
        assert_eq!("Lien", Platform::Other.label());
    }
}
