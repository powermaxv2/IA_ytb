package com.powermaxv2.ytdownloader.ui.skin

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import kotlin.math.floor
import kotlin.math.pow

// Backgrounds of the interfaces to collect. What does not move is painted once in its own layer; the clocks are only
// read while drawing.

/** What never moves, kept as a picture by the phone. */
private fun Modifier.still(draw: DrawScope.() -> Unit): Modifier =
    fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache { onDrawBehind(draw) }

/** Rows of a cloud: first square, width. */
private val Cloud = listOf(3 to 4, 1 to 8, 0 to 11, 0 to 12)

/** Pixel: the dots of the screen, and square clouds that move one notch at a time. */
@Composable
internal fun PixelBackground(modifier: Modifier = Modifier) {
    val base = Palette.Background
    val ink = Palette.TextPrimary
    val clock = rememberInfiniteTransition(label = "pixel").animateFloat(0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "pixelClouds")
    Box(modifier.fillMaxSize().clipToBounds()) {
        Spacer(
            Modifier.still {
                drawRect(base)
                val step = 4.dp.toPx()
                val line = ink.copy(alpha = 0.035f)
                var y = 0f
                while (y < size.height) {
                    drawRect(line, Offset(0f, y), Size(size.width, 1.dp.toPx()))
                    y += step
                }
                var x = 0f
                while (x < size.width) {
                    drawRect(line, Offset(x, 0f), Size(1.dp.toPx(), size.height))
                    x += step
                }
            },
        )
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val c = 8.dp.toPx()
                val span = size.width + 14 * c
                repeat(3) { i ->
                    val at = (clock.value * (i + 1) + i * 0.37f) % 1f
                    val x = floor(at * span / c) * c - 13 * c
                    val y = size.height * (0.14f + 0.31f * i)
                    Cloud.forEachIndexed { row, (from, width) -> drawRect(ink.copy(alpha = 0.05f), Offset(x + from * c, y + row * c), Size(width * c, c)) }
                }
            },
        )
    }
}

/** Carnet: ruled lines, the red margin, and the holes of the binding. */
@Composable
internal fun NotebookBackground(modifier: Modifier = Modifier) {
    val base = Palette.Background
    val margin = LocalAccent.current.start.copy(alpha = 0.35f)
    val rule = Color(0xFF6C9BD9).copy(alpha = 0.28f)
    val hole = Palette.TextPrimary.copy(alpha = 0.09f)
    Spacer(
        modifier.still {
            drawRect(base)
            val step = 28.dp.toPx()
            var y = step * 3
            while (y < size.height) {
                drawLine(rule, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                y += step
            }
            drawLine(margin, Offset(12.dp.toPx(), 0f), Offset(12.dp.toPx(), size.height), 1.5.dp.toPx())
            for (f in listOf(0.18f, 0.5f, 0.82f)) drawCircle(hole, 4.dp.toPx(), Offset(5.dp.toPx(), size.height * f))
        },
    )
}

/** Néon: two halos, and at the bottom a grid that runs towards you. */
@Composable
internal fun NeonBackground(modifier: Modifier = Modifier) {
    val base = Palette.Background
    val accent = LocalAccent.current
    val clock = rememberInfiniteTransition(label = "neon").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = LinearEasing)), label = "neonGrid")
    Box(modifier.fillMaxSize().clipToBounds()) {
        Spacer(
            Modifier.still {
                drawRect(base)
                val w = size.width.coerceAtLeast(1f)
                drawCircle(Brush.radialGradient(listOf(accent.start.copy(alpha = 0.24f), Color.Transparent), Offset(w * 0.15f, 0f), w * 0.9f), w * 0.9f, Offset(w * 0.15f, 0f))
                drawCircle(Brush.radialGradient(listOf(accent.end.copy(alpha = 0.16f), Color.Transparent), Offset(w, size.height * 0.3f), w * 0.8f), w * 0.8f, Offset(w, size.height * 0.3f))
                val horizon = size.height * HORIZON
                // Lines that meet at the horizon.
                for (i in -9..9) {
                    val x = size.width / 2 + i * size.width * 0.045f
                    val foot = size.width / 2 + i * size.width * 0.3f
                    drawLine(Brush.verticalGradient(listOf(Color.Transparent, accent.start.copy(alpha = 0.26f)), horizon, size.height), Offset(x, horizon), Offset(foot, size.height), 1.dp.toPx())
                }
            },
        )
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val horizon = size.height * HORIZON
                val depth = size.height - horizon
                repeat(8) { i ->
                    val at = ((i + clock.value) / 8f).pow(2.4f)
                    drawLine(accent.start.copy(alpha = 0.3f * at), Offset(0f, horizon + depth * at), Offset(size.width, horizon + depth * at), 1.dp.toPx() * (0.6f + at))
                }
            },
        )
    }
}

private const val HORIZON = 0.72f

/** Pour mamie: nothing behind the buttons. */
@Composable
internal fun PlainBackground(modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxSize().background(Palette.Background))
}
