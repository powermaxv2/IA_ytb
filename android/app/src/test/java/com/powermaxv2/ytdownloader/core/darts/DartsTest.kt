package com.powermaxv2.ytdownloader.core.darts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DartsTest {
    private val t20 = Dart(20, 3)
    private fun game(start: Int = 301, doubleOut: Boolean = true, vararg darts: Dart) =
        DartsGame(listOf("Léa", "Tom"), DartsRules(start, doubleOut), darts.toList())

    @Test fun threeDartsThenTheNextPlayer() {
        val s = game(501, true, t20, t20, t20, Dart(5)).score
        assertEquals(listOf(321, 496), s.left)
        assertEquals(1, s.player)
        assertEquals(listOf(Dart(5)), s.turn)
        assertEquals(180.0, s.averages[0], 0.01)
    }

    @Test fun aBustDoesNotCount() {
        // 301 - 180 = 121, then T20 T20 leaves 1: impossible to end on a double.
        val s = game(301, true, t20, t20, t20, Dart.MISS, Dart.MISS, Dart.MISS, t20, t20).score
        assertTrue(s.bust)
        assertEquals(121, s.left[0])
        assertEquals(1, s.player)
    }

    @Test fun theLastDartIsADouble() {
        val before = arrayOf(t20, t20, t20, Dart.MISS, Dart.MISS, Dart.MISS, t20, Dart(7, 3))
        assertEquals(0, game(301, true, *before, Dart(20, 2)).score.winner)
        assertTrue(game(301, true, *before, Dart(20), Dart.MISS, Dart.MISS, Dart.MISS, Dart(20)).score.bust)
        assertEquals(0, game(301, false, *before, Dart(20), Dart.MISS, Dart.MISS, Dart.MISS, Dart(20)).score.winner)
    }

    @Test fun undoAcrossTurns() {
        val g = game(301, true, t20, t20, t20)
        assertEquals(1, g.score.player)
        assertEquals(0, g.undo().score.player)
        assertEquals(181, g.undo().score.left[0])
    }

    @Test fun aGameIsKept() {
        val g = game(701, false, t20, Dart.BULL, Dart.MISS)
        assertEquals(g, DartsGame.decode(g.encode()))
        assertEquals(game(), DartsGame.decode(game().encode()))
        listOf(null, "", "x\n1\n", "a\n999 true\n").forEach { assertNull(DartsGame.decode(it)) }
    }

    @Test fun theBoard() {
        assertEquals(Dart.BULL, DartBoard.at(0f, 0f))
        assertEquals(Dart(25), DartBoard.at(0.15f, 0f))
        assertEquals(Dart(20, 3), DartBoard.at(0f, -0.57f))
        assertEquals(Dart(6, 2), DartBoard.at(0.95f, 0f))
        assertEquals(Dart(3), DartBoard.at(0f, 0.75f))
        assertEquals(Dart(11), DartBoard.at(-0.3f, 0f))
        assertEquals(Dart(5), DartBoard.at(-0.23f, -0.71f))
        assertEquals(Dart.MISS, DartBoard.at(0.9f, 0.9f))
    }

    @Test fun checkouts() {
        assertEquals(listOf("T20", "T20", "50"), Checkout.of(170, 3, true)!!.map { it.label })
        assertEquals(listOf("D20"), Checkout.of(40, 3, true)!!.map { it.label })
        listOf(169, 168, 166, 165, 163, 162, 159, 1).forEach { assertNull("$it", Checkout.of(it, 3, true)) }
        (2..158).forEach { left ->
            val way = Checkout.of(left, 3, true)!!
            assertEquals(left, way.sumOf { it.points })
            assertTrue(way.last().isDouble)
        }
    }
}
