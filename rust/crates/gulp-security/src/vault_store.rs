//! On-disk encrypted Coffre-fort store (`VaultStore.kt` & `VaultState.kt` mirror).
//!
//! Byte-for-byte compatible with existing Android vaults under `filesDir/vault`:
//! - `vault.key`: `b"GVK1" || iterations_be[4] || salt[16] || seal(wrap, master[32], aad = header[0..24])`
//! - `index.bin`: `seal(master, DataOutputStream(version=1, count, items...), aad = b"gulp-vault-index")`
//!   with exact **Java Modified UTF-8** string encoding (including 6-byte CESU-8 surrogates for
//!   non-BMP emoji and `0xC0 0x80` for NUL).
//! - `items/<id>.bin`: `GVF1` chunked AES-256-GCM file.
//! - `items/<id>.jpg`: `seal(master, thumb, aad = format!("thumb:{id}"))`.
//! - `fingerprint.bin` (owned by Android `VaultBiometric`): preserved by `clean_orphans`,
//!   counted by `used_bytes`, and removed by `destroy`.

use crate::vault_crypto::{
    self, ChunkReader, VaultError, CHUNK, ITERATIONS, KEY_BYTES, SALT_BYTES,
};
use gulp_foundation::fmt::french_decimal;
use std::collections::HashSet;
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use subtle::ConstantTimeEq;
use zeroize::{Zeroize, Zeroizing};

const KEY_MAGIC: &[u8; 4] = b"GVK1";
const INDEX_AAD: &[u8] = b"gulp-vault-index";
const INDEX_VERSION: i32 = 1;
const MAX_ITERATIONS: u32 = 10_000_000;

/// Coarse media classification of a vault item, matching `VaultKind`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum VaultKind {
    Photo,
    Video,
    Audio,
    Pdf,
    Text,
    Other,
}

impl VaultKind {
    /// French display label matching `VaultKind.label`.
    pub fn label(self) -> &'static str {
        match self {
            Self::Photo => "Photo",
            Self::Video => "Vidéo",
            Self::Audio => "Son",
            Self::Pdf => "PDF",
            Self::Text => "Texte",
            Self::Other => "Fichier",
        }
    }

    /// Classifies a MIME string matching `VaultKind.of`.
    pub fn of(mime: &str) -> Self {
        if mime.starts_with("image/") {
            Self::Photo
        } else if mime.starts_with("video/") {
            Self::Video
        } else if mime.starts_with("audio/") {
            Self::Audio
        } else if mime == "application/pdf" {
            Self::Pdf
        } else if mime.starts_with("text/") || mime == "application/json" {
            Self::Text
        } else {
            Self::Other
        }
    }
}

/// Metadata for one encrypted file inside the vault, matching `VaultItem`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VaultItem {
    pub id: String,
    pub name: String,
    pub mime: String,
    pub size: i64,
    pub added_at: i64,
    pub has_thumb: bool,
}

impl VaultItem {
    pub fn kind(&self) -> VaultKind {
        VaultKind::of(&self.mime)
    }
}

/// Master key of an unlocked vault. Automatically zeroed on drop and via [`Self::wipe`].
#[derive(Clone)]
pub struct VaultKey {
    bytes: Zeroizing<[u8; KEY_BYTES]>,
}

impl std::fmt::Debug for VaultKey {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("VaultKey([REDACTED])")
    }
}

impl VaultKey {
    pub(crate) fn from_bytes(bytes: [u8; KEY_BYTES]) -> Self {
        Self {
            bytes: Zeroizing::new(bytes),
        }
    }

    /// Explicit zeroization matching `VaultKey.wipe()`.
    pub fn wipe(&mut self) {
        self.bytes.zeroize();
    }

    /// Returns a copy of the 32-byte master key for biometric Keystore wrapping.
    pub fn export(&self) -> Zeroizing<[u8; KEY_BYTES]> {
        self.bytes.clone()
    }

    /// Borrows the raw 32-byte key slice.
    pub fn as_bytes(&self) -> &[u8; KEY_BYTES] {
        &self.bytes
    }
}

/// Vault PIN/code validation rules matching `VaultCode`.
pub struct VaultCode;

impl VaultCode {
    pub const MIN: usize = 6;
    pub const MAX: usize = 12;

    /// True iff `code` is 6..=12 ASCII digits `'0'..='9'`.
    pub fn is_valid(code: &str) -> bool {
        let len = code.len();
        (Self::MIN..=Self::MAX).contains(&len) && code.bytes().all(|b| b.is_ascii_digit())
    }

    /// True when `code` is trivially guessable (length < 2, single repeated digit, or ±1 run).
    pub fn is_weak(code: &str) -> bool {
        let chars: Vec<char> = code.chars().collect();
        if chars.len() < 2 {
            return true;
        }
        if chars.iter().all(|&c| c == chars[0]) {
            return true;
        }
        let mut first_step: Option<i32> = None;
        for pair in chars.windows(2) {
            let step = pair[1] as i32 - pair[0] as i32;
            match first_step {
                None => first_step = Some(step),
                Some(prev) if prev == step => {}
                Some(_) => return false,
            }
        }
        matches!(first_step, Some(1 | -1))
    }
}

/// Wrong-code exponential backoff matching `VaultThrottle`.
pub struct VaultThrottle;

impl VaultThrottle {
    pub const FREE_TRIES: u32 = 4;

    /// Cooldown in milliseconds after `failures` failed unlock attempts:
    /// 0 for 0..=4, then 30 s doubling up to 15 min (`900_000` ms).
    pub fn wait_millis(failures: i32) -> i64 {
        if failures <= Self::FREE_TRIES as i32 {
            return 0;
        }
        let doubling = ((failures - Self::FREE_TRIES as i32 - 1) as u32).min(5);
        (30_000_i64 << doubling).min(15 * 60_000)
    }
}

/// French display formatters matching `VaultWords` in `VaultState.kt`.
pub struct VaultWords;

impl VaultWords {
    pub fn files(n: i32) -> String {
        if n <= 1 {
            format!("{n} fichier")
        } else {
            format!("{n} fichiers")
        }
    }

    /// Formats vault storage usage in decimal powers of 1000 matching `VaultWords.size`.
    pub fn size(bytes: i64) -> String {
        if bytes >= 1_000_000_000 {
            format!("{} Go", french_decimal(bytes as f64 / 1e9, 1))
        } else if bytes >= 1_000_000 {
            format!("{} Mo", french_decimal(bytes as f64 / 1e6, 1))
        } else if bytes >= 1_000 {
            format!("{} Ko", bytes / 1_000)
        } else {
            format!("{bytes} o")
        }
    }

    pub fn wait(seconds: i32) -> String {
        if seconds >= 60 {
            format!("{} min", (seconds + 59) / 60)
        } else {
            format!("{seconds} s")
        }
    }
}

/// On-disk encrypted vault store matching `VaultStore`.
pub struct VaultStore {
    dir: PathBuf,
    lock: Mutex<()>,
}

impl VaultStore {
    pub fn new(dir: impl Into<PathBuf>) -> Self {
        Self {
            dir: dir.into(),
            lock: Mutex::new(()),
        }
    }

    pub fn dir(&self) -> &Path {
        &self.dir
    }

    fn key_file(&self) -> PathBuf {
        self.dir.join("vault.key")
    }

    fn index_file(&self) -> PathBuf {
        self.dir.join("index.bin")
    }

    fn items_dir(&self) -> PathBuf {
        self.dir.join("items")
    }

    /// True if `vault.key` exists as a regular file.
    pub fn exists(&self) -> bool {
        self.key_file().is_file()
    }

    /// Creates a new empty vault protected by `code` with `iterations` PBKDF2 rounds.
    pub fn create(&self, code: &str, iterations: u32) -> Result<VaultKey, VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        if !VaultCode::is_valid(code) {
            return Err(VaultError::InvalidInput("invalid code".to_string()));
        }
        if self.exists() {
            return Err(VaultError::AlreadyExists(
                "vault already exists".to_string(),
            ));
        }
        fs::create_dir_all(self.items_dir())?;
        let key = VaultKey::from_bytes(vault_crypto::random_array::<KEY_BYTES>());
        self.write_key_file(&key, code, iterations)?;
        self.write_index(&key, &[])?;
        Ok(key)
    }

    /// Creates a new vault with the default [`ITERATIONS`] (`310_000`).
    pub fn create_default(&self, code: &str) -> Result<VaultKey, VaultError> {
        self.create(code, ITERATIONS)
    }

    /// Unlocks an existing vault using `code`.
    pub fn unlock(&self, code: &str) -> Result<VaultKey, VaultError> {
        let bytes = self.read_key_file()?;
        let header_size = 4 + 4 + SALT_BYTES;
        if bytes.len() < header_size {
            return Err(VaultError::Corrupt("vault key cut short".to_string()));
        }
        if !bool::from(bytes[0..4].ct_eq(KEY_MAGIC)) {
            return Err(VaultError::Corrupt("not a vault key".to_string()));
        }
        let iterations = i32::from_be_bytes(bytes[4..8].try_into().unwrap());
        if !(1..=MAX_ITERATIONS as i32).contains(&iterations) {
            return Err(VaultError::Corrupt("bad rounds".to_string()));
        }
        let salt = &bytes[8..header_size];
        let wrap = vault_crypto::derive_key(code, salt, iterations as u32)?;
        let master_vec = vault_crypto::open(&wrap, &bytes[header_size..], &bytes[..header_size])?;
        let master: [u8; KEY_BYTES] = master_vec
            .try_into()
            .map_err(|_| VaultError::Corrupt("bad master key length".to_string()))?;
        Ok(VaultKey::from_bytes(master))
    }

    /// Unlocks the vault using a raw 32-byte master key (e.g., unwrapped from Android Keystore).
    pub fn unlock_raw(&self, master: &[u8]) -> Result<VaultKey, VaultError> {
        let arr: [u8; KEY_BYTES] = master
            .try_into()
            .map_err(|_| VaultError::InvalidInput("master key must be 32 bytes".to_string()))?;
        let key = VaultKey::from_bytes(arr);
        let _ = self.read_index(&key)?;
        Ok(key)
    }

    /// Re-wraps the existing master key under `new_code` without touching encrypted items.
    pub fn change_code(
        &self,
        key: &VaultKey,
        new_code: &str,
        iterations: u32,
    ) -> Result<(), VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        if !VaultCode::is_valid(new_code) {
            return Err(VaultError::InvalidInput("invalid code".to_string()));
        }
        self.write_key_file(key, new_code, iterations)
    }

    /// Lists all items currently recorded in `index.bin`.
    pub fn items(&self, key: &VaultKey) -> Result<Vec<VaultItem>, VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        self.read_index(key)
    }

    /// Seals `input` into `items/<id>.bin`, optional `thumb` into `items/<id>.jpg`,
    /// then atomically appends to `index.bin` last so interrupted imports remain harmless orphans.
    #[allow(clippy::too_many_arguments)]
    pub fn add<R, F>(
        &self,
        key: &VaultKey,
        name: &str,
        mime: &str,
        input: R,
        thumb: Option<&[u8]>,
        now_ms: i64,
        on_progress: F,
    ) -> Result<VaultItem, VaultError>
    where
        R: Read,
        F: FnMut(u64),
    {
        fs::create_dir_all(self.items_dir())?;
        let id = new_id();
        let data_path = self.items_dir().join(format!("{id}.bin"));
        let size = {
            let file = File::create(&data_path)?;
            let mut writer = BufWriter::new(file);
            match vault_crypto::encrypt_stream(
                key.as_bytes(),
                &id,
                input,
                &mut writer,
                CHUNK,
                on_progress,
            ) {
                Ok(n) => n as i64,
                Err(err) => {
                    drop(writer);
                    let _ = fs::remove_file(&data_path);
                    return Err(err);
                }
            }
        };
        if let Some(thumb_bytes) = thumb {
            let sealed_thumb =
                vault_crypto::seal(key.as_bytes(), thumb_bytes, thumb_aad(&id).as_bytes())?;
            fs::write(self.items_dir().join(format!("{id}.jpg")), sealed_thumb)?;
        }
        let clean_mime = if mime.trim().is_empty() {
            "application/octet-stream".to_string()
        } else {
            mime.to_string()
        };
        let item = VaultItem {
            id,
            name: Self::clean_name(name),
            mime: clean_mime,
            size,
            added_at: now_ms,
            has_thumb: thumb.is_some(),
        };
        {
            let _guard = self.lock.lock().expect("vault store lock poisoned");
            let mut list = self.read_index(key)?;
            list.push(item.clone());
            self.write_index(key, &list)?;
        }
        Ok(item)
    }

    /// Convenience helper for path-based FFI imports: seals `src_path` into the vault.
    #[allow(clippy::too_many_arguments)]
    pub fn add_file<F>(
        &self,
        key: &VaultKey,
        name: &str,
        mime: &str,
        src_path: &Path,
        thumb: Option<&[u8]>,
        now_ms: i64,
        on_progress: F,
    ) -> Result<VaultItem, VaultError>
    where
        F: FnMut(u64),
    {
        let file = BufReader::new(File::open(src_path)?);
        self.add(key, name, mime, file, thumb, now_ms, on_progress)
    }

    /// Opens a streaming plaintext reader over `item`.
    pub fn open(
        &self,
        key: &VaultKey,
        item: &VaultItem,
    ) -> Result<ChunkReader<BufReader<File>>, VaultError> {
        let id = check_id(&item.id)?;
        let file = BufReader::new(File::open(self.items_dir().join(format!("{id}.bin")))?);
        vault_crypto::decrypt_stream(key.as_bytes(), id, file)
    }

    /// Reads an entire item into memory if its size is at most `limit` bytes.
    pub fn read_all(
        &self,
        key: &VaultKey,
        item: &VaultItem,
        limit: u64,
    ) -> Result<Vec<u8>, VaultError> {
        if item.size < 0 || item.size as u64 > limit {
            return Err(VaultError::Corrupt(format!(
                "file larger than {limit} bytes"
            )));
        }
        let id = check_id(&item.id)?;
        let file = BufReader::new(File::open(self.items_dir().join(format!("{id}.bin")))?);
        vault_crypto::decrypt_all(key.as_bytes(), id, file, limit)
    }

    /// Decrypts `item` directly into `dst_path` without holding the entire file in memory.
    pub fn export_to_file(
        &self,
        key: &VaultKey,
        item: &VaultItem,
        dst_path: &Path,
    ) -> Result<u64, VaultError> {
        let mut reader = self.open(key, item)?;
        let mut out = BufWriter::new(File::create(dst_path)?);
        let mut written = 0u64;
        while let Some(chunk) = reader.next_chunk()? {
            out.write_all(chunk)?;
            written += chunk.len() as u64;
        }
        out.flush()?;
        Ok(written)
    }

    /// Reads and decrypts the thumbnail of `item`, returning `None` if absent or unreadable.
    pub fn thumb(&self, key: &VaultKey, item: &VaultItem) -> Option<Vec<u8>> {
        if !item.has_thumb {
            return None;
        }
        let id = check_id(&item.id).ok()?;
        let path = self.items_dir().join(format!("{id}.jpg"));
        if !path.is_file() {
            return None;
        }
        let raw = fs::read(path).ok()?;
        vault_crypto::open(key.as_bytes(), &raw, thumb_aad(id).as_bytes()).ok()
    }

    /// Removes `ids` from `index.bin` first, then deletes their `.bin` and `.jpg` files.
    pub fn remove(&self, key: &VaultKey, ids: &HashSet<String>) -> Result<(), VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        let kept: Vec<VaultItem> = self
            .read_index(key)?
            .into_iter()
            .filter(|item| !ids.contains(&item.id))
            .collect();
        self.write_index(key, &kept)?;
        for id in ids {
            if is_valid_id(id) {
                let _ = fs::remove_file(self.items_dir().join(format!("{id}.bin")));
                let _ = fs::remove_file(self.items_dir().join(format!("{id}.jpg")));
            }
        }
        Ok(())
    }

    /// Deletes orphan files under `items/` whose stem is not present in `index.bin`.
    pub fn clean_orphans(&self, key: &VaultKey) -> Result<usize, VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        let known: HashSet<String> = self.read_index(key)?.into_iter().map(|i| i.id).collect();
        let mut removed = 0usize;
        if let Ok(entries) = fs::read_dir(self.items_dir()) {
            for entry in entries.flatten() {
                let path = entry.path();
                let stem = path
                    .file_stem()
                    .and_then(|s| s.to_str())
                    .unwrap_or_default();
                if !known.contains(stem) && fs::remove_file(&path).is_ok() {
                    removed += 1;
                }
            }
        }
        Ok(removed)
    }

    /// Total bytes occupied by all regular files inside the vault directory.
    pub fn used_bytes(&self) -> u64 {
        walk_files_bytes(&self.dir)
    }

    /// Permanently deletes the entire vault directory.
    pub fn destroy(&self) -> Result<(), VaultError> {
        let _guard = self.lock.lock().expect("vault store lock poisoned");
        if self.dir.exists() {
            fs::remove_dir_all(&self.dir)?;
        }
        Ok(())
    }

    /// Keeps a file name flat, control-free, <= 120 chars, or `"fichier"` when empty.
    ///
    /// Matches `VaultStore.cleanName`: strips path prefixes up to last `/` then `\`,
    /// strips `U+0000..=U+001F`, trims whitespace, and shortens > 120 chars via `take(80) + "…" + takeLast(39)`.
    pub fn clean_name(name: &str) -> String {
        let after_slash = name.rsplit('/').next().unwrap_or(name);
        let after_backslash = after_slash.rsplit('\\').next().unwrap_or(after_slash);
        let no_ctrl: String = after_backslash
            .chars()
            .filter(|&c| (c as u32) > 0x1F)
            .collect();
        let trimmed = no_ctrl.trim();
        let chars: Vec<char> = trimmed.chars().collect();
        let shortened = if chars.len() > 120 {
            let head: String = chars[..80].iter().collect();
            let tail: String = chars[chars.len() - 39..].iter().collect();
            format!("{head}…{tail}")
        } else {
            trimmed.to_string()
        };
        if shortened.is_empty() {
            "fichier".to_string()
        } else {
            shortened
        }
    }

    // --- Internal file serialization ---

    fn write_key_file(
        &self,
        key: &VaultKey,
        code: &str,
        iterations: u32,
    ) -> Result<(), VaultError> {
        if !(1..=MAX_ITERATIONS).contains(&iterations) {
            return Err(VaultError::InvalidInput("bad rounds".to_string()));
        }
        let salt = vault_crypto::random_array::<SALT_BYTES>();
        let mut header = Vec::with_capacity(4 + 4 + SALT_BYTES);
        header.extend_from_slice(KEY_MAGIC);
        header.extend_from_slice(&iterations.to_be_bytes());
        header.extend_from_slice(&salt);
        let wrap = vault_crypto::derive_key(code, &salt, iterations)?;
        let sealed = vault_crypto::seal(&wrap, key.as_bytes(), &header)?;
        let mut out = Vec::with_capacity(header.len() + sealed.len());
        out.extend_from_slice(&header);
        out.extend_from_slice(&sealed);
        self.atomic_write(&self.key_file(), &out)
    }

    fn read_key_file(&self) -> Result<Vec<u8>, VaultError> {
        let path = self.key_file();
        if !path.is_file() {
            return Err(VaultError::Io("no vault".to_string()));
        }
        Ok(fs::read(path)?)
    }

    fn read_index(&self, key: &VaultKey) -> Result<Vec<VaultItem>, VaultError> {
        let path = self.index_file();
        if !path.is_file() {
            return Err(VaultError::Corrupt("index missing".to_string()));
        }
        let sealed = fs::read(path)?;
        let plain = vault_crypto::open(key.as_bytes(), &sealed, INDEX_AAD)?;
        decode_index(&plain)
    }

    fn write_index(&self, key: &VaultKey, items: &[VaultItem]) -> Result<(), VaultError> {
        let plain = encode_index(items)?;
        let sealed = vault_crypto::seal(key.as_bytes(), &plain, INDEX_AAD)?;
        self.atomic_write(&self.index_file(), &sealed)
    }

    fn atomic_write(&self, target: &Path, bytes: &[u8]) -> Result<(), VaultError> {
        fs::create_dir_all(&self.dir)?;
        let file_name = target
            .file_name()
            .and_then(|n| n.to_str())
            .ok_or_else(|| VaultError::Io("invalid target path".to_string()))?;
        let tmp = target
            .parent()
            .unwrap_or(&self.dir)
            .join(format!("{file_name}.tmp"));
        {
            let mut f = File::create(&tmp)?;
            f.write_all(bytes)?;
            f.sync_all()?;
        }
        if fs::rename(&tmp, target).is_err() {
            let _ = fs::remove_file(target);
            fs::rename(&tmp, target)
                .map_err(|_| VaultError::Io(format!("cannot write {file_name}")))?;
        }
        Ok(())
    }
}

fn thumb_aad(id: &str) -> String {
    format!("thumb:{id}")
}

fn new_id() -> String {
    hex::encode(vault_crypto::random_array::<16>())
}

fn is_valid_id(id: &str) -> bool {
    id.len() == 32
        && id
            .bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

fn check_id(id: &str) -> Result<&str, VaultError> {
    if is_valid_id(id) {
        Ok(id)
    } else {
        Err(VaultError::Corrupt("bad id".to_string()))
    }
}

fn walk_files_bytes(dir: &Path) -> u64 {
    let Ok(entries) = fs::read_dir(dir) else {
        return 0;
    };
    let mut sum = 0u64;
    for entry in entries.flatten() {
        let path = entry.path();
        if let Ok(meta) = fs::symlink_metadata(&path) {
            if meta.is_file() {
                sum = sum.saturating_add(meta.len());
            } else if meta.is_dir() {
                sum = sum.saturating_add(walk_files_bytes(&path));
            }
        }
    }
    sum
}

// --- Index binary codec (Java DataOutputStream / DataInputStream + Modified UTF-8) ---

/// Encodes `items` into the exact `DataOutputStream` binary layout stored inside `index.bin`.
pub fn encode_index(items: &[VaultItem]) -> Result<Vec<u8>, VaultError> {
    let mut out = Vec::new();
    out.extend_from_slice(&INDEX_VERSION.to_be_bytes());
    let count: i32 = items
        .len()
        .try_into()
        .map_err(|_| VaultError::InvalidInput("too many vault items".to_string()))?;
    out.extend_from_slice(&count.to_be_bytes());
    for item in items {
        write_java_utf(&mut out, &item.id)?;
        write_java_utf(&mut out, &item.name)?;
        write_java_utf(&mut out, &item.mime)?;
        out.extend_from_slice(&item.size.to_be_bytes());
        out.extend_from_slice(&item.added_at.to_be_bytes());
        out.push(u8::from(item.has_thumb));
    }
    Ok(out)
}

/// Decodes `index.bin` plaintext written by JVM `DataOutputStream` or [`encode_index`].
pub fn decode_index(plain: &[u8]) -> Result<Vec<VaultItem>, VaultError> {
    let mut pos = 0usize;
    let version = read_be_i32(plain, &mut pos)?;
    if version != INDEX_VERSION {
        return Err(VaultError::Corrupt("unknown index version".to_string()));
    }
    let count = read_be_i32(plain, &mut pos)?;
    if count < 0 {
        return Err(VaultError::Corrupt("negative index count".to_string()));
    }
    let count = count as usize;
    let mut items = Vec::with_capacity(count.min(1024));
    for _ in 0..count {
        let id = read_java_utf(plain, &mut pos)?;
        check_id(&id)?;
        let name = read_java_utf(plain, &mut pos)?;
        let mime = read_java_utf(plain, &mut pos)?;
        let size = read_be_i64(plain, &mut pos)?;
        let added_at = read_be_i64(plain, &mut pos)?;
        let has_thumb = read_u8(plain, &mut pos)? != 0;
        items.push(VaultItem {
            id,
            name,
            mime,
            size,
            added_at,
            has_thumb,
        });
    }
    Ok(items)
}

/// Encodes a Rust UTF-8 string into Java Modified UTF-8 (`DataOutputStream.writeUTF` payload).
///
/// - `U+0000` -> `0xC0 0x80`
/// - `U+0001..=U+007F` -> 1 byte
/// - `U+0080..=U+07FF` -> 2 bytes
/// - `U+0800..=U+FFFF` -> 3 bytes
/// - `U+10000..=U+10FFFF` -> UTF-16 surrogate pair encoded as two 3-byte CESU-8 sequences (6 bytes)
pub fn encode_mutf8(s: &str) -> Result<Vec<u8>, VaultError> {
    let mut out = Vec::with_capacity(s.len());
    for unit in s.encode_utf16() {
        let u = u32::from(unit);
        if (0x0001..=0x007F).contains(&u) {
            out.push(u as u8);
        } else if u <= 0x07FF {
            out.push((0xC0 | ((u >> 6) & 0x1F)) as u8);
            out.push((0x80 | (u & 0x3F)) as u8);
        } else {
            out.push((0xE0 | ((u >> 12) & 0x0F)) as u8);
            out.push((0x80 | ((u >> 6) & 0x3F)) as u8);
            out.push((0x80 | (u & 0x3F)) as u8);
        }
    }
    if out.len() > u16::MAX as usize {
        return Err(VaultError::InvalidInput("UTF string too long".to_string()));
    }
    Ok(out)
}

/// Decodes Java Modified UTF-8 bytes (`DataInputStream.readUTF` payload) into a Rust `String`.
pub fn decode_mutf8(bytes: &[u8]) -> Result<String, VaultError> {
    let mut units = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        let b0 = bytes[i];
        match b0 >> 4 {
            0..=7 => {
                units.push(u16::from(b0));
                i += 1;
            }
            12 | 13 => {
                if i + 2 > bytes.len() {
                    return Err(VaultError::Corrupt(
                        "truncated 2-byte modified UTF-8".to_string(),
                    ));
                }
                let b1 = bytes[i + 1];
                if (b1 & 0xC0) != 0x80 {
                    return Err(VaultError::Corrupt(
                        "malformed 2-byte modified UTF-8".to_string(),
                    ));
                }
                units.push((u16::from(b0 & 0x1F) << 6) | u16::from(b1 & 0x3F));
                i += 2;
            }
            14 => {
                if i + 3 > bytes.len() {
                    return Err(VaultError::Corrupt(
                        "truncated 3-byte modified UTF-8".to_string(),
                    ));
                }
                let b1 = bytes[i + 1];
                let b2 = bytes[i + 2];
                if (b1 & 0xC0) != 0x80 || (b2 & 0xC0) != 0x80 {
                    return Err(VaultError::Corrupt(
                        "malformed 3-byte modified UTF-8".to_string(),
                    ));
                }
                units.push(
                    (u16::from(b0 & 0x0F) << 12)
                        | (u16::from(b1 & 0x3F) << 6)
                        | u16::from(b2 & 0x3F),
                );
                i += 3;
            }
            _ => {
                return Err(VaultError::Corrupt(
                    "invalid leading byte in modified UTF-8".to_string(),
                ));
            }
        }
    }
    String::from_utf16(&units)
        .map_err(|_| VaultError::Corrupt("invalid UTF-16 surrogate in modified UTF-8".to_string()))
}

fn write_java_utf(out: &mut Vec<u8>, s: &str) -> Result<(), VaultError> {
    let encoded = encode_mutf8(s)?;
    out.extend_from_slice(&(encoded.len() as u16).to_be_bytes());
    out.extend_from_slice(&encoded);
    Ok(())
}

fn read_java_utf(buf: &[u8], pos: &mut usize) -> Result<String, VaultError> {
    if *pos + 2 > buf.len() {
        return Err(VaultError::Corrupt("truncated UTF length".to_string()));
    }
    let len = u16::from_be_bytes([buf[*pos], buf[*pos + 1]]) as usize;
    *pos += 2;
    if *pos + len > buf.len() {
        return Err(VaultError::Corrupt("truncated UTF payload".to_string()));
    }
    let s = decode_mutf8(&buf[*pos..*pos + len])?;
    *pos += len;
    Ok(s)
}

fn read_be_i32(buf: &[u8], pos: &mut usize) -> Result<i32, VaultError> {
    if *pos + 4 > buf.len() {
        return Err(VaultError::Corrupt("truncated i32".to_string()));
    }
    let v = i32::from_be_bytes(buf[*pos..*pos + 4].try_into().unwrap());
    *pos += 4;
    Ok(v)
}

fn read_be_i64(buf: &[u8], pos: &mut usize) -> Result<i64, VaultError> {
    if *pos + 8 > buf.len() {
        return Err(VaultError::Corrupt("truncated i64".to_string()));
    }
    let v = i64::from_be_bytes(buf[*pos..*pos + 8].try_into().unwrap());
    *pos += 8;
    Ok(v)
}

fn read_u8(buf: &[u8], pos: &mut usize) -> Result<u8, VaultError> {
    if *pos + 1 > buf.len() {
        return Err(VaultError::Corrupt("truncated u8".to_string()));
    }
    let v = buf[*pos];
    *pos += 1;
    Ok(v)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;
    use std::sync::atomic::{AtomicU64, Ordering};

    const FAST: u32 = 1_000;
    static TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

    struct TempDir(PathBuf);

    impl TempDir {
        fn new(prefix: &str) -> Self {
            let n = TMP_COUNTER.fetch_add(1, Ordering::Relaxed);
            let dir =
                std::env::temp_dir().join(format!("gulp-sec-{prefix}-{}-{n}", std::process::id()));
            let _ = fs::remove_dir_all(&dir);
            fs::create_dir_all(&dir).unwrap();
            Self(dir)
        }
    }

    impl Drop for TempDir {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    fn sample_bytes(n: usize, seed: usize) -> Vec<u8> {
        (0..n).map(|i| ((i * 31 + seed) % 251) as u8).collect()
    }

    #[test]
    fn create_unlock_and_wrong_code() {
        let tmp = TempDir::new("create");
        let store = VaultStore::new(tmp.0.join("vault"));
        assert!(!store.exists());
        let _key = store.create("482916", FAST).unwrap();
        assert!(store.exists());
        // Exact GVK1 file length: 4 magic + 4 rounds + 16 salt + 12 IV + 32 key + 16 tag = 84 bytes.
        assert_eq!(
            84,
            fs::metadata(store.dir().join("vault.key")).unwrap().len()
        );

        let reopened = store.unlock("482916").unwrap();
        assert!(store.items(&reopened).unwrap().is_empty());

        assert_eq!(
            Err(VaultError::WrongCode),
            store.unlock("482917").map(|_| ())
        );
        assert!(matches!(
            store.create("111111", FAST),
            Err(VaultError::AlreadyExists(_))
        ));
    }

    #[test]
    fn files_go_in_and_come_back_out() {
        let tmp = TempDir::new("roundtrip");
        let store = VaultStore::new(tmp.0.join("vault"));
        let mut key = store.create("482916", FAST).unwrap();
        let photo = sample_bytes(200_000, 7);
        let thumb_data = sample_bytes(500, 3);
        let item = store
            .add(
                &key,
                "DCIM/IMG_0042.jpg",
                "image/jpeg",
                Cursor::new(&photo),
                Some(&thumb_data),
                1_000,
                |_| {},
            )
            .unwrap();
        let note = store
            .add(
                &key,
                "note.txt",
                "text/plain",
                Cursor::new(b"secret"),
                None,
                2_000,
                |_| {},
            )
            .unwrap();
        assert_eq!("IMG_0042.jpg", item.name);
        assert_eq!(200_000, item.size);
        assert_eq!(VaultKind::Photo, item.kind());
        assert_eq!(VaultKind::Text, note.kind());

        key.wipe();
        assert_eq!([0u8; KEY_BYTES], *key.as_bytes());

        let again = store.unlock("482916").unwrap();
        let items = store.items(&again).unwrap();
        assert_eq!(vec![item.clone(), note.clone()], items);

        let mut streamed = Vec::new();
        store
            .open(&again, &items[0])
            .unwrap()
            .read_to_end(&mut streamed)
            .unwrap();
        assert_eq!(photo, streamed);
        assert_eq!(Some(thumb_data), store.thumb(&again, &items[0]));
        assert_eq!(None, store.thumb(&again, &items[1]));
        assert_eq!(
            b"secret".to_vec(),
            store.read_all(&again, &items[1], 1_000).unwrap()
        );

        // Nothing readable on disk: no filename, no plaintext, no MIME type.
        let mut all_disk = Vec::new();
        for entry in [
            store.dir().join("vault.key"),
            store.dir().join("index.bin"),
            store.dir().join("items").join(format!("{}.bin", item.id)),
            store.dir().join("items").join(format!("{}.jpg", item.id)),
            store.dir().join("items").join(format!("{}.bin", note.id)),
        ] {
            all_disk.extend_from_slice(&fs::read(entry).unwrap());
        }
        let latin1: String = all_disk.iter().map(|&b| b as char).collect();
        assert!(!latin1.contains("IMG_0042"));
        assert!(!latin1.contains("secret"));
        assert!(!latin1.contains("image/jpeg"));
    }

    #[test]
    fn remove_and_orphans() {
        let tmp = TempDir::new("orphans");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();
        let a = store
            .add(
                &key,
                "a.jpg",
                "image/jpeg",
                Cursor::new(sample_bytes(10, 7)),
                Some(&sample_bytes(5, 7)),
                100,
                |_| {},
            )
            .unwrap();
        let b = store
            .add(
                &key,
                "b.pdf",
                "application/pdf",
                Cursor::new(sample_bytes(10, 7)),
                None,
                200,
                |_| {},
            )
            .unwrap();

        let mut to_remove = HashSet::new();
        to_remove.insert(a.id.clone());
        store.remove(&key, &to_remove).unwrap();
        assert_eq!(vec![b.clone()], store.items(&key).unwrap());
        assert_eq!(1, fs::read_dir(store.dir().join("items")).unwrap().count());

        fs::write(
            store
                .dir()
                .join("items/0123456789abcdef0123456789abcdef.bin"),
            sample_bytes(3, 7),
        )
        .unwrap();
        // Simulated Android Keystore fingerprint file in vault root must NOT be touched by clean_orphans.
        fs::write(store.dir().join("fingerprint.bin"), b"fake-fp").unwrap();
        assert_eq!(1, store.clean_orphans(&key).unwrap());
        assert_eq!(vec![b], store.items(&key).unwrap());
        assert!(store.dir().join("fingerprint.bin").is_file());
        assert!(store.used_bytes() > 0);
    }

    #[test]
    fn new_code_keeps_the_files() {
        let tmp = TempDir::new("chcode");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();
        store
            .add(
                &key,
                "a.txt",
                "text/plain",
                Cursor::new(b"hello"),
                None,
                1,
                |_| {},
            )
            .unwrap();
        store.change_code(&key, "73195004", FAST).unwrap();
        assert_eq!(
            Err(VaultError::WrongCode),
            store.unlock("482916").map(|_| ())
        );
        let again = store.unlock("73195004").unwrap();
        let items = store.items(&again).unwrap();
        assert_eq!(1, items.len());
        assert_eq!(
            b"hello".to_vec(),
            store.read_all(&again, &items[0], 100).unwrap()
        );
    }

    #[test]
    fn raw_key_unlocks_only_its_vault() {
        let tmp = TempDir::new("rawkey");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();
        let unlocked = store.unlock_raw(&*key.export()).unwrap();
        assert_eq!(0, store.items(&unlocked).unwrap().len());
        let random_master = vault_crypto::random_array::<KEY_BYTES>();
        assert_eq!(
            Err(VaultError::WrongCode),
            store.unlock_raw(&random_master).map(|_| ())
        );
    }

    #[test]
    fn destroy_leaves_nothing() {
        let tmp = TempDir::new("destroy");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();
        store
            .add(
                &key,
                "a.txt",
                "text/plain",
                Cursor::new(b"hello"),
                None,
                1,
                |_| {},
            )
            .unwrap();
        store.destroy().unwrap();
        assert!(!store.exists());
        assert!(!store.dir().exists());
    }

    #[test]
    fn mutf8_emoji_and_nul_wire_compatibility() {
        // Exact JVM DataOutputStream.writeUTF golden vectors (verified with OpenJDK 21):
        let mut framed = Vec::new();
        write_java_utf(&mut framed, "📸 vacances.jpg").unwrap();
        assert_eq!(
            "0013eda0bdedb3b820766163616e6365732e6a7067",
            hex::encode(&framed)
        );
        let mut pos = 0;
        assert_eq!("📸 vacances.jpg", read_java_utf(&framed, &mut pos).unwrap());
        assert_eq!(framed.len(), pos);

        let mut framed_nul = Vec::new();
        write_java_utf(&mut framed_nul, "a\0é").unwrap();
        assert_eq!("000561c080c3a9", hex::encode(&framed_nul));
        assert_eq!("a\0é", decode_mutf8(&framed_nul[2..]).unwrap());

        let mut framed_mix = Vec::new();
        write_java_utf(&mut framed_mix, "📸 été 2026 — Café 🔥.jpg").unwrap();
        assert_eq!(
            "0026eda0bdedb3b820c3a974c3a9203230323620e2809420436166c3a920eda0bdedb4a52e6a7067",
            hex::encode(&framed_mix)
        );

        // Full vault index round-trip with emoji + French accents.
        let tmp = TempDir::new("mutf8");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();
        let added = store
            .add(
                &key,
                "📸 été 2026 — Café 🔥.jpg",
                "image/jpeg",
                Cursor::new(b"jpg"),
                None,
                42,
                |_| {},
            )
            .unwrap();
        let back = store.items(&key).unwrap();
        assert_eq!(vec![added], back);
        assert_eq!("📸 été 2026 — Café 🔥.jpg", back[0].name);
    }

    #[test]
    fn vault_key_header_tamper_and_file_path_io() {
        let tmp = TempDir::new("tamper");
        let store = VaultStore::new(tmp.0.join("vault"));
        let key = store.create("482916", FAST).unwrap();

        // File-path add_file + export_to_file round-trip (FFI path-based boundary).
        let src = tmp.0.join("input.bin");
        let dst = tmp.0.join("output.bin");
        let data = sample_bytes(150_000, 13);
        fs::write(&src, &data).unwrap();
        let item = store
            .add_file(&key, "input.bin", "", &src, None, 9_999, |_| {})
            .unwrap();
        assert_eq!("application/octet-stream", item.mime);
        let written = store.export_to_file(&key, &item, &dst).unwrap();
        assert_eq!(data.len() as u64, written);
        assert_eq!(data, fs::read(&dst).unwrap());

        // Tampering with salt byte in vault.key header must fail GCM AAD authentication (WrongCode).
        let key_path = store.dir().join("vault.key");
        let original_key = fs::read(&key_path).unwrap();
        let mut tampered_salt = original_key.clone();
        tampered_salt[10] ^= 0xFF;
        fs::write(&key_path, &tampered_salt).unwrap();
        assert_eq!(
            Err(VaultError::WrongCode),
            store.unlock("482916").map(|_| ())
        );

        // Tampering with magic -> Corrupt.
        let mut bad_magic = original_key;
        bad_magic[0] = b'X';
        fs::write(&key_path, &bad_magic).unwrap();
        assert!(matches!(
            store.unlock("482916"),
            Err(VaultError::Corrupt(_))
        ));
    }

    #[test]
    fn code_rules_and_throttle_and_clean_name_and_kinds() {
        assert!(VaultCode::is_valid("482916"));
        assert!(VaultCode::is_valid("482916482916"));
        assert!(!VaultCode::is_valid("48291"));
        assert!(!VaultCode::is_valid("4829164829164"));
        assert!(!VaultCode::is_valid("48a916"));
        assert!(VaultCode::is_weak("000000"));
        assert!(VaultCode::is_weak("123456"));
        assert!(VaultCode::is_weak("987654"));
        assert!(!VaultCode::is_weak("482916"));
        assert!(!VaultCode::is_weak("121212"));

        assert_eq!(0, VaultThrottle::wait_millis(0));
        assert_eq!(0, VaultThrottle::wait_millis(4));
        assert_eq!(30_000, VaultThrottle::wait_millis(5));
        assert_eq!(60_000, VaultThrottle::wait_millis(6));
        assert_eq!(120_000, VaultThrottle::wait_millis(7));
        assert_eq!(15 * 60_000, VaultThrottle::wait_millis(40));

        assert_eq!(
            "photo.jpg",
            VaultStore::clean_name("/storage/emulated/0/DCIM/photo.jpg")
        );
        assert_eq!("fichier", VaultStore::clean_name("  "));
        let long = format!("{}.jpg", "a".repeat(300));
        let cleaned = VaultStore::clean_name(&long);
        assert_eq!(120, cleaned.chars().count());
        assert!(cleaned.ends_with(".jpg"));

        assert_eq!(VaultKind::Video, VaultKind::of("video/mp4"));
        assert_eq!(VaultKind::Audio, VaultKind::of("audio/ogg"));
        assert_eq!(VaultKind::Pdf, VaultKind::of("application/pdf"));
        assert_eq!(VaultKind::Other, VaultKind::of("application/zip"));

        assert_eq!("0 fichier", VaultWords::files(0));
        assert_eq!("1 fichier", VaultWords::files(1));
        assert_eq!("3 fichiers", VaultWords::files(3));
        assert_eq!("820 Ko", VaultWords::size(820_500));
        assert_eq!("1,4 Mo", VaultWords::size(1_400_000));
        assert_eq!("45 s", VaultWords::wait(45));
        assert_eq!("2 min", VaultWords::wait(61));
    }
}
