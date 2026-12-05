//! WhatsApp export media scanner, Ogg/MP4 duration headers, per-person media statistics,
//! and pure ZIP/text export reader mirroring `ChatMedia.kt`, `ChatMediaStats.kt`, and
//! the pure non-SAF parts of `ChatExport.kt`.

use std::collections::{BTreeMap, HashMap, HashSet};
use std::io::{self, Cursor, Read, Seek, SeekFrom};
use std::sync::OnceLock;

use gulp_foundation::{fmt, GulpError};
use regex::Regex;
use serde::{Deserialize, Serialize};
use thiserror::Error;
use zip::ZipArchive;

use crate::chat_sample;
use crate::chat_stats::ChatStats;
use crate::whatsapp_parser::{self, ChatMessage, Kind, TimeZone};

/// Largest discussion text accepted (40 MiB).
pub const MAX_TEXT_BYTES: u64 = 40 * 1024 * 1024;

pub const NOT_WHATSAPP: &str = "Je n'ai pas reconnu d'export WhatsApp dans ce fichier. Vérifie qu'il s'agit bien du .txt exporté (ou le .zip), avec ou sans médias.";
pub const NO_TXT_IN_ZIP: &str = "Ce .zip ne contient pas de fichier .txt de discussion.";
pub const BAD_ZIP: &str = "Ce .zip est abîmé ou refusé par Android. Dézippe-le et choisis le fichier .txt qu'il contient.";
pub const TOO_BIG: &str = "Discussion trop longue : 40 Mo de texte au maximum.";

/// User-facing export reading error matching `ChatExport.ExportError`.
#[derive(Debug, Clone, PartialEq, Eq, Error)]
#[error("{message}")]
pub struct ExportError {
    pub message: String,
}

impl ExportError {
    pub fn new(message: impl Into<String>) -> Self {
        Self {
            message: message.into(),
        }
    }
}

impl From<ExportError> for GulpError {
    fn from(err: ExportError) -> Self {
        GulpError::ParseError(err.message)
    }
}

/// Screen phase produced when analysing a WhatsApp export (`ChatPhase` in Kotlin).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub enum ChatPhase {
    Idle,
    Loading,
    Ready {
        stats: Box<ChatStats>,
        name: String,
        sample: bool,
    },
    Failed {
        message: String,
    },
}

/// Decoded discussion text and scanned media files from an export `.txt` or `.zip`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChatExportData {
    pub text: String,
    pub media: MediaScan,
}

/// One media file scanned from an export `.zip`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaFile {
    pub name: String,
    pub bytes: i64,
    pub seconds: Option<f64>,
    pub hash: Option<String>,
}

/// Collected media files, deduplicated sticker images, and newest gallery photos from a `.zip`.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct MediaScan {
    pub files: HashMap<String, MediaFile>,
    pub sticker_images: HashMap<String, Vec<u8>>,
    pub photos: HashMap<String, Vec<u8>>,
}

impl MediaScan {
    pub fn empty() -> Self {
        Self::default()
    }

    pub fn is_empty(&self) -> bool {
        self.files.is_empty()
    }
}

/// Streams media entries of a `.zip` one by one and extracts sizes, durations, sticker hashes,
/// and the newest photo bytes without writing anything to storage.
pub struct MediaScanner {
    photos_kept: usize,
    max_photo_bytes: usize,
    max_sticker_bytes: usize,
    max_sticker_total: usize,
    files: HashMap<String, MediaFile>,
    stickers: HashMap<String, Vec<u8>>,
    sticker_total: usize,
    photos: BTreeMap<String, Vec<u8>>,
}

impl Default for MediaScanner {
    fn default() -> Self {
        Self::new()
    }
}

impl MediaScanner {
    pub const PHOTOS_KEPT: usize = 6;
    pub const DEFAULT_MAX_PHOTO_BYTES: usize = 4 * 1024 * 1024;
    pub const DEFAULT_MAX_STICKER_BYTES: usize = 1024 * 1024;
    pub const DEFAULT_MAX_STICKER_TOTAL: usize = 40 * 1024 * 1024;

    pub fn new() -> Self {
        Self::with_limits(
            Self::PHOTOS_KEPT,
            Self::DEFAULT_MAX_PHOTO_BYTES,
            Self::DEFAULT_MAX_STICKER_BYTES,
            Self::DEFAULT_MAX_STICKER_TOTAL,
        )
    }

    pub fn with_limits(
        photos_kept: usize,
        max_photo_bytes: usize,
        max_sticker_bytes: usize,
        max_sticker_total: usize,
    ) -> Self {
        Self {
            photos_kept,
            max_photo_bytes,
            max_sticker_bytes,
            max_sticker_total,
            files: HashMap::new(),
            stickers: HashMap::new(),
            sticker_total: 0,
            photos: BTreeMap::new(),
        }
    }

    /// Scans one `.zip` entry stream (`entry_name` is stripped to its basename).
    pub fn add<R: Read>(&mut self, entry_name: &str, reader: R) {
        let after_slash = entry_name.rsplit('/').next().unwrap_or(entry_name);
        let name = after_slash.rsplit('\\').next().unwrap_or(after_slash);
        if name.is_empty() {
            return;
        }
        let mut counting = CountingReader::new(reader);
        let kind = whatsapp_parser::file_kind(name);
        let mut seconds: Option<f64> = None;
        let mut hash: Option<String> = None;
        let lower = name.to_ascii_lowercase();

        match kind {
            Kind::Sticker => {
                if let Some(bytes) = read_capped_opt(&mut counting, self.max_sticker_bytes) {
                    let fp = Self::fingerprint(&bytes);
                    if !self.stickers.contains_key(&fp)
                        && self.sticker_total + bytes.len() <= self.max_sticker_total
                    {
                        self.sticker_total += bytes.len();
                        self.stickers.insert(fp.clone(), bytes);
                    }
                    hash = Some(fp);
                }
            }
            Kind::Voice => {
                seconds = if lower.ends_with(".opus") || lower.ends_with(".ogg") {
                    ogg_duration(&mut counting)
                } else {
                    mp4_duration(&mut counting)
                };
            }
            Kind::Audio => {
                seconds = if lower.ends_with(".opus") || lower.ends_with(".ogg") {
                    ogg_duration(&mut counting)
                } else if is_mp4(&lower) {
                    mp4_duration(&mut counting)
                } else {
                    None
                };
            }
            Kind::Video | Kind::Gif => {
                seconds = if is_mp4(&lower) {
                    mp4_duration(&mut counting)
                } else {
                    None
                };
            }
            Kind::Photo => {
                let worth = self.photos_kept > 0
                    && (self.photos.len() < self.photos_kept
                        || self
                            .photos
                            .keys()
                            .next()
                            .is_some_and(|first| name > first.as_str()));
                if worth {
                    if let Some(bytes) = read_capped_opt(&mut counting, self.max_photo_bytes) {
                        self.photos.insert(name.to_string(), bytes);
                        if self.photos.len() > self.photos_kept {
                            self.photos.pop_first();
                        }
                    }
                }
            }
            _ => {}
        }

        counting.drain();
        let valid_seconds = seconds.filter(|&s| s > 0.0 && s < (48 * 3_600) as f64);
        self.files.insert(
            name.to_string(),
            MediaFile {
                name: name.to_string(),
                bytes: counting.count as i64,
                seconds: valid_seconds,
                hash,
            },
        );
    }

    /// Consumes or snapshots the accumulated scan results.
    pub fn result(&self) -> MediaScan {
        MediaScan {
            files: self.files.clone(),
            sticker_images: self.stickers.clone(),
            photos: self
                .photos
                .iter()
                .map(|(k, v)| (k.clone(), v.clone()))
                .collect(),
        }
    }

    /// First 16 lowercase hex digits of the SHA-1 digest (matches Kotlin `MediaScanner.fingerprint`).
    pub fn fingerprint(bytes: &[u8]) -> String {
        let digest = sha1(bytes);
        let mut out = String::with_capacity(16);
        for &b in &digest[..8] {
            out.push_str(&format!("{b:02x}"));
        }
        out
    }
}

fn is_mp4(lower_name: &str) -> bool {
    lower_name.ends_with(".mp4")
        || lower_name.ends_with(".m4a")
        || lower_name.ends_with(".mov")
        || lower_name.ends_with(".3gp")
        || lower_name.ends_with(".aac")
}

fn read_capped_opt<R: Read>(reader: &mut R, max: usize) -> Option<Vec<u8>> {
    let mut out = Vec::new();
    let mut buf = [0u8; 16 * 1024];
    loop {
        let n = reader.read(&mut buf).ok()?;
        if n == 0 {
            return Some(out);
        }
        if out.len() + n > max {
            return None;
        }
        out.extend_from_slice(&buf[..n]);
    }
}

struct CountingReader<R> {
    inner: R,
    count: u64,
}

impl<R: Read> CountingReader<R> {
    fn new(inner: R) -> Self {
        Self { inner, count: 0 }
    }

    fn drain(&mut self) {
        let mut buf = [0u8; 64 * 1024];
        loop {
            match self.read(&mut buf) {
                Ok(0) | Err(_) => break,
                Ok(_) => {}
            }
        }
    }
}

impl<R: Read> Read for CountingReader<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        let n = self.inner.read(buf)?;
        self.count += n as u64;
        Ok(n)
    }
}

/// Reads the duration (in seconds) of an Ogg Opus / Vorbis audio stream from page headers.
pub fn ogg_duration<R: Read>(mut reader: R) -> Option<f64> {
    let mut header = [0u8; 27];
    let mut pre_skip = 0_i64;
    let mut rate = 48_000.0_f64;
    let mut last = -1_i64;
    let mut first = true;

    loop {
        if !read_fully(&mut reader, &mut header) {
            break;
        }
        if &header[0..4] != b"OggS" {
            break;
        }
        let granule = i64::from_le_bytes(header[6..14].try_into().ok()?);
        let seg_count = header[26] as usize;
        let mut segments = vec![0u8; seg_count];
        if !read_fully(&mut reader, &mut segments) {
            break;
        }
        let body_len: usize = segments.iter().map(|&b| b as usize).sum();
        if first {
            let mut body = vec![0u8; body_len];
            if !read_fully(&mut reader, &mut body) {
                break;
            }
            if body.len() >= 12 && &body[0..8] == b"OpusHead" {
                pre_skip = i64::from(u16::from_le_bytes([body[10], body[11]]));
            } else if body.len() >= 16 && &body[1..7] == b"vorbis" {
                let r = f64::from(u32::from_le_bytes(body[12..16].try_into().ok()?));
                if r > 0.0 {
                    rate = r;
                }
            }
            first = false;
        } else if !skip_fully(&mut reader, body_len as u64) {
            break;
        }
        if granule != -1 && granule > 0 {
            last = granule;
        }
    }

    if last > 0 {
        Some(((last - pre_skip).max(0) as f64) / rate)
    } else {
        None
    }
}

/// Reads the duration (in seconds) of an MP4 / MOV / M4A stream from `moov -> mvhd`.
pub fn mp4_duration<R: Read>(mut reader: R) -> Option<f64> {
    let mut head = [0u8; 8];
    let mut in_moov = false;
    let mut left = i128::MAX;

    loop {
        if !read_fully(&mut reader, &mut head) {
            return None;
        }
        let mut size = u64::from(u32::from_be_bytes([head[0], head[1], head[2], head[3]]));
        let box_type = &head[4..8];
        let mut header_size = 8_u64;
        if size == 1 {
            let mut large = [0u8; 8];
            if !read_fully(&mut reader, &mut large) {
                return None;
            }
            size = u64::from_be_bytes(large);
            header_size = 16;
        } else if size == 0 {
            size = u64::MAX;
        }
        if size < header_size {
            return None;
        }
        if in_moov {
            left -= i128::from(size);
        }
        if box_type == b"moov" {
            in_moov = true;
            left = i128::from(size - header_size);
        } else if box_type == b"mvhd" && in_moov {
            let body_len = (size - header_size).min(120) as usize;
            let mut body = vec![0u8; body_len];
            if !read_fully(&mut reader, &mut body) || body.is_empty() {
                return None;
            }
            let version = body[0];
            let (scale, duration) = if version == 1 {
                if body.len() < 32 {
                    return None;
                }
                let s = i64::from(u32::from_be_bytes(body[20..24].try_into().ok()?));
                let d = i64::from_be_bytes(body[24..32].try_into().ok()?);
                (s, d)
            } else {
                if body.len() < 20 {
                    return None;
                }
                let s = i64::from(u32::from_be_bytes(body[12..16].try_into().ok()?));
                let d = i64::from(u32::from_be_bytes(body[16..20].try_into().ok()?));
                (s, d)
            };
            return if scale > 0 && duration > 0 {
                Some((duration as f64) / (scale as f64))
            } else {
                None
            };
        } else {
            if size == u64::MAX {
                return None;
            }
            if !skip_fully(&mut reader, size - header_size) {
                return None;
            }
        }
        if in_moov && left <= 0 {
            return None;
        }
    }
}

fn read_fully<R: Read>(reader: &mut R, buf: &mut [u8]) -> bool {
    let mut off = 0usize;
    while off < buf.len() {
        match reader.read(&mut buf[off..]) {
            Ok(0) | Err(_) => return false,
            Ok(n) => off += n,
        }
    }
    true
}

fn skip_fully<R: Read>(reader: &mut R, mut count: u64) -> bool {
    let mut buf = [0u8; 64 * 1024];
    while count > 0 {
        let to_read = (count.min(buf.len() as u64)) as usize;
        match reader.read(&mut buf[..to_read]) {
            Ok(0) | Err(_) => return false,
            Ok(n) => count -= n as u64,
        }
    }
    true
}

/// Pure-Rust SHA-1 (RFC 3174) for sticker fingerprinting matching Kotlin's `MessageDigest("SHA-1")`.
fn sha1(data: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xEFCD_AB89;
    let mut h2: u32 = 0x98BA_DCFE;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xC3D2_E1F0;

    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut padded = Vec::with_capacity(data.len() + 72);
    padded.extend_from_slice(data);
    padded.push(0x80);
    while padded.len() % 64 != 56 {
        padded.push(0);
    }
    padded.extend_from_slice(&bit_len.to_be_bytes());

    for chunk in padded.chunks_exact(64) {
        let mut w = [0u32; 80];
        for (i, word) in chunk.chunks_exact(4).enumerate() {
            w[i] = u32::from_be_bytes([word[0], word[1], word[2], word[3]]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }

        let (mut a, mut b, mut c, mut d, mut e) = (h0, h1, h2, h3, h4);
        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999_u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1_u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDC_u32),
                _ => (b ^ c ^ d, 0xCA62_C1D6_u32),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }
        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0u8; 20];
    out[0..4].copy_from_slice(&h0.to_be_bytes());
    out[4..8].copy_from_slice(&h1.to_be_bytes());
    out[8..12].copy_from_slice(&h2.to_be_bytes());
    out[12..16].copy_from_slice(&h3.to_be_bytes());
    out[16..20].copy_from_slice(&h4.to_be_bytes());
    out
}

// ---------------------------------------------------------------------------
// MediaStats (mirrors ChatMediaStats.kt)
// ---------------------------------------------------------------------------

/// One person's media breakdown across [`Kind`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PersonMedia {
    pub name: String,
    pub bytes: [i64; Kind::COUNT],
    pub files: [usize; Kind::COUNT],
    pub voice_seconds: f64,
    pub voice_count: usize,
    pub longest_voice: f64,
    pub video_seconds: f64,
    pub favorite_sticker: Option<String>,
    pub favorite_sticker_count: usize,
}

impl PersonMedia {
    pub fn total_bytes(&self) -> i64 {
        self.bytes.iter().sum()
    }

    pub fn bytes_of(&self, kind: Kind) -> i64 {
        self.bytes[kind.as_index()]
    }

    pub fn files_of(&self, kind: Kind) -> usize {
        self.files[kind.as_index()]
    }

    pub fn average_voice(&self) -> Option<f64> {
        if self.voice_count == 0 {
            None
        } else {
            Some(self.voice_seconds / (self.voice_count as f64))
        }
    }
}

/// One sticker (deduplicated by file fingerprint) and its usage statistics.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StickerUse {
    pub hash: String,
    pub count: usize,
    pub top_person: String,
    pub top_count: usize,
    pub people: usize,
    pub image: Option<Vec<u8>>,
    pub emoji: Option<String>,
}

/// A media record held by one person (duration in seconds or size in bytes).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaRecord {
    pub person: String,
    pub value: f64,
    pub name: Option<String>,
}

/// Joined media statistics for a WhatsApp export "with media".
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MediaStats {
    pub people: Vec<PersonMedia>,
    pub stickers: Vec<StickerUse>,
    pub voice_seconds: f64,
    pub voice_count: usize,
    pub longest_voice: Option<MediaRecord>,
    pub video_seconds: f64,
    pub video_count: usize,
    pub longest_video: Option<MediaRecord>,
    pub documents: Vec<(String, usize)>,
    pub biggest_document: Option<MediaRecord>,
    pub photos: Vec<Vec<u8>>,
    pub found: usize,
    pub missing: usize,
}

impl MediaStats {
    pub fn total_bytes(&self) -> i64 {
        self.people.iter().map(PersonMedia::total_bytes).sum()
    }

    pub fn sticker_sends(&self) -> usize {
        self.stickers.iter().map(|s| s.count).sum()
    }

    pub fn of_name(&self, name: &str) -> Option<&PersonMedia> {
        self.people.iter().find(|p| p.name == name)
    }

    /// Joins `scan` to the `messages` referencing its files; returns `None` if no file matches.
    pub fn of(
        messages: &[ChatMessage],
        order: &[String],
        scan: &MediaScan,
        emojis: &HashMap<String, String>,
    ) -> Option<Self> {
        if scan.is_empty() {
            return None;
        }

        struct Acc {
            name: String,
            bytes: [i64; Kind::COUNT],
            files: [usize; Kind::COUNT],
            voice: f64,
            voices: usize,
            longest_voice: f64,
            video: f64,
            sticker_order: Vec<String>,
            stickers: HashMap<String, usize>,
        }

        impl Acc {
            fn new(name: String) -> Self {
                Self {
                    name,
                    bytes: [0; Kind::COUNT],
                    files: [0; Kind::COUNT],
                    voice: 0.0,
                    voices: 0,
                    longest_voice: 0.0,
                    video: 0.0,
                    sticker_order: Vec::new(),
                    stickers: HashMap::new(),
                }
            }

            fn add_sticker(&mut self, hash: &str) {
                if !self.stickers.contains_key(hash) {
                    self.sticker_order.push(hash.to_string());
                }
                *self.stickers.entry(hash.to_string()).or_insert(0) += 1;
            }
        }

        let mut accs: Vec<Acc> = Vec::with_capacity(order.len());
        let mut acc_idx: HashMap<String, usize> = HashMap::with_capacity(order.len());
        for name in order {
            if !acc_idx.contains_key(name) {
                acc_idx.insert(name.clone(), accs.len());
                accs.push(Acc::new(name.clone()));
            }
        }

        struct StickerCounts {
            hash: String,
            person_order: Vec<String>,
            per_person: HashMap<String, usize>,
        }

        let mut sticker_list: Vec<StickerCounts> = Vec::new();
        let mut sticker_idx: HashMap<String, usize> = HashMap::new();
        let mut doc_order: Vec<String> = Vec::new();
        let mut docs: HashMap<String, usize> = HashMap::new();

        let mut voice_total = 0.0_f64;
        let mut voice_count = 0usize;
        let mut longest_voice: Option<MediaRecord> = None;
        let mut video_total = 0.0_f64;
        let mut video_count = 0usize;
        let mut longest_video: Option<MediaRecord> = None;
        let mut biggest_doc: Option<MediaRecord> = None;
        let mut found = 0usize;
        let mut missing = 0usize;
        let mut photo_names: Vec<String> = Vec::new();

        for m in messages {
            let Some(name) = m.file.as_deref() else {
                continue;
            };
            let Some(f) = scan.files.get(name) else {
                missing += 1;
                continue;
            };
            found += 1;
            let idx = match acc_idx.get(&m.author) {
                Some(&i) => i,
                None => {
                    let i = accs.len();
                    acc_idx.insert(m.author.clone(), i);
                    accs.push(Acc::new(m.author.clone()));
                    i
                }
            };
            let kind = if m.kind == Kind::Media {
                whatsapp_parser::file_kind(name)
            } else {
                m.kind
            };
            let a = &mut accs[idx];
            a.bytes[kind.as_index()] += f.bytes;
            a.files[kind.as_index()] += 1;

            match kind {
                Kind::Voice => {
                    if let Some(s) = f.seconds {
                        a.voice += s;
                        a.voices += 1;
                        if s > a.longest_voice {
                            a.longest_voice = s;
                        }
                        voice_total += s;
                        voice_count += 1;
                        if s > longest_voice.as_ref().map_or(0.0, |r| r.value) {
                            longest_voice = Some(MediaRecord {
                                person: m.author.clone(),
                                value: s,
                                name: Some(name.to_string()),
                            });
                        }
                    }
                }
                Kind::Video => {
                    if let Some(s) = f.seconds {
                        a.video += s;
                        video_total += s;
                        video_count += 1;
                        if s > longest_video.as_ref().map_or(0.0, |r| r.value) {
                            longest_video = Some(MediaRecord {
                                person: m.author.clone(),
                                value: s,
                                name: Some(name.to_string()),
                            });
                        }
                    }
                }
                Kind::Sticker => {
                    if let Some(ref h) = f.hash {
                        a.add_sticker(h);
                        let s_idx = match sticker_idx.get(h) {
                            Some(&i) => i,
                            None => {
                                let i = sticker_list.len();
                                sticker_idx.insert(h.clone(), i);
                                sticker_list.push(StickerCounts {
                                    hash: h.clone(),
                                    person_order: Vec::new(),
                                    per_person: HashMap::new(),
                                });
                                i
                            }
                        };
                        let sc = &mut sticker_list[s_idx];
                        if !sc.per_person.contains_key(&m.author) {
                            sc.person_order.push(m.author.clone());
                        }
                        *sc.per_person.entry(m.author.clone()).or_insert(0) += 1;
                    }
                }
                Kind::Document => {
                    let doc_type = Self::document_type(name);
                    if !docs.contains_key(&doc_type) {
                        doc_order.push(doc_type.clone());
                    }
                    *docs.entry(doc_type).or_insert(0) += 1;
                    if (f.bytes as f64) > biggest_doc.as_ref().map_or(-1.0, |r| r.value) {
                        biggest_doc = Some(MediaRecord {
                            person: m.author.clone(),
                            value: f.bytes as f64,
                            name: Some(name.to_string()),
                        });
                    }
                }
                Kind::Photo if scan.photos.contains_key(name) => {
                    photo_names.push(name.to_string());
                }
                _ => {}
            }
        }

        if found == 0 {
            return None;
        }

        let mut stickers: Vec<StickerUse> = sticker_list
            .into_iter()
            .map(|sc| {
                let mut total = 0usize;
                let mut top_person = String::new();
                let mut top_count = 0usize;
                for person in &sc.person_order {
                    let count = sc.per_person[person];
                    total += count;
                    if count > top_count {
                        top_count = count;
                        top_person = person.clone();
                    }
                }
                StickerUse {
                    image: scan.sticker_images.get(&sc.hash).cloned(),
                    emoji: emojis.get(&sc.hash).cloned(),
                    hash: sc.hash,
                    count: total,
                    top_person,
                    top_count,
                    people: sc.per_person.len(),
                }
            })
            .collect();
        stickers.sort_by_key(|a| std::cmp::Reverse(a.count));

        let people: Vec<PersonMedia> = accs
            .into_iter()
            .map(|a| {
                let mut fav_hash: Option<String> = None;
                let mut fav_count = 0usize;
                for h in &a.sticker_order {
                    let c = a.stickers[h];
                    if c > fav_count {
                        fav_count = c;
                        fav_hash = Some(h.clone());
                    }
                }
                PersonMedia {
                    name: a.name,
                    bytes: a.bytes,
                    files: a.files,
                    voice_seconds: a.voice,
                    voice_count: a.voices,
                    longest_voice: a.longest_voice,
                    video_seconds: a.video,
                    favorite_sticker: fav_hash,
                    favorite_sticker_count: fav_count,
                }
            })
            .collect();

        let mut documents: Vec<(String, usize)> = doc_order
            .into_iter()
            .map(|t| (t.clone(), docs[&t]))
            .collect();
        documents.sort_by_key(|a| std::cmp::Reverse(a.1));

        let mut seen_photos = HashSet::new();
        let mut photos = Vec::new();
        for name in photo_names.into_iter().rev() {
            if seen_photos.insert(name.clone()) {
                if let Some(bytes) = scan.photos.get(&name) {
                    photos.push(bytes.clone());
                    if photos.len() >= MediaScanner::PHOTOS_KEPT {
                        break;
                    }
                }
            }
        }

        Some(Self {
            people,
            stickers,
            voice_seconds: voice_total,
            voice_count,
            longest_voice,
            video_seconds: video_total,
            video_count,
            longest_video,
            documents,
            biggest_document: biggest_doc,
            photos,
            found,
            missing,
        })
    }

    /// Document label (`"PDF"`, `"Word"`, `"Excel"`…) from a file name.
    pub fn document_type(name: &str) -> String {
        let ext_raw = name.rsplit_once('.').map_or("", |(_, e)| e);
        match ext_raw.to_ascii_lowercase().as_str() {
            "pdf" => "PDF".to_string(),
            "doc" | "docx" | "odt" | "rtf" => "Word".to_string(),
            "xls" | "xlsx" | "ods" | "csv" => "Excel".to_string(),
            "ppt" | "pptx" | "odp" => "PowerPoint".to_string(),
            "txt" | "md" => "Texte".to_string(),
            "zip" | "rar" | "7z" => "Archive".to_string(),
            "apk" => "Appli".to_string(),
            "" => "Autre".to_string(),
            _ => ext_raw.to_uppercase().chars().take(5).collect(),
        }
    }
}

/// Binary-kibibyte French weight label (`"1,2 Go"`, `"34 Mo"`, `"3,5 Mo"`, `"820 Ko"`).
pub fn weight(bytes: i64) -> String {
    let kb = (bytes as f64) / 1024.0;
    if kb < 1.0 {
        format!("{bytes} o")
    } else if kb < 1024.0 {
        format!("{} Ko", kb as i64)
    } else if kb < 1024.0 * 1024.0 {
        let mb = kb / 1024.0;
        if mb < 10.0 {
            format!("{} Mo", fmt::french_decimal(mb, 1))
        } else {
            format!("{} Mo", mb as i64)
        }
    } else {
        format!("{} Go", fmt::french_decimal(kb / 1024.0 / 1024.0, 1))
    }
}

// ---------------------------------------------------------------------------
// Pure ZIP/text export reading & analysis (mirrors non-SAF ChatExport.kt)
// ---------------------------------------------------------------------------

fn preferred_txt_regex() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"(?i)_chat\.txt$|discussion|whatsapp chat|chat de whatsapp")
            .expect("valid PREFERRED regex")
    })
}

/// Reads an export `.txt` or `.zip` from a seekable reader, applying `shrink` to kept photos.
pub fn read_export<R, F>(
    mut reader: R,
    max_bytes: u64,
    shrink: F,
) -> Result<ChatExportData, ExportError>
where
    R: Read + Seek,
    F: Fn(&[u8]) -> Option<Vec<u8>>,
{
    let mut head = [0u8; 4];
    let n = read_up_to(&mut reader, &mut head).map_err(|e| ExportError::new(e.to_string()))?;
    reader
        .seek(SeekFrom::Start(0))
        .map_err(|e| ExportError::new(e.to_string()))?;

    let is_zip = n == 4 && head == [0x50, 0x4B, 0x03, 0x04];
    if is_zip {
        read_zip_export(reader, max_bytes, shrink)
    } else {
        let bytes = read_capped_exact(&mut reader, max_bytes)?;
        Ok(ChatExportData {
            text: decode_text(&bytes),
            media: MediaScan::empty(),
        })
    }
}

/// Reads an export `.txt` or `.zip` directly from an in-memory byte slice.
pub fn read_export_bytes(bytes: &[u8]) -> Result<ChatExportData, ExportError> {
    read_export(Cursor::new(bytes), MAX_TEXT_BYTES, |b| Some(b.to_vec()))
}

/// Reads an export `.txt` or `.zip` from bytes with a custom text byte cap.
pub fn read_export_bytes_capped(
    bytes: &[u8],
    max_bytes: u64,
) -> Result<ChatExportData, ExportError> {
    read_export(Cursor::new(bytes), max_bytes, |b| Some(b.to_vec()))
}

/// Reads only the chat discussion text from a `.txt` or `.zip` stream.
pub fn read_text<R: Read + Seek>(reader: R, max_bytes: u64) -> Result<String, ExportError> {
    Ok(read_export(reader, max_bytes, |b| Some(b.to_vec()))?.text)
}

/// Convenience wrapper reading only the discussion text from bytes.
pub fn read_text_bytes(bytes: &[u8], max_bytes: u64) -> Result<String, ExportError> {
    read_text(Cursor::new(bytes), max_bytes)
}

fn read_zip_export<R, F>(
    reader: R,
    max_bytes: u64,
    shrink: F,
) -> Result<ChatExportData, ExportError>
where
    R: Read + Seek,
    F: Fn(&[u8]) -> Option<Vec<u8>>,
{
    let mut archive = ZipArchive::new(reader).map_err(|_| ExportError::new(BAD_ZIP))?;
    let preferred_re = preferred_txt_regex();
    let mut chat: Option<Vec<u8>> = None;
    let mut fallback: Option<Vec<u8>> = None;
    let mut scanner = MediaScanner::new();

    for i in 0..archive.len() {
        let mut entry = match archive.by_index(i) {
            Ok(e) => e,
            Err(_) => continue,
        };
        if entry.is_dir() {
            continue;
        }
        let full_name = entry.name().map(|n| n.into_owned()).unwrap_or_default();
        let name = full_name.rsplit('/').next().unwrap_or(&full_name);
        if name.to_ascii_lowercase().ends_with(".txt") && chat.is_none() {
            let bytes = read_capped_exact(&mut entry, max_bytes)?;
            if preferred_re.is_match(name) {
                chat = Some(bytes);
            } else if fallback.is_none() {
                fallback = Some(bytes);
            }
        } else {
            scanner.add(name, &mut entry);
        }
    }

    let text_bytes = chat
        .or(fallback)
        .ok_or_else(|| ExportError::new(NO_TXT_IN_ZIP))?;
    let scan = scanner.result();
    let photos = scan
        .photos
        .into_iter()
        .filter_map(|(k, v)| shrink(&v).map(|shrunk| (k, shrunk)))
        .collect();
    Ok(ChatExportData {
        text: decode_text(&text_bytes),
        media: MediaScan {
            files: scan.files,
            sticker_images: scan.sticker_images,
            photos,
        },
    })
}

fn read_up_to<R: Read>(reader: &mut R, buf: &mut [u8]) -> io::Result<usize> {
    let mut total = 0usize;
    while total < buf.len() {
        let n = reader.read(&mut buf[total..])?;
        if n == 0 {
            break;
        }
        total += n;
    }
    Ok(total)
}

fn read_capped_exact<R: Read>(reader: &mut R, max_bytes: u64) -> Result<Vec<u8>, ExportError> {
    let mut out = Vec::new();
    let mut buf = [0u8; 64 * 1024];
    let mut total = 0_u64;
    loop {
        let n = reader
            .read(&mut buf)
            .map_err(|e| ExportError::new(e.to_string()))?;
        if n == 0 {
            break;
        }
        total += n as u64;
        if total > max_bytes {
            return Err(ExportError::new(TOO_BIG));
        }
        out.extend_from_slice(&buf[..n]);
    }
    Ok(out)
}

/// Decodes UTF-8 (with or without BOM) or UTF-16LE/BE when a UTF-16 BOM is present.
pub fn decode_text(bytes: &[u8]) -> String {
    if bytes.len() >= 2 && bytes[0] == 0xFF && bytes[1] == 0xFE {
        let units: Vec<u16> = bytes[2..]
            .chunks_exact(2)
            .map(|c| u16::from_le_bytes([c[0], c[1]]))
            .collect();
        String::from_utf16_lossy(&units)
    } else if bytes.len() >= 2 && bytes[0] == 0xFE && bytes[1] == 0xFF {
        let units: Vec<u16> = bytes[2..]
            .chunks_exact(2)
            .map(|c| u16::from_be_bytes([c[0], c[1]]))
            .collect();
        String::from_utf16_lossy(&units)
    } else {
        String::from_utf8_lossy(bytes).into_owned()
    }
}

/// Analyses discussion text and optional media scan into a [`ChatPhase`].
pub fn analyse(
    text: &str,
    file_name: Option<&str>,
    media: Option<&MediaScan>,
    zone: Option<&TimeZone>,
) -> ChatPhase {
    let Some(messages) = whatsapp_parser::parse_with_zone(text, zone) else {
        return ChatPhase::Failed {
            message: NOT_WHATSAPP.to_string(),
        };
    };
    if messages.len() < 2 {
        return ChatPhase::Failed {
            message: NOT_WHATSAPP.to_string(),
        };
    }
    let non_empty_media = media.filter(|m| !m.is_empty());
    let empty_emojis = HashMap::new();
    match ChatStats::of_with_media(&messages, non_empty_media, &empty_emojis) {
        Ok(stats) => ChatPhase::Ready {
            stats: Box::new(stats),
            name: whatsapp_parser::nice_name(file_name),
            sample: false,
        },
        Err(err) => ChatPhase::Failed {
            message: err.to_string(),
        },
    }
}

/// Returns the built-in sample discussion phase (`ChatExport.sample()`).
pub fn sample_phase() -> ChatPhase {
    ChatPhase::Ready {
        stats: Box::new(chat_sample::sample_stats()),
        name: chat_sample::SAMPLE_NAME.to_string(),
        sample: true,
    }
}

#[cfg(test)]
mod tests {
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    use super::*;

    /// Ogg Opus fixture: OpusHead (pre-skip 312), then audio pages ending at `samples` (48 kHz).
    fn opus(samples: i64, pages: i64) -> Vec<u8> {
        let mut out = Vec::new();
        let mut page = |granule: i64, body: &[u8]| {
            let mut h = [0u8; 27];
            h[0..4].copy_from_slice(b"OggS");
            h[6..14].copy_from_slice(&granule.to_le_bytes());
            h[26] = 1;
            out.extend_from_slice(&h);
            out.push(body.len() as u8);
            out.extend_from_slice(body);
        };
        let mut head = [0u8; 19];
        head[0..8].copy_from_slice(b"OpusHead");
        head[10] = (312 & 0xFF) as u8;
        head[11] = (312 >> 8) as u8;
        page(0, &head);
        let payload: Vec<u8> = (0u8..200).collect();
        for p in 1..=pages {
            page(312 + samples * p / pages, &payload);
        }
        out
    }

    /// MP4 fixture whose `mdat` precedes `moov -> mvhd` (timescale 600).
    fn mp4(seconds: i64, version: u8) -> Vec<u8> {
        let make_box = |box_type: &[u8; 4], body: &[u8]| -> Vec<u8> {
            let mut b = Vec::with_capacity(body.len() + 8);
            let size = (body.len() + 8) as u32;
            b.extend_from_slice(&size.to_be_bytes());
            b.extend_from_slice(box_type);
            b.extend_from_slice(body);
            b
        };
        let mut out = Vec::new();
        out.extend_from_slice(&make_box(b"ftyp", b"isom0000"));
        out.extend_from_slice(&make_box(b"mdat", &vec![0u8; 5_000]));
        let mut mvhd = Vec::new();
        if version == 1 {
            mvhd.extend_from_slice(&[1, 0, 0, 0]);
            mvhd.extend_from_slice(&0_u64.to_be_bytes());
            mvhd.extend_from_slice(&0_u64.to_be_bytes());
            mvhd.extend_from_slice(&600_u32.to_be_bytes());
            mvhd.extend_from_slice(&(seconds * 600).to_be_bytes());
            mvhd.extend_from_slice(&[0u8; 80]);
        } else {
            mvhd.extend_from_slice(&[0, 0, 0, 0]);
            mvhd.extend_from_slice(&0_u32.to_be_bytes());
            mvhd.extend_from_slice(&0_u32.to_be_bytes());
            mvhd.extend_from_slice(&600_u32.to_be_bytes());
            mvhd.extend_from_slice(&((seconds * 600) as u32).to_be_bytes());
            mvhd.extend_from_slice(&[0u8; 80]);
        }
        let mut moov_body = make_box(b"mvhd", &mvhd);
        moov_body.extend_from_slice(&make_box(b"trak", &[0u8; 40]));
        out.extend_from_slice(&make_box(b"moov", &moov_body));
        out
    }

    fn make_zip(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut buf = Vec::new();
        {
            let mut z = ZipWriter::new(Cursor::new(&mut buf));
            for &(name, data) in entries {
                z.start_file(name, SimpleFileOptions::default()).unwrap();
                z.write_all(data).unwrap();
            }
            z.finish().unwrap();
        }
        buf
    }

    #[test]
    fn sha1_fingerprint_vectors() {
        assert_eq!("da39a3ee5e6b4b0d", MediaScanner::fingerprint(b""));
        assert_eq!("a9993e364706816a", MediaScanner::fingerprint(b"abc"));
    }

    #[test]
    fn vocal_length() {
        let d = ogg_duration(Cursor::new(opus(600_000, 3))).unwrap();
        assert!((d - 12.5).abs() < 0.001);
        assert!(ogg_duration(Cursor::new(b"pas un ogg")).is_none());
    }

    #[test]
    fn video_length() {
        let d0 = mp4_duration(Cursor::new(mp4(42, 0))).unwrap();
        assert!((d0 - 42.0).abs() < 0.001);
        let d1 = mp4_duration(Cursor::new(mp4(3_700, 1))).unwrap();
        assert!((d1 - 3_700.0).abs() < 0.001);
        assert!(mp4_duration(Cursor::new([0u8; 3])).is_none());
    }

    #[test]
    fn export_with_media() {
        let sticker = b"RIFF-sticker-A";
        let other = b"RIFF-sticker-B";
        let chat = "\
15/09/2026 21:00 - Hugo: STK-20260915-WA0001.webp (fichier joint)
15/09/2026 21:01 - Inès: STK-20260915-WA0002.webp (fichier joint)
15/09/2026 21:02 - Inès: PTT-20260915-WA0003.opus (fichier joint)
15/09/2026 21:03 - Hugo: STK-20260915-WA0004.webp (fichier joint)
15/09/2026 21:04 - Hugo: VID-20260915-WA0005.mp4 (fichier joint)
15/09/2026 21:05 - Inès: IMG-20260915-WA0006.jpg (fichier joint)
15/09/2026 21:06 - Inès: DOC-20260915-WA0007.pdf (fichier joint)
15/09/2026 21:07 - Hugo: IMG-20260915-WA0008.jpg (fichier joint)";
        let vocal = opus(48_000 * 30, 3);
        let video = mp4(61, 0);
        let photo = vec![0u8; 1_000];
        let pdf = vec![0u8; 70_000];

        let bytes = make_zip(&[
            ("STK-20260915-WA0001.webp", sticker),
            ("Discussion WhatsApp avec Coloc.txt", chat.as_bytes()),
            ("STK-20260915-WA0002.webp", sticker),
            ("PTT-20260915-WA0003.opus", &vocal),
            ("STK-20260915-WA0004.webp", other),
            ("VID-20260915-WA0005.mp4", &video),
            ("IMG-20260915-WA0006.jpg", &photo),
            ("DOC-20260915-WA0007.pdf", &pdf),
        ]);

        let export = read_export_bytes(&bytes).unwrap();
        assert!(export.text.starts_with("15/09/2026 21:00"));
        let ChatPhase::Ready { stats, .. } =
            analyse(&export.text, Some("Coloc.zip"), Some(&export.media), None)
        else {
            panic!("expected Ready");
        };
        let media = stats.media.as_ref().unwrap();
        assert_eq!(7, media.found);
        assert_eq!(1, media.missing);
        let sticker_counts: Vec<usize> = media.stickers.iter().map(|s| s.count).collect();
        assert_eq!(vec![2, 1], sticker_counts);
        assert_eq!(2, media.stickers[0].people);
        assert!((media.voice_seconds - 30.0).abs() < 0.01);
        assert_eq!("Inès", media.longest_voice.as_ref().unwrap().person);
        assert!((media.longest_video.as_ref().unwrap().value - 61.0).abs() < 0.01);
        assert_eq!(vec![("PDF".to_string(), 1)], media.documents);
        assert!((media.biggest_document.as_ref().unwrap().value - 70_000.0).abs() < 0.1);
        assert_eq!(1, media.photos.len());
        let hugo = media.of_name("Hugo").unwrap();
        assert_eq!(2, hugo.files_of(Kind::Sticker));
        assert_eq!(
            (sticker.len() + other.len()) as i64,
            hugo.bytes_of(Kind::Sticker)
        );
        assert!(hugo.favorite_sticker.is_some());
        assert!(stats.stickers_known());
    }

    #[test]
    fn export_without_media_has_no_media_stats() {
        let text = "15/09/2026 21:00 - Hugo: <Médias omis>\n15/09/2026 21:01 - Inès: ok";
        let bytes = make_zip(&[("WhatsApp Chat with Hugo.txt", text.as_bytes())]);
        let export = read_export_bytes(&bytes).unwrap();
        let ChatPhase::Ready { stats, .. } =
            analyse(&export.text, Some("x.zip"), Some(&export.media), None)
        else {
            panic!("expected Ready");
        };
        assert!(stats.media.is_none());
        assert!(!stats.stickers_known());
    }

    #[test]
    fn zip_export_prefers_chat_txt() {
        let bytes = make_zip(&[
            ("notes.txt", b"autre"),
            (
                "_chat.txt",
                b"01/01/2026 10:00 - A: a\n01/01/2026 10:01 - B: b",
            ),
        ]);
        let text = read_text_bytes(&bytes, MAX_TEXT_BYTES).unwrap();
        assert!(text.starts_with("01/01/2026"));
    }

    #[test]
    fn zip_without_text() {
        let bytes = make_zip(&[("photo.jpg", &[1u8])]);
        let err = read_text_bytes(&bytes, MAX_TEXT_BYTES).unwrap_err();
        assert_eq!(NO_TXT_IN_ZIP, err.message);
    }

    #[test]
    fn capped_text() {
        let data = vec![b'a'; 2_000];
        let err = read_text_bytes(&data, 1_000).unwrap_err();
        assert_eq!(TOO_BIG, err.message);
    }

    #[test]
    fn analyse_not_whatsapp() {
        match analyse("rien", Some("x.txt"), None, None) {
            ChatPhase::Failed { message } => assert_eq!(NOT_WHATSAPP, message),
            other => panic!("expected Failed, got {other:?}"),
        }
    }

    #[test]
    fn weight_formatting() {
        assert_eq!("820 Ko", weight(820 * 1024));
        assert_eq!("3,5 Mo", weight((3.5 * 1024.0 * 1024.0) as i64));
        assert_eq!("34 Mo", weight(34 * 1024 * 1024));
        assert_eq!("1,2 Go", weight((1.2 * 1024.0 * 1024.0 * 1024.0) as i64));
    }
}
