package com.powermaxv2.ytdownloader.core.quiz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizGameTest {
    private fun question(i: Int, about: String? = null) =
        QuizQuestion("q$i", QuizKind.QUOTE, "?", "Phrase $i", listOf("Ana", "Bob", "Cléo"), i % 3, "", about)

    private fun game(players: Int, total: Int, deck: Int = total) =
        QuizGame.start(listOf("Ana", "Bob", "Cléo", "Dan").take(players), List(deck) { question(it) }, total, people = 3)!!

    private fun QuizGame.play(right: Boolean): QuizGame {
        val shown = show()
        return shown.answer(if (right) shown.current.answer else (shown.current.answer + 1) % 3)
    }

    @Test fun `everyone plays in turn`() {
        var g = game(3, 9)
        val turns = ArrayList<String>()
        val ids = HashSet<String>()
        while (g.stage != QuizStage.OVER) {
            assertEquals(QuizStage.PASS, g.stage)
            turns += g.player.name
            assertTrue(ids.add(g.current.id))
            g = g.play(true).next()
        }
        assertEquals(List(3) { listOf("Ana", "Bob", "Cléo") }.flatten(), turns)
    }

    @Test fun `alone the phone is not passed`() {
        val g = game(1, 5)
        assertEquals(QuizStage.PASS, g.stage)
        assertEquals(QuizStage.QUESTION, g.play(true).next().stage)
    }

    @Test fun `points and streaks`() {
        var g = game(1, 5)
        val points = ArrayList<Int>()
        for (right in listOf(true, true, true, false, true)) {
            g = g.play(right)
            points += g.verdict!!.points
            if (!g.isLast) g = g.next()
        }
        assertEquals(listOf(1, 1, 2, 0, 1), points)
        assertEquals(QuizPlayer(0, "Ana", score = 5, streak = 1, best = 3, right = 4), g.player)
    }

    @Test fun `time up is a wrong answer`() {
        val g = game(2, 4).show().answer(null)
        assertEquals(QuizVerdict(null, false, 0), g.verdict)
        assertEquals(QuizStage.REVEAL, g.stage)
    }

    @Test fun `moves out of turn change nothing`() {
        val g = game(2, 4)
        assertSame(g, g.answer(0))
        assertSame(g, g.next())
        assertSame(g, g.skip())
        val shown = g.show()
        assertSame(shown, shown.answer(7))
        val done = shown.answer(0)
        assertSame(done, done.answer(1))
        assertSame(done, done.skip())
    }

    @Test fun `ties share a rank and the last ones share the round`() {
        var g = game(4, 4)
        for (right in listOf(true, false, true, false)) g = g.play(right).next()
        assertEquals(listOf("Ana" to 1, "Cléo" to 1, "Bob" to 3, "Dan" to 3), g.ranking.map { it.player.name to it.rank })
        assertEquals(listOf("Bob", "Dan"), g.losers.map { it.name })
        assertEquals("Ana et Cléo à égalité !", QuizWords.title(g.ranking, g.total))
        assertTrue(QuizWords.forfeit(g.losers)!!.startsWith("Bob et Dan partagent la tournée"))
        var even = game(2, 2)
        repeat(2) { even = even.play(true).next() }
        assertTrue(even.losers.isEmpty())
        assertEquals("Égalité parfaite !", QuizWords.title(even.ranking, 2))
        assertNull(QuizWords.forfeit(even.losers))
    }

    @Test fun `a skipped question is replaced and never comes back`() {
        var g = game(2, 4, deck = 6).show()
        val out = g.current.id
        g = g.skip()
        assertEquals(QuizStage.QUESTION, g.stage)
        assertEquals("Ana", g.player.name)
        assertEquals(setOf(out), g.skipped)
        val seen = ArrayList<String>()
        while (g.stage != QuizStage.OVER) {
            seen += g.current.id
            g = g.play(true).next()
        }
        assertEquals(4, seen.size)
        assertTrue(out !in seen)
    }

    @Test fun `without spare questions a skip loses the turn`() {
        val g = game(2, 2).show().skip()
        assertEquals("Bob", g.player.name)
        assertEquals(QuizStage.PASS, g.stage)
        assertEquals(QuizStage.OVER, g.show().skip().stage)
    }

    @Test fun `with enough people nobody is asked about themself`() {
        val deck = listOf(question(0, "Ana"), question(1, "Bob Petit"), question(2, "Ana"), question(3, "Bob Petit"))
        var g = QuizGame.start(listOf("ana", "Bob"), deck, 4, people = 4)!!
        while (g.stage != QuizStage.OVER) {
            assertTrue(!QuizFilter.isSamePerson(g.player.name, g.current.about!!))
            g = g.play(true).next()
        }
        assertEquals("Ana", QuizGame.start(listOf("Ana"), deck, 4, people = 2)!!.current.about)
    }

    @Test fun `everybody gets as many questions`() {
        assertEquals(12, QuizGame.total(10, 3, 50))
        assertEquals(10, QuizGame.total(10, 5, 50))
        assertEquals(9, QuizGame.total(10, 3, 11))
        assertEquals(8, QuizGame.total(5, 8, 50))
        assertEquals(6, QuizGame.total(5, 8, 6))
        assertEquals(0, QuizGame.total(5, 2, 0))
    }

    @Test fun `blank and twin names`() {
        assertEquals(listOf("Léa", "Joueur 2", "léa 2", "Léa 3"), QuizGame.names(listOf(" Léa ", "", "léa", "Léa")))
    }

    @Test fun `no question, no game`() {
        assertNull(QuizGame.start(listOf("Ana"), emptyList(), 5, 3))
    }
}
