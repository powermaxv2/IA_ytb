//! Pure filesystem safety helpers mirroring `WorkDir`, `FileIntake`, and `Http` security
//! invariants from `core/files/LocalFile.kt` and `core/Http.kt`.

use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Write};
use std::path::{Component, Path, PathBuf};

use sha2::{Digest, Sha256};

use crate::error::GulpError;
use crate::safe_names::{base_of, MAX_LENGTH};

/// Default copy cap for media files (2 GiB), matching `FileIntake.MEDIA_MAX_BYTES`.
pub const MEDIA_MAX_BYTES: u64 = 2 * 1024 * 1024 * 1024;

/// Copy block size (256 KiB), matching `FileIntake.copyCapped`.
const COPY_BLOCK_BYTES: usize = 256 * 1024;

/// SHA-256 read buffer size (64 KiB), matching `Http.sha256`.
const HASH_BUFFER_BYTES: usize = 64 * 1024;

/// Maximum attempts for [`unique_file`].
const MAX_UNIQUE_ATTEMPTS: usize = 9_999;

/// Returns `true` iff `candidate` resolves strictly inside `root` (never `root` itself,
/// never a sibling sharing a string prefix, never via `..` or symlinks escaping `root`).
pub fn is_strictly_inside(root: &Path, candidate: &Path) -> bool {
    let Some(root_real) = resolve_path(root) else {
        return false;
    };
    let Some(cand_real) = resolve_path(candidate) else {
        return false;
    };
    cand_real != root_real && cand_real.starts_with(&root_real)
}

/// Resolves `.`, `..`, and symlinks on every existing prefix (including symlinks targeting
/// non-existent paths), similar to Java's `File.getCanonicalFile()`.
fn resolve_path(path: &Path) -> Option<PathBuf> {
    let mut cur = if path.is_absolute() {
        PathBuf::new()
    } else {
        std::env::current_dir().ok()?
    };

    for comp in path.components() {
        match comp {
            Component::RootDir => cur.push(comp.as_os_str()),
            Component::Prefix(prefix) => cur.push(prefix.as_os_str()),
            Component::CurDir => {}
            Component::ParentDir => {
                cur = resolve_existing_or_symlink(&cur)?;
                cur.pop();
            }
            Component::Normal(part) => {
                cur.push(part);
                cur = resolve_existing_or_symlink(&cur)?;
            }
        }
    }
    Some(cur)
}

fn resolve_existing_or_symlink(path: &Path) -> Option<PathBuf> {
    if let Ok(real) = fs::canonicalize(path) {
        return Some(real);
    }
    // Handle dangling symlinks by resolving the link target rather than leaving the link path.
    if let Ok(meta) = fs::symlink_metadata(path) {
        if meta.file_type().is_symlink() {
            let target = fs::read_link(path).ok()?;
            let joined = if target.is_absolute() {
                target
            } else {
                path.parent()?.join(target)
            };
            return resolve_path(&joined);
        }
    }
    Some(path.to_path_buf())
}

/// Atomically creates a new empty file in `dir` named `name`, falling back to
/// `"base (2).ext"`, `"base (3).ext"`, … up to 9 999 while keeping the filename within
/// [`MAX_LENGTH`] characters.
pub fn unique_file(dir: &Path, name: &str) -> Result<PathBuf, GulpError> {
    let base = base_of(name);
    let ext = &name[base.len()..];
    for n in 1..=MAX_UNIQUE_ATTEMPTS {
        let candidate = if n == 1 {
            name.to_string()
        } else {
            let suffix = format!(" ({n}){ext}");
            let suffix_chars = suffix.chars().count();
            let room = MAX_LENGTH.saturating_sub(suffix_chars).max(1);
            let stem: String = base.chars().take(room).collect();
            format!("{stem}{suffix}")
        };
        let path = dir.join(&candidate);
        match OpenOptions::new().write(true).create_new(true).open(&path) {
            Ok(_) => return Ok(path),
            Err(err) if err.kind() == io::ErrorKind::AlreadyExists => continue,
            Err(err) => return Err(GulpError::Io(err.to_string())),
        }
    }
    Err(GulpError::Io(
        "Impossible de créer la copie de travail.".to_string(),
    ))
}

/// Copies `reader` to `writer` in 256 KiB blocks, calling `checkpoint` before every read.
///
/// Stops and returns [`GulpError::FileTooLarge`] as soon as total bytes read exceed `max_bytes`,
/// or propagates any error returned by `checkpoint` (e.g. cancellation).
pub fn copy_capped<R, W, F>(
    reader: &mut R,
    writer: &mut W,
    max_bytes: u64,
    mut checkpoint: F,
) -> Result<u64, GulpError>
where
    R: Read,
    W: Write,
    F: FnMut() -> Result<(), GulpError>,
{
    let mut buffer = vec![0u8; COPY_BLOCK_BYTES];
    let mut total = 0u64;
    loop {
        checkpoint()?;
        let n = reader.read(&mut buffer)?;
        if n == 0 {
            break;
        }
        total = total
            .checked_add(n as u64)
            .ok_or_else(|| GulpError::file_too_large(max_bytes))?;
        if total > max_bytes {
            return Err(GulpError::file_too_large(max_bytes));
        }
        writer.write_all(&buffer[..n])?;
    }
    Ok(total)
}

/// Enforces Gulp's HTTPS-only policy (`Http.kt`): rejects non-`https://` URLs.
pub fn validate_https_url(url: &str) -> Result<(), GulpError> {
    if url.starts_with("https://") {
        Ok(())
    } else {
        Err(GulpError::SecurityViolation(
            "Seuls les liens https:// sont acceptés.".to_string(),
        ))
    }
}

/// Lowercase 64-character hex SHA-256 digest of `data`.
pub fn sha256_bytes(data: &[u8]) -> String {
    let digest = Sha256::digest(data);
    hex::encode(digest)
}

/// Lowercase 64-character hex SHA-256 digest of the file at `path`.
pub fn sha256_file(path: &Path) -> Result<String, GulpError> {
    let mut file = File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; HASH_BUFFER_BYTES];
    loop {
        let n = file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;
    use std::sync::atomic::{AtomicU64, Ordering};

    static TEMP_SEQ: AtomicU64 = AtomicU64::new(0);

    fn temp_dir(label: &str) -> PathBuf {
        let id = TEMP_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gulp-foundation-test-{}-{label}-{id}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).expect("create temp dir");
        dir
    }

    #[test]
    fn files_inside_root() {
        let base = temp_dir("inside");
        let root = base.join("gulp-work");
        let job = root.join("abc");
        fs::create_dir_all(&job).unwrap();

        assert!(is_strictly_inside(&root, &job));
        assert!(is_strictly_inside(&root, &job.join("photo.jpg")));
        assert!(is_strictly_inside(&root, &root.join("abc/../def/x.png")));

        let _ = fs::remove_dir_all(&base);
    }

    #[test]
    fn root_itself_and_traversal_are_outside() {
        let base = temp_dir("outside");
        let root = base.join("gulp-work");
        fs::create_dir_all(&root).unwrap();

        assert!(!is_strictly_inside(&root, &root));
        assert!(!is_strictly_inside(&root, &root.join("abc/../..")));
        assert!(!is_strictly_inside(&root, &root.join("../secret.txt")));
        assert!(!is_strictly_inside(
            &root,
            &root.join("abc/../../shared_prefs/prefs.xml")
        ));
        assert!(!is_strictly_inside(&root, &base));

        let _ = fs::remove_dir_all(&base);
    }

    #[test]
    fn sibling_with_same_prefix_is_outside() {
        let base = temp_dir("sibling");
        let root = base.join("gulp-work");
        let sibling = base.join("gulp-work2");
        fs::create_dir_all(&root).unwrap();
        fs::create_dir_all(&sibling).unwrap();

        assert!(!is_strictly_inside(&root, &sibling.join("x.txt")));
        assert!(!is_strictly_inside(&root, &sibling));

        let _ = fs::remove_dir_all(&base);
    }

    #[cfg(unix)]
    #[test]
    fn symlink_leaving_root_is_outside() {
        use std::os::unix::fs::symlink;

        let base = temp_dir("symlink");
        let root = base.join("gulp-work");
        let outside = base.join("outside");
        fs::create_dir_all(&root).unwrap();
        fs::create_dir_all(&outside).unwrap();

        let link = root.join("link");
        symlink(&outside, &link).unwrap();

        assert!(!is_strictly_inside(&root, &link.join("file.txt")));
        assert!(!is_strictly_inside(&root, &link));

        let _ = fs::remove_dir_all(&base);
    }

    #[test]
    fn unique_file_never_reuses_a_name() {
        let dir = temp_dir("unique");
        let existing = dir.join("photo.jpg");
        fs::write(&existing, "first").unwrap();

        let second = unique_file(&dir, "photo.jpg").unwrap();
        assert_ne!(existing, second);
        assert_eq!("photo (2).jpg", second.file_name().unwrap());
        assert_eq!("first", fs::read_to_string(&existing).unwrap());

        assert_eq!(
            "photo (3).jpg",
            unique_file(&dir, "photo.jpg").unwrap().file_name().unwrap()
        );
        assert_eq!(
            "README",
            unique_file(&dir, "README").unwrap().file_name().unwrap()
        );
        assert_eq!(
            "README (2)",
            unique_file(&dir, "README").unwrap().file_name().unwrap()
        );

        let long = format!("{}.jpg", "z".repeat(116));
        fs::write(dir.join(&long), "").unwrap();
        let long_copy = unique_file(&dir, &long).unwrap();
        let long_name = long_copy.file_name().unwrap().to_str().unwrap();
        assert!(long_name.chars().count() <= MAX_LENGTH);
        assert!(long_name.ends_with(" (2).jpg"));

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn copy_capped_copies_under_cap_and_rejects_over_cap() {
        let data: Vec<u8> = (0..700_000).map(|i| (i & 0xFF) as u8).collect();
        let mut out = Vec::new();
        let copied = copy_capped(&mut Cursor::new(&data), &mut out, 1_000_000, || Ok(())).unwrap();
        assert_eq!(700_000, copied);
        assert_eq!(data, out);

        let big = vec![0u8; 600_000];
        let mut sink = Vec::new();
        let err = copy_capped(&mut Cursor::new(&big), &mut sink, 500_000, || Ok(())).unwrap_err();
        assert!(matches!(
            err,
            GulpError::FileTooLarge { limit: 500_000, .. }
        ));
    }

    #[test]
    fn copy_capped_checkpoint_stops_copy() {
        let data = vec![0u8; 10_000_000];
        let mut out = Vec::new();
        let mut calls = 0;
        let err = copy_capped(&mut Cursor::new(&data), &mut out, u64::MAX, || {
            calls += 1;
            if calls == 3 {
                Err(GulpError::InvalidInput("cancelled".to_string()))
            } else {
                Ok(())
            }
        })
        .unwrap_err();
        assert!(matches!(err, GulpError::InvalidInput(msg) if msg == "cancelled"));
        assert_eq!(2 * 256 * 1024, out.len());
    }

    #[test]
    fn https_policy_and_sha256() {
        assert!(validate_https_url("https://example.com/a").is_ok());
        assert!(validate_https_url("http://example.com/a").is_err());
        assert!(validate_https_url("file:///etc/passwd").is_err());

        assert_eq!(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256_bytes(b"")
        );
        let dir = temp_dir("sha256");
        let file = dir.join("hello.txt");
        fs::write(&file, b"hello").unwrap();
        assert_eq!(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            sha256_file(&file).unwrap()
        );
        let _ = fs::remove_dir_all(&dir);
    }
}
