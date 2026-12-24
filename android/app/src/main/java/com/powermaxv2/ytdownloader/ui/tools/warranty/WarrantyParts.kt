package com.powermaxv2.ytdownloader.ui.tools.warranty

import androidx.compose.ui.platform.LocalDensity
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.FitText
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.warranty.Price
import com.powermaxv2.ytdownloader.core.warranty.ReminderChoice
import com.powermaxv2.ytdownloader.core.warranty.Warranty
import com.powermaxv2.ytdownloader.core.warranty.WarrantyController
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDates
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDraft
import com.powermaxv2.ytdownloader.core.warranty.WarrantyExportState
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.LocalHaptics
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tick
import com.powermaxv2.ytdownloader.ui.tools.DoneHeader
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.bytes
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.CardColumn
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.preview.ZoomState
import com.powermaxv2.ytdownloader.ui.tools.preview.zoomable
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField
import java.time.LocalDate

/** Draws a kept picture from its name; the screenshot tests put their own in. */
internal val LocalWarrantyPhoto = staticCompositionLocalOf<@Composable (String, Modifier, ContentScale) -> Unit> {
    { name, modifier, scale ->
        val file = remember(name) { App.instance.warranties.photo(name) }
        AsyncImage(model = file, contentDescription = null, contentScale = scale, modifier = modifier)
    }
}

@Composable
private fun skinText(text: String): String = if (LocalSkin.current == Skin.TERMINAL) text.uppercase() else text

// MARK: - Ring

/** Colour of the time left: calm, then the accent in the last two months, red in the last month, grey once over. */
@Composable
private fun leftColor(end: LocalDate, today: LocalDate): Color {
    val days = WarrantyDates.daysLeft(end, today)
    return when {
        days < 0 -> Palette.TextTertiary
        days <= 30 -> Palette.Danger
        days <= 61 -> LocalAccent.current.end
        else -> Palette.Success
    }
}

/** The time left as a ring that fills up once, its number in the middle. The text beside it says the same: silent for TalkBack. */
@Composable
internal fun TimeRing(w: Warranty, today: LocalDate, modifier: Modifier = Modifier, size: Dp = 56.dp, ink: Color = Palette.TextPrimary, delayMs: Int = 0) {
    val fraction = WarrantyDates.fractionLeft(w, today)
    val (number, unit) = WarrantyDates.short(w.end, today)
    val over = WarrantyDates.isOver(w.end, today)
    val color = leftColor(w.end, today)
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(fraction) { sweep.animateTo(fraction, tween(900, delayMillis = delayMs, easing = FastOutSlowInEasing)) }
    val square = LocalSkin.current == Skin.TERMINAL
    Box(modifier.size(size).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.095f
            val inset = Offset(stroke / 2, stroke / 2)
            val box = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(ink.copy(alpha = 0.12f), 0f, 360f, false, inset, box, style = Stroke(stroke))
            val angle = 360f * sweep.value
            // Never quite empty while the warranty runs.
            if (!over) {
                drawArc(color, -90f, angle.coerceAtLeast(4f), false, inset, box, style = Stroke(stroke, cap = if (square) StrokeCap.Butt else StrokeCap.Round))
            }
        }
        if (over) {
            Text(unit, color = Palette.TextTertiary, fontSize = (size.value * 0.23f).sp, fontWeight = FontWeight.Bold)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val numberSize = size.value * 0.32f
                Text(number, color = ink, fontSize = numberSize.sp, lineHeight = numberSize.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(unit, color = ink.copy(alpha = 0.65f), fontSize = (size.value * 0.18f).sp, lineHeight = (size.value * 0.2f).sp, maxLines = 1)
            }
        }
    }
}

// MARK: - List

@Composable
internal fun WarrantyRow(w: Warranty, today: LocalDate, index: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val over = WarrantyDates.isOver(w.end, today)
    val remaining = WarrantyDates.remaining(w.end, today)
    Row(
        modifier
            .fillMaxWidth()
            .staggeredEntrance(if (index < 8) index + 2 else 0)
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .toolCard()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimeRing(w, today, delayMs = 120 + index.coerceAtMost(8) * 60)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                w.name,
                color = if (over) Palette.TextSecondary else Palette.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                remaining.replaceFirstChar { it.uppercase() },
                color = if (WarrantyDates.daysLeft(w.end, today) in 0..30) Palette.Danger else Palette.TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
            Text(
                listOf(w.store, (if (over) tr("le ") else tr("jusqu'au ")) + WarrantyDates.long(w.end)).filter { it.isNotBlank() }.joinToString(" · "),
                color = Palette.TextTertiary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        w.photos.firstOrNull()?.let { photo ->
            Spacer(Modifier.width(10.dp))
            LocalWarrantyPhoto.current(
                photo,
                Modifier
                    .size(width = 42.dp, height = 56.dp)
                    .clip(RoundedCornerShape(LocalTokens.current.fieldRadius / 3))
                    .background(Palette.TextPrimary.copy(alpha = 0.06f)),
                ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalTokens.current
    val shape = RoundedCornerShape(tokens.fieldRadius)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (tokens.isLight) Palette.Surface else Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .heightIn(min = 50.dp)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = Palette.TextTertiary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(tr("Objet, magasin, note…"), color = Palette.TextTertiary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = query,
                onValueChange = { onQuery(it.take(60)) },
                singleLine = true,
                textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontFamily = tokens.body),
                cursorBrush = SolidColor(LocalAccent.current.start),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = tr("Rechercher une fiche") },
            )
        }
        if (query.isNotEmpty()) IconTouch(Icons.Rounded.Close, tr("Effacer la recherche")) { onQuery("") } else Spacer(Modifier.width(14.dp))
    }
}

@Composable
private fun IconTouch(icon: ImageVector, label: String, tint: Color = Palette.TextSecondary, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).bounceClick(pressedScale = 0.85f, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** An unfinished card waits here, also after Android closed Gulp. */
@Composable
internal fun DraftBanner(draft: WarrantyDraft, actions: WarrantyActions, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onClick = actions.onNew)
            .toolCard()
            .background(LocalAccent.current.tint(0.10f))
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Edit, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(skinText(tr("Fiche à terminer")), color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                draft.name.ifBlank { tr("Sans nom pour l'instant") },
                color = Palette.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconTouch(Icons.Rounded.Close, tr("Abandonner cette fiche"), onClick = actions.onDrop)
    }
}

@Composable
internal fun UndoBar(name: String, onUndo: () -> Unit) {
    val tokens = LocalTokens.current
    val shape = RoundedCornerShape(tokens.buttonRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(tokens.toastBackground)
            .border(1.dp, tokens.toastText.copy(alpha = 0.22f), shape)
            .padding(start = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tr("« {0} » supprimé", name),
            color = tokens.toastText,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.height(52.dp).bounceClick(pressedScale = 0.92f, onClick = onUndo).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(skinText(tr("Annuler")), color = Palette.Accent2, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// MARK: - Printer and ticket

/** Steps of the print: a line, a pause, another line, like a real receipt printer. */
private val PRINT_STEPS = listOf(0.22f, 0.45f, 0.72f, 1f)

/**
 * The [ticket] coming out of a printer's slot, line after line; [stow] (0..1) pulls it back in. The slot's height is
 * there from the start: only the drawing layer moves, nothing is measured again.
 */
@Composable
internal fun PrintedTicket(slow: Boolean, stow: () -> Float = { 0f }, ticket: @Composable () -> Unit) {
    val out = remember { Animatable(0f) }
    val view = LocalView.current
    val haptics = LocalHaptics.current
    LaunchedEffect(Unit) {
        PRINT_STEPS.forEachIndexed { i, step ->
            if (slow) view.tick(haptics)
            if (i == PRINT_STEPS.lastIndex) {
                out.animateTo(step, spring(dampingRatio = 0.72f, stiffness = 170f))
            } else {
                out.animateTo(step, tween(if (slow) 210 else 90, delayMillis = if (slow) 110 else 0, easing = FastOutSlowInEasing))
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .padding(top = PRINTER_HEIGHT / 2)
                .fillMaxWidth()
                .clipToBounds()
                .padding(horizontal = 22.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        // Past 1 the spring would show a gap above the paper: the ticket is a little taller than the slot.
                        val p = out.value * (1f - stow())
                        translationY = (p - 1f) * size.height
                    },
            ) { ticket() }
        }
        Printer()
    }
}

private val PRINTER_HEIGHT = 34.dp

/** The bar the ticket comes out of: dark body, slot, a small light. */
@Composable
private fun Printer() {
    val skin = LocalSkin.current
    val accent = LocalAccent.current.start
    val body = when (skin) {
        Skin.CLASSIC -> Color(0xFF3A2620)
        Skin.PAPER -> Palette.TextPrimary
        Skin.TERMINAL -> Palette.Surface2
    }
    val edge = if (skin == Skin.TERMINAL) accent.copy(alpha = 0.6f) else Color.Transparent
    val radius = if (skin == Skin.TERMINAL) 4.dp else 14.dp
    Canvas(Modifier.fillMaxWidth().height(PRINTER_HEIGHT)) {
        val r = CornerRadius(radius.toPx())
        drawRoundRect(body, cornerRadius = r)
        drawRoundRect(edge, cornerRadius = r, style = Stroke(1.dp.toPx()))
        val slot = 6.dp.toPx()
        drawRoundRect(
            Color.Black.copy(alpha = 0.55f),
            topLeft = Offset(16.dp.toPx(), size.height / 2 - slot / 2),
            size = Size(size.width - 32.dp.toPx(), slot),
            cornerRadius = CornerRadius(slot / 2),
        )
        drawCircle(accent, radius = 2.5.dp.toPx(), center = Offset(size.width - 9.dp.toPx(), 9.dp.toPx()))
    }
}

/** Paper torn off a roll: straight on top, teeth at the bottom. */
private val TicketShape: Shape = GenericShape { size, _ ->
    val teeth = 26
    val step = size.width / teeth
    val depth = step * 0.62f
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height - depth)
    for (i in teeth - 1 downTo 0) {
        lineTo(step * (i + 0.5f), size.height)
        lineTo(step * i, size.height - depth)
    }
    close()
}

/** Ink and paper of the ticket: thermal paper, or the console's own colours. */
@Composable
private fun ticketInk(): Color = if (LocalSkin.current == Skin.TERMINAL) Palette.TextPrimary else Color(0xFF2A0F0A)

@Composable
private fun ticketFont(): FontFamily = if (LocalTokens.current.mono) LocalTokens.current.body else FontFamily.Monospace

@Composable
private fun TicketPaper(content: @Composable () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val paper = when (LocalSkin.current) {
        Skin.CLASSIC -> Color(0xFFFFF8EF)
        Skin.PAPER -> Color.White
        Skin.TERMINAL -> Palette.Surface
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TicketShape)
            .background(paper)
            .then(if (terminal) Modifier.border(1.dp, LocalAccent.current.start.copy(alpha = 0.5f), TicketShape) else Modifier)
            .padding(start = 20.dp, end = 20.dp, top = 34.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun Dashes() {
    val ink = ticketInk()
    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
        drawLine(
            ink.copy(alpha = 0.45f), Offset(0f, center.y), Offset(size.width, center.y), 1.4.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
        )
    }
}

@Composable
private fun TicketLine(label: String, value: String) {
    val ink = ticketInk()
    // With big letters there is no room for both on one line: the value goes under its label.
    if (LocalDensity.current.fontScale > 1.25f) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
            Text(label, color = ink.copy(alpha = 0.65f), fontSize = 13.sp, fontFamily = ticketFont())
            Text(value, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = ticketFont())
        }
        return
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = ink.copy(alpha = 0.65f), fontSize = 13.sp, fontFamily = ticketFont())
        Text(
            value, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = ticketFont(),
            textAlign = TextAlign.End, modifier = Modifier.weight(1f),
        )
    }
}

/** Bars drawn from the card's id: only an ornament. */
@Composable
private fun Barcode(seed: String) {
    val ink = ticketInk()
    Canvas(Modifier.fillMaxWidth().height(34.dp)) {
        var x = 0f
        var h = seed.hashCode()
        val unit = 1.6.dp.toPx()
        while (x < size.width) {
            h = h * 1_103_515_245 + 12_345
            val bar = (1 + (h ushr 16 and 3)) * unit * 0.6f
            if (x + bar <= size.width) drawRect(ink, Offset(x, 0f), Size(bar, size.height))
            x += bar + (1 + (h ushr 20 and 1)) * unit
        }
    }
}

/** The card as a receipt. */
@Composable
internal fun TicketFace(w: Warranty, today: LocalDate) = TicketPaper {
    val ink = ticketInk()
    val over = WarrantyDates.isOver(w.end, today)
    val remaining = WarrantyDates.remaining(w.end, today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (w.store.isNotBlank()) {
                Text(
                    w.store.uppercase(), color = ink.copy(alpha = 0.65f), fontSize = 13.sp, letterSpacing = 1.5.sp,
                    fontFamily = ticketFont(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                w.name, color = ink, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        TimeRing(w, today, size = 78.dp, ink = ink, delayMs = 400)
    }
    Text(
        if (over) tr("Garantie {0}", remaining) else remaining.replaceFirstChar { it.uppercase() },
        color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = ticketFont(),
    )
    Dashes()
    TicketLine(tr("Acheté le"), WarrantyDates.long(w.purchase))
    TicketLine(tr("Garantie"), WarrantyDates.duration(w.months))
    TicketLine(tr("Jusqu'au"), WarrantyDates.long(w.end))
    w.priceCents?.let { TicketLine(tr("Prix"), Price.format(it)) }
    if (w.note.isNotBlank()) {
        Dashes()
        Text(w.note, color = ink, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = ticketFont())
    }
    Dashes()
    Barcode(w.id)
}

/** What a card looks like, before there is one. */
@Composable
internal fun SampleTicket() = TicketPaper {
    val ink = ticketInk()
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            tr("Ton prochain achat"), color = ink, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalTokens.current.display, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        Dashes()
        TicketLine(tr("1 photo du ticket"), tr("gardée ici"))
        TicketLine(tr("1 date de fin"), tr("calculée"))
        TicketLine(tr("2 rappels"), tr("30 j et 7 j avant"))
        Dashes()
        Barcode("gulp")
    }
}

// MARK: - Pictures

@Composable
internal fun PhotoStrip(
    photos: List<String>,
    onView: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRemove: ((String) -> Unit)? = null,
    importing: Int = 0,
) {
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius / 1.5f)
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        photos.forEachIndexed { i, name ->
            Box {
                LocalWarrantyPhoto.current(
                    name,
                    Modifier
                        .bounceClick(pressedScale = 0.95f) { onView(name) }
                        .semantics {
                            contentDescription = tr("Agrandir la photo {0}", i + 1)
                            role = Role.Button
                        }
                        .size(width = 96.dp, height = 128.dp)
                        .clip(shape)
                        .background(Palette.TextPrimary.copy(alpha = 0.06f))
                        .border(1.dp, Palette.Stroke, shape),
                    ContentScale.Crop,
                )
                onRemove?.let { remove ->
                    Box(
                        Modifier.align(Alignment.TopEnd).size(48.dp).bounceClick(pressedScale = 0.85f) { remove(name) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, contentDescription = tr("Retirer la photo {0}", i + 1), tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
        if (importing > 0) {
            Box(Modifier.size(width = 96.dp, height = 128.dp).clip(shape).background(Palette.TextPrimary.copy(alpha = 0.08f)).shimmer())
        }
    }
}

/** A picture full screen, to read the small print. */
@Composable
internal fun PhotoViewer(name: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val zoom = remember { ZoomState() }
        val scope = rememberCoroutineScope()
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f))) {
            LocalWarrantyPhoto.current(
                name,
                Modifier.fillMaxSize().semantics { contentDescription = tr("Photo du ticket") }.zoomable(zoom, scope),
                ContentScale.Fit,
            )
            Box(Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(8.dp)) {
                IconTouch(Icons.Rounded.Close, tr("Fermer la photo"), tint = Color.White, onClick = onClose)
            }
        }
    }
}

// MARK: - Editor

private const val OTHER = 0

/** [SideButton] inside a card: Papier's white one would vanish on a white card, so it takes the fields' cream there. */
@Composable
private fun InnerButton(text: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    if (LocalSkin.current != Skin.PAPER) {
        SideButton(text, icon, modifier, onClick = onClick)
        return
    }
    Row(
        modifier
            .bounceClick(onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface2)
            .height(50.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(19.dp))
        FitText(text, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun EditorStep(
    draft: WarrantyDraft,
    importing: Int,
    today: LocalDate,
    actions: WarrantyActions,
    onView: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CardColumn(Modifier.staggeredEntrance(0).animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))) {
            BlockLabel(tr("Le ticket"))
            if (draft.photos.isNotEmpty() || importing > 0) PhotoStrip(draft.photos, onView, onRemove = actions.onRemovePhoto, importing = importing)
            if (draft.photos.size < WarrantyController.MAX_PHOTOS) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InnerButton(tr("Photo"), Icons.Rounded.PhotoCamera, Modifier.weight(1f), onClick = actions.onShoot)
                    InnerButton(tr("Image, PDF"), Icons.Rounded.PhotoLibrary, Modifier.weight(1f), onClick = actions.onPick)
                }
            }
            if (draft.photos.isEmpty()) Hint(tr("Facultatif. Gulp garde une copie de 2000 px au plus, sans le lieu de prise de vue."))
        }
        CardColumn(Modifier.staggeredEntrance(1)) {
            BlockLabel(tr("L'achat"))
            QrField(tr("Objet"), draft.name, { v -> actions.onDraft { it.copy(name = v) } }, placeholder = tr("Lave-linge, casque…"), maxLength = 80)
            QrField(tr("Magasin (facultatif)"), draft.store, { v -> actions.onDraft { it.copy(store = v) } }, maxLength = 60)
            DateField(draft.purchase) { picking = true }
            QrField(
                tr("Prix en euros (facultatif)"), draft.price, { v -> actions.onDraft { it.copy(price = v) } },
                keyboard = KeyboardType.Decimal, placeholder = "49,90", maxLength = 14,
            )
            QrField(
                tr("Note (facultatif)"), draft.note, { v -> actions.onDraft { it.copy(note = v) } },
                singleLine = false, placeholder = tr("Numéro de série, contact…"), maxLength = 500,
            )
        }
        CardColumn(Modifier.staggeredEntrance(2).animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))) {
            BlockLabel(tr("Durée de garantie"))
            OptionChips(
                WarrantyDates.PRESETS + OTHER,
                draft.preset ?: OTHER,
                { if (it == OTHER) tr("Autre") else WarrantyDates.duration(it) },
                { m -> actions.onDraft { it.copy(preset = m.takeIf { v -> v != OTHER }) } },
            )
            AnimatedVisibility(draft.preset == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                QrField(
                    tr("Durée en mois"), draft.otherMonths, { v -> actions.onDraft { it.copy(otherMonths = v.filter(Char::isDigit)) } },
                    keyboard = KeyboardType.Number, placeholder = "18", maxLength = 3,
                )
            }
            val months = draft.months
            Text(
                if (months == null) tr("Fin de garantie : à compléter") else tr("Fin de garantie : {0}", WarrantyDates.long(WarrantyDates.end(draft.purchase, months))),
                color = if (months == null) Palette.TextTertiary else LocalAccent.current.start,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Hint(tr("2 ans est un simple repère : mets la durée écrite sur ton ticket ou ton contrat."))
        }
        CardColumn(Modifier.staggeredEntrance(3)) {
            BlockLabel(tr("Me prévenir"))
            OptionChips(ReminderChoice.entries.toList(), draft.reminders, { it.label }, { r -> actions.onDraft { it.copy(reminders = r) } })
            if (draft.reminders != ReminderChoice.NONE) Hint(tr("Une notification vers 10 h. Android peut la décaler un peu pour économiser la batterie."))
        }
        val problem = draft.problem
        val ready = problem == null && importing == 0
        MainButton(
            tr("Enregistrer"),
            subtitle = if (importing > 0) tr("Lecture de la photo…") else null,
            icon = Icons.Rounded.Check,
            enabled = ready,
            modifier = Modifier.staggeredEntrance(4),
            onClick = actions.onSave,
        )
        if (problem != null) Hint(problem, modifier = Modifier.padding(horizontal = 8.dp))
        SideButton(
            if (draft.id == null) tr("Abandonner cette fiche") else tr("Abandonner les changements"),
            Icons.Rounded.Close,
            Modifier.fillMaxWidth(),
            onClick = actions.onDrop,
        )
    }
    if (picking) {
        PurchaseDatePicker(draft.purchase, today, onClose = { picking = false }) { date ->
            picking = false
            actions.onDraft { it.copy(purchase = date) }
        }
    }
}

@Composable
private fun DateField(date: LocalDate, onClick: () -> Unit) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.98f, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clip(shape)
            .background(if (skin == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
            .border(1.dp, if (skin == Skin.PAPER) Palette.TextPrimary.copy(alpha = 0.1f) else Palette.Stroke, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (skin == Skin.TERMINAL) tr("> DATE D'ACHAT") else tr("Date d'achat"),
                color = Palette.TextTertiary,
                fontSize = 11.5.sp,
                letterSpacing = if (skin == Skin.TERMINAL) 1.sp else 0.sp,
            )
            Spacer(Modifier.height(2.dp))
            Text(WarrantyDates.long(date), color = Palette.TextPrimary, fontSize = 16.sp)
        }
        Icon(Icons.Rounded.CalendarMonth, contentDescription = tr("Changer la date"), tint = LocalAccent.current.start, modifier = Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurchaseDatePicker(date: LocalDate, today: LocalDate, onClose: () -> Unit, onPicked: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = WarrantyDates.toPicker(date),
        yearRange = minOf(1990, date.year)..maxOf(today.year, date.year),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !WarrantyDates.fromPicker(utcTimeMillis).isAfter(today)
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    val colors = DatePickerDefaults.colors(
        containerColor = Palette.Surface,
        titleContentColor = Palette.TextSecondary,
        headlineContentColor = Palette.TextPrimary,
        weekdayContentColor = Palette.TextSecondary,
        subheadContentColor = Palette.TextPrimary,
        navigationContentColor = Palette.TextPrimary,
        yearContentColor = Palette.TextPrimary,
        dayContentColor = Palette.TextPrimary,
        dividerColor = Palette.Stroke,
    )
    DatePickerDialog(
        onDismissRequest = onClose,
        colors = colors,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPicked(WarrantyDates.fromPicker(it)) } ?: onClose() }) { Text(tr("Choisir")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Annuler"), color = Palette.TextSecondary) } },
    ) {
        DatePicker(
            state,
            colors = colors,
            title = { Text(tr("Date d'achat"), modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}

// MARK: - Export

@Composable
internal fun ExportCard(export: WarrantyExportState, title: String, actions: WarrantyActions) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (export) {
            WarrantyExportState.None -> Unit
            WarrantyExportState.Working -> {
                Box(Modifier.fillMaxWidth().toolCard().shimmer().padding(20.dp), contentAlignment = Alignment.Center) {
                    Text(tr("Préparation du fichier…"), color = Palette.TextSecondary, fontSize = 14.sp)
                }
                SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCloseExport)
            }
            is WarrantyExportState.Failed -> {
                ToolErrorCard(export.message, title = tr("L'export n'a pas abouti"))
                SideButton(tr("Fermer"), Icons.Rounded.Close, Modifier.fillMaxWidth(), onClick = actions.onCloseExport)
            }
            is WarrantyExportState.Done -> {
                Column(Modifier.fillMaxWidth().toolCard().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    DoneHeader(title, "${export.saved.name} · ${bytes(export.saved.size)}")
                    Spacer(Modifier.height(4.dp))
                    Text(export.saved.location, color = Palette.TextTertiary, fontSize = 12.5.sp)
                }
                SendTo(listOf(export.saved))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SideButton(tr("Ouvrir"), Icons.Rounded.OpenInNew, Modifier.weight(1f)) { actions.onOpenFile(export.saved) }
                    SideButton(tr("Partager"), Icons.Rounded.Share, Modifier.weight(1f)) { actions.onShareFile(export.saved) }
                }
                SideButton(tr("Fermer"), Icons.Rounded.Close, Modifier.fillMaxWidth(), onClick = actions.onCloseExport)
            }
        }
    }
}
