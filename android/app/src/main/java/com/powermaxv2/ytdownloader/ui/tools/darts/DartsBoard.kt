package com.powermaxv2.ytdownloader.ui.tools.darts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.darts.Dart
import com.powermaxv2.ytdownloader.core.darts.DartBoard
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Where a dart was put on the board (1 = the edge of the doubles), and what it scored. */
data class Landed(val x: Float, val y: Float, val dart: Dart)

/** The radius of the doubles in half the width; the numbers are written around. */
private const val RIM = 0.86f

private class BoardColors(val dark: Color, val light: Color, val red: Color, val green: Color, val wire: Color, val edge: Color, val number: Color)

@Composable
private fun boardColors(): BoardColors {
    val accent = LocalAccent.current.start
    return when (LocalSkin.current) {
        Skin.CLASSIC -> BoardColors(Color(0xFF1E1B1A), Color(0xFFEBDCBF), Color(0xFFD93A30), Color(0xFF1F9254), Color(0x66C9C2B8), Color(0xFF100E0E), Color(0xFFF3ECE0))
        Skin.PAPER -> BoardColors(Color(0xFF35302B), Color(0xFFF4E9D5), Color(0xFFCB4335), Color(0xFF2F8F5B), Color(0x55877B6C), Color(0xFF221E1B), Color(0xFFF7F0E4))
        // Opaque tints of the accent: the slices are laid over one another.
        Skin.TERMINAL -> Palette.Background.let { back ->
            fun tint(alpha: Float) = accent.copy(alpha = alpha).compositeOver(back)
            BoardColors(tint(0.08f), tint(0.26f), tint(0.85f), tint(0.55f), back, Color.Transparent, accent)
        }
    }
}

/**
 * The dartboard: a touch counts the dart where it fell. The darts of the turn stay planted, the last one lands with a ring
 * and lights its sector.
 */
@Composable
internal fun DartsBoardView(landed: List<Landed>, enabled: Boolean, onDart: (Landed) -> Unit, modifier: Modifier = Modifier) {
    val colors = boardColors()
    val accent = LocalAccent.current.start
    val measurer = rememberTextMeasurer(20)
    val display = LocalTokens.current.display
    val throwing by rememberUpdatedState(onDart)
    val label = tr("Cible : touche l'endroit où la fléchette s'est plantée")
    val land = remember { Animatable(1f) }
    val last = landed.lastOrNull()
    LaunchedEffect(landed.size, last) {
        if (last != null) {
            land.snapTo(0f)
            land.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .semantics { contentDescription = label }
            .pointerInput(enabled) {
                if (enabled) {
                    detectTapGestures { p ->
                        val r = min(size.width, size.height) / 2f * RIM
                        val x = (p.x - size.width / 2f) / r
                        val y = (p.y - size.height / 2f) / r
                        // Around the board there are only the numbers: a miss has its own button.
                        if (x * x + y * y <= 1f) throwing(Landed(x, y, DartBoard.at(x, y)))
                    }
                }
            }
            .drawWithCache {
                val radius = size.minDimension / 2 * RIM
                val style = TextStyle(color = colors.number, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = display)
                val numbers = DartBoard.order.map { measurer.measure("$it", style) }
                onDrawBehind {
                    drawCircle(colors.edge, size.minDimension / 2)
                    DartBoard.order.indices.forEach { i ->
                        val even = i % 2 == 0
                        ring(i, 1f, radius, if (even) colors.red else colors.green)
                        ring(i, DartBoard.DOUBLE_IN, radius, if (even) colors.dark else colors.light)
                        ring(i, DartBoard.TRIPLE_OUT, radius, if (even) colors.red else colors.green)
                        ring(i, DartBoard.TRIPLE_IN, radius, if (even) colors.dark else colors.light)
                    }
                    listOf(1f, DartBoard.DOUBLE_IN, DartBoard.TRIPLE_OUT, DartBoard.TRIPLE_IN).forEach { drawCircle(colors.wire, radius * it, style = Stroke(1.dp.toPx())) }
                    drawCircle(colors.green, radius * DartBoard.OUTER_BULL)
                    drawCircle(colors.red, radius * DartBoard.BULL)
                    drawCircle(colors.wire, radius * DartBoard.OUTER_BULL, style = Stroke(1.dp.toPx()))
                    numbers.forEachIndexed { i, text ->
                        val a = i * PI / 10
                        val r = (radius + size.minDimension / 2) / 2
                        drawText(text, topLeft = center + Offset((sin(a) * r).toFloat() - text.size.width / 2f, (-cos(a) * r).toFloat() - text.size.height / 2f))
                    }
                }
            }
            .drawBehind {
                val radius = size.minDimension / 2 * RIM
                val p = land.value
                landed.forEachIndexed { i, dart ->
                    val fresh = i == landed.lastIndex
                    val at = center + Offset(dart.x * radius, dart.y * radius)
                    if (fresh && p < 1f) {
                        if (dart.dart.sector in 1..20) ring(DartBoard.order.indexOf(dart.dart.sector), 1f, radius, Color.White.copy(alpha = 0.45f * (1 - p)))
                        drawCircle(accent.copy(alpha = 1 - p), 44.dp.toPx() * p, at, style = Stroke(3.dp.toPx()))
                    }
                    // The dart comes from the front: big, then planted.
                    val size = if (fresh) 1f + 2.4f * (1 - p) * (1 - p) else 1f
                    drawCircle(Color.Black.copy(alpha = 0.35f), 8.5.dp.toPx() * size, at + Offset(1.5.dp.toPx(), 2.5.dp.toPx()))
                    drawCircle(Color.White, 8.dp.toPx() * size, at)
                    drawCircle(accent, 5.dp.toPx() * size, at)
                }
            },
    )
}

/** The slice of the number at place [i], from the centre to [share] of the radius. */
private fun DrawScope.ring(i: Int, share: Float, radius: Float, color: Color) {
    val r = radius * share
    drawArc(color, i * 18f - 99f, 18f, true, center - Offset(r, r), Size(r * 2, r * 2))
}
