package com.powermaxv2.ytdownloader.ui.tools.rewind

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.rewind.NameMode
import com.powermaxv2.ytdownloader.core.rewind.Rank
import com.powermaxv2.ytdownloader.core.rewind.RewindController
import com.powermaxv2.ytdownloader.core.rewind.RewindPainter
import com.powermaxv2.ytdownloader.core.rewind.RewindPeriod
import com.powermaxv2.ytdownloader.core.rewind.RewindPhase
import com.powermaxv2.ytdownloader.core.rewind.RewindPlan
import com.powermaxv2.ytdownloader.core.rewind.RewindScene
import com.powermaxv2.ytdownloader.core.rewind.RewindUiState
import com.powermaxv2.ytdownloader.core.rewind.SceneData
import com.powermaxv2.ytdownloader.core.rewind.number
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.shimmer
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

const val REWIND_TITLE = "Gulp Rewind"
const val REWIND_COMMAND = "rewind"
const val REWIND_SUBTITLE = "Ton groupe, en story."

/** WhatsApp exports are a .txt, or a .zip when shared. */
private val ExportTypes = arrayOf("text/plain", "application/zip", "application/x-zip-compressed", "application/octet-stream")

private const val BUSY = "Une vidéo est en cours : attends-la ou annule-la."

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class RewindActions(
    val onChoose: () -> Unit = {},
    val onSample: () -> Unit = {},
    val onPeriod: (RewindPeriod) -> Unit = {},
    val onNames: (NameMode) -> Unit = {},
    val onImage: (Int) -> Unit = {},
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
        val uri = vm.consumePendingFile(ToolRegistry.REWIND) ?: return@LaunchedEffect
        if (!controller.open(uri)) vm.toast(BUSY, success = false)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && !controller.open(uri)) vm.toast(BUSY, success = false)
    }
    // Android 9 and older: saving needs the storage permission; what was asked goes on once it is given.
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else vm.toast("Gulp a besoin de l'accès au stockage pour enregistrer.", success = false)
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
                    vm.toast("Aucun sélecteur de fichiers sur ce téléphone.", success = false)
                }
            },
            onSample = { controller.openSample() },
            onPeriod = controller::setPeriod,
            onNames = controller::setNames,
            onImage = { index -> saving { controller.saveImage(index) } },
            onMake = { saving(controller::start) },
            onCancel = controller::cancel,
            onBack = controller::backToStory,
            onReset = controller::reset,
            onOpen = { openSavedFile(context, it, vm) },
            onShare = { shareSavedFiles(context, listOf(it), vm) },
        )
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
                    FileDropZone(
                        title = "Choisir une discussion",
                        hint = "L'export .txt ou .zip d'un groupe WhatsApp",
                        icon = Icons.Rounded.UploadFile,
                        onClick = actions.onChoose,
                    )
                    PosterFan(DemoScenes, painter)
                    SideButton(
                        "Voir un exemple",
                        Icons.Rounded.AutoAwesome,
                        Modifier.fillMaxWidth().staggeredEntrance(4, baseDelay = 160),
                        onClick = actions.onSample,
                    )
                    HowToCard()
                }
                RewindPhase.Loading -> LoadingStep()
                RewindPhase.Ready -> ReadyStep(current, painter, actions)
                is RewindPhase.Working -> {
                    WorkingCard(current, phase, painter)
                    Hint(
                        "Tu peux revenir à l'accueil : la vidéo continue tant que Gulp reste ouvert.",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                    SideButton("Annuler", null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
                }
                is RewindPhase.Done -> DoneStep(current, phase, painter, actions)
                is RewindPhase.Unreadable -> {
                    ToolErrorCard(phase.message, title = "Discussion illisible")
                    MainButton("Choisir un autre fichier", icon = Icons.Rounded.UploadFile, onClick = actions.onChoose)
                    SideButton("Voir un exemple", Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth(), onClick = actions.onSample)
                    HowToCard()
                }
                is RewindPhase.Failed -> {
                    ToolErrorCard(phase.message, phase.debug, title = "La vidéo n'a pas abouti")
                    MainButton("Réessayer", icon = Icons.Rounded.Refresh, onClick = actions.onMake)
                    SideButton("Revenir à la story", Icons.Rounded.Replay, Modifier.fillMaxWidth(), onClick = actions.onBack)
                }
            }
        }
    }
}

// MARK: - Steps

@Composable
private fun HowToCard() {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(5, baseDelay = 160)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BlockLabel("Récupérer la discussion")
        listOf(
            "Dans WhatsApp, ouvre le groupe, puis ⋮ › Plus › Exporter la discussion (iPhone : nom du groupe › Exporter).",
            "Choisis « Sans médias » : c'est plus léger et ça suffit.",
            "Enregistre le fichier, puis ouvre-le ici.",
        ).forEachIndexed { i, step ->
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
        Hint("Tout reste sur ton téléphone : Gulp n'envoie rien et n'enregistre pas la discussion.")
    }
}

@Composable
private fun LoadingStep() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth(STORY_SHARE)
                .widthIn(max = 360.dp)
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(28.dp))
                .background(Palette.TextPrimary.copy(alpha = 0.07f))
                .shimmer(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Gulp relit vos meilleurs moments…",
                color = Palette.TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}

@Composable
private fun ReadyStep(state: RewindUiState, painter: RewindPainter, actions: RewindActions) {
    val story = remember(state.scenes) { state.scenes.takeIf { it.isNotEmpty() }?.let(::StoryState) }
    if (story == null) {
        ToolErrorCard(RewindPlan.TOO_SHORT, title = "Pas encore de quoi rembobiner")
    } else {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            StoryPlayer(story, painter, dimmed = state.building, modifier = Modifier.fillMaxWidth(STORY_SHARE).widthIn(max = 360.dp))
            Spacer(Modifier.height(14.dp))
            StoryControls(story, onFullscreen = { story.fullscreen = true })
        }
        MainButton(
            "Créer la vidéo",
            subtitle = "MP4 vertical · ${(state.durationMs + 500) / 1_000} s · sans son",
            icon = Icons.Rounded.Movie,
            enabled = !state.building,
            onClick = actions.onMake,
        )
        SideButton(
            if (state.savingImage) "Enregistrement…" else "Enregistrer cette scène en image",
            Icons.Rounded.Image,
            Modifier.fillMaxWidth(),
        ) { if (!state.savingImage) actions.onImage(story.index) }
        state.imageError?.let { Hint(it, warning = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) }
        state.image?.let { ImageCard(it, actions) }
    }
    OptionsCard(state, actions)
    if (state.sample) {
        Hint(
            "Ceci est un exemple inventé. Le tien se fait avec l'export de ta discussion.",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
    }
    SideButton(if (state.sample) "Choisir ma discussion" else "Autre discussion", Icons.Rounded.UploadFile, Modifier.fillMaxWidth(), onClick = actions.onChoose)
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
        Text("Image enregistrée", color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("${image.name} · dans ${image.location}", color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
        SideButton("Partager l'image", Icons.Rounded.Share, Modifier.fillMaxWidth()) { actions.onShare(image) }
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
            BlockLabel("Période")
            OptionChips(state.periods, state.period, { it.label }, actions.onPeriod)
        }
        BlockLabel("Noms affichés")
        OptionChips(NameMode.entries.toList(), state.names, { it.label }, actions.onNames)
        Text(
            if (state.names == NameMode.REAL) {
                "Tu partages hors du groupe ? Masque les prénoms."
            } else {
                "Prénoms masqués partout : podiums, citations et nom du groupe, dans la vidéo comme dans l'image. " +
                    "Regarde quand même la story avant de partager."
            },
            color = Palette.TextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
        )
        Text("${number(state.messages)} messages pris en compte", color = Palette.TextSecondary, fontSize = 12.5.sp)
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
        DoneHeader("Rewind prêt", "${(phase.durationMs + 500) / 1_000} s · dans ${phase.saved.location}")
        Spacer(Modifier.height(18.dp))
        FilmStrip(state.scenes, 1f, painter)
    }
    MainButton("Partager la vidéo", subtitle = "Le groupe attend ça", icon = Icons.Rounded.Share) { actions.onShare(phase.saved) }
    SendTo(listOf(phase.saved))
    Row(Modifier.fillMaxWidth().staggeredEntrance(2, baseDelay = 200), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton("Regarder", Icons.Rounded.PlayArrow, Modifier.weight(1f)) { actions.onOpen(phase.saved) }
        SideButton("La story", Icons.Rounded.Replay, Modifier.weight(1f), onClick = actions.onBack)
    }
    SideButton("Autre discussion", Icons.Rounded.UploadFile, Modifier.fillMaxWidth().staggeredEntrance(3, baseDelay = 200), onClick = actions.onReset)
}

/** Width of the story in the page: its buttons stay in view under it. */
private const val STORY_SHARE = 0.8f

/** Made-up scenes shown before a file is chosen. */
private val DemoScenes: List<RewindScene> = RewindPlan.story(
    listOf(
        SceneData.Total(18_420, "Soit 50 par jour en moyenne.", "À un pas par message, vous auriez marché 13 km."),
        SceneData.Podium(
            "Le podium des bavards",
            listOf(Rank("Inès", "6 204", 1f, 0), Rank("Théo", "5 118", 0.82f, 1), Rank("Hugo", "3 940", 0.63f, 2)),
            "34 % des messages pour la première place. Quelle énergie !",
        ),
        SceneData.Emoji("😂", 2_310, listOf("🔥", "😭", "🙏", "👀")),
    ),
)
