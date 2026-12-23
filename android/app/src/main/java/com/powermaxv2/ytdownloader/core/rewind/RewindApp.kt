package com.powermaxv2.ytdownloader.core.rewind

/**
 * The apps whose file makes a Rewind. [color] is the first story's, [emoji] falls in it. [steps] say how to get the
 * file, [wait] how long the app takes to prepare it, [limit] what the file does not hold.
 */
enum class RewindApp(
    val label: String,
    val color: Int,
    val emoji: String,
    val steps: List<String>,
    val wait: String,
    val limit: String,
) {
    WHATSAPP(
        "WhatsApp", 0xFF9BE8AE.toInt(), "💬",
        listOf(
            "Dans WhatsApp, ouvre la discussion, puis ⋮ › Plus › Exporter la discussion (iPhone : nom du groupe › Exporter).",
            "Choisis « Sans médias » : c'est plus léger et ça suffit.",
            "Enregistre le fichier, puis ouvre-le ici.",
        ),
        "Prêt tout de suite",
        "40 000 messages au maximum. Impossible si la confidentialité avancée de la discussion est activée.",
    ),
    TIKTOK(
        "TikTok", 0xFF8FF0E4.toInt(), "🎵",
        listOf(
            "Dans TikTok, ouvre Paramètres et confidentialité › Compte › Télécharger tes données.",
            "Choisis le format JSON, pas TXT, puis envoie la demande.",
            "Reviens au même endroit pour télécharger le .zip, puis ouvre-le ici sans le dézipper.",
        ),
        "En général 1 à 4 jours",
        "TikTok donne le lien et la date de chaque vidéo, pas la durée regardée : le temps passé est estimé.",
    ),
    INSTAGRAM(
        "Instagram", 0xFFFFB0D0.toInt(), "💗",
        listOf(
            "Dans Instagram, ouvre Paramètres › Espace Comptes › Vos informations et autorisations › Exporter vos informations.",
            "Choisis le format JSON, pas HTML, et la plus longue période.",
            "Télécharge le .zip quand Instagram te prévient, puis ouvre-le ici. S'il y en a plusieurs, choisis-les tous.",
        ),
        "Souvent quelques heures, 30 jours au maximum",
        "Instagram ne dit pas qui regarde ton profil, et le Rewind non plus.",
    ),
    SPOTIFY(
        "Spotify", 0xFFA5EC8C.toInt(), "🎧",
        listOf(
            "Sur spotify.com, ouvre ton compte › Confidentialité du compte.",
            "Demande l'historique de streaming étendu, c'est le plus complet.",
            "Télécharge le .zip reçu par e-mail, puis ouvre-le ici.",
        ),
        "30 jours au maximum",
        "C'est le fichier le plus précis : la vraie durée de chaque écoute. « Données du compte » marche aussi, sur un an.",
    ),
    YOUTUBE(
        "YouTube", 0xFFFF9D8C.toInt(), "▶️",
        listOf(
            "Sur takeout.google.com, désélectionne tout, puis coche seulement YouTube.",
            "Dans « Plusieurs formats », passe l'historique en JSON (il est en HTML au départ).",
            "Télécharge le .zip, puis ouvre-le ici.",
        ),
        "De quelques minutes à quelques jours",
        "YouTube donne le titre, la chaîne et l'heure, pas la durée regardée : le temps passé est estimé.",
    ),
    SNAPCHAT(
        "Snapchat", 0xFFFFF08A.toInt(), "👻",
        listOf(
            "Dans Snapchat, ouvre Paramètres › Mes données.",
            "Active l'option « Exporter en JSON », puis envoie la demande.",
            "Télécharge le ou les .zip, puis ouvre-les ici en même temps.",
        ),
        "De quelques heures à 7 jours",
        "Le fichier liste les snaps sans leurs images, et seulement les messages enregistrés.",
    ),
    DISCORD(
        "Discord", 0xFFC3B6FF.toInt(), "🎮",
        listOf(
            "Dans Discord, ouvre Paramètres › Données et confidentialité › Demander mes données.",
            "Garde au moins « Messages » coché, puis envoie la demande.",
            "Télécharge le .zip reçu par e-mail, puis ouvre-le ici.",
        ),
        "30 jours au maximum",
        "Seulement les messages que tu as envoyés, pas ceux des autres.",
    ),
}
