package com.powermaxv2.ytdownloader.ui.tools.vault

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.LockClock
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.vault.Capsule
import com.powermaxv2.ytdownloader.core.vault.CapsuleDates
import com.powermaxv2.ytdownloader.core.vault.CapsuleDraft
import com.powermaxv2.ytdownloader.core.vault.CapsulePick
import com.powermaxv2.ytdownloader.core.vault.VaultItem
import com.powermaxv2.ytdownloader.core.vault.VaultUiState
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDates
import com.powermaxv2.ytdownloader.ui.AnimatedCheckbox
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shakeOnAppear
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The time capsules of the Coffre-fort: their list in the open vault, the one being written, the one that opens.

/** What the capsules can ask for; every callback defaults to nothing (screenshot tests). */
data class CapsuleActions(
    val onNew: () -> Unit = {},
    val onEdit: ((CapsuleDraft) -> CapsuleDraft) -> Unit = {},
    val onPick: () -> Unit = {},
    val onRemind: (Boolean) -> Unit = {},
    val onClose: () -> Unit = {},
    val onDrop: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onLeave: () -> Unit = {},
    val onAskDelete: (String?) -> Unit = {},
    val onDelete: () -> Unit = {},
)

/**
 * The capsule: a pill whose two halves part, its light coming out. [open] (0..1) and [shake] (degrees) are read while
 * drawing, so the caller can animate them freely.
 */
@Composable
internal fun CapsuleGlyph(size: Dp, modifier: Modifier = Modifier, shake: () -> Float = { 0f }, open: () -> Float = { 0f }) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val glass = if (LocalTokens.current.isLight) Color(0xFFFFFDF9) else Color(0xFFF3E9E2)
    val rim = Palette.TextPrimary.copy(alpha = 0.14f)
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val o = open()
        val gap = o * s * 0.24f
        if (o > 0.02f) rays(o, accent.start, accent.end, s)
        rotate(32f + shake(), center) {
            translate(top = -gap) { half(s, top = true, terminal, accent.brush, glass, accent.start, rim) }
            translate(top = gap) { half(s, top = false, terminal, accent.brush, glass, accent.start, rim) }
        }
    }
}

private fun DrawScope.half(s: Float, top: Boolean, terminal: Boolean, fill: Brush, glass: Color, line: Color, rim: Color) {
    val w = s * 0.36f
    val h = s * 0.34f
    val left = center.x - w / 2
    val rect = if (top) Rect(left, center.y - h, left + w, center.y) else Rect(left, center.y, left + w, center.y + h)
    val round = CornerRadius(w / 2)
    val flat = CornerRadius(s * 0.02f)
    val path = Path().apply {
        addRoundRect(if (top) RoundRect(rect, round, round, flat, flat) else RoundRect(rect, flat, flat, round, round))
    }
    if (terminal) {
        if (!top) drawPath(path, line.copy(alpha = 0.22f))
        drawPath(path, line, style = Stroke(s * 0.028f))
        return
    }
    if (top) drawPath(path, glass) else drawPath(path, fill)
    if (top) drawPath(path, rim, style = Stroke(s * 0.01f))
    // A gleam along the left side.
    val x = left + w * 0.26f
    val from = if (top) rect.top + w * 0.42f else rect.top + h * 0.14f
    val to = if (top) rect.bottom - h * 0.12f else rect.bottom - w * 0.42f
    drawLine(Color.White.copy(alpha = if (top) 0.95f else 0.45f), Offset(x, from), Offset(x, to), s * 0.035f, StrokeCap.Round)
}

/** Light between the two halves, and a few sparks flying off. */
private fun DrawScope.rays(o: Float, from: Color, to: Color, s: Float) {
    val p = o.coerceIn(0f, 1f)
    drawCircle(Brush.radialGradient(listOf(to.copy(alpha = 0.55f * p), from.copy(alpha = 0.16f * p), Color.Transparent), center, s * 0.62f), s * 0.62f)
    for (i in 0 until 12) {
        val a = i / 12f * 2 * PI.toFloat() + 0.2f
        val d = s * (0.2f + (0.24f + 0.1f * (i % 3)) * p)
        val at = center + Offset(cos(a) * d, sin(a) * d)
        if (i % 2 == 0) {
            val tail = center + Offset(cos(a) * d * 0.82f, sin(a) * d * 0.82f)
            drawLine((if (i % 4 == 0) from else to).copy(alpha = p), tail, at, s * 0.014f, StrokeCap.Round)
        } else {
            drawCircle((if (i % 4 == 1) to else from).copy(alpha = p), s * 0.012f, at)
        }
    }
}

/** The capsules in the open vault: one row each, and the way to make one. */
@Composable
internal fun CapsuleSection(state: VaultUiState, actions: CapsuleActions, zone: ZoneId = ZoneId.systemDefault()) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(2)
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(if (state.capsules.isEmpty()) tr("Capsule temporelle") else tr("Capsules temporelles"))
        if (state.capsules.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CapsuleGlyph(52.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    skinText(tr("Enferme des photos, une vidéo ou un vocal avec un petit mot. Rendez-vous dans un an, ou dans dix.")),
                    color = Palette.TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                )
            }
        } else {
            state.capsules.forEach { capsule ->
                androidx.compose.runtime.key(capsule.id) { CapsuleRow(capsule, state.now, state.capsuleToDelete == capsule.id, actions, zone) }
            }
        }
        if (state.clockJumped) Hint(tr("L'heure du téléphone a fait un bond : Gulp garde la sienne jusqu'au prochain redémarrage."), warning = true)
        if (!state.busy) SideButton(tr("Créer une capsule"), Icons.Rounded.HourglassTop, Modifier.fillMaxWidth(), onClick = actions.onNew)
    }
}

@Composable
private fun CapsuleRow(capsule: Capsule, now: Long, confirming: Boolean, actions: CapsuleActions, zone: ZoneId) {
    val due = capsule.isDue(now)
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    // Touched too early: it shakes, and stays shut.
    var refused by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(refused) {
        if (refused > 0) listOf(-14f, 12f, -8f, 5f, 0f).forEach { shake.animateTo(it, tween(70)) }
    }
    val day = WarrantyDates.long(CapsuleDates.dayOf(capsule.openAt, zone))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (LocalSkin.current == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
            .border(1.dp, if (due && !capsule.opened) accent.start else Palette.Stroke, shape)
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .bounceClick(pressedScale = 0.98f) { if (due) actions.onOpen(capsule.id) else refused++ }
                    .semantics(mergeDescendants = true) { role = Role.Button },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapsuleGlyph(48.dp, shake = { shake.value }, open = { if (capsule.opened) 0.5f else 0f })
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        capsule.title,
                        color = Palette.TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            capsule.opened -> tr("Ouverte · fermée le {0}", WarrantyDates.long(CapsuleDates.dayOf(capsule.createdAt, zone)))
                            due -> tr("C'est le moment, ouvre-la !")
                            else -> "${CapsuleDates.countdown(capsule.openAt, now, zone).replaceFirstChar(Char::uppercase)} · $day"
                        },
                        color = if (due && !capsule.opened) accent.start else Palette.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        fontWeight = if (due && !capsule.opened) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .bounceClick(pressedScale = 0.85f) { actions.onAskDelete(if (confirming) null else capsule.id) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = tr("Supprimer la capsule {0}", capsule.title), tint = Palette.TextTertiary, modifier = Modifier.size(21.dp))
            }
        }
        if (!due) WaitBar(capsule.waited(now))
        AnimatedVisibility(refused > 0 && !due, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Hint(tr("Pas avant le {0}. Patience !", day), modifier = Modifier.padding(horizontal = 8.dp))
        }
        AnimatedVisibility(confirming, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { DeleteQuestion(capsule, actions) }
    }
}

@Composable
private fun DeleteQuestion(capsule: Capsule, actions: CapsuleActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            skinText(
                if (capsule.opened) {
                    tr("Supprimer cette capsule et ce qu'elle contient ?")
                } else {
                    tr("Supprimer cette capsule sans l'avoir ouverte ? Ce qu'elle contient sera perdu pour de bon.")
                },
            ),
            color = Palette.Danger,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 19.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniAction(tr("Oui, supprimer"), Icons.Rounded.DeleteForever, onClick = actions.onDelete)
            MiniAction(tr("Non"), Icons.Rounded.Close) { actions.onAskDelete(null) }
        }
    }
}

/** The part of the wait already gone. */
@Composable
private fun WaitBar(share: Float) {
    val accent = LocalAccent.current
    val track = Palette.Stroke
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(4.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        drawRoundRect(accent.horizontal(), size = Size((size.width * share).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

// MARK: - Writing one

@Composable
internal fun CapsuleEditor(draft: CapsuleDraft, today: LocalDate, actions: CapsuleActions) {
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CapsuleGlyph(108.dp, open = { 0.45f })
        Text(
            skinText(tr("Nouvelle capsule")),
            color = Palette.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalTokens.current.display,
        )
        Spacer(Modifier.height(4.dp))
        Text(tr("Fermée maintenant, ouverte le jour choisi."), color = Palette.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
    Block(0) {
        BlockLabel(tr("Dedans"))
        draft.picks.forEach { pick -> PickRow(pick) { actions.onEdit { d -> d.copy(picks = d.picks - pick, message = null) } } }
        SideButton(tr("Photos, vidéo ou vocal"), Icons.Rounded.AddPhotoAlternate, Modifier.fillMaxWidth(), onClick = actions.onPick)
        QrField(
            tr("Un petit mot"),
            draft.note,
            { v -> actions.onEdit { it.copy(note = v) } },
            singleLine = false,
            placeholder = tr("À nous, dans un an…"),
            maxLength = CapsuleDraft.MAX_NOTE,
        )
        draft.message?.let { Box(Modifier.shakeOnAppear(it)) { Hint(it, warning = true) } }
    }
    Block(1) {
        BlockLabel(tr("Le jour de l'ouverture"))
        OptionChips<Int?>(
            CapsuleDates.PRESETS,
            CapsuleDates.PRESETS.firstOrNull { today.plusMonths(it.toLong()) == draft.date },
            { WarrantyDates.duration(it ?: 0) },
            { m -> actions.onEdit { it.copy(date = today.plusMonths((m ?: 1).toLong())) } },
        )
        DayField(draft.date) { picking = true }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .bounceClick(pressedScale = 0.98f) { actions.onRemind(!draft.remind) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(skinText(tr("Me prévenir ce jour-là")), color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(tr("Un message neutre vers 10 h, sans titre ni détail."), color = Palette.TextSecondary, fontSize = 12.5.sp)
            }
            AnimatedCheckbox(draft.remind)
        }
    }
    Block(2) {
        BlockLabel(tr("Son titre"))
        QrField(
            tr("Visible avant l'ouverture"),
            draft.title,
            { v -> actions.onEdit { it.copy(title = v) } },
            placeholder = tr("Notre été à la mer"),
            maxLength = CapsuleDraft.MAX_TITLE,
        )
    }
    val problem = draft.problem(today)
    MainButton(tr("Fermer la capsule"), icon = Icons.Rounded.LockClock, enabled = problem == null, modifier = Modifier.staggeredEntrance(3), onClick = actions.onClose)
    if (problem != null) Hint(problem, modifier = Modifier.padding(horizontal = 8.dp))
    SideButton(tr("Abandonner"), Icons.AutoMirrored.Rounded.ArrowBack, Modifier.fillMaxWidth(), onClick = actions.onDrop)
    Hint(
        tr("C'est un jeu, pas une serrure : tout est chiffré comme le reste du coffre, mais quelqu'un qui a ton code et change la date du " +
            "téléphone peut l'ouvrir plus tôt. Si tu quittes l'outil avant de la fermer, ce brouillon s'efface."),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
    if (picking) {
        DayPicker(draft.date, today, onClose = { picking = false }) { day ->
            picking = false
            actions.onEdit { it.copy(date = day) }
        }
    }
}

@Composable
private fun Block(index: Int, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index)
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun PickRow(pick: CapsulePick, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(kindIcon(pick.kind), contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(pick.name, color = Palette.TextPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Box(Modifier.size(48.dp).bounceClick(pressedScale = 0.85f, onClick = onRemove), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, contentDescription = tr("Retirer {0}", pick.name), tint = Palette.TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DayField(date: LocalDate?, onClick: () -> Unit) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .bounceClick(pressedScale = 0.98f, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clip(shape)
            .background(if (skin == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            date?.let(WarrantyDates::long) ?: tr("Choisir une autre date"),
            color = if (date == null) Palette.TextSecondary else Palette.TextPrimary,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(date: LocalDate?, today: LocalDate, onClose: () -> Unit, onPicked: (LocalDate) -> Unit) {
    val last = CapsuleDates.latest(today)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = WarrantyDates.toPicker(date ?: today.plusYears(1)),
        yearRange = today.year..last.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                WarrantyDates.fromPicker(utcTimeMillis).let { it.isAfter(today) && !it.isAfter(last) }
            override fun isSelectableYear(year: Int) = year in today.year..last.year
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
        confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { onPicked(WarrantyDates.fromPicker(it)) } ?: onClose() }) { Text(tr("Choisir")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Annuler"), color = Palette.TextSecondary) } },
    ) {
        DatePicker(state, colors = colors, title = { Text(tr("Ouverture de la capsule"), modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) })
    }
}

// MARK: - Opening one

/** An opened capsule. [fresh]: it opens now, shaking, then its halves part and its contents come out one by one. */
@Composable
internal fun CapsuleOpened(
    capsule: Capsule,
    fresh: Boolean,
    confirming: Boolean,
    thumbs: Map<String, ImageBitmap>,
    onView: (VaultItem) -> Unit,
    actions: CapsuleActions,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val open = remember(capsule.id) { Animatable(if (fresh) 0f else 1f) }
    val shake = remember(capsule.id) { Animatable(0f) }
    var out by remember(capsule.id) { mutableStateOf(!fresh) }
    LaunchedEffect(capsule.id) {
        if (!fresh) return@LaunchedEffect
        delay(260)
        listOf(-7f, 7f, -11f, 11f, -15f, 15f, 0f).forEach { shake.animateTo(it, tween(75)) }
        launch { open.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 130f)) }
        delay(240)
        out = true
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CapsuleGlyph(
            190.dp,
            Modifier.semantics { contentDescription = tr("Capsule ouverte") },
            shake = { shake.value },
            open = { open.value },
        )
        Text(
            capsule.title,
            color = Palette.TextPrimary,
            fontSize = 25.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalTokens.current.display,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(tr("Fermée le {0}", WarrantyDates.long(CapsuleDates.dayOf(capsule.createdAt, zone))), color = Palette.TextSecondary, fontSize = 14.sp)
    }
    if (out) {
        if (capsule.note.isNotBlank()) {
            Text(
                tr("« {0} »", capsule.note),
                color = Palette.TextPrimary,
                fontSize = 18.sp,
                lineHeight = 26.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .rise(0, fresh)
                    .toolCard()
                    .padding(20.dp),
            )
        }
        if (capsule.files.isNotEmpty()) {
            VaultGrid(capsule.files, thumbs, emptySet(), onClick = onView, onLongClick = onView, modifier = Modifier.rise(1, fresh))
        }
        if (confirming) {
            Box(Modifier.fillMaxWidth().toolCard().padding(12.dp)) { DeleteQuestion(capsule, actions) }
        } else {
            SideButton(tr("Retour au coffre"), Icons.AutoMirrored.Rounded.ArrowBack, Modifier.fillMaxWidth(), onClick = actions.onLeave)
            SideButton(tr("Supprimer la capsule"), Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth()) { actions.onAskDelete(capsule.id) }
        }
    }
}

/** Springs up from the capsule above. */
@Composable
private fun Modifier.rise(index: Int, animate: Boolean): Modifier {
    val p = remember { Animatable(if (animate) 0f else 1f) }
    val fade = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (!animate) return@LaunchedEffect
        delay(index * 160L)
        launch { fade.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
        p.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 220f))
    }
    return graphicsLayer {
        alpha = fade.value
        translationY = (1f - p.value) * -90.dp.toPx()
        scaleX = 0.6f + 0.4f * p.value
        scaleY = 0.6f + 0.4f * p.value
    }
}
