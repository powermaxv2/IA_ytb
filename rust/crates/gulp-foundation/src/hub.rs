//! Home screen tool categories, accent-folding search, favorites persistence, and wording
//! helpers mirroring `ui/hub/Categories.kt`, `ui/hub/Favorites.kt`, and `ui/hub/HomeScreen.kt`.

use std::collections::HashSet;

use serde::{Deserialize, Serialize};
use unicode_normalization::char::is_combining_mark;
use unicode_normalization::UnicodeNormalization;

/// Stable tool identifier constants matching `ToolRegistry`.
pub mod tool_ids {
    pub const DOWNLOADER: &str = "downloader";
    pub const CONVERTER: &str = "converter";
    pub const PREVIEW: &str = "preview";
    pub const CHAT_STATS: &str = "chat-stats";
    pub const COMPRESSOR: &str = "compressor";
    pub const QR_CODE: &str = "qr-code";
    pub const SCANNER: &str = "scanner";
    pub const TRIMMER: &str = "trimmer";
    pub const WIPER: &str = "wiper";
    pub const PDF_JOIN: &str = "pdf-join";
    pub const VOICE_TEXT: &str = "voice-text";
    pub const CLEANER: &str = "whatsapp-cleaner";
    pub const STICKERS: &str = "stickers";
    pub const STYLED_TEXT: &str = "styled-text";
    pub const STATUSES: &str = "statuses";
    pub const STATUS_SPLIT: &str = "status-split";
    pub const DIRECT_CHAT: &str = "whatsapp-direct";
    pub const CHAT_READER: &str = "chat-reader";
    pub const QUICK_REPLIES: &str = "quick-replies";
    pub const PROFILE_FIT: &str = "profile-fit";
    pub const SIGN_PDF: &str = "sign-pdf";
    pub const WATERMARK: &str = "watermark";
    pub const IMAGE_RESIZER: &str = "image-resizer";
    pub const PHOTO_DUPLICATES: &str = "photo-duplicates";
    pub const SLIDESHOW: &str = "slideshow";
    pub const MY_LINK: &str = "whatsapp-link";
    pub const RENAMER: &str = "file-renamer";
    pub const VAULT: &str = "vault";
    pub const VOICE_RECORDER: &str = "voice-recorder";
    pub const BILL_SPLIT: &str = "bill-split";
    pub const UNIT_CONVERTER: &str = "unit-converter";
    pub const LEVEL: &str = "bubble-level";
    pub const TEXT_COUNTER: &str = "text-counter";
    pub const PASSWORDS: &str = "password-generator";
    pub const VIDEO_SPEED: &str = "video-speed";
    pub const RINGTONES: &str = "ringtones";
    pub const TIMER: &str = "timer";
    pub const FRAME_GRAB: &str = "frame-grab";
    pub const PHOTO_BLUR: &str = "photo-blur";
    pub const COLOR_PICKER: &str = "color-picker";
    pub const GIF_MAKER: &str = "gif-maker";
    pub const PDF_IMAGES: &str = "pdf-images";
    pub const COLLAGE: &str = "photo-collage";
    pub const READ_ALOUD: &str = "read-aloud";
}

/// Home screen tool category chip order.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ToolCategory {
    Media,
    Files,
    WhatsApp,
    Handy,
    Other,
}

impl ToolCategory {
    /// All categories in chip display order.
    pub const ALL: &'static [ToolCategory] = &[
        Self::Media,
        Self::Files,
        Self::WhatsApp,
        Self::Handy,
        Self::Other,
    ];

    /// French chip label matching `ToolCategory.label`.
    pub fn label(self) -> &'static str {
        match self {
            Self::Media => "Médias",
            Self::Files => "Fichiers",
            Self::WhatsApp => "WhatsApp",
            Self::Handy => "Pratique",
            Self::Other => "Autres",
        }
    }
}

/// Non-UI metadata for one Gulp tool (Compose icons and screens stay in Kotlin).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ToolMeta {
    pub id: String,
    pub name: String,
    pub tagline: String,
    pub tags: Vec<String>,
}

/// Diacritic- and case-folding normalization matching `ToolCategories.fold`:
/// `"Téléchargeur vidéo · MP4"` -> `"telechargeur video mp4"`.
pub fn fold_search_text(parts: &[&str]) -> String {
    let joined = parts.join(" ");
    let mut out = String::with_capacity(joined.len());
    let mut prev_space = true;
    for ch in joined.nfd() {
        if is_combining_mark(ch) {
            continue;
        }
        for lower in ch.to_lowercase() {
            if lower.is_ascii_lowercase() || lower.is_ascii_digit() {
                out.push(lower);
                prev_space = false;
            } else if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        }
    }
    if out.ends_with(' ') {
        out.pop();
    }
    out
}

fn category_by_id(id: &str) -> Option<ToolCategory> {
    use tool_ids::*;
    match id {
        DOWNLOADER | TRIMMER | WIPER | IMAGE_RESIZER | SLIDESHOW | VOICE_RECORDER | GIF_MAKER
        | COLLAGE | PHOTO_BLUR | RINGTONES | FRAME_GRAB | VIDEO_SPEED => Some(ToolCategory::Media),

        CONVERTER | PREVIEW | COMPRESSOR | SCANNER | PDF_JOIN | SIGN_PDF | WATERMARK
        | PHOTO_DUPLICATES | RENAMER | PDF_IMAGES => Some(ToolCategory::Files),

        CHAT_STATS | "stickers" | "sticker" | "status" | "statuses" | "status-saver"
        | "status-split" | "status-cut" | VOICE_TEXT | "voice-to-text" | "voice-notes"
        | "whatsapp-cleaner" | "cleaner" | DIRECT_CHAT | CHAT_READER | QUICK_REPLIES
        | PROFILE_FIT | MY_LINK => Some(ToolCategory::WhatsApp),

        QR_CODE | "styled-text" | "fancy-text" | VAULT | BILL_SPLIT | UNIT_CONVERTER | LEVEL
        | TEXT_COUNTER | READ_ALOUD | PASSWORDS | COLOR_PICKER | TIMER => Some(ToolCategory::Handy),

        _ => None,
    }
}

fn keywords_for(id: &str) -> &'static str {
    use tool_ids::*;
    match id {
        DOWNLOADER => "telecharger download youtube instagram tiktok twitter musique mp3 mp4 video reel short",
        CONVERTER => "convertir format jpg jpeg png webp heic mp3 m4a wav mp4 gif pdf",
        PREVIEW => "ouvrir voir lire visionneuse zip pdf texte image",
        CHAT_STATS => "whatsapp discussion groupe message reponse statistiques stats",
        COMPRESSOR => "compresser reduire alleger poids taille zip",
        QR_CODE => "qr code barre barcode wifi scanner lien",
        SCANNER => "scanner document papier photo pdf feuille",
        TRIMMER => "couper decouper extrait sonnerie gif passage",
        WIPER => "metadonnees exif gps localisation vie privee effacer photo",
        PDF_JOIN => "fusionner assembler coller pdf pages separer diviser",
        DIRECT_CHAT => "numero telephone contact inconnu annonce leboncoin message direct ecrire lien wa me",
        CHAT_READER => "lire relire lecteur export discussion conversation historique recherche imprimer pdf archive",
        QUICK_REPLIES => "reponse rapide message tout fait modele copier envoyer raccourci texte",
        PROFILE_FIT => "photo profil avatar rond cercle entiere recadrer fond flou",
        SIGN_PDF => "signer signature contrat document pdf paraphe doigt",
        WATERMARK => "filigrane copie identite carte location dossier tampon texte photo pdf",
        IMAGE_RESIZER => "redimensionner reduire agrandir taille dimension pixels photo image lot",
        PHOTO_DUPLICATES => "doublons double identique ressemblante galerie trier supprimer place photo",
        SLIDESHOW => "diaporama montage video photos musique transition souvenir",
        MY_LINK => "lien qr code whatsapp partager carte visite wa me",
        RENAMER => "renommer nom fichiers lot date compteur",
        VAULT => "coffre fort cache secret code verrou prive chiffre",
        VOICE_RECORDER => "enregistrer enregistreur dictaphone memo vocal audio micro note voix",
        BILL_SPLIT => "addition note resto restaurant partager diviser pourboire amis payer rembourser tricount",
        UNIT_CONVERTER => "unite mesure longueur poids temperature vitesse cuisine recette miles celsius fahrenheit metre kilo litre surface volume octet duree",
        LEVEL => "niveau bulle equerre horizontal vertical etagere cadre tableau inclinaison pente degre bricolage",
        TEXT_COUNTER => "compter mots caracteres lettres longueur majuscules minuscules casse lecture tweet sms",
        GIF_MAKER => "gif anime animation boucle video photos meme",
        COLLAGE => "collage montage mosaique grille plusieurs photos cadre assembler",
        PHOTO_BLUR => "flouter flou cacher visage plaque masquer pixeliser anonyme photo",
        RINGTONES => "sonnerie couper audio musique mp3 extrait alarme notification",
        FRAME_GRAB => "capture image video photo extraire arret sur image instant",
        VIDEO_SPEED => "vitesse ralenti accelere video slow motion timelapse",
        PDF_IMAGES => "pdf images pages jpg png extraire convertir",
        READ_ALOUD => "lire voix haute lecture synthese vocale ecouter texte parler",
        PASSWORDS => "mot de passe generateur securite aleatoire phrase secrete",
        COLOR_PICKER => "couleur pipette hex rgb palette teinte peinture",
        TIMER => "minuteur chrono chronometre compte rebours temps cuisson sport tours",
        _ => "",
    }
}

/// Resolves the [`ToolCategory`] for `tool` (exact ID map -> word guesses -> `Other`).
pub fn category_of(tool: &ToolMeta) -> ToolCategory {
    if let Some(cat) = category_by_id(&tool.id) {
        return cat;
    }
    let mut parts: Vec<&str> = Vec::with_capacity(2 + tool.tags.len());
    parts.push(&tool.name);
    parts.push(&tool.tagline);
    for tag in &tool.tags {
        parts.push(tag);
    }
    let text = format!("{} ", fold_search_text(&parts));

    const GUESSES: &[(ToolCategory, &[&str])] = &[
        (
            ToolCategory::WhatsApp,
            &["whatsapp", "sticker", "statut", "vocal", "vocaux"],
        ),
        (ToolCategory::Media, &["video", "photo", "musique", "son "]),
        (ToolCategory::Files, &["fichier", "pdf", "document", "zip"]),
        (ToolCategory::Handy, &["texte", "emoji", "police"]),
    ];
    for &(cat, words) in GUESSES {
        if words.iter().any(|w| text.contains(w)) {
            return cat;
        }
    }
    ToolCategory::Other
}

/// True when every folded word of `query` appears in `tool`'s name, tagline, category label,
/// extra keywords, or tags (ignoring case and accents).
pub fn matches_query(tool: &ToolMeta, query: &str) -> bool {
    let folded_query = fold_search_text(&[query]);
    let words: Vec<&str> = folded_query.split(' ').filter(|w| !w.is_empty()).collect();
    if words.is_empty() {
        return true;
    }
    let cat_label = category_of(tool).label();
    let kw = keywords_for(&tool.id);
    let mut parts: Vec<&str> = Vec::with_capacity(4 + tool.tags.len());
    parts.push(&tool.name);
    parts.push(&tool.tagline);
    parts.push(cat_label);
    parts.push(kw);
    for tag in &tool.tags {
        parts.push(tag);
    }
    let text = fold_search_text(&parts);
    words.iter().all(|w| text.contains(w))
}

/// Categories containing at least one tool from `tools`, preserving chip display order.
pub fn present_categories(tools: &[ToolMeta]) -> Vec<ToolCategory> {
    let used: HashSet<ToolCategory> = tools.iter().map(category_of).collect();
    ToolCategory::ALL
        .iter()
        .copied()
        .filter(|cat| used.contains(cat))
        .collect()
}

/// Home screen starred tools persistence matching `ui/hub/Favorites.kt`.
pub mod favorites {
    use std::collections::HashSet;

    /// Maximum number of starred tools retained.
    pub const MAX_FAVORITES: usize = 12;

    fn is_valid_id(id: &str) -> bool {
        let len = id.len();
        (1..=40).contains(&len)
            && id
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-')
    }

    /// Decodes a comma-separated list of tool IDs, dropping invalid entries and duplicates
    /// (preserving first occurrence order) and retaining at most the last [`MAX_FAVORITES`].
    pub fn decode(text: Option<&str>) -> Vec<String> {
        let Some(raw) = text else {
            return Vec::new();
        };
        let mut seen = HashSet::new();
        let mut ids = Vec::new();
        for part in raw.split(',') {
            let trimmed = part.trim();
            if is_valid_id(trimmed) && seen.insert(trimmed.to_string()) {
                ids.push(trimmed.to_string());
            }
        }
        if ids.len() > MAX_FAVORITES {
            ids.split_off(ids.len() - MAX_FAVORITES)
        } else {
            ids
        }
    }

    /// Encodes tool IDs into the stored comma-separated format.
    pub fn encode(ids: &[String]) -> String {
        ids.join(",")
    }

    /// Unstars `id` if already present, otherwise appends it (evicting the oldest past [`MAX_FAVORITES`]).
    pub fn toggle(ids: &[String], id: &str) -> Vec<String> {
        if !is_valid_id(id) {
            return ids.to_vec();
        }
        if ids.iter().any(|existing| existing == id) {
            ids.iter()
                .filter(|existing| existing.as_str() != id)
                .cloned()
                .collect()
        } else {
            let mut next = ids.to_vec();
            next.push(id.to_string());
            if next.len() > MAX_FAVORITES {
                next.split_off(next.len() - MAX_FAVORITES)
            } else {
                next
            }
        }
    }
}

/// Picks the featured tool ID on the home screen: `last_used` if still ready, else `downloader`,
/// else the first ready tool.
pub fn featured_tool_id(ready_ids: &[String], last_used: Option<&str>) -> Option<String> {
    if let Some(last) = last_used {
        if ready_ids.iter().any(|id| id == last) {
            return Some(last.to_string());
        }
    }
    if ready_ids.iter().any(|id| id == tool_ids::DOWNLOADER) {
        return Some(tool_ids::DOWNLOADER.to_string());
    }
    ready_ids.first().cloned()
}

/// `"1 outil prêt"`, `"2 outils prêts"`.
pub fn ready_text(count: u32) -> String {
    if count > 1 {
        format!("{count} outils prêts")
    } else {
        format!("{count} outil prêt")
    }
}

/// `"1 à venir"`.
pub fn upcoming_text(count: u32) -> String {
    format!("{count} à venir")
}

/// `"Aucun outil trouvé"`, `"1 outil trouvé"`, `"4 outils trouvés"`.
pub fn results_text(count: u32) -> String {
    match count {
        0 => "Aucun outil trouvé".to_string(),
        1 => "1 outil trouvé".to_string(),
        n => format!("{n} outils trouvés"),
    }
}

/// Zero-padded two-digit tool number (`3` -> `"03"`).
pub fn tool_number(n: u32) -> String {
    format!("{n:02}")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn meta(id: &str, name: &str, tagline: &str, tags: &[&str]) -> ToolMeta {
        ToolMeta {
            id: id.to_string(),
            name: name.to_string(),
            tagline: tagline.to_string(),
            tags: tags.iter().map(|t| (*t).to_string()).collect(),
        }
    }

    #[test]
    fn folding_strips_accents_and_normalizes_punctuation() {
        assert_eq!(
            "telechargeur video mp4",
            fold_search_text(&["Téléchargeur vidéo · MP4"])
        );
        assert_eq!(
            "reponses rapides numero",
            fold_search_text(&["Réponses rapides", "Numéro"])
        );
    }

    #[test]
    fn categories_known_and_word_guessed() {
        assert_eq!(
            ToolCategory::Media,
            category_of(&meta(tool_ids::DOWNLOADER, "Téléchargeur", "", &[]))
        );
        assert_eq!(
            ToolCategory::Files,
            category_of(&meta(tool_ids::PDF_JOIN, "Assembleur PDF", "", &[]))
        );
        assert_eq!(
            ToolCategory::WhatsApp,
            category_of(&meta(tool_ids::CHAT_STATS, "Vu, répondu", "", &[]))
        );
        assert_eq!(
            ToolCategory::Handy,
            category_of(&meta(tool_ids::BILL_SPLIT, "Partage d'addition", "", &[]))
        );

        let whatsapp = meta(
            "new-thing",
            "Machin",
            "Range tes discussions WhatsApp.",
            &[],
        );
        assert_eq!(ToolCategory::WhatsApp, category_of(&whatsapp));

        let stickers = meta("made-up", "Stickers", "Fais des autocollants.", &[]);
        assert_eq!(ToolCategory::WhatsApp, category_of(&stickers));

        let unknown = meta("mystery", "Boussole", "Indique le nord.", &[]);
        assert_eq!(ToolCategory::Other, category_of(&unknown));
        assert_eq!(vec![ToolCategory::Other], present_categories(&[unknown]));
    }

    #[test]
    fn search_ignores_accents_and_case_and_matches_every_word() {
        let tools = [
            meta(
                tool_ids::DOWNLOADER,
                "Téléchargeur vidéo",
                "YouTube, Instagram, TikTok, X…",
                &["Jusqu'à 4K", "MP4 · MP3", "Partager → Gulp"],
            ),
            meta(
                tool_ids::CHAT_STATS,
                "Vu, répondu",
                "Qui répond le plus vite dans un groupe WhatsApp ?",
                &["WhatsApp", "Temps de réponse", "Partager → Gulp"],
            ),
            meta(
                tool_ids::QUICK_REPLIES,
                "Réponses rapides",
                "Tes messages tout faits",
                &["WhatsApp", "{heure} · {prénom}", "Copier · Envoyer"],
            ),
            meta(
                tool_ids::BILL_SPLIT,
                "Partage d'addition",
                "Divise la note du resto entre amis",
                &["Pourboire · Arrondi", "Parts au choix", "Récap texte"],
            ),
        ];

        let found = |q: &str| -> Vec<&str> {
            tools
                .iter()
                .filter(|t| matches_query(t, q))
                .map(|t| t.id.as_str())
                .collect()
        };

        assert_eq!(vec![tool_ids::DOWNLOADER], found("TELECHARGEUR"));
        assert_eq!(vec![tool_ids::DOWNLOADER], found("tiktok"));
        assert_eq!(
            vec![tool_ids::CHAT_STATS, tool_ids::QUICK_REPLIES],
            found("whatsapp réponse")
        );
        assert_eq!(vec![tool_ids::QUICK_REPLIES], found("message tout fait"));
        assert_eq!(vec![tool_ids::BILL_SPLIT], found("resto pourboire"));
        assert!(found("karaoké").is_empty());
        assert_eq!(tools.len(), found("   ").len());
    }

    #[test]
    fn all_44_tools_have_known_categories() {
        use tool_ids::*;
        let all_ids = [
            DOWNLOADER,
            CONVERTER,
            PREVIEW,
            CHAT_STATS,
            COMPRESSOR,
            QR_CODE,
            SCANNER,
            TRIMMER,
            WIPER,
            PDF_JOIN,
            VOICE_TEXT,
            CLEANER,
            STICKERS,
            STYLED_TEXT,
            STATUSES,
            STATUS_SPLIT,
            DIRECT_CHAT,
            CHAT_READER,
            QUICK_REPLIES,
            PROFILE_FIT,
            SIGN_PDF,
            WATERMARK,
            IMAGE_RESIZER,
            PHOTO_DUPLICATES,
            SLIDESHOW,
            MY_LINK,
            RENAMER,
            VAULT,
            VOICE_RECORDER,
            BILL_SPLIT,
            UNIT_CONVERTER,
            LEVEL,
            TEXT_COUNTER,
            PASSWORDS,
            VIDEO_SPEED,
            RINGTONES,
            FRAME_GRAB,
            PHOTO_BLUR,
            COLOR_PICKER,
            GIF_MAKER,
            PDF_IMAGES,
            COLLAGE,
            READ_ALOUD,
            TIMER,
        ];
        assert_eq!(44, all_ids.len());
        for id in all_ids {
            assert_ne!(
                ToolCategory::Other,
                category_of(&meta(id, "", "", &[])),
                "tool {id} must have a known category"
            );
        }
    }

    #[test]
    fn favorites_mirror_favorites_test() {
        assert_eq!(Vec::<String>::new(), favorites::decode(None));
        assert_eq!(Vec::<String>::new(), favorites::decode(Some("")));
        assert_eq!(Vec::<String>::new(), favorites::decode(Some(" , ,")));

        let ids: Vec<String> = ["qr-code", "converter", "pdf-join"]
            .into_iter()
            .map(str::to_string)
            .collect();
        assert_eq!(ids, favorites::decode(Some(&favorites::encode(&ids))));

        assert_eq!(
            vec!["qr-code".to_string(), "converter".to_string()],
            favorites::decode(Some("qr-code,QR CODE,converter,qr-code,<b>"))
        );

        let one = favorites::toggle(&[], "scanner");
        assert_eq!(vec!["scanner".to_string()], one);
        let two = favorites::toggle(&one, "wiper");
        assert_eq!(vec!["scanner".to_string(), "wiper".to_string()], two);
        assert_eq!(
            vec!["wiper".to_string()],
            favorites::toggle(&two, "scanner")
        );
        assert_eq!(
            vec!["scanner".to_string()],
            favorites::toggle(&["scanner".to_string()], "a,b")
        );

        let mut list = Vec::new();
        for i in 0..(favorites::MAX_FAVORITES + 2) {
            list = favorites::toggle(&list, &format!("tool-{i}"));
        }
        assert_eq!(favorites::MAX_FAVORITES, list.len());
        assert_eq!("tool-2", list.first().unwrap());
        assert_eq!(
            format!("tool-{}", favorites::MAX_FAVORITES + 1),
            *list.last().unwrap()
        );
    }

    #[test]
    fn wording_and_featured_tool_helpers() {
        assert_eq!("1 outil prêt", ready_text(1));
        assert_eq!("2 outils prêts", ready_text(2));
        assert_eq!("03", tool_number(3));
        assert_eq!("Aucun outil trouvé", results_text(0));
        assert_eq!("1 outil trouvé", results_text(1));
        assert_eq!("4 outils trouvés", results_text(4));

        let ready = vec![
            tool_ids::DOWNLOADER.to_string(),
            tool_ids::CHAT_STATS.to_string(),
            tool_ids::PREVIEW.to_string(),
        ];
        assert_eq!(
            Some(tool_ids::DOWNLOADER.to_string()),
            featured_tool_id(&ready, None)
        );
        assert_eq!(
            Some(tool_ids::DOWNLOADER.to_string()),
            featured_tool_id(&ready, Some("gone"))
        );
        assert_eq!(
            Some(tool_ids::CHAT_STATS.to_string()),
            featured_tool_id(&ready, Some(tool_ids::CHAT_STATS))
        );
    }
}
