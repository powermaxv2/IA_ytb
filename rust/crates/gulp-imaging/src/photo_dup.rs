//! Duplicate-photo detection facts: the picture fingerprint (dHash), which photos are the same
//! or look the same, which one to keep, what is pre-checked, and the sentences the screen
//! shows. Mirrors `core/photodup/PhotoDupFacts.kt`.

use std::cmp::Reverse;
use std::collections::{HashMap, HashSet};

use gulp_foundation::fmt;

/// One photo of the gallery. `id` is its MediaStore id; `album` is its folder ("Camera").
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Photo {
    pub id: i64,
    pub name: String,
    pub size: i64,
    /// Date taken (or added), in ms; 0 when unknown.
    pub taken: i64,
    pub width: i32,
    pub height: i32,
    pub album: String,
}

impl Photo {
    pub fn pixels(&self) -> i64 {
        i64::from(self.width) * i64::from(self.height)
    }
}

/// How alike the photos of a group are.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DupKind {
    /// Byte for byte the same file.
    Exact,
    /// The same picture, saved twice (resized, recompressed) or shot in a burst.
    Similar,
}

impl DupKind {
    pub fn label(self) -> &'static str {
        match self {
            DupKind::Exact => "Identiques",
            DupKind::Similar => "Ressemblantes",
        }
    }
}

/// Photos that are copies of each other: `keep` is the one suggested to stay, `others` can go.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DupGroup {
    pub kind: DupKind,
    pub keep: Photo,
    pub others: Vec<Photo>,
}

impl DupGroup {
    pub fn photos(&self) -> Vec<&Photo> {
        std::iter::once(&self.keep)
            .chain(self.others.iter())
            .collect()
    }

    /// What deleting the `others` frees.
    pub fn wasted(&self) -> i64 {
        self.others.iter().map(|p| p.size).sum()
    }
}

/// What the scan found.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct DupReport {
    pub photos: Vec<Photo>,
    pub groups: Vec<DupGroup>,
}

impl DupReport {
    pub fn total_bytes(&self) -> i64 {
        self.photos.iter().map(|p| p.size).sum()
    }

    pub fn exact(&self) -> Vec<&DupGroup> {
        self.groups
            .iter()
            .filter(|g| g.kind == DupKind::Exact)
            .collect()
    }

    pub fn similar(&self) -> Vec<&DupGroup> {
        self.groups
            .iter()
            .filter(|g| g.kind == DupKind::Similar)
            .collect()
    }

    pub fn wasted_bytes(&self) -> i64 {
        self.groups.iter().map(DupGroup::wasted).sum()
    }
}

/// An album of the gallery, for the choice "where to look".
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Album {
    pub name: String,
    pub count: i32,
}

/// Side of the grey picture the fingerprint is made from: 9 × 8 pixels give 8 × 8 comparisons.
pub const HASH_W: usize = 9;
pub const HASH_H: usize = 8;
/// Two fingerprints at most this many bits apart are the same picture (out of 64).
pub const SIMILAR_MAX: u32 = 6;
/// Photos smaller than this are not compared (icons, tiny thumbnails).
pub const MIN_SIZE: i64 = 8_000;

/// Grey levels (0..255) of a `w` × `h` ARGB image, averaged down to [`HASH_W`] × [`HASH_H`].
///
/// # Panics
/// When `w`/`h` is zero or `pixels` is too short.
pub fn grey_cells(pixels: &[u32], w: usize, h: usize) -> Vec<i32> {
    assert!(w > 0 && h > 0 && pixels.len() >= w * h);
    let mut sum = vec![0i64; HASH_W * HASH_H];
    let mut count = vec![0i64; HASH_W * HASH_H];
    for y in 0..h {
        let cy = (y * HASH_H / h).min(HASH_H - 1);
        for x in 0..w {
            let cx = (x * HASH_W / w).min(HASH_W - 1);
            let p = pixels[y * w + x];
            let r = i64::from((p >> 16) & 0xFF);
            let g = i64::from((p >> 8) & 0xFF);
            let b = i64::from(p & 0xFF);
            // Luma (ITU-R BT.601), in integers.
            sum[cy * HASH_W + cx] += (299 * r + 587 * g + 114 * b) / 1000;
            count[cy * HASH_W + cx] += 1;
        }
    }
    (0..sum.len())
        .map(|i| {
            if count[i] == 0 {
                0
            } else {
                (sum[i] / count[i]) as i32
            }
        })
        .collect()
}

/// dHash of [`HASH_W`] × [`HASH_H`] grey `cells`: bit set when a cell is brighter than its
/// right neighbour (`bit = y * 8 + x`).
///
/// # Panics
/// When `cells` does not hold exactly 72 values.
pub fn dhash_cells(cells: &[i32]) -> u64 {
    assert_eq!(cells.len(), HASH_W * HASH_H);
    let mut hash = 0u64;
    let mut bit = 0;
    for y in 0..HASH_H {
        for x in 0..HASH_W - 1 {
            if cells[y * HASH_W + x] > cells[y * HASH_W + x + 1] {
                hash |= 1u64 << bit;
            }
            bit += 1;
        }
    }
    hash
}

/// Fingerprint of a whole image.
pub fn dhash(pixels: &[u32], w: usize, h: usize) -> u64 {
    dhash_cells(&grey_cells(pixels, w, h))
}

/// How many bits two fingerprints differ by (0 = same picture, 64 = nothing in common).
pub fn distance(a: u64, b: u64) -> u32 {
    (a ^ b).count_ones()
}

/// A fingerprint of a flat picture says nothing: never compared.
pub fn flat(hash: u64) -> bool {
    hash.count_ones() <= 2 || hash.count_ones() >= 62
}

/// Groups of photos that could be byte-for-byte copies: same size, at least two.
pub fn same_size(photos: &[Photo]) -> Vec<Vec<Photo>> {
    let mut order: Vec<i64> = Vec::new();
    let mut by: HashMap<i64, Vec<Photo>> = HashMap::new();
    for p in photos.iter().filter(|p| p.size >= MIN_SIZE) {
        by.entry(p.size)
            .or_insert_with(|| {
                order.push(p.size);
                Vec::new()
            })
            .push(p.clone());
    }
    order
        .into_iter()
        .filter_map(|s| by.remove(&s))
        .filter(|g| g.len() > 1)
        .collect()
}

fn exact_key(p: &Photo) -> (i64, usize, i64) {
    // The first saved stays, then the shortest name.
    (
        if p.taken > 0 { p.taken } else { i64::MAX },
        p.name.encode_utf16().count(),
        p.id,
    )
}

fn by_waste(a: &DupGroup, b: &DupGroup) -> std::cmp::Ordering {
    b.wasted().cmp(&a.wasted()).then(a.keep.id.cmp(&b.keep.id))
}

/// True when the photos have about the same shape (a crop of a photo is a different picture).
pub fn same_shape(a: &Photo, b: &Photo) -> bool {
    if a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0 {
        return true;
    }
    let ra = f64::from(a.width) / f64::from(a.height);
    let rb = f64::from(b.width) / f64::from(b.height);
    // A photo turned a quarter turn keeps the same picture once Android shows it upright.
    (ra - rb).abs() / ra.max(rb) < 0.06 || (ra - 1.0 / rb).abs() / ra.max(1.0 / rb) < 0.06
}

fn clusters(photos: &[Photo], prints: &HashMap<i64, u64>) -> Vec<Vec<Photo>> {
    let mut sorted: Vec<&Photo> = photos.iter().collect();
    sorted.sort_by_key(|p| p.taken);
    let mut used = vec![false; sorted.len()];
    let mut out = Vec::new();
    for i in 0..sorted.len() {
        if used[i] {
            continue;
        }
        let seed = sorted[i];
        let seed_print = prints[&seed.id];
        let mut group = vec![seed.clone()];
        for j in i + 1..sorted.len() {
            if used[j] {
                continue;
            }
            let other = sorted[j];
            if distance(seed_print, prints[&other.id]) <= SIMILAR_MAX && same_shape(seed, other) {
                group.push(other.clone());
                used[j] = true;
            }
        }
        if group.len() > 1 {
            used[i] = true;
            out.push(group);
        }
    }
    out
}

/// The groups: first the exact copies (same `contents` hash and size), then, among what is
/// left, the photos whose `prints` are at most [`SIMILAR_MAX`] apart and whose shapes match.
/// Groups come biggest waste first, exact ones before similar ones.
pub fn groups(
    photos: &[Photo],
    contents: &HashMap<i64, String>,
    prints: &HashMap<i64, u64>,
) -> Vec<DupGroup> {
    let mut keys: Vec<(&str, i64)> = Vec::new();
    let mut by: HashMap<(&str, i64), Vec<&Photo>> = HashMap::new();
    for p in photos {
        if let Some(c) = contents.get(&p.id) {
            let k = (c.as_str(), p.size);
            by.entry(k)
                .or_insert_with(|| {
                    keys.push(k);
                    Vec::new()
                })
                .push(p);
        }
    }
    let mut exact: Vec<DupGroup> = keys
        .into_iter()
        .filter_map(|k| by.remove(&k))
        .filter(|g| g.len() > 1)
        .map(|mut g| {
            g.sort_by_key(|p| exact_key(p));
            DupGroup {
                kind: DupKind::Exact,
                keep: g[0].clone(),
                others: g[1..].iter().map(|p| (*p).clone()).collect(),
            }
        })
        .collect();
    let hidden: HashSet<i64> = exact
        .iter()
        .flat_map(|g| g.others.iter().map(|p| p.id))
        .collect();
    let candidates: Vec<Photo> = photos
        .iter()
        .filter(|p| {
            !hidden.contains(&p.id)
                && p.size >= MIN_SIZE
                && prints.get(&p.id).is_some_and(|&h| !flat(h))
        })
        .cloned()
        .collect();
    let mut similar: Vec<DupGroup> = clusters(&candidates, prints)
        .into_iter()
        .map(|mut g| {
            // The sharpest stays (most pixels, then the heaviest file), then the oldest.
            g.sort_by_key(|p| (Reverse(p.pixels()), Reverse(p.size), p.taken, p.id));
            DupGroup {
                kind: DupKind::Similar,
                keep: g[0].clone(),
                others: g[1..].to_vec(),
            }
        })
        .collect();
    exact.sort_by(by_waste);
    similar.sort_by(by_waste);
    exact.extend(similar);
    exact
}

/// What is checked when the results appear: every extra copy of the exact groups.
pub fn default_selection(groups: &[DupGroup]) -> HashSet<i64> {
    groups
        .iter()
        .filter(|g| g.kind == DupKind::Exact)
        .flat_map(|g| g.others.iter().map(|p| p.id))
        .collect()
}

/// Why the photo kept in a group is the one to keep.
pub fn keep_reason(group: &DupGroup) -> &'static str {
    if group.kind == DupKind::Exact {
        "La plus ancienne"
    } else if group
        .others
        .iter()
        .any(|p| p.pixels() < group.keep.pixels())
    {
        "La plus nette"
    } else {
        "La plus lourde"
    }
}

pub fn bytes(value: i64) -> String {
    fmt::bytes_si(value as f64)
}

pub fn photos_label(count: i64) -> String {
    if count > 1 {
        format!("{count} photos")
    } else {
        format!("{count} photo")
    }
}

/// `"4032 × 3024"` (empty when unknown).
pub fn dimensions(photo: &Photo) -> String {
    if photo.width > 0 && photo.height > 0 {
        format!("{} × {}", photo.width, photo.height)
    } else {
        String::new()
    }
}

/// Main button: `"Supprimer 12 photos · 48 Mo"`.
pub fn delete_label(size: i64, count: i64) -> String {
    if count == 0 {
        "Coche les photos à supprimer".to_string()
    } else {
        format!("Supprimer {} · {}", photos_label(count), bytes(size))
    }
}

/// Body of the confirmation, when Android will ask once more (`to_trash` = into the bin).
pub fn confirm_text(count: i64, size: i64, to_trash: bool, kept_groups: i64) -> String {
    let what = if count > 1 {
        format!("Ces {count} photos")
    } else {
        "Cette photo".to_string()
    };
    let how = if to_trash {
        format!(
            "{} dans la corbeille d'Android : elle la garde 30 jours, puis l'efface. La place ({}) revient alors.",
            if count > 1 { "iront" } else { "ira" },
            bytes(size)
        )
    } else {
        format!(
            "{} du téléphone pour de bon, et {} libérés tout de suite.",
            if count > 1 {
                "seront supprimées"
            } else {
                "sera supprimée"
            },
            bytes(size)
        )
    };
    let keep = if kept_groups > 0 {
        " Dans chaque groupe, au moins une photo reste."
    } else {
        ""
    };
    format!("{what} {how} Android te demande de confirmer.{keep}")
}

/// True when the user checked every photo of a group: nothing of that picture would stay.
pub fn whole_group_checked(groups: &[DupGroup], selection: &HashSet<i64>) -> bool {
    groups
        .iter()
        .any(|g| g.photos().iter().all(|p| selection.contains(&p.id)))
}

/// Lines of the summary once deleted.
pub fn done_lines(deleted: &[Photo], failed: i64, to_trash: bool, before: i64) -> Vec<String> {
    let mut lines = Vec::new();
    let freed: i64 = deleted.iter().map(|p| p.size).sum();
    let mut order: Vec<&str> = Vec::new();
    let mut by: HashMap<&str, Vec<&Photo>> = HashMap::new();
    for p in deleted {
        by.entry(p.album.as_str())
            .or_insert_with(|| {
                order.push(p.album.as_str());
                Vec::new()
            })
            .push(p);
    }
    let mut entries: Vec<(&str, Vec<&Photo>)> = order
        .into_iter()
        .map(|a| (a, by.remove(a).unwrap_or_default()))
        .collect();
    entries.sort_by_key(|(_, l)| Reverse(l.iter().map(|p| p.size).sum::<i64>()));
    for (album, list) in entries.into_iter().take(4) {
        lines.push(format!(
            "{album} : {}, {}",
            photos_label(list.len() as i64),
            bytes(list.iter().map(|p| p.size).sum())
        ));
    }
    if before > 0 && !to_trash {
        let ratio = freed as f64 * 100.0 / before as f64;
        let percent = if freed > 0 && ratio < 0.5 {
            "moins de 1".to_string()
        } else {
            ((ratio + 0.5).floor() as i64).to_string()
        };
        lines.push(format!(
            "La galerie passe de {} à {} ({percent} % de moins)",
            bytes(before),
            bytes((before - freed).max(0))
        ));
    }
    if to_trash {
        lines.push(
            "Elles sont dans la corbeille d'Android 30 jours, le temps de changer d'avis"
                .to_string(),
        );
    }
    if failed > 0 {
        lines.push(if failed > 1 {
            format!("{failed} photos n'ont pas pu être supprimées")
        } else {
            "1 photo n'a pas pu être supprimée".to_string()
        });
    }
    lines
}

#[cfg(test)]
mod tests {
    use super::*;

    fn photo(id: i64) -> Photo {
        Photo {
            id,
            name: format!("IMG_{id}.jpg"),
            size: 2_000_000,
            taken: id * 1_000,
            width: 4000,
            height: 3000,
            album: "Camera".into(),
        }
    }

    fn ph(id: i64, f: impl FnOnce(&mut Photo)) -> Photo {
        let mut p = photo(id);
        f(&mut p);
        p
    }

    fn picture(w: usize, h: usize, shift: usize, noise: usize) -> Vec<u32> {
        (0..w * h)
            .map(|i| {
                let x = i % w;
                let y = i / w;
                let mut v = (40 + 160 * x / w) as i64;
                if x >= w / 4 + shift && x < w / 2 + shift && y >= h / 3 && y < 2 * h / 3 {
                    v = 250;
                }
                if noise > 0 {
                    v += (i * 31 % (2 * noise + 1)) as i64 - noise as i64;
                }
                let v = v.clamp(0, 255) as u32;
                0xFF00_0000 | (v << 16) | (v << 8) | v
            })
            .collect()
    }

    fn map<V: Clone>(items: &[(i64, V)]) -> HashMap<i64, V> {
        items.iter().cloned().collect()
    }

    #[test]
    fn same_picture_at_any_size_has_the_same_fingerprint() {
        let big = dhash(&picture(360, 320, 0, 0), 360, 320);
        let small = dhash(&picture(90, 80, 0, 0), 90, 80);
        assert!(distance(big, small) <= 2);
        let noisy = dhash(&picture(180, 160, 0, 6), 180, 160);
        assert!(distance(big, noisy) <= SIMILAR_MAX);
    }

    #[test]
    fn different_pictures_are_far_apart() {
        let px = picture(180, 160, 0, 0);
        let ramp = dhash(&px, 180, 160);
        let mirrored: Vec<u32> = (0..px.len())
            .map(|i| px[(i / 180) * 180 + 179 - i % 180])
            .collect();
        assert!(distance(ramp, dhash(&mirrored, 180, 160)) > 20);
    }

    #[test]
    fn cells_average_their_pixels() {
        let white = vec![0xFFFFFFFFu32; 18 * 16];
        let cells = grey_cells(&white, 18, 16);
        assert_eq!(cells.len(), HASH_W * HASH_H);
        assert!(cells.iter().all(|&c| c == 255));
        assert!(flat(dhash_cells(&cells)));
        assert!(!flat(dhash(&picture(90, 80, 0, 0), 90, 80)));
    }

    #[test]
    fn distance_counts_bits() {
        assert_eq!(distance(0x0F, 0x0F), 0);
        assert_eq!(distance(0x0F, 0x00), 4);
        assert_eq!(distance(0, u64::MAX), 64);
    }

    #[test]
    fn only_same_size_photos_are_hashed() {
        let s = |id, size| ph(id, |p| p.size = size);
        let g = same_size(&[
            s(1, 5_000_000),
            s(2, 5_000_000),
            s(3, 6_000_000),
            s(4, 100),
            s(5, 100),
        ]);
        let ids: Vec<Vec<i64>> = g.iter().map(|g| g.iter().map(|p| p.id).collect()).collect();
        assert_eq!(ids, vec![vec![1, 2]]);
    }

    #[test]
    fn exact_copies_keep_the_first_saved() {
        let photos = [
            ph(1, |p| p.taken = 5_000),
            ph(2, |p| {
                p.taken = 1_000;
                p.album = "WhatsApp Images".into();
            }),
            ph(3, |p| {
                p.taken = 9_000;
                p.album = "Download".into();
            }),
        ];
        let contents = map(&[
            (1, "A".to_string()),
            (2, "A".to_string()),
            (3, "A".to_string()),
        ]);
        let g = groups(&photos, &contents, &HashMap::new());
        assert_eq!(g.len(), 1);
        assert_eq!(g[0].kind, DupKind::Exact);
        assert_eq!(g[0].keep.id, 2);
        assert_eq!(g[0].others.iter().map(|p| p.id).collect::<Vec<_>>(), [1, 3]);
        assert_eq!(g[0].wasted(), 4_000_000);
        assert_eq!(default_selection(&g), HashSet::from([1, 3]));
        assert_eq!(keep_reason(&g[0]), "La plus ancienne");
    }

    #[test]
    fn look_alikes_keep_the_sharpest_and_are_not_pre_checked() {
        let full = ph(1, |p| p.size = 3_000_000);
        let whatsapp = ph(2, |p| {
            p.size = 300_000;
            p.width = 1600;
            p.height = 1200;
            p.album = "WhatsApp Images".into();
        });
        let unrelated = photo(3);
        let prints = map(&[
            (1, 0x00FF_00FF_00FF_00FFu64),
            (2, 0x00FF_00FF_00FF_00F0),
            (3, 0x7777_1111_7777_1111),
        ]);
        let g = groups(&[whatsapp, full, unrelated], &HashMap::new(), &prints);
        assert_eq!(g.len(), 1);
        assert_eq!(g[0].kind, DupKind::Similar);
        assert_eq!(g[0].keep.id, 1);
        assert_eq!(g[0].others.iter().map(|p| p.id).collect::<Vec<_>>(), [2]);
        assert_eq!(keep_reason(&g[0]), "La plus nette");
        assert!(default_selection(&g).is_empty());
    }

    #[test]
    fn a_crop_is_not_a_look_alike() {
        let a = photo(1);
        let square = ph(2, |p| p.width = 3000);
        let turned = ph(3, |p| {
            p.width = 3000;
            p.height = 4000;
        });
        assert!(!same_shape(&a, &square));
        assert!(same_shape(&a, &turned));
        let prints = map(&[(1, 0x1234_5678_9ABC_DEF0u64), (2, 0x1234_5678_9ABC_DEF0)]);
        assert!(groups(&[a, square], &HashMap::new(), &prints).is_empty());
    }

    #[test]
    fn an_exact_copy_is_not_counted_twice() {
        let a = ph(1, |p| p.taken = 1_000);
        let b = ph(2, |p| p.taken = 2_000);
        let small = ph(3, |p| {
            p.size = 400_000;
            p.width = 1600;
            p.height = 1200;
        });
        let print = 0x0F0F_0F0F_0F0F_0F0Fu64;
        let g = groups(
            &[a, b, small],
            &map(&[(1, "X".to_string()), (2, "X".to_string())]),
            &map(&[(1, print), (2, print), (3, print)]),
        );
        assert_eq!(
            g.iter().map(|g| g.kind).collect::<Vec<_>>(),
            [DupKind::Exact, DupKind::Similar]
        );
        assert_eq!(g[0].others.iter().map(|p| p.id).collect::<Vec<_>>(), [2]);
        let ids: HashSet<i64> = g[1].photos().iter().map(|p| p.id).collect();
        assert_eq!(ids, HashSet::from([1, 3]));
    }

    #[test]
    fn groups_do_not_chain_forever() {
        let flag = 0x5555_0000_0000_0000u64;
        let prints = map(&[(1, flag), (2, 0xF | flag), (3, 0xFF | flag)]);
        let photos = [
            ph(1, |p| p.taken = 1),
            ph(2, |p| p.taken = 2),
            ph(3, |p| p.taken = 3),
        ];
        let g = groups(&photos, &HashMap::new(), &prints);
        assert_eq!(g.len(), 1);
        let ids: HashSet<i64> = g[0].photos().iter().map(|p| p.id).collect();
        assert_eq!(ids, HashSet::from([1, 2]));
    }

    #[test]
    fn wording() {
        assert_eq!(delete_label(0, 0), "Coche les photos à supprimer");
        assert_eq!(delete_label(2_000_000, 1), "Supprimer 1 photo · 2,0 Mo");
        let p = Photo {
            id: 1,
            name: "a".into(),
            size: 1,
            taken: 0,
            width: 4032,
            height: 3024,
            album: "Camera".into(),
        };
        assert_eq!(dimensions(&p), "4032 × 3024");
        assert!(confirm_text(3, 6_000_000, true, 1).contains("corbeille"));
        assert!(confirm_text(1, 6_000_000, false, 0).starts_with("Cette photo sera supprimée"));
        let deleted = [photo(1), ph(2, |p| p.album = "WhatsApp Images".into())];
        let lines = done_lines(&deleted, 1, false, 40_000_000);
        assert!(lines
            .iter()
            .any(|l| l.starts_with("La galerie passe de 40,0 Mo à 36,0 Mo (10 %")));
        assert_eq!(lines.last().unwrap(), "1 photo n'a pas pu être supprimée");
    }

    #[test]
    fn a_whole_group_checked_is_spotted() {
        let g = groups(
            &[photo(1), photo(2)],
            &map(&[(1, "A".to_string()), (2, "A".to_string())]),
            &HashMap::new(),
        );
        assert!(!whole_group_checked(&g, &HashSet::from([2])));
        assert!(whole_group_checked(&g, &HashSet::from([1, 2])));
    }
}
