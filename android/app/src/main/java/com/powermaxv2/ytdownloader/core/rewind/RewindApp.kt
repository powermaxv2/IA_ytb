package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.i18n.tr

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
            tr("Dans WhatsApp, ouvre la discussion, puis ⋮ › Plus › Exporter la discussion (iPhone : nom du groupe › Exporter)."),
            tr("Choisis « Sans médias » : c'est plus léger et ça suffit."),
            tr("Enregistre le fichier, puis ouvre-le ici."),
        ),
        tr("Prêt tout de suite"),
        tr("40 000 messages au maximum. Impossible si la confidentialité avancée de la discussion est activée."),
    ),
    TIKTOK(
        "TikTok", 0xFF8FF0E4.toInt(), "🎵",
        listOf(
            tr("Dans TikTok, ouvre Paramètres et confidentialité › Compte › Télécharger tes données."),
            tr("Choisis le format JSON, pas TXT, puis envoie la demande."),
            tr("Reviens au même endroit pour télécharger le .zip, puis ouvre-le ici sans le dézipper."),
        ),
        tr("En général 1 à 4 jours"),
        tr("TikTok donne le lien et la date de chaque vidéo, pas la durée regardée : le temps passé est estimé."),
    ),
    INSTAGRAM(
        "Instagram", 0xFFFFB0D0.toInt(), "💗",
        listOf(
            tr("Dans Instagram, ouvre Paramètres › Espace Comptes › Vos informations et autorisations › Exporter vos informations."),
            tr("Choisis le format JSON, pas HTML, et la plus longue période."),
            tr("Télécharge le .zip quand Instagram te prévient, puis ouvre-le ici. S'il y en a plusieurs, choisis-les tous."),
        ),
        tr("Souvent quelques heures, 30 jours au maximum"),
        tr("Instagram ne dit pas qui regarde ton profil, et le Rewind non plus."),
    ),
    SPOTIFY(
        "Spotify", 0xFFA5EC8C.toInt(), "🎧",
        listOf(
            tr("Sur spotify.com, ouvre ton compte › Confidentialité du compte."),
            tr("Demande l'historique de streaming étendu, c'est le plus complet."),
            tr("Télécharge le .zip reçu par e-mail, puis ouvre-le ici."),
        ),
        tr("30 jours au maximum"),
        tr("C'est le fichier le plus précis : la vraie durée de chaque écoute. « Données du compte » marche aussi, sur un an."),
    ),
    YOUTUBE(
        "YouTube", 0xFFFF9D8C.toInt(), "▶️",
        listOf(
            tr("Sur takeout.google.com, désélectionne tout, puis coche seulement YouTube."),
            tr("Dans « Plusieurs formats », passe l'historique en JSON (il est en HTML au départ)."),
            tr("Télécharge le .zip, puis ouvre-le ici."),
        ),
        tr("De quelques minutes à quelques jours"),
        tr("YouTube donne le titre, la chaîne et l'heure, pas la durée regardée : le temps passé est estimé."),
    ),
    SNAPCHAT(
        "Snapchat", 0xFFFFF08A.toInt(), "👻",
        listOf(
            tr("Dans Snapchat, ouvre Paramètres › Mes données."),
            tr("Active l'option « Exporter en JSON », puis envoie la demande."),
            tr("Télécharge le ou les .zip, puis ouvre-les ici en même temps."),
        ),
        tr("De quelques heures à 7 jours"),
        tr("Le fichier liste les snaps sans leurs images, et seulement les messages enregistrés."),
    ),
    DISCORD(
        "Discord", 0xFFC3B6FF.toInt(), "🎮",
        listOf(
            tr("Dans Discord, ouvre Paramètres › Données et confidentialité › Demander mes données."),
            tr("Garde au moins « Messages » coché, puis envoie la demande."),
            tr("Télécharge le .zip reçu par e-mail, puis ouvre-le ici."),
        ),
        tr("30 jours au maximum"),
        tr("Seulement les messages que tu as envoyés, pas ceux des autres."),
    ),
}
