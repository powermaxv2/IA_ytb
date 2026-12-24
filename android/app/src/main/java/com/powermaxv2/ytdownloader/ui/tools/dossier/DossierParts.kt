package com.powermaxv2.ytdownloader.ui.tools.dossier

import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.FitText
import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Work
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.dossier.DossierDraft
import com.powermaxv2.ytdownloader.core.dossier.DossierKind
import com.powermaxv2.ytdownloader.core.dossier.DossierPage
import com.powermaxv2.ytdownloader.core.dossier.DossierPiece
import com.powermaxv2.ytdownloader.core.dossier.DossierPlan
import com.powermaxv2.ytdownloader.core.dossier.DossierStep
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.scan.PageNumber
import com.powermaxv2.ytdownloader.ui.tools.scan.PageSheet
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min

// Pieces of "Mon dossier": the stepper, the model tiles, the editable list, the strips of pages, and the envelope
// that swallows the sheets and closes. Everything stands still when nothing happens.

/** Tall enough for a name on two lines, also with big letters. */
internal val pieceRow: Dp
    @Composable get() = 60.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f)
internal const val ENVELOPE_SHEETS = 4

// MARK: - Stepper

/** Four dots on a line that fills with a spring; a dot is a button to its step. */
@Composable
internal fun DossierStepper(step: DossierStep, enabled: Boolean, onStep: (DossierStep) -> Unit) {
    val accent = LocalAccent.current.start
    val terminal = LocalSkin.current == Skin.TERMINAL
    val track = Palette.TextPrimary.copy(alpha = 0.12f)
    val at = animateFloatAsState(step.ordinal.toFloat(), spring(dampingRatio = 0.75f, stiffness = 220f), label = "stepper")
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val cell = size.width / DossierStep.entries.size
                val y = 24.dp.toPx()
                val h = 3.dp.toPx()
                drawLine(track, Offset(cell / 2, y), Offset(size.width - cell / 2, y), h, StrokeCap.Round)
                drawLine(accent, Offset(cell / 2, y), Offset(cell / 2 + cell * at.value.coerceIn(0f, 3f), y), h, StrokeCap.Round)
            },
    ) {
        DossierStep.entries.forEach { s ->
            val on = s.ordinal <= step.ordinal
            val fill by animateColorAsState(if (on) accent else Palette.Surface2, tween(260), label = "dot")
            val shape = if (terminal) RoundedCornerShape(3.dp) else CircleShape
            Column(
                Modifier
                    .weight(1f)
                    .bounceClick(enabled = enabled, pressedScale = 0.9f) { onStep(s) }
                    .semantics(mergeDescendants = true) {
                        role = Role.Tab
                        selected = s == step
                    }
                    .padding(top = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .graphicsLayer {
                            // The dot the line just reached swells a little.
                            val near = (1f - abs(at.value - s.ordinal)).coerceIn(0f, 1f)
                            scaleX = 1f + 0.14f * near
                            scaleY = 1f + 0.14f * near
                        }
                        .clip(shape)
                        .background(fill)
                        .border(1.dp, if (on) accent else Palette.Stroke, shape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${s.ordinal + 1}", color = if (on) Palette.OnAccent else Palette.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(6.dp))
                FitText(
                    if (terminal) s.label.uppercase() else s.label,
                    color = if (s == step) Palette.TextPrimary else Palette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (s == step) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 3.dp),
                )
            }
        }
    }
}

// MARK: - Model

private val DossierKind.icon: ImageVector
    get() = when (this) {
        DossierKind.HOUSING -> Icons.Rounded.Home
        DossierKind.SCHOOL -> Icons.Rounded.School
        DossierKind.JOB -> Icons.Rounded.Work
        DossierKind.OTHER -> Icons.Rounded.FolderCopy
    }

@Composable
internal fun KindTile(kind: DossierKind, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(if (terminal) 4.dp else 20.dp)
    val pop = remember { Animatable(1f) }
    LaunchedEffect(chosen) {
        if (chosen) {
            pop.snapTo(0.92f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 480f))
        }
    }
    val outline by animateColorAsState(if (chosen) accent.start else Palette.Stroke, tween(200), label = "kind")
    Row(
        modifier
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .bounceClick(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                selected = chosen
            }
            .clip(shape)
            .background(Palette.Surface)
            .background(if (chosen) accent.start.copy(alpha = 0.14f) else Color.Transparent)
            .border(if (chosen) 2.dp else 1.dp, outline, shape)
            .padding(horizontal = 14.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(kind.icon, contentDescription = null, tint = accent.start, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        FitText(
            if (terminal) kind.label.uppercase() else kind.label,
            color = Palette.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** A piece of the list: its name (typed over), up, down, remove. Removing one that holds pages asks twice. */
@Composable
internal fun PieceRow(piece: DossierPiece, first: Boolean, last: Boolean, actions: DossierActions, modifier: Modifier = Modifier) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(3_500)
            sure = false
        }
    }
    Row(modifier.fillMaxWidth().height(pieceRow), verticalAlignment = Alignment.CenterVertically) {
        if (sure) {
            Text(
                tr("Retirer aussi {0} ?", DossierPlan.pagesText(piece.pages.size)),
                color = Palette.Danger,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            SquareButton(Icons.Rounded.Close, tr("Garder {0}", piece.name), bare = true) { sure = false }
        } else {
            NameEditor(piece, actions.onRenamePiece, Modifier.weight(1f))
            SquareButton(Icons.Rounded.KeyboardArrowUp, tr("Monter {0}", piece.name), enabled = !first, bare = true) { actions.onMovePiece(piece.id, -1) }
            SquareButton(Icons.Rounded.KeyboardArrowDown, tr("Descendre {0}", piece.name), enabled = !last, bare = true) { actions.onMovePiece(piece.id, 1) }
        }
        SquareButton(if (sure) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline, tr("Retirer {0}", piece.name), bare = true, danger = sure) {
            if (piece.ready && !sure) sure = true else actions.onRemovePiece(piece.id)
        }
    }
}

@Composable
private fun NameEditor(piece: DossierPiece, onRename: (Long, String) -> Unit, modifier: Modifier) {
    var text by remember(piece.id) { mutableStateOf(piece.name) }
    BasicTextField(
        value = text,
        onValueChange = {
            text = it.replace("\n", " ").take(DossierPlan.MAX_NAME)
            onRename(piece.id, text)
        },
        maxLines = 2,
        textStyle = TextStyle(
            color = Palette.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalTokens.current.body,
        ),
        cursorBrush = SolidColor(LocalAccent.current.start),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = modifier
            // Left empty: the name comes back.
            .onFocusChanged { if (!it.isFocused && text.isBlank()) text = piece.name }
            .semantics { contentDescription = tr("Nom de la pièce") }
            .padding(vertical = 10.dp),
    )
}

// MARK: - Fields and buttons

/** One line of text on a tinted field. Typed text is kept here, so the cursor never jumps while the draft catches up. */
@Composable
internal fun LineField(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String? = null,
    onDone: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!focused || value.isEmpty()) text = value }
    BasicTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        singleLine = true,
        textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 16.sp, fontFamily = LocalTokens.current.body),
        cursorBrush = SolidColor(LocalAccent.current.start),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(LocalTokens.current.fieldRadius))
                    .background(Palette.Surface2)
                    .heightIn(min = 50.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f, fill = suffix == null)) {
                    if (text.isEmpty()) Text(placeholder, color = Palette.TextSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                suffix?.let { Text(it, color = Palette.TextTertiary, fontSize = 16.sp) }
            }
        },
    )
}

@Composable
internal fun SquareButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    filled: Boolean = false,
    bare: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) 4.dp else 16.dp)
    val accent = LocalAccent.current
    Box(
        Modifier
            .bounceClick(enabled = enabled, pressedScale = 0.86f, onClick = onClick)
            .size(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.3f }
            .then(
                when {
                    bare -> Modifier
                    filled -> Modifier.clip(shape).background(accent.brush)
                    else -> Modifier.clip(shape).background(Palette.Surface2)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val tint = when {
            danger -> Palette.Danger
            filled -> Palette.OnAccent
            else -> Palette.TextSecondary
        }
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** "Photo", "Images, PDF": how a piece gets its pages. */
@Composable
internal fun PieceButton(text: String, icon: ImageVector, description: String, modifier: Modifier, onClick: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(if (terminal) 4.dp else 16.dp)
    val accent = LocalAccent.current.start
    Row(
        modifier
            .bounceClick(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = description
            }
            .height(48.dp)
            .clip(shape)
            .background(Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        FitText(
            if (terminal) text.uppercase() else text,
            color = Palette.TextPrimary,
            fontSize = if (terminal) 13.sp else 14.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** A round button with its name under it. */
@Composable
internal fun LabelledTool(icon: ImageVector, label: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = if (terminal) RoundedCornerShape(3.dp) else CircleShape
    Column(modifier.bounceClick(pressedScale = 0.88f, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(50.dp)
                .clip(shape)
                .background(Palette.Surface2)
                .border(1.dp, Palette.Stroke, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (danger) Palette.Danger else Palette.TextPrimary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        FitText(if (terminal) label.uppercase() else label, color = Palette.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/** A title, a detail and a switch whose thumb springs across. The whole line is the button. */
@Composable
internal fun SwitchLine(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = SwitchLine(title, detail, on, false, onChange)

@Composable
internal fun SwitchLine(title: String, detail: String, on: Boolean, bold: Boolean, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current.start
    val off = Palette.TextPrimary.copy(alpha = 0.16f)
    val square = LocalSkin.current == Skin.TERMINAL
    val at = animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 420f), label = "switch")
    Row(
        Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.98f) { onChange(!on) }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = ToggleableState(on)
                stateDescription = if (on) tr("activé") else tr("désactivé")
            }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.TextPrimary, fontSize = if (bold) 16.sp else 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
            Text(detail, color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Canvas(Modifier.size(46.dp, 28.dp)) {
            val t = at.value
            val radius = CornerRadius(if (square) 3.dp.toPx() else size.height / 2)
            drawRoundRect(lerp(off, accent, t.coerceIn(0f, 1f)), cornerRadius = radius)
            val pad = 3.dp.toPx()
            val d = size.height - 2 * pad
            val x = pad + (size.width - 2 * pad - d) * t.coerceIn(-0.05f, 1.05f)
            drawRoundRect(Color.White, Offset(x, pad), Size(d, d), if (square) CornerRadius(2.dp.toPx()) else CornerRadius(d / 2))
        }
    }
}

/** Erases the draft for good, on the second touch. */
@Composable
internal fun EraseButton(pages: Int, onErase: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(4_000)
            sure = false
        }
    }
    val text = when {
        !sure -> tr("Effacer ce dossier")
        pages > 0 -> tr("Oui, supprimer {0}", DossierPlan.pagesText(pages))
        else -> tr("Oui, tout supprimer")
    }
    SideButton(text, if (sure) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth()) {
        if (sure) onErase() else sure = true
    }
}

// MARK: - Pages

/** The pages of a piece side by side, each one a button; a shimmering sheet stands for files being read. */
@Composable
internal fun PageStrip(
    pages: List<DossierPage>,
    thumbs: Map<Long, Bitmap>,
    verb: String,
    importing: Int,
    large: Boolean = false,
    onOpen: (Long) -> Unit,
) {
    val height = if (large) 148.dp else 108.dp
    val width = height / 1.414f
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().height(height + 6.dp)) {
        itemsIndexed(pages, key = { _, p -> p.id }) { i, page ->
            Box(
                Modifier
                    .animateItem(placementSpec = spring(dampingRatio = 0.7f, stiffness = 380f))
                    .bounceClick(pressedScale = 0.93f) { onOpen(page.id) }
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = tr("{0} la page {1}", verb, i + 1)
                    }
                    .size(width, height),
                contentAlignment = Alignment.Center,
            ) {
                PageSheet(thumbs[page.id])
                if (pages.size > 1) PageNumber(i + 1, Modifier.align(Alignment.TopStart))
                if (page.zones.isNotEmpty()) MaskBadge(page.zones.size, Modifier.align(Alignment.BottomEnd))
            }
        }
        if (importing > 0) {
            item(key = "importing") {
                Box(
                    Modifier
                        .animateItem()
                        .size(width, height)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Palette.Surface2)
                        .shimmer(),
                )
            }
        }
    }
}

@Composable
private fun MaskBadge(count: Int, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) 3.dp else 12.dp))
            .background(Color(0xFF111214))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.VisibilityOff, contentDescription = tr("Zones masquées"), tint = Color.White, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text("$count", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** "3 pièces sur 5" over a bar that springs forward. */
@Composable
internal fun ProgressCard(draft: DossierDraft, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val track = Palette.TextPrimary.copy(alpha = 0.10f)
    val square = LocalSkin.current == Skin.TERMINAL
    val fill = animateFloatAsState(draft.progress, spring(dampingRatio = 0.62f, stiffness = 180f), label = "progress")
    Column(
        modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title(if (draft.missing.isEmpty() && draft.pieces.isNotEmpty()) tr("Tout y est !") else DossierPlan.progressText(draft))
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val r = CornerRadius(if (square) 0f else size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val w = size.width * fill.value.coerceIn(0f, 1f)
            if (w > 1f) drawRoundRect(accent.horizontal(), size = Size(w, size.height), cornerRadius = r)
        }
    }
}

// MARK: - The envelope

/**
 * The strong moment: the [sheets] wait above an open envelope, slide in one after the other as [progress] goes from
 * 0 to 1, then the flap folds over them and a seal drops ([closed]). Only the drawing reads the moving values.
 */
@Composable
internal fun DossierEnvelope(sheets: List<Bitmap?>, progress: Float, closed: Boolean, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val images = remember(sheets) { sheets.ifEmpty { listOf(null) }.map { it?.takeIf { b -> !b.isRecycled }?.asImageBitmap() } }
    val fill = animateFloatAsState(progress, spring(dampingRatio = 0.9f, stiffness = 90f), label = "fill")
    val rise = remember { Animatable(0f) }
    val flap = remember { Animatable(0f) }
    val seal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 160f)) }
    LaunchedEffect(closed) {
        if (closed) {
            // The last sheet gets in first.
            delay(480)
            flap.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            seal.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 380f))
        } else {
            seal.snapTo(0f)
            flap.animateTo(0f, tween(320))
        }
    }
    val line = Palette.TextPrimary
    val surface = Palette.Surface2
    val success = Palette.Success
    val onSeal = Palette.Background
    val look = remember(accent, terminal, surface) {
        if (terminal) {
            EnvelopeLook(SolidColor(surface), surface, SolidColor(surface), accent.start)
        } else {
            EnvelopeLook(accent.brush, lerp(accent.start, Color.Black, 0.38f), SolidColor(lerp(accent.start, Color.Black, 0.12f)), null)
        }
    }
    val description = if (closed) tr("Enveloppe fermée, dossier prêt") else tr("Enveloppe ouverte")
    Canvas(
        modifier
            .fillMaxWidth()
            .height(232.dp)
            .semantics { contentDescription = description },
    ) {
        val w = min(size.width * 0.84f, 270.dp.toPx())
        val h = 128.dp.toPx()
        val left = (size.width - w) / 2
        val top = size.height - h - 8.dp.toPx()
        val r = (if (terminal) 3 else 14).dp.toPx()
        val fold = h * 0.58f
        // 1 = flap up, 0 = seen edge-on, −1 = folded down on the front.
        val turn = cos(PI.toFloat() * flap.value)

        drawOval(line.copy(alpha = 0.07f), Offset(left, size.height - 12.dp.toPx()), Size(w, 12.dp.toPx()))
        drawRoundRect(look.inside, Offset(left, top), Size(w, h), CornerRadius(r))
        if (turn > 0f) drawFlap(left, top, w, -fold * turn, SolidColor(look.inside), look.outline)

        val sheetW = w * 0.44f
        val sheetH = sheetW * 1.35f
        val n = images.size
        for (i in n - 1 downTo 0) {
            // Each sheet has its share of the progress, the front one goes first.
            val p = (fill.value * n - i).coerceIn(0f, 1f)
            val spread = i - (n - 1) / 2f
            val lift = rise.value
            val waitX = spread * sheetW * 0.36f
            val waitY = top - sheetH * 0.66f + abs(spread) * 7.dp.toPx() + (1f - lift) * sheetH * 0.5f
            val inX = spread * 5.dp.toPx()
            val inY = top + h - sheetH - 4.dp.toPx() + (i % 2) * 3.dp.toPx()
            // A sheet is taller than the envelope: it goes down (cut at the bottom) before the flap comes over.
            val tuck = (flap.value * 2f).coerceIn(0f, 1f) * (top + 8.dp.toPx() - inY).coerceAtLeast(0f)
            val x = left + (w - sheetW) / 2 + waitX + (inX - waitX) * p
            val y = waitY + (inY - waitY) * p + tuck
            clipRect(0f, 0f, size.width, top + h - 1.dp.toPx()) {
                drawSheet(images[i], Offset(x, y), Size(sheetW, sheetH), spread * 7f * (1f - p), line)
            }
        }

        drawPocket(left, top, w, h, r, look)
        if (turn <= 0f) drawFlap(left, top, w, -fold * turn, look.flap, look.outline)
        val s = seal.value
        if (s > 0.01f) drawSeal(Offset(left + w / 2, top + fold - 4.dp.toPx()), 21.dp.toPx() * s, success, onSeal, terminal)
    }
}

/** [front] pocket, dark [inside], [flap] seen from outside, [outline] for the line-drawn Terminal look. */
private class EnvelopeLook(val front: Brush, val inside: Color, val flap: Brush, val outline: Color?)

private fun DrawScope.drawFlap(left: Float, top: Float, w: Float, reach: Float, fill: Brush, outline: Color?) {
    val path = Path().apply {
        moveTo(left + 2.dp.toPx(), top + 3.dp.toPx())
        lineTo(left + w * 0.46f, top + reach * 0.94f)
        quadraticTo(left + w * 0.5f, top + reach * 1.02f, left + w * 0.54f, top + reach * 0.94f)
        lineTo(left + w - 2.dp.toPx(), top + 3.dp.toPx())
        close()
    }
    drawPath(path, fill)
    drawPath(path, outline ?: Color.Black.copy(alpha = 0.14f), style = Stroke((if (outline != null) 1.5f else 1f).dp.toPx(), join = StrokeJoin.Round))
}

/** The front: open in a V, so the sheets are seen going down behind it. */
private fun DrawScope.drawPocket(left: Float, top: Float, w: Float, h: Float, r: Float, look: EnvelopeLook) {
    val dip = h * 0.42f
    val path = Path().apply {
        moveTo(left, top + 6.dp.toPx())
        lineTo(left + w * 0.46f, top + dip)
        quadraticTo(left + w * 0.5f, top + dip * 1.08f, left + w * 0.54f, top + dip)
        lineTo(left + w, top + 6.dp.toPx())
        lineTo(left + w, top + h - r)
        quadraticTo(left + w, top + h, left + w - r, top + h)
        lineTo(left + r, top + h)
        quadraticTo(left, top + h, left, top + h - r)
        close()
    }
    drawPath(path, look.front)
    val seam = look.outline ?: Color.White.copy(alpha = 0.22f)
    drawPath(path, seam, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.drawSheet(image: ImageBitmap?, at: Offset, size: Size, angle: Float, ink: Color) {
    withTransform({ rotate(angle, Offset(at.x + size.width / 2, at.y + size.height)) }) {
        val r = CornerRadius(4.dp.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.16f), at + Offset(0f, 2.dp.toPx()), size, r)
        drawRoundRect(Color.White, at, size, r)
        val pad = 5.dp.toPx()
        if (image != null) {
            // Fitted at the top of the sheet, never stretched.
            val k = min((size.width - 2 * pad) / image.width, (size.height - 2 * pad) / image.height)
            val w = image.width * k
            drawImage(
                image,
                dstOffset = IntOffset((at.x + (size.width - w) / 2).toInt(), (at.y + pad).toInt()),
                dstSize = IntSize(w.toInt().coerceAtLeast(1), (image.height * k).toInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Medium,
            )
        } else {
            for (l in 0 until 5) {
                val y = at.y + pad * 2 + l * 9.dp.toPx()
                val end = at.x + size.width * if (l % 2 == 0) 0.84f else 0.66f
                drawLine(Color(0xFFD5CFC9), Offset(at.x + pad * 1.6f, y), Offset(end, y), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        drawRoundRect(ink.copy(alpha = 0.10f), at, size, r, style = Stroke(1.dp.toPx()))
    }
}

private fun DrawScope.drawSeal(center: Offset, radius: Float, fill: Color, tick: Color, square: Boolean) {
    if (square) {
        drawRect(fill, center - Offset(radius, radius), Size(radius * 2, radius * 2))
    } else {
        drawCircle(fill, radius, center)
        drawCircle(Color.White.copy(alpha = 0.35f), radius * 0.86f, center, style = Stroke(radius * 0.06f))
    }
    val path = Path().apply {
        moveTo(center.x - radius * 0.42f, center.y + radius * 0.04f)
        lineTo(center.x - radius * 0.10f, center.y + radius * 0.36f)
        lineTo(center.x + radius * 0.46f, center.y - radius * 0.30f)
    }
    drawPath(path, tick, style = Stroke(radius * 0.17f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
