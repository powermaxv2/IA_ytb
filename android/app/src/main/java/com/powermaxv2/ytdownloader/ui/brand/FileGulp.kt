package com.powermaxv2.ytdownloader.ui.brand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.Palette
import kotlin.math.PI
import kotlin.math.sin

private const val GULP_MS = 1500

/**
 * "La vraie gorgée", at the end of a tool: the logo swallows a grey sheet, swells, and gives it back in [color];
 * then [done] takes the place. Played once, also across a rotation.
 */
@Composable
fun FileGulp(modifier: Modifier, color: Color, done: @Composable BoxScope.() -> Unit) {
    var swallowed by rememberSaveable { mutableStateOf(false) }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (swallowed) return@LaunchedEffect
        time.animateTo(1f, tween(GULP_MS, easing = LinearEasing))
        swallowed = true
    }
    val style = if (LocalSkin.current == Skin.TERMINAL) GulpStyle.outline(color) else GulpStyle.Brand
    val sheet = Palette.TextTertiary
    val line = Palette.Surface
    Box(modifier, contentAlignment = Alignment.Center) {
        if (swallowed) done() else Canvas(Modifier.matchParentSize()) { drawFileGulp(time.value, style, sheet, color, line) }
    }
}

/** One frame at [t] (0..1): the sheet falls in (to 0.4), the logo swells (to 0.65), the new sheet springs out. */
internal fun DrawScope.drawFileGulp(t: Float, style: GulpStyle, before: Color, after: Color, line: Color) {
    val side = size.minDimension
    val mark = side * 0.54f
    val top = side * 0.44f
    val fall = part(t, 0f, 0.4f)
    val swell = sin(part(t, 0.34f, 0.7f) * PI.toFloat())
    val rise = part(t, 0.64f, 1f)
    val exit = part(t, 0.86f, 1f)
    val sheet = Size(side * 0.26f, side * 0.33f)
    // Out of the logo, or into it: what is under its top edge is inside, so not drawn.
    clipRect(-side, -side, side * 2, top + mark * 0.1f) {
        if (fall < 1f) {
            val y = -sheet.height + (top + mark * 0.1f + sheet.height) * fall * fall
            drawSheet(Offset(center.x, y + sheet.height / 2), sheet, tilt = -14f * (1 - fall), before, line)
        }
        if (rise > 0f) {
            val back = 1 - (1 - rise) * (1 - rise)
            val y = top + mark * 0.1f - (top + mark * 0.1f - side * 0.02f) * back
            drawSheet(Offset(center.x, y + sheet.height / 2), sheet, tilt = 8f * sin(rise * PI.toFloat()), after, line)
        }
    }
    val grow = (1f + 0.1f * swell) * (1f - exit)
    translate(center.x - mark / 2, top) {
        scale(grow * (1f + 0.05f * swell), grow, pivot = Offset(mark / 2, mark / 2)) {
            // The logo's own gulp, timed on the sheet.
            drawGulpMark(mark, part(t, 0.12f, 0.8f), style)
        }
    }
}

private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

/** A sheet with a folded corner and three lines, around [middle]. */
private fun DrawScope.drawSheet(middle: Offset, size: Size, tilt: Float, color: Color, line: Color) {
    rotate(tilt, middle) {
        translate(middle.x - size.width / 2, middle.y - size.height / 2) {
            val fold = size.width * 0.3f
            val page = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width - fold, 0f)
                lineTo(size.width, fold)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(page, color)
            repeat(3) { i ->
                val y = size.height * (0.42f + 0.19f * i)
                drawLine(line, Offset(size.width * 0.2f, y), Offset(size.width * (if (i == 2) 0.55f else 0.8f), y), size.width * 0.08f, StrokeCap.Round)
            }
        }
    }
}
