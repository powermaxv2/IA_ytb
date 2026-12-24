package com.powermaxv2.ytdownloader.ui.tools.history

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.history.BellyPhysics
import com.powermaxv2.ytdownloader.core.history.HistoryEntry
import com.powermaxv2.ytdownloader.core.history.HistoryKind
import com.powermaxv2.ytdownloader.core.history.SavingsFacts
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.brand.GulpColors
import com.powermaxv2.ytdownloader.ui.brand.GulpStyle
import com.powermaxv2.ytdownloader.ui.brand.drawGulpMark
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import kotlin.coroutines.coroutineContext

// The Gulp logo with a belly: the brand's triangle and mouth on top, a round window below where the last files
// saved float in the liquid. Everything is one Canvas; the physics is in BellyPhysics and stops when all is still.

/** Colours of the drawing in a skin. */
class BellyLook(
    val body: Brush,
    /** Outline instead of a fill (Terminal). */
    val outline: Color?,
    val face: GulpStyle,
    val glass: Color,
    val liquid: Color,
    val foam: Color,
    val rim: Color,
    /** Files as outlines in this colour, null = filled in the colour of their kind. */
    val line: Color? = null,
) {
    companion object {
        val Classic = BellyLook(
            body = Brush.linearGradient(listOf(GulpColors.Red, GulpColors.Orange)),
            outline = null,
            face = GulpStyle.bare(Color.White, GulpColors.Ink),
            glass = GulpColors.Ink,
            liquid = GulpColors.Orange.copy(alpha = 0.30f),
            foam = GulpColors.Orange.copy(alpha = 0.75f),
            rim = Color.White.copy(alpha = 0.22f),
        )
        val Paper = BellyLook(
            body = Brush.linearGradient(listOf(GulpColors.Red, GulpColors.Orange)),
            outline = null,
            face = GulpStyle.bare(Color.White, GulpColors.Ink),
            glass = GulpColors.Cream,
            liquid = GulpColors.Orange.copy(alpha = 0.26f),
            foam = GulpColors.Orange.copy(alpha = 0.7f),
            rim = Color.White.copy(alpha = 0.7f),
        )

        fun terminal(accent: Color, background: Color) = BellyLook(
            body = Brush.linearGradient(listOf(accent.copy(alpha = 0.08f), accent.copy(alpha = 0.08f))),
            outline = accent,
            face = GulpStyle.bare(accent, accent),
            glass = background,
            liquid = accent.copy(alpha = 0.14f),
            foam = accent.copy(alpha = 0.7f),
            rim = accent.copy(alpha = 0.5f),
            line = accent,
        )
    }
}

/** Same colour for a kind in the belly and in the list. */
internal fun kindColor(kind: HistoryKind): Color = when (kind) {
    HistoryKind.PHOTO -> Color(0xFFFFA62B)
    HistoryKind.VIDEO -> Color(0xFFFF4D42)
    HistoryKind.SOUND -> Color(0xFF1FB56B)
    HistoryKind.PDF -> Color(0xFF6D6AF2)
    HistoryKind.OTHER -> Color(0xFF2E9BD6)
}

/** Draws Gulp and what is in [physics]. Keeps its paths: nothing is allocated for them at each frame. */
class BellyPainter {
    private val body = Path()
    private val window = Path()
    private val water = Path()
    private val skin = Path()
    private val glyph = Path()

    /** Where the window is, to turn a touch into the physics' units. */
    var windowRect = Rect.Zero
        private set

    /** Half width of the window for one of its half height, at this [level]. */
    fun aspect(size: Size, level: Float): Float = halfWidth(size, level) * WINDOW_W / (size.height * WINDOW_H)

    private fun halfWidth(size: Size, level: Float): Float {
        val fat = (level / SavingsFacts.MILESTONES.size).coerceIn(0f, 1.05f)
        return minOf(size.height * (0.37f + 0.27f * fat), size.width * 0.49f)
    }

    fun DrawScope.paint(physics: BellyPhysics, look: BellyLook, level: Float) {
        val h = size.height
        val cx = size.width / 2
        val top = h * 0.255f
        val round = h * 0.12f
        val wide = halfWidth(size, level)
        body.rewind()
        body.moveTo(cx - top + round, 0f)
        body.lineTo(cx + top - round, 0f)
        body.quadraticTo(cx + top, 0f, cx + top, round)
        body.cubicTo(cx + top, h * 0.36f, cx + wide, h * 0.40f, cx + wide, h * 0.69f)
        body.cubicTo(cx + wide, h * 0.90f, cx + wide * 0.78f, h, cx + wide * 0.42f, h)
        body.lineTo(cx - wide * 0.42f, h)
        body.cubicTo(cx - wide * 0.78f, h, cx - wide, h * 0.90f, cx - wide, h * 0.69f)
        body.cubicTo(cx - wide, h * 0.40f, cx - top, h * 0.36f, cx - top, round)
        body.quadraticTo(cx - top, 0f, cx - top + round, 0f)
        body.close()
        drawPath(body, look.body)
        look.outline?.let { drawPath(body, it, style = Stroke(h * 0.012f, join = StrokeJoin.Round)) }

        val side = h * 0.56f
        translate(cx - side / 2, h * 0.055f - side * 138f / 512f) { drawGulpMark(side, physics.gulp, look.face) }

        val a = wide * WINDOW_W
        val b = h * WINDOW_H
        val center = Offset(cx, h * WINDOW_Y)
        windowRect = Rect(center.x - a, center.y - b, center.x + a, center.y + b)
        window.rewind()
        window.addOval(windowRect)
        drawPath(window, look.glass)
        clipPath(window) {
            val behind = physics.radius * 0.35f
            for (f in physics.floaters) if (f.inside && f.depth > 0.5f) file(physics, f, center, b, look)
            liquid(physics, center, a, b, look, behind)
            for (f in physics.floaters.asReversed()) if (f.inside && f.depth <= 0.5f) file(physics, f, center, b, look)
        }
        drawPath(window, look.rim, style = Stroke(h * 0.014f))
        // A gleam on the glass.
        drawArc(
            look.rim,
            startAngle = 200f,
            sweepAngle = 38f,
            useCenter = false,
            topLeft = Offset(center.x - a * 0.88f, center.y - b * 0.86f),
            size = Size(a * 1.76f, b * 1.72f),
            style = Stroke(h * 0.018f, cap = StrokeCap.Round),
        )
    }

    private fun DrawScope.liquid(physics: BellyPhysics, center: Offset, a: Float, b: Float, look: BellyLook, lift: Float) {
        water.rewind()
        skin.rewind()
        val steps = 24
        for (i in 0..steps) {
            val x = -physics.aspect + 2 * physics.aspect * i / steps
            val px = center.x + a * (2f * i / steps - 1f)
            val py = center.y + physics.surfaceAt(x) * b - lift
            if (i == 0) {
                water.moveTo(px, py)
                skin.moveTo(px, py)
            } else {
                water.lineTo(px, py)
                skin.lineTo(px, py)
            }
        }
        water.lineTo(center.x + a, center.y + b)
        water.lineTo(center.x - a, center.y + b)
        water.close()
        drawPath(water, look.liquid)
        drawPath(skin, look.foam, style = Stroke(b * 0.022f))
    }

    /** A sheet with a folded corner, its sign in the middle. */
    private fun DrawScope.file(physics: BellyPhysics, f: BellyPhysics.Floater, center: Offset, unit: Float, look: BellyLook) {
        val r = physics.radius * unit
        val w = r * 1.5f
        val h = r * 1.86f
        val at = Offset(center.x + f.x * unit, center.y + f.y * unit)
        val grown = 0.35f + 0.65f * f.age
        rotate(f.angle, at) {
            scale(grown, grown, at) {
                val left = at.x - w / 2
                val top = at.y - h / 2
                val fold = w * 0.3f
                glyph.rewind()
                glyph.moveTo(left, top)
                glyph.lineTo(left + w - fold, top)
                glyph.lineTo(left + w, top + fold)
                glyph.lineTo(left + w, top + h)
                glyph.lineTo(left, top + h)
                glyph.close()
                val color = kindColor(f.kind)
                val joint = Stroke(w * 0.14f, join = StrokeJoin.Round)
                if (look.line != null) {
                    drawPath(glyph, look.glass)
                    drawPath(glyph, look.line, style = Stroke(w * 0.07f, join = StrokeJoin.Round))
                } else {
                    // Rounded by its own outline, like the logo's triangle.
                    drawPath(glyph, color)
                    drawPath(glyph, color, style = joint)
                }
                glyph.rewind()
                glyph.moveTo(left + w - fold, top)
                glyph.lineTo(left + w - fold, top + fold)
                glyph.lineTo(left + w, top + fold)
                glyph.close()
                drawPath(glyph, look.line ?: Color.White.copy(alpha = 0.45f))
                sign(f.kind, Offset(at.x, at.y + h * 0.08f), w * 0.30f, look.line ?: Color.White)
            }
        }
    }

    private fun DrawScope.sign(kind: HistoryKind, c: Offset, s: Float, color: Color) {
        glyph.rewind()
        when (kind) {
            HistoryKind.VIDEO -> {
                glyph.moveTo(c.x - s * 0.7f, c.y - s)
                glyph.lineTo(c.x + s, c.y)
                glyph.lineTo(c.x - s * 0.7f, c.y + s)
                glyph.close()
                drawPath(glyph, color)
            }
            HistoryKind.PHOTO -> {
                glyph.moveTo(c.x - s * 1.15f, c.y + s)
                glyph.lineTo(c.x - s * 0.25f, c.y - s * 0.35f)
                glyph.lineTo(c.x + s * 0.3f, c.y + s * 0.35f)
                glyph.lineTo(c.x + s * 0.6f, c.y)
                glyph.lineTo(c.x + s * 1.15f, c.y + s)
                glyph.close()
                drawPath(glyph, color)
                drawCircle(color, s * 0.27f, Offset(c.x + s * 0.55f, c.y - s * 0.7f))
            }
            HistoryKind.SOUND -> {
                drawCircle(color, s * 0.42f, Offset(c.x - s * 0.35f, c.y + s * 0.65f))
                drawLine(color, Offset(c.x - s * 0.02f, c.y + s * 0.65f), Offset(c.x - s * 0.02f, c.y - s), s * 0.22f, StrokeCap.Round)
                drawLine(color, Offset(c.x - s * 0.02f, c.y - s), Offset(c.x + s * 0.75f, c.y - s * 0.5f), s * 0.26f, StrokeCap.Round)
            }
            HistoryKind.PDF, HistoryKind.OTHER -> for (i in 0..2) {
                val y = c.y + (i - 1) * s * 0.72f
                val end = if (i == 2 || kind == HistoryKind.OTHER && i == 1) s * 0.2f else s
                drawRoundRect(color, Offset(c.x - s, y - s * 0.13f), Size(s + end, s * 0.26f), CornerRadius(s * 0.13f))
            }
        }
    }

    private companion object {
        /** The window, in shares of the body's half width and of the height. */
        const val WINDOW_W = 0.83f
        const val WINDOW_H = 0.245f
        const val WINDOW_Y = 0.705f
    }
}

/** The belly's physics, kept by the screen: scrolling away and back does not make Gulp swallow everything again. */
@Stable
class BellyState {
    val physics = BellyPhysics()
    val painter = BellyPainter()

    /** Read by the drawing only: moves at each frame while something moves. */
    var frame by mutableLongStateOf(0L)

    /** Changes when there is something to move again. */
    var stir by mutableIntStateOf(0)
}

@Composable
internal fun bellyLook(): BellyLook {
    val accent = LocalAccent.current.start
    val background = Palette.Background
    return when (LocalSkin.current) {
        Skin.CLASSIC -> BellyLook.Classic
        Skin.PAPER -> BellyLook.Paper
        Skin.TERMINAL -> remember(accent, background) { BellyLook.terminal(accent, background) }
    }
}

/** Gulp and his belly, fatter with each milestone. A touch shakes the files. */
@Composable
internal fun Belly(state: BellyState, entries: List<HistoryEntry>, level: Int, modifier: Modifier = Modifier, height: Dp = 300.dp) {
    val look = bellyLook()
    val fat = animateFloatAsState(level.toFloat(), spring(dampingRatio = 0.45f, stiffness = 120f), label = "bellyLevel")
    val latest by rememberUpdatedState(entries)
    LaunchedEffect(entries) {
        state.physics.sync(latest.take(BellyPhysics.MAX_FILES).map { it.id to it.kind })
        state.stir++
    }
    LaunchedEffect(level) {
        // The belly changes shape: the files find their place again.
        state.physics.wake()
        state.stir++
    }
    LaunchedEffect(state.stir) {
        val physics = state.physics
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            physics.settle()
            state.frame++
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        while (!physics.asleep) {
            withFrameNanos { now ->
                physics.advance((now - last) / 1e9f)
                last = now
                state.frame = now
            }
        }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = if (entries.isEmpty()) tr("Le ventre de Gulp, vide") else tr("Le ventre de Gulp, plein de tes derniers fichiers") }
            .pointerInput(state) {
                detectTapGestures { at ->
                    val rect = state.painter.windowRect
                    if (rect.height <= 0f) return@detectTapGestures
                    state.physics.poke((at.x - rect.center.x) / (rect.height / 2), (at.y - rect.center.y) / (rect.height / 2))
                    state.stir++
                }
            },
    ) {
        state.frame
        val level = fat.value
        state.physics.aspect = state.painter.aspect(size, level)
        with(state.painter) { paint(state.physics, look, level) }
    }
}

/** The picture shared when a milestone is passed: Gulp as fat as the [level], and the figure. */
object MilestoneCard {
    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    fun outputName(level: Int): String = tr("Gulp a avalé {0}.png", SavingsFacts.milestoneLabel(level))

    /** [display] and [text]: the typefaces of the brand (extra bold, semi bold). */
    fun draw(level: Int, kinds: List<HistoryKind>, display: Typeface?, text: Typeface?): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val image = bitmap.asImageBitmap()
        val painter = BellyPainter()
        val body = Size(WIDTH - 200f, 640f)
        val physics = BellyPhysics(painter.aspect(body, level.toFloat()))
        val filled = kinds.ifEmpty { HistoryKind.entries.toList() }
        physics.sync(List(11) { (it + 1L) to filled[it % filled.size] })
        physics.settle()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
            drawRect(GulpColors.Cream)
            drawCircle(GulpColors.Orange.copy(alpha = 0.14f), 640f, Offset(WIDTH / 2f, 820f))
            drawCircle(GulpColors.Orange.copy(alpha = 0.14f), 470f, Offset(WIDTH / 2f, 820f))
            translate(100f, 500f) {
                // Gulp is drawn in his own, smaller frame.
                val whole = drawContext.size
                drawContext.size = body
                with(painter) { paint(physics, BellyLook.Paper, level.toFloat()) }
                drawContext.size = whole
            }
        }
        val c = android.graphics.Canvas(bitmap)
        val ink = 0xFF2A0F0A.toInt()
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = display
            textSize = 250f
            color = 0xFFFF3B30.toInt()
            textAlign = Paint.Align.CENTER
            letterSpacing = -0.04f
        }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = text; textSize = 50f; color = ink; textAlign = Paint.Align.CENTER }
        val x = WIDTH / 2f
        c.drawText(tr("Gulp a avalé"), x, 130f, small)
        c.drawText(SavingsFacts.milestoneLabel(level), x, 345f, big)
        small.textSize = 40f
        c.drawText(tr("de poids en trop dans mes fichiers"), x, 425f, small)
        big.textSize = 64f
        big.color = ink
        c.drawText("gulp", x, 1262f, big)
        return bitmap
    }
}
