package com.powermaxv2.ytdownloader.core.rewind

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.CREAM
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.H
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.INK
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.MARGIN
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.ORANGE
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.RED
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.W
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.WHITE
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.WIDE
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.YELLOW
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.bell
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.easeIn
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.easeOut
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.hash
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter.Companion.spring
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The stories told from the apps' exports, on the same page and with the same rules as RewindPainter's own.

internal fun RewindPainter.big(c: Canvas, d: SceneData.Big, s: Float) {
    // The app's emoji rains, then keeps floating.
    for (i in 0 until 15) {
        val size = 90f + 90f * hash(i)
        // Between the text and the signature.
        val y = ((hash(i + 20) * 760f + s * (90f + 100f * hash(i + 5))) % 760f) + 1_080f
        val x = 70f + 940f * ((i * 0.618f) % 1f)
        val k = spring(s - 0.3f - 0.06f * i, 0.5f)
        // Fades in and out at both ends of its fall.
        val edge = (min(y - 1_080f, 1_840f - y) / 130f).coerceIn(0f, 1f)
        c.save()
        c.rotate(24f * sin(s * 1.3f + i), x, y)
        put(c, d.app.emoji, x, y, size * k, body, WHITE, center = true, alpha = edge)
        c.restore()
    }
    val y = text(c, d.lead, MARGIN, 210f, 84f, display, INK, WIDE, 2, s, 0.25f)
    val next = count(c, y + 20f, s, number(d.count), 330f, INK) { number((d.count * it).roundToInt()) }
    val end = text(c, d.unit, MARGIN, next + 20f, 92f, display, INK, WIDE, 2, s, 0.6f)
    note(c, d.line, end + 30f, s, 1.9f)
    signature(c, s, INK)
}

internal fun RewindPainter.thumb(c: Canvas, d: SceneData.Thumb, s: Float) {
    val y = text(c, SceneData.Thumb.TITLE, MARGIN, 210f, 92f, display, INK, WIDE, 2, s, 0.2f)
    count(c, y + 10f, s, d.shown, 250f, INK) { counting(d.value, it) + " " + d.unit }
    // A phone whose feed goes up at each swipe.
    val rise = spring(s - 0.3f, 0.6f)
    val swipe = max(0f, s - 0.7f) / 0.85f
    val step = swipe.toInt() + easeOut((swipe - swipe.toInt()) / 0.55f)
    c.save()
    c.translate(0f, (1f - rise) * 1_300f)
    c.rotate(-5f, 400f, 1_100f)
    rect.set(190f, 690f, 650f, 1_430f)
    fill.color = INK
    c.drawRoundRect(rect, 70f, 70f, fill)
    c.save()
    path.reset()
    path.addRoundRect(RectF(214f, 714f, 626f, 1_406f), 50f, 50f, Path.Direction.CW)
    c.clipPath(path)
    for (i in 0..1) {
        val n = step.toInt() + i
        val top = 714f + (n - step) * 692f
        fill.color = FEED[n % FEED.size]
        c.drawRect(214f, top, 626f, top + 692f, fill)
        put(c, FEED_EMOJI[n % FEED_EMOJI.size], 420f, top + 410f, 200f, body, WHITE, center = true)
    }
    c.restore()
    c.restore()
    // The thumb goes up with it, then comes back down.
    val phase = swipe - swipe.toInt()
    val lift = if (phase < 0.45f) easeOut(phase / 0.45f) else 1f - easeOut((phase - 0.45f) / 0.55f)
    c.save()
    c.translate(690f, 1_290f - 250f * lift + (1f - rise) * 1_000f)
    c.rotate(-16f - 7f * lift)
    path.reset()
    path.moveTo(-105f, 700f)
    path.lineTo(-105f, 40f)
    path.cubicTo(-105f, -115f, 105f, -115f, 105f, 40f)
    path.lineTo(135f, 330f)
    path.lineTo(330f, 700f)
    path.close()
    fill.color = SKIN
    c.drawPath(path, fill)
    line.color = INK
    line.strokeWidth = 14f
    c.drawPath(path, line)
    rect.set(-66f, -42f, 66f, 92f)
    fill.color = NAIL
    c.drawRoundRect(rect, 60f, 60f, fill)
    c.drawRoundRect(rect, 60f, 60f, line)
    c.restore()
    // A band for what it amounts to, the thumb tucked behind.
    fill.color = SceneKind.THUMB.background
    c.drawRect(-W, 1_500f, 2 * W, 2 * H, fill)
    val towers = min(d.towers, 10)
    for (i in 0 until towers) {
        val up = spring(s - 1.7f - i * 0.09f, 0.5f)
        tower(c, MARGIN + 30f + i * 62f, 1_490f, 130f * up)
    }
    note(c, d.line, 1_520f, s, 2.2f)
    signature(c, s, INK)
}

internal fun RewindPainter.equal(c: Canvas, d: SceneData.Equal, s: Float) {
    val y = text(c, d.title, MARGIN, 210f, 92f, display, INK, WIDE, 3, s, 0.2f)
    val top = count(c, y + 10f, s, d.shown, 250f, INK) { counting(d.value, it) + " " + d.unit } + 50f
    val n = d.count.coerceIn(1, 30)
    val bottom = 1_470f
    // As big as fits: rows of a grid that fills the box.
    val tall = if (d.icon == SceneData.Equal.TOWER) 1.7f else 1f
    var columns = 1
    while (WIDE / columns * tall * ceil(n / columns.toFloat()) > bottom - top) columns++
    val cell = min(WIDE / columns, 330f)
    val rows = ceil(n / columns.toFloat()).toInt()
    val left = (W - cell * columns) / 2
    val start = top + (bottom - top - rows * cell * tall) / 2
    val pace = min(0.09f, 1.6f / n)
    for (i in 0 until n) {
        val k = spring(s - 0.9f - i * pace, 0.45f)
        if (k <= 0f) continue
        val x = left + (i % columns + 0.5f) * cell
        val foot = start + (i / columns + 1) * cell * tall
        c.save()
        c.rotate(4f * sin(s * 2.4f + i), x, foot - cell * tall / 2)
        if (tall > 1f) tower(c, x, foot - 6f, cell * tall * 0.94f * k) else put(c, d.icon, x, foot - cell * 0.2f, cell * 0.76f * k, body, WHITE, center = true)
        c.restore()
    }
    note(c, d.line, 1_510f, s, 2.4f)
    signature(c, s, INK)
}

/** Box of the answer [i], where it is drawn and touched. */
internal fun quizBox(i: Int): RectF = RectF(MARGIN, 760f + i * 235f, W - MARGIN, 760f + i * 235f + 190f)

/** [r] = seconds since the answer is known, negative before; [pick] = the answer touched, or -1. */
internal fun RewindPainter.quiz(c: Canvas, d: SceneData.Quiz, s: Float, r: Float, pick: Int) {
    // Question marks drift behind.
    for (i in 0 until 9) {
        val x = W * hash(i + 11)
        val y = H * ((hash(i + 31) + s * 0.03f) % 1f)
        c.save()
        c.rotate(18f * sin(s + i), x, y)
        put(c, "?", x, y, 210f + 160f * hash(i), poster, 0x1F2A0F0A, center = true)
        c.restore()
    }
    text(c, d.title, MARGIN, 230f, 112f, display, INK, WIDE, 4, s, 0.2f)
    d.answers.forEachIndexed { i, answer ->
        val slide = spring(s - 0.7f - i * 0.14f, 0.6f)
        val good = i == d.right
        val known = r >= 0f
        val box = quizBox(i)
        // The good one jumps, a wrong pick shakes its head.
        val jump = if (good) 1f + 0.09f * bell(r / 0.45f) else 1f
        val shake = if (known && i == pick && !good) 26f * sin(r * 34f) * exp(-5f * r) else 0f
        c.save()
        c.translate((1f - slide) * (if (i % 2 == 0) -1 else 1) * 1_100f + shake, 0f)
        c.scale(jump, jump, box.centerX(), box.centerY())
        val on = easeOut(r / 0.35f)
        fill.color = WHITE
        c.drawRoundRect(box, 95f, 95f, fill)
        if (known && (good || i == pick)) {
            // The colour fills it from the left.
            c.save()
            path.reset()
            path.addRoundRect(box, 95f, 95f, Path.Direction.CW)
            c.clipPath(path)
            fill.color = if (good) INK else RED
            c.drawRect(box.left, box.top, box.left + box.width() * on, box.bottom, fill)
            c.restore()
        }
        val lit = known && (good || i == pick) && on > 0.5f
        val dim = if (known && !good && i != pick) 1f - 0.55f * on else 1f
        put(c, answer, box.centerX(), box.centerY() + 24f, fit(answer, display, 70f, WIDE - 130f, 40f), display, if (lit) WHITE else INK, center = true, alpha = dim, maxW = WIDE - 110f)
        c.restore()
    }
    if (r >= 0f) {
        val end = quizBox(d.answers.size - 1).bottom
        text(c, d.line, MARGIN, end + 60f, 60f, body, INK, WIDE, 3, r, 0.25f)
        confetti(c, r, W / 2, quizBox(d.right).centerY(), if (pick < 0 || pick == d.right) 60 else 0)
    }
    signature(c, s, INK)
}

internal fun RewindPainter.streak(c: Canvas, d: SceneData.Streak, s: Float) {
    val y = text(c, d.title, MARGIN, 210f, 92f, display, INK, WIDE, 2, s, 0.2f)
    count(c, y + 10f, s, tr("{0} jours", number(d.days)), 230f, INK) { tr("{0} jours", number((d.days * it).roundToInt())) }
    val top = 760f
    val row = 58f
    val step = (WIDE - 100f) / 31f
    // The days light up one after the other, as they went by.
    val lit = (s - 0.6f) / 1.9f
    d.months.forEachIndexed { m, month ->
        put(c, month.label, MARGIN, top + m * row + 12f, 32f, body, INK, alpha = easeOut((s - 0.4f - m * 0.04f) / 0.3f))
        month.days.forEachIndexed { i, mark ->
            val at = (m + i / 31f) / d.months.size
            val k = spring((lit - at) * 1.9f, 0.4f)
            val x = MARGIN + 112f + i * step
            val cy = top + m * row
            dot(c, x, cy, 5f * easeOut((s - 0.3f) / 0.4f), 0x552A0F0A)
            when (mark) {
                StreakMonth.Mark.NONE -> Unit
                StreakMonth.Mark.ACTIVE -> dot(c, x, cy, 9f * k, 0xAAFFFFFF.toInt())
                StreakMonth.Mark.STREAK -> dot(c, x, cy, 12.5f * k, INK)
            }
        }
    }
    note(c, d.line, 1_520f, s, 2.2f)
    val flame = spring(s - 2.3f, 0.42f)
    c.save()
    c.rotate(6f * sin(s * 6f), 900f, 690f)
    put(c, "🔥", 900f, 690f, 190f * flame, body, WHITE, center = true)
    c.restore()
    signature(c, s, INK)
}

internal fun RewindPainter.versus(c: Canvas, d: SceneData.Versus, s: Float) {
    val y = text(c, d.title, MARGIN, 210f, 92f, display, INK, WIDE, 2, s, 0.2f)
    val land = spring(s - 1.5f, 0.45f)
    val size = fit(d.change, poster, 280f, WIDE)
    c.save()
    c.scale(land, land, MARGIN, y + 160f)
    put(c, d.change, MARGIN, y + 30f + size * 0.86f, size, poster, INK)
    c.restore()
    val ground = 1_480f
    val best = max(1, max(d.before, d.after)).toFloat()
    listOf(Triple(d.beforeLabel, d.before, WHITE), Triple(d.afterLabel, d.after, INK)).forEachIndexed { i, (label, value, back) ->
        val delay = 0.5f + i * 0.45f
        val up = spring(s - delay, 0.6f)
        val height = max(150f, 720f * value / best) * up
        val x = MARGIN + i * (WIDE / 2 + 15f)
        val w = WIDE / 2 - 15f
        c.save()
        c.clipRect(x, 0f, x + w, ground)
        rect.set(x, ground - height, x + w, ground + 60f)
        fill.color = back
        c.drawRoundRect(rect, 60f, 60f, fill)
        val front = if (back == INK) CREAM else INK
        val shown = number((value * easeOut((s - delay) / 1.1f)).roundToInt())
        put(c, shown, x + w / 2, ground - height + 105f, fit(number(value), poster, 92f, w - 60f), poster, front, center = true)
        c.restore()
        put(c, label, x + w / 2, ground + 62f, fit(label, display, 50f, w), display, INK, center = true, alpha = easeOut((s - delay) / 0.4f))
    }
    fill.color = INK
    c.drawRect(0f, ground, W * easeOut((s - 0.3f) / 0.5f), ground + 10f, fill)
    note(c, d.line, 1_580f, s, 2f)
    signature(c, s, INK)
}

internal fun RewindPainter.profile(c: Canvas, d: SceneData.Profile, s: Float) {
    rays(c, W / 2, 900f, 0x30FFFFFF, s * 9f)
    text(c, d.title, W / 2, 230f, 84f, display, INK, WIDE, 1, s, 0.2f, center = true)
    val pop = spring(s - 0.35f, 0.42f)
    val sway = 5f * sin(s * 2.2f)
    c.save()
    c.translate(W / 2, 860f + 14f * sin(s * 3f))
    c.rotate(sway)
    c.scale(pop, pop)
    rect.set(-290f, -290f, 290f, 290f)
    fill.color = RED
    c.drawRoundRect(rect, 132f, 132f, fill)
    mark(c, 580f, max(0f, s - 0.9f) * 0.45f, WHITE, INK)
    c.restore()
    // The badge is thrown at it and sticks.
    val hit = spring(s - 1.1f, 0.4f)
    c.save()
    c.translate(790f + (1f - hit) * 600f, 1_090f - (1f - hit) * 300f)
    c.rotate(14f - sway)
    dot(c, 0f, 0f, 165f * hit, WHITE)
    put(c, d.emoji, 0f, 70f * hit, 200f * hit, body, WHITE, center = true)
    c.restore()
    val y = text(c, d.name, W / 2, 1_310f, 124f, display, INK, WIDE, 2, s, 1.3f, center = true, smallest = 80f)
    text(c, d.line, W / 2, y + 20f, 58f, body, INK, WIDE, 3, s, 1.7f, center = true)
    confetti(c, s - 1.3f, W / 2, 860f, 44)
    signature(c, s, INK)
}

internal fun RewindPainter.recap(c: Canvas, d: SceneData.Recap, s: Float) {
    rays(c, W / 2, 330f, 0x2BFFFFFF, s * 7f)
    // Gulp prints the ticket: it comes out of its mouth.
    val out = easeOut((s - 0.7f) / 1.5f)
    val shiver = if (out < 1f) 5f * sin(s * 60f) else 0f
    val top = 440f
    val height = 300f + d.rows.size * 148f + 190f
    c.save()
    c.clipRect(-W, top, 2 * W, 2 * H)
    c.translate(shiver * 0.5f, -(1f - out) * height)
    ticket(c, 130f, top - 40f, W - 260f, height + 40f)
    ticketText(c, d, 190f, top + 60f, W - 380f, 148f, s)
    c.restore()
    val pop = spring(s - 0.2f, 0.45f)
    c.save()
    c.translate(W / 2 + shiver, 330f)
    c.scale(pop, pop)
    rect.set(-430f, -130f, 430f, 130f)
    fill.color = RED
    c.drawRoundRect(rect, 90f, 90f, fill)
    c.save()
    c.translate(-300f, -8f)
    mark(c, 210f, 0f, WHITE, WHITE)
    c.restore()
    put(c, "Gulp Rewind", 70f, 14f, 78f, display, WHITE, center = true)
    rect.set(-380f, 78f, 380f, 104f)
    fill.color = INK
    c.drawRoundRect(rect, 13f, 13f, fill)
    c.restore()
    text(c, tr("Et toi ? Fais ton Rewind avec Gulp"), W / 2, 1_760f, 50f, display, INK, WIDE, 1, s, 2.4f, center = true)
    confetti(c, s - 2.2f, W / 2, 900f, 60)
}

/** Paper with a torn bottom. */
private fun RewindPainter.ticket(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
    for (shadow in listOf(true, false)) {
        path.reset()
        val dx = if (shadow) 14f else 0f
        path.moveTo(x + dx, y + dx)
        path.lineTo(x + w + dx, y + dx)
        path.lineTo(x + w + dx, y + h + dx)
        val teeth = 20
        for (i in 1..teeth) {
            val tx = x + w - w * i / teeth
            path.lineTo(tx + w / teeth / 2 + dx, y + h + 26f + dx)
            path.lineTo(tx + dx, y + h + dx)
        }
        path.close()
        fill.color = if (shadow) 0x332A0F0A else CREAM
        c.drawPath(path, fill)
    }
}

private fun RewindPainter.ticketText(c: Canvas, d: SceneData.Recap, x: Float, y: Float, w: Float, row: Float, s: Float) {
    put(c, d.title, x + w / 2, y + 70f, fit(d.title, display, 76f, w), display, INK, center = true)
    d.rows.forEachIndexed { i, (label, value) ->
        val at = y + 130f + i * row
        fill.color = 0x332A0F0A
        c.drawRect(x, at, x + w, at + 3f, fill)
        val mid = at + row / 2
        put(c, label, x, mid - row * 0.1f, row * 0.27f, body, 0xFF8A6A5E.toInt())
        // The value ticks as its line comes out.
        val bump = 1f + 0.12f * bell((s - 1.1f - i * 0.2f) / 0.35f)
        c.save()
        c.scale(bump, bump, x, mid + row * 0.3f)
        put(c, value, x, mid + row * 0.32f, fit(value, display, row * 0.42f, w, 30f), display, INK, maxW = w)
        c.restore()
    }
    val end = y + 130f + d.rows.size * row
    fill.color = 0x332A0F0A
    c.drawRect(x, end, x + w, end + 3f, fill)
    put(c, d.foot, x + w / 2, end + 72f, fit(d.foot, body, 40f, w, 24f), body, INK, center = true, maxW = w)
}

/**
 * [scene] as a square picture, laid out for it: the headline, the figure and the line, or the ticket. Drawn on
 * 1080 × 1080, scaled to [side]. Never moves.
 */
fun RewindPainter.square(c: Canvas, scene: RewindScene, side: Float) {
    c.save()
    c.scale(side / W, side / W)
    c.clipRect(0f, 0f, W, W)
    val back = scene.background
    fill.color = back
    c.drawRect(0f, 0f, W, W, fill)
    val dark = 0.299f * (back shr 16 and 0xFF) + 0.587f * (back shr 8 and 0xFF) + 0.114f * (back and 0xFF) < 120
    val front = if (dark) CREAM else INK
    val still = 60f
    rays(c, W / 2, W / 2, if (dark) 0x12FFFFFF else 0x24FFFFFF, 6f)
    when (val d = scene.data) {
        is SceneData.Recap -> {
            val row = min(118f, 560f / max(1, d.rows.size))
            val h = 230f + d.rows.size * row
            ticket(c, 120f, 60f, W - 240f, h)
            ticketText(c, d, 180f, 76f, W - 360f, row, still)
            put(c, tr("Et toi ? Fais ton Rewind avec Gulp"), W / 2, 1_030f, 42f, display, front, center = true)
        }
        is SceneData.Podium -> squareRanks(c, d.title, d.ranks, d.line, front)
        is SceneData.Fast -> squareRanks(c, tr("Plus vite que son ombre"), listOf(d.winner) + d.others, tr("pour répondre, en moyenne"), front)
        is SceneData.Quiz -> {
            val y = text(c, d.title, MARGIN, 80f, 92f, display, front, WIDE, 3, still, 0f)
            val step = min(190f, (900f - y) / d.answers.size)
            d.answers.forEachIndexed { i, answer ->
                val good = i == d.right
                rect.set(MARGIN, y + 30f + i * step, W - MARGIN, y + 30f + i * step + step * 0.82f)
                fill.color = if (good) INK else WHITE
                c.drawRoundRect(rect, step * 0.41f, step * 0.41f, fill)
                put(c, answer, W / 2, rect.centerY() + 20f, fit(answer, display, 60f, WIDE - 130f, 34f), display, if (good) WHITE else INK, center = true, maxW = WIDE - 110f)
            }
            squareMark(c, front)
        }
        else -> {
            val card = card(scene.data)
            val y = text(c, card.title, MARGIN, 80f, 84f, display, front, WIDE, 2, still, 0f)
            val room = if (card.wordy) 150f else if (card.emoji != null) 240f else 330f
            val end = text(c, card.figure, MARGIN, y + 20f, room, if (card.wordy) display else poster, front, WIDE, if (card.wordy) 3 else 1, still, 0f, smallest = 56f)
            text(c, card.line, MARGIN, max(end + 30f, 700f), 54f, body, front, WIDE, 4, still, 0f)
            card.emoji?.let {
                if (it == SceneData.Equal.TOWER) tower(c, 930f, 1_030f, 240f) else put(c, it, 910f, 1_020f, 190f, body, WHITE, center = true)
            }
            squareMark(c, front)
        }
    }
    c.restore()
}

private class Card(val title: String, val figure: String, val line: String, val emoji: String? = null, val wordy: Boolean = false)

private fun card(d: SceneData): Card = when (d) {
    is SceneData.Opening -> Card(tr("Le Rewind de"), d.group, "${d.period}. ${d.line}", wordy = true)
    is SceneData.Total -> Card(tr("Vous avez envoyé"), number(d.count), tr("messages. {0}", d.perDay), "💬")
    is SceneData.Hour -> Card(tr("L'heure de folie"), tr("{0} h", d.peak), d.line, "🕰️")
    is SceneData.Record -> Card(tr("Le jour record"), "${d.weekday} ${d.day} ${d.month}", tr("{0} messages. {1}", number(d.count), d.line), "📅", wordy = true)
    is SceneData.Refrain -> Card(tr("Le refrain"), tr("« {0} »", d.text), tr("{0} fois. Personne ne l'a dit autant que vous.", number(d.count)), wordy = true)
    is SceneData.Emoji -> Card(tr("L'emoji fétiche"), d.emoji, tr("{0} fois.", number(d.count)))
    is SceneData.Big -> Card(d.lead, number(d.count), "${d.unit}. ${d.line}", d.app.emoji)
    is SceneData.Thumb -> Card(SceneData.Thumb.TITLE, d.shown, d.line, "👍")
    is SceneData.Equal -> Card(d.title, d.shown, d.line, d.icon)
    is SceneData.Streak -> Card(d.title, tr("{0} jours", number(d.days)), d.line, "🔥")
    is SceneData.Versus -> Card(d.title, d.change, "${d.beforeLabel} : ${number(d.before)}. ${d.afterLabel} : ${number(d.after)}. ${d.line}")
    is SceneData.Profile -> Card(d.title, d.name, d.line, d.emoji, wordy = true)
    is SceneData.Podium, is SceneData.Fast, is SceneData.Quiz, is SceneData.Recap -> Card("", "", "")
}

private fun RewindPainter.squareRanks(c: Canvas, title: String, ranks: List<Rank>, line: String, front: Int) {
    val y = text(c, title, MARGIN, 80f, 84f, display, front, WIDE, 2, 60f, 0f) + 30f
    ranks.take(3).forEachIndexed { i, r ->
        val top = y + i * 172f
        rect.set(MARGIN, top, W - MARGIN, top + 150f)
        fill.color = WHITE
        c.drawRoundRect(rect, 60f, 60f, fill)
        avatar(c, MARGIN + 85f, top + 75f, 52f, r, 0f)
        val w = measure(r.value, poster, 56f)
        put(c, r.name, MARGIN + 165f, top + 94f, 56f, display, INK, maxW = WIDE - 235f - w)
        put(c, r.value, W - MARGIN - 45f - w, top + 94f, 56f, poster, RED)
    }
    text(c, line, MARGIN, y + ranks.take(3).size * 172f + 10f, 46f, body, front, WIDE, 2, 60f, 0f)
    squareMark(c, front)
}

private fun RewindPainter.squareMark(c: Canvas, color: Int) {
    c.save()
    c.translate(MARGIN + 30f, 1_000f)
    mark(c, 110f, 0f, color, color)
    c.restore()
    put(c, "Gulp Rewind", MARGIN + 76f, 1_016f, 42f, display, color)
}

/** Gulp swallows the file while it is read: [s] in seconds, on a [w] × [h] page. Used by the waiting screen. */
fun RewindPainter.swallow(c: Canvas, s: Float, w: Float, h: Float) {
    c.save()
    val scale = min(w, h) / 1_000f
    c.translate(w / 2, h / 2)
    c.scale(scale, scale)
    val p = (s / 1.5f) % 1f
    val bite = bell((p - 0.45f) / 0.3f)
    c.save()
    c.translate(0f, 120f)
    c.scale(1f + 0.07f * bite, 1f - 0.06f * bite)
    rect.set(-270f, -270f, 270f, 270f)
    fill.color = RED
    c.drawRoundRect(rect, 122f, 122f, fill)
    mark(c, 540f, p, WHITE, INK)
    c.restore()
    // The file falls into it, shrinking.
    val fall = easeIn(p / 0.5f)
    val k = (1f - fall) * easeOut((p + 0.02f) / 0.12f)
    if (k > 0.02f) {
        c.save()
        c.translate(0f, -390f + 330f * fall)
        c.rotate(-10f + 40f * fall)
        c.scale(k, k)
        rect.set(-95f, -115f, 95f, 115f)
        fill.color = CREAM
        c.drawRoundRect(rect, 26f, 26f, fill)
        line.color = INK
        line.strokeWidth = 9f
        c.drawRoundRect(rect, 26f, 26f, line)
        put(c, ".zip", 0f, 22f, 64f, display, INK, center = true)
        c.restore()
    }
    for (i in 0 until 8) {
        val q = p - 0.55f
        if (q <= 0f) break
        val x = (hash(i) - 0.5f) * 1_100f * sqrt(q)
        dot(c, x, -110f - 420f * q + 1_300f * q * q, 15f * (1f - q / 0.45f), if (i % 2 == 0) YELLOW else ORANGE)
    }
    c.restore()
}

// MARK: - Pieces

/** The figure of a story, counting up to [text]; returns its bottom. */
private inline fun RewindPainter.count(c: Canvas, top: Float, s: Float, text: String, size: Float, color: Int, at: (Float) -> String): Float {
    val fitted = fit(text, poster, size, WIDE)
    val baseline = top + fitted * 0.9f
    val land = spring(s - 0.35f, 0.5f)
    val bump = 1f + 0.06f * bell((s - 1.95f) / 0.35f)
    val p = easeOut((s - 0.4f) / 1.6f)
    c.save()
    c.scale(land * bump, land * bump, MARGIN, baseline)
    put(c, if (p >= 1f) text else at(p), MARGIN, baseline, fitted, poster, color)
    c.restore()
    return baseline + fitted * 0.12f
}

/** [value] on its way at [p]: with a decimal only when it ends with one. */
private fun counting(value: Double, p: Float): String =
    if (value >= 10 || value == Math.rint(value)) number((value * p).roundToInt()) else decimal((value * p * 10).roundToInt() / 10.0)

private fun RewindPainter.note(c: Canvas, line: String, top: Float, s: Float, delay: Float) {
    text(c, line, MARGIN, top, 60f, body, INK, WIDE, 3, s, delay)
}

/** The Eiffel tower standing on [y], centred on [x]. */
private fun RewindPainter.tower(c: Canvas, x: Float, y: Float, h: Float) {
    if (h <= 0f) return
    val u = h / 90f
    path.reset()
    path.moveTo(x - 1f * u, y - 90f * u)
    path.lineTo(x + 1f * u, y - 90f * u)
    path.lineTo(x + 2f * u, y - 66f * u)
    path.quadTo(x + 4f * u, y - 32f * u, x + 18f * u, y)
    path.lineTo(x + 7f * u, y)
    path.quadTo(x + 6f * u, y - 15f * u, x, y - 15f * u)
    path.quadTo(x - 6f * u, y - 15f * u, x - 7f * u, y)
    path.lineTo(x - 18f * u, y)
    path.quadTo(x - 4f * u, y - 32f * u, x - 2f * u, y - 66f * u)
    path.close()
    fill.color = INK
    c.drawPath(path, fill)
    c.drawRect(x - 9f * u, y - 40f * u, x + 9f * u, y - 36f * u, fill)
    c.drawRect(x - 6f * u, y - 60f * u, x + 6f * u, y - 57f * u, fill)
}

private const val SKIN = 0xFFFFB98A.toInt()
private const val NAIL = 0xFFFFE6D3.toInt()
private val FEED = intArrayOf(0xFF8FF0E4.toInt(), 0xFFFF9EC2.toInt(), 0xFFB9A6FF.toInt(), 0xFFFF9A4D.toInt())
private val FEED_EMOJI = listOf("🐱", "🎤", "🍕", "🕺", "🌋")
