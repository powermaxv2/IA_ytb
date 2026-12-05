//! UniFFI bindings for `gulp-media`: FFmpeg input/path/progress safety, WAV concatenation,
//! waveform peak bucketing, and video frame sharpness scoring.

use std::path::Path;

use gulp_media::{
    audio_tools::{PeakSeries, WavJoin, Waveform},
    formats::{FfmpegArgs, FfmpegInput, FfmpegProgress},
    video_plans::CapturePlan,
};

use crate::FfiError;

/// Header metadata of a joined PCM WAV file.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiWavInfo {
    pub encoding: i32,
    pub channels: i32,
    pub sample_rate: i32,
    pub bits_per_sample: i32,
    pub data_offset: i64,
    pub data_size: i64,
    pub duration_ms: i64,
}

#[uniffi::export]
pub fn ffmpeg_input_refusal(head: Vec<u8>) -> Option<String> {
    FfmpegInput::refusal(&head).map(str::to_string)
}

#[uniffi::export]
pub fn ffmpeg_is_inside(root: String, path: String) -> bool {
    FfmpegArgs::is_inside(&root, &path)
}

#[uniffi::export]
pub fn ffmpeg_parse_out_time(line: String) -> Option<f64> {
    FfmpegProgress::parse_out_time(&line)
}

/// Concatenates PCM WAV files at `parts` into `output_path` with `gap_ms` of silence between them.
#[uniffi::export]
pub fn wav_join_files(
    parts: Vec<String>,
    output_path: String,
    gap_ms: i32,
) -> Result<FfiWavInfo, FfiError> {
    let part_paths: Vec<&Path> = parts.iter().map(Path::new).collect();
    let info = WavJoin::join(&part_paths, Path::new(&output_path), gap_ms, None)?;
    Ok(FfiWavInfo {
        encoding: info.format.encoding,
        channels: info.format.channels,
        sample_rate: info.format.sample_rate,
        bits_per_sample: info.format.bits_per_sample,
        data_offset: info.data_offset,
        data_size: info.data_size,
        duration_ms: info.duration_ms(),
    })
}

/// Reduces a time-stamped peak series into `bucket_count` normalized waveform bars in `0.0..=1.0`.
#[uniffi::export]
pub fn waveform_buckets(
    times_us: Vec<i64>,
    peaks: Vec<f32>,
    duration_us: i64,
    bucket_count: u32,
) -> Result<Vec<f32>, FfiError> {
    if times_us.len() != peaks.len() {
        return Err(FfiError::InvalidInput {
            message: format!(
                "times_us length ({}) != peaks length ({})",
                times_us.len(),
                peaks.len()
            ),
        });
    }
    let mut series = PeakSeries::new(times_us.len());
    for (t, p) in times_us.into_iter().zip(peaks) {
        series.add(t, p);
    }
    Ok(Waveform::buckets(
        &series,
        duration_us,
        bucket_count as usize,
    ))
}

/// Computes the Laplacian variance sharpness score of a `width × height` `0xAARRGGBB` frame.
#[uniffi::export]
pub fn capture_sharpness(argb: Vec<u32>, width: u32, height: u32) -> Result<f64, FfiError> {
    let expected = (width as usize)
        .checked_mul(height as usize)
        .ok_or_else(|| FfiError::InvalidInput {
            message: "frame dimensions overflow".to_string(),
        })?;
    if argb.len() != expected {
        return Err(FfiError::InvalidInput {
            message: format!(
                "expected {width}×{height} ({expected}) pixels, got {}",
                argb.len()
            ),
        });
    }
    let luma = CapturePlan::luma(&argb);
    Ok(CapturePlan::sharpness(
        &luma,
        width as usize,
        height as usize,
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ffmpeg_waveform_and_capture_work() {
        assert!(ffmpeg_input_refusal(b"#EXTM3U\n".to_vec()).is_some());
        assert!(ffmpeg_is_inside(
            "/tmp/work".into(),
            "/tmp/work/a.mp4".into()
        ));
        assert!(!ffmpeg_is_inside(
            "/tmp/work".into(),
            "/tmp/work/../b.mp4".into()
        ));
        assert_eq!(
            Some(1.5),
            ffmpeg_parse_out_time("out_time_us=1500000".into())
        );

        let bars = waveform_buckets(vec![0, 500_000], vec![0.25, 1.0], 1_000_000, 4).unwrap();
        assert_eq!(4, bars.len());
        assert!((bars[2] - 1.0).abs() < 1e-5);

        let flat = vec![0xFF80_8080; 16];
        assert_eq!(0.0, capture_sharpness(flat, 4, 4).unwrap());
    }
}
