package com.powermaxv2.ytdownloader.ui.tools.course

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.course.CourseController
import com.powermaxv2.ytdownloader.core.course.CourseFormat
import com.powermaxv2.ytdownloader.core.course.CoursePause
import com.powermaxv2.ytdownloader.core.course.CourseTick
import com.powermaxv2.ytdownloader.core.course.CourseUiState
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recorder.RecPhase
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles
import kotlinx.coroutines.delay

val COURSE_TITLE = tr("Mes cours en texte")
const val COURSE_COMMAND = "cours"
val COURSE_SUBTITLE = tr("Enregistre le cours, Gulp l'écrit et le découpe. Rien ne quitte le téléphone.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class CourseActions(
    val onRecord: () -> Unit = {},
    val onPause: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onMark: () -> Unit = {},
    val onNameMark: (Int, String) -> Unit = { _, _ -> },
    val onDropMark: (Int) -> Unit = {},
    val onMicSettings: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onClose: () -> Unit = {},
    val onTitle: (String, String) -> Unit = { _, _ -> },
    val onKeepAudio: (String, Boolean) -> Unit = { _, _ -> },
    val onWrite: (String) -> Unit = {},
    val onCancelWork: () -> Unit = {},
    val onEdit: (Int, Int, String) -> Unit = { _, _, _ -> },
    val onRenameMoment: (Int, String) -> Unit = { _, _ -> },
    /** Plays from this time, or pauses when null. */
    val onPlay: (Long?) -> Unit = {},
    val onExport: (CourseFormat) -> Unit = {},
    val onOpenFile: (SavedFile) -> Unit = {},
    val onShareFile: (SavedFile) -> Unit = {},
    val onDeleteAudio: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onCloseFailure: () -> Unit = {},
)

/** The sound being listened to; [positionMs] moves often, so it is read as low as possible. */
class CoursePlayback(val playing: Boolean, val positionMs: State<Long>)

/** Mes cours en texte (ToolRegistry.COURSE). Its state lives in [App.courses], so the writing goes on off screen. */
@Composable
fun CourseTool(vm: MainViewModel) {
    val context = LocalContext.current
    val view = LocalView.current
    val controller = remember { App.instance.courses }
    val state by controller.state.collectAsStateWithLifecycle()
    val tick = controller.tick.collectAsStateWithLifecycle()
    var micDenied by remember { mutableStateOf(false) }
    val player = remember { CoursePlayer { vm.toast(tr("Ce son ne se lit pas"), success = false) } }

    LaunchedEffect(controller) { controller.refresh() }
    LaunchedEffect(controller) { controller.messages.collect { vm.toast(it) } }
    LaunchedEffect(vm.pendingFile) {
        val uri = vm.consumePendingFile(ToolRegistry.COURSE) ?: return@LaunchedEffect
        if (!controller.import(uri)) vm.toast(tr("Un cours est déjà en route : attends qu'il soit fini."), success = false)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            micDenied = false
            controller.record()
        } else {
            val activity = context.findActivity()
            micDenied = activity != null && !activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            vm.toast(tr("Gulp a besoin du micro pour enregistrer"), success = false)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && !controller.import(uri)) vm.toast(tr("Un cours est déjà en route : attends qu'il soit fini."), success = false)
    }

    // Android cuts the microphone of an app in the background: the recording waits instead of filling with silence.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                controller.pause(CoursePause.AWAY)
                player.pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.pause(CoursePause.AWAY)
            player.release()
            view.keepScreenOn = false
        }
    }
    // Also while writing: with the screen off, Android may freeze the work.
    val busy = state.rec?.phase == RecPhase.RECORDING || state.work != null
    LaunchedEffect(busy) { view.keepScreenOn = busy }
    LaunchedEffect(state.open?.id, state.rec?.id, state.current?.hasAudio) { player.release() }
    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.follow()
            delay(120)
        }
    }

    val actions = remember(controller) {
        CourseActions(
            onRecord = { if (hasMic(context)) controller.record() else permission.launch(Manifest.permission.RECORD_AUDIO) },
            onPause = { controller.pause() },
            onResume = { controller.resume() },
            onStop = controller::stop,
            onDiscard = controller::discard,
            onMark = controller::mark,
            onNameMark = controller::nameMark,
            onDropMark = controller::dropMark,
            onMicSettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onImport = {
                try {
                    picker.launch(arrayOf("audio/*", "video/*", "application/ogg"))
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onOpen = controller::open,
            onClose = controller::close,
            onTitle = controller::setTitle,
            onKeepAudio = controller::setKeepAudio,
            onWrite = {
                player.release()
                controller.write(it)
            },
            onCancelWork = controller::cancelWork,
            onEdit = controller::editParagraph,
            onRenameMoment = controller::renameMoment,
            onPlay = { from ->
                val id = controller.state.value.open?.id
                if (from == null || id == null) player.pause() else player.play(controller, id, from)
            },
            onExport = controller::export,
            onOpenFile = { openSavedFile(context, it, vm) },
            onShareFile = { shareSavedFiles(context, listOf(it), vm) },
            onDeleteAudio = {
                player.release()
                controller.deleteAudio(it)
            },
            onDelete = {
                player.release()
                controller.delete(it)
            },
            onCloseFailure = controller::closeFailure,
        )
    }

    BackHandler(state.open != null && state.rec == null, controller::close)
    val scroll = rememberScrollState()
    LaunchedEffect(state.screen, state.current?.written) { scroll.animateScrollTo(0) }

    ToolScaffold(vm, title = COURSE_TITLE, command = COURSE_COMMAND, subtitle = COURSE_SUBTITLE.takeIf { state.open == null }, scrollState = scroll) {
        CourseContent(state, tick, CoursePlayback(player.playing, player.position), micDenied && !hasMic(context), actions)
    }
}

/** What fills the screen: the library, the recording, or one lesson. */
private val CourseUiState.screen: String get() = if (rec != null) "rec" else open?.id ?: "library"

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.CourseContent(state: CourseUiState, tick: State<CourseTick>, playback: CoursePlayback, micDenied: Boolean, actions: CourseActions) {
    AnimatedContent(
        targetState = state,
        contentKey = { it.screen },
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 12 }) togetherWith
                fadeOut(tween(140))
        },
        label = "courseScreen",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val rec = current.rec
            val open = current.open
            val info = current.current
            when {
                rec != null -> RecordingView(rec, tick, actions)
                open != null && info != null -> LessonView(current, open, info, playback, actions)
                else -> LibraryView(current, micDenied, actions)
            }
        }
    }
}

/** Plays the sound of one lesson. */
private class CoursePlayer(private val onError: () -> Unit) {
    var playing by mutableStateOf(false)
        private set
    val position = mutableLongStateOf(0L)
    private var player: MediaPlayer? = null
    private var id: String? = null

    fun play(controller: CourseController, lesson: String, from: Long) {
        val ready = player?.takeIf { id == lesson } ?: open(controller, lesson) ?: return
        ready.seekTo(from.toInt())
        ready.start()
        position.longValue = from
        playing = true
    }

    private fun open(controller: CourseController, lesson: String): MediaPlayer? {
        release()
        val made = MediaPlayer()
        return try {
            made.setDataSource(controller.audio(lesson).absolutePath)
            made.prepare()
            made.setOnCompletionListener {
                playing = false
                position.longValue = 0
            }
            player = made
            id = lesson
            made
        } catch (e: Exception) {
            made.release()
            onError()
            null
        }
    }

    fun follow() {
        player?.let { p -> runCatching { p.currentPosition.toLong() }.onSuccess { position.longValue = it } }
    }

    fun pause() {
        runCatching { player?.takeIf { it.isPlaying }?.pause() }
        playing = false
    }

    fun release() {
        player?.release()
        player = null
        id = null
        playing = false
        position.longValue = 0
    }
}

private fun hasMic(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
