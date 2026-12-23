//! Waveform of a sound file: the decoder measures the loudest sample of every ~20 ms slice; these
//! functions turn the slices into a fixed number of bars. Pure.

/// Peaks of the decoded slices: slice i starts at `time_at(i)` (µs) and its loudest sample is
/// `peak_at(i)` (0..1). Holds at most `max_size` slices ([`Waveform::MAX_SLICES`]): further ones
/// are dropped and [`PeakSeries::full`] tells the decoder to stop.
#[derive(Debug, Clone)]
pub struct PeakSeries {
    max_size: usize,
    times: Vec<i64>,
    values: Vec<f32>,
}

impl Default for PeakSeries {
    fn default() -> Self {
        Self::new(1024)
    }
}

impl PeakSeries {
    pub fn new(initial_capacity: usize) -> Self {
        Self::with_max_size(initial_capacity, Waveform::MAX_SLICES as usize)
    }

    pub fn with_max_size(initial_capacity: usize, max_size: usize) -> Self {
        let cap = initial_capacity.clamp(1, max_size.max(1));
        Self {
            max_size,
            times: Vec::with_capacity(cap),
            values: Vec::with_capacity(cap),
        }
    }

    pub fn size(&self) -> usize {
        self.times.len()
    }

    pub fn max_size(&self) -> usize {
        self.max_size
    }

    pub fn full(&self) -> bool {
        self.size() >= self.max_size
    }

    pub fn add(&mut self, time_us: i64, peak: f32) {
        if self.full() {
            return;
        }
        self.times.push(time_us);
        self.values.push(peak.clamp(0.0, 1.0));
    }

    pub fn time_at(&self, i: usize) -> i64 {
        self.times[i]
    }

    pub fn peak_at(&self, i: usize) -> f32 {
        self.values[i]
    }

    pub fn last_time_us(&self) -> i64 {
        self.times.last().copied().unwrap_or(0)
    }
}

pub struct Waveform;

impl Waveform {
    /// Bars drawn.
    pub const BUCKETS: usize = 400;

    /// Sound decoded at most for the waveform: 10 minutes …
    pub const MAX_DURATION_US: i64 = 10 * 60 * 1_000_000;

    /// … or 64 Mio of decoded PCM, whichever comes first.
    pub const MAX_PCM_BYTES: i64 = 64 * 1024 * 1024;

    /// Length of a measured slice.
    pub const SLICE_US: i64 = 20_000;

    /// Most slices kept: twice what `MAX_DURATION_US` needs.
    pub const MAX_SLICES: i32 = (Self::MAX_DURATION_US / Self::SLICE_US * 2) as i32;

    /// Sample rates used to size a slice: outside this range is a damaged or hostile file.
    pub const MIN_SLICE_RATE: i32 = 8_000;
    pub const MAX_SLICE_RATE: i32 = 384_000;

    /// Frames in one ~20 ms slice at `sample_rate`, clamped to the slice rate range.
    pub fn slice_frames(sample_rate: i32) -> i32 {
        (i64::from(sample_rate.clamp(Self::MIN_SLICE_RATE, Self::MAX_SLICE_RATE)) * Self::SLICE_US
            / 1_000_000) as i32
    }

    /// `n` bars over `duration_us` of sound: each bar is the loudest slice that covers it, bars
    /// after the decoded part stay 0. Scaled so the loudest bar is 1, with a square root.
    pub fn buckets(series: &PeakSeries, duration_us: i64, n: usize) -> Vec<f32> {
        let mut out = vec![0f32; n];
        if series.size() == 0 || n == 0 {
            return out;
        }
        let total = if duration_us > 0 {
            duration_us
        } else {
            series.last_time_us() + Self::SLICE_US
        };
        for i in 0..series.size() {
            let t = series.time_at(i);
            let next = if i + 1 < series.size() {
                series.time_at(i + 1)
            } else {
                t + Self::SLICE_US
            };
            let first = Self::index(t, total, n);
            let last = Self::index(next.max(t + 1) - 1, total, n).max(first);
            let p = series.peak_at(i);
            for b in &mut out[first..=last] {
                if p > *b {
                    *b = p;
                }
            }
        }
        let max = out.iter().copied().fold(0f32, f32::max);
        if max <= 0.0 {
            return out;
        }
        for b in &mut out {
            *b = (*b / max).sqrt();
        }
        out
    }

    /// Bar of time `t`.
    fn index(t: i64, total: i64, n: usize) -> usize {
        let v = (t.max(0) as f64 / total as f64) * n as f64;
        (v as i64).clamp(0, n as i64 - 1) as usize
    }

    /// Loudest of 16-bit `samples` as 0..1.
    pub fn peak16(samples: &[i16]) -> f32 {
        let mut max = 0i32;
        for &s in samples {
            let v = (s as i32).abs();
            if v > max {
                max = v;
            }
        }
        (max as f32 / 32768.0).clamp(0.0, 1.0)
    }

    /// Loudest of float `samples` as 0..1.
    pub fn peak_float(samples: &[f32]) -> f32 {
        let mut max = 0f32;
        for &s in samples {
            let v = s.abs();
            if v > max {
                max = v;
            }
        }
        max.clamp(0.0, 1.0)
    }

    /// Fraction 0..1 of the bars already played at `position_ms` of `duration_ms`.
    pub fn progress(position_ms: i64, duration_ms: i64) -> f32 {
        if duration_ms <= 0 {
            0.0
        } else {
            (position_ms as f32 / duration_ms as f32).clamp(0.0, 1.0)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn assert_close(a: &[f32], b: &[f32], eps: f32) {
        assert_eq!(a.len(), b.len());
        for (x, y) in a.iter().zip(b) {
            assert!((x - y).abs() <= eps, "{x} vs {y}");
        }
    }

    #[test]
    fn buckets_take_the_loudest_slice_and_scale_to_one() {
        let mut s = PeakSeries::new(2);
        s.add(0, 0.25);
        s.add(250_000, 1.0);
        s.add(500_000, 0.0);
        s.add(750_000, 0.5);
        let b = Waveform::buckets(&s, 1_000_000, 4);
        assert_close(&b, &[0.5, 1.0, 0.0, 0.5f32.sqrt()], 1e-4);
    }

    #[test]
    fn long_slices_fill_every_bar_they_cover() {
        let mut s = PeakSeries::default();
        s.add(0, 0.5);
        s.add(500_000, 1.0);
        let b = Waveform::buckets(&s, 1_000_000, 10);
        for x in &b[..5] {
            assert!((x - 0.5f32.sqrt()).abs() < 1e-4);
        }
        assert!((b[5] - 1.0).abs() < 1e-4);
        assert_eq!(0.0, b[9]);
    }

    #[test]
    fn decoded_part_only_and_empty_input() {
        let mut s = PeakSeries::default();
        for i in 0..50 {
            s.add(i * 20_000, 0.8);
        }
        let b = Waveform::buckets(&s, 10_000_000, 100);
        assert!((b[0] - 1.0).abs() < 1e-4);
        assert!((b[9] - 1.0).abs() < 1e-4);
        assert_eq!(0.0, b[10]);
        assert_eq!(0.0, b[99]);
        assert_eq!(
            vec![0f32; 5],
            Waveform::buckets(&PeakSeries::default(), 1000, 5)
        );
        let u = Waveform::buckets(&s, 0, 10);
        assert!((u[9] - 1.0).abs() < 1e-4);
    }

    #[test]
    fn peaks() {
        assert_eq!(1.0, Waveform::peak16(&[0, -32768, 100]));
        assert!((Waveform::peak16(&[16384, -100]) - 0.5).abs() < 1e-4);
        assert!(Waveform::peak16(&[5, 32767][..1]).abs() < 1e-3);
        assert_eq!(0.75, Waveform::peak_float(&[0.1, -0.75]));
        assert_eq!(1.0, Waveform::peak_float(&[3.0]));
        assert_eq!(0.5, Waveform::progress(500, 1000));
        assert_eq!(0.0, Waveform::progress(500, 0));
    }

    #[test]
    fn series_and_slices_are_capped() {
        assert_eq!(160, Waveform::slice_frames(1));
        assert_eq!(160, Waveform::slice_frames(99));
        assert_eq!(882, Waveform::slice_frames(44_100));
        assert_eq!(7_680, Waveform::slice_frames(i32::MAX));
        assert_eq!(60_000, Waveform::MAX_SLICES);
        let mut s = PeakSeries::new(16);
        for i in 0..1_000_000i64 {
            s.add(i * 10, 0.5);
        }
        assert_eq!(Waveform::MAX_SLICES as usize, s.size());
        assert!(s.full());
        assert_eq!((i64::from(Waveform::MAX_SLICES) - 1) * 10, s.last_time_us());
        let mut small = PeakSeries::with_max_size(1, 3);
        for i in 0..10 {
            small.add(i, 1.0);
        }
        assert_eq!(3, small.size());
    }
}
