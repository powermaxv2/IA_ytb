//! Safe ZIP archive inspection & raw central directory reader (`core/preview/Archives.kt` mirror).
//!
//! Never decompresses or extracts entries; flags ZipSlip (`..`), absolute paths, Windows
//! separators, control characters, excessive depth/length, and reads ZIP / ZIP64 central
//! directories directly (including IBM437 CP437 decoding when the UTF-8 flag is unset).

use std::collections::BTreeMap;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};
use std::path::Path;

/// One entry as read from a ZIP central directory (`-1` when size is unknown / ZIP64 extra).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ZipEntryInfo {
    pub name: String,
    pub size: i64,
    pub compressed_size: i64,
    pub is_directory: bool,
}

/// One row of the rendered archive tree (`depth == 0` at root).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ZipRow {
    pub path: String,
    pub label: String,
    pub depth: u32,
    pub is_directory: bool,
    pub size: i64,
    pub compressed_size: i64,
    pub warning: Option<String>,
}

/// Complete ZIP listing returned to the Preview UI.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ZipListing {
    pub rows: Vec<ZipRow>,
    pub total_entries: usize,
    pub truncated: bool,
    pub total_size: i64,
    pub total_compressed: i64,
    pub suspicious: usize,
    pub refused_by_android: bool,
}

impl ZipListing {
    pub fn files(&self) -> usize {
        self.rows.iter().filter(|r| !r.is_directory).count()
    }
}

/// Safety constants, dangerous-path checker, and iterative archive tree builder (`ZipNames`).
pub struct ZipNames;

impl ZipNames {
    pub const MAX_ENTRIES: usize = 5_000;
    pub const MAX_ROWS: usize = 5_000;
    pub const MAX_DEPTH: usize = 64;
    pub const MAX_NAME_CHARS: usize = 1_024;
    pub const MAX_LABEL_CHARS: usize = 200;
    pub const MAX_ARCHIVE_BYTES: u64 = 512 * 1024 * 1024;

    /// Returns a French security warning if `name` is dangerous to extract or display, else `None`.
    pub fn warning(name: &str) -> Option<String> {
        let char_len = name.chars().count();
        if char_len > Self::MAX_NAME_CHARS {
            return Some(format!("Nom anormalement long ({char_len} caractères)"));
        }
        if name.chars().filter(|&c| c == '/').count() > Self::MAX_DEPTH {
            return Some("Dossiers imbriqués anormalement profond".to_string());
        }
        if name
            .chars()
            .any(|c| (c as u32) < 0x20 || (c as u32) == 0x7F)
        {
            return Some("Caractères de contrôle dans le nom".to_string());
        }
        if name.starts_with('/') || name.starts_with('\\') {
            return Some("Chemin absolu".to_string());
        }
        let mut chars = name.chars();
        if let (Some(first), Some(':')) = (chars.next(), chars.next()) {
            if first.is_alphabetic() {
                return Some("Chemin absolu (lecteur Windows)".to_string());
            }
        }
        if name.split(['/', '\\']).any(|seg| seg == "..") {
            return Some("Remonte hors du dossier (..)".to_string());
        }
        if name.contains('\\') {
            return Some("Séparateurs Windows (\\)".to_string());
        }
        None
    }

    /// True if a Java `ZipException` message represents Android 14+'s `ZipPathValidator` refusal.
    pub fn is_path_refusal(message: Option<&str>) -> bool {
        message.is_some_and(|m| m.contains("Invalid zip entry path"))
    }

    /// Safe single-line label for display: replaces control chars with `\u{FFFD}`, max 200 chars + `…`.
    pub fn display(name: &str) -> String {
        let mut out = String::new();
        let mut overflow = false;
        for (count, c) in name.chars().enumerate() {
            if count == Self::MAX_LABEL_CHARS {
                overflow = true;
                break;
            }
            if (c as u32) < 0x20 || (c as u32) == 0x7F {
                out.push('\u{FFFD}');
            } else {
                out.push(c);
            }
        }
        if overflow {
            out.push('…');
        }
        out
    }

    /// Builds a flat-suspicious-first, depth-first sorted tree of `entries` capped at [`Self::MAX_ROWS`].
    pub fn tree(entries: &[ZipEntryInfo], total_entries: usize, truncated: bool) -> ZipListing {
        let mut root = Node::new(String::new(), true);
        let mut odd = Vec::new();
        let mut nodes = 0usize;
        let mut capped = false;
        let mut total_size = 0i64;
        let mut total_compressed = 0i64;

        'entries: for e in entries {
            if nodes + odd.len() >= Self::MAX_ROWS {
                capped = true;
                break;
            }
            if !e.is_directory {
                if e.size > 0 {
                    total_size = total_size.saturating_add(e.size);
                }
                if e.compressed_size > 0 {
                    total_compressed = total_compressed.saturating_add(e.compressed_size);
                }
            }
            if let Some(warning) = Self::warning(&e.name) {
                let shown = Self::display(&e.name);
                odd.push(ZipRow {
                    path: shown.clone(),
                    label: shown,
                    depth: 0,
                    is_directory: e.is_directory,
                    size: e.size,
                    compressed_size: e.compressed_size,
                    warning: Some(warning),
                });
                continue;
            }
            let parts: Vec<&str> = e
                .name
                .split('/')
                .filter(|p| !p.is_empty() && *p != ".")
                .collect();
            if parts.is_empty() {
                continue;
            }
            let is_dir = e.is_directory || e.name.ends_with('/');
            let mut node = &mut root;
            for (i, &part) in parts.iter().enumerate() {
                let last = i + 1 == parts.len();
                let exists = node.children.contains_key(part);
                if !exists {
                    if nodes + odd.len() >= Self::MAX_ROWS {
                        capped = true;
                        break 'entries;
                    }
                    node.children.insert(
                        part.to_string(),
                        Node::new(part.to_string(), !last || is_dir),
                    );
                    nodes += 1;
                }
                let child = node
                    .children
                    .get_mut(part)
                    .expect("just inserted or existed");
                if exists && (!last || is_dir) {
                    child.is_directory = true;
                }
                if last && !is_dir {
                    child.size = e.size;
                    child.compressed = e.compressed_size;
                }
                node = child;
            }
        }

        let suspicious = odd.len();
        let mut rows = odd;
        rows.extend(flatten(&root));

        ZipListing {
            rows,
            total_entries,
            truncated: truncated || capped,
            total_size,
            total_compressed,
            suspicious,
            refused_by_android: false,
        }
    }
}

struct Node {
    name: String,
    is_directory: bool,
    children: BTreeMap<String, Node>,
    size: i64,
    compressed: i64,
}

impl Node {
    fn new(name: String, is_directory: bool) -> Self {
        Self {
            name,
            is_directory,
            children: BTreeMap::new(),
            size: -1,
            compressed: -1,
        }
    }
}

fn push_children<'a>(
    stack: &mut Vec<(&'a Node, u32, String)>,
    parent: &'a Node,
    depth: u32,
    path: &str,
) {
    let mut sorted: Vec<&'a Node> = parent.children.values().collect();
    sorted.sort_by(|a, b| {
        (!a.is_directory)
            .cmp(&(!b.is_directory))
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
            .then_with(|| a.name.cmp(&b.name))
    });
    for child in sorted.into_iter().rev() {
        stack.push((child, depth, path.to_string()));
    }
}

fn flatten(root: &Node) -> Vec<ZipRow> {
    let mut out = Vec::new();
    let mut stack = Vec::new();
    push_children(&mut stack, root, 0, "");
    while let Some((node, depth, parent_path)) = stack.pop() {
        let path = if parent_path.is_empty() {
            node.name.clone()
        } else {
            format!("{parent_path}/{}", node.name)
        };
        out.push(ZipRow {
            path: path.clone(),
            label: ZipNames::display(&node.name),
            depth,
            is_directory: node.is_directory,
            size: if node.is_directory { -1 } else { node.size },
            compressed_size: if node.is_directory {
                -1
            } else {
                node.compressed
            },
            warning: None,
        });
        if !node.children.is_empty() {
            push_children(&mut stack, node, depth + 1, &path);
        }
    }
    out
}

/// Output of [`ZipCentralDirectory::read`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CentralDirectoryResult {
    pub entries: Vec<ZipEntryInfo>,
    pub total_entries: usize,
}

/// Raw ZIP / ZIP64 central directory parser mirroring `ZipCentralDirectory`.
pub struct ZipCentralDirectory;

impl ZipCentralDirectory {
    const EOCD: u32 = 0x0605_4b50;
    const ZIP64_LOCATOR: u32 = 0x0706_4b50;
    const ZIP64_EOCD: u32 = 0x0606_4b50;
    const CENTRAL: u32 = 0x0201_4b50;
    const EOCD_SIZE: usize = 22;
    const CENTRAL_SIZE: usize = 46;
    const MAX_NAME_BYTES: usize = 4 * ZipNames::MAX_NAME_CHARS + 4;

    /// Reads up to `max_entries` central directory records from `path`, or `None` if invalid.
    pub fn read(path: &Path, max_entries: usize) -> Option<CentralDirectoryResult> {
        let mut file = File::open(path).ok()?;
        Self::read_from_reader(&mut file, max_entries)
    }

    /// Reads up to `max_entries` central directory records from any `Read + Seek` source.
    pub fn read_from_reader<R: Read + Seek>(
        reader: &mut R,
        max_entries: usize,
    ) -> Option<CentralDirectoryResult> {
        let length = reader.seek(SeekFrom::End(0)).ok()?;
        if length < Self::EOCD_SIZE as u64 {
            return None;
        }
        let tail_size = length.min((Self::EOCD_SIZE + 0xFFFF) as u64) as usize;
        let mut tail = vec![0u8; tail_size];
        reader
            .seek(SeekFrom::Start(length - tail_size as u64))
            .ok()?;
        reader.read_exact(&mut tail).ok()?;

        let mut at = tail_size - Self::EOCD_SIZE;
        loop {
            if le_u32(&tail, at) == Self::EOCD {
                break;
            }
            if at == 0 {
                return None;
            }
            at -= 1;
        }

        let eocd_pos = length - tail_size as u64 + at as u64;
        let mut total = i64::from(le_u16(&tail, at + 10));
        let mut cd_size = i64::from(le_u32(&tail, at + 12));
        let mut cd_offset = i64::from(le_u32(&tail, at + 16));

        if total == 0xFFFF || cd_size == 0xFFFF_FFFF || cd_offset == 0xFFFF_FFFF {
            if eocd_pos < 20 {
                return None;
            }
            let mut locator = [0u8; 20];
            reader.seek(SeekFrom::Start(eocd_pos - 20)).ok()?;
            reader.read_exact(&mut locator).ok()?;
            if le_u32(&locator, 0) != Self::ZIP64_LOCATOR {
                return None;
            }
            let z64 = le_i64(&locator, 8);
            if z64 < 0 || (z64 as u64).checked_add(56)? > length {
                return None;
            }
            let mut record = [0u8; 56];
            reader.seek(SeekFrom::Start(z64 as u64)).ok()?;
            reader.read_exact(&mut record).ok()?;
            if le_u32(&record, 0) != Self::ZIP64_EOCD {
                return None;
            }
            total = le_i64(&record, 32);
            cd_size = le_i64(&record, 40);
            cd_offset = le_i64(&record, 48);
        }

        let length_i64 = i64::try_from(length).ok()?;
        if total < 0
            || cd_size < 0
            || cd_offset < 0
            || cd_offset > length_i64
            || cd_size > length_i64 - cd_offset
        {
            return None;
        }

        let end = cd_offset + cd_size;
        let count = (total as u64).min(max_entries as u64) as usize;
        let mut entries = Vec::with_capacity(count.min(1024));
        let mut header = [0u8; Self::CENTRAL_SIZE];
        let mut pos = cd_offset;

        for _ in 0..count {
            if pos + Self::CENTRAL_SIZE as i64 > end {
                break;
            }
            reader.seek(SeekFrom::Start(pos as u64)).ok()?;
            reader.read_exact(&mut header).ok()?;
            if le_u32(&header, 0) != Self::CENTRAL {
                return None;
            }
            let flags = le_u16(&header, 8);
            let compressed = le_u32(&header, 20);
            let size = le_u32(&header, 24);
            let name_length = usize::from(le_u16(&header, 28));
            let extra_length = usize::from(le_u16(&header, 30));
            let comment_length = usize::from(le_u16(&header, 32));

            if pos + Self::CENTRAL_SIZE as i64 + name_length as i64 > end {
                return None;
            }
            let read_len = name_length.min(Self::MAX_NAME_BYTES);
            let mut name_bytes = vec![0u8; read_len];
            reader.read_exact(&mut name_bytes).ok()?;
            let name = if (flags & 0x0800) != 0 {
                String::from_utf8_lossy(&name_bytes).into_owned()
            } else {
                decode_cp437(&name_bytes)
            };
            let is_directory = name.ends_with('/');
            entries.push(ZipEntryInfo {
                name,
                size: if size == 0xFFFF_FFFF {
                    -1
                } else {
                    i64::from(size)
                },
                compressed_size: if compressed == 0xFFFF_FFFF {
                    -1
                } else {
                    i64::from(compressed)
                },
                is_directory,
            });
            pos += Self::CENTRAL_SIZE as i64
                + name_length as i64
                + extra_length as i64
                + comment_length as i64;
        }

        let declared = (total.min(i64::from(i32::MAX))) as usize;
        let total_entries = declared.max(entries.len());
        Some(CentralDirectoryResult {
            entries,
            total_entries,
        })
    }
}

/// Decodes DOS IBM437 (CP437) bytes into UTF-8.
pub fn decode_cp437(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len());
    for &b in bytes {
        if b < 0x80 {
            out.push(b as char);
        } else {
            out.push(CP437_HIGH[(b - 0x80) as usize]);
        }
    }
    out
}

const CP437_HIGH: [char; 128] = [
    '\u{00C7}', '\u{00FC}', '\u{00E9}', '\u{00E2}', '\u{00E4}', '\u{00E0}', '\u{00E5}', '\u{00E7}',
    '\u{00EA}', '\u{00EB}', '\u{00E8}', '\u{00EF}', '\u{00EE}', '\u{00EC}', '\u{00C4}', '\u{00C5}',
    '\u{00C9}', '\u{00E6}', '\u{00C6}', '\u{00F4}', '\u{00F6}', '\u{00F2}', '\u{00FB}', '\u{00F9}',
    '\u{00FF}', '\u{00D6}', '\u{00DC}', '\u{00A2}', '\u{00A3}', '\u{00A5}', '\u{20A7}', '\u{0192}',
    '\u{00E1}', '\u{00ED}', '\u{00F3}', '\u{00FA}', '\u{00F1}', '\u{00D1}', '\u{00AA}', '\u{00BA}',
    '\u{00BF}', '\u{2310}', '\u{00AC}', '\u{00BD}', '\u{00BC}', '\u{00A1}', '\u{00AB}', '\u{00BB}',
    '\u{2591}', '\u{2592}', '\u{2593}', '\u{2502}', '\u{2524}', '\u{2561}', '\u{2562}', '\u{2556}',
    '\u{2555}', '\u{2563}', '\u{2551}', '\u{2557}', '\u{255D}', '\u{255C}', '\u{255B}', '\u{2510}',
    '\u{2514}', '\u{2534}', '\u{252C}', '\u{251C}', '\u{2500}', '\u{253C}', '\u{255E}', '\u{255F}',
    '\u{255A}', '\u{2554}', '\u{2569}', '\u{2566}', '\u{2560}', '\u{2550}', '\u{256C}', '\u{2567}',
    '\u{2568}', '\u{2564}', '\u{2565}', '\u{2559}', '\u{2558}', '\u{2552}', '\u{2553}', '\u{256B}',
    '\u{256A}', '\u{2518}', '\u{250C}', '\u{2588}', '\u{2584}', '\u{258C}', '\u{2590}', '\u{2580}',
    '\u{03B1}', '\u{00DF}', '\u{0393}', '\u{03C0}', '\u{03A3}', '\u{03C3}', '\u{00B5}', '\u{03C4}',
    '\u{03A6}', '\u{0398}', '\u{03A9}', '\u{03B4}', '\u{221E}', '\u{03C6}', '\u{03B5}', '\u{2229}',
    '\u{2261}', '\u{00B1}', '\u{2265}', '\u{2264}', '\u{2320}', '\u{2321}', '\u{00F7}', '\u{2248}',
    '\u{00B0}', '\u{2219}', '\u{00B7}', '\u{221A}', '\u{207F}', '\u{00B2}', '\u{25A0}', '\u{00A0}',
];

fn le_u16(b: &[u8], i: usize) -> u16 {
    u16::from_le_bytes([b[i], b[i + 1]])
}

fn le_u32(b: &[u8], i: usize) -> u32 {
    u32::from_le_bytes([b[i], b[i + 1], b[i + 2], b[i + 3]])
}

fn le_i64(b: &[u8], i: usize) -> i64 {
    i64::from_le_bytes([
        b[i],
        b[i + 1],
        b[i + 2],
        b[i + 3],
        b[i + 4],
        b[i + 5],
        b[i + 6],
        b[i + 7],
    ])
}

#[cfg(test)]
mod tests {
    use super::*;
    use crc32fast::Hasher;
    use flate2::{write::DeflateEncoder, Compression};
    use std::io::{Cursor, Write};

    /// Builds a valid deflated ZIP archive in memory (mirrors `ArchivesTest.zipOf`).
    fn build_zip(names: &[(&[u8], bool)], comment: &[u8], force_zip64: bool) -> Vec<u8> {
        let mut out = Vec::new();
        let mut central = Vec::new();
        let payload = "bonjour ".repeat(500);

        for &(name, utf8_flag) in names {
            let is_dir = name.ends_with(b"/");
            let raw = if is_dir { &[][..] } else { payload.as_bytes() };
            let mut hasher = Hasher::new();
            hasher.update(raw);
            let crc = hasher.finalize();

            let mut encoder = DeflateEncoder::new(Vec::new(), Compression::default());
            encoder.write_all(raw).unwrap();
            let compressed = encoder.finish().unwrap();

            let local_offset = out.len() as u32;
            let flags: u16 = if utf8_flag { 0x0800 } else { 0 };
            let method: u16 = if is_dir { 0 } else { 8 };
            let comp_data: &[u8] = if is_dir { &[] } else { &compressed };

            // Local file header
            out.extend_from_slice(&0x0403_4b50u32.to_le_bytes());
            out.extend_from_slice(&20u16.to_le_bytes());
            out.extend_from_slice(&flags.to_le_bytes());
            out.extend_from_slice(&method.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&crc.to_le_bytes());
            out.extend_from_slice(&(comp_data.len() as u32).to_le_bytes());
            out.extend_from_slice(&(raw.len() as u32).to_le_bytes());
            out.extend_from_slice(&(name.len() as u16).to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(name);
            out.extend_from_slice(comp_data);

            // Central directory header
            central.extend_from_slice(&0x0201_4b50u32.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&flags.to_le_bytes());
            central.extend_from_slice(&method.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&crc.to_le_bytes());
            central.extend_from_slice(&(comp_data.len() as u32).to_le_bytes());
            central.extend_from_slice(&(raw.len() as u32).to_le_bytes());
            central.extend_from_slice(&(name.len() as u16).to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&local_offset.to_le_bytes());
            central.extend_from_slice(name);
        }

        let cd_offset = out.len() as u64;
        let cd_size = central.len() as u64;
        out.extend_from_slice(&central);

        if force_zip64 {
            let z64_offset = out.len() as u64;
            // ZIP64 EOCD (56 bytes)
            out.extend_from_slice(&0x0606_4b50u32.to_le_bytes());
            out.extend_from_slice(&44u64.to_le_bytes());
            out.extend_from_slice(&45u16.to_le_bytes());
            out.extend_from_slice(&45u16.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&(names.len() as u64).to_le_bytes());
            out.extend_from_slice(&(names.len() as u64).to_le_bytes());
            out.extend_from_slice(&cd_size.to_le_bytes());
            out.extend_from_slice(&cd_offset.to_le_bytes());
            // ZIP64 Locator (20 bytes)
            out.extend_from_slice(&0x0706_4b50u32.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&z64_offset.to_le_bytes());
            out.extend_from_slice(&1u32.to_le_bytes());
        }

        // EOCD (22 + comment)
        out.extend_from_slice(&0x0605_4b50u32.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        let count_field = if force_zip64 {
            0xFFFFu16
        } else {
            names.len() as u16
        };
        let size_field = if force_zip64 {
            0xFFFF_FFFFu32
        } else {
            cd_size as u32
        };
        let off_field = if force_zip64 {
            0xFFFF_FFFFu32
        } else {
            cd_offset as u32
        };
        out.extend_from_slice(&count_field.to_le_bytes());
        out.extend_from_slice(&count_field.to_le_bytes());
        out.extend_from_slice(&size_field.to_le_bytes());
        out.extend_from_slice(&off_field.to_le_bytes());
        out.extend_from_slice(&(comment.len() as u16).to_le_bytes());
        out.extend_from_slice(comment);
        out
    }

    #[test]
    fn suspicious_names() {
        assert_eq!(None, ZipNames::warning("docs/readme.txt"));
        assert_eq!(None, ZipNames::warning("a..b/c...txt"));
        assert!(ZipNames::warning("../../etc/passwd").is_some());
        assert!(ZipNames::warning("docs/../../x").is_some());
        assert!(ZipNames::warning("/etc/passwd").is_some());
        assert!(ZipNames::warning("C:/Windows/evil.dll").is_some());
        assert!(ZipNames::warning("dir\\file.txt").is_some());
        assert!(ZipNames::warning("..\\x").is_some());
        assert!(ZipNames::warning("bad\0name").is_some());
        assert_eq!("bad\u{FFFD}name", ZipNames::display("bad\0name"));
    }

    #[test]
    fn tree_with_implied_folders_and_order() {
        let entries = vec![
            ZipEntryInfo {
                name: "b.txt".into(),
                size: 10,
                compressed_size: 5,
                is_directory: false,
            },
            ZipEntryInfo {
                name: "src/main/App.kt".into(),
                size: 300,
                compressed_size: 120,
                is_directory: false,
            },
            ZipEntryInfo {
                name: "src/".into(),
                size: 0,
                compressed_size: 0,
                is_directory: true,
            },
            ZipEntryInfo {
                name: "README.md".into(),
                size: 50,
                compressed_size: 30,
                is_directory: false,
            },
            ZipEntryInfo {
                name: "src/build.gradle".into(),
                size: 40,
                compressed_size: 20,
                is_directory: false,
            },
            ZipEntryInfo {
                name: "../evil.sh".into(),
                size: 7,
                compressed_size: 7,
                is_directory: false,
            },
        ];
        let listing = ZipNames::tree(&entries, entries.len(), false);
        let paths: Vec<&str> = listing.rows.iter().map(|r| r.path.as_str()).collect();
        assert_eq!(
            vec![
                "../evil.sh",
                "src",
                "src/main",
                "src/main/App.kt",
                "src/build.gradle",
                "b.txt",
                "README.md"
            ],
            paths
        );
        let depths: Vec<u32> = listing.rows.iter().map(|r| r.depth).collect();
        assert_eq!(vec![0, 0, 1, 2, 1, 0, 0], depths);
        assert_eq!("main", listing.rows[2].label);
        assert_eq!(1, listing.suspicious);
        assert_eq!(10 + 300 + 50 + 40 + 7, listing.total_size);
        assert_eq!(5 + 120 + 30 + 20 + 7, listing.total_compressed);
        assert_eq!(5, listing.files());
        assert!(listing.rows[0].warning.is_some());
    }

    #[test]
    fn deep_and_long_names_are_flagged_not_expanded() {
        let deep = format!("{}x.txt", "a/".repeat(100));
        let long = "a/".repeat(32_767);
        let entries = vec![
            ZipEntryInfo {
                name: deep,
                size: 1,
                compressed_size: 1,
                is_directory: false,
            },
            ZipEntryInfo {
                name: long,
                size: 1,
                compressed_size: 1,
                is_directory: false,
            },
            ZipEntryInfo {
                name: "ok.txt".into(),
                size: 1,
                compressed_size: 1,
                is_directory: false,
            },
        ];
        let listing = ZipNames::tree(&entries, entries.len(), false);
        assert_eq!(3, listing.rows.len());
        assert_eq!(2, listing.suspicious);
        assert!(listing.rows[0].warning.is_some());
        assert!(listing.rows[1].warning.is_some());
        assert!(listing
            .rows
            .iter()
            .all(|r| r.label.chars().count() <= ZipNames::MAX_LABEL_CHARS + 1
                && r.path.chars().count() <= ZipNames::MAX_NAME_CHARS + 1));

        let at_limit = format!("{}f", "d/".repeat(ZipNames::MAX_DEPTH));
        assert_eq!(None, ZipNames::warning(&at_limit));
        let one = vec![ZipEntryInfo {
            name: at_limit,
            size: 1,
            compressed_size: 1,
            is_directory: false,
        }];
        assert_eq!(
            ZipNames::MAX_DEPTH + 1,
            ZipNames::tree(&one, 1, false).rows.len()
        );
    }

    #[test]
    fn rows_are_capped_implied_folders_included() {
        let entries: Vec<ZipEntryInfo> = (0..ZipNames::MAX_ENTRIES)
            .map(|i| ZipEntryInfo {
                name: format!("r{i}/{}f.txt", "s/".repeat(59)),
                size: 10,
                compressed_size: 5,
                is_directory: false,
            })
            .collect();
        let listing = ZipNames::tree(&entries, entries.len(), false);
        assert!(listing.rows.len() <= ZipNames::MAX_ROWS);
        assert!(listing.truncated);

        let small = vec![ZipEntryInfo {
            name: "a/b/c.txt".into(),
            size: 1,
            compressed_size: 1,
            is_directory: false,
        }];
        let small_listing = ZipNames::tree(&small, 1, false);
        assert_eq!(3, small_listing.rows.len());
        assert!(!small_listing.truncated);
    }

    #[test]
    fn android_path_refusal_is_recognised() {
        assert!(ZipNames::is_path_refusal(Some(
            "Invalid zip entry path: ../../evil.sh"
        )));
        assert!(!ZipNames::is_path_refusal(Some(
            "invalid END header (bad central directory offset)"
        )));
        assert!(!ZipNames::is_path_refusal(None));
    }

    #[test]
    fn central_directory_lists_flags_dangerous_cp437_and_zip64() {
        // Includes UTF-8 entry ("été.txt") and a legacy IBM437 entry (0x82 = 'é' -> "café.txt")
        let bytes = build_zip(
            &[
                (b"docs/", true),
                (b"docs/a.txt", true),
                (b"../../Android/data/piege.sh", true),
                (b"/etc/passwd", true),
                ("été.txt".as_bytes(), true),
                (&[b'c', b'a', b'f', 0x82, b'.', b't', b'x', b't'], false),
            ],
            b"un commentaire",
            false,
        );
        let read =
            ZipCentralDirectory::read_from_reader(&mut Cursor::new(&bytes), ZipNames::MAX_ENTRIES)
                .unwrap();
        assert_eq!(6, read.total_entries);
        let names: Vec<&str> = read.entries.iter().map(|e| e.name.as_str()).collect();
        assert_eq!(
            vec![
                "docs/",
                "docs/a.txt",
                "../../Android/data/piege.sh",
                "/etc/passwd",
                "été.txt",
                "café.txt"
            ],
            names
        );
        assert!(read.entries[0].is_directory);
        assert_eq!(4000, read.entries[1].size);
        assert!(read.entries[1].compressed_size > 0 && read.entries[1].compressed_size < 4000);
        let mut listing = ZipNames::tree(&read.entries, read.total_entries, false);
        listing.refused_by_android = true;
        assert_eq!(2, listing.suspicious);
        assert!(listing.rows[..2].iter().all(|r| r.warning.is_some()));
        assert!(listing.refused_by_android);

        // ZIP64 central directory check.
        let z64_bytes = build_zip(&[(b"a.txt", true), (b"b.txt", true)], b"", true);
        let z64 = ZipCentralDirectory::read_from_reader(
            &mut Cursor::new(&z64_bytes),
            ZipNames::MAX_ENTRIES,
        )
        .unwrap();
        assert_eq!(2, z64.total_entries);
        assert_eq!("a.txt", z64.entries[0].name);
        assert_eq!("b.txt", z64.entries[1].name);
    }

    #[test]
    fn central_directory_keeps_entry_cap_and_refuses_non_zip() {
        let owned: Vec<String> = (1..=30).map(|i| format!("f{i}.txt")).collect();
        let pairs: Vec<(&[u8], bool)> = owned.iter().map(|s| (s.as_bytes(), true)).collect();
        let bytes = build_zip(&pairs, b"", false);
        let read = ZipCentralDirectory::read_from_reader(&mut Cursor::new(&bytes), 10).unwrap();
        assert_eq!(10, read.entries.len());
        assert_eq!(30, read.total_entries);

        // Junk & empty refused
        let junk = "pas une archive ".repeat(100).into_bytes();
        assert_eq!(
            None,
            ZipCentralDirectory::read_from_reader(&mut Cursor::new(&junk), ZipNames::MAX_ENTRIES)
        );
        assert_eq!(
            None,
            ZipCentralDirectory::read_from_reader(&mut Cursor::new(&[][..]), ZipNames::MAX_ENTRIES)
        );

        // Truncated central directory: EOCD points past file end.
        let whole = build_zip(&[(b"a.txt", true), (b"b.txt", true)], b"", false);
        let eocd = whole.len() - 22;
        let mut cut = Vec::new();
        cut.extend_from_slice(&whole[..40]);
        cut.extend_from_slice(&whole[eocd..]);
        assert_eq!(
            None,
            ZipCentralDirectory::read_from_reader(&mut Cursor::new(&cut), ZipNames::MAX_ENTRIES)
        );
    }

    #[test]
    fn disk_file_read_and_exact_warning_messages() {
        assert_eq!(
            Some("Chemin absolu".to_string()),
            ZipNames::warning("/etc/passwd")
        );
        assert_eq!(
            Some("Chemin absolu (lecteur Windows)".to_string()),
            ZipNames::warning("C:/Windows/evil.dll")
        );
        assert_eq!(
            Some("Remonte hors du dossier (..)".to_string()),
            ZipNames::warning("docs/../../x")
        );
        assert_eq!(
            Some("Séparateurs Windows (\\)".to_string()),
            ZipNames::warning("dir\\file.txt")
        );
        assert_eq!(
            Some("Caractères de contrôle dans le nom".to_string()),
            ZipNames::warning("bad\x7Fname")
        );

        let bytes = build_zip(&[(b"hello.txt", true)], b"disk test", false);
        let path = std::env::temp_dir().join(format!("gulp-zip-test-{}.zip", std::process::id()));
        std::fs::write(&path, &bytes).unwrap();
        let res = ZipCentralDirectory::read(&path, ZipNames::MAX_ENTRIES).unwrap();
        let _ = std::fs::remove_file(&path);
        assert_eq!(1, res.total_entries);
        assert_eq!("hello.txt", res.entries[0].name);
    }
}
