//! WhatsApp folder rules, duplicate/heavy file grouping, and French space summaries
//! mirroring `core/cleaner/CleanerFacts.kt`.

use std::collections::{BTreeMap, HashMap, HashSet};

use gulp_foundation::fmt;
use serde::{Deserialize, Serialize};

/// Kinds of media WhatsApp keeps, ordered as displayed on screen.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub enum MediaType {
    Videos,
    Images,
    Documents,
    Voice,
    Audio,
    Gifs,
    Stickers,
    Statuses,
    Other,
}

impl MediaType {
    /// Zero-based ordinal matching Kotlin's `MediaType.ordinal`.
    pub const fn ordinal(self) -> usize {
        match self {
            Self::Videos => 0,
            Self::Images => 1,
            Self::Documents => 2,
            Self::Voice => 3,
            Self::Audio => 4,
            Self::Gifs => 5,
            Self::Stickers => 6,
            Self::Statuses => 7,
            Self::Other => 8,
        }
    }

    /// French category label matching `MediaType.label`.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Videos => "Vidéos",
            Self::Images => "Photos",
            Self::Documents => "Documents",
            Self::Voice => "Vocaux",
            Self::Audio => "Sons",
            Self::Gifs => "GIF",
            Self::Stickers => "Stickers",
            Self::Statuses => "Statuts vus",
            Self::Other => "Autres",
        }
    }
}

/// One file inside the WhatsApp folder.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaFile {
    pub id: String,
    pub name: String,
    pub size: i64,
    pub modified: i64,
    pub folder: String,
    pub media_type: MediaType,
}

impl MediaFile {
    /// Creates a [`MediaFile`] with its [`MediaType`] classified via [`type_of`].
    pub fn new(
        id: impl Into<String>,
        name: impl Into<String>,
        size: i64,
        modified: i64,
        folder: impl Into<String>,
    ) -> Self {
        let name = name.into();
        let folder = folder.into();
        let media_type = type_of(&folder, &name);
        Self {
            id: id.into(),
            name,
            size,
            modified,
            folder,
            media_type,
        }
    }

    /// `true` when this file lives inside a `"Sent"` subfolder (copy kept by WhatsApp).
    pub fn sent(&self) -> bool {
        self.folder
            .split('/')
            .any(|part| part.eq_ignore_ascii_case("Sent"))
    }
}

/// Files with the same content: `keep` stays, `copies` are pre-checked for deletion.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DuplicateGroup {
    pub keep: MediaFile,
    pub copies: Vec<MediaFile>,
}

impl DuplicateGroup {
    /// All files in the group (`keep` followed by `copies`).
    pub fn files(&self) -> Vec<&MediaFile> {
        let mut out = Vec::with_capacity(1 + self.copies.len());
        out.push(&self.keep);
        out.extend(self.copies.iter());
        out
    }

    /// Bytes freed by deleting all `copies`.
    pub fn wasted(&self) -> i64 {
        self.copies.iter().map(|f| f.size).sum()
    }
}

/// Space taken by one kind of media.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct TypeShare {
    pub media_type: MediaType,
    pub count: usize,
    pub bytes: i64,
}

/// Summary of a WhatsApp folder scan.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct CleanerReport {
    pub files: Vec<MediaFile>,
    pub duplicates: Vec<DuplicateGroup>,
}

impl CleanerReport {
    pub fn total_bytes(&self) -> i64 {
        self.files.iter().map(|f| f.size).sum()
    }

    pub fn shares(&self) -> Vec<TypeShare> {
        shares(&self.files)
    }

    pub fn wasted_bytes(&self) -> i64 {
        self.duplicates.iter().map(DuplicateGroup::wasted).sum()
    }

    pub fn big(&self) -> Vec<MediaFile> {
        big_files(&self.files, BIG_LIMIT)
    }
}

/// Minimum file size (bytes) to appear in the big-files list.
pub const BIG_MIN: i64 = 5_000_000;
/// Maximum number of big files listed on screen.
pub const BIG_LIMIT: usize = 40;
/// Minimum file size (bytes) below which files are never compared as duplicates.
pub const DUPLICATE_MIN: i64 = 1_000;

const IMAGE_EXT: &[&str] = &["jpg", "jpeg", "png", "heic", "heif", "bmp"];
const VIDEO_EXT: &[&str] = &["mp4", "3gp", "mkv", "mov", "avi", "webm"];
const AUDIO_EXT: &[&str] = &["mp3", "m4a", "aac", "wav", "amr", "flac", "ogg"];
const DOC_EXT: &[&str] = &["pdf", "docx", "doc", "xlsx", "pptx", "zip", "apk"];

/// Classifies a file from its WhatsApp relative folder path, falling back to its extension.
pub fn type_of(folder: &str, name: &str) -> MediaType {
    let lower_folder = folder.to_lowercase();
    let parts: Vec<&str> = lower_folder.split('/').collect();
    let has = |word: &str| parts.iter().any(|p| p.contains(word));
    let ext = name
        .rsplit_once('.')
        .map(|(_, e)| e.to_lowercase())
        .unwrap_or_default();

    if parts.contains(&".statuses") {
        MediaType::Statuses
    } else if has("voice note") {
        MediaType::Voice
    } else if has("video note") {
        MediaType::Videos
    } else if has("animated gif") {
        MediaType::Gifs
    } else if has("sticker") {
        MediaType::Stickers
    } else if has("images") {
        MediaType::Images
    } else if has("video") {
        MediaType::Videos
    } else if has("audio") {
        MediaType::Audio
    } else if has("document") {
        MediaType::Documents
    } else if ext == "opus" {
        MediaType::Voice
    } else if ext == "webp" {
        MediaType::Stickers
    } else if IMAGE_EXT.contains(&ext.as_str()) {
        MediaType::Images
    } else if VIDEO_EXT.contains(&ext.as_str()) {
        MediaType::Videos
    } else if AUDIO_EXT.contains(&ext.as_str()) {
        MediaType::Audio
    } else if DOC_EXT.contains(&ext.as_str()) {
        MediaType::Documents
    } else {
        MediaType::Other
    }
}

/// Files WhatsApp or Android keep internally, never shown or deleted.
pub fn ignored(name: &str) -> bool {
    let n = name.to_lowercase();
    n == ".nomedia" || n.starts_with(".trashed") || n.ends_with(".tmp") || n.starts_with(".pending")
}

/// Folders never walked: WhatsApp databases, backups, and private caches.
pub fn skipped_folder(name: &str) -> bool {
    let n = name.to_lowercase();
    matches!(
        n.as_str(),
        "databases" | "backups" | ".shared" | ".thumbs" | ".trash"
    )
}

/// Space per media kind, largest first (tie-broken by [`MediaType::ordinal`]); empty kinds omitted.
pub fn shares(files: &[MediaFile]) -> Vec<TypeShare> {
    let mut counts: BTreeMap<MediaType, (usize, i64)> = BTreeMap::new();
    for f in files {
        let entry = counts.entry(f.media_type).or_insert((0, 0));
        entry.0 += 1;
        entry.1 += f.size;
    }
    let mut out: Vec<TypeShare> = counts
        .into_iter()
        .map(|(media_type, (count, bytes))| TypeShare {
            media_type,
            count,
            bytes,
        })
        .collect();
    out.sort_by(|a, b| {
        b.bytes
            .cmp(&a.bytes)
            .then_with(|| a.media_type.ordinal().cmp(&b.media_type.ordinal()))
    });
    out
}

/// The largest files of at least [`BIG_MIN`] bytes, largest first, up to `limit`.
pub fn big_files(files: &[MediaFile], limit: usize) -> Vec<MediaFile> {
    let mut big: Vec<MediaFile> = files
        .iter()
        .filter(|f| f.size >= BIG_MIN)
        .cloned()
        .collect();
    big.sort_by_key(|a| std::cmp::Reverse(a.size));
    big.truncate(limit);
    big
}

/// Groups of files sharing the same size (`>= DUPLICATE_MIN`) with at least 2 entries.
pub fn same_size(files: &[MediaFile]) -> Vec<Vec<MediaFile>> {
    let mut order: Vec<i64> = Vec::new();
    let mut by_size: HashMap<i64, Vec<MediaFile>> = HashMap::new();
    for f in files {
        if f.size >= DUPLICATE_MIN {
            let entry = by_size.entry(f.size).or_insert_with(|| {
                order.push(f.size);
                Vec::new()
            });
            entry.push(f.clone());
        }
    }
    order
        .into_iter()
        .filter_map(|size| by_size.remove(&size).filter(|group| group.len() > 1))
        .collect()
}

/// Groups duplicate files by `(fingerprint, size)` keeping the oldest non-Sent copy;
/// groups are ordered by wasted bytes descending, then kept file name ascending.
pub fn duplicates(
    files: &[MediaFile],
    fingerprint: &HashMap<String, String>,
) -> Vec<DuplicateGroup> {
    let mut by_key: HashMap<(String, i64), Vec<MediaFile>> = HashMap::new();
    for f in files {
        if let Some(fp) = fingerprint.get(&f.id) {
            by_key
                .entry((fp.clone(), f.size))
                .or_default()
                .push(f.clone());
        }
    }
    let mut groups: Vec<DuplicateGroup> = by_key
        .into_values()
        .filter(|group| group.len() > 1)
        .map(|mut group| {
            group.sort_by(|a, b| {
                a.sent()
                    .cmp(&b.sent())
                    .then_with(|| a.modified.cmp(&b.modified))
                    .then_with(|| a.folder.len().cmp(&b.folder.len()))
                    .then_with(|| a.name.cmp(&b.name))
            });
            let keep = group.remove(0);
            DuplicateGroup {
                keep,
                copies: group,
            }
        })
        .collect();
    groups.sort_by(|a, b| {
        b.wasted()
            .cmp(&a.wasted())
            .then_with(|| a.keep.name.cmp(&b.keep.name))
    });
    groups
}

/// Pre-checked IDs when results appear: every duplicate copy, nothing else.
pub fn default_selection(duplicates: &[DuplicateGroup]) -> HashSet<String> {
    duplicates
        .iter()
        .flat_map(|group| group.copies.iter().map(|copy| copy.id.clone()))
        .collect()
}

/// Files of `media_type` with a known timestamp (`> 0`) strictly older than `days` days at `now`.
pub fn older_than(
    files: &[MediaFile],
    media_type: MediaType,
    days: i64,
    now: i64,
) -> Vec<MediaFile> {
    let limit = now - days * 86_400_000;
    files
        .iter()
        .filter(|f| f.media_type == media_type && f.modified >= 1 && f.modified < limit)
        .cloned()
        .collect()
}

/// Formats byte counts in French SI units matching `Fmt.bytes` (`"1,2 Go"`, `"500 o"`).
pub fn format_bytes(value: i64) -> String {
    fmt::bytes_si(value as f64)
}

/// Formats file counts (`"1 fichier"`, `"34 fichiers"`).
pub fn format_files(count: usize) -> String {
    if count > 1 {
        format!("{count} fichiers")
    } else {
        format!("{count} fichier")
    }
}

/// Main action button label (`"Libérer 1,2 Go · 34 fichiers"`).
pub fn free_label(bytes: i64, count: usize) -> String {
    if count == 0 {
        "Coche ce que tu veux supprimer".to_string()
    } else {
        format!("Libérer {} · {}", format_bytes(bytes), format_files(count))
    }
}

/// Body text of the deletion confirmation dialog.
pub fn confirm_text(count: usize, bytes: i64, kept: usize) -> String {
    let what = if count > 1 {
        format!("Ces {count} fichiers seront supprimés")
    } else {
        "Ce fichier sera supprimé".to_string()
    };
    let keep = if kept > 0 {
        " Pour chaque doublon, un exemplaire reste."
    } else {
        ""
    };
    format!(
        "{what} du téléphone pour de bon ({}). Ils disparaissent aussi des discussions WhatsApp, qui ne pourra plus les rouvrir.{keep}",
        format_bytes(bytes)
    )
}

/// Summary lines shown once deletion finishes.
pub fn done_lines(deleted: &[MediaFile], failed: usize, before: i64) -> Vec<String> {
    let mut lines = Vec::new();
    let freed: i64 = deleted.iter().map(|f| f.size).sum();
    for share in shares(deleted) {
        lines.push(format!(
            "{} : {}, {}",
            share.media_type.label(),
            format_files(share.count),
            format_bytes(share.bytes)
        ));
    }
    if before > 0 {
        let ratio = (freed as f64) * 100.0 / (before as f64);
        let percent = if freed > 0 && ratio < 0.5 {
            "moins de 1".to_string()
        } else {
            (ratio.round() as i64).to_string()
        };
        let after = (before - freed).max(0);
        lines.push(format!(
            "Le dossier WhatsApp passe de {} à {} ({percent} % de moins)",
            format_bytes(before),
            format_bytes(after)
        ));
    }
    if failed > 0 {
        if failed > 1 {
            lines.push(format!("{failed} fichiers n'ont pas pu être supprimés"));
        } else {
            lines.push("1 fichier n'a pas pu être supprimé".to_string());
        }
    }
    lines
}

#[cfg(test)]
mod tests {
    use super::*;

    fn file(id: &str, size: i64, folder: &str) -> MediaFile {
        MediaFile::new(id, format!("{id}.jpg"), size, 1_000, folder)
    }

    fn file_named(id: &str, size: i64, folder: &str, name: &str) -> MediaFile {
        MediaFile::new(id, name, size, 1_000, folder)
    }

    fn file_mod(id: &str, size: i64, folder: &str, modified: i64) -> MediaFile {
        MediaFile::new(id, format!("{id}.jpg"), size, modified, folder)
    }

    #[test]
    fn kinds_follow_whatsapp_folders() {
        assert_eq!(MediaType::Images, type_of("WhatsApp Images", "IMG-1.jpg"));
        assert_eq!(
            MediaType::Images,
            type_of("WhatsApp Images/Sent", "IMG-1.jpg")
        );
        assert_eq!(
            MediaType::Images,
            type_of("Media/WhatsApp Business Images/Private", "IMG-1.jpg")
        );
        assert_eq!(MediaType::Videos, type_of("WhatsApp Video", "VID-1.mp4"));
        assert_eq!(
            MediaType::Videos,
            type_of("WhatsApp Video Notes", "PTV-1.mp4")
        );
        assert_eq!(
            MediaType::Voice,
            type_of("WhatsApp Voice Notes/202641", "PTT-1.opus")
        );
        assert_eq!(MediaType::Audio, type_of("WhatsApp Audio", "AUD-1.mp3"));
        assert_eq!(
            MediaType::Documents,
            type_of("WhatsApp Documents", "facture.pdf")
        );
        assert_eq!(
            MediaType::Stickers,
            type_of("WhatsApp Stickers", "STK-1.webp")
        );
        assert_eq!(
            MediaType::Gifs,
            type_of("WhatsApp Animated Gifs", "VID-1.mp4")
        );
        assert_eq!(MediaType::Statuses, type_of(".Statuses", "abc.jpg"));
        // Unknown folder: extension decides.
        assert_eq!(MediaType::Voice, type_of("", "x.opus"));
        assert_eq!(MediaType::Videos, type_of("Autre", "x.MP4"));
        assert_eq!(MediaType::Other, type_of("", "x.crypt14"));
    }

    #[test]
    fn backups_and_hidden_files_are_left_alone() {
        assert!(skipped_folder("Databases"));
        assert!(skipped_folder("Backups"));
        assert!(!skipped_folder("WhatsApp Images"));
        assert!(!skipped_folder(".Statuses"));
        assert!(ignored(".nomedia"));
        assert!(ignored(".trashed-1700000000-IMG.jpg"));
        assert!(!ignored("IMG-20261010-WA0001.jpg"));
    }

    #[test]
    fn sent_folder_is_spotted() {
        assert!(file("a", 1, "WhatsApp Images/Sent").sent());
        assert!(!file("a", 1, "WhatsApp Images").sent());
    }

    #[test]
    fn only_same_size_files_are_compared() {
        let files = vec![
            file("a", 5_000, "WhatsApp Images"),
            file("b", 5_000, "WhatsApp Images/Sent"),
            file("c", 7_000, "WhatsApp Images"),
            file("d", 10, "WhatsApp Images"),
            file("e", 10, "WhatsApp Images"),
        ];
        let groups = same_size(&files);
        assert_eq!(1, groups.len());
        let ids: HashSet<&str> = groups[0].iter().map(|f| f.id.as_str()).collect();
        assert_eq!(HashSet::from(["a", "b"]), ids);
    }

    #[test]
    fn duplicates_keep_the_oldest_received_copy() {
        let files = vec![
            file_mod("sent", 5_000, "WhatsApp Images/Sent", 100),
            file_mod("new", 5_000, "WhatsApp Images", 300),
            file_mod("old", 5_000, "WhatsApp Images", 200),
            file_mod("other", 5_000, "WhatsApp Images", 50),
        ];
        let prints = HashMap::from([
            ("sent".to_string(), "X".to_string()),
            ("new".to_string(), "X".to_string()),
            ("old".to_string(), "X".to_string()),
            ("other".to_string(), "Y".to_string()),
        ]);
        let groups = duplicates(&files, &prints);
        assert_eq!(1, groups.len());
        assert_eq!("old", groups[0].keep.id);
        let mut copy_ids: Vec<&str> = groups[0].copies.iter().map(|f| f.id.as_str()).collect();
        copy_ids.sort_unstable();
        assert_eq!(vec!["new", "sent"], copy_ids);
        assert_eq!(10_000, groups[0].wasted());
        assert_eq!(
            HashSet::from(["new".to_string(), "sent".to_string()]),
            default_selection(&groups)
        );
    }

    #[test]
    fn files_without_fingerprint_are_never_duplicates() {
        let files = vec![file("a", 5_000, "x"), file("b", 5_000, "x")];
        let prints = HashMap::from([("a".to_string(), "X".to_string())]);
        assert!(duplicates(&files, &prints).is_empty());
    }

    #[test]
    fn biggest_waste_comes_first() {
        let files = vec![
            file("a1", 2_000, "x"),
            file("a2", 2_000, "x"),
            file("b1", 9_000, "x"),
            file("b2", 9_000, "x"),
        ];
        let prints = HashMap::from([
            ("a1".to_string(), "A".to_string()),
            ("a2".to_string(), "A".to_string()),
            ("b1".to_string(), "B".to_string()),
            ("b2".to_string(), "B".to_string()),
        ]);
        let groups = duplicates(&files, &prints);
        let wasted: Vec<i64> = groups.iter().map(DuplicateGroup::wasted).collect();
        assert_eq!(vec![9_000, 2_000], wasted);
    }

    #[test]
    fn shares_and_big_files() {
        let files = vec![
            file_named("v", 80_000_000, "WhatsApp Video", "v.mp4"),
            file("p1", 3_000_000, "WhatsApp Images"),
            file("p2", 6_000_000, "WhatsApp Images"),
        ];
        let s = shares(&files);
        let types: Vec<MediaType> = s.iter().map(|t| t.media_type).collect();
        assert_eq!(vec![MediaType::Videos, MediaType::Images], types);
        assert_eq!(9_000_000, s[1].bytes);
        assert_eq!(2, s[1].count);
        let big_ids: Vec<String> = big_files(&files, BIG_LIMIT)
            .into_iter()
            .map(|f| f.id)
            .collect();
        assert_eq!(vec!["v", "p2"], big_ids);
    }

    #[test]
    fn older_than_uses_the_date() {
        let day = 86_400_000_i64;
        let now = 1_000 * day;
        let files = vec![
            file_mod("old", 1, "WhatsApp Images", now - 100 * day),
            file_mod("new", 1, "WhatsApp Images", now - 10 * day),
            file_mod("unknown", 1, "WhatsApp Images", 0),
        ];
        let ids: Vec<String> = older_than(&files, MediaType::Images, 90, now)
            .into_iter()
            .map(|f| f.id)
            .collect();
        assert_eq!(vec!["old"], ids);
    }

    #[test]
    fn wording() {
        assert_eq!("Coche ce que tu veux supprimer", free_label(0, 0));
        assert_eq!(
            "Libérer 1,2 Go · 34 fichiers",
            free_label(1_200_000_000, 34)
        );
        assert_eq!("Libérer 500 o · 1 fichier", free_label(500, 1));
        assert!(confirm_text(3, 3_000_000, 1).starts_with("Ces 3 fichiers seront supprimés"));
        assert!(confirm_text(1, 3_000_000, 0).starts_with("Ce fichier sera supprimé"));
        let lines = done_lines(
            &[
                file_named("v", 400_000_000, "WhatsApp Video", "v.mp4"),
                file("p", 100_000_000, "WhatsApp Images"),
            ],
            1,
            2_000_000_000,
        );
        assert_eq!("Vidéos : 1 fichier, 400,0 Mo", lines[0]);
        assert_eq!("Photos : 1 fichier, 100,0 Mo", lines[1]);
        assert_eq!(
            "Le dossier WhatsApp passe de 2,0 Go à 1,5 Go (25 % de moins)",
            lines[2]
        );
        assert_eq!("1 fichier n'a pas pu être supprimé", lines[3]);
    }
}
