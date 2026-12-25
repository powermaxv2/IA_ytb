package com.powermaxv2.ytdownloader.ui.tools.chess

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chess.ChessClock
import com.powermaxv2.ytdownloader.core.chess.Piece
import com.powermaxv2.ytdownloader.core.chess.Side
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.LocalHaptics
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.tick
import com.powermaxv2.ytdownloader.ui.tools.timer.RoundAction
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The clock over the whole screen, the phone lying between the players. The screen stays on; leaving Gulp or going back
 * pauses the game instead of losing it.
 */
@Composable
internal fun ChessClockDialog(clock: ChessClock, onClock: (ChessClock) -> Unit, onClose: () -> Unit) {
    val current by rememberUpdatedState(clock)
    val save by rememberUpdatedState(onClock)
    fun leave() = if (current.running) save(current.pause(SystemClock.elapsedRealtime())) else onClose()
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val view = LocalView.current
        val haptics = LocalHaptics.current
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        val owner = LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) save(current.pause(SystemClock.elapsedRealtime()))
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(clock.running) {
            while (current.running) {
                now = SystemClock.elapsedRealtime()
                val checked = current.check(now)
                if (checked.fallen != null) {
                    save(checked)
                    ring()
                    break
                }
                // The tenths of the last seconds, or just often enough for the seconds to change on time.
                delay(if (current.left(current.turn!!, now) < ChessClock.HURRY_MS + 200) 50 else 100)
            }
        }
        ChessClockScreen(
            clock = clock,
            now = now,
            onPress = { side ->
                now = SystemClock.elapsedRealtime()
                val next = current.press(side, now)
                if (next !== current) {
                    view.tick(haptics)
                    save(next)
                }
            },
            onPause = {
                now = SystemClock.elapsedRealtime()
                save(if (current.running) current.pause(now) else current.resume(now))
            },
            onReset = { save(current.reset()) },
            onClose = ::leave,
            insets = WindowInsets.systemBars.asPaddingValues(),
        )
    }
}

/** Two beeps when a flag falls (nothing if the phone has no sound to give). */
private suspend fun ring() {
    val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull() ?: return
    try {
        repeat(2) {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
            delay(500)
        }
    } finally {
        tone.release()
    }
}

/** What the clock draws (stateless: also drawn by the screenshot tests). */
@Composable
internal fun ChessClockScreen(
    clock: ChessClock,
    now: Long,
    onPress: (Side) -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    insets: PaddingValues = PaddingValues(),
) {
    Column(Modifier.fillMaxSize().background(Palette.Background).padding(insets).padding(10.dp)) {
        ClockHalf(Side.TOP, clock, now, onPress, Modifier.weight(1f).graphicsLayer { rotationZ = 180f })
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundAction(Icons.Rounded.Close, tr("Fermer la pendule"), size = 48.dp, onClick = onClose)
            if (clock.started && clock.fallen == null) {
                RoundAction(if (clock.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (clock.running) tr("Pause") else tr("Reprendre"), strong = true, size = 58.dp, onClick = onPause)
            } else {
                Text(clock.pace.label, color = Palette.TextSecondary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            RoundAction(Icons.Rounded.Refresh, tr("Nouvelle partie"), size = 48.dp, onClick = onReset)
        }
        ClockHalf(Side.BOTTOM, clock, now, onPress, Modifier.weight(1f))
    }
}

@Composable
private fun ClockHalf(side: Side, clock: ChessClock, now: Long, onPress: (Side) -> Unit, modifier: Modifier) {
    val skin = LocalSkin.current
    val accent = LocalAccent.current
    val danger = Palette.Danger
    val left = clock.left(side, now)
    val mine = clock.turn == side && clock.fallen == null
    val hurry = mine && left < ChessClock.HURRY_MS
    val fallen = clock.fallen == side
    val pressing by rememberUpdatedState(onPress)

    // The colour spreads from the player's edge when their turn comes.
    val fill = remember { Animatable(if (mine) 1f else 0f) }
    LaunchedEffect(mine) { fill.animateTo(if (mine) 1f else 0f, tween(if (mine) 380 else 240, easing = FastOutSlowInEasing)) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(fallen) { if (fallen) shake.apply { snapTo(1f) }.animateTo(0f, tween(900)) }
    val beat = rememberInfiniteTransition(label = "clock").animateFloat(0f, 1f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "clockBeat")

    val ink = when {
        fallen -> Color.White
        !mine -> Palette.TextPrimary
        skin == Skin.TERMINAL -> Palette.Background
        else -> Palette.OnAccent
    }
    val status = when {
        fallen -> tr("Temps écoulé !")
        clock.fallen != null -> tr("Gagné au temps")
        !clock.started -> tr("Les noirs touchent ici pour lancer les blancs")
        clock.paused -> tr("En pause")
        mine -> tr("À toi, touche quand tu as joué")
        else -> tr("L'autre réfléchit")
    }
    val shape = RoundedCornerShape(LocalTokens.current.cardRadius)
    val text = ChessClock.text(left)
    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = sin(shake.value * 40f) * shake.value * 16.dp.toPx() }
            .clip(shape)
            .background(if (fallen) danger else Palette.Surface)
            .drawBehind {
                val p = fill.value
                if (p > 0f && !fallen) {
                    val radius = hypot(size.width, size.height) * p
                    val from = Offset(size.width / 2, size.height)
                    if (hurry) drawCircle(danger, radius, from, 0.75f + 0.25f * beat.value) else drawCircle(accent.brush, radius, from)
                }
                // What is left of the time, along the player's edge.
                val share = (left.toFloat() / clock.pace.startMs).coerceIn(0f, 1f)
                val h = 7.dp.toPx()
                drawRect(ink.copy(alpha = 0.16f), Offset(0f, size.height - h), Size(size.width, h))
                drawRect(ink.copy(alpha = 0.75f), Offset(0f, size.height - h), Size(size.width * share, h))
            }
            .semantics {
                role = Role.Button
                contentDescription = "$text. $status"
                onClick { pressing(side); true }
            }
            // On the way down, not at the release: at this pace a tenth counts.
            .pointerInput(side) {
                awaitEachGesture {
                    awaitFirstDown()
                    pressing(side)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text,
                style = TextStyle(
                    color = ink,
                    fontSize = if (text.length > 5) 68.sp else 96.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalTokens.current.display,
                    // Digits of one width: the time does not dance.
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
            )
            Text(status, color = ink.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 20.dp))
        }
        clock.white?.let { white ->
            Row(Modifier.align(Alignment.TopStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PieceIcon(Piece.KING, Modifier.padding(end = 6.dp).size(30.dp), white = white == side)
                Text(if (white == side) tr("Blancs") else tr("Noirs"), color = ink.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                clock.moves(side).let { if (it == 1) tr("1 coup") else tr("{0} coups", it) },
                color = ink.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            )
        }
    }
}
