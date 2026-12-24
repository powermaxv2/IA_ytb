package com.powermaxv2.ytdownloader.ui.tools.rewind

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter
import com.powermaxv2.ytdownloader.core.rewind.RewindScene
import com.powermaxv2.ytdownloader.core.rewind.SceneData
import com.powermaxv2.ytdownloader.core.rewind.SceneKind
import com.powermaxv2.ytdownloader.core.rewind.quizBox
import com.powermaxv2.ytdownloader.core.rewind.square
import com.powermaxv2.ytdownloader.core.rewind.swallow
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The story player: one clock ([StoryClock]) moves [StoryState]; the pictures only read it while drawing, so a frame
// costs a redraw and never a recomposition.

/** Where the story is. */
@Stable
class StoryState(val scenes: List<RewindScene>) {
    var index by mutableIntStateOf(0)
        private set

    /** Moment of the current scene, 0..1. */
    var t by mutableFloatStateOf(0f)
    var paused by mutableStateOf(false)

    /** A finger is on the story. */
    var held by mutableStateOf(false)

    /** Something of it shows on the screen. */
    var visible by mutableStateOf(true)
    var fullscreen by mutableStateOf(false)

    val scene: RewindScene get() = scenes[index]

    /** What is drawn: after a swipe the scene is already on its colour, instead of pouring it over the one before. */
    var face by mutableStateOf(scenes[0])
        private set

    /** How far the page is swiped, in pages: to -1 for the scene after, to 1 for the one before. Read while drawing only. */
    var drag by mutableFloatStateOf(0f)

    /** The scene that shows beside while swiping. */
    var beside by mutableStateOf<RewindScene?>(null)
        private set

    /** The answer touched in the quiz on screen, or -1. */
    var pick by mutableIntStateOf(-1)
        private set

    /** The calculation of the scene is open. */
    var calcOpen by mutableStateOf(false)

    /** Without system animations, scenes are still pictures changed by hand. */
    val animated: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

    /** Changes only when the end is reached, not at each frame. */
    var finished by mutableStateOf(false)
        private set

    /** The scene after; from the last one, straight to its end. */
    fun next() {
        if (index < scenes.lastIndex) {
            go(index + 1)
        } else if (animated) {
            t = 1f
            finished = true
        }
    }

    /** Back to the start of the scene, or to the one before when it has just begun (as every story player does). */
    fun previous() = go(if (animated && t > 0.35f) index else (index - 1).coerceAtLeast(0))

    fun restart() {
        paused = false
        go(0)
    }

    /** Follows the finger; the first and last pages resist. */
    fun dragTo(pages: Float) {
        val to = if (pages < 0) index + 1 else index - 1
        val open = to in scenes.indices
        drag = if (open) pages.coerceIn(-1f, 1f) else pages.coerceIn(-1f, 1f) * 0.18f
        val next = if (open && pages != 0f) flat(scenes[to]) else null
        if (next != beside) beside = next
    }

    /** The swipe is over: [by] = 1 for the scene after, -1 for the one before, 0 to stay. */
    fun drop(by: Int) {
        if (by != 0 && index + by in scenes.indices) {
            go(index + by)
            face = flat(scene)
        }
        drag = 0f
        beside = null
    }

    private fun flat(scene: RewindScene) = scene.copy(from = scene.background)

    /** Answers the quiz on screen; false when there is none, or when it is already answered. */
    fun answer(i: Int): Boolean {
        val quiz = scene.data as? SceneData.Quiz ?: return false
        if (t >= RewindScene.REVEAL || i !in quiz.answers.indices) return false
        pick = i
        t = if (animated) RewindScene.REVEAL else RewindScene.POSE
        return true
    }

    private fun go(to: Int) {
        index = to
        face = scenes[to]
        pick = -1
        calcOpen = false
        t = if (animated) 0f else still()
        finished = !animated && to == scenes.lastIndex
    }

    /** [seconds] later. */
    fun advance(seconds: Float) {
        t = (t + seconds * 1_000f / scene.durationMs).coerceAtMost(1f)
        if (t >= 1f) {
            if (index < scenes.lastIndex) go(index + 1) else finished = true
        }
    }

    init {
        // Without animations a quiz waits for its answer instead of giving it.
        if (!animated) t = still()
    }

    private fun still(): Float = if (scene.data is SceneData.Quiz) RewindScene.REVEAL - 0.01f else RewindScene.POSE
}

/** Moves [state] while it plays: not paused, not held, on screen, not over. Stops with the app in the background. */
@Composable
internal fun StoryClock(state: StoryState) {
    val playing = state.animated && !state.paused && !state.held && !state.calcOpen && !state.finished && (state.visible || state.fullscreen)
    LaunchedEffect(state, playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                // A long gap (app in the background, slow start) is not skipped over.
                state.advance(((now - last) / 1e9f).coerceIn(0f, 0.1f))
                last = now
            }
        }
    }
    val view = LocalView.current
    DisposableEffect(view, playing) {
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
internal fun rememberRewindPainter(): RewindPainter {
    val context = LocalContext.current.applicationContext
    return remember(context) { RewindPainter.of(context) }
}

/**
 * The story itself: swipe (the pages turn like a cube), tap right for the next scene, left for the one before, hold to
 * pause, tap an answer of the quiz.
 */
@Composable
internal fun StoryView(state: StoryState, painter: RewindPainter, modifier: Modifier = Modifier, corner: Dp = 28.dp) {
    val index = state.index
    val scene = state.scenes[index]
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(corner))
            .background(Color(RewindScene.INK))
            .pointerInput(state) {
                detectTapGestures(
                    onPress = {
                        state.held = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            state.held = false
                        }
                    },
                    // Declared so that letting go of a long press does not change the scene.
                    onLongPress = {},
                    onTap = { at ->
                        // The page is 1080 wide, see RewindPainter.
                        val page = 1_080f / size.width
                        val quiz = state.scene.data as? SceneData.Quiz
                        val touched = quiz?.answers?.indices?.firstOrNull { quizBox(it).contains(at.x * page, at.y * page) } ?: -1
                        when {
                            state.calcOpen -> state.calcOpen = false
                            touched >= 0 && state.answer(touched) -> Unit
                            at.x < size.width * 0.33f -> state.previous()
                            else -> state.next()
                        }
                    },
                )
            }
            .pointerInput(state) {
                val speed = VelocityTracker()
                var pages = 0f
                var settle: Job? = null
                fun end(velocity: Float) {
                    val by = when {
                        pages < -0.28f || velocity < -900f && pages < 0 -> 1
                        pages > 0.28f || velocity > 900f && pages > 0 -> -1
                        else -> 0
                    }.takeIf { state.index + it in state.scenes.indices } ?: 0
                    settle = scope.launch {
                        try {
                            animate(state.drag, -by.toFloat(), animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f)) { v, _ -> state.dragTo(v) }
                        } finally {
                            state.drop(by)
                            state.held = false
                        }
                    }
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        settle?.cancel()
                        speed.resetTracking()
                        pages = 0f
                        state.calcOpen = false
                    },
                    onDragEnd = { end(speed.calculateVelocity().x) },
                    onDragCancel = { end(0f) },
                ) { change, dx ->
                    change.consume()
                    speed.addPosition(change.uptimeMillis, change.position)
                    pages += dx / size.width
                    state.held = true
                    state.dragTo(pages)
                }
            }
            .semantics {
                contentDescription = tr("Scène {0} sur {1}. {2}", index + 1, state.scenes.size, scene.description)
                customActions = buildList {
                    (scene.data as? SceneData.Quiz)?.answers?.forEachIndexed { i, answer ->
                        add(CustomAccessibilityAction(tr("Répondre {0}", answer)) { state.answer(i) })
                    }
                    add(CustomAccessibilityAction(tr("Scène suivante")) { state.next(); true })
                    add(CustomAccessibilityAction(tr("Scène précédente")) { state.previous(); true })
                }
            },
    ) {
        state.beside?.let { beside ->
            Canvas(Modifier.fillMaxSize().cube { state.drag + if (state.drag < 0) 1f else -1f }) {
                drawIntoCanvas { painter.draw(it.nativeCanvas, beside, 0f, size.width, size.height) }
            }
        }
        Canvas(Modifier.fillMaxSize().cube { state.drag }) {
            val now = state.face
            val t = state.t
            val pick = state.pick
            drawIntoCanvas { painter.draw(it.nativeCanvas, now, t, size.width, size.height, pick) }
        }
        StoryBars(state, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp).height(4.dp))
        scene.data.calc?.takeIf { state.beside == null }?.let { Calculation(it, state, Modifier.align(Alignment.BottomEnd)) }
    }
}

/** A face of the cube the pages turn on; [at] = where it stands, 0 in front, -1 gone to the left, 1 to the right. */
private fun Modifier.cube(at: () -> Float): Modifier = graphicsLayer {
    val p = at()
    if (p == 0f) return@graphicsLayer
    translationX = p * size.width
    transformOrigin = TransformOrigin(if (p > 0) 0f else 1f, 0.5f)
    rotationY = p * 52f
    cameraDistance = 14f
}

/** "Voir le calcul", then the calculation itself over the foot of the story, which waits. */
@Composable
private fun Calculation(calc: String, state: StoryState, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.padding(10.dp)) {
        AnimatedVisibility(
            state.calcOpen,
            enter = fadeIn(tween(140)) + slideInVertically(spring(dampingRatio = 0.7f, stiffness = 380f)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically { it / 3 },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Color(RewindScene.INK))
                    .clickable(onClickLabel = tr("Fermer")) { state.calcOpen = false }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(tr("Le calcul"), color = Color(0xFFFFD84A), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(calc, color = Color(0xFFFFF4EA), fontSize = 13.5.sp, lineHeight = 19.sp)
            }
        }
        if (!state.calcOpen) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .bounceClick(pressedScale = 0.92f) { state.calcOpen = true }
                    .clip(CircleShape)
                    .background(Color(RewindScene.INK))
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Calculate, contentDescription = null, tint = Color(0xFFFFF4EA), modifier = Modifier.size(17.dp))
                Text(tr("Voir le calcul"), color = Color(0xFFFFF4EA), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** One bar per scene, filling as it plays. */
@Composable
private fun StoryBars(state: StoryState, modifier: Modifier) {
    Spacer(
        modifier.drawBehind {
            val n = state.scenes.size
            val gap = 4.dp.toPx()
            val w = (size.width - gap * (n - 1)) / n
            val color = if (state.scene.kind in DarkScenes) Color.White else Color(RewindScene.INK)
            val round = CornerRadius(size.height / 2)
            for (i in 0 until n) {
                val at = Offset(i * (w + gap), 0f)
                drawRoundRect(color.copy(alpha = 0.32f), at, Size(w, size.height), round)
                val done = if (i < state.index) 1f else if (i == state.index) state.t else 0f
                if (done > 0f) drawRoundRect(color, at, Size(w * done, size.height), round)
            }
        },
    )
}

private val DarkScenes = setOf(SceneKind.OPENING, SceneKind.HOUR, SceneKind.RECORD, SceneKind.EMOJI)

/** The story in the page, with its buttons; opens on the whole screen. */
@Composable
internal fun StoryPlayer(state: StoryState, painter: RewindPainter, dimmed: Boolean, modifier: Modifier = Modifier) {
    StoryClock(state)
    val land = remember { Animatable(0f) }
    LaunchedEffect(Unit) { land.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 210f)) }
    val dim by animateFloatAsState(if (dimmed) 0.35f else 1f, label = "rewindDim")
    StoryView(
        state,
        painter,
        modifier
            .onGloballyPositioned { state.visible = !it.boundsInWindow().isEmpty }
            .graphicsLayer {
                val p = land.value
                alpha = p.coerceIn(0f, 1f) * dim
                scaleX = 0.7f + 0.3f * p
                scaleY = 0.7f + 0.3f * p
                rotationZ = (1f - p) * -9f
                translationY = (1f - p) * 60.dp.toPx()
            },
    )
    if (state.fullscreen) FullscreenStory(state, painter)
}

@Composable
internal fun StoryControls(state: StoryState, onDark: Boolean = false, onFullscreen: (() -> Unit)? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.Rounded.SkipPrevious, tr("Scène précédente"), onDark, onClick = state::previous)
        when {
            state.finished -> RoundButton(Icons.Rounded.Replay, tr("Revoir depuis le début"), onDark, onClick = state::restart)
            !state.animated -> Unit
            state.paused -> RoundButton(Icons.Rounded.PlayArrow, tr("Lecture"), onDark) { state.paused = false }
            else -> RoundButton(Icons.Rounded.Pause, tr("Pause"), onDark) { state.paused = true }
        }
        RoundButton(Icons.Rounded.SkipNext, tr("Scène suivante"), onDark, onClick = state::next)
        onFullscreen?.let { RoundButton(Icons.Rounded.Fullscreen, tr("Plein écran"), onDark, onClick = it) }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, description: String, onDark: Boolean, onClick: () -> Unit) {
    val tint = if (onDark) Color.White else Palette.TextPrimary
    Box(
        Modifier
            .size(52.dp)
            .bounceClick(pressedScale = 0.86f, onClick = onClick)
            .clip(if (LocalSkin.current == Skin.TERMINAL) RoundedCornerShape(4.dp) else CircleShape)
            .background(tint.copy(alpha = 0.1f))
            .semantics {
                role = Role.Button
                contentDescription = description
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun FullscreenStory(state: StoryState, painter: RewindPainter) {
    val close = { state.fullscreen = false }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            StoryView(state, painter, Modifier.align(Alignment.Center), corner = 0.dp)
            Box(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 10.dp)) {
                Box(Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))) {
                    RoundButton(Icons.Rounded.Close, tr("Fermer le plein écran"), onDark = true, onClick = close)
                }
            }
        }
    }
}

/** The square picture of [scene], as it will be sent. */
@Composable
internal fun SquarePoster(scene: RewindScene, painter: RewindPainter, modifier: Modifier = Modifier, corner: Dp = 10.dp) {
    Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(corner))) {
        drawIntoCanvas { painter.square(it.nativeCanvas, scene, size.width) }
    }
}

/** Gulp swallowing the file, again and again. */
@Composable
internal fun Swallowing(painter: RewindPainter, modifier: Modifier = Modifier) {
    val still = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled() }
    val time = rememberInfiniteTransition(label = "rewindSwallow").animateFloat(
        0f, 15f, infiniteRepeatable(tween(15_000, easing = LinearEasing)), label = "rewindSwallowTime",
    )
    Canvas(modifier) {
        val s = if (still) 0.45f else time.value
        drawIntoCanvas { painter.swallow(it.nativeCanvas, s, size.width, size.height) }
    }
}

/** [scene] as it stands once everything has landed; never moves. */
@Composable
internal fun Poster(scene: RewindScene, painter: RewindPainter, modifier: Modifier = Modifier, corner: Dp = 10.dp) {
    Canvas(modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(corner))) {
        drawIntoCanvas { painter.draw(it.nativeCanvas, scene, RewindScene.POSE, size.width, size.height) }
    }
}

/** Three posters thrown on the table like cards. */
@Composable
internal fun PosterFan(scenes: List<RewindScene>, painter: RewindPainter, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(252.dp), contentAlignment = Alignment.Center) {
        // The middle one on top.
        listOf(0, 2, 1).forEach { i ->
            val scene = scenes.getOrNull(i) ?: return@forEach
            val throwIn = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay(260L + i * 120L)
                throwIn.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 190f))
            }
            Poster(
                scene,
                painter,
                Modifier
                    .graphicsLayer {
                        val p = throwIn.value
                        val side = i - 1
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                        translationX = side * 92.dp.toPx() * p
                        translationY = (1f - p) * 180.dp.toPx() + if (side == 0) 0f else 12.dp.toPx()
                        rotationZ = side * 9f * p + (1f - p) * 24f
                    }
                    .width(if (i == 1) 134.dp else 116.dp),
                corner = 14.dp,
            )
        }
    }
}

/** The scenes side by side, lighting up one after the other as the video is drawn. */
@Composable
internal fun FilmStrip(scenes: List<RewindScene>, progress: Float, painter: RewindPainter, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        scenes.forEachIndexed { i, scene ->
            val on by animateFloatAsState(
                if (progress * scenes.size >= i + 0.5f) 1f else 0f,
                spring(dampingRatio = 0.45f, stiffness = 320f),
                label = "rewindFrame",
            )
            Poster(
                scene,
                painter,
                Modifier
                    .weight(1f, fill = false)
                    .width(34.dp)
                    .graphicsLayer {
                        alpha = 0.22f + 0.78f * on.coerceIn(0f, 1f)
                        scaleX = 0.84f + 0.16f * on
                        scaleY = 0.84f + 0.16f * on
                    },
                corner = 5.dp,
            )
        }
    }
}
