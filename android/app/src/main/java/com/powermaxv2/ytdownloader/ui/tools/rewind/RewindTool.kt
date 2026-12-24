package com.powermaxv2.ytdownloader.ui.tools.rewind

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chat.ChatSample
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.rewind.NameMode
import com.powermaxv2.ytdownloader.core.rewind.RewindApp
import com.powermaxv2.ytdownloader.core.rewind.RewindController
import com.powermaxv2.ytdownloader.core.rewind.RewindNames
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter
import com.powermaxv2.ytdownloader.core.rewind.RewindPeriod
import com.powermaxv2.ytdownloader.core.rewind.RewindPhase
import com.powermaxv2.ytdownloader.core.rewind.RewindPlan
import com.powermaxv2.ytdownloader.core.rewind.RewindScene
import com.powermaxv2.ytdownloader.core.rewind.RewindUiState
import com.powermaxv2.ytdownloader.core.rewind.SceneKind
import com.powermaxv2.ytdownloader.core.rewind.SocialPlan
import com.powermaxv2.ytdownloader.core.rewind.SocialSample
import com.powermaxv2.ytdownloader.core.rewind.number
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.DoneHeader
import com.powermaxv2.ytdownloader.ui.tools.FileDropZone
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.ProgressRing
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.TerminalProgress
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val REWIND_TITLE = "Gulp Rewind"
const val REWIND_COMMAND = "rewind"
val REWIND_SUBTITLE = tr("Ton année, en stories.")

/** A .txt for WhatsApp, JSON files or .zip archives for all of them. */
private val ExportTypes = arrayOf("text/plain", "application/json", "application/zip", "application/x-zip-compressed", "application/octet-stream")

private val BUSY = tr("Une vidéo est en cours : attends-la ou annule-la.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class RewindActions(
    val onChoose: () -> Unit = {},
    val onSample: (RewindApp) -> Unit = {},
    val onPeriod: (RewindPeriod) -> Unit = {},
    val onNames: (NameMode) -> Unit = {},
    val onImage: (index: Int, square: Boolean, share: Boolean) -> Unit = { _, _, _ -> },
    val onMake: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onReset: () -> Unit = {},
    val onOpen: (SavedFile) -> Unit = {},
    val onShare: (SavedFile) -> Unit = {},
)

/** Gulp Rewind (ToolRegistry.REWIND). Its state lives in [RewindController.shared], so a video keeps being made off screen. */
@Composable
fun RewindTool(vm: MainViewModel) {
    val controller = remember { RewindController.shared }
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(vm.pendingFile) {
        val uris = vm.consumePendingFiles(ToolRegistry.REWIND).ifEmpty { return@LaunchedEffect }
        if (!controller.open(uris)) vm.toast(BUSY, success = false)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty() && !controller.open(uris)) vm.toast(BUSY, success = false)
    }
    // Android 9 and older: saving needs the storage permission; what was asked goes on once it is given.
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer."), success = false)
        waiting = null
    }
    val actions = remember(controller) {
        fun saving(block: () -> Unit) {
            val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                waiting = block
                storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                block()
            }
        }
        RewindActions(
            onChoose = {
                try {
                    picker.launch(ExportTypes)
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onSample = { controller.openSample(it) },
            onPeriod = controller::setPeriod,
            onNames = controller::setNames,
            onImage = { index, square, share -> saving { controller.saveImage(index, square, share) } },
            onMake = { saving(controller::start) },
            onCancel = controller::cancel,
            onBack = controller::backToStory,
            onReset = controller::reset,
            onOpen = { openSavedFile(context, it, vm) },
            onShare = { shareSavedFiles(context, listOf(it), vm) },
        )
    }
    LaunchedEffect(state.shareImage, state.image) {
        val image = state.image ?: return@LaunchedEffect
        if (!state.shareImage) return@LaunchedEffect
        controller.shared()
        shareSavedFiles(context, listOf(image), vm)
    }
    val scroll = rememberScrollState()
    LaunchedEffect(state.phase::class) { if (state.phase !is RewindPhase.Idle) scroll.animateScrollTo(0) }
    ToolScaffold(vm, title = REWIND_TITLE, command = REWIND_COMMAND, subtitle = REWIND_SUBTITLE, scrollState = scroll) {
        RewindContent(state, actions)
    }
}

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.RewindContent(state: RewindUiState, actions: RewindActions) {
    val painter = rememberRewindPainter()
    // The app being looked at before a file is chosen.
    var app by rememberSaveable { mutableStateOf(state.app) }
    AnimatedContent(
        targetState = state,
        contentKey = { it.phase::class },
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 10 }) togetherWith
                fadeOut(tween(160))
        },
        label = "rewindPhase",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (val phase = current.phase) {
                RewindPhase.Idle -> {
                    AppChoice(app) { app = it }
                    AppFan(app, painter)
                    FileDropZone(
                        title = if (app == RewindApp.WHATSAPP) tr("Choisir une discussion") else tr("Choisir mon fichier {0}", app.label),
                        hint = if (app == RewindApp.WHATSAPP) tr("L'export .txt ou .zip d'une discussion") else tr("Le .zip de tes données, sans le dézipper"),
                        icon = Icons.Rounded.UploadFile,
                        onClick = actions.onChoose,
                    )
                    SideButton(tr("Voir un exemple {0}", app.label), Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth()) { actions.onSample(app) }
                    HowToCard(app)
                }
                is RewindPhase.Loading -> LoadingStep(phase, painter)
                RewindPhase.Ready -> ReadyStep(current, painter, actions)
                is RewindPhase.Working -> {
                    WorkingCard(current, phase, painter)
                    Hint(
                        tr("Tu peux revenir à l'accueil : la vidéo continue tant que Gulp reste ouvert."),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                    SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
                }
                is RewindPhase.Done -> DoneStep(current, phase, painter, actions)
                is RewindPhase.Unreadable -> {
                    ToolErrorCard(phase.message, title = tr("Je n'ai pas pu l'avaler"))
                    MainButton(tr("Choisir un autre fichier"), icon = Icons.Rounded.UploadFile, onClick = actions.onChoose)
                    AppChoice(app) { app = it }
                    HowToCard(app)
                }
                is RewindPhase.Failed -> {
                    ToolErrorCard(phase.message, phase.debug, title = tr("La vidéo n'a pas abouti"))
                    MainButton(tr("Réessayer"), icon = Icons.Rounded.Refresh, onClick = actions.onMake)
                    SideButton(tr("Revenir à la story"), Icons.Rounded.Replay, Modifier.fillMaxWidth(), onClick = actions.onBack)
                }
            }
        }
    }
}

// MARK: - Steps

/** The seven apps, each on its colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppChoice(selected: RewindApp, onSelect: (RewindApp) -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RewindApp.entries.forEachIndexed { i, app ->
            val on = app == selected
            val shape = if (terminal) RoundedCornerShape(4.dp) else CircleShape
            val lift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 380f), label = "rewindApp")
            Row(
                Modifier
                    .staggeredEntrance(i, baseDelay = 60)
                    .graphicsLayer {
                        scaleX = 1f + 0.05f * lift
                        scaleY = 1f + 0.05f * lift
                        rotationZ = -2.5f * lift
                    }
                    .bounceClick(pressedScale = 0.92f) { onSelect(app) }
                    .clip(shape)
                    .background(if (on) Color(app.color) else Palette.TextPrimary.copy(alpha = 0.07f))
                    .heightIn(min = 48.dp)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = on
                    }
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(app.emoji, fontSize = 16.sp)
                Text(
                    app.label,
                    color = if (on) Color(RewindScene.INK) else Palette.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                )
            }
        }
    }
}

/** Three stories of the example of [app], thrown again when it changes. */
@Composable
private fun AppFan(app: RewindApp, painter: RewindPainter) {
    val scenes by produceState<List<RewindScene>?>(null, app) {
        value = null
        value = withContext(Dispatchers.Default) { demoScenes(app) }
    }
    Box(Modifier.fillMaxWidth().height(252.dp)) {
        scenes?.let { shown -> key(shown) { PosterFan(shown, painter) } }
    }
}

@Composable
private fun HowToCard(app: RewindApp) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(5, baseDelay = 160)
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BlockLabel(tr("Récupérer le fichier {0}", app.label))
        app.steps.forEachIndexed { i, step ->
            Row {
                Text(
                    if (terminal) "[${i + 1}] " else "${i + 1}.  ",
                    color = Palette.TextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(step, color = Palette.TextPrimary, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
            }
        }
        Text(tr("Attente : {0}.", app.wait.replaceFirstChar { it.lowercase() }), color = Palette.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        Text(app.limit, color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        Hint(tr("Tout reste sur ton téléphone : Gulp n'envoie rien et ne garde pas ton fichier."))
    }
}

@Composable
private fun LoadingStep(phase: RewindPhase.Loading, painter: RewindPainter) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Swallowing(painter, Modifier.fillMaxWidth(0.8f).widthIn(max = 320.dp).aspectRatio(1f))
        Text(tr("Gulp avale ton fichier"), color = Palette.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            if (phase.lines > 0) tr("{0} lignes lues", number(phase.lines)) else tr("Il reste sur ton téléphone"),
            color = Palette.TextSecondary,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun ReadyStep(state: RewindUiState, painter: RewindPainter, actions: RewindActions) {
    val story = remember(state.scenes) { state.scenes.takeIf { it.isNotEmpty() }?.let(::StoryState) }
    if (story == null) {
        ToolErrorCard(
            if (state.app == RewindApp.WHATSAPP) RewindPlan.TOO_SHORT else tr("Ce fichier {0} ne contient presque rien pour cette période.", state.app.label),
            title = tr("Pas encore de quoi rembobiner"),
        )
    } else {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            StoryPlayer(story, painter, dimmed = state.building, modifier = Modifier.fillMaxWidth(STORY_SHARE).widthIn(max = 360.dp))
            Spacer(Modifier.height(14.dp))
            StoryControls(story, onFullscreen = { story.fullscreen = true })
        }
        SendCard(state, story, painter, actions)
        state.image?.let { ImageCard(it, actions) }
        SideButton(tr("Créer la vidéo ({0} s, sans son)", (state.durationMs + 500) / 1_000), Icons.Rounded.Movie, Modifier.fillMaxWidth()) {
            if (!state.building) actions.onMake()
        }
    }
    OptionsCard(state, actions)
    if (state.sample) {
        Hint(
            if (state.app == RewindApp.WHATSAPP) {
                tr("Ceci est un exemple inventé. Le tien se fait avec l'export de ta discussion.")
            } else {
                tr("Ceci est un exemple inventé. Le tien se fait avec le fichier que {0} te donne.", state.app.label)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
    }
    SideButton(if (state.sample) tr("Faire le mien") else tr("Un autre Rewind"), Icons.Rounded.UploadFile, Modifier.fillMaxWidth(), onClick = actions.onReset)
}

private enum class SendWhat(val label: String) { STORY(tr("Cette story")), RECAP(tr("Fiche récap")) }

private enum class SendShape(val label: String) { UPRIGHT(tr("Format story")), SQUARE(tr("Carré")) }

/** What goes to the friends: this story or the ticket, upright or square, seen before it leaves. */
@Composable
private fun SendCard(state: RewindUiState, story: StoryState, painter: RewindPainter, actions: RewindActions) {
    var what by rememberSaveable { mutableStateOf(SendWhat.STORY) }
    var shape by rememberSaveable { mutableStateOf(SendShape.UPRIGHT) }
    val index = if (what == SendWhat.RECAP) state.scenes.lastIndex else story.index
    val scene = state.scenes.getOrNull(index) ?: return
    val square = shape == SendShape.SQUARE
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(1, baseDelay = 120)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Envoyer à tes potes"))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(96.dp).height(170.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    square,
                    transitionSpec = { (fadeIn(tween(180)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 320f), 0.7f)) togetherWith fadeOut(tween(90)) },
                    label = "rewindShape",
                ) { wide ->
                    if (wide) SquarePoster(scene, painter, Modifier.fillMaxWidth()) else Poster(scene, painter, Modifier.fillMaxWidth())
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionChips(SendWhat.entries.toList(), what, { it.label }, { what = it })
                OptionChips(SendShape.entries.toList(), shape, { it.label }, { shape = it })
            }
        }
        MainButton(
            if (state.savingImage) tr("Gulp dessine…") else tr("Envoyer"),
            icon = Icons.Rounded.Share,
            enabled = !state.building && !state.savingImage,
        ) { actions.onImage(index, square, true) }
        SideButton(tr("Enregistrer l'image"), Icons.Rounded.Image, Modifier.fillMaxWidth()) { if (!state.savingImage) actions.onImage(index, square, false) }
        state.imageError?.let { Hint(it, warning = true) }
    }
}

@Composable
private fun ImageCard(image: SavedFile, actions: RewindActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0, key = image.uri)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tr("Image enregistrée"), color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(tr("{0} · dans {1}", image.name, image.location), color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        SideButton(tr("Partager l'image"), Icons.Rounded.Share, Modifier.fillMaxWidth()) { actions.onShare(image) }
        SendTo(listOf(image))
    }
}

@Composable
private fun OptionsCard(state: RewindUiState, actions: RewindActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(2, baseDelay = 120)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.periods.size > 1) {
            BlockLabel(tr("Période"))
            OptionChips(state.periods, state.period, { it.label }, actions.onPeriod)
        }
        BlockLabel(tr("Noms affichés"))
        OptionChips(NameMode.entries.toList(), state.names, { it.label }, actions.onNames)
        Text(
            if (state.names == NameMode.REAL) {
                if (state.app == RewindApp.WHATSAPP) tr("Tu partages hors du groupe ? Masque les prénoms.") else tr("Tu publies ton Rewind ? Masque les prénoms et les comptes.")
            } else {
                tr("Prénoms et comptes masqués partout, dans la vidéo comme dans l'image. " +
                    "Regarde quand même la story avant de partager.")
            },
            color = Palette.TextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
        )
        Text(tr("{0} {1} pour cette période", number(state.messages), unit(state.app)), color = Palette.TextSecondary, fontSize = 12.5.sp)
        if (state.truncated) Hint(tr("Ce fichier est énorme : Gulp a gardé son premier million de lignes."), warning = true)
    }
}

@Composable
private fun WorkingCard(state: RewindUiState, phase: RewindPhase.Working, painter: RewindPainter) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (terminal) TerminalProgress(phase.progress) else ProgressRing(phase.progress, size = 190.dp)
        Spacer(Modifier.height(18.dp))
        FilmStrip(state.scenes, phase.progress / RewindController.DRAW_SHARE, painter)
        Spacer(Modifier.height(16.dp))
        Text(
            if (terminal) "> ${phase.step}" else phase.step,
            color = Palette.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DoneStep(state: RewindUiState, phase: RewindPhase.Done, painter: RewindPainter, actions: RewindActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DoneHeader(tr("Rewind prêt"), tr("{0} s · dans {1}", (phase.durationMs + 500) / 1_000, phase.saved.location))
        Spacer(Modifier.height(18.dp))
        FilmStrip(state.scenes, 1f, painter)
    }
    MainButton(tr("Partager la vidéo"), subtitle = tr("Le groupe attend ça"), icon = Icons.Rounded.Share) { actions.onShare(phase.saved) }
    SendTo(listOf(phase.saved))
    Row(Modifier.fillMaxWidth().staggeredEntrance(2, baseDelay = 200), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Regarder"), Icons.Rounded.PlayArrow, Modifier.weight(1f)) { actions.onOpen(phase.saved) }
        SideButton(tr("La story"), Icons.Rounded.Replay, Modifier.weight(1f), onClick = actions.onBack)
    }
    SideButton(tr("Un autre Rewind"), Icons.Rounded.UploadFile, Modifier.fillMaxWidth().staggeredEntrance(3, baseDelay = 200), onClick = actions.onReset)
}

/** Width of the story in the page: its buttons stay in view under it. */
private const val STORY_SHARE = 0.8f

private fun unit(app: RewindApp): String = when (app) {
    RewindApp.WHATSAPP, RewindApp.DISCORD -> tr("messages")
    RewindApp.TIKTOK, RewindApp.YOUTUBE -> tr("vidéos")
    RewindApp.INSTAGRAM -> tr("likes ou messages")
    RewindApp.SPOTIFY -> tr("écoutes")
    RewindApp.SNAPCHAT -> tr("snaps ou messages")
}

/** Three stories of the made-up example of [app], shown before a file is chosen. */
private fun demoScenes(app: RewindApp): List<RewindScene> {
    val all = if (app == RewindApp.WHATSAPP) {
        val stats = ChatSample.stats
        RewindPlan.scenes(stats, ChatSample.NAME, RewindNames(stats.people.map { it.name }, NameMode.REAL))
    } else {
        SocialSample.of(app).let { SocialPlan.scenes(it, SocialPlan.periods(it).first(), NameMode.REAL) }
    }
    val wanted = listOf(SceneKind.PODIUM, SceneKind.THUMB, SceneKind.EQUAL, SceneKind.STREAK, SceneKind.VERSUS)
    val middle = wanted.mapNotNull { k -> all.firstOrNull { it.kind == k } }
    return listOfNotNull(all.firstOrNull(), middle.firstOrNull(), all.lastOrNull())
}
