//! WhatsApp status folder paths, filtering, lifetime calculations, naming, and labels
//! mirroring `core/status/StatusFacts.kt`.

use chrono::{DateTime, Datelike, FixedOffset, Timelike};
use serde::{Deserialize, Serialize};

/// Hidden folder name where WhatsApp stores viewed statuses.
pub const STATUSES: &str = ".Statuses";

/// Lifetime of a WhatsApp status in milliseconds (24 hours).
pub const STATUS_LIFETIME_MS: i64 = 24 * 60 * 60 * 1_000;
const HOUR_MS: i64 = 60 * 60 * 1_000;

const PHOTO_EXTENSIONS: &[&str] = &["jpg", "jpeg", "png", "webp", "gif"];
const VIDEO_EXTENSIONS: &[&str] = &["mp4", "3gp", "mkv", "webm", "mov"];

/// Which WhatsApp app's statuses are being read.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum StatusApp {
    WhatsApp,
    Business,
}

impl StatusApp {
    pub const fn title(self) -> &'static str {
        match self {
            Self::WhatsApp => "WhatsApp",
            Self::Business => "WhatsApp Business",
        }
    }

    const fn package_folder(self) -> &'static str {
        match self {
            Self::WhatsApp => "com.whatsapp",
            Self::Business => "com.whatsapp.w4b",
        }
    }

    const fn app_folder(self) -> &'static str {
        match self {
            Self::WhatsApp => "WhatsApp",
            Self::Business => "WhatsApp Business",
        }
    }

    /// Scoped storage path since Android 11 / 2021.
    pub fn media_path(self) -> String {
        format!(
            "Android/media/{}/{}/Media/{STATUSES}",
            self.package_folder(),
            self.app_folder()
        )
    }

    /// Legacy storage path at the root of external storage.
    pub fn legacy_path(self) -> String {
        format!("{}/Media/{STATUSES}", self.app_folder())
    }

    /// Infers the app from a picked SAF document ID or path.
    pub fn of_path(path: &str) -> Self {
        let after_colon = path.split_once(':').map_or(path, |(_, after)| after);
        let p = after_colon.to_ascii_lowercase();
        if p.contains("com.whatsapp.w4b") || p.contains("whatsapp business") {
            Self::Business
        } else {
            Self::WhatsApp
        }
    }
}

/// SAF document ID the system folder picker should open on.
pub fn initial_document_id(app: StatusApp) -> String {
    format!("primary:{}", app.media_path())
}

/// Returns `Some(document_id)` when the picked folder is itself `.Statuses`, else `None`.
pub fn statuses_folder_of(document_id: &str) -> Option<&str> {
    let trimmed = document_id.trim_end_matches('/');
    let after_slash = trimmed.rsplit('/').next().unwrap_or(trimmed);
    let leaf = after_slash.rsplit(':').next().unwrap_or(after_slash);
    (leaf == STATUSES).then_some(document_id)
}

/// Depth below a picked WhatsApp parent folder to search for `.Statuses` (`0` = do not search).
pub fn statuses_search_depth(document_id: &str) -> usize {
    let after_colon = document_id
        .split_once(':')
        .map_or(document_id, |(_, after)| after);
    let path = after_colon.trim_matches('/').to_ascii_lowercase();
    if !path.contains("whatsapp") {
        return 0;
    }
    let last = path.rsplit('/').next().unwrap_or(&path);
    match last {
        "media" => 1,
        "whatsapp" | "whatsapp business" => 2,
        "com.whatsapp" | "com.whatsapp.w4b" => 3,
        _ => 0,
    }
}

/// Kind of a status media file.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum StatusKind {
    Photo,
    Video,
}

/// Classifies a file inside `.Statuses` (skips hidden files like `.nomedia` and non-media).
pub fn status_kind(name: &str, mime: Option<&str>) -> Option<StatusKind> {
    if name.starts_with('.') {
        return None;
    }
    let m = mime.unwrap_or("").to_ascii_lowercase();
    let ext = name
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default();
    if m.starts_with("image/") || PHOTO_EXTENSIONS.contains(&ext.as_str()) {
        Some(StatusKind::Photo)
    } else if m.starts_with("video/") || VIDEO_EXTENSIONS.contains(&ext.as_str()) {
        Some(StatusKind::Video)
    } else {
        None
    }
}

/// Hours remaining before WhatsApp deletes the status (`0..=24`, rounded up).
pub fn hours_left(modified_at_ms: i64, now_ms: i64) -> i32 {
    if modified_at_ms <= 0 {
        return 24;
    }
    let elapsed = (now_ms - modified_at_ms).max(0);
    let left = STATUS_LIFETIME_MS - elapsed;
    if left <= 0 {
        return 0;
    }
    (((left + HOUR_MS - 1) / HOUR_MS) as i32).clamp(1, 24)
}

/// Remaining lifetime fraction (`0.0..=1.0`) for thumbnail countdown rings.
pub fn life_left(modified_at_ms: i64, now_ms: i64) -> f32 {
    if modified_at_ms <= 0 {
        return 1.0;
    }
    let elapsed = (now_ms - modified_at_ms).max(0);
    let left = STATUS_LIFETIME_MS - elapsed;
    ((left as f32) / (STATUS_LIFETIME_MS as f32)).clamp(0.0, 1.0)
}

/// Short countdown label (`"3h"`, `"0h"`).
pub fn left_label(hours: i32) -> String {
    if hours <= 0 {
        "0h".to_string()
    } else {
        format!("{hours}h")
    }
}

/// Names a kept status copy using a UTC offset in seconds (`"Statut 2026-10-11 14h32 a1b2c3.jpg"`).
pub fn kept_name(original: &str, modified_at_ms: i64, utc_offset_secs: i32) -> String {
    let (stem, ext_raw) = match original.rsplit_once('.') {
        Some((s, e)) => (s, e),
        None => (original, ""),
    };
    let ext_lower = ext_raw.to_ascii_lowercase();
    let ext = if ext_lower.is_empty() {
        "jpg"
    } else {
        ext_lower.as_str()
    };
    let code_raw: String = stem
        .chars()
        .filter(|c| c.is_alphanumeric())
        .take(6)
        .flat_map(char::to_lowercase)
        .collect();
    let code = if code_raw.is_empty() {
        "statut"
    } else {
        code_raw.as_str()
    };
    if modified_at_ms <= 0 {
        return format!("Statut {code}.{ext}");
    }
    let offset = FixedOffset::east_opt(utc_offset_secs)
        .unwrap_or_else(|| FixedOffset::east_opt(0).expect("UTC offset"));
    let Some(utc) = DateTime::from_timestamp_millis(modified_at_ms) else {
        return format!("Statut {code}.{ext}");
    };
    let dt = utc.with_timezone(&offset);
    format!(
        "Statut {:04}-{:02}-{:02} {:02}h{:02} {code}.{ext}",
        dt.year(),
        dt.month(),
        dt.day(),
        dt.hour(),
        dt.minute()
    )
}

/// Convenience wrapper for [`kept_name`] in UTC.
pub fn kept_name_utc(original: &str, modified_at_ms: i64) -> String {
    kept_name(original, modified_at_ms, 0)
}

/// Filter chips for the status grid.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum StatusFilter {
    All,
    Photos,
    Videos,
}

impl StatusFilter {
    pub const fn title(self) -> &'static str {
        match self {
            Self::All => "Tout",
            Self::Photos => "Photos",
            Self::Videos => "Vidéos",
        }
    }

    pub const fn accepts(self, kind: StatusKind) -> bool {
        match self {
            Self::All => true,
            Self::Photos => matches!(kind, StatusKind::Photo),
            Self::Videos => matches!(kind, StatusKind::Video),
        }
    }
}

/// `"Aucun statut"`, `"1 statut"`, `"9 statuts"`.
pub fn status_count(n: usize) -> String {
    match n {
        0 => "Aucun statut".to_string(),
        1 => "1 statut".to_string(),
        _ => format!("{n} statuts"),
    }
}

/// `"6 photos · 3 vidéos"`, `"1 photo"`, `"rien pour l'instant"`.
pub fn kinds_line(photos: usize, videos: usize) -> String {
    let mut parts = Vec::new();
    if photos > 0 {
        parts.push(if photos > 1 {
            format!("{photos} photos")
        } else {
            "1 photo".to_string()
        });
    }
    if videos > 0 {
        parts.push(if videos > 1 {
            format!("{videos} vidéos")
        } else {
            "1 vidéo".to_string()
        });
    }
    if parts.is_empty() {
        "rien pour l'instant".to_string()
    } else {
        parts.join(" · ")
    }
}

/// `"Statut gardé"` or `"7 statuts gardés"`.
pub fn kept_title(n: usize) -> String {
    if n > 1 {
        format!("{n} statuts gardés")
    } else {
        "Statut gardé".to_string()
    }
}

/// `"5 photos dans Pictures/Gulp · 2 vidéos dans Movies/Gulp"`.
pub fn kept_where(photos: usize, videos: usize) -> String {
    let mut parts = Vec::new();
    if photos > 0 {
        let prefix = if photos > 1 {
            format!("{photos} photos")
        } else {
            "1 photo".to_string()
        };
        parts.push(format!("{prefix} dans Pictures/Gulp"));
    }
    if videos > 0 {
        let prefix = if videos > 1 {
            format!("{videos} vidéos")
        } else {
            "1 vidéo".to_string()
        };
        parts.push(format!("{prefix} dans Movies/Gulp"));
    }
    parts.join(" · ")
}

/// `"0:28"` for 28 s, `"1:05"` for 65 s; `None` when unknown or non-positive.
pub fn duration_label(ms: Option<i64>) -> Option<String> {
    let ms = ms?;
    if ms <= 0 {
        return None;
    }
    let s = ((ms + 500) / 1_000).max(1);
    Some(format!("{}:{:02}", s / 60, s % 60))
}

#[cfg(test)]
mod tests {
    use super::*;

    const HOUR: i64 = 60 * 60 * 1_000;

    #[test]
    fn folders_of_both_apps() {
        assert_eq!(
            "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            initial_document_id(StatusApp::WhatsApp)
        );
        assert_eq!(
            "primary:Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            initial_document_id(StatusApp::Business)
        );
        assert_eq!(
            "WhatsApp/Media/.Statuses",
            StatusApp::WhatsApp.legacy_path()
        );
        assert_eq!(
            StatusApp::Business,
            StatusApp::of_path(
                "primary:Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
            )
        );
        assert_eq!(
            StatusApp::Business,
            StatusApp::of_path("primary:WhatsApp Business/Media/.Statuses")
        );
        assert_eq!(
            StatusApp::WhatsApp,
            StatusApp::of_path("primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses")
        );
    }

    #[test]
    fn the_picked_folder_is_the_statuses_folder() {
        let id = "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses";
        assert_eq!(Some(id), statuses_folder_of(id));
        assert_eq!(
            Some("primary:.Statuses"),
            statuses_folder_of("primary:.Statuses")
        );
        assert_eq!(
            None,
            statuses_folder_of("primary:Android/media/com.whatsapp/WhatsApp/Media")
        );
        assert_eq!(None, statuses_folder_of("primary:DCIM/Statuses"));
    }

    #[test]
    fn a_folder_above_is_searched_only_if_it_is_whatsapps() {
        assert_eq!(
            1,
            statuses_search_depth("primary:Android/media/com.whatsapp/WhatsApp/Media")
        );
        assert_eq!(
            2,
            statuses_search_depth("primary:Android/media/com.whatsapp/WhatsApp")
        );
        assert_eq!(
            3,
            statuses_search_depth("primary:Android/media/com.whatsapp")
        );
        assert_eq!(
            3,
            statuses_search_depth("primary:Android/media/com.whatsapp.w4b/")
        );
        assert_eq!(2, statuses_search_depth("primary:WhatsApp Business"));
        assert_eq!(0, statuses_search_depth("primary:Download"));
        assert_eq!(0, statuses_search_depth("primary:DCIM/Media"));
        assert_eq!(
            0,
            statuses_search_depth(
                "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images"
            )
        );
    }

    #[test]
    fn only_photos_and_videos_are_statuses() {
        assert_eq!(
            Some(StatusKind::Photo),
            status_kind("a1b2c3d4e5.jpg", Some("image/jpeg"))
        );
        assert_eq!(Some(StatusKind::Photo), status_kind("x.webp", None));
        assert_eq!(
            Some(StatusKind::Video),
            status_kind("f00d.mp4", Some("video/mp4"))
        );
        assert_eq!(
            Some(StatusKind::Video),
            status_kind("f00d.bin", Some("video/3gpp"))
        );
        assert_eq!(None, status_kind(".nomedia", None));
        assert_eq!(None, status_kind("voice.opus", Some("audio/ogg")));
        assert_eq!(None, status_kind("notes.txt", Some("text/plain")));
    }

    #[test]
    fn hours_left_count_down_from_a_day() {
        let now = 100 * 24 * HOUR;
        assert_eq!(24, hours_left(now, now));
        assert_eq!(24, hours_left(now - 30 * 60 * 1_000, now));
        assert_eq!(23, hours_left(now - HOUR, now));
        assert_eq!(1, hours_left(now - 23 * HOUR - 1, now));
        assert_eq!(0, hours_left(now - 24 * HOUR, now));
        assert_eq!(0, hours_left(now - 30 * HOUR, now));
        // Future timestamp or missing date counts as just received.
        assert_eq!(24, hours_left(now + HOUR, now));
        assert_eq!(24, hours_left(0, now));
        assert!((life_left(now - 12 * HOUR, now) - 0.5).abs() < 0.0001);
        assert!((life_left(now - 48 * HOUR, now) - 0.0).abs() < 0.0001);
        assert_eq!("3h", left_label(3));
        assert_eq!("0h", left_label(-1));
    }

    #[test]
    fn kept_copies_are_named_by_date() {
        // 2026-10-11 14:32 UTC
        let at = 1_791_729_120_000_i64;
        assert_eq!(
            "Statut 2026-10-11 14h32 a1b2c3.jpg",
            kept_name_utc("A1B2C3D4E5F6A7B8.jpg", at)
        );
        assert_eq!(
            "Statut 2026-10-11 14h32 f00dca.mp4",
            kept_name_utc("f00d-cafe.MP4", at)
        );
        assert_eq!("Statut abc.jpg", kept_name_utc("abc", 0));
    }

    #[test]
    fn filters() {
        assert!(StatusFilter::All.accepts(StatusKind::Video));
        assert!(StatusFilter::Photos.accepts(StatusKind::Photo));
        assert!(!StatusFilter::Photos.accepts(StatusKind::Video));
        assert!(!StatusFilter::Videos.accepts(StatusKind::Photo));
    }

    #[test]
    fn texts() {
        assert_eq!("Aucun statut", status_count(0));
        assert_eq!("1 statut", status_count(1));
        assert_eq!("9 statuts", status_count(9));
        assert_eq!("6 photos · 3 vidéos", kinds_line(6, 3));
        assert_eq!("1 photo", kinds_line(1, 0));
        assert_eq!("1 vidéo", kinds_line(0, 1));
        assert_eq!("rien pour l'instant", kinds_line(0, 0));
        assert_eq!("Statut gardé", kept_title(1));
        assert_eq!("7 statuts gardés", kept_title(7));
        assert_eq!(
            "5 photos dans Pictures/Gulp · 2 vidéos dans Movies/Gulp",
            kept_where(5, 2)
        );
        assert_eq!("1 vidéo dans Movies/Gulp", kept_where(0, 1));
        assert_eq!(Some("0:28".to_string()), duration_label(Some(28_000)));
        assert_eq!(Some("1:05".to_string()), duration_label(Some(64_600)));
        assert_eq!(Some("0:01".to_string()), duration_label(Some(200)));
        assert_eq!(None, duration_label(None));
        assert_eq!(None, duration_label(Some(0)));
    }
}
