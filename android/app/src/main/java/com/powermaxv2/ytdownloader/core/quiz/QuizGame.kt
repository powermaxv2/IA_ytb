package com.powermaxv2.ytdownloader.core.quiz

import com.powermaxv2.ytdownloader.core.i18n.tr

/** Optional clock for each question. */
enum class QuizTimer(val seconds: Int, val label: String) {
    NONE(0, tr("Sans chrono")),
    SHORT(10, "10 s"),
    LONG(20, "20 s"),
}

/** [PASS] hides the question while the phone changes hands. */
enum class QuizStage { PASS, QUESTION, REVEAL, OVER }

/** [index] = place at the table (it gives the colour). */
data class QuizPlayer(val index: Int, val name: String, val score: Int = 0, val streak: Int = 0, val best: Int = 0, val right: Int = 0)

/** [rank] starts at 1; players with the same score share it (1, 1, 3). */
data class QuizRank(val rank: Int, val player: QuizPlayer)

/** How a question ended. */
data class QuizVerdict(val picked: Int?, val right: Boolean, val points: Int)

/**
 * A game, moved forward by returning a new one. [queue] holds the questions not asked yet, [current] the one on
 * screen; a skipped question leaves for good and another takes its place. Pure Kotlin: tested on the JVM.
 */
data class QuizGame(
    val players: List<QuizPlayer>,
    val total: Int,
    val current: QuizQuestion,
    val queue: List<QuizQuestion>,
    /** 0-based turn. */
    val turn: Int = 0,
    val stage: QuizStage = QuizStage.PASS,
    val verdict: QuizVerdict? = null,
    val asked: Set<String> = emptySet(),
    val skipped: Set<String> = emptySet(),
    /** Whether a player is spared questions about themself (needs enough people, or "never me" gives answers away). */
    private val spareSelf: Boolean = false,
) {
    val player: QuizPlayer get() = players[turn % players.size]
    val nextPlayer: QuizPlayer get() = players[(turn + 1) % players.size]
    val isLast: Boolean get() = turn + 1 >= total

    fun show(): QuizGame = if (stage == QuizStage.PASS) copy(stage = QuizStage.QUESTION, asked = asked + current.id) else this

    /** The player picked the choice [index]; null = time is up. */
    fun answer(index: Int?): QuizGame {
        if (stage != QuizStage.QUESTION || (index != null && index !in current.choices.indices)) return this
        val right = index == current.answer
        val me = player
        val streak = if (right) me.streak + 1 else 0
        val points = if (!right) 0 else if (streak % STREAK == 0) 2 else 1
        val after = me.copy(score = me.score + points, streak = streak, best = maxOf(me.best, streak), right = me.right + if (right) 1 else 0)
        return copy(
            players = players.map { if (it.index == me.index) after else it },
            stage = QuizStage.REVEAL,
            verdict = QuizVerdict(index, right, points),
        )
    }

    fun next(): QuizGame {
        if (stage != QuizStage.REVEAL) return this
        return advance()
    }

    /** "Passer cette question": it never comes back. Without any spare question the turn is lost for everyone's sake. */
    fun skip(): QuizGame {
        if (stage != QuizStage.QUESTION) return this
        val out = copy(skipped = skipped + current.id)
        // The questions kept for the next turns are not used up while a spare one is left.
        val spare = queue.drop(total - turn - 1)
        if (spare.isEmpty()) return out.advance()
        val q = pick(spare, player)
        return out.copy(current = q, queue = queue - q, asked = asked + q.id)
    }

    /** Ends the game now, with the scores as they are. */
    fun stop(): QuizGame = copy(stage = QuizStage.OVER, verdict = null)

    private fun advance(): QuizGame {
        if (isLast || queue.isEmpty()) return stop()
        // In the order of the deck, but someone else's quote first when possible.
        val q = pick(queue.take(total - turn - 1), nextPlayer)
        return copy(
            current = q,
            queue = queue - q,
            turn = turn + 1,
            // Alone, there is nobody to pass the phone to.
            stage = if (players.size == 1) QuizStage.QUESTION else QuizStage.PASS,
            verdict = null,
            asked = if (players.size == 1) asked + q.id else asked,
        )
    }

    private fun pick(from: List<QuizQuestion>, player: QuizPlayer): QuizQuestion = choose(from, player.name, spareSelf)

    val ranking: List<QuizRank> get() {
        val sorted = players.sortedWith(compareByDescending<QuizPlayer> { it.score }.thenBy { it.index })
        return sorted.map { p -> QuizRank(1 + players.count { it.score > p.score }, p) }
    }

    /** Last of the ranking, who "pay a round"; empty alone or when everybody has the same score. */
    val losers: List<QuizPlayer> get() {
        val low = players.minOf { it.score }
        return if (players.all { it.score == low }) emptyList() else players.filter { it.score == low }
    }

    companion object {
        /** Every third right answer in a row is worth 2 points. */
        const val STREAK = 3
        const val MAX_PLAYERS = 8
        const val MAX_NAME = 20
        val LENGTHS = listOf(5, 10, 20)

        /** From this many people, "never a question about me" gives nothing away. */
        private const val SPARE_SELF_FROM = 4

        private fun choose(from: List<QuizQuestion>, player: String, spareSelf: Boolean): QuizQuestion =
            (if (spareSelf) from.firstOrNull { q -> q.about == null || !QuizFilter.isSamePerson(player, q.about) } else null) ?: from.first()

        /**
         * Questions really asked: [wanted] rounded up so that everyone plays as many times, or down when only
         * [available] exist. Fewer questions than players: all of them, the last ones do not play.
         */
        fun total(wanted: Int, players: Int, available: Int): Int {
            val n = players.coerceAtLeast(1)
            val fair = (wanted + n - 1) / n * n
            return if (fair <= available) fair else (available / n * n).takeIf { it > 0 } ?: available
        }

        /** Names as shown: blanks become "Joueur 2", twins get a number. */
        fun names(typed: List<String>): List<String> {
            val out = ArrayList<String>()
            typed.forEachIndexed { i, raw ->
                val base = raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).ifEmpty { tr("Joueur {0}", i + 1) }
                var name = base
                var n = 2
                while (out.any { it.equals(name, ignoreCase = true) }) name = "$base ${n++}"
                out.add(name)
            }
            return out
        }

        /** A new game on [deck] ([QuizEngine.deck]), or null without any question or player. */
        fun start(names: List<String>, deck: List<QuizQuestion>, total: Int, people: Int): QuizGame? {
            if (names.isEmpty() || deck.isEmpty()) return null
            val turns = total.coerceIn(1, deck.size)
            val spareSelf = people >= SPARE_SELF_FROM
            val first = choose(deck.take(turns), names[0], spareSelf)
            return QuizGame(
                players = names.mapIndexed { i, name -> QuizPlayer(i, name) },
                total = turns,
                current = first,
                queue = deck - first,
                spareSelf = spareSelf,
            )
        }
    }
}
