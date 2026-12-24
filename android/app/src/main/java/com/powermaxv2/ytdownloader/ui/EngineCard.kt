package com.powermaxv2.ytdownloader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.engine.EnginePack
import com.powermaxv2.ytdownloader.core.engine.PackState
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.brand.GulpMark
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// The installation card: a tool asked for an engine that is not on the phone yet (core/engine). It slides over the
// screen, shows Gulp swallowing the engine piece by piece, and goes away once the tool can carry on.

/** The card for [state], over whatever screen shows. */
@Composable
fun EngineCardHost(state: PackState?, onAccept: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    // Kept while the card slides away.
    var last by remember { mutableStateOf<PackState?>(null) }
    if (state != null && state != last) last = state
    AnimatedVisibility(
        visible = state != null,
        enter = slideInVertically(spring(dampingRatio = 0.75f, stiffness = 320f)) { it } + fadeIn(),
        exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(220)),
        modifier = modifier,
    ) {
        last?.let { EngineCard(it, onAccept, onLater) }
    }
}

@Composable
fun EngineCard(state: PackState, onAccept: () -> Unit, onLater: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val working = state as? PackState.Working
    // Bytes come many times a second: read while drawing only.
    val progress = animateFloatAsState(working?.fraction ?: 0f, tween(300, easing = LinearEasing), label = "engineProgress")
    Column(
        Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .shadow(24.dp, RoundedCornerShape(LocalTokens.current.cardRadius))
            .toolCard()
            // A touch on the card does not reach the screen under it.
            .pointerInput(Unit) { detectTapGestures { } }
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            EngineMeal(running = working != null)
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val title = engineTitle(state)
                Text(if (terminal) title.uppercase() else title, color = Palette.TextPrimary, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                Text(engineDetail(state), color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (working != null) {
            val accent = LocalAccent.current
            val rail = Palette.TextPrimary.copy(alpha = 0.12f)
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val r = CornerRadius(if (terminal) 0f else size.height / 2)
                drawRoundRect(rail, size = size, cornerRadius = r)
                val w = size.width * progress.value
                if (w > 0f) drawRoundRect(accent.horizontal(), size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
            }
        }
        when (state) {
            is PackState.Asking -> MainButton(tr("Installer"), icon = Icons.Rounded.Download, subtitle = tr("{0} Mo, une seule fois", megabytes(state.bytes)), onClick = onAccept)
            is PackState.Failed -> MainButton(tr("Reprendre"), icon = Icons.Rounded.Refresh, onClick = onAccept)
            is PackState.Working -> Unit
        }
        if (working?.unpacking != true) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { MiniAction(tr("Plus tard"), Icons.Rounded.Close, onClick = onLater) }
        }
    }
}

internal fun engineTitle(state: PackState): String = when (state) {
    is PackState.Asking -> tr("Il me manque un moteur")
    is PackState.Working -> if (state.unpacking) tr("Je digère…") else tr("J'avale le moteur")
    is PackState.Failed -> tr("Je n'ai pas tout avalé")
}

internal fun engineDetail(state: PackState): String = when (state) {
    is PackState.Asking -> tr("Cet outil a besoin du {0}. Tu es en données mobiles : tu peux aussi attendre le Wi-Fi.", names(state.packs))
    is PackState.Working ->
        if (state.unpacking) tr("Encore quelques secondes, puis l'outil démarre tout seul.")
        else tr("{0} Mo sur {1}. Une seule fois, ensuite tout marche sans réseau.", megabytes(state.done), megabytes(state.total))
    is PackState.Failed -> state.message
}

private fun names(packs: List<EnginePack>) = packs.joinToString(tr(" et du ")) { it.title }

private fun megabytes(bytes: Long): Long = (bytes + 500_000) / 1_000_000

/** Pieces of the engine on their way into Gulp. */
@Composable
private fun EngineMeal(running: Boolean) {
    val transition = rememberInfiniteTransition(label = "engineMeal")
    val time = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing)), label = "engineBelt")
    EngineMealDrawing(running) { time.value }
}

/** The same at the moment [at] of its loop (0 to 1), read while drawing only. */
@Composable
internal fun EngineMealDrawing(running: Boolean, at: () -> Float) {
    val color = LocalAccent.current.start
    Box(Modifier.width(96.dp).height(60.dp)) {
        Canvas(Modifier.matchParentSize()) {
            repeat(PIECES) { i -> piece(i, if (running) (at() + i.toFloat() / PIECES) % 1f else i * 0.36f, color, running) }
        }
        GulpMark(48.dp, Modifier.align(Alignment.CenterEnd), loop = running)
    }
}

private const val PIECES = 3

/** Piece [i] (a gear, a bolt, a block) at [t] of its way: it hops to the right, shrinks and disappears in the mouth. */
private fun DrawScope.piece(i: Int, t: Float, color: Color, running: Boolean) {
    val end = size.width - 40.dp.toPx()
    val x = 8.dp.toPx() + (end - 8.dp.toPx()) * t
    val y = size.height * 0.62f - if (running) abs(sin(t * PI * 2)).toFloat() * 14.dp.toPx() else 0f
    val s = 15.dp.toPx() * if (running) (1f - t * t * 0.55f) else 0.62f
    val tint = color.copy(alpha = if (running) ((1f - t) * 5f).coerceIn(0f, 1f) * (t * 8f).coerceIn(0f, 1f) else 0.55f)
    val c = Offset(x, y)
    rotate(if (running) t * 270f else 0f, c) {
        when (i % 3) {
            0 -> {
                repeat(4) { n -> rotate(n * 45f, c) { drawRect(tint, Offset(x - s * 0.13f, y - s * 0.62f), Size(s * 0.26f, s * 1.24f)) } }
                drawCircle(tint, s * 0.42f, c)
            }
            1 -> drawRoundRect(tint, Offset(x - s / 2, y - s / 2), Size(s, s), CornerRadius(s * 0.22f))
            else -> {
                drawRoundRect(tint, Offset(x - s * 0.5f, y - s * 0.5f), Size(s, s * 0.36f), CornerRadius(s * 0.1f))
                drawRect(tint, Offset(x - s * 0.17f, y - s * 0.16f), Size(s * 0.34f, s * 0.66f))
            }
        }
    }
}
