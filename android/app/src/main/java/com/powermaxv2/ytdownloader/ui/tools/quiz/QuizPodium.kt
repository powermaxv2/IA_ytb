package com.powermaxv2.ytdownloader.ui.tools.quiz

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.quiz.QuizGame
import com.powermaxv2.ytdownloader.core.quiz.QuizRank
import com.powermaxv2.ytdownloader.core.quiz.QuizWords
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.chat.Crown
import com.powermaxv2.ytdownloader.ui.tools.chat.Gold
import com.powermaxv2.ytdownloader.ui.tools.chat.personColor
import com.powermaxv2.ytdownloader.ui.tools.chat.popIn
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

// The end of the game: the podium rises (third, second, then first), the crown drops, confetti falls once.

/** When the first place is up, in ms: the crown and the confetti wait for it. */
private const val WINNER_AT = 1_150

@Composable
internal fun PodiumStep(game: QuizGame, exporting: Boolean, saved: SavedFile?, actions: QuizActions) {
    val ranking = remember(game) { game.ranking }
    val title = QuizWords.title(ranking, game.total)
    Box(
        Modifier
            .fillMaxWidth()
            .toolCard(),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (isTerminal) title.uppercase() else title,
                color = Palette.TextPrimary,
                fontSize = 26.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
                textAlign = TextAlign.Center,
                modifier = Modifier.popIn(if (ranking.size == 1) 100 else WINNER_AT + 100),
            )
            if (ranking.size == 1) Solo(ranking[0], game.total) else Podium(ranking)
        }
        Confetti(Modifier.matchParentSize(), delayMs = if (ranking.size == 1) 300 else WINNER_AT)
    }
    if (ranking.size > 3) {
        Column(
            Modifier
                .fillMaxWidth()
                .staggeredEntrance(1, baseDelay = 1_300)
                .toolCard()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BlockLabel(tr("La suite du classement"))
            ranking.drop(3).forEach { RankRow(it) }
        }
    }
    QuizWords.forfeit(game.losers)?.let { text ->
        Row(
            Modifier
                .fillMaxWidth()
                .staggeredEntrance(4, baseDelay = 1_300)
                .toolCard()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocalCafe, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, color = Palette.TextPrimary, fontSize = 14.5.sp, lineHeight = 20.sp)
        }
    }
    MainButton(tr("Rejouer"), icon = Icons.Rounded.Refresh, modifier = Modifier.staggeredEntrance(6, baseDelay = 1_300), onClick = actions.onStart)
    SideButton(
        if (exporting) tr("Préparation de l'image…") else tr("Partager le classement"),
        Icons.Rounded.Share,
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(7, baseDelay = 1_300),
        onClick = actions.onShare,
    )
    saved?.let { SendTo(listOf(it)) }
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(8, baseDelay = 1_300),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SideButton(tr("Réglages"), Icons.Rounded.Tune, Modifier.weight(1f), onClick = actions.onSetup)
        SideButton(tr("Terminer"), Icons.Rounded.Close, Modifier.weight(1f), onClick = actions.onClear)
    }
}

@Composable
private fun Solo(entry: QuizRank, total: Int) {
    val player = entry.player
    Spacer(Modifier.height(18.dp))
    PlayerDot(player.name, player.index, Modifier.popIn(350), size = 76.dp)
    Spacer(Modifier.height(10.dp))
    Text(player.name, color = Palette.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    val word = when {
        player.right == total -> tr("Sans faute. Tu les connais par cœur.")
        player.right * 2 >= total -> tr("Tu les connais bien.")
        else -> tr("Relis un peu tes messages !")
    }
    Text(
        tr("{0} · meilleure série : {1}", QuizWords.points(player.score), player.best),
        color = Palette.TextSecondary,
        fontSize = 13.5.sp,
    )
    Spacer(Modifier.height(6.dp))
    Text(word, color = Palette.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center)
}

private fun stepHeight(rank: Int): Dp = when (rank) {
    1 -> 140.dp
    2 -> 100.dp
    else -> 70.dp
}

/** Second, first, third; players with the same score stand at the same height. */
@Composable
private fun Podium(ranking: List<QuizRank>) {
    val top = ranking.take(3)
    val places = if (top.size == 2) listOf(1, 0) else listOf(1, 0, 2)
    val delays = mapOf(2 to 100, 1 to 450, 0 to 850)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        places.forEach { place ->
            val entry = top[place]
            val delayMs = delays.getValue(place)
            Column(Modifier.weight(1f, fill = false).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.TopCenter) {
                    PlayerDot(entry.player.name, entry.player.index, Modifier.popIn(delayMs + 300), size = 56.dp)
                    if (entry.rank == 1 && entry.player.score > 0) {
                        Crown(
                            Modifier
                                .offset(y = (-27).dp)
                                .size(width = 36.dp, height = 24.dp),
                            delayMs = WINNER_AT + 200,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    entry.player.name,
                    color = Palette.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(QuizWords.points(entry.player.score), color = Palette.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                PodiumBlock(entry.rank, delayMs)
            }
        }
    }
}

/** The block comes up from the floor: it slides inside its clipped place, nothing is laid out again. */
@Composable
private fun PodiumBlock(rank: Int, delayMs: Int) {
    val skin = LocalSkin.current
    val accent = LocalAccent.current
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        rise.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 170f))
    }
    val shape = if (skin == Skin.TERMINAL) RoundedCornerShape(2.dp) else RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    val first = rank == 1
    val fill = when (skin) {
        Skin.CLASSIC -> accent.tint(if (first) 0.38f else 0.17f)
        Skin.PAPER -> if (first) accent.start else Palette.TextPrimary.copy(alpha = 0.09f)
        Skin.TERMINAL -> accent.start.copy(alpha = if (first) 0.24f else 0.08f)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(stepHeight(rank))
            .clip(shape),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = (1f - rise.value).coerceAtLeast(0f) * size.height }
                .clip(shape)
                .background(fill)
                .then(if (skin == Skin.TERMINAL) Modifier.border(1.dp, accent.start, shape) else Modifier)
                .padding(top = 10.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                if (skin == Skin.TERMINAL) "#$rank" else "$rank",
                color = if (skin == Skin.PAPER && first) Palette.OnAccent else accent.start,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
            )
        }
    }
}

@Composable
private fun RankRow(entry: QuizRank) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${entry.rank}", color = Palette.TextSecondary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(26.dp))
        PlayerDot(entry.player.name, entry.player.index, size = 34.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            entry.player.name,
            color = Palette.TextPrimary,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(QuizWords.points(entry.player.score), color = Palette.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private class Scrap(val x: Float, val start: Float, val speed: Float, val sway: Float, val spin: Float, val size: Float, val color: Int)

private const val CONFETTI_MS = 2_800

/** Sixty paper scraps falling once over the podium, then nothing is drawn any more. */
@Composable
private fun Confetti(modifier: Modifier, delayMs: Int) {
    val scraps = remember {
        val r = Random(7)
        List(60) {
            Scrap(r.nextFloat(), r.nextFloat() * 0.35f, 1f + r.nextFloat() * 0.8f, r.nextFloat() * 6f, 200f + r.nextFloat() * 500f, 5f + r.nextFloat() * 5f, it)
        }
    }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        time.animateTo(1f, tween(CONFETTI_MS, easing = LinearEasing))
    }
    val accent = LocalAccent.current
    val colors = listOf(accent.start, accent.end, Gold, personColor(0), personColor(2), personColor(4))
    Canvas(modifier) {
        val t = time.value
        if (t <= 0f || t >= 1f) return@Canvas
        for (s in scraps) {
            val p = (t - s.start) / (1f - s.start) * s.speed
            if (p <= 0f || p >= 1.1f) continue
            val side = s.size.dp.toPx()
            val x = s.x * size.width + sin(p * 7f + s.sway) * 14.dp.toPx()
            val y = -side + p * (size.height + 2 * side)
            val fade = ((1f - t) * 5f).coerceIn(0f, 1f)
            rotate(p * s.spin, Offset(x, y)) {
                drawRect(colors[s.color % colors.size], Offset(x - side / 2, y - side / 4), Size(side, side / 2), alpha = fade)
            }
        }
    }
}
