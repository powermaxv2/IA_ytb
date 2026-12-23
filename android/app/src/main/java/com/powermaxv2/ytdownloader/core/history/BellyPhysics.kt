package com.powermaxv2.ytdownloader.core.history

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The files floating in Gulp's belly. The belly is an ellipse centred on 0,0: half height 1, half width [aspect];
 * y goes down and the liquid starts at [SURFACE]. Each file falls from the mouth, splashes, then floats at its own
 * depth. Once nothing moves any more the whole thing is [asleep] and costs nothing.
 */
class BellyPhysics(aspect: Float = 1.4f) {
    class Floater(val id: Long, val kind: HistoryKind) {
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var angle = 0f
        var spin = 0f

        /** False while it waits its turn in the throat. */
        var inside = false

        /** 0..1 since it came in, to grow out of the mouth. */
        var age = 0f

        // Same file, same place: the numbers come from the id only.
        // Well mixed (SplitMix64), or files saved one after the other would line up.
        private fun noise(salt: Int): Float {
            var z = id * -7046029254386353131L + salt * -4658895280553007687L
            z = (z xor (z ushr 30)) * -4658895280553007687L
            z = (z xor (z ushr 27)) * -7723592293110705685L
            return ((z xor (z ushr 31)) and 0xFFFFL).toFloat() / 65535f
        }
        internal val depth = noise(1)
        internal val side = noise(2) * 2f - 1f
        internal val tilt = (noise(3) - 0.5f) * 44f

        // Where it was at the last check of [settled].
        internal var markX = 0f
        internal var markY = 0f
        internal var markAngle = 0f
    }

    var floaters: List<Floater> = emptyList()
        private set

    /** Radius of a file, smaller when there are many. */
    var radius = MAX_RADIUS
        private set

    var aspect = aspect
        set(value) {
            if (abs(value - field) < 0.001f) return
            field = value
            wake()
        }

    /** Height of the waves, and where they are. */
    var wave = 0f
        private set
    var wavePhase = 0f
        private set

    /** 0..1 while the mouth swallows a file, 1 at rest. */
    var gulp = 1f
        private set

    var asleep = true
        private set

    private var awakeFor = 0f
    private var untilCheck = CHECK
    private var untilNext = 0f
    private var leftover = 0f

    /** Shows [files] (id, kind), the most recent first: the new ones are swallowed one by one, the others stay. */
    fun sync(files: List<Pair<Long, HistoryKind>>) {
        val wanted = files.take(MAX_FILES)
        if (wanted.map { it.first } == floaters.map { it.id }) return
        val known = floaters.associateBy { it.id }
        floaters = wanted.map { (id, kind) -> known[id] ?: Floater(id, kind) }
        val n = max(1, floaters.size)
        radius = min(MAX_RADIUS, sqrt(0.5f * aspect / n) * 0.75f)
        wake()
    }

    fun wake() {
        asleep = floaters.isEmpty() && wave < 0.004f
        awakeFor = 0f
        untilCheck = CHECK
    }

    /** A finger pokes the belly at [px], [py]: the files around are pushed away. */
    fun poke(px: Float, py: Float) {
        for (f in floaters) {
            if (!f.inside) continue
            val dx = f.x - px
            val dy = f.y - py
            val d = max(0.08f, sqrt(dx * dx + dy * dy))
            val push = 2.6f * exp(-d * 1.6f)
            f.vx += dx / d * push
            f.vy += dy / d * push - 0.5f * push
            f.spin += (if (dx >= 0) 1f else -1f) * push * 160f
        }
        wave = max(wave, 0.07f)
        wake()
        asleep = false
    }

    /** Moves everything by [seconds], in fixed steps (the result does not depend on the frame rate). */
    fun advance(seconds: Float) {
        if (asleep) return
        leftover += seconds.coerceIn(0f, 0.1f)
        while (leftover >= STEP && !asleep) {
            step()
            leftover -= STEP
        }
    }

    /** Straight to the resting state, without the show (animations turned off, still pictures). */
    fun settle() {
        wake()
        var steps = 0
        while (!asleep && steps++ < (MAX_AWAKE / STEP).toInt() + 1) step()
    }

    /** Depth where [f] floats. */
    private fun restY(f: Floater): Float = SURFACE + radius * 0.2f + f.depth * (0.92f - radius - SURFACE)

    private fun step() {
        awakeFor += STEP
        gulp = min(1f, gulp + STEP / 0.6f)
        // Next file in line, the oldest first.
        untilNext -= STEP
        if (untilNext <= 0f) {
            floaters.lastOrNull { !it.inside }?.let { f ->
                f.inside = true
                f.x = f.side * 0.12f
                f.y = -1f + radius
                f.vx = f.side * 0.9f
                f.vy = 0.8f
                f.angle = f.tilt
                f.spin = f.side * 240f
                untilNext = 0.16f
                if (gulp >= 0.55f) gulp = 0f
            }
        }
        // After a few seconds everything slows down, so that files squeezed together stop creeping.
        val tired = ((awakeFor - 4f) * 40f).coerceAtLeast(0f)
        for (f in floaters) {
            if (!f.inside) continue
            f.age = min(1f, f.age + STEP / 0.22f)
            if (f.y - f.vy * STEP <= SURFACE && f.y > SURFACE && f.vy > 0.4f) wave = min(0.09f, wave + f.vy * 0.018f)
            // Part of the file in the liquid: there it is pulled to its own depth and slowed down; above, it falls.
            val wet = ((f.y - SURFACE) / radius * 0.5f + 0.5f).coerceIn(0f, 1f)
            f.vy += ((restY(f) - f.y) * 7f * wet + 5.5f * (1f - wet)) * STEP
            f.vx += (f.side * (aspect - radius) * 0.75f - f.x) * 1.8f * wet * STEP
            val drag = exp(-(3.4f * wet + tired) * STEP)
            f.vx *= drag
            f.vy *= drag
            f.spin = (f.spin + (f.tilt - f.angle) * 14f * STEP) * exp(-3f * STEP)
            f.x += f.vx * STEP
            f.y += f.vy * STEP
            f.angle += f.spin * STEP
        }
        collide()
        for (f in floaters) {
            if (f.inside) keepInside(f)
        }
        wave *= exp(-1.1f * STEP)
        wavePhase += 5f * STEP
        untilCheck -= STEP
        val calm = untilCheck <= 0f && settled()
        if (calm || awakeFor > MAX_AWAKE) {
            wave = 0f
            gulp = 1f
            leftover = 0f
            floaters.forEach { it.vx = 0f; it.vy = 0f; it.spin = 0f }
            asleep = true
        }
    }

    /**
     * True when no file went anywhere since the last check. Places are compared, not speeds: files leaning on each
     * other keep a little speed that takes them nowhere.
     */
    private fun settled(): Boolean {
        untilCheck = CHECK
        var calm = wave < 0.004f && gulp >= 1f
        for (f in floaters) {
            if (!f.inside || f.age < 1f || abs(f.x - f.markX) > 0.01f || abs(f.y - f.markY) > 0.01f || abs(f.angle - f.markAngle) > 1.5f) calm = false
            f.markX = f.x
            f.markY = f.y
            f.markAngle = f.angle
        }
        return calm
    }

    private fun collide() {
        val gap = radius * 1.9f
        for (i in floaters.indices) {
            val a = floaters[i]
            if (!a.inside) continue
            for (j in i + 1 until floaters.size) {
                val b = floaters[j]
                if (!b.inside) continue
                val dx = b.x - a.x
                val dy = b.y - a.y
                val d2 = dx * dx + dy * dy
                if (d2 >= gap * gap) continue
                val d = max(0.001f, sqrt(d2))
                val nx = if (d2 < 1e-6f) 1f else dx / d
                val ny = if (d2 < 1e-6f) 0f else dy / d
                val push = (gap - d) * 0.25f
                a.x -= nx * push
                a.y -= ny * push
                b.x += nx * push
                b.y += ny * push
                val closing = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny
                if (closing < 0) {
                    val impulse = closing * 0.6f
                    a.vx += nx * impulse
                    a.vy += ny * impulse
                    b.vx -= nx * impulse
                    b.vy -= ny * impulse
                }
            }
        }
    }

    /** Back inside the wall of the ellipse shrunk by a file's radius, bouncing a little. */
    private fun keepInside(f: Floater) {
        val w = max(0.1f, aspect - radius)
        val h = 1f - radius
        val k = sqrt((f.x / w) * (f.x / w) + (f.y / h) * (f.y / h))
        if (k <= 1f) return
        f.x /= k
        f.y /= k
        var nx = f.x / (w * w)
        var ny = f.y / (h * h)
        val n = max(1e-4f, sqrt(nx * nx + ny * ny))
        nx /= n
        ny /= n
        val out = f.vx * nx + f.vy * ny
        if (out > 0) {
            f.vx -= nx * out * 1.35f
            f.vy -= ny * out * 1.35f
        }
    }

    /** Height of the liquid's skin at [x]. */
    fun surfaceAt(x: Float): Float = SURFACE + if (wave == 0f) 0f else wave * sin(x * 4.2f + wavePhase)

    companion object {
        /** Files drawn in the belly; the list below has them all. */
        const val MAX_FILES = 14

        /** Level of the liquid. */
        const val SURFACE = -0.38f
        private const val MAX_RADIUS = 0.3f
        private const val STEP = 1f / 120f

        /** Seconds between two checks of [settled]. */
        private const val CHECK = 0.3f

        /** Whatever happens, the belly sleeps after this many seconds. */
        const val MAX_AWAKE = 12f
    }
}
