//! UniFFI bindings for `gulp-security`: vault crypto/code/throttle, passwords, and ZIP safety.

use std::fs::File;
use std::io::{BufReader, BufWriter, Write};
use std::path::Path;

use gulp_security::{
    passwords::{self, PasswordMode, PasswordOptions, Separator, Strength},
    vault_crypto::{self, CHUNK, KEY_BYTES},
    vault_store::{VaultCode, VaultThrottle},
    zip_safety::{ZipCentralDirectory, ZipNames},
};

use crate::FfiError;

fn key_array(key: &[u8]) -> Result<[u8; KEY_BYTES], FfiError> {
    key.try_into().map_err(|_| FfiError::InvalidInput {
        message: format!("expected {KEY_BYTES}-byte AES-256 key, got {}", key.len()),
    })
}

/// Password generator mode.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPasswordMode {
    Random,
    Passphrase,
    Pin,
    Check,
}

impl From<FfiPasswordMode> for PasswordMode {
    fn from(m: FfiPasswordMode) -> Self {
        match m {
            FfiPasswordMode::Random => Self::Random,
            FfiPasswordMode::Passphrase => Self::Passphrase,
            FfiPasswordMode::Pin => Self::Pin,
            FfiPasswordMode::Check => Self::Check,
        }
    }
}

impl From<PasswordMode> for FfiPasswordMode {
    fn from(m: PasswordMode) -> Self {
        match m {
            PasswordMode::Random => Self::Random,
            PasswordMode::Passphrase => Self::Passphrase,
            PasswordMode::Pin => Self::Pin,
            PasswordMode::Check => Self::Check,
        }
    }
}

/// Word separator for passphrases.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiSeparator {
    Dash,
    Dot,
    Underscore,
    Space,
}

impl From<FfiSeparator> for Separator {
    fn from(s: FfiSeparator) -> Self {
        match s {
            FfiSeparator::Dash => Self::Dash,
            FfiSeparator::Dot => Self::Dot,
            FfiSeparator::Underscore => Self::Underscore,
            FfiSeparator::Space => Self::Space,
        }
    }
}

/// Five-step password strength gauge.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPasswordStrength {
    VeryWeak,
    Weak,
    Fair,
    Strong,
    VeryStrong,
}

impl From<Strength> for FfiPasswordStrength {
    fn from(s: Strength) -> Self {
        match s {
            Strength::VeryWeak => Self::VeryWeak,
            Strength::Weak => Self::Weak,
            Strength::Fair => Self::Fair,
            Strength::Strong => Self::Strong,
            Strength::VeryStrong => Self::VeryStrong,
        }
    }
}

/// Password generator options.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPasswordOptions {
    pub length: u32,
    pub lower: bool,
    pub upper: bool,
    pub digits: bool,
    pub symbols: bool,
    pub avoid_ambiguous: bool,
    pub words: u32,
    pub separator: FfiSeparator,
    pub capitalize: bool,
    pub add_number: bool,
    pub pin_length: u32,
}

impl From<FfiPasswordOptions> for PasswordOptions {
    fn from(o: FfiPasswordOptions) -> Self {
        Self {
            length: o.length as usize,
            lower: o.lower,
            upper: o.upper,
            digits: o.digits,
            symbols: o.symbols,
            avoid_ambiguous: o.avoid_ambiguous,
            words: o.words as usize,
            separator: o.separator.into(),
            capitalize: o.capitalize,
            add_number: o.add_number,
            pin_length: o.pin_length as usize,
        }
    }
}

/// Generated password with entropy estimate and mode.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct FfiGeneratedPassword {
    pub text: String,
    pub bits: f64,
    pub mode: FfiPasswordMode,
}

/// Password strength check result.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct FfiCheckedPassword {
    pub bits: f64,
    pub strength: FfiPasswordStrength,
    pub tips: Vec<String>,
    pub common: bool,
}

/// One entry read from a ZIP central directory.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiZipEntryInfo {
    pub name: String,
    pub size: i64,
    pub compressed_size: i64,
    pub is_directory: bool,
}

/// Result of reading a ZIP central directory.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiCentralDirectoryResult {
    pub entries: Vec<FfiZipEntryInfo>,
    pub total_entries: u32,
    pub truncated: bool,
}

#[uniffi::export]
pub fn vault_pbkdf2_sha256(
    password: Vec<u8>,
    salt: Vec<u8>,
    iterations: u32,
    length: u32,
) -> Result<Vec<u8>, FfiError> {
    let out = vault_crypto::pbkdf2_sha256(&password, &salt, iterations, length as usize)?;
    Ok(out.to_vec())
}

#[uniffi::export]
pub fn vault_seal(key: Vec<u8>, plain: Vec<u8>, aad: Vec<u8>) -> Result<Vec<u8>, FfiError> {
    let k = key_array(&key)?;
    Ok(vault_crypto::seal(&k, &plain, &aad)?)
}

#[uniffi::export]
pub fn vault_open(key: Vec<u8>, sealed: Vec<u8>, aad: Vec<u8>) -> Result<Vec<u8>, FfiError> {
    let k = key_array(&key)?;
    Ok(vault_crypto::open(&k, &sealed, &aad)?)
}

/// Encrypts `input_path` into `output_path` using the chunked `GVF1` format bound to `id`.
/// Returns total plaintext bytes encrypted.
#[uniffi::export]
pub fn vault_encrypt_file(
    key: Vec<u8>,
    id: String,
    input_path: String,
    output_path: String,
) -> Result<u64, FfiError> {
    let k = key_array(&key)?;
    let input = BufReader::new(File::open(&input_path)?);
    let mut output = BufWriter::new(File::create(&output_path)?);
    let total = vault_crypto::encrypt_stream(&k, &id, input, &mut output, CHUNK, |_| {})?;
    output.flush()?;
    Ok(total)
}

/// Decrypts a `GVF1` file at `input_path` into `output_path` verifying `id`.
/// Returns total plaintext bytes written.
#[uniffi::export]
pub fn vault_decrypt_file(
    key: Vec<u8>,
    id: String,
    input_path: String,
    output_path: String,
) -> Result<u64, FfiError> {
    let k = key_array(&key)?;
    let input = BufReader::new(File::open(&input_path)?);
    let mut reader = vault_crypto::decrypt_stream(&k, &id, input)?;
    let mut output = BufWriter::new(File::create(&output_path)?);
    let mut total = 0u64;
    while let Some(chunk) = reader.next_chunk()? {
        output.write_all(chunk)?;
        total += chunk.len() as u64;
    }
    output.flush()?;
    Ok(total)
}

#[uniffi::export]
pub fn vault_code_is_valid(code: String) -> bool {
    VaultCode::is_valid(&code)
}

#[uniffi::export]
pub fn vault_code_is_weak(code: String) -> bool {
    VaultCode::is_weak(&code)
}

#[uniffi::export]
pub fn vault_throttle_wait_millis(failures: i32) -> i64 {
    VaultThrottle::wait_millis(failures)
}

#[uniffi::export]
pub fn password_generate(
    mode: FfiPasswordMode,
    options: FfiPasswordOptions,
) -> FfiGeneratedPassword {
    let opts: PasswordOptions = options.into();
    let gen = passwords::generate(mode.into(), &opts);
    FfiGeneratedPassword {
        text: gen.text,
        bits: gen.bits,
        mode: gen.mode.into(),
    }
}

#[uniffi::export]
pub fn password_check(password: String) -> FfiCheckedPassword {
    let checked = passwords::check(&password);
    let strength = checked.strength().into();
    FfiCheckedPassword {
        bits: checked.bits,
        strength,
        tips: checked.tips,
        common: checked.common,
    }
}

#[uniffi::export]
pub fn password_crack_time(bits: f64) -> String {
    passwords::crack_time(bits)
}

#[uniffi::export]
pub fn password_word_count() -> u32 {
    passwords::word_count() as u32
}

#[uniffi::export]
pub fn zip_warning(name: String) -> Option<String> {
    ZipNames::warning(&name)
}

#[uniffi::export]
pub fn zip_display(name: String) -> String {
    ZipNames::display(&name)
}

#[uniffi::export]
pub fn zip_read_central_directory(
    path: String,
    max_entries: u32,
) -> Option<FfiCentralDirectoryResult> {
    ZipCentralDirectory::read(Path::new(&path), max_entries as usize).map(|res| {
        let truncated = res.entries.len() < res.total_entries;
        FfiCentralDirectoryResult {
            entries: res
                .entries
                .into_iter()
                .map(|e| FfiZipEntryInfo {
                    name: e.name,
                    size: e.size,
                    compressed_size: e.compressed_size,
                    is_directory: e.is_directory,
                })
                .collect(),
            total_entries: res.total_entries as u32,
            truncated,
        }
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn vault_seal_open_and_file_roundtrip() {
        let key = vault_pbkdf2_sha256(b"123456".to_vec(), b"0123456789abcdef".to_vec(), 1000, 32)
            .unwrap();
        assert_eq!(32, key.len());

        let sealed = vault_seal(key.clone(), b"secret".to_vec(), b"aad".to_vec()).unwrap();
        let plain = vault_open(key.clone(), sealed.clone(), b"aad".to_vec()).unwrap();
        assert_eq!(b"secret", plain.as_slice());
        assert!(matches!(
            vault_open(vec![0u8; 32], sealed, b"aad".to_vec()),
            Err(FfiError::WrongCode { .. })
        ));

        let dir = std::env::temp_dir().join(format!("gulp-ffi-vault-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("in.bin");
        let enc = dir.join("out.gvf");
        let dec = dir.join("dec.bin");
        std::fs::write(&src, b"hello vault stream").unwrap();

        let written = vault_encrypt_file(
            key.clone(),
            "item-1".into(),
            src.to_string_lossy().into_owned(),
            enc.to_string_lossy().into_owned(),
        )
        .unwrap();
        assert_eq!(18, written);

        let read_back = vault_decrypt_file(
            key,
            "item-1".into(),
            enc.to_string_lossy().into_owned(),
            dec.to_string_lossy().into_owned(),
        )
        .unwrap();
        assert_eq!(18, read_back);
        assert_eq!(
            b"hello vault stream",
            std::fs::read(&dec).unwrap().as_slice()
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn code_password_and_zip_helpers() {
        assert!(vault_code_is_valid("482917".into()));
        assert!(vault_code_is_weak("123456".into()));
        assert_eq!(0, vault_throttle_wait_millis(0));

        assert!(password_word_count() >= 500);
        let gen = password_generate(
            FfiPasswordMode::Random,
            FfiPasswordOptions {
                length: 16,
                lower: true,
                upper: true,
                digits: true,
                symbols: false,
                avoid_ambiguous: false,
                words: 4,
                separator: FfiSeparator::Dash,
                capitalize: true,
                add_number: false,
                pin_length: 6,
            },
        );
        assert_eq!(16, gen.text.chars().count());
        let checked = password_check("password".into());
        assert!(checked.common);
        assert!(!password_crack_time(80.0).is_empty());

        assert!(zip_warning("../evil.txt".into()).is_some());
        assert_eq!("dir/notes.txt", zip_display("dir/notes.txt".into()));
    }
}
