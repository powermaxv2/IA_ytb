package com.powermaxv2.ytdownloader.core.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChessTest {
    private val clock = ChessClock(Pace(3, 2))

    @Test fun theFirstPressStartsTheOtherPlayer() {
        val on = clock.press(Side.TOP, 1_000)
        assertEquals(Side.BOTTOM, on.turn)
        assertEquals(Side.BOTTOM, on.white)
        assertEquals(170_000L, on.left(Side.BOTTOM, 11_000))
        assertEquals(180_000L, on.left(Side.TOP, 11_000))
        assertEquals(0, on.moves(Side.TOP))
    }

    @Test fun aMoveWinsTheIncrement() {
        val on = clock.press(Side.TOP, 0).press(Side.BOTTOM, 10_000)
        assertEquals(172_000L, on.left(Side.BOTTOM, 15_000))
        assertEquals(175_000L, on.left(Side.TOP, 15_000))
        assertEquals(1, on.moves(Side.BOTTOM))
    }

    @Test fun onlyThePlayerToMoveCanPress() {
        val on = clock.press(Side.TOP, 0)
        assertSame(on, on.press(Side.TOP, 5_000))
    }

    @Test fun aPauseStopsTheTime() {
        val paused = clock.press(Side.TOP, 0).pause(30_000)
        assertTrue(paused.paused)
        assertSame(paused, paused.press(Side.BOTTOM, 40_000))
        assertEquals(140_000L, paused.resume(100_000).left(Side.BOTTOM, 110_000))
    }

    @Test fun theFlagFalls() {
        val over = clock.press(Side.TOP, 0).check(180_000)
        assertEquals(Side.BOTTOM, over.fallen)
        assertFalse(over.running)
        assertFalse(over.paused)
        // Too late to press: the increment does not save the player.
        assertEquals(Side.BOTTOM, clock.press(Side.TOP, 0).press(Side.BOTTOM, 200_000).fallen)
        assertNull(clock.press(Side.TOP, 0).check(179_999).fallen)
        assertEquals(clock, over.reset())
    }

    @Test fun times() {
        assertEquals("5:00", ChessClock.text(300_000))
        assertEquals("4:59", ChessClock.text(298_500))
        assertEquals("9,4", ChessClock.text(9_450))
        assertEquals("1:30:00", ChessClock.text(5_400_000))
    }

    @Test fun theBoardIsSetRight() {
        val all = Chess.laid(Chess.setup.lastIndex)
        assertEquals(32, all.size)
        assertEquals(32, all.map { it.from }.toSet().size)
        assertTrue(Square.of("h1").light)
        assertTrue(all.first { it.piece == Piece.QUEEN && it.white }.from.light)
        assertFalse(all.first { it.piece == Piece.QUEEN && !it.white }.from.light)
        assertTrue(Chess.laid(0).isEmpty())
    }

    @Test fun moves() {
        val d4 = Square.of("d4")
        assertEquals(8, Chess.reach(Piece.KING, d4).size)
        assertEquals(27, Chess.reach(Piece.QUEEN, d4).size)
        assertEquals(14, Chess.reach(Piece.ROOK, d4).size)
        assertEquals(13, Chess.reach(Piece.BISHOP, d4).size)
        assertEquals(2, Chess.reach(Piece.KNIGHT, Square.of("a1")).size)
        assertEquals(2, Chess.reach(Piece.PAWN, Square.of("e2")).size)
    }

    @Test fun chess960RowsAreLegal() = repeat(500) { seed ->
        val row = Chess.shuffled(Random(seed))
        assertEquals(Piece.entries.filter { it != Piece.PAWN }.associateWith { Chess.count(it) }, row.groupingBy { it }.eachCount().toSortedMap())
        val (b1, b2) = row.indices.filter { row[it] == Piece.BISHOP }
        assertEquals(1, (b1 + b2) % 2)
        val (r1, r2) = row.indices.filter { row[it] == Piece.ROOK }
        assertTrue(row.indexOf(Piece.KING) in r1..r2)
    }

    @Test fun material() = assertEquals(13, Chess.worth(mapOf(Piece.ROOK to 2, Piece.PAWN to 3)))
}
