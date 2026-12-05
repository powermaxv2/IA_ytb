//! The Diaporama's arithmetic and FFmpeg command: how long each photo stays, where the
//! transitions start, and the filter graph that turns still pictures (already drawn at the
//! video's size by SlideFrames) into one MP4. Pure.

use gulp_foundation::GulpError;

use crate::formats::FfmpegArgs;

/// Shape of the video. Sizes stay under 1280 px so a phone encodes it in seconds, not minutes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SlideFormat {
    Vertical,
    Square,
    Landscape,
}

impl SlideFormat {
    pub const ALL: &'static [Self] = &[Self::Vertical, Self::Square, Self::Landscape];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Vertical => "Vertical",
            Self::Square => "Carré",
            Self::Landscape => "Paysage",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Vertical => "9:16 · statut, story",
            Self::Square => "1:1 · fil d'actu",
            Self::Landscape => "16:9 · télé, ordi",
        }
    }

    pub const fn width(self) -> i32 {
        match self {
            Self::Vertical => 720,
            Self::Square => 960,
            Self::Landscape => 1280,
        }
    }

    pub const fn height(self) -> i32 {
        match self {
            Self::Vertical => 1280,
            Self::Square => 960,
            Self::Landscape => 720,
        }
    }
}

/// How a photo of another shape fills the picture.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SlideFit {
    Fill,
    Fit,
}

impl SlideFit {
    pub const ALL: &'static [Self] = &[Self::Fill, Self::Fit];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Fill => "Remplir",
            Self::Fit => "Entière",
        }
    }

    pub const fn detail(self) -> &'static str {
        match self {
            Self::Fill => "Recadrée au centre, sans bandes",
            Self::Fit => "Toute la photo, sur son reflet flouté",
        }
    }
}

/// What happens between two photos. `xfade()` is FFmpeg's xfade transition, `None` for a plain
/// cut.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum SlideTransition {
    Cut,
    Fade,
    Slide,
    /// Ken Burns: each photo slowly zooms in or out (and pans), with a fade between photos.
    KenBurns,
}

impl SlideTransition {
    pub const ALL: &'static [Self] = &[Self::Cut, Self::Fade, Self::Slide, Self::KenBurns];

    pub const fn label(self) -> &'static str {
        match self {
            Self::Cut => "Coupe",
            Self::Fade => "Fondu",
            Self::Slide => "Glisser",
            Self::KenBurns => "Ken Burns",
        }
    }

    pub const fn xfade(self) -> Option<&'static str> {
        match self {
            Self::Cut => None,
            Self::Fade => Some("fade"),
            Self::Slide => Some("slideleft"),
            Self::KenBurns => Some("fade"),
        }
    }
}

/// Where a photo is drawn in the frame (pixels; may stick out of it when cropped).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Placement {
    pub left: f32,
    pub top: f32,
    pub width: f32,
    pub height: f32,
}

/// One photo of the show: `duration_ms` on screen (transition included).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Slide {
    pub id: i64,
    pub name: String,
    pub duration_ms: i64,
}

impl Slide {
    pub fn new(id: i64, name: impl Into<String>, duration_ms: i64) -> Self {
        Self {
            id,
            name: name.into(),
            duration_ms,
        }
    }
}

fn round_half_up_i32(v: f64) -> i32 {
    (v + 0.5).floor() as i32
}

/// Namespace for the Diaporama's planning functions.
pub struct SlidePlan;

impl SlidePlan {
    pub const FPS: i32 = 30;
    pub const MAX_PHOTOS: usize = 60;

    /// Durations a photo can take, in order (a tap on a photo's duration moves to the next one).
    pub const DURATIONS_MS: &'static [i64] = &[1_500, 2_000, 3_000, 4_000, 5_000, 7_000];
    pub const DEFAULT_DURATION_MS: i64 = 3_000;

    /// Length of a transition; shortened to half the shortest photo so a photo is never only a
    /// transition.
    pub const TRANSITION_MS: i64 = 600;

    /// Black fade at the very start and at the very end.
    pub const FADE_IN_MS: i64 = 400;
    pub const FADE_OUT_MS: i64 = 600;

    /// How much a Ken Burns photo is zoomed at its widest (1.15 = 15 %).
    pub const ZOOM: f64 = 0.15;

    /// Ken Burns frames are drawn this many times larger, so the slow zoom does not wobble on
    /// whole pixels.
    pub const KEN_BURNS_SCALE: i32 = 2;

    /// Thumbnail side for the list and live preview (from `SlideFrames.THUMB_SIDE`).
    pub const THUMB_SIDE: i32 = 320;

    /// The duration after `ms` in `DURATIONS_MS`, back to the first after the last.
    pub fn next_duration(ms: i64) -> i64 {
        if let Some(i) = Self::DURATIONS_MS.iter().position(|&d| d == ms) {
            Self::DURATIONS_MS[(i + 1) % Self::DURATIONS_MS.len()]
        } else {
            let idx = Self::DURATIONS_MS.iter().position(|&d| d > ms).unwrap_or(0);
            Self::DURATIONS_MS[idx]
        }
    }

    /// "1,5 s", "3 s".
    pub fn seconds(ms: i64) -> String {
        let tenths = round_half_up_i32(ms as f64 / 100.0);
        if tenths % 10 == 0 {
            format!("{} s", tenths / 10)
        } else {
            format!("{},{} s", tenths / 10, tenths % 10)
        }
    }

    /// Frames a photo of `ms` lasts (at least 1).
    pub fn frames(ms: i64) -> i32 {
        round_half_up_i32(ms as f64 * Self::FPS as f64 / 1_000.0).max(1)
    }

    /// Frames of one transition for `slides` and `transition`: 0 for a cut or a single photo.
    pub fn transition_frames(slides: &[Slide], transition: SlideTransition) -> i32 {
        if transition.xfade().is_none() || slides.len() < 2 {
            return 0;
        }
        let shortest = slides
            .iter()
            .map(|s| Self::frames(s.duration_ms))
            .min()
            .unwrap_or(0);
        Self::frames(Self::TRANSITION_MS).min(shortest / 2).max(1)
    }

    /// Frames of the whole video: photos end to end, minus the overlaps of the transitions.
    pub fn total_frames(slides: &[Slide], transition: SlideTransition) -> i32 {
        if slides.is_empty() {
            return 0;
        }
        let sum: i32 = slides.iter().map(|s| Self::frames(s.duration_ms)).sum();
        sum - (slides.len() as i32 - 1) * Self::transition_frames(slides, transition)
    }

    pub fn total_ms(slides: &[Slide], transition: SlideTransition) -> i64 {
        Self::total_frames(slides, transition) as i64 * 1_000 / Self::FPS as i64
    }

    /// Frame where the k-th transition (from 1) starts: the photos before it, minus the earlier
    /// overlaps.
    pub fn offset_frames(slides: &[Slide], transition: SlideTransition, k: usize) -> i32 {
        let t = Self::transition_frames(slides, transition);
        let sum: i32 = slides
            .iter()
            .take(k)
            .map(|s| Self::frames(s.duration_ms))
            .sum();
        sum - k as i32 * t
    }

    /// Why the show cannot be made, or `None` when it can.
    pub fn refusal(count: usize) -> Option<String> {
        if count == 0 {
            Some("Ajoutez au moins une photo.".to_string())
        } else if count > Self::MAX_PHOTOS {
            Some(format!(
                "{} photos au plus : retirez-en {}.",
                Self::MAX_PHOTOS,
                count - Self::MAX_PHOTOS
            ))
        } else {
            None
        }
    }

    /// Pixel size SlideFrames draws photo frames at (doubled for Ken Burns).
    pub const fn frame_size(format: SlideFormat, transition: SlideTransition) -> (i32, i32) {
        let k = match transition {
            SlideTransition::KenBurns => Self::KEN_BURNS_SCALE,
            _ => 1,
        };
        (format.width() * k, format.height() * k)
    }

    /// Where a `src_w` × `src_h` photo goes in a `dst_w` × `dst_h` frame: scaled to cover it,
    /// centred (FILL, the sides cut off), or scaled to fit inside it, centred (FIT, the rest
    /// shows the blurred backdrop).
    pub fn placement(
        src_w: i32,
        src_h: i32,
        dst_w: i32,
        dst_h: i32,
        fit: SlideFit,
    ) -> Result<Placement, GulpError> {
        if src_w <= 0 || src_h <= 0 || dst_w <= 0 || dst_h <= 0 {
            return Err(GulpError::InvalidInput("Taille vide".into()));
        }
        let sx = dst_w as f32 / src_w as f32;
        let sy = dst_h as f32 / src_h as f32;
        let scale = if fit == SlideFit::Fill {
            sx.max(sy)
        } else {
            sx.min(sy)
        };
        let w = src_w as f32 * scale;
        let h = src_h as f32 * scale;
        Ok(Placement {
            left: (dst_w as f32 - w) / 2.0,
            top: (dst_h as f32 - h) / 2.0,
            width: w,
            height: h,
        })
    }

    /// "Diaporama 13-10-2026 14h05.mp4".
    pub fn output_name(day: i32, month: i32, year: i32, hour: i32, minute: i32) -> String {
        format!("Diaporama {day:02}-{month:02}-{year:04} {hour:02}h{minute:02}.mp4")
    }

    /// FFmpeg arguments turning the `photos` (JPEG files drawn by SlideFrames at `frame_size`,
    /// one per slide, in order) and an optional `music` file into `output`, an H.264 / AAC MP4.
    /// All paths are absolute and inside `root` (the tools' work dir), like every Gulp FFmpeg
    /// call. The music loops when it is shorter than the show and fades out at the end.
    pub fn args<S: AsRef<str>>(
        root: &str,
        photos: &[S],
        slides: &[Slide],
        music: Option<&str>,
        output: &str,
        format: SlideFormat,
        transition: SlideTransition,
    ) -> Result<Vec<String>, GulpError> {
        if photos.is_empty() || photos.len() != slides.len() {
            return Err(GulpError::InvalidInput("Une photo par diapositive".into()));
        }
        let all_inside = photos
            .iter()
            .all(|p| FfmpegArgs::is_inside(root, p.as_ref()))
            && music.is_none_or(|m| FfmpegArgs::is_inside(root, m))
            && FfmpegArgs::is_inside(root, output);
        if !all_inside {
            return Err(GulpError::SecurityViolation(
                "Chemins hors du dossier de travail".into(),
            ));
        }
        if photos.iter().any(|p| p.as_ref() == output) || music == Some(output) {
            return Err(GulpError::InvalidInput(
                "Entrée et sortie identiques".into(),
            ));
        }
        let ken_burns = transition == SlideTransition::KenBurns;
        let fps_str = Self::FPS.to_string();
        let mut args: Vec<String> = [
            "-nostdin",
            "-hide_banner",
            "-y",
            "-nostats",
            "-progress",
            "pipe:1",
        ]
        .iter()
        .map(|s| (*s).to_string())
        .collect();

        // Whitelists are options of each input: repeated before every -i.
        let push_input = |args: &mut Vec<String>, options: &[&str], path: &str| {
            args.extend(
                [
                    "-protocol_whitelist",
                    "file",
                    "-format_whitelist",
                    FfmpegArgs::FORMAT_WHITELIST,
                ]
                .iter()
                .map(|s| (*s).to_string()),
            );
            args.extend(options.iter().map(|s| (*s).to_string()));
            args.push("-i".into());
            args.push(path.to_string());
        };

        for (i, path) in photos.iter().enumerate() {
            if ken_burns {
                // One still frame: zoompan turns it into the whole photo's frames.
                push_input(
                    &mut args,
                    &[
                        "-f",
                        "image2",
                        "-pattern_type",
                        "none",
                        "-framerate",
                        &fps_str,
                    ],
                    path.as_ref(),
                );
            } else {
                // Looped a frame longer than needed; trim cuts it to the exact frame count.
                let dur_secs = Self::secs(
                    (Self::frames(slides[i].duration_ms) as i64 + 1) * 1_000 / Self::FPS as i64 + 1,
                );
                push_input(
                    &mut args,
                    &[
                        "-f",
                        "image2",
                        "-pattern_type",
                        "none",
                        "-loop",
                        "1",
                        "-framerate",
                        &fps_str,
                        "-t",
                        &dur_secs,
                    ],
                    path.as_ref(),
                );
            }
        }
        if let Some(m) = music {
            push_input(&mut args, &["-stream_loop", "-1"], m);
        }
        args.push("-filter_complex".into());
        args.push(Self::filter_graph(
            slides,
            format,
            transition,
            music.is_some(),
        ));
        args.push("-map".into());
        args.push("[vout]".into());
        if music.is_some() {
            args.push("-map".into());
            args.push("[aout]".into());
        }
        args.extend(
            [
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "21", "-pix_fmt", "yuv420p",
                "-r", &fps_str,
            ]
            .iter()
            .map(|s| (*s).to_string()),
        );
        if music.is_some() {
            args.extend(
                ["-c:a", "aac", "-b:a", "160k"]
                    .iter()
                    .map(|s| (*s).to_string()),
            );
        }
        args.push("-t".into());
        args.push(Self::secs(Self::total_ms(slides, transition)));
        args.push("-movflags".into());
        args.push("+faststart".into());
        args.push(output.to_string());
        Ok(args)
    }

    /// The `-filter_complex` graph: one stream per photo, joined by cuts or xfades, black fades
    /// at both ends, music.
    pub fn filter_graph(
        slides: &[Slide],
        format: SlideFormat,
        transition: SlideTransition,
        music: bool,
    ) -> String {
        let w = format.width();
        let h = format.height();
        let mut parts: Vec<String> = Vec::new();
        let common = "setsar=1,format=yuv420p,settb=AVTB";
        for (i, slide) in slides.iter().enumerate() {
            let n = Self::frames(slide.duration_ms);
            if transition == SlideTransition::KenBurns {
                parts.push(format!(
                    "[{i}:v]{},{common}[v{i}]",
                    Self::zoompan(i, n, w, h)
                ));
            } else {
                parts.push(format!(
                    "[{i}:v]scale={w}:{h},fps={},trim=end_frame={n},setpts=PTS-STARTPTS,{common}[v{i}]",
                    Self::FPS
                ));
            }
        }
        let total_frames = Self::total_frames(slides, transition);
        let total = total_frames as i64 * 1_000 / Self::FPS as i64;
        let fade_out = Self::FADE_OUT_MS.min(total / 3);
        let fade_in = Self::FADE_IN_MS.min(total / 3);
        let fades = format!(
            "fade=t=in:st=0:d={},fade=t=out:st={}:d={}",
            Self::secs(fade_in),
            Self::secs(total - fade_out),
            Self::secs(fade_out),
        );
        if slides.len() == 1 {
            parts.push(format!("[v0]{fades}[vout]"));
        } else if let Some(xfade) = transition.xfade() {
            let t = Self::transition_frames(slides, transition);
            let mut last = "v0".to_string();
            for k in 1..slides.len() {
                let out = format!("x{k}");
                let offset = Self::offset_frames(slides, transition, k);
                parts.push(format!(
                    "[{last}][v{k}]xfade=transition={xfade}:duration={}:offset={}[{out}]",
                    Self::frame_secs(t),
                    Self::frame_secs(offset),
                ));
                last = out;
            }
            parts.push(format!("[{last}]{fades}[vout]"));
        } else {
            let inputs: String = (0..slides.len()).map(|i| format!("[v{i}]")).collect();
            parts.push(format!(
                "{inputs}concat=n={}:v=1:a=0,{fades}[vout]",
                slides.len()
            ));
        }
        if music {
            let m = slides.len();
            let music_out = 1_500_i64.min(total / 2);
            let music_in = 500_i64.min(total / 4);
            parts.push(format!(
                "[{m}:a]atrim=end={},asetpts=PTS-STARTPTS,afade=t=in:st=0:d={},afade=t=out:st={}:d={}[aout]",
                Self::secs(total),
                Self::secs(music_in),
                Self::secs(total - music_out),
                Self::secs(music_out),
            ));
        }
        parts.join(";")
    }

    /// Ken Burns on photo `i` of `n` frames: even photos zoom in on the centre, odd ones zoom out
    /// while sliding sideways, so two photos in a row never move the same way.
    pub fn zoompan(i: usize, n: i32, w: i32, h: i32) -> String {
        let z = format!("{:.2}", Self::ZOOM);
        let last = (n - 1).max(1);
        if i.is_multiple_of(2) {
            format!(
                "zoompan=z=1+{z}*on/{last}:x=(iw-iw/zoom)/2:y=(ih-ih/zoom)/2:d={n}:s={w}x{h}:fps={}",
                Self::FPS
            )
        } else {
            format!(
                "zoompan=z=1+{z}-{z}*on/{last}:x=(iw-iw/zoom)*on/{last}:y=(ih-ih/zoom)/2:d={n}:s={w}x{h}:fps={}",
                Self::FPS
            )
        }
    }

    /// "12.345" (FFmpeg seconds).
    pub fn secs(ms: i64) -> String {
        let v = ms.max(0);
        format!("{}.{:03}", v / 1_000, v % 1_000)
    }

    /// Frames as exact seconds ("1.533333"): xfade offsets must fall on frames.
    pub fn frame_secs(frames: i32) -> String {
        format!("{:.6}", frames as f64 / Self::FPS as f64)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const ROOT: &str = "/data/cache/gulp-work";

    fn slides(ms: &[i64]) -> Vec<Slide> {
        ms.iter()
            .enumerate()
            .map(|(i, &d)| Slide::new(i as i64, format!("p{i}.jpg"), d))
            .collect()
    }

    fn photos(n: usize) -> Vec<String> {
        (1..=n)
            .map(|i| format!("{ROOT}/job/slide00{i}.jpg"))
            .collect()
    }

    fn has_all(args: &[String], items: &[&str]) -> bool {
        items.iter().all(|i| args.iter().any(|a| a == i))
    }

    #[test]
    fn durations_cycle_and_are_written_the_french_way() {
        assert_eq!(SlidePlan::next_duration(3_000), 4_000);
        assert_eq!(SlidePlan::next_duration(7_000), 1_500);
        assert_eq!(SlidePlan::next_duration(2_500), 3_000);
        assert_eq!(SlidePlan::next_duration(60_000), 1_500);
        assert_eq!(SlidePlan::seconds(1_500), "1,5 s");
        assert_eq!(SlidePlan::seconds(3_000), "3 s");
    }

    #[test]
    fn cuts_add_up_every_photo() {
        let s = slides(&[3_000, 2_000, 1_500]);
        assert_eq!(SlidePlan::transition_frames(&s, SlideTransition::Cut), 0);
        assert_eq!(SlidePlan::total_frames(&s, SlideTransition::Cut), 195);
        assert_eq!(SlidePlan::total_ms(&s, SlideTransition::Cut), 6_500);
    }

    #[test]
    fn transitions_overlap_and_are_shortened_for_quick_photos() {
        let s = slides(&[3_000, 3_000, 3_000]);
        assert_eq!(SlidePlan::transition_frames(&s, SlideTransition::Fade), 18);
        assert_eq!(
            SlidePlan::total_frames(&s, SlideTransition::Fade),
            270 - 2 * 18
        );
        assert_eq!(
            SlidePlan::offset_frames(&s, SlideTransition::Fade, 1),
            90 - 18
        );
        assert_eq!(
            SlidePlan::offset_frames(&s, SlideTransition::Fade, 2),
            180 - 36
        );
        // 1,5 s = 45 frames: the transition never takes more than half a photo.
        let quick = slides(&[3_000, 1_500]);
        assert_eq!(
            SlidePlan::transition_frames(&quick, SlideTransition::Slide),
            18
        );
        let tiny = slides(&[1_000, 1_000]);
        assert_eq!(
            SlidePlan::transition_frames(&tiny, SlideTransition::Slide),
            15
        );
        assert_eq!(
            SlidePlan::transition_frames(&slides(&[3_000]), SlideTransition::Fade),
            0
        );
    }

    #[test]
    fn refusals() {
        assert!(SlidePlan::refusal(0).is_some());
        assert!(SlidePlan::refusal(1).is_none());
        assert!(SlidePlan::refusal(SlidePlan::MAX_PHOTOS).is_none());
        assert!(SlidePlan::refusal(SlidePlan::MAX_PHOTOS + 2)
            .unwrap()
            .contains('2'));
    }

    #[test]
    fn placement_covers_or_fits() {
        // A landscape photo in a vertical frame.
        let fill = SlidePlan::placement(4000, 3000, 720, 1280, SlideFit::Fill).unwrap();
        assert!((fill.height - 1280.0).abs() < 0.01);
        assert!(fill.width > 720.0);
        assert!((fill.left - (720.0 - fill.width) / 2.0).abs() < 0.01);

        let fit = SlidePlan::placement(4000, 3000, 720, 1280, SlideFit::Fit).unwrap();
        assert!((fit.width - 720.0).abs() < 0.01);
        assert!((fit.height - 540.0).abs() < 0.01);
        assert!((fit.top - 370.0).abs() < 0.01);
    }

    #[test]
    fn ken_burns_frames_are_drawn_larger() {
        assert_eq!(
            SlidePlan::frame_size(SlideFormat::Vertical, SlideTransition::KenBurns),
            (1440, 2560)
        );
        assert_eq!(
            SlidePlan::frame_size(SlideFormat::Vertical, SlideTransition::Fade),
            (720, 1280)
        );
        for fmt in SlideFormat::ALL {
            assert!(fmt.width() % 2 == 0 && fmt.height() % 2 == 0);
        }
    }

    #[test]
    fn output_name() {
        assert_eq!(
            SlidePlan::output_name(3, 7, 2026, 9, 5),
            "Diaporama 03-07-2026 09h05.mp4"
        );
    }

    #[test]
    fn fade_graph_chains_xfades_at_frame_exact_offsets() {
        let s = slides(&[3_000, 3_000, 3_000]);
        let g = SlidePlan::filter_graph(&s, SlideFormat::Vertical, SlideTransition::Fade, false);
        assert!(
            g.contains("[0:v]scale=720:1280,fps=30,trim=end_frame=90"),
            "{g}"
        );
        assert!(
            g.contains("[v0][v1]xfade=transition=fade:duration=0.600000:offset=2.400000[x1]"),
            "{g}"
        );
        assert!(
            g.contains("[x1][v2]xfade=transition=fade:duration=0.600000:offset=4.800000[x2]"),
            "{g}"
        );
        assert!(
            g.contains("[x2]fade=t=in:st=0:d=0.400,fade=t=out:st=7.200:d=0.600[vout]"),
            "{g}"
        );
        assert!(!g.contains("[aout]"));
    }

    #[test]
    fn cut_graph_concats_and_slide_uses_slideleft() {
        let s = slides(&[2_000, 2_000]);
        assert!(
            SlidePlan::filter_graph(&s, SlideFormat::Square, SlideTransition::Cut, false)
                .contains("[v0][v1]concat=n=2:v=1:a=0,")
        );
        assert!(
            SlidePlan::filter_graph(&s, SlideFormat::Square, SlideTransition::Slide, false)
                .contains("xfade=transition=slideleft")
        );
    }

    #[test]
    fn ken_burns_zooms_in_then_out() {
        let g = SlidePlan::filter_graph(
            &slides(&[3_000, 3_000]),
            SlideFormat::Vertical,
            SlideTransition::KenBurns,
            false,
        );
        assert!(
            g.contains("[0:v]zoompan=z=1+0.15*on/89:x=(iw-iw/zoom)/2:y=(ih-ih/zoom)/2:d=90:s=720x1280:fps=30"),
            "{g}"
        );
        assert!(
            g.contains("[1:v]zoompan=z=1+0.15-0.15*on/89:x=(iw-iw/zoom)*on/89"),
            "{g}"
        );
        // No comma or quote inside an expression: the graph splits on commas.
        assert!(!g.contains('\''));
    }

    #[test]
    fn single_photo_fades_in_and_out() {
        let g = SlidePlan::filter_graph(
            &slides(&[3_000]),
            SlideFormat::Vertical,
            SlideTransition::Fade,
            false,
        );
        assert!(
            g.ends_with("[v0]fade=t=in:st=0:d=0.400,fade=t=out:st=2.400:d=0.600[vout]"),
            "{g}"
        );
    }

    #[test]
    fn music_loops_is_trimmed_and_fades_out() {
        let s = slides(&[3_000, 3_000]);
        let music = format!("{ROOT}/job/music.mp3");
        let out = format!("{ROOT}/job/out/slideshow.mp4");
        let args = SlidePlan::args(
            ROOT,
            &photos(2),
            &s,
            Some(&music),
            &out,
            SlideFormat::Vertical,
            SlideTransition::Fade,
        )
        .unwrap();
        let loop_pos = args.iter().position(|a| a == "-stream_loop").unwrap();
        assert!(loop_pos > 0);
        assert_eq!(args[loop_pos + 1], "-1");
        assert!(args.iter().any(|a| a == &music));
        let fc_pos = args.iter().position(|a| a == "-filter_complex").unwrap();
        let graph = &args[fc_pos + 1];
        assert!(
            graph.contains("[2:a]atrim=end=5.400,asetpts=PTS-STARTPTS,afade=t=in:st=0:d=0.500,afade=t=out:st=3.900:d=1.500[aout]"),
            "{graph}"
        );
        let map_pos = args.iter().position(|a| a == "-map").unwrap();
        assert_eq!(
            &args[map_pos..map_pos + 4],
            ["-map", "[vout]", "-map", "[aout]"]
        );
        assert!(has_all(&args, &["libx264", "aac", "+faststart"]));
        let last_t = args.iter().rposition(|a| a == "-t").unwrap();
        assert_eq!(args[last_t + 1], "5.400");
        assert_eq!(args.last().unwrap(), &out);
    }

    #[test]
    fn every_input_is_whitelisted_and_images_are_never_patterns() {
        let args = SlidePlan::args(
            ROOT,
            &photos(3),
            &slides(&[2_000, 2_000, 2_000]),
            None,
            &format!("{ROOT}/job/out/s.mp4"),
            SlideFormat::Square,
            SlideTransition::Cut,
        )
        .unwrap();
        assert_eq!(args.iter().filter(|a| *a == "-i").count(), 3);
        assert_eq!(
            args.iter().filter(|a| *a == "-protocol_whitelist").count(),
            3
        );
        assert_eq!(args.iter().filter(|a| *a == "-format_whitelist").count(), 3);
        assert_eq!(args.iter().filter(|a| *a == "none").count(), 3);
        assert!(!args.iter().any(|a| a == "-c:a"));
        assert!(!args.iter().any(|a| a == "[aout]"));
    }

    #[test]
    fn paths_outside_the_work_dir_are_refused() {
        let s = slides(&[2_000]);
        let out = format!("{ROOT}/job/o.mp4");
        assert!(SlidePlan::args(
            ROOT,
            &["/sdcard/a.jpg"],
            &s,
            None,
            &out,
            SlideFormat::Square,
            SlideTransition::Cut,
        )
        .is_err());
        assert!(SlidePlan::args(
            ROOT,
            &photos(1),
            &s,
            Some(&format!("{ROOT}/../x.mp3")),
            &out,
            SlideFormat::Square,
            SlideTransition::Cut,
        )
        .is_err());
        let p1 = photos(1);
        assert!(SlidePlan::args(
            ROOT,
            &p1,
            &s,
            None,
            &p1[0],
            SlideFormat::Square,
            SlideTransition::Cut,
        )
        .is_err());
        assert!(SlidePlan::args(
            ROOT,
            &photos(2),
            &s,
            None,
            &out,
            SlideFormat::Square,
            SlideTransition::Cut,
        )
        .is_err());
    }
}
