package com.powermaxv2.ytdownloader.core.rewind

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.powermaxv2.ytdownloader.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws the scenes of a Rewind. [draw] depends on nothing but its arguments, so the story played on the screen and
 * the video made from it are the same pictures. Everything is laid out on a 1080 × 1920 page, scaled to fit.
 * One painter per thread: its paints, paths and text cache are reused from a frame to the next.
 */
class RewindPainter(private val display: Typeface, private val poster: Typeface, private val body: Typeface) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val path = Path()
    private val rect = RectF()

    /** Whether this phone has a picture for [emoji]. */
    fun canShow(emoji: String): Boolean = ink.apply { typeface = body }.hasGlyph(emoji)

    /** [scene] at [t] (0..1 of its duration) on the whole [w] × [h] of [canvas]. */
    fun draw(canvas: Canvas, scene: RewindScene, t: Float, w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val time = t.coerceIn(0f, 1f) * scene.durationMs / 1_000f
        val left = scene.durationMs / 1_000f - time
        val outer = canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        val scale = min(w / W, h / H)
        canvas.translate((w - W * scale) / 2, (h - H * scale) / 2)
        canvas.scale(scale, scale)
        // The new colour pours over the one before from the bottom of the page.
        val open = easeOut(time / 0.55f)
        val sideX = (w / scale - W) / 2
        val sideY = (h / scale - H) / 2
        rect.set(-sideX - 1, -sideY - 1, W + sideX + 1, H + sideY + 1)
        fill.color = if (open >= 1f) scene.kind.background else scene.from
        canvas.drawRect(rect, fill)
        if (open < 1f) {
            path.reset()
            path.addCircle(W / 2, H + 120f, open * (REACH + sideX + sideY), Path.Direction.CW)
            fill.color = scene.kind.background
            canvas.drawPath(path, fill)
            canvas.clipPath(path)
        }
        if (!scene.last && left < EXIT) canvas.translate(0f, -(H + sideY) * ((EXIT - left) / EXIT).pow(3))
        when (val d = scene.data) {
            is SceneData.Opening -> opening(canvas, d, time)
            is SceneData.Total -> total(canvas, d, time)
            is SceneData.Podium -> podium(canvas, d, time)
            is SceneData.Fast -> fast(canvas, d, time)
            is SceneData.Hour -> hour(canvas, d, time)
            is SceneData.Record -> record(canvas, d, time)
            is SceneData.Refrain -> refrain(canvas, d, time)
            is SceneData.Emoji -> emoji(canvas, d, time)
            SceneData.Final -> final(canvas, time)
        }
        canvas.restoreToCount(outer)
    }

    // MARK: - Scenes

    private fun opening(c: Canvas, d: SceneData.Opening, s: Float) {
        rays(c, W / 2, 1560f, 0x22FFFFFF, s * 7f)
        ball(c, 860f, 1400f, 250f, ORANGE, s, 0.25f)
        ball(c, 250f, 1530f, 170f, YELLOW, s, 0.4f)
        bubble(c, 560f, 1500f, 520f, 280f, CREAM, spring(s - 0.55f, 0.45f), -5f + 1.5f * sin(s * 2.4f), tailLeft = true)
        for (i in 0..2) {
            val up = spring(s - 1f - i * 0.12f, 0.35f)
            // The three dots of someone typing.
            val hop = max(0f, sin(s * 6f - i * 0.8f)) * 34f
            dot(c, 460f + i * 100f, 1510f - hop, 34f * up, INK)
        }
        val y = text(c, "Le Rewind de", MARGIN, 300f, 72f, display, CREAM, WIDE, 1, s, 0.3f)
        val next = text(c, d.group.replace("« ", "«\u00A0").replace(" »", "\u00A0»"), MARGIN, y + 24f, 190f, display, WHITE, WIDE, 3, s, 0.42f, smallest = 104f)
        val pill = pill(c, d.period, MARGIN, next + 50f, 58f, INK, YELLOW, s, 0.85f)
        text(c, d.line, MARGIN, pill + 46f, 52f, body, CREAM, WIDE, 2, s, 1.05f)
        signature(c, s, CREAM)
    }

    private fun total(c: Canvas, d: SceneData.Total, s: Float) {
        // Messages fall and pile up.
        for (i in PILE.indices step 4) {
            val n = i / 4
            val fall = bounce((s - 0.25f - n * 0.09f) / 0.95f)
            if (fall <= 0f) continue
            val size = PILE[i + 2]
            val y = PILE[i + 1] - 95f - (1f - fall) * 1_900f
            bubble(c, PILE[i], y, size, size * 0.56f, PILE_COLORS[n % PILE_COLORS.size], 1f, PILE[i + 3] * fall, n % 2 == 0)
        }
        // They rest on a floor, so that the signature stays readable.
        fill.color = SceneKind.TOTAL.background
        c.drawRect(-W, FLOOR, 2 * W, 2 * H, fill)
        fill.color = INK
        c.drawRect(0f, FLOOR, W * easeOut((s - 0.2f) / 0.5f), FLOOR + 12f, fill)
        val y = text(c, "Vous avez envoyé", MARGIN, 230f, 72f, display, INK, WIDE, 1, s, 0.25f)
        val shown = (d.count * easeOut((s - 0.35f) / 1.7f)).roundToInt()
        val size = fit(number(d.count), poster, 330f, WIDE)
        val land = spring(s - 0.3f, 0.5f)
        val baseline = y + 40f + size * 0.86f
        c.save()
        // A bump when the count is reached.
        val bump = 1f + 0.07f * bell((s - 2f) / 0.35f)
        c.scale(land * bump, land * bump, MARGIN, baseline)
        put(c, number(shown), MARGIN, baseline, size, poster, WHITE)
        c.restore()
        var next = text(c, if (d.count > 1) "messages" else "message", MARGIN, baseline + 30f, 120f, display, INK, WIDE, 1, s, 0.6f)
        next = text(c, d.perDay, MARGIN, next + 40f, 60f, display, INK, WIDE, 2, s, 1.9f)
        text(c, d.line, MARGIN, next + 18f, 52f, body, INK, WIDE, 3, s, 2.15f)
        signature(c, s, INK)
    }

    private fun podium(c: Canvas, d: SceneData.Podium, s: Float) {
        disc(c, W / 2, 1_900f, 1_050f * spring(s - 0.1f, 0.8f), 0xFFFFE1C4.toInt())
        val y = text(c, d.title, MARGIN, 210f, 108f, display, INK, WIDE, 2, s, 0.25f, smallest = 84f)
        text(c, d.line, MARGIN, y + 24f, 50f, body, INK, WIDE, 3, s, 2.3f)
        val order = if (d.ranks.size >= 3) THREE else TWO
        val width = if (d.ranks.size >= 3) 290f else 370f
        val gap = 20f
        val start = (W - order.size * width - (order.size - 1) * gap) / 2
        val ground = 1_700f
        // The third one first, the winner last.
        order.forEachIndexed { column, place ->
            val rank = d.ranks[place]
            val delay = 0.55f + (d.ranks.size - 1 - place) * 0.4f
            val up = spring(s - delay, 0.55f)
            val height = (250f + 400f * ((rank.share - 0.35f) / 0.65f).coerceIn(0f, 1f) - place * 40f).coerceAtLeast(200f) * up
            val x = start + column * (width + gap)
            val color = color(rank.color)
            rect.set(x, ground - height, x + width, ground + 40f)
            fill.color = color
            c.save()
            c.clipRect(x, 0f, x + width, ground)
            c.drawRoundRect(rect, 44f, 44f, fill)
            put(c, "${place + 1}", x + width / 2, ground - height + 170f, 150f, poster, on(color), center = true, alpha = 0.9f)
            c.restore()
            val drop = bounce((s - delay - 0.25f) / 0.6f)
            if (drop > 0f) {
                val cy = ground - height - 230f - (1f - drop) * 1_300f
                avatar(c, x + width / 2, cy, 84f, rank, if (place == 0) sin(s * 5f) * 5f else 0f)
                if (place == 0) crown(c, x + width / 2, cy - 82f - 20f * (1f - spring(s - delay - 0.85f, 0.35f)), 116f * easeOut((s - delay - 0.8f) / 0.2f))
            }
            val name = easeOut((s - delay - 0.35f) / 0.35f)
            val nameSize = fit(rank.name, display, 52f, width, 34f)
            put(c, rank.name, x + width / 2, ground - height - 84f, nameSize, display, INK, center = true, alpha = name, maxW = width)
            put(c, rank.value, x + width / 2, ground - height - 28f, 44f, body, INK, center = true, alpha = name)
        }
        fill.color = INK
        rect.set(0f, ground, W * easeOut((s - 0.3f) / 0.5f), ground + 12f)
        c.drawRect(rect, fill)
        confetti(c, s - 0.55f - (d.ranks.size - 1) * 0.4f - 0.55f, W / 2, 900f, 46)
        signature(c, s, INK)
    }

    private fun fast(c: Canvas, d: SceneData.Fast, s: Float) {
        // Speed lines rush by, all the way.
        for (i in 0 until 16) {
            val length = 220f + 420f * hash(i)
            val y = 120f + i * 112f
            val x = W + 200f - ((s * (1_500f + 900f * hash(i + 40)) + hash(i + 80) * 2_400f) % 2_600f)
            fill.color = if (i % 3 == 0) 0x66FF8A1F else 0x55FFFFFF
            rect.set(x, y, x + length, y + 14f + 12f * hash(i + 9))
            c.drawRoundRect(rect, 12f, 12f, fill)
        }
        val y = text(c, "Plus vite que son ombre", MARGIN, 230f, 104f, display, INK, WIDE, 2, s, 0.2f)
        val strike = spring(s - 0.45f, 0.38f)
        c.save()
        c.translate(800f + (1f - strike) * 700f, 730f - (1f - strike) * 900f)
        c.rotate(12f + 4f * sin(s * 9f) * exp(-s * 0.7f))
        bolt(c, 330f)
        c.restore()
        val chip = d.winner
        avatar(c, MARGIN + 110f, y + 260f, 110f * spring(s - 0.6f, 0.45f), chip, 0f)
        val name = text(c, chip.name, MARGIN, max(y + 420f, 850f), 150f, display, INK, WIDE, 2, s, 0.7f, smallest = 90f)
        val time = pill(c, chip.value, MARGIN, name + 34f, 104f, INK, YELLOW, s, 0.95f)
        val next = text(c, "pour répondre, en moyenne. Le téléphone est greffé à la main ?", MARGIN, time + 34f, 52f, body, INK, WIDE, 3, s, 1.2f)
        d.others.forEachIndexed { i, r ->
            val slide = spring(s - 1.7f - i * 0.18f, 0.62f)
            val top = max(next + 60f, 1_400f) + i * 170f
            c.save()
            c.translate((1f - slide) * W, 0f)
            rect.set(MARGIN, top, W - MARGIN, top + 146f)
            fill.color = WHITE
            c.drawRoundRect(rect, 48f, 48f, fill)
            avatar(c, MARGIN + 84f, top + 73f, 50f, r, 0f)
            val timeWidth = measure(r.value, display, 52f)
            put(c, r.name, MARGIN + 160f, top + 92f, 52f, display, INK, maxW = WIDE - 230f - timeWidth)
            put(c, r.value, W - MARGIN - 40f - timeWidth, top + 92f, 52f, display, RED)
            c.restore()
        }
        signature(c, s, INK)
    }

    private fun hour(c: Canvas, d: SceneData.Hour, s: Float) {
        for (i in 0 until 46) {
            val twinkle = 0.35f + 0.65f * abs(sin(s * (1f + hash(i)) + i))
            dot(c, W * hash(i + 3), H * hash(i + 60), (2.5f + 5f * hash(i + 7)) * twinkle, 0xAAFFF4EA.toInt())
        }
        // The moon.
        val rise = spring(s - 0.2f, 0.6f)
        disc(c, 880f, 330f + (1f - rise) * 700f, 105f, YELLOW)
        disc(c, 835f, 300f + (1f - rise) * 700f, 92f, SceneKind.HOUR.background)
        text(c, "L'heure\nde folie", MARGIN, 210f, 128f, display, CREAM, 700f, 2, s, 0.25f)
        val cx = W / 2
        val cy = 940f
        val top = max(1, d.hours.max())
        for (h in 0 until 24) {
            val up = spring(s - 0.5f - h * 0.035f, 0.5f)
            val size = 24f + 190f * d.hours[h] / top
            val peak = h == d.peak
            c.save()
            c.rotate(h * 15f, cx, cy)
            fill.color = if (peak) ORANGE else 0xFF8468F5.toInt()
            val beat = if (peak) 1f + 0.05f * sin(s * 7f) else 1f
            rect.set(cx - 17f, cy - 200f - size * up * beat, cx + 17f, cy - 200f)
            if (up > 0f) c.drawRoundRect(rect, 17f, 17f, fill)
            c.restore()
        }
        // Midnight, 6, 12 and 18 h inside the ring.
        for (h in 0 until 24 step 6) {
            val a = (h * 15f - 90f) * RAD
            put(c, "$h", cx + 158f * cos(a), cy + 158f * sin(a) + 13f, 36f, body, 0xFFB9A8FF.toInt(), center = true, alpha = easeOut((s - 0.8f) / 0.4f))
        }
        val count = (d.peak * easeOut((s - 0.5f) / 1.1f)).roundToInt()
        put(c, "$count h", cx, cy + 34f, 94f, poster, WHITE, center = true, alpha = easeOut((s - 0.4f) / 0.2f))
        val y = text(c, d.line, MARGIN, 1_385f, 54f, body, CREAM, WIDE, 2, s, 1.7f)
        if (d.owl != null && d.owlLine != null) {
            val slide = spring(s - 2.1f, 0.6f)
            val t = max(y + 30f, 1_510f)
            c.save()
            c.translate(0f, (1f - slide) * 700f)
            rect.set(MARGIN, t, W - MARGIN, t + 210f)
            fill.color = 0xFF3D2580.toInt()
            c.drawRoundRect(rect, 56f, 56f, fill)
            put(c, "🦉", MARGIN + 40f, t + 142f, 110f, body, WHITE)
            put(c, d.owl, MARGIN + 200f, t + 92f, 62f, display, YELLOW, maxW = WIDE - 240f)
            put(c, d.owlLine, MARGIN + 200f, t + 156f, fit(d.owlLine, body, 42f, WIDE - 240f), body, CREAM)
            c.restore()
        }
        signature(c, s, CREAM)
    }

    private fun record(c: Canvas, d: SceneData.Record, s: Float) {
        rays(c, W / 2, 860f, 0x1AFFFFFF, s * 9f)
        text(c, "Le jour record", MARGIN, 210f, 112f, display, WHITE, WIDE, 2, s, 0.2f)
        val swing = 9f * exp(-1.4f * max(0f, s - 0.4f)) * cos((s - 0.4f) * 7f) - 2f
        val fall = bounce((s - 0.2f) / 0.8f)
        c.save()
        c.translate(0f, -(1f - fall) * 1_500f)
        c.rotate(swing, W / 2, 520f)
        page(c, 1f)
        put(c, d.month, W / 2, 650f, fit(d.month, display, 66f, 540f), display, WHITE, center = true)
        put(c, "${d.day}", W / 2, 1_010f, 330f, poster, INK, center = true)
        put(c, d.weekday, W / 2, 1_100f, 66f, display, RED, center = true)
        c.restore()
        // The pages of the days before fly off.
        for (i in 0..3) {
            val p = (s - 0.95f - i * 0.14f) / 0.75f
            if (p >= 1f || fall <= 0f || s < 0.2f) continue
            val q = p.coerceAtLeast(0f)
            c.save()
            c.translate(-(1_300f + i * 100f) * q * q, -(1f - fall) * 1_500f - 500f * q)
            c.rotate(swing - 80f * q, W / 2, 520f)
            page(c, 1f)
            put(c, "${1 + (d.day + 5 * (4 - i)) % 28}", W / 2, 1_010f, 330f, poster, INK, center = true)
            c.restore()
        }
        val shown = (d.count * easeOut((s - 1.5f) / 1.1f)).roundToInt()
        val pop = spring(s - 1.45f, 0.45f)
        val label = number(d.count)
        val size = fit(label, poster, 190f, 620f)
        c.save()
        c.scale(pop, pop, MARGIN, 1_400f)
        put(c, number(shown), MARGIN, 1_420f, size, poster, YELLOW)
        put(c, "messages", MARGIN + measure(label, poster, size) + 30f, 1_420f, 64f, display, WHITE)
        c.restore()
        text(c, d.line, MARGIN, 1_470f, 58f, body, WHITE, WIDE, 3, s, 2f)
        confetti(c, s - 1.75f, W / 2, 860f, 40)
        signature(c, s, WHITE)
    }

    private fun refrain(c: Canvas, d: SceneData.Refrain, s: Float) {
        // The words again and again behind, one row to the left, the next to the right.
        c.save()
        c.rotate(-8f, W / 2, H / 2)
        val word = d.text.take(24) + "   "
        val step = max(60f, measure(word, display, 150f))
        for (row in 0 until 13) {
            val shift = (s * 90f + row * 170f) % step
            var x = -300f - if (row % 2 == 0) shift else step - shift
            while (x < W + 300f) {
                put(c, word, x, -40f + row * 175f, 150f, display, 0xFFFF7BA1.toInt())
                x += step
            }
        }
        c.restore()
        val y = text(c, "Le refrain", MARGIN, 210f, 128f, display, INK, WIDE, 1, s, 0.2f)
        text(c, "Personne ne l'a dit autant que vous.", MARGIN, y + 14f, 54f, body, INK, WIDE, 2, s, 0.4f)
        val pop = spring(s - 0.6f, 0.42f)
        val tilt = -4f + 1.2f * sin(s * 2f)
        bubble(c, W / 2, 930f, 900f, 560f, WHITE, pop, tilt, tailLeft = true)
        c.save()
        c.scale(pop, pop, W / 2, 930f)
        c.rotate(tilt, W / 2, 930f)
        block(c, d.text, W / 2, 930f, 170f, 780f, 420f, INK)
        c.restore()
        // The stamp comes down hard.
        val hit = easeIn((s - 1.45f) / 0.22f)
        if (hit > 0f) {
            val ring = (s - 1.67f) / 0.5f
            if (ring in 0f..1f) {
                line.color = INK
                line.alpha = (255 * (1f - ring)).toInt()
                line.strokeWidth = 16f * (1f - ring)
                c.drawCircle(790f, 1_330f, 210f + 260f * easeOut(ring), line)
            }
            c.save()
            val k = (2.6f - 1.6f * hit) * (1f + 0.08f * bell((s - 1.67f) / 0.3f))
            c.scale(k, k, 790f, 1_330f)
            c.rotate(10f, 790f, 1_330f)
            dot(c, 790f, 1_330f, 210f, YELLOW)
            line.color = INK
            line.strokeWidth = 8f
            c.drawCircle(790f, 1_330f, 184f, line)
            val times = "×" + number(d.count)
            put(c, times, 790f, 1_365f, fit(times, poster, 128f, 310f), poster, INK, center = true)
            c.restore()
        }
        signature(c, s, INK)
    }

    private fun emoji(c: Canvas, d: SceneData.Emoji, s: Float) {
        // A slow rain of small ones.
        for (i in 0 until 14) {
            val size = 70f + 60f * hash(i)
            val y = ((hash(i + 20) * 2_300f + s * (190f + 170f * hash(i + 5))) % 2_300f) - 160f
            val x = 60f + 960f * ((i * 0.618f) % 1f)
            c.save()
            c.rotate(20f * sin(s * 1.5f + i), x, y)
            put(c, d.emoji, x, y, size, body, WHITE, center = true, alpha = 0.6f * easeOut((s - 0.3f) / 0.6f))
            c.restore()
        }
        text(c, "L'emoji fétiche", MARGIN, 210f, 118f, display, WHITE, WIDE, 2, s, 0.2f)
        // Three hops, squashed as it lands.
        val start = s - 0.4f
        val hop = abs(sin(start * PI.toFloat() * 1.25f)) * 330f * exp(-0.75f * max(0f, start))
        val enter = bounce(start / 0.6f)
        val flat = (1f - hop / 90f).coerceIn(0f, 1f) * exp(-0.9f * max(0f, start)) * 0.22f
        val ground = 1_240f
        val grow = spring(start, 0.6f).coerceAtLeast(0f)
        fill.color = 0x33000000
        rect.set(W / 2 - 230f + hop * 0.25f, ground - 10f, W / 2 + 230f - hop * 0.25f, ground + 44f)
        if (enter > 0f) c.drawOval(rect, fill)
        c.save()
        c.translate(0f, -hop)
        c.scale(grow * (1f + flat), grow * (1f - flat), W / 2, ground)
        put(c, d.emoji, W / 2, ground - 70f, 470f, body, WHITE, center = true)
        c.restore()
        val shown = (d.count * easeOut((s - 0.9f) / 1.2f)).roundToInt()
        val pop = spring(s - 0.85f, 0.5f)
        c.save()
        c.scale(pop, pop, W / 2, 1_440f)
        put(c, "${number(shown)} fois", W / 2, 1_470f, fit("${number(d.count)} fois", poster, 160f, WIDE), poster, YELLOW, center = true)
        c.restore()
        if (d.others.isNotEmpty()) {
            val gap = 170f
            val from = W / 2 - gap * (d.others.size - 1) / 2
            put(c, "Juste derrière", W / 2, 1_575f, 48f, body, WHITE, center = true, alpha = easeOut((s - 1.8f) / 0.4f))
            d.others.forEachIndexed { i, e ->
                val up = spring(s - 1.9f - i * 0.1f, 0.4f)
                c.save()
                c.scale(up, up, from + i * gap, 1_670f)
                put(c, e, from + i * gap, 1_710f, 110f, body, WHITE, center = true)
                c.restore()
            }
        }
        signature(c, s, WHITE)
    }

    private fun final(c: Canvas, s: Float) {
        rays(c, W / 2, 700f, 0x1FFFFFFF, s * 8f)
        // Rings go out each time it swallows.
        for (gulp in 0..2) {
            val p = (s - 0.95f - gulp * 1.3f) / 0.9f
            if (p in 0f..1f) {
                line.color = YELLOW
                line.alpha = (220 * (1f - p)).toInt()
                line.strokeWidth = 34f * (1f - p)
                c.drawCircle(W / 2, 700f, 325f + 110f * easeOut(p), line)
            }
        }
        val pop = spring(s - 0.2f, 0.45f)
        c.save()
        c.translate(W / 2, 700f)
        c.scale(pop, pop)
        dot(c, 0f, 0f, 320f, ORANGE)
        mark(c, 720f, ((s - 0.4f) / 1.3f).coerceIn(0f, 3f), WHITE, INK)
        c.restore()
        val y = text(c, "Et ton groupe ?", W / 2, 1_150f, 124f, display, WHITE, WIDE, 1, s, 0.7f, center = true)
        val next = text(c, "Fais son Rewind", W / 2, y + 10f, 92f, display, CREAM, WIDE, 1, s, 0.95f, center = true)
        val beat = 1f + 0.03f * sin(max(0f, s - 1.6f) * 5f) * easeOut((s - 1.6f) / 0.5f)
        c.save()
        c.scale(beat, beat, W / 2, next + 110f)
        pill(c, "avec Gulp", W / 2, next + 44f, 84f, INK, YELLOW, s, 1.3f, center = true)
        c.restore()
        confetti(c, s - 1f, W / 2, 700f, 60)
    }

    // MARK: - Pieces

    /** The Gulp mark centred on 0,0 in a square of [side]; the drop goes down once per whole [phase]. */
    private fun mark(c: Canvas, side: Float, phase: Float, drop: Int, mouth: Int) {
        val u = side / 512f
        val p = phase - floor(phase)
        val down = if (p < 0.55f) easeIn((p - 0.12f) / 0.36f) else 1f - easeOut((p - 0.55f) / 0.35f)
        val shift = -14f + 50f * down
        c.save()
        c.translate(-256f * u, -256f * u)
        path.reset()
        path.moveTo(184f * u, (158f + shift) * u)
        path.lineTo(328f * u, (158f + shift) * u)
        path.lineTo(256f * u, (284f + shift) * u)
        path.close()
        fill.color = drop
        c.drawPath(path, fill)
        line.color = drop
        line.strokeWidth = 40f * u
        c.drawPath(path, line)
        path.reset()
        path.moveTo(158f * u, 346f * u)
        path.quadTo(256f * u, (346f + 72f * (1f + 0.5f * down)) * u, 354f * u, 346f * u)
        line.color = mouth
        c.drawPath(path, line)
        c.restore()
    }

    /** The small "Gulp Rewind" at the foot of every scene, so that a shared picture says where it comes from. */
    private fun signature(c: Canvas, s: Float, color: Int) {
        val up = easeOut((s - 0.5f) / 0.5f)
        if (up <= 0f) return
        c.save()
        c.translate(0f, (1f - up) * 120f)
        c.save()
        c.translate(MARGIN + 34f, 1_818f)
        mark(c, 120f, 0f, color, color)
        c.restore()
        put(c, "Gulp Rewind", MARGIN + 82f, 1_836f, 44f, display, color)
        c.restore()
    }

    private fun rays(c: Canvas, x: Float, y: Float, color: Int, angle: Float) {
        path.reset()
        for (i in 0 until 14) {
            val a = (angle + i * 360f / 14) * RAD
            val b = a + 0.22f
            path.moveTo(x, y)
            path.lineTo(x + REACH * cos(a), y + REACH * sin(a))
            path.lineTo(x + REACH * cos(b), y + REACH * sin(b))
            path.close()
        }
        fill.color = color
        c.drawPath(path, fill)
    }

    private fun disc(c: Canvas, x: Float, y: Float, r: Float, color: Int) = dot(c, x, y, r, color)

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        if (r <= 0f) return
        fill.color = color
        c.drawCircle(x, y, r, fill)
    }

    /** A ball that falls in from the top, bounces, and stays. */
    private fun ball(c: Canvas, x: Float, y: Float, r: Float, color: Int, s: Float, delay: Float) {
        val fall = bounce((s - delay) / 1.1f)
        if (fall > 0f) dot(c, x, y - (1f - fall) * (y + r), r, color)
    }

    /** A chat bubble centred on [x], [y], grown by [k] and turned by [angle] degrees. */
    private fun bubble(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, k: Float, angle: Float, tailLeft: Boolean) {
        if (k <= 0f) return
        c.save()
        c.translate(x, y)
        c.rotate(angle)
        c.scale(k, k)
        val r = min(h * 0.38f, 90f)
        rect.set(-w / 2, -h / 2, w / 2, h / 2)
        fill.color = color
        c.drawRoundRect(rect, r, r, fill)
        val side = if (tailLeft) -1f else 1f
        path.reset()
        path.moveTo(side * w * 0.36f, h / 2 - 2f)
        path.lineTo(side * w * 0.44f, h / 2 + h * 0.2f)
        path.lineTo(side * w * 0.18f, h / 2 - 2f)
        path.close()
        c.drawPath(path, fill)
        c.restore()
    }

    private fun avatar(c: Canvas, x: Float, y: Float, r: Float, rank: Rank, angle: Float) {
        if (r <= 1f) return
        val color = color(rank.color)
        dot(c, x, y, r + r * 0.1f, WHITE)
        dot(c, x, y, r, color)
        c.save()
        c.rotate(angle, x, y)
        put(c, monogram(rank.name), x, y + r * 0.36f, r, display, on(color), center = true)
        c.restore()
    }

    /** "Camille" → "C", "Personne 3" → "3". */
    private fun monogram(name: String): String {
        name.removePrefix("Personne ").takeIf { it != name && it.all(Char::isDigit) }?.let { return it }
        return name.firstOrNull { it.isLetter() }?.uppercase()
            ?: name.trim().takeIf { it.isNotEmpty() && !it.any(Char::isDigit) }?.let { it.substring(0, it.offsetByCodePoints(0, 1)) } ?: "•"
    }

    private fun crown(c: Canvas, x: Float, y: Float, w: Float) {
        if (w <= 0f) return
        val h = w * 0.62f
        path.reset()
        path.moveTo(x - w / 2, y)
        path.lineTo(x - w / 2, y - h)
        path.lineTo(x - w / 4, y - h * 0.5f)
        path.lineTo(x, y - h * 1.15f)
        path.lineTo(x + w / 4, y - h * 0.5f)
        path.lineTo(x + w / 2, y - h)
        path.lineTo(x + w / 2, y)
        path.close()
        fill.color = YELLOW
        c.drawPath(path, fill)
        line.color = INK
        line.strokeWidth = 8f
        c.drawPath(path, line)
    }

    private fun bolt(c: Canvas, h: Float) {
        path.reset()
        path.moveTo(h * 0.12f, -h * 0.6f)
        path.lineTo(-h * 0.38f, h * 0.1f)
        path.lineTo(-h * 0.04f, h * 0.1f)
        path.lineTo(-h * 0.14f, h * 0.6f)
        path.lineTo(h * 0.38f, -h * 0.14f)
        path.lineTo(h * 0.04f, -h * 0.14f)
        path.close()
        fill.color = RED
        c.drawPath(path, fill)
        line.color = INK
        line.strokeWidth = 16f
        c.drawPath(path, line)
    }

    /** A sheet of the calendar, without its writing. */
    private fun page(c: Canvas, alpha: Float) {
        rect.set(228f, 538f, 852f + 12f, 1_152f)
        fill.color = 0x33000000
        c.drawRoundRect(rect, 56f, 56f, fill)
        rect.set(220f, 520f, 860f, 1_140f)
        fill.color = WHITE
        fill.alpha = (255 * alpha).toInt()
        c.drawRoundRect(rect, 56f, 56f, fill)
        c.save()
        c.clipRect(220f, 520f, 860f, 690f)
        fill.color = RED
        c.drawRoundRect(rect, 56f, 56f, fill)
        c.restore()
        for (x in RINGS) {
            rect.set(x - 14f, 470f, x + 14f, 570f)
            fill.color = INK
            c.drawRoundRect(rect, 14f, 14f, fill)
        }
    }

    /** [n] papers thrown from [x], [y] at [s] = 0, turning as they fall. */
    private fun confetti(c: Canvas, s: Float, x: Float, y: Float, n: Int) {
        if (s <= 0f) return
        for (i in 0 until n) {
            val a = (-90f + (hash(i) - 0.5f) * 150f) * RAD
            val v = 900f + 1_500f * hash(i + 100)
            // Air slows them down, then they float down.
            val run = (1f - exp(-2.2f * s)) / 2.2f
            val px = x + cos(a) * v * run + 40f * sin(s * 3f + i)
            val py = y + sin(a) * v * run + 330f * s * s * (0.6f + 0.6f * hash(i + 200))
            if (py > H + 60f || px < -60f || px > W + 60f) continue
            c.save()
            c.translate(px, py)
            c.rotate(s * (160f + 260f * hash(i + 300)) + i * 40f)
            c.scale(1f, 0.25f + 0.75f * abs(cos(s * (3f + 4f * hash(i + 400)) + i)))
            fill.color = CONFETTI[i % CONFETTI.size]
            if (i % 4 == 0) {
                c.drawCircle(0f, 0f, 15f, fill)
            } else {
                rect.set(-17f, -11f, 17f, 11f)
                c.drawRoundRect(rect, 5f, 5f, fill)
            }
            c.restore()
        }
    }

    // MARK: - Text

    private class Laid(val lines: List<String>, val size: Float)

    private val laid = HashMap<String, Laid>()
    private val sizes = HashMap<String, Float>()

    private fun measure(text: String, face: Typeface, size: Float): Float {
        ink.typeface = face
        ink.textSize = size
        return ink.measureText(text)
    }

    /** The biggest size up to [size] at which [text] is at most [maxW] wide. */
    private fun fit(text: String, face: Typeface, size: Float, maxW: Float, smallest: Float = 20f): Float =
        sizes.getOrPut("$text|${face.hashCode()}|$size|$maxW") {
            val w = measure(text, face, size)
            if (w <= maxW) size else (size * maxW / w).coerceAtLeast(smallest)
        }

    /** One line at baseline [y]; cut with "…" beyond [maxW]. */
    private fun put(
        c: Canvas, text: String, x: Float, y: Float, size: Float, face: Typeface, color: Int,
        center: Boolean = false, alpha: Float = 1f, maxW: Float = 0f,
    ) {
        if (alpha <= 0f || size <= 0f) return
        ink.typeface = face
        ink.textSize = size
        ink.color = color
        ink.alpha = (ink.alpha * alpha.coerceAtMost(1f)).toInt()
        ink.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(if (maxW > 0f) shorten(text, maxW) else text, x, y, ink)
        ink.textAlign = Paint.Align.LEFT
    }

    /** [text] cut to [maxW] with the current [ink], never inside an emoji. */
    private fun shorten(text: String, maxW: Float): String {
        if (ink.measureText(text) <= maxW + 1f) return text
        var end = text.length
        while (end > 1) {
            end = text.offsetByCodePoints(end, -1)
            val cut = text.substring(0, end).trimEnd() + "…"
            if (ink.measureText(cut) <= maxW) return cut
        }
        return "…"
    }

    /** [text] on at most [maxLines] lines of [maxW], from [size] down to [smallest], then cut. */
    private fun lay(text: String, face: Typeface, size: Float, smallest: Float, maxW: Float, maxLines: Int): Laid =
        laid.getOrPut("$text|${face.hashCode()}|$size|$smallest|$maxW|$maxLines") { layOut(text, face, size, smallest, maxW, maxLines) }

    private fun layOut(text: String, face: Typeface, size: Float, smallest: Float, maxW: Float, maxLines: Int): Laid {
        var at = size
        while (true) {
            val lines = wrap(text, face, at, maxW)
            if (lines.size <= maxLines && lines.all { measure(it, face, at) <= maxW }) return Laid(lines, at)
            if (at <= smallest) {
                val cut = lines.size > maxLines
                val kept = lines.take(maxLines).mapIndexed { i, l -> if (cut && i == maxLines - 1) "$l…" else l }
                measure("", face, at)
                return Laid(kept.map { shorten(it, maxW) }, at)
            }
            at = max(smallest, at * 0.94f)
        }
    }

    private fun wrap(text: String, face: Typeface, size: Float, maxW: Float): List<String> = text.split('\n').flatMap { paragraph ->
        val lines = ArrayList<String>()
        var current = ""
        for (word in paragraph.split(' ').filter { it.isNotEmpty() }) {
            val longer = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || measure(longer, face, size) <= maxW) {
                current = longer
            } else {
                lines += current
                current = word
            }
        }
        lines + current
    }

    /** Lines rising one after the other from under their own baseline, from [top]; returns the bottom. */
    private fun text(
        c: Canvas, text: String, x: Float, top: Float, size: Float, face: Typeface, color: Int, maxW: Float, maxLines: Int,
        s: Float, delay: Float, center: Boolean = false, smallest: Float = size * 0.72f,
    ): Float {
        val l = lay(text, face, size, smallest, maxW, maxLines)
        val step = l.size * 1.12f
        l.lines.forEachIndexed { i, row ->
            val up = easeOut((s - delay - i * 0.09f) / 0.5f)
            if (up <= 0f) return@forEachIndexed
            val y = top + i * step
            c.save()
            if (up < 1f) c.clipRect(-W, y - l.size * 0.12f, 2 * W, y + step + l.size * 0.1f)
            put(c, row, x, y + l.size * 0.92f + (1f - up) * step * 1.2f, l.size, face, color, center = center)
            c.restore()
        }
        return top + l.lines.size * step
    }

    /** [text] centred on [x], [y] in a [maxW] × [maxH] box, as big as it goes. */
    private fun block(c: Canvas, text: String, x: Float, y: Float, size: Float, maxW: Float, maxH: Float, color: Int) {
        val lines = (maxH / (size * 0.62f)).toInt().coerceIn(1, 3)
        val l = lay(text, display, size, 46f, maxW, lines)
        val step = l.size * 1.1f
        val top = y - l.lines.size * step / 2
        l.lines.forEachIndexed { i, row -> put(c, row, x, top + i * step + l.size * 0.88f, l.size, display, color, center = true) }
    }

    /** Text in a rounded label that springs open; returns its bottom. */
    private fun pill(
        c: Canvas, text: String, x: Float, top: Float, size: Float, back: Int, front: Int, s: Float, delay: Float, center: Boolean = false,
    ): Float {
        val at = fit(text, display, size, WIDE - size)
        val w = measure(text, display, at) + at * 1.1f
        val h = at * 1.62f
        val from = if (center) x - w / 2 else x
        val k = spring(s - delay, 0.5f)
        if (k > 0f) {
            c.save()
            c.scale(k, k, if (center) x else from, top + h / 2)
            rect.set(from, top, from + w, top + h)
            fill.color = back
            c.drawRoundRect(rect, h / 2, h / 2, fill)
            put(c, text, from + at * 0.55f, top + h * 0.5f + at * 0.34f, at, display, front)
            c.restore()
        }
        return top + h
    }

    companion object {
        private const val W = 1_080f
        private const val H = 1_920f
        private const val MARGIN = 84f
        private const val WIDE = W - 2 * MARGIN

        /** Far enough to leave the page from anywhere in it. */
        private const val REACH = 2_300f

        /** Seconds a scene takes to leave. */
        private const val EXIT = 0.3f
        private const val FLOOR = 1_732f
        private const val RAD = (PI / 180).toFloat()

        private const val INK = RewindScene.INK
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val CREAM = 0xFFFFF4EA.toInt()
        private const val RED = 0xFFFF3B30.toInt()
        private const val ORANGE = 0xFFFF8A1F.toInt()
        private const val YELLOW = 0xFFFFC928.toInt()

        /** One colour per person, by rank in the discussion. */
        private val PEOPLE = intArrayOf(RED, 0xFF6A45F0.toInt(), 0xFF00A97A.toInt(), YELLOW, 0xFFFF5C8A.toInt(), 0xFF3454F5.toInt(), ORANGE)
        private val CONFETTI = intArrayOf(YELLOW, 0xFFFF5C8A.toInt(), 0xFF6A45F0.toInt(), WHITE, 0xFF00C2A0.toInt(), ORANGE)
        private val PILE_COLORS = intArrayOf(CREAM, RED, YELLOW, WHITE, 0xFF6A45F0.toInt())
        private val THREE = intArrayOf(1, 0, 2)
        private val TWO = intArrayOf(0, 1)
        private val RINGS = floatArrayOf(370f, 710f)

        /** The heap of bubbles: x, y, width, angle. */
        private val PILE = floatArrayOf(
            150f, 1_720f, 330f, -6f, 480f, 1_740f, 300f, 5f, 800f, 1_715f, 340f, -4f, 1_030f, 1_745f, 280f, 8f,
            300f, 1_560f, 300f, 9f, 640f, 1_565f, 330f, -7f, 940f, 1_545f, 290f, 6f,
            110f, 1_530f, 240f, -12f, 470f, 1_410f, 270f, -5f, 800f, 1_400f, 280f, 10f, 1_010f, 1_370f, 210f, -9f,
        )

        private fun color(rank: Int): Int = PEOPLE[rank.mod(PEOPLE.size)]
        private fun on(color: Int): Int = if (color == YELLOW || color == ORANGE) INK else WHITE

        /** A painter with Gulp's fonts. */
        fun of(context: Context): RewindPainter {
            fun font(id: Int, fallback: Typeface) = runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: fallback
            return RewindPainter(
                display = font(R.font.bricolage_extrabold, Typeface.DEFAULT_BOLD),
                poster = font(R.font.archivo_black, Typeface.DEFAULT_BOLD),
                body = font(R.font.bricolage_semibold, Typeface.DEFAULT),
            )
        }

        /** 0 → 1 with an overshoot; [damping] under 1, the lower the bouncier. */
        internal fun spring(t: Float, damping: Float, speed: Float = 13f): Float {
            if (t <= 0f) return 0f
            val d = speed * sqrt(1f - damping * damping)
            return 1f - exp(-damping * speed * t) * (cos(d * t) + damping * speed / d * sin(d * t))
        }

        internal fun easeOut(p: Float): Float = 1f - (1f - p.coerceIn(0f, 1f)).pow(4)

        internal fun easeIn(p: Float): Float = p.coerceIn(0f, 1f).pow(3)

        /** 0 → 1 → 0. */
        internal fun bell(p: Float): Float = if (p <= 0f || p >= 1f) 0f else sin(p * PI.toFloat())

        /** A fall that hits the ground at 1, three bounces. */
        internal fun bounce(p: Float): Float {
            val x = p.coerceIn(0f, 1f)
            val k = 7.5625f
            return when {
                x < 1 / 2.75f -> k * x * x
                x < 2 / 2.75f -> k * (x - 1.5f / 2.75f).pow(2) + 0.75f
                x < 2.5f / 2.75f -> k * (x - 2.25f / 2.75f).pow(2) + 0.9375f
                else -> k * (x - 2.625f / 2.75f).pow(2) + 0.984375f
            }
        }

        /** A number in 0..1 that is always the same for [i]. */
        internal fun hash(i: Int): Float {
            val v = sin(i * 127.1f + 311.7f) * 43_758.547f
            return v - floor(v)
        }
    }
}
