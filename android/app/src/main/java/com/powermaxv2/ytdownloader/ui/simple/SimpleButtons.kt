package com.powermaxv2.ytdownloader.ui.simple

import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry

/** A tool said the way one says it out loud. */
class SimpleButton(val toolId: String, val sentence: String, val help: String)

/** The tools offered for the six big buttons of "Pour mamie". Pure, unit tested. */
object SimpleButtons {
    const val COUNT = 6

    val choices = listOf(
        SimpleButton(ToolRegistry.VOICE_TEXT, "Lire un message vocal", "Le vocal s'écrit en toutes lettres."),
        SimpleButton(ToolRegistry.READ_ALOUD, "Écouter un texte", "Le téléphone lit à voix haute."),
        SimpleButton(ToolRegistry.SCANNER, "Photographier un papier", "Le papier devient un document propre."),
        SimpleButton(ToolRegistry.TIMER, "Lancer un minuteur", "Il sonne quand c'est l'heure."),
        SimpleButton(ToolRegistry.WARRANTIES, "Garder un ticket de caisse", "Pour le retrouver si l'appareil tombe en panne."),
        SimpleButton(ToolRegistry.VOICE_RECORDER, "Enregistrer ma voix", "Pour un souvenir ou un message."),
        SimpleButton(ToolRegistry.SLIDESHOW, "Faire un film avec mes photos", "Les photos défilent en musique."),
        SimpleButton(ToolRegistry.COLLAGE, "Mettre des photos ensemble", "Plusieurs photos sur une seule image."),
        SimpleButton(ToolRegistry.YT_PLAYER, "Regarder une vidéo", "Cherche une chanson, une recette, un film."),
        SimpleButton(ToolRegistry.COMPRESSOR, "Envoyer un fichier trop lourd", "Il devient plus léger, il passe partout."),
        SimpleButton(ToolRegistry.QR_CODE, "Lire un code carré", "Celui des menus et des affiches."),
        SimpleButton(ToolRegistry.UNIT_CONVERTER, "Convertir des grammes ou des mètres", "Pratique pour les recettes."),
        SimpleButton(ToolRegistry.LEVEL, "Voir si c'est bien droit", "Pose le téléphone sur le meuble."),
        SimpleButton(ToolRegistry.BILL_SPLIT, "Partager l'addition", "Combien chacun doit payer."),
        SimpleButton(ToolRegistry.VAULT, "Ranger des photos en secret", "Il faut un code pour les voir."),
        SimpleButton(ToolRegistry.HISTORY, "Retrouver ce que j'ai fait", "Tous les fichiers faits avec Gulp."),
    )
    private val byId = choices.associateBy { it.toolId }

    /** The buttons for the [ids] kept in the settings; the usual six when there is none left. */
    fun of(ids: List<String>): List<SimpleButton> = ids.distinct().mapNotNull(byId::get).take(COUNT).ifEmpty { choices.take(COUNT) }

    /** [ids] with [id] put in or taken out; null when that is not possible (six already, or the last one). */
    fun toggled(ids: List<String>, id: String): List<String>? {
        val now = of(ids).map { it.toolId }
        return when {
            id in now -> (now - id).takeIf { it.isNotEmpty() }
            now.size >= COUNT -> null
            else -> now + id
        }
    }
}
