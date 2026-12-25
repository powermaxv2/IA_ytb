package com.powermaxv2.ytdownloader.ui.tools.chess

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.chess.Actor
import com.powermaxv2.ytdownloader.core.chess.Chess
import com.powermaxv2.ytdownloader.core.chess.ChessClock
import com.powermaxv2.ytdownloader.core.chess.Pace
import com.powermaxv2.ytdownloader.core.chess.Piece
import com.powermaxv2.ytdownloader.core.chess.Square
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.SegmentedControl
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.games.GameCard
import com.powermaxv2.ytdownloader.ui.tools.timer.DurationColumn
import com.powermaxv2.ytdownloader.ui.tools.timer.RoundAction
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.random.Random

val CHESS_TITLE = tr("Échecs")
const val CHESS_COMMAND = "chess"
val CHESS_SUBTITLE = tr("La pendule blitz, un mémo pour placer et bouger les pièces, et de quoi lancer la partie.")

enum class ChessTab(val label: String, val icon: ImageVector) {
    CLOCK(tr("Pendule"), Icons.Rounded.Timer),
    MEMO(tr("Mémo"), Icons.AutoMirrored.Rounded.MenuBook),
    TOOLS(tr("Outils"), Icons.Rounded.Handyman),
}

/** Échecs (ToolRegistry.CHESS): the blitz clock over the whole screen, a memo in moving pictures, and small helpers. */
@Composable
fun ChessTool(vm: MainViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("chess", Context.MODE_PRIVATE) }
    var tab by rememberSaveable { mutableStateOf(ChessTab.CLOCK) }
    var clock by remember {
        mutableStateOf(
            ChessClock(
                Pace(
                    prefs.getInt("minutes", Pace.default.minutes).coerceIn(1, Pace.MAX_MINUTES),
                    prefs.getInt("increment", Pace.default.increment).coerceIn(0, Pace.MAX_INCREMENT),
                ),
            ),
        )
    }
    var open by remember { mutableStateOf(false) }
    ToolScaffold(vm, title = CHESS_TITLE, command = CHESS_COMMAND, subtitle = CHESS_SUBTITLE) {
        ChessContent(
            tab = tab,
            clock = clock,
            onTab = { tab = it },
            onPace = {
                clock = ChessClock(it)
                prefs.edit().putInt("minutes", it.minutes).putInt("increment", it.increment).apply()
            },
            onOpen = { open = true },
        )
    }
    if (open) ChessClockDialog(clock, onClock = { clock = it }, onClose = { open = false })
}

/** Body of the tool (also drawn by the screenshot tests). */
@Composable
fun ColumnScope.ChessContent(tab: ChessTab, clock: ChessClock, onTab: (ChessTab) -> Unit = {}, onPace: (Pace) -> Unit = {}, onOpen: () -> Unit = {}) {
    SegmentedControl(ChessTab.entries, tab, { it.label }, { it.icon }, onTab, Modifier.staggeredEntrance(0, baseDelay = 40))
    AnimatedContent(
        tab,
        transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it * dir / 3 } + fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(200)) { -it * dir / 3 } + fadeOut(tween(160)))
        },
        label = "chessTab",
    ) { shown ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (shown) {
                ChessTab.CLOCK -> ClockPage(clock, onPace, onOpen)
                ChessTab.MEMO -> MemoPage()
                ChessTab.TOOLS -> ToolsPage()
            }
        }
    }
}

// MARK: - Pendule

@Composable
private fun ClockPage(clock: ChessClock, onPace: (Pace) -> Unit, onOpen: () -> Unit) {
    val pace = clock.pace
    var custom by rememberSaveable { mutableStateOf(pace !in Pace.all) }
    GameCard(1) {
        BlockLabel(tr("Cadence"))
        OptionChips<Pace?>(
            Pace.all + null,
            if (custom) null else pace,
            { it?.label ?: tr("Perso") },
            {
                custom = it == null
                if (it != null) onPace(it)
            },
        )
        AnimatedVisibility(custom, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                DurationColumn(pace.minutes, tr("minutes"), { onPace(pace.copy(minutes = it.coerceAtLeast(1))) }, max = Pace.MAX_MINUTES)
                DurationColumn(pace.increment, tr("secondes par coup"), { onPace(pace.copy(increment = it)) }, max = Pace.MAX_INCREMENT)
            }
        }
        Hint(
            if (pace.increment == 0) {
                tr("{0} min chacun, sans ajout de temps.", pace.minutes)
            } else {
                tr("{0} min chacun, et {1} s gagnées à chaque coup.", pace.minutes, pace.increment)
            },
        )
        MainButton(
            if (clock.started) tr("Reprendre la partie") else tr("Ouvrir la pendule"),
            subtitle = pace.label,
            icon = Icons.Rounded.PlayArrow,
            onClick = onOpen,
        )
    }
    Hint(
        tr("Pose le téléphone entre vous deux. Le joueur qui a les noirs touche son côté : le temps des blancs part. Ensuite, chacun touche son côté après son coup."),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

// MARK: - Mémo

@Composable
private fun MemoPage() {
    SetupCard()
    MovesCard()
    SpecialMovesCard()
}

/** Setting the board up, one kind of piece at a time; it plays by itself until someone takes over. */
@Composable
private fun SetupCard() {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var auto by rememberSaveable { mutableStateOf(true) }
    val drop = remember { Animatable(0f) }
    LaunchedEffect(step) {
        drop.snapTo(0f)
        drop.animateTo(1f, tween(900, easing = LinearEasing))
        if (auto && step < Chess.setup.lastIndex) {
            delay(1_900)
            step++
        }
    }
    val glow = rememberInfiniteTransition(label = "setup").animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "setupGlow")
    val now = Chess.setup[step]
    fun go(to: Int) {
        auto = false
        step = to
    }
    GameCard(1) {
        BlockLabel(tr("Placer les pièces"))
        ChessBoard(
            Chess.laid(step),
            corners = step == 0,
            dropping = now.pieces,
            drop = { drop.value },
            glow = { glow.value },
            label = now.text,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) RoundAction(Icons.AutoMirrored.Rounded.NavigateBefore, tr("Étape précédente"), size = 42.dp) { go(step - 1) }
            Column(Modifier.weight(1f).heightIn(min = 62.dp)) {
                Text("${step + 1}/${Chess.setup.size} · ${now.title}", color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(now.text, color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 18.sp)
            }
            if (step < Chess.setup.lastIndex) {
                RoundAction(Icons.AutoMirrored.Rounded.NavigateNext, tr("Étape suivante"), strong = true, size = 42.dp) { go(step + 1) }
            } else {
                RoundAction(Icons.Rounded.Refresh, tr("Revoir"), size = 42.dp) {
                    auto = true
                    step = 0
                }
            }
        }
    }
}

@Composable
private fun MovesCard() {
    var piece by rememberSaveable { mutableStateOf(Piece.KNIGHT) }
    val from = if (piece == Piece.PAWN) Square.of("e2") else Square.of("d4")
    val reach = remember(piece) { Chess.reach(piece, from) }
    // A few squares far apart, visited in turn.
    val trips = remember(piece) { if (reach.size <= 4) reach else List(4) { reach[(it * reach.size / 4 + reach.size / 8) % reach.size] } }
    val prey = if (piece == Piece.PAWN) listOf(Square.of("d3"), Square.of("f3")) else emptyList()
    val transition = rememberInfiniteTransition(label = "moves")
    val time = transition.animateFloat(0f, 4f, infiniteRepeatable(tween(8_000, easing = LinearEasing)), label = "movesTime")
    val glow = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "movesGlow")
    GameCard(2) {
        BlockLabel(tr("Comment ça bouge"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Piece.entries.forEach { p -> PieceButton(p, p == piece, Modifier.weight(1f)) { piece = p } }
        }
        MovingBoard(piece, from, trips, prey, reach, { time.value }, { glow.value })
        Column {
            Text(
                piece.label + if (piece.points > 0) " · " + (if (piece.points == 1) tr("vaut 1 point") else tr("vaut {0} points", piece.points)) else "",
                color = Palette.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(piece.rule, color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 18.sp)
            Text(piece.tip, color = Palette.TextTertiary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** The piece goes to each of its [trips] and comes back. */
@Composable
private fun MovingBoard(piece: Piece, from: Square, trips: List<Square>, prey: List<Square>, reach: List<Square>, time: () -> Float, glow: () -> Float) {
    // One actor per trip would draw the piece four times: the trip of the moment is picked while drawing.
    ChessBoard(
        actors = prey.map { Actor(Piece.PAWN, false, it) },
        marks = reach,
        targets = prey,
        glow = glow,
        label = piece.rule,
        over = { side ->
            val t = time()
            val trip = trips[t.toInt() % trips.size]
            val part = t % 1f
            val go = when {
                part < 0.35f -> part / 0.35f
                part < 0.6f -> 1f
                part < 0.92f -> 1f - (part - 0.6f) / 0.32f
                else -> 0f
            }
            drawActor(Actor(piece, true, from, trip, 0f, 1f), go, side)
        },
    )
}

@Composable
private fun PieceButton(piece: Piece, selected: Boolean, modifier: Modifier, white: Boolean = true, badge: Int = 0, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius.coerceAtMost(14.dp))
    val pop = animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 480f), label = "piecePop")
    Box(
        modifier
            .aspectRatio(0.92f)
            .bounceClick(pressedScale = 0.88f, onClick = onClick)
            .clip(shape)
            .background(if (selected) accent.tint(0.24f) else Palette.Surface2)
            .border(if (selected) 2.dp else 1.dp, if (selected) accent.start else Palette.Stroke, shape),
        contentAlignment = Alignment.Center,
    ) {
        PieceIcon(
            piece,
            Modifier.fillMaxWidth(0.82f).graphicsLayer {
                scaleX = 1f + 0.1f * pop.value
                scaleY = scaleX
            },
            white,
        )
        if (badge > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).clip(RoundedCornerShape(50)).background(accent.start).padding(horizontal = 5.dp),
            ) { Text("$badge", color = Palette.OnAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun SpecialMovesCard() {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val scene = Chess.scenes[index]
    val transition = rememberInfiniteTransition(label = "scene")
    val time = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing)), label = "sceneTime")
    val glow = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sceneGlow")
    GameCard(3) {
        BlockLabel(tr("Les coups spéciaux"))
        OptionChips(Chess.scenes.indices.toList(), index, { Chess.scenes[it].title }, { index = it })
        ChessBoard(scene.actors, marks = scene.marks, time = { time.value }, glow = { glow.value }, label = scene.title)
        Text(scene.text, color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp)
    }
}

// MARK: - Outils

@Composable
private fun ToolsPage() {
    ColourDraw()
    MaterialCard()
    Chess960Card()
}

/** Who plays white: a pawn tossed like a coin, white on one face and black on the other. */
@Composable
private fun ColourDraw() {
    var throws by rememberSaveable { mutableIntStateOf(0) }
    var white by rememberSaveable { mutableStateOf(true) }
    val spin = remember { Animatable(1f) }
    LaunchedEffect(throws) {
        if (throws > 0) {
            spin.snapTo(0f)
            spin.animateTo(1f, tween(1_300, easing = FastOutSlowInEasing))
        }
    }
    GameCard(1) {
        BlockLabel(tr("Qui a les blancs ?"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Canvas(Modifier.size(84.dp)) {
                val p = spin.value
                // Whole turns, so that it lands on the face drawn by lot.
                val turn = (1f - p) * 5f * 2f * Math.PI.toFloat()
                val face = cos(turn)
                val lift = (1f - abs(2f * p - 1f)) * size.height * 0.16f
                val shown = if (face >= 0f) white else !white
                drawOval(Color.Black.copy(alpha = 0.16f), Offset(size.width * 0.22f, size.height * 0.88f), Size(size.width * 0.56f, size.height * 0.1f))
                val w = size.width * abs(face).coerceAtLeast(0.04f)
                scale(w / size.width, 1f) { drawPiece(Piece.PAWN, shown, Offset(0f, -lift), size.width) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedContent(throws, transitionSpec = { fadeIn(tween(260, delayMillis = 1_150)) togetherWith fadeOut(tween(90)) }, label = "colour") { n ->
                    val mine = remember(n) { white }
                    Text(
                        if (n == 0) tr("Laisse Gulp choisir.") else if (mine) tr("Tu as les blancs !") else tr("Tu as les noirs !"),
                        color = Palette.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                SideButton(tr("Tirer au sort"), Icons.Rounded.Casino) {
                    white = Random.nextBoolean()
                    throws++
                }
            }
        }
    }
}

/** The pieces taken by each side, and who is ahead. */
@Composable
private fun MaterialCard() {
    var byWhite by remember { mutableStateOf(emptyMap<Piece, Int>()) }
    var byBlack by remember { mutableStateOf(emptyMap<Piece, Int>()) }
    val lead = Chess.worth(byWhite) - Chess.worth(byBlack)
    val tilt = animateFloatAsState((lead / 15f).coerceIn(-1f, 1f), spring(dampingRatio = 0.6f, stiffness = 160f), label = "material")
    val track = Palette.Stroke
    fun next(taken: Map<Piece, Int>, piece: Piece) = taken + (piece to ((taken[piece] ?: 0) + 1) % (Chess.count(piece) + 1))
    val prizes = Piece.entries - Piece.KING
    GameCard(2) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlockLabel(tr("Qui mène ?"), Modifier.weight(1f))
            if (byWhite.values.sum() + byBlack.values.sum() > 0) {
                RoundAction(Icons.Rounded.Refresh, tr("Remettre à zéro"), size = 36.dp) {
                    byWhite = emptyMap()
                    byBlack = emptyMap()
                }
            }
        }
        Text(
            when {
                lead > 0 -> tr("Les blancs mènent de {0}", lead)
                lead < 0 -> tr("Les noirs mènent de {0}", -lead)
                else -> tr("Égalité")
            },
            color = Palette.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color(0xFF2A2522), size = size, cornerRadius = r)
            drawRoundRect(Color(0xFFFBF8F1), size = Size(size.width * (0.5f + 0.45f * tilt.value), size.height), cornerRadius = r)
            drawRoundRect(track, size = size, cornerRadius = r, style = Stroke(1.dp.toPx()))
        }
        BlockLabel(tr("Pris par les blancs"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            prizes.forEach { p -> PieceButton(p, (byWhite[p] ?: 0) > 0, Modifier.weight(1f), white = false, badge = byWhite[p] ?: 0) { byWhite = next(byWhite, p) } }
        }
        BlockLabel(tr("Pris par les noirs"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            prizes.forEach { p -> PieceButton(p, (byBlack[p] ?: 0) > 0, Modifier.weight(1f), badge = byBlack[p] ?: 0) { byBlack = next(byBlack, p) } }
        }
        Hint(tr("Touche une pièce à chaque prise. Dame 9, tour 5, fou et cavalier 3, pion 1."))
    }
}

/** Chess960: the back row drawn by lot. */
@Composable
private fun Chess960Card() {
    var row by remember { mutableStateOf(Chess.shuffled()) }
    val drop = remember { Animatable(0f) }
    LaunchedEffect(row) {
        drop.snapTo(0f)
        drop.animateTo(1f, tween(900, easing = LinearEasing))
    }
    val (light, dark) = boardColors()
    GameCard(3) {
        BlockLabel(tr("Échecs 960"))
        Text(
            tr("La rangée du fond est mélangée : fini les débuts appris par cœur. Les noirs se placent en face, à l'identique."),
            color = Palette.TextSecondary,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
        )
        Canvas(Modifier.fillMaxWidth().aspectRatio(8f).clip(RoundedCornerShape(8.dp))) {
            val s = size.width / 8
            row.forEachIndexed { i, piece ->
                drawRect(if (i % 2 == 1) light else dark, Offset(i * s, 0f), Size(s + 0.5f, s))
                val mine = (drop.value * 1.8f - i * 0.1f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                drawPiece(piece, true, Offset(i * s, -(1f - mine) * s), s, mine)
            }
        }
        SideButton(tr("Mélanger"), Icons.Rounded.Shuffle, Modifier.fillMaxWidth()) { row = Chess.shuffled() }
    }
}
