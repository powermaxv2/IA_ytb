package com.powermaxv2.ytdownloader.ui.tools.quiz

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.quiz.QuizController
import com.powermaxv2.ytdownloader.core.quiz.QuizHolder
import com.powermaxv2.ytdownloader.core.quiz.QuizPhase
import com.powermaxv2.ytdownloader.core.quiz.QuizStage
import com.powermaxv2.ytdownloader.core.quiz.QuizTimer
import com.powermaxv2.ytdownloader.core.quiz.QuizUiState
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.chat.personColor
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles

val CHAT_QUIZ_TITLE = tr("Qui a écrit ça ?")
const val CHAT_QUIZ_COMMAND = "quiz"
val CHAT_QUIZ_SUBTITLE = tr("Le jeu tiré de vos vrais messages.")

/** WhatsApp exports are a .txt, or a .zip when shared. */
private val ExportTypes = arrayOf("text/plain", "application/zip", "application/x-zip-compressed", "application/octet-stream")
private val GAME_ON = tr("Une partie est en cours : termine-la ou arrête-la d'abord.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class QuizActions(
    val onChoose: () -> Unit = {},
    val onSample: () -> Unit = {},
    val onName: (Int, String) -> Unit = { _, _ -> },
    val onAdd: (String) -> Unit = {},
    val onRemove: (Int) -> Unit = {},
    val onWanted: (Int) -> Unit = {},
    val onTimer: (QuizTimer) -> Unit = {},
    val onStart: () -> Unit = {},
    val onShow: () -> Unit = {},
    val onAnswer: (Int) -> Unit = {},
    val onNext: () -> Unit = {},
    val onSkip: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onSetup: () -> Unit = {},
    val onClear: () -> Unit = {},
)

/** "Qui a écrit ça ?" (ToolRegistry.CHAT_QUIZ). The game lives in memory only, in [QuizHolder]. */
@Composable
fun QuizTool(vm: MainViewModel) {
    val context = LocalContext.current
    val controller = remember { QuizHolder.get(context) { personColor(it).toArgb() } }
    val state by controller.state.collectAsStateWithLifecycle()

    LaunchedEffect(vm.pendingFile) {
        val uri = vm.consumePendingFile(ToolRegistry.CHAT_QUIZ) ?: return@LaunchedEffect
        if (!controller.pick(uri)) vm.toast(GAME_ON, success = false)
    }
    // Once the game is over, leaving the screen forgets the discussion; a rotation is not leaving.
    DisposableEffect(controller) {
        onDispose { if (context.activity()?.isChangingConfigurations != true) controller.leave() }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && !controller.pick(uri)) vm.toast(GAME_ON, success = false)
    }

    fun share() = controller.share { saved, error ->
        if (saved != null) shareSavedFiles(context, listOf(saved), vm) else vm.toast(error ?: tr("Partage impossible"), success = false)
    }
    // Android 9 and older: saving to Pictures needs the storage permission.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) share() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer l'image."), success = false)
    }
    fun start() {
        if (!controller.start()) vm.toast(tr("Plus aucune question : choisis une autre discussion."), success = false)
    }
    val actions = remember(controller, vm) {
        QuizActions(
            onChoose = {
                try {
                    picker.launch(ExportTypes)
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onSample = { controller.sample() },
            onName = controller::rename,
            onAdd = controller::addSeat,
            onRemove = controller::removeSeat,
            onWanted = controller::setWanted,
            onTimer = controller::setTimer,
            onStart = ::start,
            onShow = controller::show,
            onAnswer = controller::answer,
            onNext = controller::next,
            onSkip = controller::skip,
            onStop = controller::stop,
            onShare = {
                val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                if (needsPermission) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else share()
            },
            onSetup = controller::backToSetup,
            onClear = controller::clear,
        )
    }

    // The table talks between two touches: the screen stays on during a game.
    val view = LocalView.current
    DisposableEffect(state.busy) {
        view.keepScreenOn = state.busy
        onDispose { view.keepScreenOn = false }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(state.phase::class, state.game?.turn, state.game?.stage == QuizStage.OVER) { scroll.animateScrollTo(0) }
    // The answer appears under the card: bring it and the next button into view on small screens.
    LaunchedEffect(state.game?.stage) { if (state.game?.stage == QuizStage.REVEAL) scroll.animateScrollTo(scroll.maxValue, tween(500, delayMillis = 350)) }
    ToolScaffold(
        vm,
        title = CHAT_QUIZ_TITLE,
        command = CHAT_QUIZ_COMMAND,
        subtitle = CHAT_QUIZ_SUBTITLE.takeIf { state.phase != QuizPhase.Playing },
        scrollState = scroll,
    ) {
        QuizContent(state, actions)
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private enum class Step { IDLE, LOADING, FAILED, SETUP, GAME, OVER }

private fun stepOf(state: QuizUiState): Step = when (state.phase) {
    QuizPhase.Idle -> Step.IDLE
    QuizPhase.Loading -> Step.LOADING
    is QuizPhase.Failed -> Step.FAILED
    QuizPhase.Setup -> Step.SETUP
    QuizPhase.Playing -> if (state.game?.stage == QuizStage.OVER) Step.OVER else Step.GAME
}

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.QuizContent(state: QuizUiState, actions: QuizActions) {
    AnimatedContent(
        targetState = state,
        contentKey = ::stepOf,
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 10 }) togetherWith
                fadeOut(tween(160))
        },
        label = "quizStep",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (stepOf(current)) {
                Step.IDLE -> IdleStep(actions)
                Step.LOADING -> LoadingStep()
                Step.FAILED -> FailedStep((current.phase as? QuizPhase.Failed)?.message.orEmpty(), actions)
                Step.SETUP -> SetupStep(current, actions)
                Step.GAME -> current.game?.let { GameStep(it, current.timer, current.deadline, actions) }
                Step.OVER -> current.game?.let { PodiumStep(it, current.exporting, current.saved, actions) }
            }
        }
    }
}
