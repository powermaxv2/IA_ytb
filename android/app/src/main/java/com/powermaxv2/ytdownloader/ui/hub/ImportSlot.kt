package com.powermaxv2.ytdownloader.ui.hub

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.files.ImportedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.LocalEntranceSkipped
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sin

/** The file of the home screen and what can be done with it; [removed]: the file just taken off, while "Annuler" shows. */
class HomeImport(
    val doc: ImportedFile? = null,
    val busy: Boolean = false,
    val removed: ImportedFile? = null,
    val onPick: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onUndoGone: () -> Unit = {},
)

/** The file thrown at the logo when it is removed: from the icon of its card up to the mark, which swallows it. */
internal class DocFlight {
    /** Places in the window, read when the flight starts. */
    var icon = Offset.Zero
    var logo = Offset.Zero

    var doc by mutableStateOf<ImportedFile?>(null)
        private set
    var from = Offset.Zero
        private set

    /** Files swallowed so far: the mark gulps each time it changes. */
    var swallowed by mutableIntStateOf(0)
        private set

    fun launch(file: ImportedFile) {
        from = icon
        doc = file
    }

    fun land() {
        doc = null
        swallowed++
    }
}

private val TILE = 50.dp
private const val UNDO_MS = 4_500L

/** The colour of the file, washing down from the top of the screen while there is one. */
@Composable
internal fun DocGlow(color: Color?) {
    val shown = animateColorAsState((color ?: Color.Transparent).copy(alpha = if (color == null) 0f else 0.22f), tween(520), label = "docGlow")
    Canvas(Modifier.fillMaxSize()) {
        if (shown.value.alpha > 0f) {
            drawRect(Brush.verticalGradient(listOf(shown.value, shown.value.copy(alpha = 0f)), endY = size.height * 0.5f))
        }
    }
}

/** "Importer un fichier", which opens up into the card of the document once there is one. */
@Composable
internal fun ImportSlot(import: HomeImport, flight: DocFlight, onTrash: () -> Unit) {
    // The button cascades in with the home screen; when a file has just left, it takes its place at once.
    val seen = remember { booleanArrayOf(false) }
    if (import.doc != null) seen[0] = true
    AnimatedContent(
        targetState = import.doc,
        transitionSpec = {
            val pop = spring<Float>(dampingRatio = 0.62f, stiffness = 320f)
            scaleIn(pop, initialScale = 0.86f) + fadeIn(tween(200, delayMillis = 60)) togetherWith
                scaleOut(tween(200), targetScale = 0.92f) + fadeOut(tween(160)) using
                SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.75f, stiffness = 300f) }
        },
        modifier = Modifier.fillMaxWidth(),
        label = "importSlot",
    ) { doc ->
        if (doc == null) {
            CompositionLocalProvider(LocalEntranceSkipped provides { seen[0] }) { ImportButton(import.busy, import.onPick) }
        } else {
            DocCard(doc, flight, onTrash, import.onRemove)
        }
    }
}

@Composable
private fun ImportButton(busy: Boolean, onPick: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val accent = LocalAccent.current
    val content = if (terminal) accent.start else Palette.OnAccent
    val clock = rememberInfiniteTransition(label = "import").animateFloat(0f, 1f, infiniteRepeatable(tween(3_600, easing = LinearEasing)), label = "importClock")
    // Still while it rests: the button is only drawn again when the glint moves.
    val glint = remember { derivedStateOf { (clock.value / 0.35f).coerceAtMost(1f) } }
    val spin = animateFloatAsState(if (busy) 1f else 0f, tween(300), label = "importBusy")
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(1, baseDelay = 160)
            .bounceClick(enabled = !busy, onClick = onPick)
            .then(if (terminal) Modifier.toolCard() else Modifier.clip(RoundedCornerShape(LocalTokens.current.cardRadius)).background(accent.horizontal()))
            // A glint crosses the button, then rests.
            .drawWithContent {
                drawContent()
                val t = glint.value
                if (t < 1f) {
                    val band = size.width * 0.35f
                    val x = -band + t * (size.width + band)
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = if (terminal) 0.07f else 0.22f), Color.Transparent), startX = x, endX = x + band),
                        topLeft = Offset(x, 0f),
                        size = Size(band, size.height),
                    )
                }
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .graphicsLayer {
                    // Breathes while it waits, turns while the file is read.
                    val breath = 1f + 0.05f * sin(clock.value * 4f * PI.toFloat())
                    scaleX = breath
                    scaleY = breath
                    rotationZ = spin.value * clock.value * 1_440f
                }
                .clip(if (terminal) RoundedCornerShape(LocalTokens.current.cardRadius) else CircleShape)
                .background(if (terminal) accent.start else Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = if (terminal) Palette.Background else accent.start, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    busy && terminal -> tr("> lecture…")
                    busy -> tr("Je regarde ce que c'est…")
                    terminal -> tr("> importer un fichier")
                    else -> tr("Importer un fichier")
                },
                color = content,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Text(
                tr("Photo, vidéo, PDF, son, ZIP WhatsApp…"),
                color = if (terminal) Palette.TextSecondary else content.copy(alpha = 0.88f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The imported file: swiped aside or thrown away with its bin, it leaves and the whole home screen comes back. */
@Composable
private fun DocCard(doc: ImportedFile, flight: DocFlight, onTrash: () -> Unit, onSwiped: () -> Unit) {
    val scope = rememberCoroutineScope()
    val swipe = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val several = doc.more.isNotEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { width = it.size.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationX = swipe.value
                rotationZ = swipe.value / width * 7f
                alpha = 1f - (abs(swipe.value) / width).coerceIn(0f, 1f) * 0.8f
            }
            .draggable(
                rememberDraggableState { dx -> scope.launch { swipe.snapTo(swipe.value + dx) } },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    if (abs(swipe.value) > width * 0.3f || (abs(velocity) > 1_800f && velocity.sign == swipe.value.sign)) {
                        swipe.animateTo(width * 1.15f * swipe.value.sign, tween(190))
                        onSwiped()
                    } else {
                        swipe.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 420f))
                    }
                },
            )
            .toolCard()
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val place = Modifier.onGloballyPositioned { if (swipe.value == 0f) flight.icon = it.positionInRoot() }
        if (several) DocPile(doc.all, place) else DocTile(doc, place)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (several) FileTools.describe(doc.all) else doc.file.name, color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(
                    // Several names rarely fit: the weight goes first, before they are cut.
                    doc.weight?.takeIf { several }?.let { Fmt.bytes(it.toDouble()) },
                    if (several) doc.all.joinToString(limit = 3) { it.file.name } else doc.type.look.label,
                    doc.weight?.takeIf { !several }?.let { Fmt.bytes(it.toDouble()) },
                ).joinToString(" · "),
                color = Palette.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(48.dp).bounceClick(pressedScale = 0.82f, onClick = onTrash),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = if (several) tr("Retirer les documents") else tr("Retirer le document"), tint = Palette.TextSecondary, modifier = Modifier.size(24.dp))
        }
    }
}

/** Several files: their icons fan out like cards when they come; the last one says how many are under it. */
@Composable
private fun DocPile(docs: List<ImportedFile>, modifier: Modifier = Modifier) {
    val spread = remember { Animatable(0f) }
    LaunchedEffect(Unit) { spread.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 180f)) }
    val shown = docs.take(3).asReversed()
    Box(modifier.size(width = TILE + 18.dp, height = TILE + 6.dp), contentAlignment = Alignment.Center) {
        shown.forEachIndexed { i, doc ->
            val side = i - (shown.size - 1) / 2f
            DocTile(
                doc,
                Modifier.graphicsLayer {
                    rotationZ = side * 13f * spread.value
                    translationX = side * 11.dp.toPx() * spread.value
                    scaleX = 0.86f
                    scaleY = 0.86f
                },
                if (i == shown.lastIndex && docs.size > shown.size) "+${docs.size - 1}" else doc.badge,
            )
        }
    }
}

/** Icon of the file: its extension on its colour. */
@Composable
private fun DocTile(doc: ImportedFile, modifier: Modifier = Modifier, text: String = doc.badge) {
    val color = doc.type.look.color
    Box(
        modifier
            .size(TILE)
            .clip(RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) LocalTokens.current.cardRadius else 15.dp))
            // Opaque under its tint: the tiles of several files overlap.
            .background(Palette.Background)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.78f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
    }
}

/** Over the list: the file flying to the logo, "Annuler" after a removal, and the "+" that follows the scroll. */
@Composable
internal fun ImportOverlay(import: HomeImport, flight: DocFlight, scrolledFar: () -> Boolean, contentPadding: PaddingValues) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val bottom = contentPadding.calculateBottomPadding()
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        flight.doc?.let { doc ->
            val t = remember(doc) { Animatable(0f) }
            LaunchedEffect(doc) {
                t.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                flight.land()
            }
            DocTile(
                doc,
                Modifier.graphicsLayer {
                    val p = t.value
                    val start = flight.from - origin
                    // Into the middle of the mark, a little inside the corner of the header.
                    val end = flight.logo - origin + Offset(-8.dp.toPx(), -4.dp.toPx())
                    translationX = start.x + (end.x - start.x) * p + sin(p * PI.toFloat()) * 46.dp.toPx()
                    translationY = start.y + (end.y - start.y) * p - sin(p * PI.toFloat()) * 34.dp.toPx()
                    val scale = 1f + sin(p * PI.toFloat()) * 0.18f - p * 0.78f
                    scaleX = scale
                    scaleY = scale
                    rotationZ = p * -200f
                    alpha = ((1f - p) / 0.12f).coerceIn(0f, 1f)
                },
            )
        }

        val far by remember { derivedStateOf(scrolledFar) }
        AnimatedVisibility(
            visible = far && import.removed == null,
            enter = scaleIn(spring(dampingRatio = 0.5f, stiffness = 380f)) + fadeIn(),
            exit = scaleOut(tween(160)) + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = bottom),
        ) {
            Box(
                Modifier
                    .bounceClick(pressedScale = 0.86f, onClick = import.onPick)
                    .size(58.dp)
                    .clip(if (LocalSkin.current == Skin.TERMINAL) RoundedCornerShape(LocalTokens.current.cardRadius) else CircleShape)
                    .background(LocalAccent.current.brush),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = tr("Importer un fichier"), tint = Palette.OnAccent, modifier = Modifier.size(30.dp))
            }
        }

        AnimatedVisibility(
            visible = import.removed != null,
            enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = 320f)) { it * 2 } + fadeIn(),
            exit = slideOutVertically(tween(200)) { it * 2 } + fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp).padding(bottom = bottom),
        ) {
            // Kept while the bar slides away.
            val gone = remember { import.removed }
            LaunchedEffect(import.removed) {
                if (import.removed != null) {
                    delay(UNDO_MS)
                    import.onUndoGone()
                }
            }
            Row(
                Modifier.toolCard().padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (gone?.more.isNullOrEmpty()) tr("Document retiré") else tr("Documents retirés"), color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    Modifier.bounceClick(pressedScale = 0.9f, onClick = import.onUndo).padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(tr("Annuler"), color = LocalAccent.current.start, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
