package com.powermaxv2.ytdownloader.ui.brand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.skin.LocalLook
import com.powermaxv2.ytdownloader.ui.skin.NeonTokens
import com.powermaxv2.ytdownloader.ui.skin.NotebookTokens
import com.powermaxv2.ytdownloader.ui.skin.PixelTokens
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/** How a mark swallows: each interface to collect has its own way. */
enum class GulpWay {
    /** The drop falls into the mouth. */
    DROP,

    /** By whole squares, the mouth wide open. */
    PIXEL,

    /** Drawn by hand: the drop is crumpled into a ball of paper. */
    PEN,

    /** The drop goes out, and its light runs through the smile. */
    TUBE,
}

/** The mark as the current look draws it. */
@Composable
@ReadOnlyComposable
fun gulpStyle(): GulpStyle = gulpStyleOf(LocalLook.current, LocalAccent.current.start)

fun gulpStyleOf(look: Look, accent: Color): GulpStyle = when (look) {
    Look.CLASSIC, Look.PAPER, Look.SIMPLE -> GulpStyle.Brand
    Look.TERMINAL -> GulpStyle.outline(accent)
    Look.PIXEL -> PixelMark
    Look.NOTEBOOK -> PenMark
    Look.NEON -> TubeMark
}

private val PixelMark = GulpStyle(tile = SolidColor(PixelTokens.textPrimary), drop = PixelTokens.surface, mouth = Color(0xFF8FA85A), way = GulpWay.PIXEL)
private val PenMark = GulpStyle(tile = SolidColor(Color.White), tileOutline = NotebookTokens.textPrimary, drop = NotebookTokens.youtubeAccent.start, mouth = NotebookTokens.textPrimary, way = GulpWay.PEN)
private val TubeMark = GulpStyle(
    tile = SolidColor(NeonTokens.background), tileOutline = NeonTokens.youtubeAccent.end, drop = NeonTokens.youtubeAccent.start, mouth = NeonTokens.youtubeAccent.end, way = GulpWay.TUBE,
)

// MARK: - Pixel

private const val CELLS = 16

/** Width of each row of the drop, from its top. */
private val DropRows = intArrayOf(6, 6, 4, 4, 2)

internal fun DrawScope.drawPixelMark(side: Float, phase: Float, style: GulpStyle) {
    val c = side / CELLS
    // A hair over the cell, so that no gap shows between two squares.
    fun cells(x: Int, y: Int, w: Int, h: Int, color: Color) = drawRect(color, Offset(x * c, y * c), Size(w * c + 0.5f, h * c + 0.5f))
    style.tile?.let {
        drawRect(it, Offset(c, 0f), Size(side - 2 * c, side))
        drawRect(it, Offset(0f, c), Size(side, side - 2 * c))
    }
    // Twelve pictures a gulp, like a cartridge.
    val t = floor(phase.coerceIn(0f, 1f) * 12) / 12
    val fall = when {
        t < 0.2f -> 0
        t < 0.5f -> ((t - 0.2f) / 0.06f).toInt()
        t < 0.75f -> -9 + ((t - 0.5f) / 0.03f).toInt().coerceAtMost(9)
        else -> 0
    }
    val open = t in 0.24f..0.56f
    if (open) {
        cells(4, 9, 8, 4, style.mouth)
        cells(5, 10, 6, 2, Color.Black.copy(alpha = 0.35f))
    } else {
        // Chews once, then smiles.
        val chew = if (t in 0.56f..0.66f) 1 else 0
        cells(4, 10 + chew, 1, 1, style.mouth)
        cells(11, 10 + chew, 1, 1, style.mouth)
        cells(5, 11, 6, 1, style.mouth)
    }
    DropRows.forEachIndexed { i, w ->
        val y = 3 + i + fall
        // Behind the lower lip, or not yet back at the top.
        if (y in 1..9) cells(8 - w / 2, y, w, 1, style.drop)
    }
}

// MARK: - Pen

/** A line that trembles: [seed] changes the drawing, [frame] makes it live. */
private fun Path.sketch(from: Offset, to: Offset, seed: Int, frame: Int, u: Float, start: Boolean) {
    if (start) moveTo(from.x, from.y)
    val steps = 3
    for (i in 1..steps) {
        val f = i / steps.toFloat()
        val shake = if (i == steps) 2f else 9f
        val dx = sin(seed * 7.3f + i * 2.9f + frame * 1.7f) * shake * u
        val dy = sin(seed * 3.1f + i * 4.3f + frame * 2.3f) * shake * u
        lineTo(from.x + (to.x - from.x) * f + dx, from.y + (to.y - from.y) * f + dy)
    }
}

internal fun DrawScope.drawPenMark(side: Float, phase: Float, style: GulpStyle) {
    val u = side / 512f
    val moving = phase > 0f && phase < 1f
    val frame = if (moving) (phase * 9).toInt() % 3 else 0
    style.tile?.let { drawRoundRect(it, Offset(26 * u, 26 * u), Size(460 * u, 460 * u), CornerRadius(60 * u)) }
    val ink = style.tileOutline ?: style.mouth
    val corners = listOf(Offset(34 * u, 40 * u), Offset(476 * u, 32 * u), Offset(482 * u, 474 * u), Offset(30 * u, 480 * u))
    repeat(2) { pass ->
        val path = Path()
        corners.forEachIndexed { i, from -> path.sketch(from, corners[(i + 1) % 4], i + pass * 5, frame, u, start = i == 0) }
        drawPath(path, ink.copy(alpha = if (pass == 0) 1f else 0.5f), style = Stroke((if (pass == 0) 20 else 10) * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    // Smile, drawn again with each tremble; deeper while swallowing.
    val swallow = sin(((phase - 0.36f) / 0.34f).coerceIn(0f, 1f) * 3.1416f)
    val mouth = Path().apply {
        moveTo(150 * u, 342 * u)
        quadraticTo((250 + 5 * frame) * u, (425 + 46 * swallow) * u, 362 * u, 336 * u)
    }
    drawPath(mouth, style.mouth, style = Stroke(34 * u, cap = StrokeCap.Round))
    // The drop, crumpled into a ball on its way down, drawn anew afterwards.
    val fall = ((phase - 0.14f) / 0.3f).coerceIn(0f, 1f)
    val redraw = ((phase - 0.66f) / 0.26f).coerceIn(0f, 1f)
    if (fall < 1f || phase >= 1f || !moving) {
        val f = if (moving) fall else 0f
        val size = 1f - 0.45f * f
        translate(0f, 190 * u * f * f) {
            rotate(200f * f, Offset(256 * u, 200 * u)) { dropLines(u, size, frame, crumple = f, 1f, style.drop) }
        }
    } else if (redraw > 0f) {
        dropLines(u, 1f, frame, crumple = 0f, redraw, style.drop)
    }
}

/** The triangle and its hatching; [upTo] draws only its beginning. */
private fun DrawScope.dropLines(u: Float, size: Float, frame: Int, crumple: Float, upTo: Float, color: Color) {
    fun p(x: Float, y: Float) = Offset((256 + (x - 256) * size) * u, (200 + (y - 200) * size) * u)
    val a = p(160f + 40 * crumple, 134f - 14 * crumple)
    val b = p(352f - 30 * crumple, 130f + 40 * crumple)
    val c = p(254f + 40 * crumple, 300f - 30 * crumple)
    val stroke = Stroke(26 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val edges = Path()
    listOf(a to b, b to c, c to a).forEachIndexed { i, (from, to) -> if (upTo * 4 > i) edges.sketch(from, to, i + 11, frame, u, start = i == 0) }
    drawPath(edges, color, style = stroke)
    if (upTo * 4 > 3) {
        for (i in 1..4) {
            val f = i / 5f
            drawLine(color, a + (b - a) * f, c + (b - c) * (f * 0.9f), 14 * u, StrokeCap.Round)
        }
    }
}

// MARK: - Tube

private fun DrawScope.tube(path: Path, color: Color, width: Float, light: Float) {
    if (light < 0.98f) drawPath(path, color.copy(alpha = 0.22f), style = Stroke(width * 0.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (light <= 0.02f) return
    drawPath(path, color.copy(alpha = 0.10f * light), style = Stroke(width * 3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = 0.22f * light), style = Stroke(width * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = light), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Color.White.copy(alpha = 0.75f * light), style = Stroke(width * 0.32f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.drawTubeMark(side: Float, phase: Float, style: GulpStyle) {
    val u = side / 512f
    style.tile?.let { drawRoundRect(it, size = Size(side, side), cornerRadius = CornerRadius(116 * u)) }
    val moving = phase > 0f && phase < 1f
    // Goes out with two hiccups, comes back the same way.
    val drop = when {
        !moving || phase < 0.16f -> 1f
        phase < 0.36f -> if (sin(phase * 95f) > -0.2f) 1f - (phase - 0.16f) * 2.5f else 0.1f
        phase < 0.72f -> 0f
        phase < 0.86f -> if (sin(phase * 95f) > 0.1f) 0.8f else 0.15f
        else -> 1f
    }
    val run = if (moving) ((phase - 0.3f) / 0.4f).coerceIn(0f, 1f) else 0f
    style.tileOutline?.let {
        val w = 20 * u
        val glow = 1f + 0.8f * sin(run * 3.1416f)
        drawRoundRect(it.copy(alpha = 0.16f * glow), Offset(w * 1.6f, w * 1.6f), Size(side - 3.2f * w, side - 3.2f * w), CornerRadius(96 * u), style = Stroke(w * 2.4f))
        drawRoundRect(it, Offset(w * 1.6f, w * 1.6f), Size(side - 3.2f * w, side - 3.2f * w), CornerRadius(96 * u), style = Stroke(w * 0.8f))
    }
    val triangle = Path().apply {
        moveTo(172 * u, 140 * u)
        lineTo(340 * u, 140 * u)
        lineTo(256 * u, 286 * u)
        close()
    }
    tube(triangle, style.drop, 28 * u, drop)
    val smile = Path().apply {
        moveTo(152 * u, 340 * u)
        quadraticTo(256 * u, 424 * u, 360 * u, 340 * u)
    }
    tube(smile, style.mouth, 28 * u, 1f)
    if (run > 0f && run < 1f) {
        // The light of the drop, from the middle of the smile to both ends.
        for (way in intArrayOf(-1, 1)) {
            val t = 0.5f + way * 0.5f * run
            val x = (1 - t) * (1 - t) * 152 + 2 * (1 - t) * t * 256 + t * t * 360
            val y = (1 - t) * (1 - t) * 340 + 2 * (1 - t) * t * 424 + t * t * 340
            val r = 34 * u * (1f - abs(run - 0.5f))
            drawCircle(style.drop.copy(alpha = 0.35f), r * 2f, Offset(x * u, y * u))
            drawCircle(Color.White, r * 0.7f, Offset(x * u, y * u))
        }
    }
}
