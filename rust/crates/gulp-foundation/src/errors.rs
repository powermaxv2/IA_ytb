//! Human-friendly French error mapping for yt-dlp output mirroring `core/Errors.kt`.

use std::sync::OnceLock;

use regex::Regex;

fn extractor_prefix() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^\[[^\]]+\] [^:]+: ").expect("valid extractor prefix regex"))
}

/// Turns raw yt-dlp stderr/stdout lines into a short, readable French error message.
pub fn friendly_ytdlp_error(lines: &[String]) -> String {
    let cleaned: Vec<&str> = lines
        .iter()
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .collect();
    let Some(&raw) = cleaned
        .iter()
        .rev()
        .find(|line| line.starts_with("ERROR:"))
        .or_else(|| cleaned.last())
    else {
        return "Erreur inconnue.".to_string();
    };

    let without_error = raw.strip_prefix("ERROR:").unwrap_or(raw).trim();
    let message = extractor_prefix().replace(without_error, "").into_owned();
    let lower = message.to_lowercase();
    let raw_lower = raw.to_lowercase();
    let from_instagram = raw_lower.contains("instagram");
    let from_facebook = raw_lower.contains("[facebook");

    if lower.contains("unsupported url") {
        "Aucune vidéo détectée à ce lien : le site n'est pas pris en charge, ou la page ne contient pas de vidéo.".to_string()
    } else if lower.contains("is not a valid url") {
        "Ce lien n'est pas valide.".to_string()
    } else if lower.contains("cannot parse data")
        || (from_facebook && lower.contains("only available for registered users"))
    {
        "Facebook ne montre pas cette vidéo sans compte : elle n'est pas publique (amis, groupe privé) ou a été supprimée. Si elle est bien publique, mettez yt-dlp à jour dans les réglages.".to_string()
    } else if from_facebook && lower.contains("facebook said") {
        "Facebook indique que cette vidéo n'est plus disponible.".to_string()
    } else if from_instagram && (lower.contains("private") || lower.contains("follow")) {
        "Publication d'un compte privé : l'app ne se connecte à aucun compte Instagram, elle ne peut pas la lire.".to_string()
    } else if from_instagram
        && (lower.contains("login")
            || lower.contains("logged")
            || lower.contains("cookies")
            || lower.contains("authentication")
            || lower.contains("rate-limit")
            || lower.contains("not available")
            || lower.contains("401"))
    {
        "Instagram ne montre pas cette publication sans compte : elle est privée ou supprimée, ou Instagram limite l'accès un moment. Si elle est publique, mettez yt-dlp à jour dans les réglages, puis réessayez.".to_string()
    } else if lower.contains("only available for registered users") {
        "Ce site ne montre cette vidéo qu'avec un compte : elle ne peut pas être téléchargée."
            .to_string()
    } else if lower.contains("there is no video in this post")
        || lower.contains("no video formats found")
    {
        if from_instagram {
            "Cette publication Instagram ne contient pas de vidéo.".to_string()
        } else {
            "Aucune vidéo à ce lien : la publication ne contient que des photos ou du texte."
                .to_string()
        }
    } else if lower.contains("no video could be found in this tweet") {
        "Ce post X ne contient pas de vidéo (les photos ne sont pas prises en charge).".to_string()
    } else if lower.contains("protected tweet") || lower.contains("nsfw tweet") {
        "Ce post X est protégé ou réservé aux adultes : il faudrait un compte X, non pris en charge.".to_string()
    } else if lower.contains("twitter api says") || lower.contains("error(s) while querying api") {
        "X ne donne pas ce post : il est supprimé, privé ou indisponible.".to_string()
    } else if lower.contains("guest token") {
        "X refuse l'accès pour le moment. Réessayez plus tard, ou mettez yt-dlp à jour dans les réglages.".to_string()
    } else if lower.contains("unable to extract webpage video data")
        || lower.contains("unable to extract aweme detail")
    {
        "TikTok n'a pas donné cette vidéo : elle est privée ou supprimée, ou c'est un diaporama de photos (non pris en charge). Réessayez, ou mettez yt-dlp à jour dans les réglages.".to_string()
    } else if lower.contains("ip address is blocked") {
        "Ce site bloque l'accès à cette vidéo depuis votre connexion.".to_string()
    } else if lower.contains("do not have permission to view this post") {
        "Cette vidéo TikTok est privée : il faudrait un compte, non pris en charge.".to_string()
    } else if lower.contains("drm") && lower.contains("protected") {
        "Cette vidéo est protégée (DRM) : elle ne peut pas être téléchargée.".to_string()
    } else if lower.contains("unable to obtain file audio codec") {
        "Cette vidéo n'a pas de son : rien à extraire en audio. Choisissez « Vidéo + son »."
            .to_string()
    } else if lower.contains("is unusual and will be skipped") {
        "Ce site propose un fichier au format inhabituel, refusé par sécurité : il ne peut pas être téléchargé.".to_string()
    } else if lower.contains("geo restrict") || lower.contains("not available in your country") {
        "Vidéo indisponible dans votre pays.".to_string()
    } else if lower.contains("private video") {
        "Cette vidéo est privée.".to_string()
    } else if lower.contains("confirm your age") {
        "Vidéo soumise à une limite d'âge : elle ne peut pas être téléchargée sans compte."
            .to_string()
    } else if lower.contains("not a bot") {
        "YouTube demande une vérification anti-robot : mettez à jour yt-dlp dans les réglages, ou réessayez plus tard.".to_string()
    } else if lower.contains("video unavailable") {
        "Vidéo indisponible.".to_string()
    } else if lower.contains("members-only") || lower.contains("join this channel") {
        "Vidéo réservée aux membres de la chaîne.".to_string()
    } else if lower.contains("http error 404") {
        "Lien introuvable (404) : la page ou le fichier n'existe plus.".to_string()
    } else if lower.contains("http error 403") {
        "Accès refusé (403). Mettez à jour yt-dlp dans les réglages.".to_string()
    } else if lower.contains("http error 429") {
        "Trop de requêtes : le site limite temporairement l'accès. Réessayez plus tard.".to_string()
    } else if (lower.contains("unable to download") && lower.contains("urlopen"))
        || lower.contains("failed to resolve")
        || lower.contains("network is unreachable")
    {
        "Connexion impossible. Vérifiez votre réseau.".to_string()
    } else if lower.contains("no space left") {
        "Espace de stockage insuffisant sur le téléphone.".to_string()
    } else {
        message
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn s(lines: &[&str]) -> Vec<String> {
        lines.iter().map(|l| (*l).to_string()).collect()
    }

    #[test]
    fn maps_common_ytdlp_errors() {
        assert_eq!("Erreur inconnue.", friendly_ytdlp_error(&[]));
        assert_eq!(
            "Cette vidéo est privée.",
            friendly_ytdlp_error(&s(&[
                "WARNING: something",
                "ERROR: [youtube] abc: Private video. Sign in if you've been granted access"
            ]))
        );
        assert_eq!(
            "Cette publication Instagram ne contient pas de vidéo.",
            friendly_ytdlp_error(&s(&[
                "ERROR: [Instagram] xyz: There is no video in this post"
            ]))
        );
        assert_eq!(
            "Aucune vidéo à ce lien : la publication ne contient que des photos ou du texte.",
            friendly_ytdlp_error(&s(&["ERROR: [generic] xyz: No video formats found"]))
        );
        assert_eq!(
            "Connexion impossible. Vérifiez votre réseau.",
            friendly_ytdlp_error(&s(&["ERROR: Unable to download webpage: <urlopen error>"]))
        );
        assert_eq!(
            "Espace de stockage insuffisant sur le téléphone.",
            friendly_ytdlp_error(&s(&["ERROR: [Errno 28] No space left on device"]))
        );
        assert_eq!(
            "Unexpected extractor failure",
            friendly_ytdlp_error(&s(&["ERROR: [vimeo] 123: Unexpected extractor failure"]))
        );
    }

    #[test]
    fn maps_platform_specific_errors() {
        assert!(friendly_ytdlp_error(&s(&[
            "ERROR: [facebook] 123: This video is only available for registered users"
        ]))
        .contains("Facebook ne montre pas"));
        assert!(friendly_ytdlp_error(&s(&[
            "ERROR: [Instagram] 123: Login required to access this post"
        ]))
        .contains("Instagram ne montre pas"));
        assert!(friendly_ytdlp_error(&s(&[
            "ERROR: [twitter] 123: No video could be found in this tweet"
        ]))
        .contains("Ce post X ne contient pas de vidéo"));
        assert!(friendly_ytdlp_error(&s(&[
            "ERROR: [TikTok] 123: Unable to extract webpage video data"
        ]))
        .contains("TikTok n'a pas donné"));
    }
}
