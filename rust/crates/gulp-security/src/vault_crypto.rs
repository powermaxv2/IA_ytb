//! Cryptographic primitives for Gulp's Coffre-fort (`VaultCrypto.kt` mirror).
//!
//! Every file in the vault uses AES-256-GCM:
//! - The 32-byte master key is wrapped with a key derived from the user's code via
//!   PBKDF2-HMAC-SHA256 (`310_000` rounds by default, RFC 8018).
//! - Small blobs (`vault.key` payload, `index.bin`, `items/<id>.jpg`) use
//!   `iv[12] || ciphertext || tag[16]`.
//! - Large files (`items/<id>.bin`) use the `GVF1` chunked format:
//!   `b"GVF1" || prefix[8] || chunk_size_be[4]` followed by one or more chunks
//!   (`ciphertext || tag[16]`), each with nonce `prefix[8] || index_be[4]` and
//!   AAD `id_utf8 || index_be[4] || last_flag[1]`.

use aes_gcm::{
    aead::{Aead, Payload},
    Aes256Gcm, KeyInit, Nonce,
};
use gulp_foundation::GulpError;
use pbkdf2::pbkdf2_hmac;
use rand::Rng;
use sha2::Sha256;
use std::io::{self, ErrorKind, Read, Write};
use subtle::ConstantTimeEq;
use zeroize::Zeroizing;

/// Master and wrapping key length in bytes (AES-256).
pub const KEY_BYTES: usize = 32;
/// PBKDF2 salt length in bytes.
pub const SALT_BYTES: usize = 16;
/// AES-GCM nonce (IV) length in bytes.
pub const IV_BYTES: usize = 12;
/// AES-GCM authentication tag length in bytes.
pub const TAG_BYTES: usize = 16;
/// Default plaintext chunk size for `GVF1` streams (64 KiB).
pub const CHUNK: usize = 64 * 1024;
/// Maximum allowed chunk size accepted by `GVF1` decoders (16 MiB).
pub const MAX_CHUNK: usize = 16 * 1024 * 1024;
/// Default PBKDF2-HMAC-SHA256 iteration count (~1 s on a mid-range phone).
pub const ITERATIONS: u32 = 310_000;
/// 4-byte ASCII magic header of chunked vault files.
pub const FILE_MAGIC: &[u8; 4] = b"GVF1";
/// Length of the per-file random nonce prefix in `GVF1` headers.
pub const PREFIX_BYTES: usize = 8;

/// Errors returned by vault cryptographic and storage operations.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum VaultError {
    /// The code/key did not match (or a small sealed blob was tampered with).
    #[error("wrong code")]
    WrongCode,
    /// A vault file is malformed, truncated, has an invalid header/ID, or failed chunk auth.
    #[error("{0}")]
    Corrupt(String),
    /// Invalid caller-supplied argument (e.g., invalid PIN format or zero iterations).
    #[error("{0}")]
    InvalidInput(String),
    /// A vault already exists in the target directory.
    #[error("{0}")]
    AlreadyExists(String),
    /// Filesystem or stream I/O failure.
    #[error("{0}")]
    Io(String),
}

impl From<io::Error> for VaultError {
    fn from(err: io::Error) -> Self {
        Self::Io(err.to_string())
    }
}

impl From<VaultError> for GulpError {
    fn from(err: VaultError) -> Self {
        match err {
            VaultError::WrongCode => GulpError::SecurityViolation("wrong code".to_string()),
            VaultError::Corrupt(msg) => GulpError::ParseError(msg),
            VaultError::InvalidInput(msg) | VaultError::AlreadyExists(msg) => {
                GulpError::InvalidInput(msg)
            }
            VaultError::Io(msg) => GulpError::Io(msg),
        }
    }
}

/// Fills a vector of `n` cryptographically secure random bytes.
pub fn random_bytes(n: usize) -> Vec<u8> {
    let mut buf = vec![0u8; n];
    rand::rng().fill_bytes(&mut buf);
    buf
}

/// Generates a fixed-size array of cryptographically secure random bytes.
pub fn random_array<const N: usize>() -> [u8; N] {
    let mut buf = [0u8; N];
    rand::rng().fill_bytes(&mut buf);
    buf
}

/// Derives a 32-byte key from `code` and `salt` using PBKDF2-HMAC-SHA256 (RFC 8018).
///
/// Matches `VaultCrypto.deriveKey` on JVM / Android 7+.
pub fn derive_key(
    code: &str,
    salt: &[u8],
    iterations: u32,
) -> Result<Zeroizing<[u8; KEY_BYTES]>, VaultError> {
    if iterations == 0 {
        return Err(VaultError::InvalidInput(
            "iterations must be > 0".to_string(),
        ));
    }
    let mut out = Zeroizing::new([0u8; KEY_BYTES]);
    pbkdf2_hmac::<Sha256>(code.as_bytes(), salt, iterations, out.as_mut());
    Ok(out)
}

/// General-length PBKDF2-HMAC-SHA256 helper matching `VaultCrypto.pbkdf2`.
pub fn pbkdf2_sha256(
    password: &[u8],
    salt: &[u8],
    iterations: u32,
    length: usize,
) -> Result<Zeroizing<Vec<u8>>, VaultError> {
    if password.is_empty() {
        return Err(VaultError::InvalidInput("empty code".to_string()));
    }
    if iterations == 0 {
        return Err(VaultError::InvalidInput(
            "iterations must be > 0".to_string(),
        ));
    }
    let mut out = Zeroizing::new(vec![0u8; length]);
    pbkdf2_hmac::<Sha256>(password, salt, iterations, out.as_mut_slice());
    Ok(out)
}

/// Seals `plain` with AES-256-GCM under `key` and `aad`: returns `iv[12] || ciphertext || tag[16]`.
pub fn seal(key: &[u8; KEY_BYTES], plain: &[u8], aad: &[u8]) -> Result<Vec<u8>, VaultError> {
    let iv = random_array::<IV_BYTES>();
    seal_with_iv(key, &iv, plain, aad)
}

/// Deterministic helper for tests and internal use: seals `plain` with an explicit 12-byte `iv`.
pub(crate) fn seal_with_iv(
    key: &[u8; KEY_BYTES],
    iv: &[u8; IV_BYTES],
    plain: &[u8],
    aad: &[u8],
) -> Result<Vec<u8>, VaultError> {
    let cipher = Aes256Gcm::new_from_slice(key)
        .map_err(|_| VaultError::InvalidInput("invalid AES-256 key length".to_string()))?;
    let nonce: Nonce<_> = (*iv).into();
    let ct = cipher
        .encrypt(&nonce, Payload { msg: plain, aad })
        .map_err(|_| VaultError::Corrupt("encryption failed".to_string()))?;
    let mut out = Vec::with_capacity(IV_BYTES + ct.len());
    out.extend_from_slice(iv);
    out.extend_from_slice(&ct);
    Ok(out)
}

/// Opens a blob created by [`seal`].
///
/// Returns [`VaultError::Corrupt`] if shorter than 28 bytes (`IV_BYTES + TAG_BYTES`), and
/// [`VaultError::WrongCode`] on AES-GCM authentication failure (matching `VaultCrypto.open`).
pub fn open(key: &[u8; KEY_BYTES], sealed: &[u8], aad: &[u8]) -> Result<Vec<u8>, VaultError> {
    if sealed.len() < IV_BYTES + TAG_BYTES {
        return Err(VaultError::Corrupt("sealed blob too short".to_string()));
    }
    let cipher = Aes256Gcm::new_from_slice(key)
        .map_err(|_| VaultError::InvalidInput("invalid AES-256 key length".to_string()))?;
    let iv: [u8; IV_BYTES] = sealed[..IV_BYTES]
        .try_into()
        .map_err(|_| VaultError::Corrupt("invalid nonce".to_string()))?;
    let nonce: Nonce<_> = iv.into();
    cipher
        .decrypt(
            &nonce,
            Payload {
                msg: &sealed[IV_BYTES..],
                aad,
            },
        )
        .map_err(|_| VaultError::WrongCode)
}

/// Encrypts `input` into `output` using the chunked `GVF1` format bound to `id`.
///
/// - Empty input produces exactly 1 authenticated chunk (`index = 0`, `last = true`, 16-byte tag).
/// - Exact multiples of `chunk` peek 1 byte ahead so the last full chunk is marked `last = true`
///   with no trailing empty chunk.
/// - Returns total plaintext bytes read.
pub fn encrypt_stream<R, W, F>(
    key: &[u8; KEY_BYTES],
    id: &str,
    input: R,
    output: &mut W,
    chunk: usize,
    mut on_progress: F,
) -> Result<u64, VaultError>
where
    R: Read,
    W: Write,
    F: FnMut(u64),
{
    if chunk == 0 || chunk > MAX_CHUNK {
        return Err(VaultError::InvalidInput("bad chunk size".to_string()));
    }
    let cipher = Aes256Gcm::new_from_slice(key)
        .map_err(|_| VaultError::InvalidInput("invalid AES-256 key length".to_string()))?;
    let prefix = random_array::<PREFIX_BYTES>();
    output.write_all(FILE_MAGIC)?;
    output.write_all(&prefix)?;
    output.write_all(&(chunk as u32).to_be_bytes())?;

    let mut source = PeekReader::new(input);
    let mut buffer = vec![0u8; chunk];
    let mut index: u32 = 0;
    let mut total: u64 = 0;

    loop {
        let n = read_fully(&mut source, &mut buffer)?;
        let last = n < chunk || source.is_eof()?;
        let nonce: Nonce<_> = chunk_nonce(&prefix, index).into();
        let aad = chunk_aad(id, index, last);
        let sealed = cipher
            .encrypt(
                &nonce,
                Payload {
                    msg: &buffer[..n],
                    aad: &aad,
                },
            )
            .map_err(|_| VaultError::Corrupt("chunk encryption failed".to_string()))?;
        output.write_all(&sealed)?;
        total += n as u64;
        on_progress(total);
        if last {
            break;
        }
        index = index
            .checked_add(1)
            .ok_or_else(|| VaultError::Corrupt("too many chunks".to_string()))?;
    }
    output.flush()?;
    Ok(total)
}

/// Streaming reader over the plaintext of a `GVF1` file written by [`encrypt_stream`].
pub struct ChunkReader<R: Read> {
    cipher: Aes256Gcm,
    id: String,
    prefix: [u8; PREFIX_BYTES],
    sealed: Vec<u8>,
    plain: Vec<u8>,
    position: usize,
    index: u32,
    finished: bool,
    source: PeekReader<R>,
}

impl<R: Read> ChunkReader<R> {
    /// Reads and authenticates the next chunk into `self.plain`, returning `Ok(false)` at EOF.
    fn fill(&mut self) -> Result<bool, VaultError> {
        while self.position >= self.plain.len() {
            if self.finished {
                return Ok(false);
            }
            let n = read_fully(&mut self.source, &mut self.sealed)?;
            if n < TAG_BYTES {
                return Err(VaultError::Corrupt("file cut short".to_string()));
            }
            let last = n < self.sealed.len() || self.source.is_eof()?;
            let nonce: Nonce<_> = chunk_nonce(&self.prefix, self.index).into();
            let aad = chunk_aad(&self.id, self.index, last);
            self.plain = self
                .cipher
                .decrypt(
                    &nonce,
                    Payload {
                        msg: &self.sealed[..n],
                        aad: &aad,
                    },
                )
                .map_err(|_| VaultError::Corrupt(format!("chunk {} does not open", self.index)))?;
            self.position = 0;
            self.index = self
                .index
                .checked_add(1)
                .ok_or_else(|| VaultError::Corrupt("chunk index overflow".to_string()))?;
            self.finished = last;
        }
        Ok(true)
    }

    /// Reads the next decrypted chunk slice, preserving typed [`VaultError`] without boxing in `io::Error`.
    pub fn next_chunk(&mut self) -> Result<Option<&[u8]>, VaultError> {
        if !self.fill()? {
            return Ok(None);
        }
        let start = self.position;
        self.position = self.plain.len();
        Ok(Some(&self.plain[start..]))
    }
}

impl<R: Read> Read for ChunkReader<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }
        match self.fill() {
            Ok(false) => Ok(0),
            Ok(true) => {
                let n = buf.len().min(self.plain.len() - self.position);
                buf[..n].copy_from_slice(&self.plain[self.position..self.position + n]);
                self.position += n;
                Ok(n)
            }
            Err(VaultError::Io(msg)) => Err(io::Error::other(msg)),
            Err(err) => Err(io::Error::new(ErrorKind::InvalidData, err)),
        }
    }
}

/// Validates the `GVF1` header and returns a streaming [`ChunkReader`] bound to `id`.
pub fn decrypt_stream<R: Read>(
    key: &[u8; KEY_BYTES],
    id: &str,
    mut input: R,
) -> Result<ChunkReader<R>, VaultError> {
    let mut magic = [0u8; 4];
    let mut prefix = [0u8; PREFIX_BYTES];
    let mut chunk_bytes = [0u8; 4];

    input
        .read_exact(&mut magic)
        .map_err(|_| VaultError::Corrupt("file header cut short".to_string()))?;
    input
        .read_exact(&mut prefix)
        .map_err(|_| VaultError::Corrupt("file header cut short".to_string()))?;
    if !bool::from(magic.ct_eq(FILE_MAGIC)) {
        return Err(VaultError::Corrupt("not a vault file".to_string()));
    }
    input
        .read_exact(&mut chunk_bytes)
        .map_err(|_| VaultError::Corrupt("file header cut short".to_string()))?;
    let chunk = i32::from_be_bytes(chunk_bytes);
    if chunk <= 0 || chunk as usize > MAX_CHUNK {
        return Err(VaultError::Corrupt("bad chunk size".to_string()));
    }
    let chunk_size = chunk as usize;
    let cipher = Aes256Gcm::new_from_slice(key)
        .map_err(|_| VaultError::InvalidInput("invalid AES-256 key length".to_string()))?;

    Ok(ChunkReader {
        cipher,
        id: id.to_string(),
        prefix,
        sealed: vec![0u8; chunk_size + TAG_BYTES],
        plain: Vec::new(),
        position: 0,
        index: 0,
        finished: false,
        source: PeekReader::new(input),
    })
}

/// Decrypts an entire `GVF1` stream into memory, enforcing a maximum plaintext `limit` in bytes.
pub fn decrypt_all<R: Read>(
    key: &[u8; KEY_BYTES],
    id: &str,
    input: R,
    limit: u64,
) -> Result<Vec<u8>, VaultError> {
    let mut reader = decrypt_stream(key, id, input)?;
    let mut out = Vec::new();
    while let Some(chunk) = reader.next_chunk()? {
        if (out.len() as u64).saturating_add(chunk.len() as u64) > limit {
            return Err(VaultError::Corrupt(format!(
                "file larger than {limit} bytes"
            )));
        }
        out.extend_from_slice(chunk);
    }
    Ok(out)
}

fn chunk_nonce(prefix: &[u8; PREFIX_BYTES], index: u32) -> [u8; IV_BYTES] {
    let mut nonce = [0u8; IV_BYTES];
    nonce[..PREFIX_BYTES].copy_from_slice(prefix);
    nonce[PREFIX_BYTES..].copy_from_slice(&index.to_be_bytes());
    nonce
}

fn chunk_aad(id: &str, index: u32, last: bool) -> Vec<u8> {
    let id_bytes = id.as_bytes();
    let mut aad = Vec::with_capacity(id_bytes.len() + 5);
    aad.extend_from_slice(id_bytes);
    aad.extend_from_slice(&index.to_be_bytes());
    aad.push(u8::from(last));
    aad
}

/// 1-byte pushback wrapper mirroring Java's `PushbackInputStream(input, 1)`.
struct PeekReader<R: Read> {
    inner: R,
    peeked: Option<u8>,
}

impl<R: Read> PeekReader<R> {
    fn new(inner: R) -> Self {
        Self {
            inner,
            peeked: None,
        }
    }

    fn is_eof(&mut self) -> io::Result<bool> {
        if self.peeked.is_some() {
            return Ok(false);
        }
        let mut one = [0u8; 1];
        loop {
            match self.inner.read(&mut one) {
                Ok(0) => return Ok(true),
                Ok(_) => {
                    self.peeked = Some(one[0]);
                    return Ok(false);
                }
                Err(err) if err.kind() == ErrorKind::Interrupted => continue,
                Err(err) => return Err(err),
            }
        }
    }
}

impl<R: Read> Read for PeekReader<R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() {
            return Ok(0);
        }
        if let Some(b) = self.peeked.take() {
            buf[0] = b;
            if buf.len() == 1 {
                return Ok(1);
            }
            match self.inner.read(&mut buf[1..]) {
                Ok(n) => Ok(1 + n),
                Err(err) if err.kind() == ErrorKind::Interrupted => Ok(1),
                Err(err) => Err(err),
            }
        } else {
            self.inner.read(buf)
        }
    }
}

/// Reads until `buf` is filled or EOF is reached (retrying on `EINTR`).
fn read_fully<R: Read>(reader: &mut R, buf: &mut [u8]) -> io::Result<usize> {
    let mut n = 0;
    while n < buf.len() {
        match reader.read(&mut buf[n..]) {
            Ok(0) => break,
            Ok(r) => n += r,
            Err(err) if err.kind() == ErrorKind::Interrupted => continue,
            Err(err) => return Err(err),
        }
    }
    Ok(n)
}

#[cfg(test)]
mod tests {
    use super::*;
    use hmac::Hmac;
    use std::io::Cursor;

    fn sample_bytes(n: usize, seed: usize) -> Vec<u8> {
        (0..n).map(|i| ((i * 31 + seed) % 251) as u8).collect()
    }

    #[test]
    fn pbkdf2_matches_rfc_7914_and_hmac_reference() {
        // RFC 7914 §11 test vector (mirrored from VaultStoreTest.pbkdf2WrittenOutMatchesTheBuiltInOne)
        let dk64 = pbkdf2_sha256(b"passwd", b"salt", 1, 64).unwrap();
        assert_eq!("55ac046e56e3089f", hex::encode(&dk64[..8]));

        // Cross-check against pbkdf2 generic over Hmac<Sha256> directly.
        let mut via_hmac = [0u8; 32];
        pbkdf2::pbkdf2::<Hmac<Sha256>>(b"482916", b"salt", 2_000, &mut via_hmac)
            .expect("pbkdf2 with hmac");
        let via_derive = derive_key("482916", b"salt", 2_000).unwrap();
        assert_eq!(via_hmac, *via_derive);
        let via_helper = pbkdf2_sha256(b"482916", b"salt", 2_000, 32).unwrap();
        assert_eq!(via_hmac.as_slice(), via_helper.as_slice());
    }

    #[test]
    fn small_blob_seal_open_and_errors() {
        let key = random_array::<KEY_BYTES>();
        let sealed = seal(&key, b"secret payload", b"aad-header").unwrap();
        assert_eq!(IV_BYTES + b"secret payload".len() + TAG_BYTES, sealed.len());
        assert_eq!(
            b"secret payload".to_vec(),
            open(&key, &sealed, b"aad-header").unwrap()
        );
        // Wrong AAD -> WrongCode
        assert_eq!(
            Err(VaultError::WrongCode),
            open(&key, &sealed, b"wrong-aad")
        );
        // Wrong key -> WrongCode
        let other = random_array::<KEY_BYTES>();
        assert_eq!(
            Err(VaultError::WrongCode),
            open(&other, &sealed, b"aad-header")
        );
        // Too short (< 28 bytes) -> Corrupt
        assert!(matches!(
            open(&key, &sealed[..IV_BYTES + TAG_BYTES - 1], b"aad-header"),
            Err(VaultError::Corrupt(_))
        ));
    }

    #[test]
    fn streams_round_trip_at_every_size_including_empty_and_exact_multiples() {
        let key = random_array::<KEY_BYTES>();
        for size in [0usize, 1, 15, 16, 100, 1024, 1025, 4096, 10_000] {
            let plain = sample_bytes(size, 7);
            let mut sealed = Vec::new();
            let mut progress_seen = Vec::new();
            let written = encrypt_stream(
                &key,
                "abc",
                Cursor::new(&plain),
                &mut sealed,
                1024,
                |done| progress_seen.push(done),
            )
            .unwrap();
            assert_eq!(size as u64, written);
            assert_eq!(progress_seen.last().copied(), Some(size as u64));

            // Check exact on-disk chunk count framing:
            // - 0 bytes -> 16B header + 16B tag = 32B
            // - 1024 bytes -> 16B header + 1024B + 16B tag = 1056B (no trailing empty chunk!)
            // - 4096 bytes -> 16B header + 4 * (1024 + 16) = 4176B
            if size == 0 {
                assert_eq!(16 + TAG_BYTES, sealed.len());
            } else if size == 1024 {
                assert_eq!(16 + 1024 + TAG_BYTES, sealed.len());
            } else if size == 4096 {
                assert_eq!(16 + 4 * (1024 + TAG_BYTES), sealed.len());
            }

            if size > 32 {
                assert!(!sealed.windows(32).any(|w| w == &plain[..32]));
            }

            let back = decrypt_all(&key, "abc", Cursor::new(&sealed), u64::MAX).unwrap();
            assert_eq!(plain, back, "round-trip mismatch at size {size}");

            // Also test via std::io::Read trait with small reads.
            let mut reader = decrypt_stream(&key, "abc", Cursor::new(&sealed)).unwrap();
            let mut streamed = Vec::new();
            let mut small = [0u8; 37];
            loop {
                let n = reader.read(&mut small).unwrap();
                if n == 0 {
                    break;
                }
                streamed.extend_from_slice(&small[..n]);
            }
            assert_eq!(plain, streamed, "Read trait mismatch at size {size}");
        }
    }

    #[test]
    fn file_cut_short_moved_flipped_or_wrong_key_does_not_open() {
        let key = random_array::<KEY_BYTES>();
        let plain = sample_bytes(4096, 7);
        let mut sealed = Vec::new();
        encrypt_stream(&key, "abc", Cursor::new(&plain), &mut sealed, 1024, |_| {}).unwrap();

        // Exactly one chunk removed: every remaining chunk is valid, but the last remaining
        // chunk has `last = false` in its AAD, so truncation MUST be detected.
        let one_chunk = 1024 + TAG_BYTES;
        let cut = &sealed[..sealed.len() - one_chunk];
        assert!(matches!(
            decrypt_all(&key, "abc", Cursor::new(cut), u64::MAX),
            Err(VaultError::Corrupt(_))
        ));

        // Same bytes under another file's ID.
        assert!(matches!(
            decrypt_all(&key, "abd", Cursor::new(&sealed), u64::MAX),
            Err(VaultError::Corrupt(_))
        ));

        // One bit flipped.
        let mut flipped = sealed.clone();
        flipped[40] ^= 1;
        assert!(matches!(
            decrypt_all(&key, "abc", Cursor::new(&flipped), u64::MAX),
            Err(VaultError::Corrupt(_))
        ));

        // Different key -> Corrupt on chunk stream (mirrors VaultCrypto.ChunkReader).
        let other = random_array::<KEY_BYTES>();
        assert!(matches!(
            decrypt_all(&other, "abc", Cursor::new(&sealed), u64::MAX),
            Err(VaultError::Corrupt(_))
        ));

        // Limit enforcement.
        assert!(matches!(
            decrypt_all(&key, "abc", Cursor::new(&sealed), 2048),
            Err(VaultError::Corrupt(_))
        ));
    }
}
