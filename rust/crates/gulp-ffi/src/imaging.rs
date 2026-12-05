//! UniFFI bindings for `gulp-imaging`: lossless metadata stripping, EXIF writing, colour hex
//! parsing, and perceptual dHash fingerprinting.

use gulp_imaging::{
    color_palette,
    exif_writer::{self, KeptExif},
    meta_strip, photo_dup,
};

use crate::FfiError;

/// Metadata explicitly preserved when rewriting a cleaned photo.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct FfiKeptExif {
    /// EXIF orientation `1..=8` (`1` = normal, omitted).
    pub orientation: u16,
    pub make: Option<String>,
    pub model: Option<String>,
    pub artist: Option<String>,
    pub copyright: Option<String>,
    /// EXIF timestamp `"YYYY:MM:DD HH:MM:SS"`.
    pub date_time_original: Option<String>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

/// Losslessly strips metadata from a JPEG, PNG, or WebP byte buffer, optionally keeping an EXIF
/// APP1 payload (`"Exif\0\0..."`).
#[uniffi::export]
pub fn meta_strip_bytes(data: Vec<u8>, exif: Option<Vec<u8>>) -> Result<Vec<u8>, FfiError> {
    Ok(meta_strip::strip(&data, exif.as_deref())?)
}

/// Builds a minimal Big-Endian TIFF APP1 EXIF payload (`"Exif\0\0..."`), or `None` when nothing
/// needs to be written.
#[uniffi::export]
pub fn exif_build(kept: FfiKeptExif) -> Option<Vec<u8>> {
    let k = KeptExif {
        orientation: kept.orientation,
        make: kept.make,
        model: kept.model,
        artist: kept.artist,
        copyright: kept.copyright,
        date_time_original: kept.date_time_original,
        latitude: kept.latitude,
        longitude: kept.longitude,
    };
    exif_writer::build(&k)
}

/// Parses `"#e4572e"`, `"E4572E"`, `"#e52"`, or `"0xFFE4572E"` into `0xRRGGBB`.
#[uniffi::export]
pub fn color_parse_hex(text: String) -> Option<u32> {
    color_palette::parse_hex(&text)
}

/// Computes the 64-bit perceptual dHash of a `width × height` `0xAARRGGBB` pixel buffer.
#[uniffi::export]
pub fn photo_dhash(pixels: Vec<u32>, width: u32, height: u32) -> Result<u64, FfiError> {
    let expected = (width as usize)
        .checked_mul(height as usize)
        .ok_or_else(|| FfiError::InvalidInput {
            message: "image dimensions overflow".to_string(),
        })?;
    if width == 0 || height == 0 || pixels.len() != expected {
        return Err(FfiError::InvalidInput {
            message: format!(
                "expected {width}×{height} ({expected}) pixels, got {}",
                pixels.len()
            ),
        });
    }
    Ok(photo_dup::dhash(&pixels, width as usize, height as usize))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn imaging_helpers_work() {
        assert_eq!(Some(0xE4_572E), color_parse_hex("#e4572e".into()));
        assert_eq!(None, color_parse_hex("not-a-color".into()));

        let exif = exif_build(FfiKeptExif {
            orientation: 6,
            make: Some("Google".into()),
            model: None,
            artist: None,
            copyright: None,
            date_time_original: None,
            latitude: None,
            longitude: None,
        })
        .unwrap();
        assert!(exif.starts_with(b"Exif\0\0MM\x00\x2A"));

        assert!(matches!(
            meta_strip_bytes(b"not an image".to_vec(), None),
            Err(FfiError::NotStrippable { .. })
        ));

        let grad: Vec<u32> = (0..18 * 16)
            .map(|i| {
                let x = (i % 18) as u32 * 14;
                0xFF00_0000 | (x << 16) | (x << 8) | x
            })
            .collect();
        let h = photo_dhash(grad, 18, 16).unwrap();
        assert_eq!(0, h);
    }
}
