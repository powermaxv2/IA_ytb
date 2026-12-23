//! PDF assembly, splitting, page reordering, and photo-to-A4 placement planner.
//!
//! Mirrors `core/pdfjoin/JoinPlan.kt`.

use std::collections::{BTreeSet, HashMap, HashSet};

use gulp_foundation::safe_names;
use serde::{Deserialize, Serialize};

/// One page of the result: page `index` of source `source` (a PDF page, or 0 for a photo),
/// turned clockwise by `rotation` (0 / 90 / 180 / 270).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct JoinPage {
    /// Stable ID for the session (list keys, thumbnails, cuts, marks).
    pub id: i64,
    pub source: usize,
    pub index: usize,
    /// Size of the page as shown in the original, in points (1/72 inch), before `rotation`.
    pub width_pt: f32,
    pub height_pt: f32,
    /// Clockwise user rotation: 0 / 90 / 180 / 270.
    pub rotation: i32,
}

impl JoinPage {
    /// Width of the page in the output (sides swapped on quarter turns).
    pub fn out_width_pt(&self) -> f32 {
        if self.rotation % 180 == 0 {
            self.width_pt
        } else {
            self.height_pt
        }
    }

    /// Height of the page in the output (sides swapped on quarter turns).
    pub fn out_height_pt(&self) -> f32 {
        if self.rotation % 180 == 0 {
            self.height_pt
        } else {
            self.width_pt
        }
    }
}

/// The three jobs of the PDF Assembleur tool.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum JoinTool {
    /// Every page, in order, into one PDF.
    Join,
    /// Pages split into multiple PDFs.
    Split,
    /// One PDF omitting marked pages.
    Remove,
}

impl JoinTool {
    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Join => "Assembler",
            Self::Split => "Séparer",
            Self::Remove => "Retirer des pages",
        }
    }
}

/// How [`JoinTool::Split`] cuts the page list.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SplitMode {
    Each,
    Cuts,
}

impl SplitMode {
    /// French display label.
    pub const fn label(self) -> &'static str {
        match self {
            Self::Each => "Une page par PDF",
            Self::Cuts => "Couper où je touche",
        }
    }
}

/// One output PDF part: filename and ordered pages.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct JoinPart {
    pub name: String,
    pub pages: Vec<JoinPage>,
}

/// Pure planning arithmetic for PDF assembly, splitting, and page removal.
pub struct JoinPlan;

impl JoinPlan {
    pub const MAX_FILES: usize = 20;
    pub const MAX_PAGES: usize = 300;

    /// A4 short side in PDF points.
    pub const A4_SHORT_PT: f32 = 595.0;
    /// A4 long side in PDF points.
    pub const A4_LONG_PT: f32 = 842.0;
    /// Margin around photos placed on A4 pages (points).
    pub const PHOTO_MARGIN_PT: f32 = 24.0;

    /// Longest side in pixels of a photo placed on a page (~300 dpi across A4).
    pub const PHOTO_MAX_SIDE: i32 = 2480;
    pub const PHOTO_JPEG_QUALITY: f32 = 0.88;

    /// Rasterization DPI fallback when a page cannot be copied structurally.
    pub const DPI: i32 = 150;
    /// Longest side cap in pixels when rasterizing a page.
    pub const PAGE_MAX_SIDE: i32 = 2400;

    /// Size in points of an A4 page made from a photo of `w` × `h` pixels (landscape if wider).
    pub const fn photo_page(w: i32, h: i32) -> (f32, f32) {
        if w > h {
            (Self::A4_LONG_PT, Self::A4_SHORT_PT)
        } else {
            (Self::A4_SHORT_PT, Self::A4_LONG_PT)
        }
    }

    /// Placement `[left, bottom, width, height]` in PDF points (origin bottom-left) for a photo
    /// of `w` × `h` pixels fitted inside [`Self::PHOTO_MARGIN_PT`] and centred without stretching.
    pub fn photo_box(w: i32, h: i32, page_w: f32, page_h: f32) -> [f32; 4] {
        let box_w = page_w - 2.0 * Self::PHOTO_MARGIN_PT;
        let box_h = page_h - 2.0 * Self::PHOTO_MARGIN_PT;
        let pw = w.max(1) as f32;
        let ph = h.max(1) as f32;
        let scale = (box_w / pw).min(box_h / ph);
        let draw_w = pw * scale;
        let draw_h = ph * scale;
        [
            (page_w - draw_w) / 2.0,
            (page_h - draw_h) / 2.0,
            draw_w,
            draw_h,
        ]
    }

    /// Pixel size of a rasterized page of `width_pt` × `height_pt` at [`Self::DPI`],
    /// longest side capped at [`Self::PAGE_MAX_SIDE`].
    pub fn render_size(width_pt: f32, height_pt: f32) -> (i32, i32) {
        let w = width_pt.max(1.0);
        let h = height_pt.max(1.0);
        let scale = (Self::DPI as f32 / 72.0).min(Self::PAGE_MAX_SIDE as f32 / w.max(h));
        (
            ((w * scale).round() as i32).max(1),
            ((h * scale).round() as i32).max(1),
        )
    }

    /// Combined `/Rotate` of a copied page (`0`, `90`, `180`, or `270`).
    pub fn pdf_rotation(original: i32, added: i32) -> i32 {
        (original + added).rem_euclid(360) / 90 * 90
    }

    /// Moves page `id` by `delta` places (`-1` earlier, `+1` later), clamped to the list.
    pub fn move_page(pages: &[JoinPage], id: i64, delta: isize) -> Vec<JoinPage> {
        let Some(from) = pages.iter().position(|p| p.id == id) else {
            return pages.to_vec();
        };
        Self::move_to(pages, id, from as isize + delta)
    }

    /// Moves page `id` to `index` (after drag-and-drop), clamped to the list bounds.
    pub fn move_to(pages: &[JoinPage], id: i64, index: isize) -> Vec<JoinPage> {
        let Some(from) = pages.iter().position(|p| p.id == id) else {
            return pages.to_vec();
        };
        let to = index.clamp(0, pages.len() as isize - 1) as usize;
        if to == from {
            return pages.to_vec();
        }
        let mut list = pages.to_vec();
        let item = list.remove(from);
        list.insert(to, item);
        list
    }

    /// Rotates page `id` 90 degrees clockwise.
    pub fn rotate(pages: &[JoinPage], id: i64) -> Vec<JoinPage> {
        pages
            .iter()
            .cloned()
            .map(|mut p| {
                if p.id == id {
                    p.rotation = (p.rotation + 90) % 360;
                }
                p
            })
            .collect()
    }

    /// Removes page `id` from `pages`.
    pub fn remove(pages: &[JoinPage], id: i64) -> Vec<JoinPage> {
        pages.iter().filter(|p| p.id != id).cloned().collect()
    }

    /// Inserts `id` into `set` if absent, or removes it if present.
    pub fn toggle(set: &BTreeSet<i64>, id: i64) -> BTreeSet<i64> {
        let mut out = set.clone();
        if !out.remove(&id) {
            out.insert(id);
        }
        out
    }

    /// Splits `pages` according to `mode` and `cuts` (a cut on the first page is a no-op).
    pub fn pieces(pages: &[JoinPage], mode: SplitMode, cuts: &BTreeSet<i64>) -> Vec<Vec<JoinPage>> {
        match mode {
            SplitMode::Each => pages.iter().cloned().map(|p| vec![p]).collect(),
            SplitMode::Cuts => {
                let mut out: Vec<Vec<JoinPage>> = Vec::new();
                for (i, page) in pages.iter().enumerate() {
                    if i == 0 || cuts.contains(&page.id) {
                        out.push(Vec::new());
                    }
                    if let Some(last) = out.last_mut() {
                        last.push(page.clone());
                    }
                }
                out
            }
        }
    }

    /// Output parts produced by `tool` from `pages` and `source_names`.
    pub fn parts<S: AsRef<str>>(
        tool: JoinTool,
        pages: &[JoinPage],
        source_names: &[S],
        split: SplitMode,
        cuts: &BTreeSet<i64>,
        marked: &BTreeSet<i64>,
    ) -> Vec<JoinPart> {
        if pages.is_empty() {
            return Vec::new();
        }
        let names: Vec<&str> = pages
            .iter()
            .map(|p| {
                source_names
                    .get(p.source)
                    .map(AsRef::as_ref)
                    .unwrap_or("document.pdf")
            })
            .collect();
        match tool {
            JoinTool::Join => vec![JoinPart {
                name: Self::output_name(&names),
                pages: pages.to_vec(),
            }],
            JoinTool::Remove => {
                let kept: Vec<JoinPage> = pages
                    .iter()
                    .filter(|p| !marked.contains(&p.id))
                    .cloned()
                    .collect();
                if kept.is_empty() || kept.len() == pages.len() {
                    Vec::new()
                } else {
                    vec![JoinPart {
                        name: Self::removed_name(&names),
                        pages: kept,
                    }]
                }
            }
            JoinTool::Split => {
                let pieces = Self::pieces(pages, split, cuts);
                let mut start = 1usize;
                pieces
                    .into_iter()
                    .map(|piece| {
                        let end = start + piece.len() - 1;
                        let part = JoinPart {
                            name: Self::piece_name(&names, start, end),
                            pages: piece,
                        };
                        start = end + 1;
                        part
                    })
                    .collect()
            }
        }
    }

    fn base<S: AsRef<str>>(sources: &[S]) -> String {
        let mut seen = HashSet::new();
        let mut bases = Vec::new();
        for src in sources {
            let sanitized = safe_names::sanitize_default(src.as_ref());
            let raw_base = safe_names::base_of(&sanitized);
            let b = if raw_base.trim().is_empty() {
                "document".to_string()
            } else {
                raw_base.to_string()
            };
            if seen.insert(b.clone()) {
                bases.push(b);
            }
        }
        match bases.len() {
            0 => "Assemblage".to_string(),
            1 => bases[0].clone(),
            2 => format!("{} + {}", bases[0], bases[1]),
            n => format!("{} + {} autres", bases[0], n - 1),
        }
    }

    fn named(base: &str, suffix: &str) -> String {
        let room = safe_names::MAX_LENGTH
            .saturating_sub(suffix.chars().count())
            .saturating_sub(".pdf".len())
            .max(1);
        let taken: String = base.chars().take(room).collect();
        let raw = format!("{}{suffix}.pdf", taken.trim_end_matches(['.', ' ']));
        safe_names::sanitize(&raw, "Assemblage.pdf")
    }

    /// `"devis + facture.pdf"`, `"devis + 2 autres.pdf"`, or `"devis (modifié).pdf"` for a single file.
    pub fn output_name<S: AsRef<str>>(source_names: &[S]) -> String {
        let distinct: HashSet<&str> = source_names.iter().map(AsRef::as_ref).collect();
        let suffix = if distinct.len() <= 1 {
            " (modifié)"
        } else {
            ""
        };
        Self::named(&Self::base(source_names), suffix)
    }

    /// `"devis (pages retirées).pdf"`.
    pub fn removed_name<S: AsRef<str>>(source_names: &[S]) -> String {
        Self::named(&Self::base(source_names), " (pages retirées)")
    }

    /// `"devis (page 3).pdf"` or `"devis (pages 4-6).pdf"` (1-based `from`/`to`).
    pub fn piece_name<S: AsRef<str>>(source_names: &[S], from: usize, to: usize) -> String {
        let suffix = if from == to {
            format!(" (page {from})")
        } else {
            format!(" (pages {from}-{to})")
        };
        Self::named(&Self::base(source_names), &suffix)
    }

    /// Where each source's pages landed in the output (1-based positions), ordered by first appearance.
    pub fn placements(pages: &[JoinPage]) -> Vec<(usize, Vec<usize>)> {
        let mut order: Vec<usize> = Vec::new();
        let mut by_source: HashMap<usize, Vec<usize>> = HashMap::new();
        for (i, page) in pages.iter().enumerate() {
            by_source
                .entry(page.source)
                .or_insert_with(|| {
                    order.push(page.source);
                    Vec::new()
                })
                .push(i + 1);
        }
        order
            .into_iter()
            .map(|src| {
                let places = by_source.remove(&src).unwrap_or_default();
                (src, places)
            })
            .collect()
    }

    /// Formats page positions in French: `"page 6"`, `"pages 4 et 5"`, `"pages 1 à 3"`,
    /// `"pages 1, 3 et 5"`, `"pages 1, 2, 4 à 6 et 9"`.
    pub fn describe_places(places: &[usize]) -> String {
        let sorted: Vec<usize> = places
            .iter()
            .copied()
            .collect::<BTreeSet<_>>()
            .into_iter()
            .collect();
        if sorted.is_empty() {
            return String::new();
        }
        if sorted.len() == 1 {
            return format!("page {}", sorted[0]);
        }
        let mut runs: Vec<(usize, usize)> = Vec::new();
        let mut start = sorted[0];
        let mut prev = start;
        for &n in &sorted[1..] {
            if n != prev + 1 {
                runs.push((start, prev));
                start = n;
            }
            prev = n;
        }
        runs.push((start, prev));
        let mut words: Vec<String> = Vec::new();
        for (first, last) in runs {
            if first == last {
                words.push(first.to_string());
            } else if last == first + 1 {
                words.push(first.to_string());
                words.push(last.to_string());
            } else {
                words.push(format!("{first} à {last}"));
            }
        }
        let text = if words.len() == 1 {
            words[0].clone()
        } else {
            format!(
                "{} et {}",
                words[..words.len() - 1].join(", "),
                words[words.len() - 1]
            )
        };
        format!("pages {text}")
    }

    /// Short description: `"6 pages · 3 fichiers"`, `"1 page · 1 fichier"`.
    pub fn summary(pages: usize, files: usize) -> String {
        let p = Self::pages(pages);
        let f = if files > 1 {
            format!("{files} fichiers")
        } else {
            format!("{files} fichier")
        };
        format!("{p} · {f}")
    }

    /// `"6 pages"`, `"1 page"`.
    pub fn pages(count: usize) -> String {
        if count > 1 {
            format!("{count} pages")
        } else {
            format!("{count} page")
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn page(id: i64, source: usize) -> JoinPage {
        JoinPage {
            id,
            source,
            index: id as usize,
            width_pt: 595.0,
            height_pt: 842.0,
            rotation: 0,
        }
    }

    fn four_pages() -> Vec<JoinPage> {
        (1..=4).map(|id| page(id, 0)).collect()
    }

    #[test]
    fn moves_stay_inside_the_list() {
        let pages = four_pages();
        assert_eq!(
            vec![2, 1, 3, 4],
            JoinPlan::move_page(&pages, 2, -1)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![1, 3, 2, 4],
            JoinPlan::move_page(&pages, 2, 1)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(pages, JoinPlan::move_page(&pages, 1, -1));
        assert_eq!(pages, JoinPlan::move_page(&pages, 4, 1));
        assert_eq!(pages, JoinPlan::move_page(&pages, 99, 1));
    }

    #[test]
    fn drops_land_at_the_place_shown() {
        let pages = four_pages();
        assert_eq!(
            vec![2, 3, 4, 1],
            JoinPlan::move_to(&pages, 1, 3)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![4, 1, 2, 3],
            JoinPlan::move_to(&pages, 4, 0)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![2, 3, 4, 1],
            JoinPlan::move_to(&pages, 1, 99)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(pages, JoinPlan::move_to(&pages, 2, 1));
    }

    #[test]
    fn rotation_swaps_the_sides() {
        let pages = four_pages();
        let turned = JoinPlan::rotate(&pages, 3)
            .into_iter()
            .find(|p| p.id == 3)
            .unwrap();
        assert_eq!(90, turned.rotation);
        assert_eq!(842.0, turned.out_width_pt());
        assert_eq!(595.0, turned.out_height_pt());
        let back = (0..3).fold(vec![turned], |acc, _| JoinPlan::rotate(&acc, 3));
        assert_eq!(0, back[0].rotation);
    }

    #[test]
    fn copied_pages_keep_their_own_rotation() {
        assert_eq!(90, JoinPlan::pdf_rotation(0, 90));
        assert_eq!(0, JoinPlan::pdf_rotation(270, 90));
        assert_eq!(180, JoinPlan::pdf_rotation(-90, 270));
        assert_eq!(90, JoinPlan::pdf_rotation(45, 90));
    }

    #[test]
    fn remove_drops_only_that_page() {
        let pages = four_pages();
        assert_eq!(
            vec![1, 2, 4],
            JoinPlan::remove(&pages, 3)
                .iter()
                .map(|p| p.id)
                .collect::<Vec<_>>()
        );
        assert_eq!(
            BTreeSet::from([1, 3]),
            JoinPlan::toggle(&BTreeSet::from([1]), 3)
        );
        assert_eq!(BTreeSet::new(), JoinPlan::toggle(&BTreeSet::from([3]), 3));
    }

    #[test]
    fn photos_become_a4_pages() {
        assert_eq!((842.0, 595.0), JoinPlan::photo_page(4032, 3024));
        assert_eq!((595.0, 842.0), JoinPlan::photo_page(3024, 4032));
        let [x, y, w, h] = JoinPlan::photo_box(4032, 3024, 842.0, 595.0);
        assert!((547.0 - h).abs() < 0.01);
        assert!((547.0 * 4032.0 / 3024.0 - w).abs() < 0.01);
        assert!((24.0 - y).abs() < 0.01);
        assert!(((842.0 - w) / 2.0 - x).abs() < 0.01);
    }

    #[test]
    fn render_size_is_capped() {
        assert_eq!((1240, 1754), JoinPlan::render_size(595.0, 842.0));
        let (w, h) = JoinPlan::render_size(5000.0, 300.0);
        assert_eq!(2400, w);
        assert!((140..=150).contains(&h));
    }

    #[test]
    fn split_pieces() {
        let pages = four_pages();
        let empty = BTreeSet::new();
        assert_eq!(
            vec![vec![1], vec![2], vec![3], vec![4]],
            JoinPlan::pieces(&pages, SplitMode::Each, &empty)
                .into_iter()
                .map(|p| p.into_iter().map(|x| x.id).collect::<Vec<_>>())
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![vec![1, 2, 3, 4]],
            JoinPlan::pieces(&pages, SplitMode::Cuts, &empty)
                .into_iter()
                .map(|p| p.into_iter().map(|x| x.id).collect::<Vec<_>>())
                .collect::<Vec<_>>()
        );
        assert_eq!(
            vec![vec![1, 2], vec![3, 4]],
            JoinPlan::pieces(&pages, SplitMode::Cuts, &BTreeSet::from([1, 3]))
                .into_iter()
                .map(|p| p.into_iter().map(|x| x.id).collect::<Vec<_>>())
                .collect::<Vec<_>>()
        );
    }

    #[test]
    fn parts_of_each_tool() {
        let pages = four_pages();
        let mixed = vec![page(1, 0), page(2, 0), page(3, 1), page(4, 2)];
        let names = ["devis.pdf", "facture.pdf", "IMG_2041.jpg"];
        let empty = BTreeSet::new();

        let join = JoinPlan::parts(
            JoinTool::Join,
            &mixed,
            &names,
            SplitMode::Each,
            &empty,
            &empty,
        );
        assert_eq!(1, join.len());
        assert_eq!("devis + 2 autres.pdf", join[0].name);
        assert_eq!(4, join[0].pages.len());

        let removed = JoinPlan::parts(
            JoinTool::Remove,
            &mixed,
            &names,
            SplitMode::Each,
            &empty,
            &BTreeSet::from([2]),
        );
        assert_eq!(1, removed.len());
        assert_eq!(
            vec![1, 3, 4],
            removed[0].pages.iter().map(|p| p.id).collect::<Vec<_>>()
        );
        assert!(JoinPlan::parts(
            JoinTool::Remove,
            &mixed,
            &names,
            SplitMode::Each,
            &empty,
            &empty
        )
        .is_empty());
        let all_marked: BTreeSet<i64> = mixed.iter().map(|p| p.id).collect();
        assert!(JoinPlan::parts(
            JoinTool::Remove,
            &mixed,
            &names,
            SplitMode::Each,
            &empty,
            &all_marked,
        )
        .is_empty());

        let split = JoinPlan::parts(
            JoinTool::Split,
            &pages,
            &["devis.pdf"],
            SplitMode::Cuts,
            &BTreeSet::from([4]),
            &empty,
        );
        assert_eq!(
            vec!["devis (pages 1-3).pdf", "devis (page 4).pdf"],
            split.iter().map(|p| p.name.as_str()).collect::<Vec<_>>()
        );
        assert!(
            JoinPlan::parts(JoinTool::Join, &[], &names, SplitMode::Each, &empty, &empty)
                .is_empty()
        );
    }

    #[test]
    fn names() {
        assert_eq!(
            "devis (modifié).pdf",
            JoinPlan::output_name(&["devis.pdf", "devis.pdf"])
        );
        assert_eq!(
            "devis + facture.pdf",
            JoinPlan::output_name(&["devis.pdf", "facture.pdf"])
        );
        assert_eq!(
            "devis + 2 autres.pdf",
            JoinPlan::output_name(&["devis.pdf", "facture.pdf", "IMG_2041.jpg"])
        );
        assert_eq!(
            "v1.2 + notes.pdf",
            JoinPlan::output_name(&["v1.2.pdf", "notes.pdf"])
        );
        assert_eq!(
            "devis (pages retirées).pdf",
            JoinPlan::removed_name(&["devis.pdf"])
        );
        assert_eq!(
            "devis (page 3).pdf",
            JoinPlan::piece_name(&["devis.pdf"], 3, 3)
        );
        let long_src = format!("{}.pdf", "a".repeat(300));
        let long = JoinPlan::piece_name(&[long_src.as_str()], 10, 12);
        assert!(long.chars().count() <= 120);
        assert!(long.ends_with(" (pages 10-12).pdf"));
        assert!(
            JoinPlan::output_name(&[long_src.as_str(), "b.pdf"])
                .chars()
                .count()
                <= 120
        );
        assert_eq!("_x (modifié).pdf", JoinPlan::output_name(&["../x.pdf"]));
        assert_eq!("6 pages · 3 fichiers", JoinPlan::summary(6, 3));
        assert_eq!("1 page · 1 fichier", JoinPlan::summary(1, 1));
    }

    #[test]
    fn places_in_words() {
        assert_eq!("page 6", JoinPlan::describe_places(&[6]));
        assert_eq!("pages 4 et 5", JoinPlan::describe_places(&[4, 5]));
        assert_eq!("pages 1 à 3", JoinPlan::describe_places(&[1, 2, 3]));
        assert_eq!("pages 1, 3 et 5", JoinPlan::describe_places(&[5, 3, 1]));
        assert_eq!("pages 1 à 3 et 7", JoinPlan::describe_places(&[1, 2, 3, 7]));
        assert_eq!(
            "pages 1, 2, 4 à 6 et 9",
            JoinPlan::describe_places(&[1, 2, 4, 5, 6, 9])
        );
    }

    #[test]
    fn placements_follow_the_result() {
        let mixed = vec![page(1, 1), page(2, 0), page(3, 1)];
        assert_eq!(
            vec![(1, vec![1, 3]), (0, vec![2])],
            JoinPlan::placements(&mixed)
        );
    }
}
