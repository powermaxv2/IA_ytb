package com.powermaxv2.ytdownloader.ui.tools.history

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.history.HistoryEntry
import com.powermaxv2.ytdownloader.core.history.HistoryFacts
import com.powermaxv2.ytdownloader.core.history.HistoryKind
import com.powermaxv2.ytdownloader.core.history.HistoryQuery
import com.powermaxv2.ytdownloader.core.history.HistoryView
import com.powermaxv2.ytdownloader.core.history.SavingsState
import com.powermaxv2.ytdownloader.core.history.toSavedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.ToolTopBar
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.SwitchRow
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

val HISTORY_TITLE = tr("Le ventre de Gulp")
const val HISTORY_COMMAND = "ventre"
val HISTORY_SUBTITLE = tr("Tout ce que Gulp a avalé et rendu.")

/** How long "Annuler" stays. */
private const val UNDO_MS = 6_000L

/** What the screen shows; [latest] null while the journal is being read. */
data class HistoryUiState(
    val latest: List<HistoryEntry>? = null,
    val view: HistoryView = HistoryView(),
    val query: HistoryQuery = HistoryQuery(),
    val remembering: Boolean = true,
    val savings: SavingsState = SavingsState(),
    /** Lines just forgotten that can come back. */
    val forgotten: Int = 0,
)

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
class HistoryActions(
    val exists: suspend (HistoryEntry) -> Boolean = { true },
    val onOpen: (HistoryEntry) -> Unit = {},
    val onShare: (HistoryEntry) -> Unit = {},
    val onRedo: (HistoryEntry) -> Unit = {},
    val onForget: (HistoryEntry) -> Unit = {},
    val onQuery: (HistoryQuery) -> Unit = {},
    val onRemember: (Boolean) -> Unit = {},
    val onClear: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onShareCard: () -> Unit = {},
    val onCloseCard: () -> Unit = {},
)

/**
 * "Le ventre de Gulp" (ToolRegistry.HISTORY): the files every tool saved, found again, opened, shared or made again,
 * and the weight Gulp won. State in [App.history] and [App.savings]; only addresses are kept, never the files.
 */
@Composable
fun HistoryTool(vm: MainViewModel) {
    val history = remember { App.instance.history }
    val savings = remember { App.instance.savings }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { history.open() }

    val entries by history.entries.collectAsStateWithLifecycle()
    val remembering by history.remembering.collectAsStateWithLifecycle()
    val forgotten by history.forgotten.collectAsStateWithLifecycle()
    val saved by savings.state.collectAsStateWithLifecycle()

    var text by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<HistoryKind?>(null) }
    var tool by rememberSaveable { mutableStateOf<String?>(null) }
    val query = HistoryQuery(text, kind, tool)
    var view by remember { mutableStateOf(HistoryView()) }
    var latest by remember { mutableStateOf<List<HistoryEntry>?>(null) }
    LaunchedEffect(entries, query) {
        val all = entries ?: return@LaunchedEffect
        view = withContext(Dispatchers.Default) { HistoryFacts.view(all, query, ZoneId.systemDefault(), System.currentTimeMillis(), ::toolName) }
        latest = all
        // The last file of a filter was forgotten: nothing would show, and its chip is gone.
        if (kind != null && kind !in view.kinds) kind = null
        if (tool != null && tool !in view.tools) tool = null
    }
    LaunchedEffect(forgotten) {
        if (forgotten.isNotEmpty()) {
            delay(UNDO_MS)
            history.dismissUndo()
        }
    }

    // Android 9 and older: saving the card needs the storage permission.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.invoke() else vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer la carte."), success = false)
        pending = null
    }

    fun shareCard() {
        val level = saved.level
        if (level == 0) return
        savings.savedCard?.takeIf { it.first == level }?.let { (_, file) ->
            savings.celebrated()
            shareSavedFiles(context, listOf(file), vm)
            return
        }
        val action: () -> Unit = {
            scope.launch {
                try {
                    val file = saveCard(context, level, latest.orEmpty().map { it.kind }.distinct())
                    savings.savedCard = level to file
                    savings.celebrated()
                    vm.toast(tr("Carte enregistrée dans Images › Gulp"))
                    shareSavedFiles(context, listOf(file), vm)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    vm.toast(tr("La carte n'a pas pu être enregistrée."), success = false)
                }
            }
        }
        val needs = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) {
            pending = action
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    val actions = HistoryActions(
        exists = history::exists,
        onOpen = { openSavedFile(context, it.toSavedFile(), vm) },
        onShare = { shareSavedFiles(context, listOf(it.toSavedFile()), vm) },
        onRedo = { entry -> entry.tool?.let(vm::openTool) },
        onForget = history::forget,
        onQuery = {
            text = it.text
            kind = it.kind
            tool = it.tool
        },
        onRemember = history::setRemembering,
        onClear = history::clear,
        onUndo = history::undo,
        onShareCard = ::shareCard,
        onCloseCard = savings::celebrated,
    )
    val insets = WindowInsets.systemBars.asPaddingValues()
    CompositionLocalProvider(LocalSendTarget provides remember(vm) { SendTarget.of(vm, ToolRegistry.HISTORY) }) {
        HistoryContent(
            HistoryUiState(latest, view, query, remembering, saved, forgotten.size),
            actions,
            onHome = vm::goHome,
            contentPadding = PaddingValues(top = insets.calculateTopPadding() + 16.dp, bottom = insets.calculateBottomPadding() + 32.dp),
        )
    }
}

/** Draws the milestone card and saves it in Pictures/Gulp. */
private suspend fun saveCard(context: Context, level: Int, kinds: List<HistoryKind>): SavedFile = withContext(Dispatchers.IO) {
    val dir = WorkDir.create(context)
    try {
        val bitmap = MilestoneCard.draw(
            level,
            kinds,
            ResourcesCompat.getFont(context, R.font.bricolage_extrabold),
            ResourcesCompat.getFont(context, R.font.bricolage_semibold),
        )
        val file = File(dir, MilestoneCard.outputName(level))
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        MediaExporter.export(context, file, ToolRegistry.HISTORY)
    } finally {
        withContext(NonCancellable) { WorkDir.delete(context, dir) }
    }
}

/** The whole screen for a [state] (stateless: also drawn by the screenshot tests). Lazy: up to a thousand files. */
@Composable
fun HistoryContent(
    state: HistoryUiState,
    actions: HistoryActions,
    onHome: (() -> Unit)?,
    contentPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    initiallyOpen: Long? = null,
) {
    var openId by rememberSaveable { mutableStateOf(initiallyOpen) }
    val belly = remember { BellyState() }
    val direction = LocalLayoutDirection.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(direction) + 18.dp,
                end = contentPadding.calculateEndPadding(direction) + 18.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + if (state.forgotten > 0) 64.dp else 0.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "top") { ToolTopBar(HISTORY_TITLE, HISTORY_COMMAND, HISTORY_SUBTITLE, onHome) }
            if (state.savings.celebrate > 0) {
                item(key = "milestone") {
                    Box(Modifier.animateItem()) { MilestoneReached(state.savings.celebrate, actions.onShareCard, actions.onCloseCard) }
                }
            }
            item(key = "belly") { BellyCard(state, belly, actions, Modifier.animateItem()) }
            if (state.view.total > 0) {
                item(key = "search") { Filters(state, actions, Modifier.animateItem()) }
                if (state.view.shown == 0) {
                    item(key = "nothing") {
                        Text(
                            tr("Rien de tel dans le ventre."),
                            color = Palette.TextSecondary,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                        )
                    }
                }
            }
            state.view.days.forEach { day ->
                item(key = "day ${day.date}", contentType = "day") {
                    Row(
                        Modifier
                            .animateItem()
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BlockLabel(day.label, Modifier.weight(1f))
                        Text(HistoryFacts.files(day.entries.size), color = Palette.TextTertiary, fontSize = 12.sp)
                    }
                }
                items(day.entries, key = { it.id }, contentType = { "file" }) { entry ->
                    HistoryRow(
                        entry,
                        open = entry.id == openId,
                        actions = actions,
                        onToggle = { openId = if (openId == entry.id) null else entry.id },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
            item(key = "memory") { MemoryCard(state, actions, Modifier.animateItem()) }
        }
        // Keeps its words while it slides away.
        var lastCount by remember { mutableStateOf(state.forgotten) }
        if (state.forgotten > 0) lastCount = state.forgotten
        AnimatedVisibility(
            state.forgotten > 0,
            enter = slideInVertically(spring(dampingRatio = 0.6f, stiffness = 380f)) { it * 2 } + fadeIn(),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding()),
        ) {
            UndoBar(if (lastCount == 1) tr("Ligne oubliée") else tr("{0} lignes oubliées", lastCount), actions.onUndo)
        }
    }
}

@Composable
private fun BellyCard(state: HistoryUiState, belly: BellyState, actions: HistoryActions, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .staggeredEntrance(0, baseDelay = 60)
            .toolCard()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Belly(belly, state.latest.orEmpty(), state.savings.level)
        Spacer(Modifier.height(14.dp))
        if (state.latest?.isEmpty() == true) {
            Text(
                tr("Le ventre est vide"),
                color = Palette.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (state.remembering) tr("Le prochain fichier que Gulp enregistre tombera ici.") else tr("Gulp ne se souvient de rien : l'interrupteur est plus bas."),
                color = Palette.TextSecondary,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
        }
        SavingsBlock(state.savings, actions.onShareCard)
    }
}

/** Search, then the kinds and the tools found in the journal, each on one line that scrolls. */
@Composable
private fun Filters(state: HistoryUiState, actions: HistoryActions, modifier: Modifier) {
    val query = state.query
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HistorySearchField(query.text) { actions.onQuery(query.copy(text = it)) }
        if (state.view.kinds.size > 1) {
            OptionChips(
                options = listOf<HistoryKind?>(null) + state.view.kinds,
                selected = query.kind,
                label = { it?.label ?: tr("Tout") },
                onSelect = { actions.onQuery(query.copy(kind = it)) },
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }
        if (state.view.tools.size > 1) {
            OptionChips(
                options = listOf<String?>(null) + state.view.tools,
                selected = query.tool,
                label = { it?.let(::toolName) ?: tr("Tous les outils") },
                onSelect = { actions.onQuery(query.copy(tool = it)) },
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }
    }
}

/** What Gulp remembers, and how to make it forget. */
@Composable
private fun MemoryCard(state: HistoryUiState, actions: HistoryActions, modifier: Modifier) {
    Column(
        modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SwitchRow(
            tr("Se souvenir de ce que Gulp produit"),
            tr("Le nom, la date et l'outil. Ça reste sur ce téléphone."),
            state.remembering,
            actions.onRemember,
        )
        if (state.view.total > 0) {
            SideButton(tr("Vider le ventre"), Icons.Rounded.DeleteSweep, Modifier.fillMaxWidth(), onClick = actions.onClear)
        }
        Hint(tr("Vider oublie la liste, pas les fichiers : ils restent dans tes dossiers. Le Coffre-fort et les mots de passe n'y laissent jamais de trace."))
    }
}
