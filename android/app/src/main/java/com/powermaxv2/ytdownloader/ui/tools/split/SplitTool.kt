package com.powermaxv2.ytdownloader.ui.tools.split

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.split.SplitLength
import com.powermaxv2.ytdownloader.core.split.SplitPhase
import com.powermaxv2.ytdownloader.core.split.SplitPlan
import com.powermaxv2.ytdownloader.core.split.SplitUiState
import com.powermaxv2.ytdownloader.core.trim.TrimSource
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.DoneHeader
import com.powermaxv2.ytdownloader.ui.tools.FileDropZone
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.SwitchRow
import com.powermaxv2.ytdownloader.ui.tools.compress.bytes
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.KindTile
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.TerminalProgress
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles

val SPLIT_TITLE = tr("Découpe statut")
const val SPLIT_COMMAND = "split"
val SPLIT_SUBTITLE = tr("Coupe une longue vidéo en morceaux d'une minute, prêts à poster à la suite en statut WhatsApp.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class SplitActions(
    val onChoose: () -> Unit = {},
    val onLength: (SplitLength) -> Unit = {},
    val onEqual: (Boolean) -> Unit = {},
    val onExact: (Boolean) -> Unit = {},
    val onCut: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onReset: () -> Unit = {},
    val onBackToEdit: () -> Unit = {},
    val onWhatsApp: (List<SavedFile>) -> Unit = {},
    val onShare: (List<SavedFile>) -> Unit = {},
    val onOpen: (SavedFile) -> Unit = {},
)

/** The Découpe statut (ToolRegistry.STATUS_SPLIT). Its state lives in [App.statusSplit], so a series keeps going off screen. */
@Composable
fun SplitTool(vm: MainViewModel) {
    val controller = remember { App.instance.statusSplit }
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(vm.pendingFile) {
        val uri = vm.consumePendingFile(ToolRegistry.STATUS_SPLIT) ?: return@LaunchedEffect
        if (!controller.pick(uri)) vm.toast(tr("Une découpe est en cours : attendez-la ou annulez-la."), success = false)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && !controller.pick(uri)) vm.toast(tr("Une découpe est en cours."), success = false)
    }
    // Android 9 and older: saving to Movies needs the storage permission.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.start() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer les statuts."), success = false)
    }
    val actions = remember(controller) {
        SplitActions(
            onChoose = {
                try {
                    picker.launch(arrayOf("video/*"))
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onLength = controller::setLength,
            onEqual = controller::setEqual,
            onExact = controller::setExact,
            onCut = {
                val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                if (needsPermission) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else controller.start()
            },
            onCancel = controller::cancel,
            onReset = controller::reset,
            onBackToEdit = controller::backToEdit,
            onWhatsApp = { shareToWhatsApp(context, it, vm) },
            onShare = { shareSavedFiles(context, it, vm) },
            onOpen = { openSavedFile(context, it, vm) },
        )
    }
    val scroll = rememberScrollState()
    LaunchedEffect(state.phase::class) { if (state.phase !is SplitPhase.Ready) scroll.animateScrollTo(0) }
    ToolScaffold(vm, title = SPLIT_TITLE, command = SPLIT_COMMAND, subtitle = SPLIT_SUBTITLE, scrollState = scroll) {
        SplitContent(state, actions)
    }
}

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.SplitContent(state: SplitUiState, actions: SplitActions) {
    AnimatedContent(
        targetState = state,
        contentKey = { it.phase::class },
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 10 }) togetherWith
                fadeOut(tween(160))
        },
        label = "statusPhase",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (val phase = current.phase) {
                SplitPhase.Idle -> IdleStep(actions)
                SplitPhase.Reading -> ReadingStep()
                is SplitPhase.Unsupported -> {
                    ToolErrorCard(phase.message)
                    SideButton(tr("Choisir une autre vidéo"), Icons.Rounded.UploadFile, Modifier.fillMaxWidth(), onClick = actions.onChoose)
                }
                SplitPhase.Ready -> current.source?.let { EditStep(current, it, actions) }
                is SplitPhase.Working -> WorkingStep(current, phase, actions)
                is SplitPhase.Done -> DoneStep(phase, actions)
                is SplitPhase.Failed -> {
                    ToolErrorCard(phase.message, phase.debug, title = tr("La découpe n'a pas abouti"))
                    if (phase.saved.isNotEmpty()) {
                        val n = phase.saved.size
                        Hint(
                            tr("{0} statut{1} déjà enregistré{2} dans {3}.", n, if (n > 1) "s" else "", if (n > 1) "s" else "", phase.saved.first().location),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        )
                    }
                    MainButton(tr("Réessayer"), icon = Icons.Rounded.Refresh, onClick = actions.onCut)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SideButton(tr("Réglages"), Icons.Rounded.Tune, Modifier.weight(1f), onClick = actions.onBackToEdit)
                        SideButton(tr("Autre vidéo"), Icons.Rounded.UploadFile, Modifier.weight(1f), onClick = actions.onReset)
                    }
                }
            }
        }
    }
}

// MARK: - Steps

@Composable
private fun IdleStep(actions: SplitActions) {
    FileDropZone(
        title = tr("Choisir une vidéo"),
        hint = tr("Plus d'une minute : MP4, MOV, MKV, WebM…"),
        icon = Icons.Rounded.DonutLarge,
        onClick = actions.onChoose,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(3, baseDelay = 160)
            .toolCard()
            .padding(16.dp),
    ) {
        BlockLabel(tr("Comment ça marche"))
        Spacer(Modifier.height(8.dp))
        HowRow(Icons.Rounded.ContentCut, tr("Gulp coupe la vidéo"), tr("en morceaux d'1 min ou 30 s"), 0)
        HowRow(Icons.Rounded.PhotoLibrary, tr("Les range dans la Galerie"), tr("album Gulp, dans l'ordre"), 1)
        HowRow(Icons.AutoMirrored.Rounded.Send, tr("Tu les postes d'un coup"), tr("WhatsApp › Mon statut"), 2)
    }
    Hint(
        tr("Tout se passe sur le téléphone, hors ligne. La vidéo d'origine n'est jamais modifiée."),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    )
}

@Composable
private fun HowRow(icon: ImageVector, title: String, detail: String, index: Int) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index, baseDelay = 260)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTile(icon, size = 34.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (terminal) title.uppercase() else title, color = Palette.TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = Palette.TextSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReadingStep() {
    Row(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .shimmer()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.TextPrimary.copy(alpha = 0.08f)),
        )
        Spacer(Modifier.width(14.dp))
        Text(tr("Lecture de la vidéo…"), color = Palette.TextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun EditStep(state: SplitUiState, source: TrimSource, actions: SplitActions) {
    val parts = state.parts
    val refusal = state.refusal
    SourceCard(state, source, actions)
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(1, baseDelay = 60)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Un statut dure"))
        OptionChips(SplitLength.entries.toList(), state.length, { it.label }, actions.onLength)
        SwitchRow(
            tr("Parts égales"),
            tr("Tous les statuts de la même durée. Sinon, 1 min pile et le reste à la fin."),
            state.equal,
            actions.onEqual,
        )
        SwitchRow(
            tr("Coupe à la seconde près"),
            tr("Plus lent : la vidéo est réencodée. Sinon, coupe instantanée sur l'image clé la plus proche."),
            state.exact,
            actions.onExact,
        )
    }
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(2, baseDelay = 100)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BlockLabel(tr("Tes statuts"))
        if (refusal != null) {
            Hint(refusal, warning = true)
        } else {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                SplitRing(parts.size) { RingCenter("${parts.size}", tr("statuts")) }
            }
            parts.take(PARTS_SHOWN).forEachIndexed { i, part -> PartRow(i, parts.size, part, state.thumb(part)) }
            if (parts.size > PARTS_SHOWN) MoreParts(parts.size - PARTS_SHOWN)
        }
    }
    AnimatedVisibility(
        visible = refusal == null,
        enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        MainButton(
            tr("Couper en {0} statuts", parts.size),
            subtitle = buttonSubtitle(state),
            icon = Icons.Rounded.ContentCut,
            modifier = Modifier.staggeredEntrance(3, baseDelay = 120),
            onClick = actions.onCut,
        )
    }
}

private fun buttonSubtitle(state: SplitUiState): String {
    val parts = state.parts
    val each = if (state.equal) tr("{0} chacun", SplitPlan.short(parts.firstOrNull()?.durationMs ?: 0L)) else tr("{0} chacun", state.length.label)
    return each + if (state.copies) tr(" · sans réencodage") else tr(" · réencodé")
}

@Composable
private fun SourceCard(state: SplitUiState, source: TrimSource, actions: SplitActions) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0, baseDelay = 40)
            .toolCard()
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val ratio = ((source.width ?: 9).toFloat() / (source.height ?: 16).coerceAtLeast(1)).coerceIn(0.5f, 2f)
            Box(
                Modifier
                    .width(if (ratio < 1f) 64.dp else 104.dp)
                    .aspectRatio(ratio.coerceIn(0.5625f, 1.78f))
                    .clip(RoundedCornerShape(LocalTokens.current.fieldRadius))
                    .background(Palette.Surface2),
                contentAlignment = Alignment.Center,
            ) {
                val frame = state.frames.firstOrNull()
                if (frame != null) {
                    Image(frame.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = Palette.TextTertiary, modifier = Modifier.size(26.dp))
                }
                Text(
                    SplitPlan.short(source.durationMs),
                    color = Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Scrim)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(source.file.name, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = meta(source)
                Text(if (terminal) "# $meta" else meta, color = Palette.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                if (terminal) tr("[CHANGER]") else tr("Changer"),
                color = LocalAccent.current.start,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .bounceClick(pressedScale = 0.9f, onClick = actions.onChoose)
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            )
        }
    }
}

private fun meta(source: TrimSource): String = buildList {
    add(SplitPlan.short(source.durationMs))
    val w = source.width
    val h = source.height
    if (w != null && h != null) add("${minOf(w, h)}p")
    source.file.size?.let { add(bytes(it)) }
}.joinToString(" · ")

@Composable
private fun WorkingStep(state: SplitUiState, phase: SplitPhase.Working, actions: SplitActions) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (terminal) {
            TerminalProgress(phase.progress)
        } else {
            val filled = if (phase.progress < 0f) 0f else phase.progress * phase.count
            SplitRing(phase.count, size = 184.dp, filled = filled, active = true) {
                RingCenter("${phase.index + 1}/${phase.count}", tr("en cours"))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(if (terminal) "> ${phase.step}" else phase.step, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            state.source?.file?.name.orEmpty(),
            color = Palette.TextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
    Hint(
        tr("Chaque statut part dans la Galerie dès qu'il est prêt. Vous pouvez revenir à l'accueil : la découpe continue tant que Gulp reste ouvert."),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    )
    SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
}

@Composable
private fun DoneStep(phase: SplitPhase.Done, actions: SplitActions) {
    val saved = phase.saved
    val n = saved.size
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DoneHeader(tr("{0} statuts prêts", n), tr("Dans {0}, dans l'ordre", saved.firstOrNull()?.location ?: tr("la Galerie")))
        Spacer(Modifier.height(14.dp))
        saved.take(PARTS_SHOWN).forEachIndexed { i, file -> SavedRow(i, n, file) }
        if (n > PARTS_SHOWN) MoreParts(n - PARTS_SHOWN)
    }
    SendTo(saved)
    MainButton(
        tr("Poster sur WhatsApp"),
        subtitle = tr("Choisis « Mon statut » : ils partent dans l'ordre"),
        icon = Icons.AutoMirrored.Rounded.Send,
        modifier = Modifier.staggeredEntrance(1, baseDelay = 200),
    ) { actions.onWhatsApp(saved) }
    Row(Modifier.fillMaxWidth().staggeredEntrance(2, baseDelay = 200), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Partager"), Icons.Rounded.Share, Modifier.weight(1f)) { actions.onShare(saved) }
        SideButton(tr("Voir le 1er"), Icons.Rounded.OpenInNew, Modifier.weight(1f)) { saved.firstOrNull()?.let(actions.onOpen) }
    }
    SideButton(tr("Autre vidéo"), Icons.Rounded.UploadFile, Modifier.fillMaxWidth().staggeredEntrance(3, baseDelay = 200), onClick = actions.onReset)
    val note = when {
        phase.redone > 0 -> tr("Sans réencodage, sauf {0} statut{1} recoupé{2} à la seconde près pour tenir dans la durée.", phase.redone, if (phase.redone > 1) "s" else "", if (phase.redone > 1) "s" else "")
        phase.copied -> tr("Sans réencodage : qualité d'origine. Un statut peut reprendre une fraction de seconde de la fin du précédent.")
        else -> null
    }
    note?.let {
        Hint(it, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    }
}
