package com.powermaxv2.ytdownloader.core.chess

import com.powermaxv2.ytdownloader.core.i18n.Lang

/** A time control: [minutes] each, and [increment] seconds won back at every move. */
data class Pace(val minutes: Int, val increment: Int = 0) {
    /** "3 + 2", as players write it. */
    val label: String get() = "$minutes + $increment"
    val startMs: Long get() = minutes * 60_000L

    companion object {
        /** From bullet to rapid; the first ones are what a blitz evening uses. */
        val all = listOf(Pace(1), Pace(2, 1), Pace(3), Pace(3, 2), Pace(5), Pace(5, 3), Pace(10), Pace(15, 10))
        val default = Pace(5)
        const val MAX_MINUTES = 180
        const val MAX_INCREMENT = 60
    }
}

/** The two halves of the phone: [BOTTOM] is the owner's, [TOP] is drawn upside down for the player in front. */
enum class Side {
    TOP, BOTTOM;

    val other: Side get() = if (this == TOP) BOTTOM else TOP
}

/**
 * The state of a chess clock, without a timer: the time of the player to move is what was [left] when their turn started,
 * minus the time gone [since]. `now` is a monotonic time in ms, given by the caller.
 */
data class ChessClock(
    val pace: Pace,
    val top: Long = pace.startMs,
    val bottom: Long = pace.startMs,
    val topMoves: Int = 0,
    val bottomMoves: Int = 0,
    /** The player to move; null until someone starts the game. */
    val turn: Side? = null,
    /** When the turn began to count; null while paused, over, or not started. */
    val since: Long? = null,
    /** Who plays white: the one whose clock started first. */
    val white: Side? = null,
    /** Who ran out of time. */
    val fallen: Side? = null,
) {
    val started: Boolean get() = turn != null
    val running: Boolean get() = since != null
    val paused: Boolean get() = started && !running && fallen == null

    private fun stored(side: Side) = if (side == Side.TOP) top else bottom
    fun moves(side: Side) = if (side == Side.TOP) topMoves else bottomMoves

    /** What [side] has left at [now], never below 0. */
    fun left(side: Side, now: Long): Long =
        (stored(side) - if (side == turn && since != null) (now - since).coerceAtLeast(0) else 0).coerceAtLeast(0)

    /**
     * [side] presses the clock. Before the game, that starts the other player's time: black presses first, as on a real
     * clock. Afterwards only the player to move can press; they win their increment.
     */
    fun press(side: Side, now: Long): ChessClock {
        if (fallen != null) return this
        if (turn == null) return copy(turn = side.other, white = side.other, since = now)
        if (side != turn || since == null) return this
        val rest = left(side, now)
        if (rest == 0L) return check(now)
        return withLeft(side, rest + pace.increment * 1000L, 1).copy(turn = side.other, since = now)
    }

    fun pause(now: Long): ChessClock {
        val side = turn ?: return this
        if (since == null) return this
        return check(now).let { if (it.fallen != null) it else withLeft(side, left(side, now)).copy(since = null) }
    }

    fun resume(now: Long): ChessClock = if (paused) copy(since = now) else this

    /** Ends the game when the player to move has no time left. */
    fun check(now: Long): ChessClock {
        val side = turn ?: return this
        return if (since != null && left(side, now) == 0L) withLeft(side, 0).copy(since = null, fallen = side) else this
    }

    fun reset(): ChessClock = ChessClock(pace)

    private fun withLeft(side: Side, ms: Long, moved: Int = 0) =
        if (side == Side.TOP) copy(top = ms, topMoves = topMoves + moved) else copy(bottom = ms, bottomMoves = bottomMoves + moved)

    companion object {
        /** Below this, the time turns red and shows its tenths. */
        const val HURRY_MS = 20_000L

        /** "5:00", "1:02:09", and "9.4" in the last twenty seconds. A second counts until it is over, except at 0. */
        fun text(ms: Long): String {
            if (ms < HURRY_MS) return "${ms / 1000}${Lang.decimal}${ms % 1000 / 100}"
            val s = (ms + 999) / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }
    }
}
