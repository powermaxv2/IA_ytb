package com.powermaxv2.ytdownloader.core.scores

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreSheetTest {
    private val sheet = ScoreSheet(listOf("Léa", "Tom", "Zoé")).add(0, 5).add(1, 10).add(0, -2)

    @Test fun totalsAndLeaders() {
        assertEquals(listOf(3, 10, 0), sheet.totals)
        assertEquals(setOf(1), sheet.leaders)
        assertEquals(emptySet<Int>(), sheet.cleared().leaders)
        assertEquals(5, sheet.undo().totals[0])
    }

    @Test fun aPlayerWhoLeavesTakesTheirPoints() {
        assertEquals(listOf(3, 10), sheet.add(2, 7).leave().totals)
        assertEquals(2, sheet.leave().leave().players.size)
        assertEquals(ScoreSheet.MAX_PLAYERS, (1..20).fold(sheet) { s, i -> s.join("$i") }.players.size)
    }

    @Test fun aSheetIsKept() {
        assertEquals(sheet, ScoreSheet.decode(sheet.encode()))
        assertEquals(sheet.cleared(), ScoreSheet.decode(sheet.cleared().encode()))
        listOf(null, "", "a\n", "a\tb\n7:1").forEach { assertNull(ScoreSheet.decode(it)) }
    }

    @Test fun diceShowOneToSix() = assertTrue(Dice.roll(600).all { it in 1..6 })
}
