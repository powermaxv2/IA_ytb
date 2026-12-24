package com.powermaxv2.ytdownloader.core.widget

import com.powermaxv2.ytdownloader.core.entry.QuickTool

/** What the widget shows at a given size: its [tools], the logo, and the names under the icons. */
data class WidgetPlan(val tools: List<QuickTool>, val grid: Boolean, val logo: Boolean, val labels: Boolean) {
    companion object {
        const val MAX_TOOLS = 4

        /** Size of a freshly placed widget (4 × 1 cells), when the launcher does not tell. */
        const val DEFAULT_WIDTH = 320f
        const val DEFAULT_HEIGHT = 84f

        private const val PADDING = 12f
        private const val LOGO = 52f

        /** Narrowest button (a full touch target) and narrowest one with its name readable. */
        private const val BUTTON = 48f
        private const val NAMED_BUTTON = 62f
        private const val ROW_NAMED_HEIGHT = 74f
        private const val GRID_HEIGHT = 112f

        /** The widget with [tools] in [width] × [height] dp: as many of them as fit, in their order. */
        fun of(tools: List<QuickTool>, width: Float, height: Float): WidgetPlan {
            val wanted = tools.take(MAX_TOOLS)
            val inside = width - PADDING
            if (height >= GRID_HEIGHT && wanted.size > 2 && inside >= 2 * BUTTON) {
                val logo = height >= GRID_HEIGHT + LOGO
                val rowHeight = (height - PADDING - if (logo) LOGO else 0f) / 2
                return WidgetPlan(wanted, grid = true, logo = logo, labels = rowHeight >= ROW_NAMED_HEIGHT - PADDING && inside / 2 >= NAMED_BUTTON)
            }
            val logo = inside >= LOGO + wanted.size * BUTTON && wanted.size > 1
            val room = inside - if (logo) LOGO else 0f
            val count = (room / BUTTON).toInt().coerceIn(1, wanted.size.coerceAtLeast(1))
            return WidgetPlan(wanted.take(count), grid = false, logo = logo, labels = height >= ROW_NAMED_HEIGHT && room / count >= NAMED_BUTTON)
        }
    }
}

/** The tools chosen for a widget, as saved text ("scanner,timer"). */
object WidgetTools {
    val default = listOf(QuickTool.SCANNER, QuickTool.RECORDER, QuickTool.TIMER, QuickTool.QR)

    fun encode(tools: List<QuickTool>): String = tools.joinToString(",") { it.id }

    /** Unknown or removed tools are skipped; [default] when nothing is left. */
    fun decode(text: String?): List<QuickTool> =
        text.orEmpty().split(',').mapNotNull(QuickTool::find).distinct().take(WidgetPlan.MAX_TOOLS).ifEmpty { default }

    /** [tool] added at the end or taken out; unchanged when it would leave none, or more than fit. */
    fun toggle(tools: List<QuickTool>, tool: QuickTool): List<QuickTool> = when {
        tool in tools -> if (tools.size > 1) tools - tool else tools
        tools.size < WidgetPlan.MAX_TOOLS -> tools + tool
        else -> tools
    }
}
