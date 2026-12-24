package com.powermaxv2.ytdownloader.ui.tools.warranty

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.warranty.ReminderChoice
import com.powermaxv2.ytdownloader.core.warranty.ReminderPlan
import com.powermaxv2.ytdownloader.core.warranty.Warranties
import com.powermaxv2.ytdownloader.core.warranty.Warranty
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDates
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDraft
import com.powermaxv2.ytdownloader.core.warranty.WarrantyExportState
import com.powermaxv2.ytdownloader.core.warranty.WarrantyReminders
import com.powermaxv2.ytdownloader.core.warranty.WarrantyScreen
import com.powermaxv2.ytdownloader.core.warranty.WarrantyUiState
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.ToolTopBar
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

val WARRANTIES_TITLE = tr("Tickets et garanties")
const val WARRANTIES_COMMAND = "garanties"
val WARRANTIES_SUBTITLE = tr("Plus jamais une garantie oubliée.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class WarrantyActions(
    val onShoot: () -> Unit = {},
    val onPick: () -> Unit = {},
    val onNew: () -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onCloseCard: () -> Unit = {},
    val onEdit: (String) -> Unit = {},
    val onDraft: ((WarrantyDraft) -> WarrantyDraft) -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    val onDrop: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onShowArchive: (Boolean) -> Unit = {},
    val onArchive: (String, Boolean) -> Unit = { _, _ -> },
    val onArchiveOver: () -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onUndo: () -> Unit = {},
    val onExportPdf: (String) -> Unit = {},
    val onExportPicture: (String) -> Unit = {},
    val onExportAll: () -> Unit = {},
    val onCloseExport: () -> Unit = {},
    val onCloseDamaged: () -> Unit = {},
    val onAllowAlerts: () -> Unit = {},
    val onOpenFile: (SavedFile) -> Unit = {},
    val onShareFile: (SavedFile) -> Unit = {},
)

/**
 * Tickets et garanties (ToolRegistry.WARRANTIES). The cards live in [App.warranties], which also feeds the reminders;
 * nothing leaves the phone.
 */
@Composable
fun WarrantyTool(vm: MainViewModel) {
    val controller = remember { App.instance.warranties }
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var today by remember { mutableStateOf(LocalDate.now()) }
    var alerts by remember { mutableStateOf(WarrantyReminders.allowed(context)) }

    // Back from another app or the settings: the day or the permission may have changed.
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        val allowed = WarrantyReminders.allowed(context)
        if (allowed && !alerts) App.instance.scope.launch { controller.refreshReminders() }
        alerts = allowed
        onPauseOrDispose { }
    }
    LaunchedEffect(controller) { controller.messages.collect { vm.toast(it, success = false) } }
    // Photos taken while Android had closed this screen behind the camera app.
    LaunchedEffect(controller) { controller.adoptShots() }
    LaunchedEffect(vm.pendingFile) {
        val uris = vm.consumePendingFiles(ToolRegistry.WARRANTIES)
        if (uris.isNotEmpty()) controller.addFiles(uris)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { controller.addFiles(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { controller.adoptShots() }

    fun shoot() {
        controller.startNew()
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", controller.newShotFile()))
        } catch (e: ActivityNotFoundException) {
            vm.toast(tr("Aucune app photo sur ce téléphone : choisis une image."), success = false)
        } catch (e: SecurityException) {
            vm.toast(tr("Android a refusé l'appareil photo."), success = false)
        } catch (e: Exception) {
            vm.toast(tr("Impossible de préparer la photo."), success = false)
        }
    }

    // Gulp declares the camera permission (QR codes): Android then wants it before opening the camera app.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else vm.toast(tr("Sans l'appareil photo, choisis une image déjà prise."), success = false)
    }

    /** Set when the user touched "Autoriser": a refusal then leads to the settings, the only place left. */
    var insist by remember { mutableStateOf(false) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        alerts = WarrantyReminders.allowed(context)
        when {
            granted -> App.instance.scope.launch { controller.refreshReminders() }
            insist && !canAskNotifications(context) -> openNotificationSettings(context, vm)
        }
        insist = false
    }

    // Android 9 and older: saving to Download needs the storage permission.
    var afterStorage by remember { mutableStateOf<(() -> Unit)?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterStorage?.invoke() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer ce fichier."), success = false)
        afterStorage = null
    }

    fun withStorage(block: () -> Unit) {
        val missing = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (missing) {
            afterStorage = block
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            block()
        }
    }

    val actions = remember(controller) {
        WarrantyActions(
            onShoot = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (granted) shoot() else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            onPick = {
                try {
                    picker.launch(arrayOf("image/*", "application/pdf"))
                } catch (e: ActivityNotFoundException) {
                    vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
                }
            },
            onNew = { controller.startNew() },
            onOpen = controller::open,
            onCloseCard = controller::openList,
            onEdit = controller::edit,
            onDraft = controller::setDraft,
            onRemovePhoto = controller::removePhoto,
            onSave = {
                // The right moment to ask: a reminder was just promised.
                controller.save { saved ->
                    val ask = saved.reminders != ReminderChoice.NONE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (ask) scope.launch { runCatching { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) } }
                }
            },
            onDrop = controller::dropDraft,
            onQuery = controller::setQuery,
            onShowArchive = controller::setArchive,
            onArchive = { id, archived ->
                controller.setArchived(id, archived)
                controller.openList()
                vm.toast(if (archived) tr("Fiche archivée") else tr("Fiche remise dans la liste"))
            },
            onArchiveOver = { controller.archiveOver(LocalDate.now()) },
            onDelete = { controller.delete(it) },
            onUndo = { controller.undoDelete() },
            onExportPdf = { id -> withStorage { controller.exportCard(id, asPdf = true) } },
            onExportPicture = { id -> withStorage { controller.exportCard(id, asPdf = false) } },
            onExportAll = { withStorage { controller.exportAll() } },
            onCloseExport = controller::cancelExport,
            onCloseDamaged = controller::closeDamaged,
            onAllowAlerts = {
                val refused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (refused) {
                    insist = true
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(context, vm)
                }
            },
            onOpenFile = { openSavedFile(context, it, vm) },
            onShareFile = { shareSavedFiles(context, listOf(it), vm) },
        )
    }

    BackHandler(enabled = state.screen == WarrantyScreen.Edit) { controller.leaveEditor() }

    val insets = WindowInsets.systemBars.asPaddingValues()
    val target = remember(vm) { SendTarget.of(vm, ToolRegistry.WARRANTIES) }
    CompositionLocalProvider(LocalSendTarget provides target) {
        WarrantyContent(
            state = state,
            today = today,
            alerts = alerts,
            actions = actions,
            onHome = vm::goHome,
            contentPadding = PaddingValues(top = insets.calculateTopPadding() + 16.dp, bottom = insets.calculateBottomPadding() + 32.dp),
        )
    }
}

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Android still shows its question (false once it was refused twice). */
private fun canAskNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val activity = context.activity() ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
}

private fun openNotificationSettings(context: Context, vm: MainViewModel) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { vm.toast(tr("Ouvre les réglages Android de Gulp, puis Notifications."), success = false) }
}

/** The whole screen for a [state] (stateless: also drawn by the screenshot tests). One lazy list, so the top bar never blinks. */
@Composable
internal fun WarrantyContent(
    state: WarrantyUiState,
    today: LocalDate,
    alerts: Boolean,
    actions: WarrantyActions,
    onHome: (() -> Unit)?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    // Where the list was before a card was opened.
    var savedIndex by rememberSaveable { mutableStateOf(0) }
    var savedOffset by rememberSaveable { mutableStateOf(0) }
    var shownKey by rememberSaveable { mutableStateOf("") }
    val key = when (val s = state.screen) {
        WarrantyScreen.List -> "list"
        WarrantyScreen.Edit -> "edit"
        is WarrantyScreen.Card -> "card ${s.id}"
    }
    LaunchedEffect(key) {
        if (shownKey.isNotEmpty() && shownKey != key) {
            if (key == "list") list.scrollToItem(savedIndex, savedOffset) else list.scrollToItem(0)
        }
        shownKey = key
    }
    val open: (String) -> Unit = {
        savedIndex = list.firstVisibleItemIndex
        savedOffset = list.firstVisibleItemScrollOffset
        actions.onOpen(it)
    }
    var viewed by remember { mutableStateOf<String?>(null) }
    val direction = LocalLayoutDirection.current
    val visible = remember(state.items, state.query, state.showArchive, today) {
        Warranties.search(Warranties.sorted(state.items.filter { it.archived == state.showArchive }, today), state.query)
    }

    Box(modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(direction) + 18.dp,
                end = contentPadding.calculateEndPadding(direction) + 18.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + if (state.undo != null) 64.dp else 0.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "top") { ToolTopBar(WARRANTIES_TITLE, WARRANTIES_COMMAND, WARRANTIES_SUBTITLE, onHome) }
            if (!state.loaded) return@LazyColumn
            when (val screen = state.screen) {
                WarrantyScreen.List -> listItems(state, visible, today, actions, open)
                WarrantyScreen.Edit -> state.draft?.let { draft ->
                    item(key = "edit") { EditorStep(draft, state.importing, today, actions, onView = { viewed = it }, modifier = Modifier.animateItem()) }
                }
                is WarrantyScreen.Card -> state.item(screen.id)?.let { w ->
                    item(key = "card ${w.id}") {
                        CardStep(w, screen.justSaved, state.export, today, alerts, actions, onView = { viewed = it }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = state.undo != null,
            enter = slideInVertically(spring(dampingRatio = 0.65f, stiffness = 380f)) { it * 2 } + fadeIn(),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 18.dp, end = 18.dp, bottom = contentPadding.calculateBottomPadding().coerceAtLeast(16.dp) - 12.dp),
        ) {
            // Kept while it slides away.
            var name by remember { mutableStateOf(state.undo?.name.orEmpty()) }
            state.undo?.let { name = it.name }
            UndoBar(name, actions.onUndo)
        }
    }
    viewed?.let { PhotoViewer(it) { viewed = null } }
}

// MARK: - List

private fun LazyListScope.listItems(
    state: WarrantyUiState,
    visible: List<Warranty>,
    today: LocalDate,
    actions: WarrantyActions,
    open: (String) -> Unit,
) {
    if (state.damaged) {
        item(key = "damaged") {
            Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolErrorCard(
                    if (state.items.isEmpty()) {
                        tr("Le fichier de tes fiches était abîmé. Gulp l'a mis de côté sans l'effacer ; tu peux ajouter de nouvelles fiches.")
                    } else {
                        tr("Le fichier de tes fiches était abîmé. Gulp a retrouvé ") +
                            (if (state.items.size == 1) tr("une fiche") else tr("{0} fiches", state.items.size)) + tr(" et a mis l'ancien fichier de côté.")
                    },
                )
                SideButton(tr("J'ai compris"), Icons.Rounded.Close, Modifier.fillMaxWidth(), onClick = actions.onCloseDamaged)
            }
        }
    }
    state.draft?.let { draft ->
        item(key = "draft") { DraftBanner(draft, actions, Modifier.animateItem()) }
    }
    if (state.items.isEmpty()) {
        item(key = "empty") { EmptyStep(actions, Modifier.animateItem()) }
        return
    }
    val archived = state.items.count { it.archived }
    val over = state.items.count { !it.archived && WarrantyDates.isOver(it.end, today) }
    item(key = "add") {
        val placed = Modifier.animateItem().staggeredEntrance(1)
        MainButton(tr("Ajouter un ticket"), icon = Icons.Rounded.Receipt, modifier = placed, onClick = actions.onNew)
    }
    if (state.items.size >= SEARCH_FROM || state.query.isNotEmpty()) {
        item(key = "search") { SearchField(state.query, actions.onQuery, Modifier.animateItem().staggeredEntrance(2)) }
    }
    if (archived > 0) {
        item(key = "filter") {
            OptionChips(
                listOf(false, true),
                state.showArchive,
                { if (it) tr("Archivées ({0})", archived) else tr("En cours ({0})", state.items.size - archived) },
                actions.onShowArchive,
                Modifier.animateItem(),
            )
        }
    }
    if (visible.isEmpty()) {
        item(key = "nothing") {
            Hint(
                if (state.query.isNotBlank()) tr("Aucune fiche ne correspond à « {0} ».", state.query.trim()) else tr("Toutes tes fiches sont archivées."),
                modifier = Modifier.animateItem().padding(horizontal = 8.dp),
            )
        }
    }
    itemsIndexed(visible, key = { _, w -> "row ${w.id}" }, contentType = { _, _ -> "row" }) { index, w ->
        WarrantyRow(w, today, index, onClick = { open(w.id) }, modifier = Modifier.animateItem())
    }
    if (over > 0 && !state.showArchive) {
        item(key = "archive") {
            SideButton(
                if (over == 1) tr("Archiver la terminée") else tr("Archiver les {0} terminées", over),
                Icons.Rounded.Archive,
                Modifier.animateItem().fillMaxWidth(),
                onClick = actions.onArchiveOver,
            )
        }
    }
    item(key = "export") {
        Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.export == WarrantyExportState.None) {
                SideButton(tr("Tout exporter (ZIP)"), Icons.Rounded.FolderZip, Modifier.fillMaxWidth(), onClick = actions.onExportAll)
            } else {
                ExportCard(state.export, tr("Tout est dans le ZIP"), actions)
            }
            Hint(PRIVACY, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

private const val SEARCH_FROM = 4
private val PRIVACY =
    tr("Tes fiches restent sur ce téléphone, sans copie ailleurs. Désinstaller Gulp les efface : exporte-les de temps en temps.")

@Composable
private fun EmptyStep(actions: WarrantyActions, modifier: Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PrintedTicket(slow = true) { SampleTicket() }
        MainButton(
            tr("Photographier un ticket"),
            subtitle = tr("L'encre s'efface, la photo reste"),
            icon = Icons.Rounded.PhotoCamera,
            modifier = Modifier.staggeredEntrance(2, baseDelay = 160),
            onClick = actions.onShoot,
        )
        Row(Modifier.fillMaxWidth().staggeredEntrance(3, baseDelay = 160), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SideButton(tr("Image ou PDF"), Icons.Rounded.PhotoLibrary, Modifier.weight(1f), onClick = actions.onPick)
            SideButton(tr("Sans photo"), Icons.Rounded.Edit, Modifier.weight(1f), onClick = actions.onNew)
        }
        Hint(PRIVACY, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

// MARK: - Card

/** One card: its ticket comes out of the printer, and rolls back into it on the way out. */
@Composable
private fun CardStep(
    w: Warranty,
    justSaved: Boolean,
    export: WarrantyExportState,
    today: LocalDate,
    alerts: Boolean,
    actions: WarrantyActions,
    onView: (String) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val stow = remember { Animatable(0f) }
    val close: () -> Unit = {
        if (!stow.isRunning && stow.value == 0f) {
            scope.launch {
                stow.animateTo(1f, tween(300, easing = FastOutLinearInEasing))
                actions.onCloseCard()
            }
        }
    }
    BackHandler(onBack = close)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PrintedTicket(slow = justSaved, stow = { stow.value }) { TicketFace(w, today) }
        if (w.photos.isNotEmpty()) PhotoStrip(w.photos, onView, Modifier.staggeredEntrance(1, baseDelay = 200))
        ReminderNote(w, today, alerts, actions, Modifier.staggeredEntrance(2, baseDelay = 200))
        MainButton(tr("Ranger le ticket"), icon = Icons.Rounded.Receipt, modifier = Modifier.staggeredEntrance(3, baseDelay = 200), onClick = close)
        if (export == WarrantyExportState.None) {
            Row(Modifier.fillMaxWidth().staggeredEntrance(4, baseDelay = 200), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton(tr("En PDF"), Icons.Rounded.PictureAsPdf, Modifier.weight(1f)) { actions.onExportPdf(w.id) }
                SideButton(tr("En image"), Icons.Rounded.Image, Modifier.weight(1f)) { actions.onExportPicture(w.id) }
            }
        } else {
            ExportCard(export, tr("La fiche est prête"), actions)
        }
        Row(Modifier.fillMaxWidth().staggeredEntrance(5, baseDelay = 200), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SideButton(tr("Modifier"), Icons.Rounded.Edit, Modifier.weight(1f)) { actions.onEdit(w.id) }
            SideButton(tr("Supprimer"), Icons.Rounded.DeleteOutline, Modifier.weight(1f)) { actions.onDelete(w.id) }
        }
        if (w.archived) {
            SideButton(tr("Remettre dans la liste"), Icons.Rounded.Unarchive, Modifier.fillMaxWidth()) { actions.onArchive(w.id, false) }
        } else if (WarrantyDates.isOver(w.end, today)) {
            SideButton(tr("Archiver"), Icons.Rounded.Archive, Modifier.fillMaxWidth()) { actions.onArchive(w.id, true) }
        }
    }
}

/** Says when the next reminder comes, or honestly that none will. */
@Composable
private fun ReminderNote(w: Warranty, today: LocalDate, alerts: Boolean, actions: WarrantyActions, modifier: Modifier) {
    if (w.archived || WarrantyDates.isOver(w.end, today)) return
    val next = remember(w, today) {
        val zone = ZoneId.systemDefault()
        // The clock of the phone for the hour, [today] for the day (screenshot tests).
        val now = if (today == LocalDate.now(zone)) Instant.now() else today.atStartOfDay(zone).toInstant()
        ReminderPlan.nextDay(w, now, zone)
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            w.reminders == ReminderChoice.NONE -> Hint(tr("Aucun rappel pour cette garantie."), modifier = Modifier.padding(horizontal = 8.dp))
            next == null -> Hint(tr("Plus de rappel à venir : la fin est toute proche."), modifier = Modifier.padding(horizontal = 8.dp))
            alerts -> Hint(tr("Prochain rappel le {0}, vers 10 h.", WarrantyDates.long(next)), modifier = Modifier.padding(horizontal = 8.dp))
            else -> {
                Hint(
                    tr("Les notifications de Gulp sont coupées : la fiche est gardée, mais aucun rappel ne pourra s'afficher."),
                    warning = true,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                SideButton(tr("Autoriser les rappels"), Icons.Rounded.NotificationsActive, Modifier.fillMaxWidth(), onClick = actions.onAllowAlerts)
            }
        }
    }
}
