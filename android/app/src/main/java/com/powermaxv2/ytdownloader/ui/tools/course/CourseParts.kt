package com.powermaxv2.ytdownloader.ui.tools.course

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.course.CourseExport
import com.powermaxv2.ytdownloader.core.course.CourseFormat
import com.powermaxv2.ytdownloader.core.course.CourseInfo
import com.powermaxv2.ytdownloader.core.course.CourseMark
import com.powermaxv2.ytdownloader.core.course.CourseMoment
import com.powermaxv2.ytdownloader.core.course.CourseOpen
import com.powermaxv2.ytdownloader.core.course.CoursePieces
import com.powermaxv2.ytdownloader.core.course.CourseRec
import com.powermaxv2.ytdownloader.core.course.CourseSearch
import com.powermaxv2.ytdownloader.core.course.CourseSpace
import com.powermaxv2.ytdownloader.core.course.CourseStep
import com.powermaxv2.ytdownloader.core.course.CourseText
import com.powermaxv2.ytdownloader.core.course.CourseTick
import com.powermaxv2.ytdownloader.core.course.CourseUiState
import com.powermaxv2.ytdownloader.core.course.CourseWork
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recorder.Memos
import com.powermaxv2.ytdownloader.core.recorder.RecPhase
import com.powermaxv2.ytdownloader.core.recorder.RecorderController
import com.powermaxv2.ytdownloader.core.voice.VoiceModelFiles
import com.powermaxv2.ytdownloader.core.voice.VoiceText
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.DoneHeader
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.SwitchRow
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.dossier.LineField
import com.powermaxv2.ytdownloader.ui.tools.dossier.SquareButton
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField
import com.powermaxv2.ytdownloader.ui.tools.recorder.LiveBars
import com.powermaxv2.ytdownloader.ui.tools.recorder.PlayButton
import com.powermaxv2.ytdownloader.ui.tools.recorder.RecTimer
import com.powermaxv2.ytdownloader.ui.tools.recorder.RecordButton
import com.powermaxv2.ytdownloader.ui.tools.recorder.RoundAction
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import com.powermaxv2.ytdownloader.ui.tools.voice.ListeningRing
import com.powermaxv2.ytdownloader.ui.tools.voice.VoiceWave
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sin

// The screens of Mes cours en texte: the library, the recording with its marks, the lesson being written, the lesson.

/** Asks for a second touch: true during the few seconds when the next touch counts. */
@Composable
private fun rememberTwice(): Pair<Boolean, () -> Unit> {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(3_500)
            sure = false
        }
    }
    return sure to { sure = true }
}

@Composable
private fun TwiceButton(text: String, again: String, onClick: () -> Unit) {
    val (sure, ask) = rememberTwice()
    SideButton(if (sure) again else text, if (sure) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth()) { if (sure) onClick() else ask() }
}

// MARK: - Library

@Composable
internal fun LibraryView(state: CourseUiState, micDenied: Boolean, actions: CourseActions) {
    if (state.damaged > 0) ToolErrorCard(if (state.damaged > 1) tr("{0} cours étaient abîmés : Gulp a sauvé ce qui se lisait encore.", state.damaged) else tr("Un cours était abîmé : Gulp a sauvé ce qui se lisait encore."))
    state.failure?.takeIf { it.id == null }?.let {
        ToolErrorCard(it.message, it.debug)
        SideButton(tr("Fermer"), Icons.Rounded.Close, Modifier.fillMaxWidth(), onClick = actions.onCloseFailure)
    }
    if (micDenied) {
        ToolErrorCard(tr("Le micro est refusé à Gulp. Autorise-le dans ses réglages (Autorisations, puis Micro) et reviens ici."))
        SideButton(tr("Ouvrir les réglages"), Icons.Rounded.Mic, Modifier.fillMaxWidth(), onClick = actions.onMicSettings)
    }
    val work = state.work
    if (work != null && work.id == null) {
        WorkCard(work, actions.onCancelWork)
        return
    }
    if (!state.loaded) return
    if (state.courses.isEmpty()) {
        Column(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(18.dp)) {
            LessonLoop(Modifier.fillMaxWidth().height(150.dp))
            Spacer(Modifier.height(14.dp))
            Text(tr("Écoute. Gulp prend les notes."), color = Palette.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, fontFamily = LocalTokens.current.display)
            Spacer(Modifier.height(4.dp))
            Text(
                tr("Pose le téléphone près du prof et touche le drapeau quand ça devient important. À la fin, le cours est écrit, découpé en moments, et tu y cherches un mot."),
                color = Palette.TextSecondary,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
        }
    }
    val room = if (state.recordableMs < CourseSpace.MAX_MS) tr("Il reste de la place pour {0}", CourseText.length(state.recordableMs)) else tr("Jusqu'à trois heures")
    MainButton(tr("Enregistrer un cours"), Modifier.staggeredEntrance(1), subtitle = room, icon = Icons.Rounded.Mic, enabled = state.work == null, onClick = actions.onRecord)
    SideButton(tr("J'ai déjà l'enregistrement"), Icons.Rounded.AudioFile, Modifier.fillMaxWidth().staggeredEntrance(2), onClick = actions.onImport)
    if (state.courses.isNotEmpty()) {
        BlockLabel(if (state.courses.size > 1) tr("Mes {0} cours", state.courses.size) else tr("Mon cours"), Modifier.padding(horizontal = 4.dp))
        state.courses.forEachIndexed { i, info ->
            key(info.id) { CourseRow(info, state.work?.takeIf { it.id == info.id }, i, actions.onOpen) }
        }
    }
    if (!state.modelReady) Hint(tr("La première fois, Gulp télécharge son modèle français ({0}). Ensuite tout marche sans réseau.", VoiceModelFiles.downloadLabel), modifier = Modifier.padding(horizontal = 8.dp))
    Hint(tr("Demande l'accord du prof avant de l'enregistrer."), modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
private fun CourseRow(info: CourseInfo, work: CourseWork?, order: Int, onOpen: (String) -> Unit) {
    val accent = LocalAccent.current.start
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(order + 3)
            .bounceClick(pressedScale = 0.98f) { onOpen(info.id) }
            .semantics(mergeDescendants = true) { role = Role.Button }
            .toolCard()
            .padding(16.dp),
    ) {
        Text(info.title, color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(facts(info), color = Palette.TextTertiary, fontSize = 12.5.sp)
        if (info.wave.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            VoiceWave(Memos.downsample(info.wave, 56), progress = if (info.written) 1f else work?.progress?.coerceAtLeast(0f) ?: info.progress, live = work != null, height = 26f)
        }
        val status = when {
            work != null -> tr("En train de s'écrire")
            info.written -> null
            info.heardMs > 0 -> tr("Écrit à {0} %, à reprendre", (info.progress * 100).toInt())
            else -> tr("À écrire")
        }
        if (status != null) {
            Spacer(Modifier.height(8.dp))
            Text(status, color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun facts(info: CourseInfo, moments: Boolean = true): String {
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(info.createdAt), ZoneId.systemDefault())
    return listOfNotNull(
        CourseText.date(at),
        info.durationMs.takeIf { it > 0 }?.let(CourseText::length),
        CourseText.momentsLabel(info.moments).takeIf { info.written && moments },
    ).joinToString(" · ")
}

/** The loop of the empty library: the voice runs along the top, and becomes lines of text cut by a flag. */
@Composable
private fun LessonLoop(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "lesson").animateFloat(0f, 1f, infiniteRepeatable(tween(6_000, easing = LinearEasing)), label = "lessonT")
    LessonDrawing({ t.value }, modifier)
}

/** One moment of [LessonLoop]; [at] goes from 0 to 1 and is read while drawing. */
@Composable
internal fun LessonDrawing(at: () -> Float, modifier: Modifier) {
    val accent = LocalAccent.current.start
    val ink = Palette.TextPrimary
    val square = LocalSkin.current == Skin.TERMINAL
    Canvas(modifier) {
        val now = at()
        val out = ((1f - now) / 0.06f).coerceIn(0f, 1f)
        val head = (now / 0.8f).coerceAtMost(1f)
        val bars = 44
        val step = size.width / bars
        val top = 48.dp.toPx()
        for (i in 0 until bars) {
            val place = i / bars.toFloat()
            val near = (1f - abs(place - head) * 9f).coerceIn(0f, 1f)
            val h = top * (0.18f + 0.5f * abs(sin(i * 0.9f) * sin(i * 0.37f + 1f)) + 0.3f * near * abs(sin(now * 90f + i)))
            val color = if (place <= head) accent.copy(alpha = out) else ink.copy(alpha = 0.14f * out)
            drawRoundRect(color, Offset(i * step, (top - h) / 2), Size(step * 0.55f, h), CornerRadius(if (square) 0f else step))
        }
        // Two moments: a title, then its lines.
        val line = 9.dp.toPx()
        val gap = 15.dp.toPx()
        val r = CornerRadius(if (square) 0f else line / 2)
        val widths = listOf(0.42f, 1f, 0.86f, 0.36f, 0.94f, 0.7f)
        widths.forEachIndexed { i, w ->
            val written = ((head - i * 0.15f) / 0.2f).coerceIn(0f, 1f)
            if (written <= 0f) return@forEachIndexed
            val title = i == 0 || i == 3
            val y = top + 14.dp.toPx() + i * gap + if (i >= 3) 5.dp.toPx() else 0f
            val x = 20.dp.toPx()
            drawRoundRect((if (title) accent else ink.copy(alpha = 0.22f)).let { it.copy(alpha = it.alpha * out) }, Offset(x, y), Size((size.width - x) * w * written, if (title) line else line * 0.72f), r)
            if (title) {
                // The flag drops with a small bounce.
                val fall = (written * 2f).coerceAtMost(1f)
                drawCircle(accent.copy(alpha = out * fall), 5.dp.toPx() * (1f + 0.7f * sin(fall * 3.14f)), Offset(6.dp.toPx(), y + line / 2 - (1f - fall) * 18.dp.toPx()))
            }
        }
    }
}

// MARK: - Recording

@Composable
internal fun RecordingView(rec: CourseRec, tick: State<CourseTick>, actions: CourseActions) {
    Column(
        Modifier.fillMaxWidth().toolCard().padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Deck(rec.phase, tick, actions)
        rec.pause.message?.takeIf { rec.phase == RecPhase.PAUSED }?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
        }
    }
    MainButton(tr("Marquer ce moment"), subtitle = tr("Le cours sera découpé ici"), icon = Icons.Rounded.Flag, enabled = rec.phase == RecPhase.RECORDING, onClick = actions.onMark)
    if (rec.marks.isEmpty()) {
        Hint(tr("Sans repère, Gulp découpe tout seul aux silences, toutes les cinq à huit minutes."), modifier = Modifier.padding(horizontal = 8.dp))
    } else {
        // The newest first: it is the one to name.
        rec.marks.indices.reversed().forEach { i -> key(rec.marks[i].atMs) { MarkRow(rec.marks[i], i, actions) } }
    }
    TwiceButton(tr("Jeter l'enregistrement"), tr("Toucher encore pour tout jeter"), actions.onDiscard)
}

/** The only part that follows the clock. */
@Composable
private fun Deck(phase: RecPhase, tick: State<CourseTick>, actions: CourseActions) {
    val now = tick.value
    RecTimer(now.elapsedMs, phase)
    Spacer(Modifier.height(10.dp))
    LiveBars(now.live, phase, RecorderController.LIVE_BARS, Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        // The wide [ STOP ] of Terminal needs the room.
        if (LocalSkin.current != Skin.TERMINAL) Spacer(Modifier.width(76.dp))
        RecordButton(phase, now.live.lastOrNull() ?: 0f, actions.onStop)
        Box(Modifier.width(76.dp), contentAlignment = Alignment.Center) {
            if (phase == RecPhase.PAUSED) RoundAction(Icons.Rounded.PlayArrow, tr("Reprendre"), actions.onResume) else RoundAction(Icons.Rounded.Pause, tr("Pause"), actions.onPause)
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(tr("Touche le carré quand le cours est fini"), color = Palette.TextTertiary, fontSize = 12.5.sp)
}

@Composable
private fun MarkRow(mark: CourseMark, index: Int, actions: CourseActions) {
    Row(Modifier.fillMaxWidth().staggeredEntrance(0, key = mark.atMs), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Flag, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(VoiceText.clock(mark.atMs), color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(56.dp))
        LineField(mark.title, tr("Un titre, si tu veux"), { actions.onNameMark(index, it) }, Modifier.weight(1f))
        SquareButton(Icons.Rounded.Close, tr("Enlever le repère à {0}", VoiceText.clock(mark.atMs)), bare = true) { actions.onDropMark(index) }
    }
}

// MARK: - Writing

@Composable
private fun WorkCard(work: CourseWork, onCancel: () -> Unit) {
    val listening = work.step == CourseStep.LISTEN
    Column(Modifier.fillMaxWidth().toolCard().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ListeningRing(work.progress)
        Spacer(Modifier.height(14.dp))
        Text(
            if (work.progress >= 0f) "${work.step.label} : ${(work.progress * 100).toInt()} %" else work.step.label,
            color = Palette.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        val detail = if (listening) {
            listOfNotNull(
                tr("{0} sur {1}", VoiceText.clock(work.heardMs), VoiceText.clock(work.totalMs)),
                VoiceText.words(work.words).takeIf { work.words > 0 },
                work.remainingMs?.let(CoursePieces::remainingText),
            ).joinToString(" · ")
        } else {
            work.detail
        }
        if (detail != null) {
            Spacer(Modifier.height(4.dp))
            Text(detail, color = Palette.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (work.tail.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(tr("« {0} »", work.tail.takeLast(TAIL_CHARS).let { if (work.tail.length > TAIL_CHARS) "…" + it.substringAfter(' ') else it }), color = LocalAccent.current.start, fontSize = 15.sp, lineHeight = 21.sp, minLines = 2, maxLines = 3, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(14.dp))
        SideButton(if (work.id == null) tr("Annuler") else tr("Faire une pause"), if (work.id == null) null else Icons.Rounded.Pause, Modifier.fillMaxWidth(), onClick = onCancel)
    }
    if (work.id != null) Hint(tr("Garde Gulp à l'écran. S'il est interrompu, il reprendra où il en était."), modifier = Modifier.padding(horizontal = 8.dp))
}

// MARK: - A lesson

@Composable
internal fun LessonView(state: CourseUiState, open: CourseOpen, info: CourseInfo, playback: CoursePlayback, actions: CourseActions) {
    LessonTitle(info, actions)
    state.failure?.takeIf { it.id == info.id }?.let { ToolErrorCard(it.message, it.debug) }
    val moments = open.moments
    val work = state.work
    when {
        work != null && work.id == info.id -> WorkCard(work, actions.onCancelWork)
        !info.written -> ToWrite(info, state, actions)
        moments != null -> Written(info, moments, open.fresh, state.export, playback, actions)
    }
    if (work?.id != info.id) {
        if (info.written && info.hasAudio) TwiceButton(tr("Effacer le son, garder le texte"), tr("Toucher encore pour effacer le son")) { actions.onDeleteAudio(info.id) }
        TwiceButton(tr("Supprimer ce cours"), tr("Toucher encore pour tout supprimer")) { actions.onDelete(info.id) }
    }
}

@Composable
private fun LessonTitle(info: CourseInfo, actions: CourseActions) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SquareButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Tous mes cours"), onClick = actions.onClose)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(info.title, color = Palette.TextPrimary, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(facts(info, moments = false), color = Palette.TextTertiary, fontSize = 12.5.sp)
            }
            SquareButton(Icons.Rounded.Edit, tr("Changer le titre"), bare = true) {
                draft = info.title
                editing = !editing
            }
        }
        AnimatedVisibility(editing) {
            Editor(tr("Titre du cours"), draft, { draft = it }, single = true, onCancel = { editing = false }) {
                actions.onTitle(info.id, draft)
                editing = false
            }
        }
    }
}

@Composable
private fun Editor(label: String, value: String, onChange: (String) -> Unit, single: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QrField(label, value, onChange, singleLine = single, maxLength = if (single) CourseText.MAX_TITLE else 6_000)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniAction(tr("Garder"), Icons.Rounded.Check, onClick = onSave)
            MiniAction(tr("Annuler"), Icons.Rounded.Close, onClick = onCancel)
        }
    }
}

@Composable
private fun ToWrite(info: CourseInfo, state: CourseUiState, actions: CourseActions) {
    Column(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(16.dp)) {
        if (info.wave.isNotEmpty()) {
            VoiceWave(Memos.downsample(info.wave, 64), progress = info.progress, height = 52f)
            if (info.marks.isNotEmpty() && info.durationMs > 0) Flags(info.marks.map { it.atMs.toFloat() / info.durationMs })
            Spacer(Modifier.height(12.dp))
        }
        val marks = info.marks.size
        Text(
            when {
                info.heardMs > 0 -> tr("Écrit jusqu'à {0}. La suite repart de là.", VoiceText.clock(info.heardMs))
                marks > 1 -> tr("{0} repères posés : le cours sera découpé là.", marks)
                marks == 1 -> tr("Un repère posé : le cours sera découpé là.")
                else -> tr("Gulp découpera le cours aux silences.")
            },
            color = Palette.TextSecondary,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(12.dp))
        SwitchRow(tr("Garder le son"), tr("Pour réécouter une phrase en la touchant"), info.keepAudio) { actions.onKeepAudio(info.id, it) }
    }
    if (info.hasAudio || info.heardMs > 0) {
        MainButton(if (info.heardMs > 0) tr("Reprendre l'écriture") else tr("Écrire le cours"), icon = Icons.Rounded.EditNote, enabled = state.work == null) { actions.onWrite(info.id) }
        if (!state.modelReady) Hint(tr("La première fois, Gulp télécharge son modèle français ({0}).", VoiceModelFiles.downloadLabel), modifier = Modifier.padding(horizontal = 8.dp))
    } else {
        ToolErrorCard(tr("Le son de ce cours est introuvable : il ne peut plus être écrit."))
    }
}

/** Small flags under the sound, at their place (0..1). */
@Composable
private fun Flags(places: List<Float>) {
    val accent = LocalAccent.current.start
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        places.forEach { drawCircle(accent, 3.5.dp.toPx(), Offset(it.coerceIn(0.01f, 0.99f) * size.width, size.height / 2)) }
    }
}

@Composable
private fun Written(info: CourseInfo, moments: List<CourseMoment>, fresh: Boolean, export: CourseExport?, playback: CoursePlayback, actions: CourseActions) {
    var query by remember { mutableStateOf("") }
    var unfolded by remember { mutableStateOf<Int?>(0) }
    if (fresh) DoneHeader(tr("Cours écrit"), tr("Relis-le : des mots peuvent être faux"))
    if (info.hasAudio) Listen(info, playback, actions)
    LineField(query, tr("Chercher un mot du cours"), { query = it }, Modifier.fillMaxWidth())
    val hits = remember(moments, query) { if (query.isBlank()) null else CourseSearch.find(moments, query).groupBy { it.moment } }
    if (hits != null) {
        val n = hits.values.sumOf { all -> all.sumOf { it.ranges.size } }
        Hint(if (n == 0) tr("« {0} » n'est pas dans ce cours.", query.trim()) else if (n > 1) tr("Trouvé {0} fois", n) else tr("Trouvé une fois"), modifier = Modifier.padding(horizontal = 8.dp))
    }
    val position = playback.positionMs
    val latest by rememberUpdatedState(moments)
    // Changes once per paragraph, not at each step of the clock.
    val said by remember(position) { derivedStateOf { if (position.value > 0) CourseText.at(latest, position.value) else null } }
    LaunchedEffect(said?.first) { said?.first?.let { if (playback.playing) unfolded = it } }
    moments.forEachIndexed { m, moment ->
        if (hits == null || m in hits) {
            key(m) {
                val found = hits?.get(m)
                MomentCard(
                    m, moment, found != null || unfolded == m, query.takeIf { found != null }.orEmpty(),
                    only = found?.filter { it.paragraph >= 0 }?.map { it.paragraph }?.toSet()?.takeIf { it.isNotEmpty() },
                    said = said?.takeIf { it.first == m }?.second,
                    playable = info.hasAudio, actions,
                ) { unfolded = if (unfolded == m) null else m }
            }
        }
    }
    ExportCard(export, actions)
}

@Composable
private fun Listen(info: CourseInfo, playback: CoursePlayback, actions: CourseActions) {
    Row(Modifier.fillMaxWidth().toolCard().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val at = playback.positionMs.value
        PlayButton(playback.playing, onClick = { actions.onPlay(if (playback.playing) null else at) })
        Spacer(Modifier.width(12.dp))
        val length = info.durationMs.coerceAtLeast(1)
        Column(Modifier.weight(1f)) {
            Box(Modifier.pointerInput(length) { detectTapGestures { actions.onPlay((it.x / size.width * length).toLong().coerceIn(0, length)) } }) {
                VoiceWave(Memos.downsample(info.wave.ifEmpty { List(48) { 0.25f } }, 48), progress = at.toFloat() / length, live = playback.playing, height = 34f)
            }
            Text("${VoiceText.clock(at)} / ${VoiceText.clock(info.durationMs)}", color = Palette.TextTertiary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MomentCard(
    index: Int,
    moment: CourseMoment,
    open: Boolean,
    query: String,
    only: Set<Int>?,
    said: Int?,
    playable: Boolean,
    actions: CourseActions,
    onToggle: () -> Unit,
) {
    val accent = LocalAccent.current.start
    val turn = animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "momentArrow")
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index)
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 400f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).bounceClick(pressedScale = 0.98f, onClick = onToggle).semantics(mergeDescendants = true) { role = Role.Button },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(VoiceText.clock(moment.startMs), color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(54.dp))
            Text(lit(moment.title, query), color = Palette.TextPrimary, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ExpandMore, contentDescription = if (open) tr("Replier") else tr("Déplier"), tint = Palette.TextTertiary, modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value })
        }
        if (open) {
            moment.paragraphs.forEachIndexed { p, paragraph ->
                if (only == null || p in only) {
                    key(paragraph.startMs) { ParagraphView(index, p, paragraph.text, paragraph.startMs, query, said == p, playable, actions) }
                }
            }
            if (naming) {
                Editor(tr("Titre du moment"), name, { name = it }, single = true, onCancel = { naming = false }) {
                    actions.onRenameMoment(index, name)
                    naming = false
                }
            } else {
                Row(Modifier.padding(top = 6.dp)) {
                    MiniAction(tr("Renommer ce moment"), Icons.Rounded.Edit) {
                        name = moment.title
                        naming = true
                    }
                }
            }
        }
    }
}

@Composable
private fun ParagraphView(m: Int, p: Int, text: String, startMs: Long, query: String, said: Boolean, playable: Boolean, actions: CourseActions) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    val accent = LocalAccent.current.start
    if (editing) {
        Editor(tr("Paragraphe à {0}", VoiceText.clock(startMs)), draft, { draft = it }, single = false, onCancel = { editing = false }) {
            actions.onEdit(m, p, draft)
            editing = false
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) 0.dp else 10.dp))
            .background(if (said) accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            lit(text, query),
            color = Palette.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 23.sp,
            modifier = Modifier.weight(1f).then(if (playable) Modifier.bounceClick(pressedScale = 0.99f) { actions.onPlay(startMs) } else Modifier).padding(start = 6.dp, top = 6.dp, bottom = 6.dp),
        )
        SquareButton(Icons.Rounded.Edit, tr("Corriger le paragraphe à {0}", VoiceText.clock(startMs)), bare = true) {
            draft = text
            editing = true
        }
    }
}

@Composable
private fun lit(text: String, query: String): AnnotatedString {
    val accent = LocalAccent.current.start
    return remember(text, query, accent) {
        if (query.isBlank()) return@remember AnnotatedString(text)
        val style = SpanStyle(background = accent.copy(alpha = 0.35f), fontWeight = FontWeight.Bold)
        AnnotatedString(text, CourseSearch.ranges(text, query).map { AnnotatedString.Range(style, it.first, it.last + 1) })
    }
}

@Composable
private fun ExportCard(export: CourseExport?, actions: CourseActions) {
    when (export) {
        is CourseExport.Done -> Column(Modifier.fillMaxWidth().staggeredEntrance(0, key = export.file.uri).toolCard().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(export.file.name, color = Palette.TextPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(export.pages?.let { if (it > 1) tr("{0} pages", it) else tr("1 page") }, export.file.location).joinToString(" · "),
                color = Palette.TextSecondary,
                fontSize = 13.sp,
            )
            if (export.missing > 0) Hint(tr("Des emojis ou caractères rares n'ont pas pu être écrits dans le PDF."))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton(tr("Ouvrir"), Icons.Rounded.OpenInNew, Modifier.weight(1f)) { actions.onOpenFile(export.file) }
                SideButton(tr("Partager"), Icons.Rounded.Share, Modifier.weight(1f)) { actions.onShareFile(export.file) }
            }
            SendTo(listOf(export.file))
        }
        is CourseExport.Failed -> ToolErrorCard(export.message)
        else -> Unit
    }
    val working = export is CourseExport.Working
    MainButton(if (working) tr("Création du fichier…") else tr("En faire un PDF"), subtitle = tr("Avec un sommaire et l'heure de chaque passage"), icon = Icons.Rounded.PictureAsPdf, enabled = !working) { actions.onExport(CourseFormat.PDF) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(CourseFormat.TXT, CourseFormat.MD).forEach { f ->
            SideButton(f.label, null, Modifier.weight(1f)) { if (!working) actions.onExport(f) }
        }
    }
}

private const val TAIL_CHARS = 90
