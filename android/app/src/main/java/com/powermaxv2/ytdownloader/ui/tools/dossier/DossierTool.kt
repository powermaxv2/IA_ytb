package com.powermaxv2.ytdownloader.ui.tools.dossier

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.ZoneShape
import com.powermaxv2.ytdownloader.core.dossier.DossierKind
import com.powermaxv2.ytdownloader.core.dossier.DossierPhase
import com.powermaxv2.ytdownloader.core.dossier.DossierStep
import com.powermaxv2.ytdownloader.core.dossier.WeightLimit
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.blur.BlurActions
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles

val DOSSIER_TITLE = tr("Mon dossier")
val DOSSIER_COMMAND = tr("dossier")
val DOSSIER_SUBTITLE = tr("Tous tes papiers dans un seul PDF.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class DossierActions(
    val onResume: () -> Unit = {},
    val onErase: () -> Unit = {},
    val onStep: (DossierStep) -> Unit = {},
    val onKind: (DossierKind) -> Unit = {},
    val onAddPiece: (String) -> Unit = {},
    val onRenamePiece: (Long, String) -> Unit = { _, _ -> },
    val onRemovePiece: (Long) -> Unit = {},
    val onMovePiece: (Long, Int) -> Unit = { _, _ -> },
    val onShoot: (Long) -> Unit = {},
    val onPick: (Long) -> Unit = {},
    val onFileInbox: (Long?) -> Unit = {},
    val onDropInbox: () -> Unit = {},
    val onOpenPage: (Long) -> Unit = {},
    val onRemovePage: (Long) -> Unit = {},
    val onMovePage: (Long, Int) -> Unit = { _, _ -> },
    val onQuad: (Long, Quad) -> Unit = { _, _ -> },
    val onAutoQuad: (Long) -> Unit = {},
    val onFullQuad: (Long) -> Unit = {},
    val onRotate: (Long) -> Unit = {},
    val onFilter: (Long, ScanFilter) -> Unit = { _, _ -> },
    val onClearZones: (Long) -> Unit = {},
    val onCloseEditor: () -> Unit = {},
    val onOpenMask: (Long) -> Unit = {},
    /** The gestures on the page being masked (the stage is the one of "Flouter"). */
    val stage: BlurActions = BlurActions(),
    val onEffect: (BlurEffect) -> Unit = {},
    val onShape: (ZoneShape) -> Unit = {},
    val onWatermark: (Long, Boolean) -> Unit = { _, _ -> },
    val onStampText: (String) -> Unit = {},
    val onStampDate: (Boolean) -> Unit = {},
    val onCover: (Boolean) -> Unit = {},
    val onLimit: (WeightLimit) -> Unit = {},
    val onName: (String) -> Unit = {},
    val onMake: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onOpen: (SavedFile) -> Unit = {},
    val onShare: (SavedFile) -> Unit = {},
)

/**
 * Mon dossier (ToolRegistry.DOSSIER): a guided way from loose papers to one PDF. Choose a list, photograph or pick
 * each piece, hide and stamp, make. State in [App.dossier]; the draft is also kept on the phone until it is erased.
 */
@Composable
fun DossierTool(vm: MainViewModel) {
    val controller = remember { App.instance.dossier }
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Saved: Android may close Gulp while the camera or the picker is on screen.
    var target by rememberSaveable { mutableLongStateOf(0L) }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }

    // "Envoyer vers" and shared files.
    LaunchedEffect(vm.pendingFile) {
        val uris = vm.consumePendingFiles(ToolRegistry.DOSSIER)
        if (uris.isEmpty()) return@LaunchedEffect
        if (controller.busy) vm.toast(tr("Un dossier est en cours de fabrication : attends la fin."), success = false) else controller.offer(uris)
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        shot?.let { controller.onShot(target, it, ok) }
        shot = null
    }

    fun shoot(pieceId: Long) {
        val file = try {
            controller.newShot()
        } catch (e: Exception) {
            vm.toast(tr("Impossible de préparer la photo."), success = false)
            return
        }
        target = pieceId
        shot = file.name
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } catch (e: ActivityNotFoundException) {
            shot = null
            vm.toast(tr("Aucune app photo sur ce téléphone : choisis des images."), success = false)
        } catch (e: SecurityException) {
            shot = null
            vm.toast(tr("Android a refusé l'appareil photo."), success = false)
        }
    }

    // Gulp declares the camera permission (QR scanner): the camera app only opens once it is granted.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot(target) else vm.toast(tr("Gulp a besoin de l'appareil photo pour photographier tes papiers."), success = false)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> controller.add(target, uris) }
    // Android 9 and older: saving to Download needs the storage permission.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.make() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer le PDF."), success = false)
    }

    val actions = remember(controller) {
        DossierActions(
            onResume = controller::resume,
            onErase = controller::erase,
            onStep = controller::goTo,
            onKind = controller::setKind,
            onAddPiece = controller::addPiece,
            onRenamePiece = controller::renamePiece,
            onRemovePiece = controller::removePiece,
            onMovePiece = controller::movePiece,
            onShoot = { id ->
                target = id
                if (granted(context, Manifest.permission.CAMERA)) shoot(id) else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            onPick = { id ->
                target = id
                try {
                    picker.launch(arrayOf("image/*", "application/pdf"))
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onFileInbox = controller::fileInbox,
            onDropInbox = controller::dropInbox,
            onOpenPage = controller::openCrop,
            onRemovePage = controller::removePage,
            onMovePage = controller::movePage,
            onQuad = controller::setQuad,
            onAutoQuad = controller::autoQuad,
            onFullQuad = controller::fullQuad,
            onRotate = controller::rotate,
            onFilter = controller::setFilter,
            onClearZones = controller::clearZones,
            onCloseEditor = controller::closeEditor,
            onOpenMask = controller::openMask,
            stage = BlurActions(
                onDraw = controller::drawZone,
                onSelect = controller::selectZone,
                onBeginEdit = controller::beginEdit,
                onMove = controller::moveZone,
                onResize = controller::resizeZone,
                onDelete = controller::deleteZone,
                onUndo = controller::undoZone,
            ),
            onEffect = controller::setEffect,
            onShape = controller::setShape,
            onWatermark = controller::setWatermark,
            onStampText = controller::setStampText,
            onStampDate = controller::setStampDate,
            onCover = controller::setCover,
            onLimit = controller::setLimit,
            onName = controller::setName,
            onMake = {
                val needsStorage = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                if (needsStorage) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else controller.make()
            },
            onCancel = controller::cancel,
            onBack = controller::back,
            onOpen = { openSavedFile(context, it, vm) },
            onShare = { shareSavedFiles(context, listOf(it), vm) },
        )
    }

    // Back: an editor closes, a step goes to the one before; from the first step (or a result) it leaves the tool.
    val phase = state.phase
    val step = state.draft?.step ?: DossierStep.MODEL
    val inEditor = phase is DossierPhase.Crop || phase is DossierPhase.Mask
    BackHandler(enabled = inEditor || (phase == DossierPhase.Edit && step != DossierStep.MODEL)) {
        if (inEditor) controller.closeEditor() else controller.goTo(DossierStep.entries[step.ordinal - 1])
    }

    val scroll = rememberScrollState()
    LaunchedEffect(screenKey(state)) { scroll.animateScrollTo(0) }

    ToolScaffold(vm, title = DOSSIER_TITLE, command = DOSSIER_COMMAND, subtitle = DOSSIER_SUBTITLE, scrollState = scroll) {
        DossierContent(state, actions)
    }
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
