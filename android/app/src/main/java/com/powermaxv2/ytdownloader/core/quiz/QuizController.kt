package com.powermaxv2.ytdownloader.core.quiz

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.chat.ChatExport
import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.random.Random

sealed interface QuizPhase {
    data object Idle : QuizPhase
    data object Loading : QuizPhase
    data class Failed(val message: String) : QuizPhase
    data object Setup : QuizPhase
    data object Playing : QuizPhase
}

/** A player being set up; [id] keeps the text field in place when others come and go. */
data class QuizSeat(val id: Int, val name: String)

data class QuizUiState(
    val phase: QuizPhase = QuizPhase.Idle,
    /** Name of the discussion. */
    val name: String = "",
    val sample: Boolean = false,
    val pool: QuizPool? = null,
    val seats: List<QuizSeat> = emptyList(),
    val wanted: Int = 10,
    val timer: QuizTimer = QuizTimer.NONE,
    val game: QuizGame? = null,
    /** End of the current question, on the clock of [SystemClock.elapsedRealtime]; 0 = no clock running. */
    val deadline: Long = 0,
    /** Questions skipped with this discussion: none comes back, even in the next game. */
    val skipped: Set<String> = emptySet(),
    val seen: Set<String> = emptySet(),
    val exporting: Boolean = false,
    val saved: SavedFile? = null,
) {
    val available: Int get() = pool?.available(skipped) ?: 0

    /** Questions the next game would ask. */
    val total: Int get() = QuizGame.total(wanted, seats.size, available)

    /** First names of the discussion that are not at the table yet. */
    val suggestions: List<String> get() {
        val people = pool?.people ?: return emptyList()
        val short = people.map { QuizController.shortName(it, people) }
        return short.filter { s -> seats.none { it.name.trim().equals(s, ignoreCase = true) } }.take(12)
    }
    val busy: Boolean get() = phase == QuizPhase.Playing && game != null && game.stage != QuizStage.OVER
}

/**
 * State and rules of "Qui a écrit ça ?". Everything stays in memory: the discussion is turned into a pool of
 * questions and dropped; the pool goes with [clear]. Held by [QuizHolder], so a game survives a rotation or a trip to
 * the home screen, not a restart. Called from the main thread.
 */
class QuizController(
    private val scope: CoroutineScope,
    private val load: suspend (Uri) -> ChatPhase,
    private val export: suspend (QuizGame) -> SavedFile,
    private val seed: () -> Long = { Random.nextLong() },
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val _state = MutableStateFlow(QuizUiState())
    val state: StateFlow<QuizUiState> = _state.asStateFlow()

    private var readJob: Job? = null
    private var clockJob: Job? = null
    private var exportJob: Job? = null
    private var lastSeat = 0

    /** False (nothing done) while a game is on. */
    fun pick(uri: Uri): Boolean = open { load(uri) }

    fun sample(): Boolean = open { QuizSample.load() }

    private fun open(source: suspend () -> ChatPhase): Boolean {
        if (_state.value.busy) return false
        clear()
        _state.update { it.copy(phase = QuizPhase.Loading) }
        readJob = scope.launch {
            val next = withContext(Dispatchers.Default) {
                try {
                    when (val chat = source()) {
                        is ChatPhase.Ready -> when (val result = QuizEngine.pool(chat.stats) { ensureActive() }) {
                            is QuizPoolResult.TooFew -> QuizUiState(QuizPhase.Failed(result.message))
                            is QuizPoolResult.Ready -> setup(chat, result.pool)
                        }
                        is ChatPhase.Failed -> QuizUiState(QuizPhase.Failed(chat.message))
                        else -> QuizUiState()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: OutOfMemoryError) {
                    QuizUiState(QuizPhase.Failed(ChatExport.TOO_BIG))
                } catch (e: Exception) {
                    QuizUiState(QuizPhase.Failed(tr("Impossible de lire ce fichier.")))
                }
            }
            _state.update { next.copy(wanted = it.wanted, timer = it.timer) }
        }
        return true
    }

    private fun setup(chat: ChatPhase.Ready, pool: QuizPool): QuizUiState {
        val seats = pool.people.take(FIRST_SEATS).map { QuizSeat(++lastSeat, shortName(it, pool.people)) }
        return QuizUiState(QuizPhase.Setup, chat.name, chat.sample, pool, seats)
    }

    fun rename(id: Int, name: String) = edit { s ->
        s.copy(seats = s.seats.map { if (it.id == id) it.copy(name = name.take(QuizGame.MAX_NAME)) else it })
    }

    /** Adds a player; a suggested [name] first fills an empty seat. */
    fun addSeat(name: String = "") = edit { s ->
        val kept = if (name.isEmpty()) s.seats else s.seats - setOfNotNull(s.seats.firstOrNull { it.name.isBlank() })
        if (kept.size >= QuizGame.MAX_PLAYERS) s else s.copy(seats = kept + QuizSeat(++lastSeat, name.take(QuizGame.MAX_NAME)))
    }

    fun removeSeat(id: Int) = edit { s -> if (s.seats.size <= 1) s else s.copy(seats = s.seats.filterNot { it.id == id }) }

    fun setWanted(count: Int) = edit { it.copy(wanted = count) }

    fun setTimer(timer: QuizTimer) = edit { it.copy(timer = timer) }

    private inline fun edit(change: (QuizUiState) -> QuizUiState) = _state.update { if (it.phase == QuizPhase.Setup) change(it) else it }

    /** "C'est parti" and "Rejouer". False when every question has been skipped. */
    fun start(): Boolean {
        val s = _state.value
        val pool = s.pool ?: return false
        if (s.busy) return false
        val deck = QuizEngine.deck(pool, s.total, seed(), s.skipped, s.seen)
        val game = QuizGame.start(QuizGame.names(s.seats.map { it.name }), deck, s.total, pool.people.size) ?: return false
        exportJob?.cancel()
        _state.update { it.copy(phase = QuizPhase.Playing, game = game, deadline = 0, exporting = false, saved = null) }
        return true
    }

    fun show() = play { it.show() }

    fun answer(index: Int) = play { it.answer(index) }

    fun next() = play { it.next() }

    fun skip() = play { it.skip() }

    fun stop() = play { game ->
        // Nothing answered yet: there is no ranking to show.
        if (game.turn == 0 && game.stage != QuizStage.REVEAL) null else game.stop()
    }

    private fun play(move: (QuizGame) -> QuizGame?) {
        val s = _state.value
        val game = s.game?.takeIf { s.phase == QuizPhase.Playing } ?: return
        val after = move(game)
        if (after === game) return
        clockJob?.cancel()
        if (after == null) {
            _state.update { it.copy(phase = QuizPhase.Setup, game = null, deadline = 0) }
            return
        }
        val clock = after.stage == QuizStage.QUESTION && s.timer != QuizTimer.NONE
        // The card takes a moment to turn over: it is not taken from the player.
        val length = s.timer.seconds * 1_000L + FLIP_MS
        _state.update {
            it.copy(
                game = after,
                deadline = if (clock) now() + length else 0,
                skipped = it.skipped + after.skipped,
                seen = it.seen + after.asked,
            )
        }
        if (clock) {
            clockJob = scope.launch {
                delay(length)
                // Cancelled by any move: still the same question here.
                play { it.answer(null) }
            }
        }
    }

    fun backToSetup() {
        val s = _state.value
        if (s.busy || s.pool == null) return
        exportJob?.cancel()
        _state.update { it.copy(phase = QuizPhase.Setup, game = null, exporting = false, saved = null) }
    }

    /** Saves the ranking as a picture, then gives it (or a message to show). A second call gives the same file. */
    fun share(onDone: (SavedFile?, String?) -> Unit) {
        val s = _state.value
        val game = s.game?.takeIf { it.stage == QuizStage.OVER } ?: return
        if (s.exporting) return
        s.saved?.let { return onDone(it, null) }
        _state.update { it.copy(exporting = true) }
        exportJob = scope.launch {
            var saved: SavedFile? = null
            var error: String? = null
            try {
                saved = export(game)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                error = tr("Android a refusé l'enregistrement : autorise le stockage et réessaie.")
            } catch (e: OutOfMemoryError) {
                error = tr("Pas assez de mémoire pour dessiner le classement.")
            } catch (e: Exception) {
                error = e.message ?: tr("L'enregistrement a échoué.")
            }
            _state.update { it.copy(exporting = false, saved = saved) }
            onDone(saved, error)
        }
    }

    /** Leaving the screen once the game is over: nothing of the discussion stays. */
    fun leave() {
        if (_state.value.game?.stage == QuizStage.OVER) clear()
    }

    /** Forgets the discussion, the questions and the game (the length and clock chosen stay). */
    fun clear() {
        readJob?.cancel()
        clockJob?.cancel()
        exportJob?.cancel()
        _state.update { QuizUiState(wanted = it.wanted, timer = it.timer) }
    }

    companion object {
        /** Time for the card to turn over, added to the clock. */
        const val FLIP_MS = 700L
        private const val FIRST_SEATS = 4

        /** "Léa Martin" → "Léa", unless there are two Léas. */
        fun shortName(name: String, people: List<String>): String {
            val first = name.trim().substringBefore(' ')
            val alone = people.count { it.trim().substringBefore(' ').equals(first, ignoreCase = true) } == 1
            return (if (alone && first.any { it.isLetter() }) first else name.trim()).take(QuizGame.MAX_NAME)
        }

        /** Draws the ranking and saves it in Pictures/Gulp. */
        suspend fun savePicture(context: Context, game: QuizGame, colors: (Int) -> Int): SavedFile = withContext(Dispatchers.IO) {
            val dir = WorkDir.create(context)
            try {
                val card = QuizCard.draw(context, game, colors)
                val file = File(dir, QuizCard.FILE_NAME)
                file.outputStream().use { if (!card.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException(tr("Impossible d'écrire l'image.")) }
                card.recycle()
                MediaExporter.export(context, file, ToolRegistry.CHAT_QUIZ)
            } finally {
                WorkDir.delete(context, dir)
            }
        }
    }
}

/** The one controller of the tool, made on first use with the application context. */
object QuizHolder {
    @Volatile private var controller: QuizController? = null

    fun get(context: Context, colors: (Int) -> Int): QuizController = controller ?: synchronized(this) {
        controller ?: context.applicationContext.let { app ->
            QuizController(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                load = { ChatExport.load(app, it) },
                export = { savePicture(app, it, colors) },
            )
        }.also { controller = it }
    }

    private suspend fun savePicture(app: Context, game: QuizGame, colors: (Int) -> Int) = QuizController.savePicture(app, game, colors)
}
