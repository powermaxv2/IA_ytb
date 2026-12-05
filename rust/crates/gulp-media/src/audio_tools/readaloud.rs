//! The phone's voice writes one WAV file per block of text; this glues them into one, sample
//! after sample, with a fresh header.

use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::Path;

/// How the samples of a WAV file are laid out.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WavFormat {
    pub encoding: i32,
    pub channels: i32,
    pub sample_rate: i32,
    pub bits_per_sample: i32,
}

impl WavFormat {
    pub const fn new(encoding: i32, channels: i32, sample_rate: i32, bits_per_sample: i32) -> Self {
        Self {
            encoding,
            channels,
            sample_rate,
            bits_per_sample,
        }
    }

    pub fn block_align(&self) -> i32 {
        self.channels.wrapping_mul((self.bits_per_sample + 7) / 8)
    }

    pub fn byte_rate(&self) -> i32 {
        self.sample_rate.wrapping_mul(self.block_align())
    }
}

/// A WAV file's `format`, and where its samples are: `data_size` bytes from `data_offset`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WavInfo {
    pub format: WavFormat,
    pub data_offset: i64,
    pub data_size: i64,
}

impl WavInfo {
    pub fn duration_ms(&self) -> i64 {
        let rate = self.format.byte_rate();
        if rate <= 0 {
            0
        } else {
            self.data_size * 1000 / i64::from(rate)
        }
    }
}

fn err(msg: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, msg.to_string())
}

pub struct WavJoin;

impl WavJoin {
    const PCM: i32 = 1;

    /// Header of `path`: the "fmt " and "data" chunks found among the others, sizes checked.
    pub fn read(path: &Path) -> io::Result<WavInfo> {
        let mut f = File::open(path)?;
        let length = f.metadata()?.len();
        if length < 12 {
            return Err(err("Fichier audio vide"));
        }
        let mut riff = [0u8; 12];
        f.read_exact(&mut riff)?;
        if &riff[0..4] != b"RIFF" || &riff[8..12] != b"WAVE" {
            return Err(err("Ce n'est pas un fichier WAV"));
        }
        let mut format: Option<WavFormat> = None;
        let mut pos = 12u64;
        let mut head = [0u8; 8];
        while pos + 8 <= length {
            f.seek(SeekFrom::Start(pos))?;
            f.read_exact(&mut head)?;
            let id = [head[0], head[1], head[2], head[3]];
            let size = u64::from(u32::from_le_bytes([head[4], head[5], head[6], head[7]]));
            let body = pos + 8;
            match &id {
                b"fmt " => {
                    if size < 16 {
                        return Err(err("En-tête WAV abîmé"));
                    }
                    let mut b = [0u8; 16];
                    f.read_exact(&mut b)?;
                    format = Some(WavFormat {
                        encoding: i32::from(u16::from_le_bytes([b[0], b[1]])),
                        channels: i32::from(u16::from_le_bytes([b[2], b[3]])),
                        sample_rate: i32::from_le_bytes([b[4], b[5], b[6], b[7]]),
                        bits_per_sample: i32::from(u16::from_le_bytes([b[14], b[15]])),
                    });
                }
                b"data" => {
                    let fmt = format.ok_or_else(|| err("En-tête WAV abîmé"))?;
                    // A voice that streams its file may leave the size at 0 or 0xFFFFFFFF.
                    let available = length - body;
                    let data = if size == 0 || size > available {
                        available
                    } else {
                        size
                    };
                    let align = i64::from(fmt.block_align()).max(1) as u64;
                    return Ok(WavInfo {
                        format: fmt,
                        data_offset: body as i64,
                        data_size: (data - data % align) as i64,
                    });
                }
                _ => {}
            }
            pos = body + size + (size & 1);
        }
        Err(err("Fichier WAV sans son"))
    }

    /// The 44 bytes of a plain PCM WAV header for `data_size` bytes of `format`.
    pub fn header(format: &WavFormat, data_size: i64) -> io::Result<Vec<u8>> {
        if !(0..=(0xFFFF_FFFFi64 - 36)).contains(&data_size) {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "WAV trop long"));
        }
        let mut b = Vec::with_capacity(44);
        b.extend_from_slice(b"RIFF");
        b.extend_from_slice(&((36 + data_size) as u32).to_le_bytes());
        b.extend_from_slice(b"WAVE");
        b.extend_from_slice(b"fmt ");
        b.extend_from_slice(&16u32.to_le_bytes());
        b.extend_from_slice(&(format.encoding as u16).to_le_bytes());
        b.extend_from_slice(&(format.channels as u16).to_le_bytes());
        b.extend_from_slice(&(format.sample_rate as u32).to_le_bytes());
        b.extend_from_slice(&(format.byte_rate() as u32).to_le_bytes());
        b.extend_from_slice(&(format.block_align() as u16).to_le_bytes());
        b.extend_from_slice(&(format.bits_per_sample as u16).to_le_bytes());
        b.extend_from_slice(b"data");
        b.extend_from_slice(&(data_size as u32).to_le_bytes());
        Ok(b)
    }

    /// `parts` (WAV files of the same format) written one after the other into `output`, with
    /// `gap_ms` of silence between two parts. `checkpoint` runs before each part (return an error
    /// to stop). Returns the joined file's header.
    pub fn join(
        parts: &[&Path],
        output: &Path,
        gap_ms: i32,
        mut checkpoint: Option<&mut dyn FnMut() -> io::Result<()>>,
    ) -> io::Result<WavInfo> {
        if parts.is_empty() {
            return Err(io::Error::new(io::ErrorKind::InvalidInput, "Aucun morceau"));
        }
        let infos = parts
            .iter()
            .map(|p| Self::read(p))
            .collect::<io::Result<Vec<_>>>()?;
        let format = infos[0].format;
        if format.encoding != Self::PCM {
            return Err(err(&format!(
                "Format audio de la voix non pris en charge ({})",
                format.encoding
            )));
        }
        if infos.iter().any(|i| i.format != format) {
            return Err(err("La voix a changé de format en cours de route"));
        }
        let gap = Self::gap_bytes(&format, gap_ms);
        let total = infos.iter().map(|i| i.data_size).sum::<i64>() + gap * (parts.len() as i64 - 1);
        let mut out = File::create(output)?;
        out.write_all(&Self::header(&format, total)?)?;
        let mut buffer = vec![0u8; 256 * 1024];
        // 8-bit PCM is unsigned: its silence is 128, not 0.
        let fill = if format.bits_per_sample == 8 {
            0x80u8
        } else {
            0
        };
        let silence = vec![fill; gap as usize];
        for (i, part) in parts.iter().enumerate() {
            if let Some(cp) = checkpoint.as_mut() {
                cp()?;
            }
            if i > 0 && gap > 0 {
                out.write_all(&silence)?;
            }
            let info = &infos[i];
            let mut input = File::open(part)?;
            input.seek(SeekFrom::Start(info.data_offset as u64))?;
            let mut left = info.data_size;
            while left > 0 {
                let want = (buffer.len() as i64).min(left) as usize;
                let n = input.read(&mut buffer[..want])?;
                if n == 0 {
                    break;
                }
                out.write_all(&buffer[..n])?;
                left -= n as i64;
            }
        }
        out.flush()?;
        Ok(WavInfo {
            format,
            data_offset: 44,
            data_size: total,
        })
    }

    /// Bytes of `ms` milliseconds of silence, whole samples only.
    pub fn gap_bytes(format: &WavFormat, ms: i32) -> i64 {
        if ms <= 0 {
            return 0;
        }
        let frames = i64::from(format.sample_rate) * i64::from(ms) / 1000;
        frames * i64::from(format.block_align())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicUsize, Ordering};

    static COUNTER: AtomicUsize = AtomicUsize::new(0);

    struct Tmp(PathBuf);

    impl Tmp {
        fn new() -> Self {
            let dir = std::env::temp_dir().join(format!(
                "gulp-wavjoin-{}-{}",
                std::process::id(),
                COUNTER.fetch_add(1, Ordering::SeqCst)
            ));
            std::fs::create_dir_all(&dir).unwrap();
            Tmp(dir)
        }

        fn file(&self, name: &str) -> PathBuf {
            self.0.join(name)
        }
    }

    impl Drop for Tmp {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    const MONO: WavFormat = WavFormat::new(1, 1, 24_000, 16);

    fn wav(
        tmp: &Tmp,
        name: &str,
        format: &WavFormat,
        samples: &[u8],
        extra_chunk: bool,
        size_override: Option<u32>,
    ) -> PathBuf {
        let path = tmp.file(name);
        let header = WavJoin::header(format, samples.len() as i64).unwrap();
        let mut out = Vec::new();
        if extra_chunk {
            out.extend_from_slice(&header[..12]);
            out.extend_from_slice(b"LIST");
            out.extend_from_slice(&3u32.to_le_bytes());
            out.extend_from_slice(&[1, 2, 3, 0]);
            out.extend_from_slice(&header[12..36]);
        } else {
            out.extend_from_slice(&header[..36]);
        }
        out.extend_from_slice(b"data");
        out.extend_from_slice(&size_override.unwrap_or(samples.len() as u32).to_le_bytes());
        out.extend_from_slice(samples);
        std::fs::write(&path, out).unwrap();
        path
    }

    #[test]
    fn reads_header_past_other_chunks() {
        let t = Tmp::new();
        let info = WavJoin::read(&wav(&t, "a", &MONO, &[0; 480], true, None)).unwrap();
        assert_eq!(MONO, info.format);
        assert_eq!(12 + 12 + 24 + 8, info.data_offset);
        assert_eq!(480, info.data_size);
        assert_eq!(10, info.duration_ms());
    }

    #[test]
    fn streamed_size_means_rest_of_file() {
        let t = Tmp::new();
        assert_eq!(
            100,
            WavJoin::read(&wav(&t, "a", &MONO, &[0; 100], false, Some(0)))
                .unwrap()
                .data_size
        );
        assert_eq!(
            100,
            WavJoin::read(&wav(&t, "b", &MONO, &[0; 100], false, Some(u32::MAX)))
                .unwrap()
                .data_size
        );
        // Half a sample at the end is dropped.
        assert_eq!(
            100,
            WavJoin::read(&wav(&t, "c", &MONO, &[0; 101], false, Some(0)))
                .unwrap()
                .data_size
        );
    }

    #[test]
    fn joins_samples_with_silence_between() {
        let t = Tmp::new();
        let a = wav(&t, "a", &MONO, &[1; 4], false, None);
        let b = wav(&t, "b", &MONO, &[2; 6], true, None);
        let out = t.file("out");
        let info = WavJoin::join(&[a.as_path(), b.as_path()], &out, 1, None).unwrap();
        let gap = 24 * 2;
        assert_eq!(4 + gap + 6, info.data_size);
        let bytes = std::fs::read(&out).unwrap();
        assert_eq!(44 + 4 + gap as usize + 6, bytes.len());
        assert_eq!(
            WavJoin::header(&MONO, info.data_size).unwrap(),
            bytes[..44].to_vec()
        );
        let mut expected = vec![1u8; 4];
        expected.extend(vec![0u8; gap as usize]);
        expected.extend(vec![2u8; 6]);
        assert_eq!(expected, bytes[44..].to_vec());
        assert_eq!(info, WavJoin::read(&out).unwrap());
    }

    #[test]
    fn eight_bit_silence_is_mid_scale() {
        let t = Tmp::new();
        let f8 = WavFormat::new(1, 1, 8_000, 8);
        let a = wav(&t, "a", &f8, &[5], false, None);
        let b = wav(&t, "b", &f8, &[6], false, None);
        let out = t.file("out");
        WavJoin::join(&[a.as_path(), b.as_path()], &out, 1, None).unwrap();
        let bytes = std::fs::read(&out).unwrap();
        assert_eq!(0x80, bytes[45]);
        assert_eq!(44 + 1 + 8 + 1, bytes.len());
    }

    #[test]
    fn refuses_mixed_formats_and_non_wav() {
        let t = Tmp::new();
        let stereo = WavFormat::new(1, 2, 24_000, 16);
        let a = wav(&t, "a", &MONO, &[0; 4], false, None);
        let b = wav(&t, "b", &stereo, &[0; 4], false, None);
        let e = WavJoin::join(&[a.as_path(), b.as_path()], &t.file("out"), 0, None).unwrap_err();
        assert_eq!(
            "La voix a changé de format en cours de route",
            e.to_string()
        );
        let junk = t.file("junk");
        std::fs::write(&junk, "pas un wav du tout").unwrap();
        let e = WavJoin::read(&junk).unwrap_err();
        assert_eq!("Ce n'est pas un fichier WAV", e.to_string());
    }

    #[test]
    fn header_fields() {
        let h = WavJoin::header(&MONO, 1000).unwrap();
        let int = |o: usize| u32::from_le_bytes([h[o], h[o + 1], h[o + 2], h[o + 3]]);
        assert_eq!(1036, int(4));
        assert_eq!(48_000, int(28));
        assert_eq!(2, u16::from_le_bytes([h[32], h[33]]));
        assert_eq!(1000, int(40));
    }
}
