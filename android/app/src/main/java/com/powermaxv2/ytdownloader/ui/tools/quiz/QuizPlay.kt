package com.powermaxv2.ytdownloader.ui.tools.quiz

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.quiz.QuizGame
import com.powermaxv2.ytdownloader.core.quiz.QuizKind
import com.powermaxv2.ytdownloader.core.quiz.QuizQuestion
import com.powermaxv2.ytdownloader.core.quiz.QuizStage
import com.powermaxv2.ytdownloader.core.quiz.QuizTimer
import com.powermaxv2.ytdownloader.core.quiz.QuizVerdict
import com.powermaxv2.ytdownloader.core.quiz.QuizWords
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.SuccessBurst
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shakeOnAppear
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.chat.popIn
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import kotlinx.coroutines.delay

// The game itself: the hidden card while the phone changes hands, the card that turns over, the answers, the
// reveal. Animated values are only read while drawing; the hidden side never holds the question.

/** Touches on the answers are ignored while the card turns over. */
private const val ARM_MS = 500L

@Composable
internal fun GameStep(game: QuizGame, timer: QuizTimer, deadline: Long, actions: QuizActions) {
    Scoreboard(game)
    // A new card for each turn, and for the question that replaces a skipped one.
    key(game.turn, game.current.id) {
        TurnCard(game)
        // The first answer lands where "montre la carte" was: a double touch must not answer.
        var armed by remember { mutableStateOf(false) }
        LaunchedEffect(game.stage) {
            if (game.stage == QuizStage.QUESTION) {
                delay(ARM_MS)
                armed = true
            }
        }
        if (timer != QuizTimer.NONE && game.stage == QuizStage.QUESTION && deadline > 0) TimerBar(deadline, timer)
        when (game.stage) {
            QuizStage.PASS -> MainButton(
                if (game.players.size == 1) tr("Voir la question") else tr("C'est moi, montre la carte"),
                icon = Icons.Rounded.Visibility,
                modifier = Modifier.staggeredEntrance(2, baseDelay = 200),
                onClick = actions.onShow,
            )
            QuizStage.QUESTION, QuizStage.REVEAL -> {
                val verdict = game.verdict
                if (verdict != null) VerdictCard(game, verdict)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    game.current.choices.forEachIndexed { i, choice ->
                        ChoiceRow(choice, i, game.current, verdict) { if (armed) actions.onAnswer(i) }
                    }
                }
                if (verdict != null) {
                    MainButton(
                        when {
                            game.isLast || game.queue.isEmpty() -> tr("Voir le classement")
                            game.players.size == 1 -> tr("Question suivante")
                            else -> tr("Au tour de {0}", game.nextPlayer.name)
                        },
                        icon = if (game.isLast) Icons.Rounded.EmojiEvents else Icons.Rounded.SkipNext,
                        modifier = Modifier.staggeredEntrance(4, baseDelay = 300),
                        onClick = actions.onNext,
                    )
                } else {
                    SideButton(
                        tr("Passer cette question"),
                        Icons.Rounded.SkipNext,
                        Modifier
                            .fillMaxWidth()
                            .staggeredEntrance(8, baseDelay = 300),
                        onClick = actions.onSkip,
                    )
                }
            }
            QuizStage.OVER -> Unit
        }
    }
    StopAction(game.turn, actions.onStop)
}

/** Two touches: a game is not lost to a stray thumb. */
@Composable
private fun StopAction(turn: Int, onStop: () -> Unit) {
    var sure by remember(turn) { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(3_000)
            sure = false
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextAction(
            if (sure) tr("Touche encore pour arrêter") else tr("Arrêter la partie"),
            onClick = { if (sure) onStop() else sure = true },
            color = if (sure) Palette.Danger else Palette.TextSecondary,
        )
    }
}

// MARK: - Score

/** Where the game is, and who plays: points and streak. */
@Composable
private fun Scoreboard(game: QuizGame) {
    val player = game.player
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TurnDots(game)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            key(player.index) { PlayerDot(player.name, player.index, Modifier.popIn(0), size = 36.dp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(player.name, color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    tr("Question {0} sur {1}", game.turn + 1, game.total),
                    color = Palette.TextSecondary,
                    fontSize = 12.5.sp,
                )
            }
            if (player.streak >= 2) {
                key(player.streak) {
                    Row(Modifier.popIn(120), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.LocalFireDepartment,
                            contentDescription = tr("Série de bonnes réponses"),
                            tint = LocalAccent.current.end,
                            modifier = Modifier.size(22.dp),
                        )
                        Text("${player.streak}", color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Spacer(Modifier.width(14.dp))
            }
            key(player.index, player.score) {
                Text(
                    QuizWords.points(player.score),
                    color = LocalAccent.current.start,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalTokens.current.display,
                    modifier = Modifier.popIn(0),
                )
            }
        }
    }
}

/** One segment per question; the current one fills in. */
@Composable
private fun TurnDots(game: QuizGame) {
    val done = game.turn + if (game.stage == QuizStage.REVEAL) 1 else 0
    val fill = remember { Animatable(done.toFloat()) }
    LaunchedEffect(done) { fill.animateTo(done.toFloat(), spring(dampingRatio = 0.7f, stiffness = 200f)) }
    val track = Palette.TextPrimary.copy(alpha = 0.12f)
    val brush = LocalAccent.current.horizontal()
    val round = !isTerminal
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .drawBehind {
                val gap = 4.dp.toPx()
                val w = (size.width - gap * (game.total - 1)) / game.total
                val radius = CornerRadius(if (round) size.height / 2 else 0f)
                for (i in 0 until game.total) {
                    val at = Offset(i * (w + gap), 0f)
                    drawRoundRect(track, at, Size(w, size.height), radius)
                    val part = (fill.value - i).coerceIn(0f, 1f)
                    if (part > 0f) drawRoundRect(brush, at, Size(w * part, size.height), radius)
                }
            },
    )
}

// MARK: - Card

/** The card: "Passe le téléphone à Léa" on its back; it turns over once Léa says so. */
@Composable
private fun TurnCard(game: QuizGame) {
    val shown = game.stage != QuizStage.PASS
    val turn = remember { Animatable(0f) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 240f)) }
    LaunchedEffect(shown) { if (shown) turn.animateTo(180f, spring(dampingRatio = 0.72f, stiffness = 110f)) }
    // One recomposition, when the card is seen edge-on.
    val front by remember { derivedStateOf { turn.value > 90f } }
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val p = enter.value
                alpha = p.coerceIn(0f, 1f)
                translationX = (1f - p) * 90.dp.toPx()
                rotationZ = (1f - p) * 7f
                // Past the edge the front is drawn: turned by another half turn so that it is not mirrored.
                rotationY = if (turn.value > 90f) turn.value - 180f else turn.value
                cameraDistance = 14f * density
            },
    ) {
        if (front) CardFront(game.current, game.stage) else CardBack(game)
    }
}

private val CardHeight = 236.dp

@Composable
private fun CardBack(game: QuizGame) {
    val skin = LocalSkin.current
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.cardRadius)
    val ink = if (skin == Skin.TERMINAL) accent.start else Palette.OnAccent
    val solo = game.players.size == 1
    val display = LocalTokens.current.display
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = CardHeight)
            .clip(shape)
            .then(if (skin == Skin.TERMINAL) Modifier.background(Palette.Surface).border(1.dp, accent.start, shape) else Modifier.background(accent.brush)),
        contentAlignment = Alignment.Center,
    ) {
        // Big faint question marks, as on the back of a playing card.
        Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            listOf(-14f, 12f).forEach { tilt ->
                Text(
                    "?",
                    color = ink.copy(alpha = 0.13f),
                    fontSize = 190.sp,
                    lineHeight = 200.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = display,
                    modifier = Modifier
                        .clearAndSetSemantics { }
                        .graphicsLayer { rotationZ = tilt },
                )
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = ink, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                if (solo) tr("À toi de jouer") else tr("Passe le téléphone à"),
                color = ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                game.player.name,
                color = ink,
                fontSize = 40.sp,
                lineHeight = 46.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = display,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!solo) {
                Spacer(Modifier.height(6.dp))
                Text(tr("Les autres ne regardent pas !"), color = ink.copy(alpha = 0.85f), fontSize = 13.5.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun CardFront(question: QuizQuestion, stage: QuizStage) {
    val accent = LocalAccent.current
    val display = LocalTokens.current.display
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .heightIn(min = CardHeight)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val quote = question.quote
        Text(
            if (isTerminal) question.prompt.uppercase() else question.prompt,
            color = accent.start,
            fontSize = if (quote == null) 28.sp else 15.sp,
            lineHeight = if (quote == null) 34.sp else 20.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = display,
            textAlign = TextAlign.Center,
        )
        if (quote != null) {
            Spacer(Modifier.height(14.dp))
            val size = when {
                quote.length <= 50 -> 26
                quote.length <= 100 -> 22
                else -> 18
            }
            Text(
                tr("«\u00A0{0}\u00A0»", quote),
                color = Palette.TextPrimary,
                fontSize = size.sp,
                lineHeight = (size * 1.28f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        if (stage == QuizStage.REVEAL) {
            Spacer(Modifier.height(14.dp))
            Text(
                question.detail,
                color = Palette.TextSecondary,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.staggeredEntrance(2),
            )
        }
    }
}

// MARK: - Clock

/** Time left: the bar empties (drawing only), the seconds are written once a second. */
@Composable
private fun TimerBar(deadline: Long, timer: QuizTimer) {
    val length = timer.seconds * 1_000f
    fun left(): Long = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    val bar = remember(deadline) { Animatable((left() / length).coerceIn(0f, 1f)) }
    var seconds by remember(deadline) { mutableIntStateOf(((left() + 999) / 1_000).toInt().coerceAtMost(timer.seconds)) }
    LaunchedEffect(deadline) {
        val hold = (left() - length.toLong()).coerceAtLeast(0L)
        delay(hold)
        bar.animateTo(0f, tween(left().toInt().coerceAtLeast(1), easing = LinearEasing))
    }
    LaunchedEffect(deadline) {
        while (true) {
            val ms = left()
            seconds = ((ms + 999) / 1_000).toInt().coerceAtMost(timer.seconds)
            if (ms <= 0) break
            // Up to the next change of the number.
            delay((ms - 1) % 1_000 + 1)
        }
    }
    val hurry = seconds <= 5
    val color = if (hurry) Palette.Danger else LocalAccent.current.start
    val track = Palette.TextPrimary.copy(alpha = 0.10f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Timer, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                .height(8.dp)
                .drawBehind {
                    val radius = CornerRadius(size.height / 2)
                    drawRoundRect(track, cornerRadius = radius)
                    drawRoundRect(color, size = Size(size.width * bar.value, size.height), cornerRadius = radius)
                },
        )
        Text(
            "$seconds s",
            color = color,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.End,
            modifier = Modifier.width(46.dp),
        )
    }
}

// MARK: - Answers

@Composable
private fun ChoiceRow(text: String, index: Int, question: QuizQuestion, verdict: QuizVerdict?, onClick: () -> Unit) {
    val good = verdict != null && index == question.answer
    val bad = verdict != null && index == verdict.picked && !good
    val dim = verdict != null && !good && !bad
    val color = when {
        good -> Palette.Success
        bad -> Palette.Danger
        else -> LocalAccent.current.start
    }
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    val pop = remember { Animatable(1f) }
    LaunchedEffect(good) {
        if (good) {
            pop.snapTo(0.94f)
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 380f))
        }
    }
    val big = question.kind == QuizKind.EMOJI
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index, baseDelay = 380)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = if (dim) 0.45f else 1f
            }
            .bounceClick(enabled = verdict == null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (good) stateDescription = tr("Bonne réponse") else if (bad) stateDescription = tr("Ta réponse, fausse")
            }
            .clip(shape)
            .background(Palette.Surface)
            .background(if (good || bad) color.copy(alpha = 0.16f) else Color.Transparent)
            .border(if (good || bad) 2.dp else 1.dp, if (good || bad) color else Palette.Stroke, shape)
            .heightIn(min = 58.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(if (isTerminal) RoundedCornerShape(4.dp) else CircleShape)
                .background(if (good || bad) color else color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                good -> Icon(Icons.Rounded.Check, contentDescription = null, tint = Palette.Background, modifier = Modifier.size(20.dp))
                bad -> Icon(Icons.Rounded.Close, contentDescription = null, tint = Palette.Background, modifier = Modifier.size(20.dp))
                else -> Text("${'A' + index}", color = color, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text,
            color = Palette.TextPrimary,
            fontSize = if (big) 26.sp else 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Bien vu, Léa !", "Raté…", "Trop tard !". */
@Composable
private fun VerdictCard(game: QuizGame, verdict: QuizVerdict) {
    val color = if (verdict.right) Palette.Success else Palette.Danger
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    val name = game.player.name
    val title = when {
        verdict.right -> tr("Bien vu, {0} !", name)
        verdict.picked == null -> tr("Trop tard, {0} !", name)
        else -> tr("Raté, {0}…", name)
    }
    val line = when {
        verdict.points == 2 -> tr("{0} bonnes réponses de suite : 2 points !", game.player.streak)
        verdict.right -> tr("1 point de plus.")
        else -> tr("La bonne réponse : {0}", game.current.choices[game.current.answer])
    }
    Box(contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (verdict.right) Modifier.popIn(60) else Modifier.shakeOnAppear(game.turn))
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .clip(shape)
                .background(color.copy(alpha = 0.14f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (verdict.right) Icons.Rounded.Check else if (verdict.picked == null) Icons.Rounded.Timer else Icons.Rounded.Close,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Palette.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, fontFamily = LocalTokens.current.display)
                Text(line, color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 18.sp)
            }
        }
        if (verdict.right) SuccessBurst(play = true, color = color, modifier = Modifier.size(56.dp))
    }
}
