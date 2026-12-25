package com.powermaxv2.ytdownloader.core.darts

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/** One dart: [sector] 1..20, 25 for the bull, 0 for a miss; [times] 1, 2 or 3 (a double 25 is the centre). */
data class Dart(val sector: Int, val times: Int = 1) {
    val points: Int get() = sector * times
    val isDouble: Boolean get() = times == 2 && sector > 0

    /** "T20", "D16", "5", "50", "0", as on the scoreboards. */
    val label: String
        get() = when {
            sector == 25 -> "$points"
            times == 3 -> "T$sector"
            times == 2 -> "D$sector"
            else -> "$sector"
        }

    companion object {
        val MISS = Dart(0)
        val BULL = Dart(25, 2)
    }
}

/** The board: the order of the numbers, and its rings (shares of the radius), wider than the real ones to be touched. */
object DartBoard {
    val order = listOf(20, 1, 18, 4, 13, 6, 10, 15, 2, 17, 3, 19, 7, 16, 8, 11, 14, 9, 12, 5)
    const val BULL = 0.10f
    const val OUTER_BULL = 0.21f
    const val TRIPLE_IN = 0.50f
    const val TRIPLE_OUT = 0.64f
    const val DOUBLE_IN = 0.86f

    /** The dart landed at ([x], [y]) from the centre, 1 being the edge of the doubles; y goes down. */
    fun at(x: Float, y: Float): Dart {
        val r = hypot(x, y)
        if (r > 1f) return Dart.MISS
        if (r <= BULL) return Dart.BULL
        if (r <= OUTER_BULL) return Dart(25)
        // 20 is on top; each number takes 18°, clockwise.
        val turn = (atan2(x, -y) / (2 * PI) + 1) % 1
        val sector = order[floor(turn * 20 + 0.5).toInt() % 20]
        return Dart(sector, if (r in TRIPLE_IN..TRIPLE_OUT) 3 else if (r >= DOUBLE_IN) 2 else 1)
    }
}

data class DartsRules(val start: Int = 501, val doubleOut: Boolean = true) {
    companion object {
        val starts = listOf(301, 501, 701)
    }
}

/** Where a game stands, worked out from its darts. */
data class DartsScore(
    val left: List<Int>,
    /** Points per three darts of each player. */
    val averages: List<Double>,
    val player: Int,
    /** The darts of the current turn, before the player's third one. */
    val turn: List<Dart>,
    /** The turn that has just ended, and whether it was a bust. */
    val last: List<Dart> = emptyList(),
    val lastPlayer: Int? = null,
    val bust: Boolean = false,
    val winner: Int? = null,
)

/** A game of 301, 501 or 701: only the darts are kept, so taking one back is dropping the last. */
data class DartsGame(val players: List<String>, val rules: DartsRules = DartsRules(), val darts: List<Dart> = emptyList()) {
    val score: DartsScore by lazy { play() }

    fun throwDart(dart: Dart): DartsGame = if (score.winner != null) this else copy(darts = darts + dart)
    fun undo(): DartsGame = copy(darts = darts.dropLast(1))

    private fun play(): DartsScore {
        val left = MutableList(players.size) { rules.start }
        val thrown = IntArray(players.size)
        var player = 0
        var turn = emptyList<Dart>()
        var last = emptyList<Dart>()
        var lastPlayer: Int? = null
        var bust = false
        var winner: Int? = null
        for (dart in darts) {
            turn = turn + dart
            thrown[player]++
            val before = left[player]
            val rest = before - turn.sumOf { it.points }
            val won = rest == 0 && (dart.isDouble || !rules.doubleOut)
            // Too many points, or no way left to end on a double: the turn does not count.
            val over = !won && (rest <= 0 || rest == 1 && rules.doubleOut)
            if (won || over || turn.size == 3) {
                if (!over) left[player] = rest
                last = turn
                lastPlayer = player
                bust = over
                turn = emptyList()
                if (won) {
                    winner = player
                    break
                }
                player = (player + 1) % players.size
            }
        }
        if (winner == null && turn.isNotEmpty()) left[player] -= turn.sumOf { it.points }
        val averages = players.indices.map { i -> if (thrown[i] == 0) 0.0 else (rules.start - left[i]) * 3.0 / thrown[i] }
        return DartsScore(left, averages, winner ?: player, turn, last, lastPlayer, bust, winner)
    }

    /** One line kept in the preferences: names, rules, darts. */
    fun encode(): String = listOf(
        players.joinToString("\t") { it.replace(Regex("[\\t\\n]"), " ") },
        "${rules.start} ${rules.doubleOut}",
        darts.joinToString(" ") { "${it.sector}x${it.times}" },
    ).joinToString("\n")

    companion object {
        const val MAX_PLAYERS = 6

        fun decode(text: String?): DartsGame? = runCatching {
            val (names, rules, darts) = text!!.split("\n")
            val (start, doubleOut) = rules.split(" ")
            DartsGame(
                names.split("\t").also { require(it.size in 1..MAX_PLAYERS) },
                DartsRules(start.toInt().also { require(it in DartsRules.starts) }, doubleOut.toBooleanStrict()),
                darts.split(" ").filter { it.isNotEmpty() }.map { d -> d.split("x").let { (s, t) -> Dart(s.toInt(), t.toInt()) } },
            )
        }.getOrNull()
    }
}

/** The way to finish: the darts to aim at, as few as possible. */
object Checkout {
    /** The doubles players like to end on, halving nicely when missed. */
    private val doubles = listOf(20, 16, 18, 12, 10, 8, 14, 6, 4, 2, 19, 17, 15, 13, 11, 9, 7, 5, 3, 1).map { Dart(it, 2) } + Dart.BULL
    private val singles = (20 downTo 1).map { Dart(it) } + Dart(25)
    private val triples = (20 downTo 1).map { Dart(it, 3) }

    /** Null when [left] can't be finished with [darts] darts. */
    fun of(left: Int, darts: Int, doubleOut: Boolean): List<Dart>? {
        if (left < 1) return null
        val last = if (doubleOut) doubles else singles + triples + doubles
        last.firstOrNull { it.points == left }?.let { return listOf(it) }
        if (darts < 2) return null
        val first = singles + triples + Dart.BULL + doubles
        for (end in last) first.firstOrNull { it.points + end.points == left }?.let { return listOf(it, end) }
        if (darts < 3) return null
        for (one in triples + Dart.BULL + singles + doubles) {
            for (end in last) first.firstOrNull { one.points + it.points + end.points == left }?.let { return listOf(one, it, end) }
        }
        return null
    }
}
