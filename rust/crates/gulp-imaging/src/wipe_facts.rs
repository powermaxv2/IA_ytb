//! Metadata inspection facts and French reporting strings for the Gomme tool,
//! mirroring `core/wipe/WipeFacts.kt`.

use gulp_foundation::fmt;

/// What a photo reveals about who took it, as read from its EXIF.
#[derive(Debug, Clone, PartialEq)]
pub struct PhotoFacts {
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
    pub make: Option<String>,
    pub model: Option<String>,
    /// Serial numbers, lens, or software metadata present.
    pub device_extra: bool,
    /// Phone or lens serial number is written in the photo.
    pub serial: bool,
    /// App that last wrote the photo (e.g. `"Google Photos"`).
    pub software: Option<String>,
    /// GPS tags exist but Android redacted them due to missing media location permission.
    pub location_hidden: bool,
    pub artist: Option<String>,
    pub copyright: Option<String>,
    /// EXIF date string `"YYYY:MM:DD HH:MM:SS"`.
    pub date: Option<String>,
    pub orientation: u16,
}

impl Default for PhotoFacts {
    fn default() -> Self {
        Self {
            latitude: None,
            longitude: None,
            make: None,
            model: None,
            device_extra: false,
            serial: false,
            software: None,
            location_hidden: false,
            artist: None,
            copyright: None,
            date: None,
            orientation: 1,
        }
    }
}

impl PhotoFacts {
    pub fn has_location(&self) -> bool {
        (self.latitude.is_some() && self.longitude.is_some()) || self.location_hidden
    }

    pub fn has_device(&self) -> bool {
        self.make.is_some() || self.model.is_some() || self.device_extra
    }

    pub fn has_author(&self) -> bool {
        self.artist.is_some() || self.copyright.is_some()
    }

    pub fn has_date(&self) -> bool {
        self.date.is_some()
    }

    pub fn has(&self, kind: WipeKind) -> bool {
        match kind {
            WipeKind::Location => self.has_location(),
            WipeKind::Device => self.has_device(),
            WipeKind::Author => self.has_author(),
            WipeKind::Date => self.has_date(),
        }
    }

    /// Human-friendly phone name: `"Pixel 8 Pro"`, `"iPhone 15"` (Google/Apple models stand alone),
    /// otherwise brand + model without repeating the brand (`"Samsung SM-S921B"`, `"NIKON D750"`).
    pub fn device(&self) -> Option<String> {
        let Some(model) = self.model.as_deref() else {
            return self.make.clone();
        };
        let Some(brand) = self.make.as_deref() else {
            return Some(model.to_string());
        };
        let word = brand.trim().split(' ').next().unwrap_or("");
        let word_lower = word.to_lowercase();
        let self_explained = word_lower == "google" || word_lower == "apple";
        let model_starts_with_word = model.to_lowercase().starts_with(&word_lower);
        if self_explained || model_starts_with_word {
            Some(model.to_string())
        } else {
            Some(format!("{} {model}", capitalize_first(brand)))
        }
    }
}

fn capitalize_first(s: &str) -> String {
    let mut chars = s.chars();
    match chars.next() {
        None => String::new(),
        Some(first) => {
            let mut out = String::with_capacity(s.len());
            for c in first.to_uppercase() {
                out.push(c);
            }
            out.push_str(chars.as_str());
            out
        }
    }
}

/// Which metadata categories the user chose to erase (date stays by default).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WipeChoices {
    pub location: bool,
    pub device: bool,
    pub author: bool,
    pub date: bool,
}

impl Default for WipeChoices {
    fn default() -> Self {
        Self {
            location: true,
            device: true,
            author: true,
            date: false,
        }
    }
}

impl WipeChoices {
    pub fn wipes(&self, kind: WipeKind) -> bool {
        match kind {
            WipeKind::Location => self.location,
            WipeKind::Device => self.device,
            WipeKind::Author => self.author,
            WipeKind::Date => self.date,
        }
    }

    pub fn with(&self, kind: WipeKind, on: bool) -> Self {
        let mut copy = *self;
        match kind {
            WipeKind::Location => copy.location = on,
            WipeKind::Device => copy.device = on,
            WipeKind::Author => copy.author = on,
            WipeKind::Date => copy.date = on,
        }
        copy
    }
}

/// The four toggleable metadata categories shown on screen.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WipeKind {
    Location,
    Device,
    Author,
    Date,
}

impl WipeKind {
    pub const ALL: [Self; 4] = [Self::Location, Self::Device, Self::Author, Self::Date];
}

/// One line of the post-wipe summary card.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DoneLine {
    pub kind: Option<WipeKind>,
    pub text: String,
    pub done: bool,
}

/// Summary detail for `kind` across `photos`, or `None` when none reveals it.
pub fn detail(kind: WipeKind, photos: &[PhotoFacts]) -> Option<String> {
    let telling: Vec<&PhotoFacts> = photos.iter().filter(|p| p.has(kind)).collect();
    let first = *telling.first()?;
    let text = match kind {
        WipeKind::Location => match (first.latitude, first.longitude) {
            (Some(lat), Some(lon)) => coordinates(lat, lon),
            _ => "Présent, masqué par Android".to_string(),
        },
        WipeKind::Device => {
            let mut parts = Vec::new();
            parts.push(
                first
                    .device()
                    .unwrap_or_else(|| "Infos du téléphone".to_string()),
            );
            if first.serial {
                parts.push("n° de série".to_string());
            } else if let Some(sw) = &first.software {
                parts.push(sw.clone());
            }
            parts.join(" · ")
        }
        WipeKind::Author => {
            let mut parts = Vec::new();
            if let Some(artist) = &first.artist {
                parts.push(format!("« {artist} »"));
            }
            if let Some(copyright) = &first.copyright {
                if copyright.starts_with('©') {
                    parts.push(copyright.clone());
                } else {
                    parts.push(format!("© {copyright}"));
                }
            }
            parts.join(" · ")
        }
        WipeKind::Date => readable_date(first.date.as_deref().unwrap_or("")),
    };
    if photos.len() > 1 && telling.len() < photos.len() {
        Some(format!(
            "{text} · {} sur {}",
            photos_label(telling.len()),
            photos.len()
        ))
    } else {
        Some(text)
    }
}

/// French coordinate display: `"48,8650° N · 2,3780° E"` (West is `"O"`).
pub fn coordinates(lat: f64, lon: f64) -> String {
    let lat_str = fmt::french_decimal(lat.abs(), 4);
    let lon_str = fmt::french_decimal(lon.abs(), 4);
    let ns = if lat < 0.0 { "S" } else { "N" };
    let eo = if lon < 0.0 { "O" } else { "E" };
    format!("{lat_str}° {ns} · {lon_str}° {eo}")
}

const FRENCH_WEEKDAYS: [&str; 7] = ["dim.", "lun.", "mar.", "mer.", "jeu.", "ven.", "sam."];
const FRENCH_MONTHS: [&str; 12] = [
    "janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.",
    "déc.",
];

/// Formats an EXIF timestamp `"2026:10:10 18:42:07"` into `"sam. 10 oct. 2026 · 18:42"`.
/// Returns the raw input unchanged when parsing or calendar validation fails.
pub fn readable_date(exif_date: &str) -> String {
    match parse_exif_datetime(exif_date) {
        Some((year, month, day, hour, minute)) => {
            let weekday = weekday_from_civil(year, month, day);
            format!(
                "{} {day} {} {year:04} · {hour:02}:{minute:02}",
                FRENCH_WEEKDAYS[weekday],
                FRENCH_MONTHS[(month - 1) as usize]
            )
        }
        None => exif_date.to_string(),
    }
}

fn parse_exif_datetime(s: &str) -> Option<(i32, u32, u32, u32, u32)> {
    let b = s.as_bytes();
    if b.len() != 19 {
        return None;
    }
    if b[4] != b':' || b[7] != b':' || b[10] != b' ' || b[13] != b':' || b[16] != b':' {
        return None;
    }
    let year: i32 = s[0..4].parse().ok()?;
    let month: u32 = s[5..7].parse().ok()?;
    let day: u32 = s[8..10].parse().ok()?;
    let hour: u32 = s[11..13].parse().ok()?;
    let minute: u32 = s[14..16].parse().ok()?;
    let second: u32 = s[17..19].parse().ok()?;

    if !(1..=12).contains(&month) || hour > 23 || minute > 59 || second > 59 {
        return None;
    }
    let max_day = days_in_month(year, month);
    if day < 1 || day > max_day {
        return None;
    }
    Some((year, month, day, hour, minute))
}

fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

/// Returns `0 = Sunday .. 6 = Saturday` using Howard Hinnant's civil-to-days algorithm.
fn weekday_from_civil(year: i32, month: u32, day: u32) -> usize {
    let y = i64::from(year) - i64::from(month <= 2);
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = (y - era * 400) as u64;
    let m = u64::from(month);
    let d = u64::from(day);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    let days_since_epoch = era * 146_097 + doe as i64 - 719_468;
    // 1970-01-01 was Thursday (4).
    (days_since_epoch + 4).rem_euclid(7) as usize
}

/// `"1 photo"`, `"3 photos"`.
pub fn photos_label(n: usize) -> String {
    if n > 1 {
        format!("{n} photos")
    } else {
        format!("{n} photo")
    }
}

/// Builds the result card lines comparing `before`, `choices`, and what the saved copies still
/// contain (`after`), plus `reencoded` HEIC-to-JPG count.
pub fn done_lines(
    before: &[PhotoFacts],
    choices: WipeChoices,
    after: &[PhotoFacts],
    reencoded: usize,
) -> Vec<DoneLine> {
    let mut lines = Vec::new();
    for kind in WipeKind::ALL {
        let had = before.iter().filter(|p| p.has(kind)).count();
        let still = after.iter().filter(|p| p.has(kind)).count();
        let line = if had == 0 {
            None
        } else if choices.wipes(kind) {
            Some(DoneLine {
                kind: Some(kind),
                text: erased(kind, had, before),
                done: true,
            })
        } else if still > 0 {
            Some(DoneLine {
                kind: Some(kind),
                text: kept(kind).to_string(),
                done: false,
            })
        } else {
            Some(DoneLine {
                kind: Some(kind),
                text: lost(kind).to_string(),
                done: true,
            })
        };
        if let Some(l) = line {
            lines.push(l);
        }
    }
    if lines.iter().all(|l| !l.done) {
        lines.insert(
            0,
            DoneLine {
                kind: None,
                text: "Détails cachés effacés (miniature, logiciel, XMP)".to_string(),
                done: true,
            },
        );
    }
    if reencoded > 0 {
        let text = if reencoded > 1 {
            format!("{reencoded} photos HEIC enregistrées en JPG")
        } else {
            "Photo HEIC enregistrée en JPG".to_string()
        };
        lines.push(DoneLine {
            kind: None,
            text,
            done: true,
        });
    }
    lines
}

fn erased(kind: WipeKind, had: usize, before: &[PhotoFacts]) -> String {
    match kind {
        WipeKind::Location => {
            if before.len() > 1 {
                format!("Lieu effacé sur {}", photos_label(had))
            } else {
                "Lieu effacé".to_string()
            }
        }
        WipeKind::Device => {
            if before.iter().any(|p| p.serial) {
                "Téléphone et n° de série effacés".to_string()
            } else {
                "Téléphone effacé".to_string()
            }
        }
        WipeKind::Author => "Nom de l'auteur effacé".to_string(),
        WipeKind::Date => "Date et heure effacées".to_string(),
    }
}

fn kept(kind: WipeKind) -> &'static str {
    match kind {
        WipeKind::Location => "Lieu gardé, comme tu l'as choisi",
        WipeKind::Device => "Téléphone gardé, comme tu l'as choisi",
        WipeKind::Author => "Auteur gardé, comme tu l'as choisi",
        WipeKind::Date => "Date gardée, comme tu l'as choisi",
    }
}

fn lost(kind: WipeKind) -> &'static str {
    match kind {
        WipeKind::Location => "Lieu effacé aussi (ce format ne peut pas le garder)",
        WipeKind::Device => "Téléphone effacé aussi (ce format ne peut pas le garder)",
        WipeKind::Author => "Auteur effacé aussi (ce format ne peut pas le garder)",
        WipeKind::Date => "Date effacée aussi (ce format ne peut pas la garder)",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pixel() -> PhotoFacts {
        PhotoFacts {
            latitude: Some(48.865),
            longitude: Some(2.378),
            make: Some("Google".to_string()),
            model: Some("Pixel 8 Pro".to_string()),
            device_extra: true,
            serial: true,
            artist: Some("Maxime".to_string()),
            date: Some("2026:10:10 18:42:07".to_string()),
            ..PhotoFacts::default()
        }
    }

    #[test]
    fn details_say_what_the_photos_tell() {
        let p = vec![pixel()];
        assert_eq!(
            Some("48,8650° N · 2,3780° E".to_string()),
            detail(WipeKind::Location, &p)
        );
        assert_eq!(
            Some("Pixel 8 Pro · n° de série".to_string()),
            detail(WipeKind::Device, &p)
        );
        assert_eq!(Some("« Maxime »".to_string()), detail(WipeKind::Author, &p));
        assert_eq!(
            Some("sam. 10 oct. 2026 · 18:42".to_string()),
            detail(WipeKind::Date, &p)
        );
    }

    #[test]
    fn details_count_when_only_some_photos_tell() {
        let photos = vec![
            PhotoFacts::default(),
            pixel(),
            PhotoFacts {
                date: Some("2026:01:02 03:04:05".to_string()),
                ..PhotoFacts::default()
            },
        ];
        assert_eq!(
            Some("48,8650° N · 2,3780° E · 1 photo sur 3".to_string()),
            detail(WipeKind::Location, &photos)
        );
        assert_eq!(
            Some("sam. 10 oct. 2026 · 18:42 · 2 photos sur 3".to_string()),
            detail(WipeKind::Date, &photos)
        );
        assert_eq!(None, detail(WipeKind::Author, &[PhotoFacts::default()]));
    }

    #[test]
    fn hidden_location_still_counts() {
        let hidden = PhotoFacts {
            location_hidden: true,
            ..PhotoFacts::default()
        };
        assert!(hidden.has_location());
        assert_eq!(
            Some("Présent, masqué par Android".to_string()),
            detail(WipeKind::Location, &[hidden])
        );
    }

    #[test]
    fn south_west_coordinates() {
        assert_eq!("33,8688° S · 151,2093° E", coordinates(-33.8688, 151.2093));
        assert_eq!("40,7128° N · 74,0060° O", coordinates(40.7128, -74.006));
    }

    #[test]
    fn device_without_brand_repeat() {
        assert_eq!(
            Some("Pixel 8 Pro".to_string()),
            PhotoFacts {
                make: Some("Google".to_string()),
                model: Some("Pixel 8 Pro".to_string()),
                ..PhotoFacts::default()
            }
            .device()
        );
        assert_eq!(
            Some("iPhone 15".to_string()),
            PhotoFacts {
                make: Some("Apple".to_string()),
                model: Some("iPhone 15".to_string()),
                ..PhotoFacts::default()
            }
            .device()
        );
        assert_eq!(
            Some("Samsung SM-S921B".to_string()),
            PhotoFacts {
                make: Some("samsung".to_string()),
                model: Some("SM-S921B".to_string()),
                ..PhotoFacts::default()
            }
            .device()
        );
        assert_eq!(
            Some("NIKON D750".to_string()),
            PhotoFacts {
                make: Some("NIKON CORPORATION".to_string()),
                model: Some("NIKON D750".to_string()),
                ..PhotoFacts::default()
            }
            .device()
        );
        assert_eq!(
            Some("Google".to_string()),
            PhotoFacts {
                make: Some("Google".to_string()),
                ..PhotoFacts::default()
            }
            .device()
        );
    }

    #[test]
    fn done_lines_tell_what_happened() {
        let photos = vec![pixel(), pixel(), pixel()];
        let after: Vec<PhotoFacts> = photos
            .iter()
            .map(|p| PhotoFacts {
                date: p.date.clone(),
                ..PhotoFacts::default()
            })
            .collect();
        let lines = done_lines(&photos, WipeChoices::default(), &after, 0);
        assert_eq!(
            vec![
                "Lieu effacé sur 3 photos",
                "Téléphone et n° de série effacés",
                "Nom de l'auteur effacé",
                "Date gardée, comme tu l'as choisi",
            ],
            lines.iter().map(|l| l.text.as_str()).collect::<Vec<_>>()
        );
        assert_eq!(
            vec![true, true, true, false],
            lines.iter().map(|l| l.done).collect::<Vec<_>>()
        );
    }

    #[test]
    fn kept_but_lost_is_said() {
        let lines = done_lines(
            &[pixel()],
            WipeChoices::default(),
            &[PhotoFacts::default()],
            1,
        );
        assert_eq!(
            "Date effacée aussi (ce format ne peut pas la garder)",
            lines
                .iter()
                .find(|l| l.kind == Some(WipeKind::Date))
                .unwrap()
                .text
        );
        assert_eq!("Photo HEIC enregistrée en JPG", lines.last().unwrap().text);
    }

    #[test]
    fn nothing_found_still_says_the_hidden_parts_went() {
        let lines = done_lines(
            &[PhotoFacts::default()],
            WipeChoices::default(),
            &[PhotoFacts::default()],
            0,
        );
        assert_eq!(1, lines.len());
        assert!(lines[0].done);
        assert!(!lines[0].text.is_empty());
    }

    #[test]
    fn bad_date_stays_raw() {
        assert_eq!("hier", readable_date("hier"));
    }
}
