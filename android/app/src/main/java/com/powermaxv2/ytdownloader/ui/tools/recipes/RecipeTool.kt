package com.powermaxv2.ytdownloader.ui.tools.recipes

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recipes.ReadyRecipes
import com.powermaxv2.ytdownloader.core.recipes.Recipe
import com.powermaxv2.ytdownloader.core.recipes.RecipeController
import com.powermaxv2.ytdownloader.core.recipes.RecipeDraft
import com.powermaxv2.ytdownloader.core.recipes.RecipePhase
import com.powermaxv2.ytdownloader.core.recipes.RecipePlan
import com.powermaxv2.ytdownloader.core.recipes.RecipeStep
import com.powermaxv2.ytdownloader.core.recipes.RecipesUiState
import com.powermaxv2.ytdownloader.core.recipes.StepType
import com.powermaxv2.ytdownloader.core.recipes.Stuff
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.DoneHeader
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.dossier.LineField
import com.powermaxv2.ytdownloader.ui.tools.openSavedFile
import com.powermaxv2.ytdownloader.ui.tools.shareSavedFiles

val RECIPES_TITLE = tr("Recettes")
const val RECIPES_COMMAND = "recettes"
val RECIPES_SUBTITLE = tr("Plusieurs outils, un seul geste.")

/** What the screen can ask for; every callback defaults to nothing (screenshot tests). */
data class RecipeActions(
    /** Runs the recipe on the files waiting, or asks for some. */
    val onRun: (Recipe) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onEdit: (String) -> Unit = {},
    val onDuplicate: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    val onUndoDelete: () -> Unit = {},
    val onRestoreReady: () -> Unit = {},
    val onDropFiles: () -> Unit = {},
    val onName: (String) -> Unit = {},
    val onInput: (Stuff) -> Unit = {},
    val onAddStep: (StepType, Int) -> Unit = { _, _ -> },
    val onStep: (Long, RecipeStep) -> Unit = { _, _ -> },
    val onRemoveStep: (Long) -> Unit = {},
    val onMoveStep: (Int, Int) -> Unit = { _, _ -> },
    val onSave: () -> Unit = {},
    val onLeave: (Boolean) -> Unit = {},
    val onStay: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onOpen: (SavedFile) -> Unit = {},
    val onShare: (List<SavedFile>) -> Unit = {},
)

/**
 * Recettes (ToolRegistry.RECIPES): chains of tools, saved and run again on new files in one touch. The state lives in
 * [RecipeController.shared], so a run goes on when the user leaves the screen.
 */
@Composable
fun RecipeTool(vm: MainViewModel) {
    val controller = remember { RecipeController.shared }
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun busy() = vm.toast(tr("Une recette est en cours : attends-la ou annule-la."), success = false)

    // Files sent by the home screen or another tool.
    LaunchedEffect(vm.pendingFile) {
        val uris = vm.consumePendingFiles(ToolRegistry.RECIPES).ifEmpty { return@LaunchedEffect }
        if (!controller.offer(uris)) busy()
    }
    // The recipe the picker was opened for: Android may restart Gulp behind it.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        val id = chosen ?: return@rememberLauncherForActivityResult
        chosen = null
        if (uris.isNotEmpty() && !controller.runOn(id, uris)) busy()
    }
    fun go(recipe: Recipe) {
        if (state.offered.isNotEmpty()) return controller.runOffered(recipe.id)
        chosen = recipe.id
        try {
            picker.launch(recipe.input.mimes.toTypedArray())
        } catch (e: ActivityNotFoundException) {
            vm.toast(tr("Aucun sélecteur de fichiers sur ce téléphone."), success = false)
        }
    }
    // Android 9 and older: saving needs the storage permission.
    var asked by remember { mutableStateOf<Recipe?>(null) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val recipe = asked
        asked = null
        if (!granted) vm.toast(tr("Gulp a besoin de l'accès au stockage pour enregistrer les résultats."), success = false) else if (recipe != null) go(recipe)
    }
    val actions = RecipeActions(
        onRun = { recipe ->
            val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                asked = recipe
                storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                go(recipe)
            }
        },
        onCreate = controller::create,
        onEdit = controller::edit,
        onDuplicate = controller::duplicate,
        onDelete = controller::delete,
        onUndoDelete = controller::undoDelete,
        onRestoreReady = controller::restoreReady,
        onDropFiles = controller::dropOffered,
        onName = controller::setName,
        onInput = controller::setInput,
        onAddStep = controller::addStep,
        onStep = controller::setStep,
        onRemoveStep = controller::removeStep,
        onMoveStep = controller::moveStep,
        onSave = controller::saveDraft,
        onLeave = { controller.closeDraft(force = it) },
        onStay = controller::stay,
        onCancel = controller::cancel,
        onBack = controller::backToList,
        onOpen = { openSavedFile(context, it, vm) },
        onShare = { shareSavedFiles(context, it, vm) },
    )
    BackHandler(state.phase == RecipePhase.Edit) { controller.closeDraft() }

    val scroll = rememberScrollState()
    LaunchedEffect(state.phase::class) { scroll.animateScrollTo(0) }
    ToolScaffold(vm, title = RECIPES_TITLE, command = RECIPES_COMMAND, subtitle = RECIPES_SUBTITLE, scrollState = scroll) {
        RecipeContent(state, actions)
    }
}

/** Body of the tool for a [state] (stateless: also drawn by the screenshot tests). */
@Composable
fun ColumnScope.RecipeContent(state: RecipesUiState, actions: RecipeActions) {
    AnimatedContent(
        targetState = state,
        contentKey = { it.phase::class },
        transitionSpec = {
            (fadeIn(tween(260, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 10 }) togetherWith
                fadeOut(tween(160))
        },
        label = "recipePhase",
        modifier = Modifier.fillMaxWidth(),
    ) { current ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (val phase = current.phase) {
                RecipePhase.Loading -> Unit
                RecipePhase.Reading -> ReadingCard(actions)
                RecipePhase.Browse -> BrowseStep(current, actions)
                RecipePhase.Edit -> current.draft?.let { EditStep(it, actions) }
                is RecipePhase.Working -> WorkingStep(phase, actions)
                is RecipePhase.Done -> DoneStep(phase, actions)
            }
        }
    }
}

@Composable
private fun BrowseStep(state: RecipesUiState, actions: RecipeActions) {
    state.notice?.let { if (state.warning) ToolErrorCard(it) else Hint(it) }
    if (state.offered.isNotEmpty()) OfferedCard(state.offered, actions.onDropFiles)
    state.deleted?.let { UndoCard(it.recipe.name, actions.onUndoDelete) }
    // With files waiting, the recipes that take them come first.
    val files = state.offered.map { it.stuff }
    val (able, others) = state.recipes.partition { files.isEmpty() || RecipePlan.mismatch(it, files) == null }
    (able + others).forEachIndexed { i, recipe ->
        key(recipe.id) {
            RecipeCard(recipe, refusal = if (files.isEmpty()) null else RecipePlan.mismatch(recipe, files), order = i, actions)
        }
    }
    MainButton(if (state.recipes.isEmpty()) tr("Écrire ma première recette") else tr("Nouvelle recette"), icon = Icons.Rounded.Add, onClick = actions.onCreate)
    if (ReadyRecipes.all.any { ready -> state.recipes.none { it.id == ready.id } } && state.deleted == null) {
        SideButton(tr("Remettre les recettes de départ"), Icons.Rounded.Restore, Modifier.fillMaxWidth(), onClick = actions.onRestoreReady)
    }
    Hint(
        tr("Tout se passe sur le téléphone. Tes fichiers d'origine ne changent pas : Gulp enregistre des copies."),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    )
}

@Composable
private fun EditStep(draft: RecipeDraft, actions: RecipeActions) {
    if (draft.leaving) LeaveCard(actions)
    Column(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(16.dp)) {
        BlockLabel(tr("Son nom"))
        Spacer(Modifier.height(10.dp))
        LineField(draft.name, tr("Photos de vente"), actions.onName, Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        BlockLabel(tr("Elle avale"))
        Spacer(Modifier.height(10.dp))
        OptionChips(Stuff.entries, draft.input, { it.label }, actions.onInput)
    }
    if (draft.items.isNotEmpty()) StepList(draft, actions)
    val possible = remember(draft.input, draft.steps) { RecipePlan.possible(draft.input, draft.steps, draft.steps.size) }
    if (possible.isNotEmpty()) AddStepCard(possible, first = draft.items.isEmpty()) { actions.onAddStep(it, draft.items.size) }
    val problem = draft.problem
    MainButton(tr("Enregistrer la recette"), icon = Icons.Rounded.Check, enabled = problem == null, onClick = actions.onSave)
    if (problem != null) Hint(problem, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    SideButton(tr("Retour aux recettes"), null, Modifier.fillMaxWidth()) { actions.onLeave(false) }
}

@Composable
private fun WorkingStep(phase: RecipePhase.Working, actions: RecipeActions) {
    WorkingCard(phase)
    Hint(tr("Tu peux revenir à l'accueil : la recette continue tant que Gulp reste ouvert."), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    SideButton(tr("Annuler"), null, Modifier.fillMaxWidth(), onClick = actions.onCancel)
}

@Composable
private fun DoneStep(phase: RecipePhase.Done, actions: RecipeActions) {
    val saved = phase.saved
    if (saved.isEmpty()) {
        ToolErrorCard(phase.failures.firstOrNull()?.reason ?: tr("Aucun fichier n'est sorti de la recette."), title = tr("« {0} » n'a rien donné", phase.recipe.name))
    } else {
        Column(Modifier.fillMaxWidth().toolCard().padding(horizontal = 16.dp, vertical = 22.dp)) {
            val given = phase.recipe.input.count(phase.given)
            DoneHeader(
                if (phase.stopped) tr("Arrêtée en route") else tr("C'est prêt"),
                if (saved.size > 1) tr("{0} au départ, {1} fichiers à l'arrivée", given, saved.size) else tr("{0} au départ, 1 fichier à l'arrivée", given),
            )
            Spacer(Modifier.height(14.dp))
            saved.take(SHOWN_RESULTS).forEachIndexed { i, file -> ResultRow(file, i) { actions.onOpen(file) } }
            if (saved.size > SHOWN_RESULTS) Hint(tr("et {0} autres, au même endroit.", saved.size - SHOWN_RESULTS))
        }
    }
    val left = if (saved.isEmpty()) phase.failures.drop(1) else phase.failures
    if (left.isNotEmpty()) FailuresCard(left)
    if (saved.isNotEmpty()) {
        SendTo(saved)
        MainButton(if (saved.size > 1) tr("Partager les {0} fichiers", saved.size) else tr("Partager"), icon = Icons.Rounded.Share) { actions.onShare(saved) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Rejouer"), Icons.Rounded.PlayArrow, Modifier.weight(1f)) {
            actions.onBack()
            actions.onRun(phase.recipe)
        }
        SideButton(tr("Recettes"), null, Modifier.weight(1f), onClick = actions.onBack)
    }
}

private const val SHOWN_RESULTS = 8
