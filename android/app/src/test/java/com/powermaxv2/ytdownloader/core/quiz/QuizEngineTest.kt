package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.WhatsAppChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizEngineTest {
    private val sampleStats = (QuizSample.load() as ChatPhase.Ready).stats
    private val sample = ready(sampleStats)

    private fun stats(text: String): ChatStats = ChatStats.of(WhatsAppChat.parse(text.trimIndent())!!)
    private fun ready(stats: ChatStats): QuizPool = (QuizEngine.pool(stats) as QuizPoolResult.Ready).pool

    /** [n] different sentences, by [authors] in turn, a day apart, at [hour]. */
    private fun chat(authors: List<String>, n: Int, hour: Int = 18): String = (0 until n).joinToString("\n") { i ->
        val word = ('a' + i % 26).toString().repeat(2) + ('a' + i / 26) + "ique"
        "%02d/%02d/2025 %02d:10 - %s: Une phrase vraiment %s pour rire".format(1 + i % 28, 1 + i / 28, hour, authors[i % authors.size], word)
    }

    @Test fun `every line written for the example can be played`() {
        assertEquals(QuizSample.written, sample.quotes.size)
        assertTrue(sample.facts.map { it.kind }.toSet().containsAll(listOf(QuizKind.FASTEST, QuizKind.MEDIA)))
    }

    @Test fun `same seed, same questions`() {
        val a = QuizEngine.deck(sample, 20, seed = 42)
        assertEquals(a, QuizEngine.deck(ready(sampleStats), 20, seed = 42))
        assertNotEquals(a, QuizEngine.deck(sample, 20, seed = 43))
    }

    @Test fun `the right answer is there, once, and no question comes twice`() {
        for (seed in 0L until 200) for (total in listOf(5, 10, 24)) {
            val deck = QuizEngine.deck(sample, total, seed)
            assertEquals(sample.size, deck.size)
            assertEquals(deck.size, deck.map { it.id }.toSet().size)
            deck.forEach { q ->
                assertTrue(q.choices.size in 2..QuizEngine.MAX_CHOICES)
                assertEquals(q.choices.size, q.choices.toSet().size)
                assertTrue(q.answer in q.choices.indices)
                val right = q.choices[q.answer]
                when (q.kind) {
                    QuizKind.QUOTE -> assertEquals(sample.quotes.first { it.id == q.id }.author, right)
                    QuizKind.MIDNIGHT -> {
                        val hour = Math.floorMod(sample.quotes.first { it.id == q.id }.clock, 86_400L) / 3_600
                        assertEquals(if (hour < 5) QuizEngine.AFTER else QuizEngine.BEFORE, right)
                        assertTrue(hour < 5 || hour >= 20)
                    }
                    else -> assertEquals(sample.facts.first { it.id == q.id }.right, right)
                }
            }
            assertEquals(QuizKind.QUOTE, deck[0].kind)
            assertTrue(deck.take(total).count { it.kind == QuizKind.QUOTE } >= total / 2)
        }
    }

    @Test fun `skipped questions never come back, seen ones come last`() {
        val first = QuizEngine.deck(sample, 10, 1)
        val skipped = first.take(4).map { it.id }.toSet()
        val seen = first.drop(4).take(6).filter { it.kind == QuizKind.QUOTE }.map { it.id }.toSet()
        for (seed in 0L until 50) {
            val deck = QuizEngine.deck(sample, 10, seed, skipped, seen)
            assertTrue(deck.none { it.id in skipped })
            assertTrue(deck.take(10).none { it.id in seen })
            assertEquals(sample.available(skipped), deck.size)
        }
    }

    @Test fun `answers are shared between the people`() {
        val chatty = chat(listOf("Ana", "Ana", "Ana", "Ana", "Bob"), 100)
        val deck = QuizEngine.deck(ready(stats(chatty)), 10, 3).take(10).filter { it.kind == QuizKind.QUOTE }
        assertTrue(deck.count { it.about == "Bob" } >= 4)
    }

    @Test fun `two people give two choices`() {
        val pool = ready(stats(chat(listOf("Ana", "Bob"), 12)))
        assertEquals(12, pool.quotes.size)
        QuizEngine.deck(pool, 5, 9).filter { it.kind == QuizKind.QUOTE }.forEach { assertEquals(setOf("Ana", "Bob"), it.choices.toSet()) }
    }

    @Test fun `a sentence two people wrote is not asked, one repeated by its author once`() {
        val pool = ready(
            stats(
                chat(listOf("Ana", "Bob"), 12) + """

01/11/2025 18:00 - Ana: On mange quoi ce soir ?
01/11/2025 18:01 - Bob: on mange quoi ce soiiir
01/11/2025 18:02 - Ana: Je déteste les épinards crus
01/11/2025 18:03 - Ana: je déteste les épinards crus !!""",
            ),
        )
        assertTrue(pool.quotes.none { "mange quoi" in it.text })
        assertEquals(1, pool.quotes.count { "épinards" in it.text })
    }

    @Test fun `too few messages, or people, is said clearly`() {
        val few = QuizEngine.pool(stats(chat(listOf("Ana", "Bob"), 3))) as QuizPoolResult.TooFew
        assertTrue(few.message, few.message.startsWith("Seulement 3 questions possibles. Il en faut au moins 5."))
        val alone = QuizEngine.pool(stats(chat(listOf("Ana"), 30))) as QuizPoolResult.TooFew
        assertEquals(QuizEngine.TWO_PEOPLE, alone.message)
        val number = QuizEngine.pool(stats(chat(listOf("Ana", "+33 6 12 34 56 78"), 30))) as QuizPoolResult.TooFew
        assertEquals(QuizEngine.TWO_PEOPLE, number.message)
    }

    @Test fun `a contact without a name is never shown`() {
        val pool = ready(stats(chat(listOf("Ana", "+33 6 12 34 56 78", "Bob"), 45)))
        QuizEngine.deck(pool, 10, 5).forEach { q -> assertTrue(("${q.prompt} ${q.detail} ${q.choices}"), "+33" !in "${q.prompt} ${q.detail} ${q.choices}") }
    }

    @Test fun `ties make no question on numbers`() {
        val voice = "PTT-20250101-WA000%d.opus (fichier joint)"
        fun withVoices(ana: Int, bob: Int) = ready(
            stats(
                chat(listOf("Ana", "Bob"), 12) + "\n" + (List(ana) { "Ana" } + List(bob) { "Bob" })
                    .mapIndexed { i, who -> "02/12/2025 1$i:00 - $who: ${voice.format(i)}" }.joinToString("\n"),
            ),
        ).facts.firstOrNull { it.id == "voices" }
        assertEquals(null, withVoices(3, 3))
        assertEquals("Ana", withVoices(4, 2)?.right)
    }

    @Test fun `favourite emoji has a single right answer`() {
        val lines = (0 until 6).joinToString("\n") { "03/12/2025 1$it:00 - Ana: 🦊 ❤️" } + "\n03/12/2025 18:00 - Ana: 🦊"
        val fact = ready(stats(chat(listOf("Ana", "Bob"), 12) + "\n" + lines)).facts.first { it.id == "emoji:Ana" }
        assertEquals("🦊", fact.right)
        assertTrue(fact.right !in fact.wrong)
        assertEquals("Ana", fact.about)
    }

    @Test fun `long discussions stay light`() {
        val big = ready(stats((0 until 40).joinToString("\n") { d -> chat(listOf("Ana", "Bob"), 300).replace("vraiment", "vraiment " + "x".repeat(3) + ('a' + d % 26) + ('a' + d / 26)) }))
        assertTrue(big.quotes.size <= 400)
    }
}
