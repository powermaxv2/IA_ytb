package com.powermaxv2.ytdownloader.core.scores

import kotlin.random.Random

/** Points of a game around a table: [entries] are the points added, in order, as (player, points). */
data class ScoreSheet(val players: List<String>, val entries: List<Pair<Int, Int>> = emptyList()) {
    val totals: List<Int> = MutableList(players.size) { 0 }.also { sums -> entries.forEach { (player, points) -> sums[player] += points } }

    /** The players ahead: none while everybody is level. */
    val leaders: Set<Int>
        get() {
            val best = totals.maxOrNull() ?: return emptySet()
            return totals.indices.filterTo(mutableSetOf()) { totals[it] == best }.takeIf { it.size < players.size }.orEmpty()
        }

    fun add(player: Int, points: Int): ScoreSheet = copy(entries = entries + (player to points))
    fun undo(): ScoreSheet = copy(entries = entries.dropLast(1))
    fun cleared(): ScoreSheet = copy(entries = emptyList())
    fun rename(player: Int, name: String): ScoreSheet = copy(players = players.mapIndexed { i, old -> if (i == player) name else old })
    fun join(name: String): ScoreSheet = if (players.size < MAX_PLAYERS) copy(players = players + name) else this

    /** Without the last player and their points. */
    fun leave(): ScoreSheet =
        if (players.size <= MIN_PLAYERS) this else ScoreSheet(players.dropLast(1), entries.filter { it.first != players.lastIndex })

    fun encode(): String = players.joinToString("\t") { it.replace(Regex("[\\t\\n]"), " ") } + "\n" + entries.joinToString(" ") { "${it.first}:${it.second}" }

    companion object {
        const val MIN_PLAYERS = 2
        const val MAX_PLAYERS = 8
        const val MAX_NAME = 14

        fun decode(text: String?): ScoreSheet? = runCatching {
            val (names, entries) = text!!.split("\n")
            val players = names.split("\t").also { require(it.size in MIN_PLAYERS..MAX_PLAYERS) }
            ScoreSheet(players, entries.split(" ").filter { it.isNotEmpty() }.map { e -> e.split(":").let { (p, n) -> p.toInt().also { require(it in players.indices) } to n.toInt() } })
        }.getOrNull()
    }
}

object Dice {
    const val MAX = 6
    fun roll(count: Int, random: Random = Random.Default): List<Int> = List(count) { random.nextInt(1, 7) }
}
