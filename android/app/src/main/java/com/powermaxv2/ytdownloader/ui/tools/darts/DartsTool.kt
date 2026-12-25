package com.powermaxv2.ytdownloader.ui.tools.darts

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.darts.Checkout
import com.powermaxv2.ytdownloader.core.darts.Dart
import com.powermaxv2.ytdownloader.core.darts.DartsGame
import com.powermaxv2.ytdownloader.core.darts.DartsRules
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.SuccessBurst
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.games.GameCard
import com.powermaxv2.ytdownloader.ui.tools.games.NameField
import com.powermaxv2.ytdownloader.ui.tools.games.playerName
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import com.powermaxv2.ytdownloader.ui.tools.timer.RollingDigits
import com.powermaxv2.ytdownloader.ui.tools.timer.RoundAction

val DARTS_TITLE = tr("Fléchettes")
const val DARTS_COMMAND = "darts"
val DARTS_SUBTITLE = tr("Touche la cible où la fléchette s'est plantée : Gulp compte, et te dit comment finir.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class DartsActions(
    val onNames: (List<String>) -> Unit = {},
    val onRules: (DartsRules) -> Unit = {},
    val onStart: () -> Unit = {},
    val onDart: (Landed?) -> Unit = {},
    val onUndo: () -> Unit = {},
    val onAgain: () -> Unit = {},
    val onSetup: () -> Unit = {},
)

/** [game] null: the game is being set up with [names] and [rules]. */
data class DartsUiState(
    val names: List<String> = listOf("", ""),
    val rules: DartsRules = DartsRules(),
    val game: DartsGame? = null,
    /** The darts drawn on the board: those of the turn, or of the one that has just ended. */
    val landed: List<Landed> = emptyList(),
)

/** Fléchettes (ToolRegistry.DARTS): 301, 501 or 701 for one to six players. The game is kept if Gulp is closed. */
@Composable
fun DartsTool(vm: MainViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("darts", Context.MODE_PRIVATE) }
    var state by remember {
        val saved = DartsGame.decode(prefs.getString("game", null))
        val setup = DartsGame.decode(prefs.getString("setup", null))
        mutableStateOf(DartsUiState(setup?.players ?: listOf("", ""), setup?.rules ?: DartsRules(), saved))
    }
    LaunchedEffect(state.game, state.names, state.rules) {
        prefs.edit().putString("game", state.game?.encode()).putString("setup", DartsGame(state.names, state.rules).encode()).apply()
    }
    fun start() {
        state = state.copy(game = DartsGame(state.names, state.rules), landed = emptyList())
    }
    val actions = DartsActions(
        onNames = { state = state.copy(names = it) },
        onRules = { state = state.copy(rules = it) },
        onStart = ::start,
        onDart = { hit ->
            state.game?.let { game ->
                // The first dart of a turn takes the darts of the one before off the board.
                val before = if (game.score.turn.isEmpty()) emptyList() else state.landed
                state = state.copy(game = game.throwDart(hit?.dart ?: Dart.MISS), landed = before + listOfNotNull(hit))
            }
        },
        onUndo = {
            state.game?.let { game ->
                val missed = game.darts.lastOrNull()?.sector == 0
                state = state.copy(game = game.undo(), landed = if (missed) state.landed else state.landed.dropLast(1))
            }
        },
        onAgain = ::start,
        onSetup = { state = state.copy(game = null, landed = emptyList()) },
    )
    ToolScaffold(vm, title = DARTS_TITLE, command = DARTS_COMMAND, subtitle = if (state.game == null) DARTS_SUBTITLE else null) {
        DartsContent(state, actions)
    }
}

/** Body of the tool for a [state]. */
@Composable
fun ColumnScope.DartsContent(state: DartsUiState, actions: DartsActions) {
    val game = state.game
    if (game == null) SetupPage(state, actions) else GamePage(game, state.landed, actions)
}

@Composable
private fun SetupPage(state: DartsUiState, actions: DartsActions) {
    GameCard(1) {
        BlockLabel(tr("Joueurs"))
        state.names.forEachIndexed { i, name ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(name, tr("Joueur {0}", i + 1), { new -> actions.onNames(state.names.toMutableList().also { it[i] = new }) }, Modifier.weight(1f))
                if (state.names.size > 1) {
                    RoundAction(Icons.Rounded.Close, tr("Retirer {0}", playerName(name, i)), size = 38.dp) { actions.onNames(state.names.filterIndexed { j, _ -> j != i }) }
                }
            }
        }
        if (state.names.size < DartsGame.MAX_PLAYERS) MiniAction(tr("Ajouter un joueur"), Icons.Rounded.Add) { actions.onNames(state.names + "") }
    }
    GameCard(2) {
        BlockLabel(tr("Partie en"))
        OptionChips(DartsRules.starts, state.rules.start, { "$it" }, { actions.onRules(state.rules.copy(start = it)) })
        BlockLabel(tr("Pour finir"))
        OptionChips(listOf(true, false), state.rules.doubleOut, { if (it) tr("Sur un double") else tr("N'importe où") }, { actions.onRules(state.rules.copy(doubleOut = it)) })
        MainButton(tr("Commencer"), icon = Icons.Rounded.PlayArrow, onClick = actions.onStart)
    }
    Hint(
        tr("Chacun part de {0} et descend jusqu'à 0 pile, trois fléchettes par tour. Trop de points ? Le tour ne compte pas.", state.rules.start),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

@Composable
private fun ColumnScope.GamePage(game: DartsGame, landed: List<Landed>, actions: DartsActions) {
    val score = game.score
    Players(game)
    TurnRow(game)
    if (score.winner != null) {
        GameCard(0) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SuccessBurst(true, LocalAccent.current.start, Modifier.size(120.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(56.dp))
                    Text(tr("{0} gagne !", playerName(game.players[score.winner], score.winner)), color = Palette.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                }
            }
            MainButton(tr("Rejouer"), icon = Icons.Rounded.Refresh, onClick = actions.onAgain)
        }
    }
    DartsBoardView(landed, enabled = score.winner == null, onDart = { actions.onDart(it) }, modifier = Modifier.staggeredEntrance(2, baseDelay = 60))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (score.winner == null) SideButton(tr("Raté"), Icons.Rounded.Block, Modifier.weight(1f)) { actions.onDart(null) }
        if (game.darts.isNotEmpty()) SideButton(tr("Annuler"), Icons.AutoMirrored.Rounded.Undo, Modifier.weight(1f), onClick = actions.onUndo)
    }
    Hint(tr("T20 = triple 20, D20 = double 20, 50 = le centre."), modifier = Modifier.padding(horizontal = 8.dp))
    SideButton(tr("Changer les joueurs ou les règles"), Icons.Rounded.Tune, Modifier.fillMaxWidth(), onClick = actions.onSetup)
}

@Composable
private fun Players(game: DartsGame) {
    val score = game.score
    val few = game.players.size <= 3
    Row(
        if (few) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        game.players.forEachIndexed { i, name ->
            val on = i == score.player
            val accent = LocalAccent.current
            val shape = RoundedCornerShape(LocalTokens.current.cardRadius.coerceAtMost(18.dp))
            val fill by animateColorAsState(if (on) accent.tint(0.2f) else Palette.Surface, tween(260), label = "playerFill")
            val line by animateColorAsState(if (on) accent.start else Palette.Stroke, tween(260), label = "playerLine")
            Column(
                (if (few) Modifier.weight(1f) else Modifier.width(112.dp))
                    .staggeredEntrance(i, baseDelay = 40)
                    .clip(shape)
                    .background(fill)
                    .border(if (on) 2.dp else 1.dp, line, shape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(playerName(name, i), color = if (on) Palette.TextPrimary else Palette.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RollingDigits("${score.left[i]}", 32.sp, Palette.TextPrimary)
                Text(tr("moy. {0}", "%.1f".format(Lang.locale, score.averages[i])), color = Palette.TextTertiary, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

/** The three darts of the turn, then the way to finish, or what has just happened. */
@Composable
private fun TurnRow(game: DartsGame) {
    val score = game.score
    val ended = score.turn.isEmpty() && score.lastPlayer != null
    val darts = if (ended) score.last else score.turn
    val way = if (score.winner != null) null else Checkout.of(score.left[score.player], 3 - score.turn.size, game.rules.doubleOut)
    GameCard(1, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { i -> DartSlot(darts.getOrNull(i), faded = ended) }
            Text(
                when {
                    ended && score.bust -> tr("Trop ! Rien ne compte")
                    else -> "= ${darts.sumOf { it.points }}"
                },
                color = if (ended && score.bust) Palette.Danger else Palette.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            when {
                score.winner != null -> tr("Partie finie en {0} fléchettes", game.darts.size)
                way != null -> tr("{0}, pour finir : {1}", playerName(game.players[score.player], score.player), way.joinToString(" · ") { it.label })
                else -> tr("À {0} de lancer", playerName(game.players[score.player], score.player))
            },
            color = if (way != null) LocalAccent.current.start else Palette.TextSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DartSlot(dart: Dart?, faded: Boolean) {
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius.coerceAtMost(12.dp))
    AnimatedContent(
        dart,
        transitionSpec = { (scaleIn(spring(dampingRatio = 0.45f, stiffness = 420f), initialScale = 0.4f) + fadeIn(tween(120))) togetherWith fadeOut(tween(90)) },
        label = "dartSlot",
    ) { d ->
        val shown = d != null && !faded
        Box(
            Modifier
                .width(54.dp)
                .height(40.dp)
                .clip(shape)
                .background(if (shown) LocalAccent.current.tint(0.22f) else Palette.Surface2)
                .border(1.dp, if (shown) LocalAccent.current.start else Palette.Stroke, shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(d?.label ?: "·", color = if (shown) Palette.TextPrimary else Palette.TextTertiary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
