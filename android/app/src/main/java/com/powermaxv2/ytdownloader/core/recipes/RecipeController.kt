package com.powermaxv2.ytdownloader.core.recipes

import android.content.Context
import android.net.Uri
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.collage.Collage
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/** A file for a recipe; [stuff] null when no recipe takes it (the run then names it among the files left out). */
data class RecipeInput(val file: LocalFile, val stuff: Stuff?)

/** A step in the editor; [key] follows it while it moves. */
data class DraftStep(val key: Long, val step: RecipeStep)

/** The recipe being written. [id] null for a new one; [saved] = what it was when opened. */
data class RecipeDraft(
    val id: String?,
    val name: String,
    val input: Stuff,
    val items: List<DraftStep>,
    val saved: Recipe? = null,
    /** Asked to leave with changes not saved. */
    val leaving: Boolean = false,
) {
    val steps: List<RecipeStep> get() = items.map { it.step }
    val problems: List<ChainProblem> get() = RecipePlan.problems(input, steps)
    val problem: String? get() = RecipePlan.problem(toRecipe(id ?: "draft"))
    val changed: Boolean
        get() = if (saved == null) items.isNotEmpty() || name.isNotBlank() else saved.name != name || saved.input != input || saved.steps != steps

    fun toRecipe(newId: String) = Recipe(id ?: newId, name.trim(), input, steps)
}

sealed interface RecipePhase {
    data object Loading : RecipePhase

    data object Browse : RecipePhase

    data object Edit : RecipePhase

    /** Reading the names and types of the chosen files. */
    data object Reading : RecipePhase

    data class Working(val recipe: Recipe, val names: List<String>, val progress: RecipeProgress = RecipeProgress()) : RecipePhase

    /** [stopped]: cancelled while the results were being saved, some of them already were. */
    data class Done(
        val recipe: Recipe,
        val given: Int,
        val saved: List<SavedFile>,
        val failures: List<RecipeFailure>,
        val stopped: Boolean = false,
    ) : RecipePhase
}

data class DeletedRecipe(val recipe: Recipe, val index: Int)

data class RecipesUiState(
    val phase: RecipePhase = RecipePhase.Loading,
    val recipes: List<Recipe> = emptyList(),
    /** Files sent by another tool (or kept after a cancel), waiting for a recipe. */
    val offered: List<RecipeInput> = emptyList(),
    val draft: RecipeDraft? = null,
    val deleted: DeletedRecipe? = null,
    /** A line for the user above the list; [warning] when something went wrong. */
    val notice: String? = null,
    val warning: Boolean = false,
)

/**
 * The Recettes' state and work: the saved recipes, the one being written, and the run in progress. One controller for
 * the app ([shared]), so a run goes on when the user leaves the screen. Results are saved only once every file has gone
 * through: a cancelled run leaves nothing behind.
 */
class RecipeController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val engine: () -> Engine,
    private val media: MediaRunner? = null,
    private val onWon: (Long) -> Unit = {},
) {
    private val _state = MutableStateFlow(RecipesUiState())
    val state: StateFlow<RecipesUiState> = _state.asStateFlow()

    private val store = RecipeStore(File(context.filesDir, RecipeStore.FOLDER))
    private val writing = Mutex()
    private val generation = AtomicInteger(0)
    private val keys = AtomicInteger(0)
    private var workJob: Job? = null
    private var readJob: Job? = null

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = store.load()
            _state.update {
                it.copy(
                    phase = if (it.phase == RecipePhase.Loading) RecipePhase.Browse else it.phase,
                    recipes = loaded.recipes,
                    notice = if (loaded.damaged) tr("Le fichier de tes recettes était abîmé : Gulp a gardé ce qu'il a pu lire.") else it.notice,
                    warning = loaded.damaged || it.warning,
                )
            }
        }
    }

    val busy: Boolean get() = _state.value.phase.let { it is RecipePhase.Working || it == RecipePhase.Reading }

    // MARK: - The list

    private fun persist() {
        scope.launch(Dispatchers.IO) {
            writing.withLock {
                // The latest list, whatever the order the writes start in.
                try {
                    store.save(_state.value.recipes)
                } catch (e: IOException) {
                    _state.update { it.copy(notice = tr("Tes recettes n'ont pas pu être enregistrées : vérifie l'espace libre."), warning = true) }
                }
            }
        }
    }

    fun duplicate(id: String) {
        _state.update { s ->
            val index = s.recipes.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return@update s
            val original = s.recipes[index]
            val copy = original.copy(id = UUID.randomUUID().toString(), name = copyName(original.name, s.recipes.map { it.name }))
            s.copy(recipes = s.recipes.toMutableList().apply { add(index + 1, copy) }, deleted = null)
        }
        persist()
    }

    fun delete(id: String) {
        _state.update { s ->
            val index = s.recipes.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return@update s
            s.copy(recipes = s.recipes - s.recipes[index], deleted = DeletedRecipe(s.recipes[index], index))
        }
        persist()
    }

    fun undoDelete() {
        _state.update { s ->
            val gone = s.deleted ?: return@update s
            s.copy(recipes = s.recipes.toMutableList().apply { add(gone.index.coerceAtMost(size), gone.recipe) }, deleted = null)
        }
        persist()
    }

    /** Puts back the ready recipes that are no longer there. */
    fun restoreReady() {
        _state.update { s -> s.copy(recipes = s.recipes + ReadyRecipes.all.filter { r -> s.recipes.none { it.id == r.id } }, deleted = null) }
        persist()
    }

    fun dismissNotice() = _state.update { it.copy(notice = null, warning = false) }

    // MARK: - The editor

    fun create() = open(RecipeDraft(null, "", _state.value.offered.firstOrNull()?.stuff ?: Stuff.PHOTO, emptyList()))

    fun edit(id: String) {
        val recipe = _state.value.recipes.firstOrNull { it.id == id } ?: return
        open(RecipeDraft(recipe.id, recipe.name, recipe.input, recipe.steps.map(::item), recipe))
    }

    private fun open(draft: RecipeDraft) =
        _state.update { if (it.phase == RecipePhase.Browse) it.copy(phase = RecipePhase.Edit, draft = draft, deleted = null, notice = null, warning = false) else it }

    private fun item(step: RecipeStep) = DraftStep(keys.incrementAndGet().toLong(), step)

    private inline fun change(crossinline block: (RecipeDraft) -> RecipeDraft) =
        _state.update { s -> if (s.phase == RecipePhase.Edit && s.draft != null) s.copy(draft = block(s.draft).copy(leaving = false)) else s }

    fun setName(name: String) = change { it.copy(name = name.take(RecipePlan.MAX_NAME)) }

    /** Steps that no longer fit stay, marked with the reason: the user decides. */
    fun setInput(input: Stuff) = change { it.copy(input = input) }

    fun addStep(type: StepType, index: Int) {
        val added = item(type.default())
        change { d -> if (type in RecipePlan.possible(d.input, d.steps, index)) d.copy(items = d.items.toMutableList().apply { add(index, added) }) else d }
    }

    fun setStep(key: Long, step: RecipeStep) = change { d -> d.copy(items = d.items.map { if (it.key == key && it.step.type == step.type) it.copy(step = step) else it }) }

    fun removeStep(key: Long) = change { d -> d.copy(items = d.items.filterNot { it.key == key }) }

    fun moveStep(from: Int, to: Int) = change { d ->
        if (RecipePlan.moveRefusal(d.input, d.steps, from, to) == null) d.copy(items = Collage.move(d.items, from, to)) else d
    }

    fun saveDraft() {
        val fresh = UUID.randomUUID().toString()
        _state.update { s ->
            val draft = s.draft?.takeIf { it.problem == null } ?: return@update s
            val recipe = draft.toRecipe(fresh)
            val known = s.recipes.any { it.id == recipe.id }
            s.copy(
                phase = RecipePhase.Browse,
                recipes = if (known) s.recipes.map { if (it.id == recipe.id) recipe else it } else s.recipes + recipe,
                draft = null,
            )
        }
        persist()
    }

    /** Leaves the editor; asks first when something would be lost, unless [force]. */
    fun closeDraft(force: Boolean = false) = _state.update { s ->
        val draft = s.draft ?: return@update s
        if (!force && draft.changed && !draft.leaving) s.copy(draft = draft.copy(leaving = true)) else s.copy(phase = RecipePhase.Browse, draft = null)
    }

    fun stay() = change { it }

    // MARK: - Files

    /** Files sent by another tool: the list then shows the recipes that can take them. False while a run is going. */
    fun offer(uris: List<Uri>): Boolean {
        if (busy) return false
        if (uris.isEmpty()) return true
        read(uris) { inputs, denied ->
            val fit = inputs.filter { it.stuff != null }.take(RecipePlan.MAX_FILES)
            val odd = inputs.firstOrNull { it.stuff == null }
            val notice = when {
                denied != null -> denied
                odd != null -> tr("« {0} » ne va dans aucune recette : Gulp prend des photos, des PDF, des vidéos et des sons.", odd.file.name)
                inputs.size > RecipePlan.MAX_FILES -> tr("{0} fichiers au plus à la fois : les autres sont ignorés.", RecipePlan.MAX_FILES)
                else -> null
            }
            _state.update { s ->
                s.copy(phase = if (s.draft != null) RecipePhase.Edit else RecipePhase.Browse, offered = fit, notice = notice, warning = notice != null)
            }
        }
        return true
    }

    fun dropOffered() = _state.update { it.copy(offered = emptyList()) }

    /** Runs the recipe [id] on [uris], fresh from the picker. A file it cannot take is left out and named at the end. */
    fun runOn(id: String, uris: List<Uri>): Boolean {
        if (busy) return false
        val recipe = _state.value.recipes.firstOrNull { it.id == id } ?: return true
        if (uris.isEmpty()) return true
        read(uris) { inputs, denied ->
            val fit = inputs.mapNotNull { it.stuff }.filter { it == recipe.input }
            val wrong = when {
                inputs.size > RecipePlan.MAX_FILES -> tr("{0} fichiers au plus à la fois.", RecipePlan.MAX_FILES)
                fit.isEmpty() && inputs.isNotEmpty() -> tr("Cette recette prend {0}.", recipe.input.many)
                fit.isEmpty() -> denied ?: tr("Ces fichiers ne peuvent pas être lus.")
                else -> RecipePlan.mismatch(recipe, fit)
            }
            _state.update { it.copy(phase = RecipePhase.Browse, notice = wrong, warning = wrong != null) }
            if (wrong == null) start(recipe, inputs)
        }
        return true
    }

    /** Describes [uris], then hands them to [then] unless cancelled meanwhile; the text says why some could not be read. */
    private fun read(uris: List<Uri>, then: (List<RecipeInput>, String?) -> Unit) {
        val token = generation.incrementAndGet()
        _state.update { it.copy(phase = RecipePhase.Reading, deleted = null, notice = null, warning = false) }
        readJob = scope.launch(Dispatchers.IO) {
            var denied: String? = null
            // One more than allowed is enough to know there are too many.
            val inputs = uris.distinct().take(RecipePlan.MAX_FILES + 1).mapNotNull { uri ->
                coroutineContext.ensureActive()
                try {
                    val info = FileIntake.describe(context, uri)
                    val head = FileIntake.readHead(context, uri)
                    val gif = FileKind.sniff(head)?.ext == "gif"
                    RecipeInput(info, if (gif) null else Stuff.of(FileKind.detect(info.name, info.mime, head), info.name))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    denied = tr("Android a refusé l'accès : choisis les fichiers à nouveau.")
                    null
                } catch (e: Exception) {
                    denied = tr("Un fichier n'existe plus ou ne peut pas être lu.")
                    null
                }
            }
            if (generation.get() == token) then(inputs, denied)
        }
    }

    // MARK: - The run

    /** Runs the recipe [id] on the files waiting. */
    fun runOffered(id: String) {
        val s = _state.value
        val recipe = s.recipes.firstOrNull { it.id == id } ?: return
        if (s.phase != RecipePhase.Browse || RecipePlan.mismatch(recipe, s.offered.map { it.stuff }) != null) return
        start(recipe, s.offered)
    }

    private fun start(recipe: Recipe, inputs: List<RecipeInput>) {
        val token = generation.incrementAndGet()
        _state.update { it.copy(phase = RecipePhase.Working(recipe, inputs.map { i -> i.file.name }), offered = inputs, deleted = null, notice = null, warning = false) }
        val previous = workJob
        workJob = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            val saved = ArrayList<SavedFile>()
            var dir: File? = null
            try {
                val work = WorkDir.create(context).also { dir = it }
                val worker = if (media != null) RecipeEngine(context, work, engine, media) else RecipeEngine(context, work, engine)
                val output = worker.run(recipe, inputs.map { it.file }) { progress(token, it) }
                val failures = output.failures.toMutableList()
                var written = 0L
                output.files.forEachIndexed { i, file ->
                    coroutineContext.ensureActive()
                    progress(token, RecipeProgress(i.toFloat() / output.files.size, null, file.name, saving = true))
                    try {
                        written += file.length()
                        saved += MediaExporter.export(context, file, ToolRegistry.RECIPES)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += RecipeFailure(file.name, null, tr("Enregistrement impossible : vérifie l'espace libre et l'accès au stockage."))
                    }
                    file.delete()
                }
                won(recipe, inputs, saved, written)
                update(token) { it.copy(phase = RecipePhase.Done(recipe, inputs.size, saved.toList(), failures), offered = emptyList()) }
            } catch (e: CancellationException) {
                // Cancelled in the middle of saving: what is already in the gallery is shown, not hidden.
                if (saved.isNotEmpty()) {
                    _state.update {
                        if (it.phase == RecipePhase.Browse && generation.get() == token + 1) {
                            it.copy(phase = RecipePhase.Done(recipe, inputs.size, saved.toList(), emptyList(), stopped = true))
                        } else {
                            it
                        }
                    }
                }
                throw e
            } catch (e: Throwable) {
                val failure = RecipeFailure(recipe.name, null, RecipeEngine.reason(e))
                update(token) { it.copy(phase = RecipePhase.Done(recipe, inputs.size, saved.toList(), listOf(failure))) }
            } finally {
                dir?.let { withContext(NonCancellable) { WorkDir.delete(context, it) } }
            }
        }
    }

    /** Counts the megabytes won, only when each file gave one lighter copy of itself. */
    private fun won(recipe: Recipe, inputs: List<RecipeInput>, saved: List<SavedFile>, written: Long) {
        val lightens = recipe.steps.any { it is RecipeStep.Lighten || it is RecipeStep.Resize }
        val keepsKind = RecipePlan.flows(recipe.input, recipe.steps).all { it == Flow(recipe.input, many = true, it.silent) }
        val before = inputs.sumOf { it.file.size ?: return }
        if (lightens && keepsKind && saved.size == inputs.size && before > written) runCatching { onWon(before - written) }
    }

    /** Stops the run (or the reading of the files); the files stay, ready for another try. */
    fun cancel() {
        if (!busy) return
        generation.incrementAndGet()
        readJob?.cancel()
        workJob?.cancel()
        _state.update { if (busy) it.copy(phase = if (it.draft != null) RecipePhase.Edit else RecipePhase.Browse) else it }
    }

    /** From a result back to the recipes. */
    fun backToList() = _state.update { if (it.phase is RecipePhase.Done) it.copy(phase = RecipePhase.Browse, offered = emptyList()) else it }

    private inline fun update(token: Int, crossinline change: (RecipesUiState) -> RecipesUiState) {
        _state.update { if (generation.get() == token) change(it) else it }
    }

    private fun progress(token: Int, value: RecipeProgress) =
        update(token) { s -> (s.phase as? RecipePhase.Working)?.let { s.copy(phase = it.copy(progress = value)) } ?: s }

    companion object {
        /** "Envoi léger (copie)", then "(copie 2)"… */
        fun copyName(name: String, taken: List<String>): String {
            val base = name.replace(Regex(" \\((?:copie|copy|copia)( \\d+)?\\)$"), "")
            return generateSequence(1) { it + 1 }
                .map { n -> if (n == 1) tr(" (copie)") else tr(" (copie {0})", n) }
                .map { base.take(RecipePlan.MAX_NAME - it.length) + it }
                .first { it !in taken }
        }

        /** The one controller of the app, made on first use and kept as long as the app lives. */
        val shared: RecipeController by lazy {
            RecipeController(
                App.instance,
                App.instance.scope,
                engine = { App.instance.engine },
                onWon = { App.instance.savings.add(it, ToolRegistry.RECIPES) },
            )
        }
    }
}
