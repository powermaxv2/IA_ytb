package com.powermaxv2.ytdownloader.core.course

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.files.FileTooLarge
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.files.UnsupportedSource
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recorder.RecPhase
import com.powermaxv2.ytdownloader.core.recorder.RecorderController
import com.powermaxv2.ytdownloader.core.voice.VoiceModelError
import com.powermaxv2.ytdownloader.core.voice.VoiceStep
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/** Why a recording waits. */
enum class CoursePause(val message: String?) {
    USER(null),
    AWAY(tr("Le micro s'arrête quand tu quittes cet écran. Tout ce qui précède est gardé : touche Reprendre pour continuer.")),
    SILENCED(tr("Le micro a été pris par un appel ou une autre app. Tout ce qui précède est gardé : touche Reprendre pour continuer.")),
    FAILED(tr("Le micro s'est arrêté. Tout ce qui précède est gardé : touche Reprendre pour continuer.")),
}

/** The recording under way (its timer and level are in [CourseController.tick], they move 20 times a second). */
data class CourseRec(
    val id: String,
    val phase: RecPhase,
    val marks: List<CourseMark> = emptyList(),
    val pause: CoursePause = CoursePause.USER,
)

data class CourseTick(val elapsedMs: Long = 0, val live: List<Float> = emptyList())

enum class CourseStep(val label: String) {
    IMPORT(tr("Lecture du fichier")),
    DOWNLOAD(tr("Téléchargement du modèle français")),
    UNPACK(tr("Installation du modèle")),
    JOIN(tr("Préparation du son")),
    LOAD(tr("Réveil du modèle")),
    LISTEN(tr("Écriture du cours")),
}

/** The lesson being written (or imported, [id] null). */
data class CourseWork(
    val id: String?,
    val step: CourseStep,
    /** 0..1, or -1 while unknown. */
    val progress: Float = -1f,
    val detail: String? = null,
    val heardMs: Long = 0,
    val totalMs: Long = 0,
    val remainingMs: Long? = null,
    val words: Int = 0,
    /** The last words heard. */
    val tail: String = "",
)

data class CourseFailure(val id: String?, val message: String, val debug: String? = null)

data class CourseOpen(val id: String, val moments: List<CourseMoment>? = null, /** Just written: the text arrives with a flourish. */ val fresh: Boolean = false)

enum class CourseFormat(val ext: String, val label: String) { PDF("pdf", "PDF"), TXT("txt", tr("Texte")), MD("md", "Markdown") }

sealed interface CourseExport {
    data class Working(val format: CourseFormat) : CourseExport

    data class Done(val file: SavedFile, val pages: Int? = null, /** Characters the PDF could not draw. */ val missing: Int = 0) : CourseExport

    data class Failed(val message: String) : CourseExport
}

data class CourseUiState(
    val loaded: Boolean = false,
    val courses: List<CourseInfo> = emptyList(),
    /** Files found damaged when the library was read. */
    val damaged: Int = 0,
    val open: CourseOpen? = null,
    val rec: CourseRec? = null,
    val work: CourseWork? = null,
    val failure: CourseFailure? = null,
    val export: CourseExport? = null,
    val modelReady: Boolean = false,
    val recordableMs: Long = CourseSpace.MAX_MS,
) {
    val current: CourseInfo? get() = open?.let { o -> courses.firstOrNull { it.id == o.id } }
}

/**
 * Mes cours en texte: records or imports a lesson, writes it down piece by piece with the recogniser of Vocaux en texte,
 * cuts it into moments and keeps it in the private library. Held by the App, so the work survives leaving the screen;
 * there is no foreground service, so Android may freeze it when Gulp is in the background: each finished piece is on the
 * disk and the writing starts again from there.
 */
class CourseController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: CourseStore,
    private val mic: CourseMic,
    private val sound: CourseSound,
    private val ear: CourseEar,
    /** Vocaux en texte is using the recogniser (or installing the model). */
    private val earBusy: () -> Boolean = { false },
    private val main: CoroutineContext = Dispatchers.Main.immediate,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    constructor(context: Context, scope: CoroutineScope, engine: Engine, earBusy: () -> Boolean) : this(
        context, scope, CourseStore(File(context.filesDir, CourseStore.FOLDER)), PhoneMic(context), FfmpegSound(context, engine), VoskEar(context), earBusy,
    )

    /** One writer at a time on the library. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val disk = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(CourseUiState())
    val state: StateFlow<CourseUiState> = _state.asStateFlow()

    private val _tick = MutableStateFlow(CourseTick())
    val tick: StateFlow<CourseTick> = _tick.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var workJob: Job? = null
    private var exportJob: Job? = null
    private var opening: Job? = null

    init {
        refresh()
    }

    /** Reads the library again (sizes, model, room left). */
    fun refresh() {
        scope.launch(disk) {
            val first = !_state.value.loaded
            val listed = if (first) runCatching { store.load() }.getOrNull() else null
            val room = CourseSpace.recordableMs(store.freeBytes)
            val ready = ear.ready
            _state.update { s ->
                s.copy(
                    loaded = true,
                    courses = listed?.courses ?: s.courses,
                    damaged = listed?.damaged ?: s.damaged,
                    modelReady = ready,
                    recordableMs = room,
                )
            }
        }
    }

    fun closeDamaged() = _state.update { it.copy(damaged = 0) }

    fun closeFailure() = _state.update { it.copy(failure = null) }

    private fun say(message: String) {
        _messages.trySend(message)
    }

    private fun put(info: CourseInfo) = _state.update { s ->
        val rest = s.courses.filterNot { it.id == info.id }
        s.copy(courses = (rest + info).sortedByDescending { it.createdAt })
    }

    /** Changes a lesson on screen, then on the disk. */
    private fun change(id: String, block: (CourseInfo) -> CourseInfo) {
        _state.update { s -> s.copy(courses = s.courses.map { if (it.id == id) block(it) else it }) }
        scope.launch(disk) { persist(id) }
    }

    private fun persist(id: String) {
        val info = _state.value.courses.firstOrNull { it.id == id } ?: return
        try {
            store.save(info)
        } catch (e: IOException) {
            say(tr("Le téléphone a refusé l'enregistrement : vérifie la place libre."))
        }
    }

    // MARK: - Recording

    private var ticker: Job? = null
    private var banked = 0L
    private var since = 0L
    private val wave = ArrayList<Float>()
    private var peak = 0f

    /** Call from the main thread, microphone allowed. [onResult] tells whether it records. */
    fun record(onResult: (Boolean) -> Unit = {}) {
        if (_state.value.rec != null) return
        scope.launch(main) {
            val info = CourseInfo(CourseStore.newId(), CourseText.defaultTitle(LocalDateTime.now()), System.currentTimeMillis())
            val made = withContext(disk) {
                if (store.freeBytes < CourseSpace.START_BYTES) {
                    say(tr("Il reste trop peu de place sur le téléphone pour enregistrer un cours."))
                    null
                } else {
                    runCatching { store.create(info) }.getOrElse {
                        say(tr("Impossible de créer le cours sur le téléphone."))
                        null
                    }
                }
            } ?: return@launch
            if (_state.value.rec != null) return@launch
            banked = 0
            wave.clear()
            peak = 0f
            _tick.value = CourseTick()
            if (!mic.open(store.nextRecording(made.id))) {
                withContext(disk) { store.delete(made.id) }
                say(tr("Le micro ne s'ouvre pas : une autre app l'utilise peut-être."))
                onResult(false)
                return@launch
            }
            put(made)
            _state.update { it.copy(rec = CourseRec(made.id, RecPhase.RECORDING), open = null, failure = null) }
            run()
            onResult(true)
        }
    }

    private fun elapsed(): Long = if (_state.value.rec?.phase == RecPhase.RECORDING) banked + (clock() - since) else banked

    private fun run() {
        since = clock()
        ticker?.cancel()
        ticker = scope.launch(main) {
            var turns = 0
            var quiet = 0
            while (isActive && _state.value.rec?.phase == RecPhase.RECORDING) {
                val level = mic.level()
                val ms = elapsed()
                peak = maxOf(peak, level)
                while (ms / CourseText.PEAK_MS > wave.size) {
                    wave += peak
                    peak = 0f
                }
                _tick.update { CourseTick(ms, (it.live + level).takeLast(RecorderController.LIVE_BARS)) }
                turns++
                if (turns % ONE_SECOND == 0) {
                    quiet = if (mic.silenced()) quiet + 1 else 0
                    if (quiet >= 2) pause(CoursePause.SILENCED)
                    if (mic.failed()) pause(CoursePause.FAILED)
                    if (ms >= CourseSpace.MAX_MS) {
                        stop()
                        say(tr("Trois heures : l'enregistrement s'arrête là, il est gardé."))
                    }
                }
                if (turns % (ONE_SECOND * 15) == 0) {
                    if (withContext(disk) { store.freeBytes } < CourseSpace.STOP_BYTES) {
                        stop()
                        say(tr("Plus assez de place libre : l'enregistrement s'arrête là, il est gardé."))
                    } else {
                        keepRecording()
                    }
                }
                delay(TICK_MS)
            }
        }
    }

    /** Writes the length, the outline and the marks so far: a crash then loses nothing but the last seconds. */
    private fun keepRecording() {
        val rec = _state.value.rec ?: return
        val ms = elapsed()
        val bars = wave.toList()
        // Ended meanwhile: [stop] wrote the final length, this one is late.
        _state.update { s ->
            if (s.rec?.id != rec.id) s else s.copy(courses = s.courses.map { if (it.id == rec.id) it.copy(durationMs = ms, wave = bars, marks = s.rec.marks) else it })
        }
        scope.launch(disk) { persist(rec.id) }
    }

    /** Ends the current file; [resume] opens the next one. */
    fun pause(why: CoursePause = CoursePause.USER) {
        val rec = _state.value.rec ?: return
        if (rec.phase != RecPhase.RECORDING) return
        banked = elapsed()
        ticker?.cancel()
        mic.close()
        _state.update { it.copy(rec = rec.copy(phase = RecPhase.PAUSED, pause = why)) }
        _tick.update { it.copy(elapsedMs = banked) }
        keepRecording()
    }

    fun resume(): Boolean {
        val rec = _state.value.rec ?: return false
        if (rec.phase != RecPhase.PAUSED) return false
        if (!mic.open(store.nextRecording(rec.id))) {
            say(tr("Le micro ne s'ouvre pas : une autre app l'utilise peut-être."))
            return false
        }
        _state.update { it.copy(rec = it.rec?.copy(phase = RecPhase.RECORDING, pause = CoursePause.USER)) }
        run()
        return true
    }

    /** "Marquer ce moment": the time counts, the title can come later ([nameMark]). */
    fun mark() {
        val ms = elapsed()
        _state.update { s ->
            val rec = s.rec ?: return@update s
            // A double touch is one mark.
            if (rec.marks.lastOrNull()?.let { ms - it.atMs < 1_500 } == true) s else s.copy(rec = rec.copy(marks = rec.marks + CourseMark(ms)))
        }
        keepRecording()
    }

    fun nameMark(index: Int, title: String) {
        _state.update { s ->
            val rec = s.rec ?: return@update s
            s.copy(rec = rec.copy(marks = rec.marks.mapIndexed { i, m -> if (i == index) m.copy(title = title.take(CourseText.MAX_TITLE)) else m }))
        }
        saveSoon()
    }

    fun dropMark(index: Int) {
        _state.update { s ->
            val rec = s.rec ?: return@update s
            s.copy(rec = rec.copy(marks = rec.marks.filterIndexed { i, _ -> i != index }))
        }
        saveSoon()
    }

    private var soon: Job? = null

    private fun saveSoon() {
        soon?.cancel()
        soon = scope.launch(main) {
            delay(700)
            keepRecording()
        }
    }

    /** Ends the recording and opens the lesson, ready to be written. */
    fun stop() {
        val rec = _state.value.rec ?: return
        val ms = elapsed()
        ticker?.cancel()
        soon?.cancel()
        if (rec.phase == RecPhase.RECORDING) mic.close()
        if (peak > 0f) wave += peak
        val bars = wave.toList()
        val short = ms < RecorderController.MIN_MS
        _state.update { s ->
            s.copy(
                rec = null,
                open = if (short) null else CourseOpen(rec.id),
                courses = if (short) {
                    s.courses.filterNot { it.id == rec.id }
                } else {
                    s.courses.map { if (it.id == rec.id) it.copy(durationMs = ms, wave = bars, marks = rec.marks, hasAudio = true) else it }
                },
            )
        }
        _tick.value = CourseTick()
        if (short) say(tr("Trop court : rien n'a été gardé."))
        scope.launch(disk) {
            if (short) {
                store.delete(rec.id)
            } else {
                persist(rec.id)
                measure(rec.id)
            }
        }
    }

    /** Throws the recording away. */
    fun discard() {
        val rec = _state.value.rec ?: return
        ticker?.cancel()
        soon?.cancel()
        if (rec.phase == RecPhase.RECORDING) mic.close()
        _state.update { s -> s.copy(rec = null, courses = s.courses.filterNot { it.id == rec.id }) }
        _tick.value = CourseTick()
        scope.launch(disk) { if (!store.delete(rec.id)) say(tr("Une partie de l'enregistrement n'a pas pu être effacée.")) }
    }

    /** What the folder weighs now. */
    private fun measure(id: String) {
        val info = _state.value.courses.firstOrNull { it.id == id } ?: return
        val now = store.measured(info)
        _state.update { s -> s.copy(courses = s.courses.map { if (it.id == id) it.copy(bytes = now.bytes, hasAudio = now.hasAudio) else it }) }
    }

    // MARK: - Import

    /** Takes in the sound of [uri]; false when a lesson is already being written or recorded. */
    fun import(uri: Uri): Boolean {
        if (_state.value.work != null || _state.value.rec != null) return false
        _state.update { it.copy(work = CourseWork(null, CourseStep.IMPORT), failure = null, open = null) }
        workJob = scope.launch(Dispatchers.IO) {
            val id = CourseStore.newId()
            work(null) {
                try {
                    val file = sound.describe(uri)
                    val title = CourseText.cleanTitle(SafeNames.baseOf(file.name).replace('_', ' '), tr("Cours importé"))
                    val info = CourseInfo(id, title, System.currentTimeMillis(), source = file.name)
                    withContext(disk) { store.create(info) }
                    sound.import(uri, store.audio(id)) { p -> progress { it.copy(progress = p) } }
                    val ms = sound.durationMs(store.audio(id))
                    if (ms < MIN_IMPORT_MS) throw ConversionError(tr("Ce son est vide ou trop court pour être écrit."))
                    val ready = info.copy(durationMs = ms)
                    withContext(disk) { store.save(ready) }
                    put(store.measured(ready))
                    _state.update { it.copy(open = CourseOpen(id)) }
                } catch (e: Throwable) {
                    withContext(NonCancellable + disk) { if (_state.value.courses.none { it.id == id }) store.delete(id) }
                    throw e
                }
            }
        }
        return true
    }

    // MARK: - Writing

    private fun progress(change: (CourseWork) -> CourseWork) = _state.update { s -> s.copy(work = s.work?.let(change)) }

    /** Runs [block] as the only work, and turns what goes wrong into a sentence. */
    private suspend fun work(id: String?, block: suspend () -> Unit) {
        val mine = coroutineContext[Job]
        fun fail(message: String, debug: String? = null) = _state.update { it.copy(failure = CourseFailure(id, message, debug)) }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConversionError) {
            fail(e.message ?: tr("Ce son n'a pas pu être lu."), e.debug)
        } catch (e: VoiceModelError) {
            fail(e.message ?: tr("Le modèle n'a pas pu être installé."), e.debug)
        } catch (e: FileTooLarge) {
            fail(e.message ?: tr("Fichier trop volumineux."))
        } catch (e: UnsupportedSource) {
            fail(e.message ?: tr("Ce fichier ne peut pas être ouvert."))
        } catch (e: SecurityException) {
            fail(tr("Android a refusé l'accès : choisis le fichier à nouveau."), e.toString())
        } catch (e: IOException) {
            fail(tr("Lecture ou écriture impossible : vérifie la place libre et réessaie."), e.toString())
        } catch (e: Throwable) {
            // Native errors of the recogniser (a phone it does not support, a model that will not load).
            fail(tr("La reconnaissance vocale n'a pas pu démarrer sur ce téléphone."), e.toString())
        } finally {
            if (workJob === mine || workJob == null) _state.update { it.copy(work = null, modelReady = ear.ready) }
        }
    }

    fun setTitle(id: String, title: String) = change(id) { it.copy(title = CourseText.cleanTitle(title, it.title)) }

    fun setKeepAudio(id: String, keep: Boolean) = change(id) { it.copy(keepAudio = keep) }

    /** Writes the lesson [id] down, from where it was left. */
    fun write(id: String) {
        val info = _state.value.courses.firstOrNull { it.id == id } ?: return
        if (_state.value.work != null || _state.value.rec != null) return
        if (earBusy()) {
            say(tr("Vocaux en texte écrit déjà un son : attends qu'il ait fini."))
            return
        }
        _state.update { it.copy(work = CourseWork(id, CourseStep.LOAD, totalMs = info.durationMs, heardMs = info.heardMs), failure = null) }
        workJob = scope.launch(Dispatchers.IO) {
            work(id) { writeDown(id) }
        }
    }

    private suspend fun writeDown(id: String) {
        val audio = store.audio(id)
        ear.prepare { step, p, detail ->
            val mine = if (step == VoiceStep.DOWNLOAD) CourseStep.DOWNLOAD else CourseStep.UNPACK
            progress { it.copy(step = mine, progress = p, detail = detail) }
        }
        val parts = store.recordings(id)
        if (!audio.exists() && parts.isNotEmpty()) {
            progress { it.copy(step = CourseStep.JOIN, progress = -1f, detail = null) }
            sound.join(parts, audio) { p -> progress { it.copy(progress = p) } }
        }
        // Joined earlier, but the pieces were not cleared (crash in between).
        if (audio.exists()) parts.forEach { it.delete() }

        val pieces = store.pieces(id).toMutableList()
        store.repair(id, pieces)
        var at = pieces.lastOrNull()?.nextMs ?: 0L
        val known = _state.value.courses.firstOrNull { it.id == id }?.durationMs ?: 0
        val total = if (audio.exists()) sound.durationMs(audio).takeIf { it > 0 } ?: known else at
        if (total <= 0) throw ConversionError(tr("Le son de ce cours est introuvable : il ne peut plus être écrit."))
        var words = pieces.sumOf { p -> p.spoken.sumOf { it.words } }
        progress { it.copy(step = CourseStep.LOAD, progress = -1f, detail = null, heardMs = at, totalMs = total, words = words) }
        if (at < total - CoursePieces.CRUMB_MS) {
            ear.session { listener ->
                val started = clock()
                val from = at
                while (at < total - CoursePieces.CRUMB_MS) {
                    coroutineContext.ensureActive()
                    val start = at
                    val length = minOf(CoursePieces.PIECE_MS, total - start)
                    val heard = sound.piece(audio, start, length) { pcm ->
                        listener.listen(pcm, start) { tail, ms ->
                            val left = CoursePieces.remainingMs(ms - from, clock() - started, total - ms)
                            progress {
                                it.copy(
                                    step = CourseStep.LISTEN, progress = (ms.toFloat() / total).coerceIn(0f, 1f),
                                    heardMs = ms, tail = tail, remainingMs = left,
                                )
                            }
                        }
                    }
                    coroutineContext.ensureActive()
                    // Less sound than asked: that was the end, whatever the file says of its length.
                    val last = heard == null || start + length >= total || heard.lengthMs < length - SHORT_MS
                    val kept = CoursePieces.keep(heard?.spoken.orEmpty(), start, start + length, last)
                    val next = if (last) total else kept.nextMs
                    val piece = CoursePiece(start, next, kept.spoken, heard?.peaks.orEmpty())
                    withContext(NonCancellable + disk) { store.append(id, piece) }
                    pieces += piece
                    words += piece.spoken.sumOf { it.words }
                    at = next
                    progress { it.copy(words = words) }
                    change(id) { it.copy(heardMs = at, durationMs = total) }
                }
            }
        }
        finish(id, pieces, total)
    }

    private suspend fun finish(id: String, pieces: List<CoursePiece>, total: Long) = withContext(NonCancellable + disk) {
        val info = _state.value.courses.firstOrNull { it.id == id } ?: return@withContext
        val moments = CourseCut.moments(pieces.flatMap { it.spoken }, info.marks)
        if (moments.isEmpty()) {
            // Heard to the end without a word: nothing to keep from it, the sound stays.
            store.repair(id, emptyList())
            change(id) { it.copy(heardMs = 0) }
            throw ConversionError(tr("Aucune parole reconnue. Le son est peut-être trop faible, trop bruité, ou dans une autre langue que le français."))
        }
        store.saveText(id, moments)
        if (!info.keepAudio) store.deleteAudio(id)
        val peaks = pieces.flatMap { it.peaks }
        val done = store.measured(
            info.copy(
                written = true, heardMs = total, durationMs = total, words = CourseText.words(moments), moments = moments.size,
                wave = peaks.ifEmpty { info.wave },
            ),
        )
        store.save(done)
        put(done)
        measure(id)
        _state.update { s -> if (s.open?.id == id) s.copy(open = CourseOpen(id, moments, fresh = true)) else s }
        if (_state.value.open?.id != id) say(tr("« {0} » est écrit.", done.title))
    }

    /** Stops the import or the writing; the finished pieces stay. */
    fun cancelWork() {
        val job = workJob ?: return
        workJob = null
        job.cancel()
        scope.launch {
            // The next work waits for this one to let go of its files.
            job.join()
            _state.update { it.copy(work = null) }
        }
    }

    // MARK: - Reading and changing

    fun open(id: String) {
        val info = _state.value.courses.firstOrNull { it.id == id } ?: return
        opening?.cancel()
        _state.update { it.copy(open = CourseOpen(id), export = null, failure = it.failure?.takeIf { f -> f.id == id }) }
        if (!info.written) return
        opening = scope.launch(disk) {
            val read = runCatching { store.text(info) }.getOrNull()
            if (read == null || read.moments.isEmpty()) {
                // Nothing left to rebuild the text from: it can be written again if the sound is there.
                change(id) { it.copy(written = false, heardMs = 0, words = 0, moments = 0) }
                say(tr("Le texte de ce cours était abîmé : il a été mis de côté."))
                return@launch
            }
            if (read.damaged) say(tr("Le texte était abîmé : Gulp l'a refait, sans tes corrections."))
            _state.update { s -> if (s.open?.id == id) s.copy(open = CourseOpen(id, read.moments)) else s }
        }
    }

    fun close() {
        exportJob?.cancel()
        _state.update { it.copy(open = null, export = null, failure = null) }
    }

    fun editParagraph(m: Int, p: Int, text: String) = edit { CourseEdit.paragraph(it, m, p, text) }

    fun renameMoment(m: Int, title: String) = edit { CourseEdit.title(it, m, title) }

    private fun edit(block: (List<CourseMoment>) -> List<CourseMoment>) {
        val open = _state.value.open ?: return
        val before = open.moments ?: return
        val after = block(before)
        if (after == before) return
        val words = CourseText.words(after)
        _state.update { s ->
            // A saved file no longer matches the text.
            if (s.open?.id == open.id) s.copy(open = s.open.copy(moments = after, fresh = false), export = null) else s
        }
        scope.launch(disk) {
            val latest = _state.value.open?.takeIf { it.id == open.id }?.moments ?: after
            try {
                store.saveText(open.id, latest)
            } catch (e: IOException) {
                say(tr("La correction n'a pas pu être enregistrée : vérifie la place libre."))
            }
        }
        change(open.id) { it.copy(words = words) }
    }

    fun audio(id: String): File = store.audio(id)

    fun deleteAudio(id: String) {
        if (_state.value.work?.id == id) return
        scope.launch(disk) {
            if (!store.deleteAudio(id)) say(tr("Le son n'a pas pu être effacé."))
            measure(id)
            change(id) { it.copy(keepAudio = false) }
        }
    }

    /** Deletes the lesson for good, text and sound. */
    fun delete(id: String) {
        if (_state.value.rec?.id == id) return
        val job = workJob.takeIf { _state.value.work?.id == id }
        if (job != null) cancelWork()
        _state.update { s ->
            s.copy(courses = s.courses.filterNot { it.id == id }, open = s.open?.takeIf { it.id != id }, export = null, failure = null)
        }
        scope.launch(disk) {
            job?.join()
            say(if (store.delete(id)) tr("Cours supprimé du téléphone") else tr("Une partie du cours n'a pas pu être effacée."))
        }
    }

    // MARK: - Export

    fun export(format: CourseFormat) {
        val info = _state.value.current ?: return
        val moments = _state.value.open?.moments ?: return
        if (_state.value.export is CourseExport.Working) return
        _state.update { it.copy(export = CourseExport.Working(format)) }
        exportJob = scope.launch(Dispatchers.IO) {
            var dir: File? = null
            try {
                dir = WorkDir.create(context)
                val job = coroutineContext
                val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(info.createdAt), ZoneId.systemDefault())
                val file = File(dir, SafeNames.sanitize("${SafeNames.sanitize(info.title, tr("Cours")).take(90).trim()}.${format.ext}"))
                val pdf = when (format) {
                    CourseFormat.PDF -> CoursePdf.of(context).write(info, moments, at, file) { job.ensureActive() }
                    CourseFormat.TXT -> null.also { file.writeText(CourseFiles.text(info, moments, at)) }
                    CourseFormat.MD -> null.also { file.writeText(CourseFiles.markdown(info, moments, at)) }
                }
                val saved = MediaExporter.export(context, file, ToolRegistry.COURSE)
                exported(info.id, CourseExport.Done(saved, pdf?.pages, pdf?.missing ?: 0))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exported(info.id, CourseExport.Failed(tr("Le fichier n'a pas pu être enregistré : vérifie la place libre et réessaie.")))
            } finally {
                withContext(NonCancellable) { dir?.let { WorkDir.delete(context, it) } }
            }
        }
    }

    private fun exported(id: String, result: CourseExport) = _state.update { s ->
        if (s.open?.id == id && s.export is CourseExport.Working) s.copy(export = result) else s
    }

    fun closeExport() = _state.update { it.copy(export = null) }

    private companion object {
        const val TICK_MS = 50L
        const val ONE_SECOND = 20
        const val MIN_IMPORT_MS = 500L

        /** A piece may be this much shorter than asked without being the last one. */
        const val SHORT_MS = 2_000L
    }
}
