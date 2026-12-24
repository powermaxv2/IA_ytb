package com.powermaxv2.ytdownloader.core

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.util.Locale

object Errors {
    private val extractorPrefix = Regex("""^\[[^\]]+] [^:]+: """)

    /** Turns yt-dlp output into a short, readable French message. */
    fun friendly(lines: List<String>): String {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val raw = cleaned.lastOrNull { it.startsWith("ERROR:") } ?: cleaned.lastOrNull() ?: return tr("Erreur inconnue.")
        val message = raw.removePrefix("ERROR:").trim().replace(extractorPrefix, "")
        val lower = message.lowercase(Locale.ROOT)
        val fromInstagram = "instagram" in raw.lowercase(Locale.ROOT)
        val fromFacebook = "[facebook" in raw.lowercase(Locale.ROOT)
        return when {
            "unsupported url" in lower ->
                tr("Aucune vidéo détectée à ce lien : le site n'est pas pris en charge, ou la page ne contient pas de vidéo.")
            "is not a valid url" in lower -> tr("Ce lien n'est pas valide.")
            // Facebook gives logged-out visitors a page without the video: not public (friends, group), or removed.
            "cannot parse data" in lower || (fromFacebook && "only available for registered users" in lower) ->
                tr("Facebook ne montre pas cette vidéo sans compte : elle n'est pas publique (amis, groupe privé) " +
                    "ou a été supprimée. Si elle est bien publique, mettez yt-dlp à jour dans les réglages.")
            fromFacebook && "facebook said" in lower -> tr("Facebook indique que cette vidéo n'est plus disponible.")
            fromInstagram && ("private" in lower || "follow" in lower) ->
                tr("Publication d'un compte privé : l'app ne se connecte à aucun compte Instagram, elle ne peut pas la lire.")
            fromInstagram && (
                "login" in lower || "logged" in lower || "cookies" in lower || "authentication" in lower ||
                    "rate-limit" in lower || "not available" in lower || "401" in lower
                ) ->
                tr("Instagram ne montre pas cette publication sans compte : elle est privée ou supprimée, ou Instagram " +
                    "limite l'accès un moment. Si elle est publique, mettez yt-dlp à jour dans les réglages, puis réessayez.")
            "only available for registered users" in lower ->
                tr("Ce site ne montre cette vidéo qu'avec un compte : elle ne peut pas être téléchargée.")
            "there is no video in this post" in lower || "no video formats found" in lower ->
                if (fromInstagram) {
                    tr("Cette publication Instagram ne contient pas de vidéo.")
                } else {
                    tr("Aucune vidéo à ce lien : la publication ne contient que des photos ou du texte.")
                }
            "no video could be found in this tweet" in lower ->
                tr("Ce post X ne contient pas de vidéo (les photos ne sont pas prises en charge).")
            "protected tweet" in lower || "nsfw tweet" in lower ->
                tr("Ce post X est protégé ou réservé aux adultes : il faudrait un compte X, non pris en charge.")
            "twitter api says" in lower || "error(s) while querying api" in lower ->
                tr("X ne donne pas ce post : il est supprimé, privé ou indisponible.")
            "guest token" in lower -> tr("X refuse l'accès pour le moment. Réessayez plus tard, ou mettez yt-dlp à jour dans les réglages.")
            "unable to extract webpage video data" in lower || "unable to extract aweme detail" in lower ->
                tr("TikTok n'a pas donné cette vidéo : elle est privée ou supprimée, ou c'est un diaporama de photos " +
                    "(non pris en charge). Réessayez, ou mettez yt-dlp à jour dans les réglages.")
            "ip address is blocked" in lower -> tr("Ce site bloque l'accès à cette vidéo depuis votre connexion.")
            "do not have permission to view this post" in lower ->
                tr("Cette vidéo TikTok est privée : il faudrait un compte, non pris en charge.")
            "drm" in lower && "protected" in lower -> tr("Cette vidéo est protégée (DRM) : elle ne peut pas être téléchargée.")
            "unable to obtain file audio codec" in lower ->
                tr("Cette vidéo n'a pas de son : rien à extraire en audio. Choisissez « Vidéo + son ».")
            "is unusual and will be skipped" in lower ->
                tr("Ce site propose un fichier au format inhabituel, refusé par sécurité : il ne peut pas être téléchargé.")
            "geo restrict" in lower || "not available in your country" in lower -> tr("Vidéo indisponible dans votre pays.")
            "private video" in lower -> tr("Cette vidéo est privée.")
            "confirm your age" in lower -> tr("Vidéo soumise à une limite d'âge : elle ne peut pas être téléchargée sans compte.")
            "not a bot" in lower -> tr("YouTube demande une vérification anti-robot : mettez à jour yt-dlp dans les réglages, ou réessayez plus tard.")
            "video unavailable" in lower -> tr("Vidéo indisponible.")
            "members-only" in lower || "join this channel" in lower -> tr("Vidéo réservée aux membres de la chaîne.")
            "http error 404" in lower -> tr("Lien introuvable (404) : la page ou le fichier n'existe plus.")
            "http error 403" in lower -> tr("Accès refusé (403). Mettez à jour yt-dlp dans les réglages.")
            "http error 429" in lower -> tr("Trop de requêtes : le site limite temporairement l'accès. Réessayez plus tard.")
            ("unable to download" in lower && "urlopen" in lower) || "failed to resolve" in lower ||
                "network is unreachable" in lower -> tr("Connexion impossible. Vérifiez votre réseau.")
            "no space left" in lower -> tr("Espace de stockage insuffisant sur le téléphone.")
            else -> message
        }
    }
}
