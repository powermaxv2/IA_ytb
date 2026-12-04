//! Cryptographic vault format (`GVK1`/`GVF1`), password/passphrase generation,
//! and safe ZIP central directory inspection for Gulp.

pub mod passwords;
pub mod vault_crypto;
pub mod vault_store;
mod wordlist;
pub mod zip_safety;

pub use passwords::{
    Checked, GeneratedPassword, PasswordMode, PasswordOptions, Separator, Strength,
};
pub use vault_crypto::VaultError;
pub use vault_store::{
    VaultCode, VaultItem, VaultKey, VaultKind, VaultStore, VaultThrottle, VaultWords,
};
pub use zip_safety::{
    CentralDirectoryResult, ZipCentralDirectory, ZipEntryInfo, ZipListing, ZipNames, ZipRow,
};
