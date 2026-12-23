//! Deterministic seeded example WhatsApp discussion (`Groupe « Coloc Belleville »`)
//! and procedural 24-bit BMP landscape gallery mirroring `core/chat/ChatSample.kt`.

use std::collections::HashMap;

use chrono::{DateTime, Datelike, Duration, NaiveDate, Timelike};

use crate::chat_media::{MediaFile, MediaScan, MediaScanner};
use crate::chat_stats::ChatStats;
use crate::whatsapp_parser::{self, ChatMessage, Kind};

/// Display title of the example discussion.
pub const SAMPLE_NAME: &str = "Groupe « Coloc Belleville »";

const SAMPLE_STICKER_EMOJIS: [&str; 8] = ["😂", "🔥", "😭", "💀", "🤣", "😎", "🙏", "👀"];

/// Generates the seeded Android-format WhatsApp export text for the example discussion.
pub fn sample_text() -> String {
    let mut seed = 7_i64;
    let mut rnd = || -> f64 {
        seed = (seed * 16_807) % 2_147_483_647;
        (seed as f64) / 2_147_483_647.0
    };

    let people: [(&str, f64); 4] = [
        ("Inès", 50.0),
        ("Camille", 260.0),
        ("Théo", 520.0),
        ("Hugo", 1_900.0),
    ];
    let words: [&str; 24] = [
        "Mdr",
        "Ok",
        "Grave",
        "Ça marche",
        "Je suis en route",
        "Qui a pris mes clés ?",
        "😂😂",
        "Ce soir ?",
        "Ok",
        "Mdr",
        "Trop bien",
        "Vas-y",
        "<Médias omis>",
        "J'arrive dans 10 min",
        "Grave 🔥",
        "Qui fait les courses ?",
        "Ok",
        "Oui",
        "Mdr",
        "Bonne nuit 😴",
        "Merci !",
        "Quelqu'un a vu le chat ?",
        "🙏",
        "Ça marche",
    ];
    let files: [&str; 8] = [
        "STK-{date}-WA{idx:04}.webp",
        "IMG-{date}-WA{idx:04}.jpg",
        "STK-{date}-WA{idx:04}.webp",
        "PTT-{date}-WA{idx:04}.opus",
        "VID-{date}-WA{idx:04}.mp4",
        "IMG-{date}-WA{idx:04}.jpg",
        "PTT-{date}-WA{idx:04}.opus",
        "DOC-{date}-WA{idx:04}.pdf",
    ];
    let links: [&str; 4] = [
        "https://youtu.be/dQw4w9WgXcQ",
        "https://www.tiktok.com/@coloc/video/1",
        "https://www.youtube.com/watch?v=Belleville",
        "https://www.instagram.com/p/Coloc/",
    ];

    let mut emoji_only = 0usize;
    let mut spoken = 0usize;
    let mut shared = 0usize;
    let mut attached = 0usize;
    let mut written = 0usize;

    let mut out = Vec::new();
    out.push(
        "15/09/2026 18:02 - Les messages et les appels sont chiffrés de bout en bout.".to_string(),
    );

    let start_date = NaiveDate::from_ymd_opt(2026, 9, 15).expect("valid start date");
    let start = start_date.and_hms_opt(18, 0, 0).expect("valid hms");
    let mut t = start.and_utc().timestamp() as f64;
    let session_hours: [u32; 5] = [8, 12, 19, 21, 22];

    for day in 0..22_i64 {
        let sessions = 1 + (rnd() * 3.0) as usize;
        for _ in 0..sessions {
            let hour = session_hours[(rnd() * 5.0) as usize];
            let minute = (rnd() * 60.0) as u32;
            let begin = (start_date + Duration::days(day))
                .and_hms_opt(hour, minute, 0)
                .expect("valid begin")
                .and_utc()
                .timestamp() as f64;
            t = (t + 60.0).max(begin);
            let mut who = (rnd() * 4.0) as usize;
            let length = 4 + (rnd() * 16.0) as usize;
            for _ in 0..length {
                let d = DateTime::from_timestamp(t.floor() as i64, 0)
                    .expect("valid timestamp")
                    .naive_utc();
                let raw_word = words[(rnd() * (words.len() as f64)) as usize];
                let mut text = raw_word.to_string();
                let date_str = format!("{:04}{:02}{:02}", d.year(), d.month(), d.day());

                let mut handled = false;
                if matches!(
                    raw_word,
                    "Je suis en route" | "J'arrive dans 10 min" | "Bonne nuit 😴"
                ) {
                    spoken += 1;
                    if spoken.is_multiple_of(2) {
                        text = format!("PTT-{date_str}-WA{attached:04}.opus (fichier joint)");
                        attached += 1;
                        handled = true;
                    }
                }
                if !handled && raw_word == "Trop bien" {
                    shared += 1;
                    if shared.is_multiple_of(2) {
                        text.push(' ');
                        text.push_str(links[(shared / 2) % links.len()]);
                        handled = true;
                    }
                }
                if !handled && matches!(raw_word, "😂😂" | "🙏") {
                    emoji_only += 1;
                    if emoji_only.is_multiple_of(2) {
                        text = format!("STK-{date_str}-WA{attached:04}.webp (fichier joint)");
                        attached += 1;
                        handled = true;
                    }
                }
                if !handled && raw_word == "<Médias omis>" {
                    let tmpl = files[attached % files.len()];
                    let fname = tmpl
                        .replace("{date}", &date_str)
                        .replace("{idx:04}", &format!("{attached:04}"));
                    text = format!("{fname} (fichier joint)");
                    attached += 1;
                    handled = true;
                }
                if !handled {
                    written += 1;
                    if written.is_multiple_of(25) {
                        text.push_str(" <Ce message a été modifié>");
                    }
                }

                out.push(format!(
                    "{:02}/{:02}/{:04} {:02}:{:02} - {}: {text}",
                    d.day(),
                    d.month(),
                    d.year(),
                    d.hour(),
                    d.minute(),
                    people[who].0
                ));

                let mut next = who;
                if rnd() < 0.75 {
                    loop {
                        next = (rnd() * 4.0) as usize;
                        if next != who {
                            break;
                        }
                    }
                    t += people[next].1 * ((rnd() - 0.5) * 2.2).exp();
                } else {
                    t += 20.0 + rnd() * 90.0;
                }
                who = next;
            }
        }
    }

    out.join("\n")
}

/// Emoji mapping for the 8 synthetic sample stickers (`"sample0"`..`"sample7"`).
pub fn sample_sticker_emojis() -> HashMap<String, String> {
    SAMPLE_STICKER_EMOJIS
        .iter()
        .enumerate()
        .map(|(i, &e)| (format!("sample{i}"), e.to_string()))
        .collect()
}

/// Generates synthetic [`MediaScan`] attachments matching [`sample_text`].
pub fn sample_media(messages: &[ChatMessage]) -> MediaScan {
    let mut seed = 11_i64;
    let mut rnd = || -> f64 {
        seed = (seed * 16_807) % 2_147_483_647;
        (seed as f64) / 2_147_483_647.0
    };

    let mut files = HashMap::new();
    let mut photo_order: Vec<String> = Vec::new();
    let mut photos: HashMap<String, Vec<u8>> = HashMap::new();

    for m in messages {
        let Some(name) = m.file.as_deref() else {
            continue;
        };
        let file = match whatsapp_parser::file_kind(name) {
            Kind::Sticker => {
                let i = (rnd() * rnd() * (SAMPLE_STICKER_EMOJIS.len() as f64)) as usize;
                MediaFile {
                    name: name.to_string(),
                    bytes: 18_000 + (rnd() * 30_000.0) as i64,
                    seconds: None,
                    hash: Some(format!("sample{i}")),
                }
            }
            Kind::Voice => {
                let s = 5.0 + rnd() * rnd() * 110.0;
                MediaFile {
                    name: name.to_string(),
                    bytes: (s * 2_000.0) as i64,
                    seconds: Some(s),
                    hash: None,
                }
            }
            Kind::Video => {
                let s = 5.0 + rnd() * 50.0;
                MediaFile {
                    name: name.to_string(),
                    bytes: (s * 900_000.0) as i64,
                    seconds: Some(s),
                    hash: None,
                }
            }
            Kind::Photo => {
                let bmp = sample_photo_bmp(photos.len(), 96);
                if !photos.contains_key(name) {
                    photo_order.push(name.to_string());
                }
                photos.insert(name.to_string(), bmp);
                MediaFile {
                    name: name.to_string(),
                    bytes: 120_000 + (rnd() * 2_400_000.0) as i64,
                    seconds: None,
                    hash: None,
                }
            }
            _ => MediaFile {
                name: name.to_string(),
                bytes: 40_000 + (rnd() * 900_000.0) as i64,
                seconds: None,
                hash: None,
            },
        };
        files.insert(name.to_string(), file);
    }

    let keep_start = photo_order.len().saturating_sub(MediaScanner::PHOTOS_KEPT);
    let kept_photos: HashMap<String, Vec<u8>> = photo_order[keep_start..]
        .iter()
        .filter_map(|k| photos.remove(k).map(|v| (k.clone(), v)))
        .collect();

    MediaScan {
        files,
        sticker_images: HashMap::new(),
        photos: kept_photos,
    }
}

/// Computes the complete [`ChatStats`] for the example discussion (including synthetic media).
pub fn sample_stats() -> ChatStats {
    let text = sample_text();
    let messages = whatsapp_parser::parse(&text).expect("valid sample export");
    let media = sample_media(&messages);
    let emojis = sample_sticker_emojis();
    ChatStats::of_with_media(&messages, Some(&media), &emojis).expect("valid sample stats")
}

/// Generates a 24-bit uncompressed BMP landscape (`SamplePictures.photo`).
pub fn sample_photo_bmp(index: usize, size: usize) -> Vec<u8> {
    const SKIES: [[u32; 2]; 6] = [
        [0xFF8A5B, 0xFFD27A],
        [0x4B5BD6, 0xA9B8FF],
        [0x21A06A, 0xC8F2DA],
        [0xE2522E, 0x5A1E6E],
        [0x1D2A5C, 0xE0A526],
        [0x9B59B6, 0xF7C6D9],
    ];
    let [top, bottom] = SKIES[index % SKIES.len()];
    let sun_x = (size as f64) * (0.25 + 0.5 * (((index * 37) % 10) as f64) / 10.0);
    let mut pixels = vec![0u32; size * size];

    for y in 0..size {
        let t = (y as f64) / (size as f64);
        for x in 0..size {
            let hill = (size as f64) * (0.68 + 0.08 * (((x + index * 13) as f64) / 9.0).sin());
            let sun = ((x as f64) - sun_x).hypot((y as f64) - (size as f64) * 0.32)
                < (size as f64) * 0.11;
            pixels[y * size + x] = if (y as f64) > hill {
                mix_rgb(0x1B1410, bottom, 0.25)
            } else if sun {
                0xFFF4D6
            } else {
                mix_rgb(top, bottom, t)
            };
        }
    }
    encode_bmp(size, size, &pixels)
}

fn mix_rgb(a: u32, b: u32, t: f64) -> u32 {
    let ch = |shift: u32| -> u32 {
        let ca = f64::from((a >> shift) & 0xFF);
        let cb = f64::from((b >> shift) & 0xFF);
        let v = (ca * (1.0 - t) + cb * t) as i32;
        v.clamp(0, 255) as u32
    };
    (ch(16) << 16) | (ch(8) << 8) | ch(0)
}

fn encode_bmp(w: usize, h: usize, rgb: &[u32]) -> Vec<u8> {
    let row = (w * 3).div_ceil(4) * 4;
    let size = 54 + row * h;
    let mut out = vec![0u8; size];
    let put = |buf: &mut [u8], at: usize, v: u32, n: usize| {
        for i in 0..n {
            buf[at + i] = ((v >> (8 * i)) & 0xFF) as u8;
        }
    };
    out[0] = b'B';
    out[1] = b'M';
    put(&mut out, 2, size as u32, 4);
    put(&mut out, 10, 54, 4);
    put(&mut out, 14, 40, 4);
    put(&mut out, 18, w as u32, 4);
    put(&mut out, 22, h as u32, 4);
    put(&mut out, 26, 1, 2);
    put(&mut out, 28, 24, 2);
    put(&mut out, 34, (row * h) as u32, 4);
    for y in 0..h {
        let base = 54 + (h - 1 - y) * row;
        for x in 0..w {
            let c = rgb[y * w + x];
            out[base + x * 3] = (c & 0xFF) as u8;
            out[base + x * 3 + 1] = ((c >> 8) & 0xFF) as u8;
            out[base + x * 3 + 2] = ((c >> 16) & 0xFF) as u8;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::chat_stats::Gap;

    #[test]
    fn sample_matches_the_original_app() {
        let stats = sample_stats();
        let replies = stats.replies(Gap::DEFAULT);
        let podium: Vec<&str> = replies
            .podium()
            .into_iter()
            .map(|r| r.person.name.as_str())
            .collect();
        assert_eq!(vec!["Inès", "Camille", "Théo"], podium);
        assert_eq!("Hugo", replies.rows.last().unwrap().person.name);
        assert_eq!(4, stats.people.len());
        assert!(matches!(stats.refrains[0].label.as_str(), "Ok" | "Mdr"));
        assert!(!stats.emojis.is_empty());
        assert_eq!(23, stats.days); // 15 September to 7 October inclusive
    }

    #[test]
    fn sample_has_stickers_and_no_zero_seconds() {
        let s = sample_stats();
        assert!(s.stickers() > 0);
        assert!(s.to_the_minute);
        let r = s.replies(Gap::DEFAULT);
        assert!(r.all.iter().all(|&x| x != 0));
        assert!(r.rows.iter().all(|row| row.average.unwrap_or(1.0) > 0.0));
    }

    #[test]
    fn samples_have_media() {
        let s = sample_stats();
        let media = s.media.as_ref().unwrap();
        assert!(media.stickers.len() >= 3);
        assert!(media.stickers[0].emoji.is_some());
        assert!(media.voice_seconds > 0.0);
        assert!(!media.photos.is_empty());
        assert!(s.periods.len() >= 3);
        assert!(s.weekly());
    }
}
