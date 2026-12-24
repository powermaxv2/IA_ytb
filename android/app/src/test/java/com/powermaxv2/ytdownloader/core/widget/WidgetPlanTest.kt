package com.powermaxv2.ytdownloader.core.widget

import com.powermaxv2.ytdownloader.core.entry.QuickTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetPlanTest {
    private val four = WidgetTools.default

    @Test fun oneCellShowsOneTool() {
        listOf(40f, 57f, 73f).forEach {
            val plan = WidgetPlan.of(four, it, 60f)
            assertEquals(listOf(QuickTool.SCANNER), plan.tools)
            assertFalse(plan.logo)
        }
    }

    @Test fun moreRoomMoreTools() {
        assertEquals(2, WidgetPlan.of(four, 130f, 60f).tools.size)
        assertEquals(3, WidgetPlan.of(four, 203f, 60f).tools.size)
        val wide = WidgetPlan.of(four, 320f, 84f)
        assertEquals(four, wide.tools)
        assertTrue(wide.logo && wide.labels && !wide.grid)
        // Low or tight: icons alone.
        assertFalse(WidgetPlan.of(four, 320f, 50f).labels)
        assertFalse(WidgetPlan.of(four, 262f, 84f).labels)
    }

    @Test fun tallIsAGrid() {
        val square = WidgetPlan.of(four, 130f, 130f)
        assertTrue(square.grid && !square.logo)
        assertEquals(four, square.tools)
        val tall = WidgetPlan.of(four, 160f, 220f)
        assertTrue(tall.grid && tall.logo && tall.labels)
        // One column, however tall, or two tools: never a grid.
        assertFalse(WidgetPlan.of(four, 70f, 300f).grid)
        assertFalse(WidgetPlan.of(four.take(2), 160f, 220f).grid)
    }

    @Test fun buttonsAreAlwaysBigEnough() {
        for (w in 60..600 step 7) for (h in 40..400 step 11) for (n in 1..4) {
            val plan = WidgetPlan.of(four.take(n), w.toFloat(), h.toFloat())
            assertTrue(plan.tools.isNotEmpty())
            val columns = if (plan.grid) 2 else plan.tools.size
            val room = w - 12 - if (plan.logo && !plan.grid) 52 else 0
            assertTrue("$w×$h, $n: ${room / columns}", room / columns >= 48)
        }
    }

    @Test fun savedToolsSurviveWhatTheyCannotRead() {
        assertEquals(WidgetTools.default, WidgetTools.decode(null))
        assertEquals(WidgetTools.default, WidgetTools.decode("gone,vault,"))
        val chosen = listOf(QuickTool.LEVEL, QuickTool.QR)
        assertEquals(chosen, WidgetTools.decode(WidgetTools.encode(chosen)))
        assertEquals(chosen, WidgetTools.decode("bubble-level,gone,qr-code,qr-code"))
        assertEquals(4, WidgetTools.decode(WidgetTools.encode(QuickTool.entries)).size)
    }

    @Test fun choosing() {
        assertEquals(four, WidgetTools.toggle(four, QuickTool.LEVEL))
        assertEquals(four.drop(1), WidgetTools.toggle(four, QuickTool.SCANNER))
        assertEquals(listOf(QuickTool.QR), WidgetTools.toggle(listOf(QuickTool.QR), QuickTool.QR))
        assertEquals(listOf(QuickTool.QR, QuickTool.READ), WidgetTools.toggle(listOf(QuickTool.QR), QuickTool.READ))
    }
}
