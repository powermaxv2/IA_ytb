package com.powermaxv2.ytdownloader.ui.simple

import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry

/** A tool said the way one says it out loud. */
class SimpleButton(val toolId: String, val sentence: String, val help: String)

/** The tools offered for the six big buttons of "Pour mamie". Pure, unit tested. */
object SimpleButtons {
    const val COUNT = 6

    val choices = listOfNotNull(
        SimpleButton(ToolRegistry.VOICE_TEXT, tr("Lire un message vocal"), tr("Le vocal s'écrit en toutes lettres.")),
        SimpleButton(ToolRegistry.READ_ALOUD, tr("Écouter un texte"), tr("Le téléphone lit à voix haute.")),
        SimpleButton(ToolRegistry.SCANNER, tr("Photographier un papier"), tr("Le papier devient un document propre.")),
        SimpleButton(ToolRegistry.TIMER, tr("Lancer un minuteur"), tr("Il sonne quand c'est l'heure.")),
        SimpleButton(ToolRegistry.WARRANTIES, tr("Garder un ticket de caisse"), tr("Pour le retrouver si l'appareil tombe en panne.")),
        SimpleButton(ToolRegistry.VOICE_RECORDER, tr("Enregistrer ma voix"), tr("Pour un souvenir ou un message.")),
        SimpleButton(ToolRegistry.SLIDESHOW, tr("Faire un film avec mes photos"), tr("Les photos défilent en musique.")),
        SimpleButton(ToolRegistry.COLLAGE, tr("Mettre des photos ensemble"), tr("Plusieurs photos sur une seule image.")),
        if (Edition.STORE) null else SimpleButton(ToolRegistry.YT_PLAYER, tr("Regarder une vidéo"), tr("Cherche une chanson, une recette, un film.")),
        SimpleButton(ToolRegistry.COMPRESSOR, tr("Envoyer un fichier trop lourd"), tr("Il devient plus léger, il passe partout.")),
        SimpleButton(ToolRegistry.QR_CODE, tr("Lire un code carré"), tr("Celui des menus et des affiches.")),
        SimpleButton(ToolRegistry.UNIT_CONVERTER, tr("Convertir des grammes ou des mètres"), tr("Pratique pour les recettes.")),
        SimpleButton(ToolRegistry.LEVEL, tr("Voir si c'est bien droit"), tr("Pose le téléphone sur le meuble.")),
        SimpleButton(ToolRegistry.BILL_SPLIT, tr("Partager l'addition"), tr("Combien chacun doit payer.")),
        SimpleButton(ToolRegistry.VAULT, tr("Ranger des photos en secret"), tr("Il faut un code pour les voir.")),
        SimpleButton(ToolRegistry.HISTORY, tr("Retrouver ce que j'ai fait"), tr("Tous les fichiers faits avec Gulp.")),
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
