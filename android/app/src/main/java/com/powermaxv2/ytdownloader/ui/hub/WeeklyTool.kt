package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A tool put forward for a week, with something to try it on: [photos] painted by Gulp, or a [text]. */
data class WeeklyTool(val toolId: String, val photos: Int = 0, val text: String? = null)

object WeeklyTools {
    /** Only tools whose example runs at once: no permission, no account, nothing to look for. */
    internal val all = listOf(
        WeeklyTool(ToolRegistry.PROFILE_FIT, photos = 1),
        WeeklyTool(ToolRegistry.READ_ALOUD, text = tr("Bonjour, c'est ton téléphone. Donne-moi un cours, un article ou un livre, et je te le lis pendant que tu fais autre chose.")),
        WeeklyTool(ToolRegistry.COLLAGE, photos = 4),
        WeeklyTool(ToolRegistry.COLOR_PICKER, photos = 1),
        WeeklyTool(ToolRegistry.SLIDESHOW, photos = 4),
        WeeklyTool(ToolRegistry.QR_CODE, text = tr("Bravo, tu as scanné le QR code de Gulp !")),
        WeeklyTool(ToolRegistry.PHOTO_BLUR, photos = 1),
        WeeklyTool(ToolRegistry.TIMER, text = tr("préviens-moi dans 10 minutes")),
        WeeklyTool(ToolRegistry.WATERMARK, photos = 1),
        WeeklyTool(ToolRegistry.TEXT_COUNTER, text = tr("Combien de mots dans ce message ? Combien de caractères ? Colle le tien à la place, le compte suit tout seul.")),
        WeeklyTool(ToolRegistry.IMAGE_RESIZER, photos = 3),
    )

    private val firstMonday = LocalDate.of(2024, 1, 1)

    /** The tool of the week of [day] (it changes on Monday), skipping the ones in [known]; null when all are known. */
    fun of(day: LocalDate, known: Collection<String> = emptyList()): WeeklyTool? {
        val week = Math.floorDiv(ChronoUnit.DAYS.between(firstMonday, day), 7L)
        val start = Math.floorMod(week, all.size.toLong()).toInt()
        return all.indices.map { all[(start + it) % all.size] }.firstOrNull { it.toolId !in known }
    }
}
