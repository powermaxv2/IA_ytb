package com.powermaxv2.ytdownloader.core.rewind

import android.content.Context
import android.net.Uri
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.chat.ChatExport
import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.FfmpegErrors
import com.powermaxv2.ytdownloader.core.convert.FfmpegRunner
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.WorkDir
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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

sealed interface RewindPhase {
    data object Idle : RewindPhase

    data object Loading : RewindPhase

    /** The story can be watched (or [RewindUiState.scenes] is empty: too few messages). */
    data object Ready : RewindPhase

    /** The video is being made; [progress] 0..1 for the whole job. */
    data class Working(val progress: Float, val step: String) : RewindPhase

    data class Done(val saved: SavedFile, val durationMs: Long) : RewindPhase

    /** The file could not be read. */
    data class Unreadable(val message: String) : RewindPhase

    /** The video failed; the story is still there. */
    data class Failed(val message: String, val debug: String? = null) : RewindPhase
}

data class RewindUiState(
    val phase: RewindPhase = RewindPhase.Idle,
    val scenes: List<RewindScene> = emptyList(),
    val periods: List<RewindPeriod> = listOf(RewindPeriod.All),
    val period: RewindPeriod = RewindPeriod.All,
    val names: NameMode = NameMode.REAL,
    /** Messages of the chosen period. */
    val messages: Int = 0,
    val sample: Boolean = false,
    /** The scenes are being written again after a change of period or names. */
    val building: Boolean = false,
    /** The still pictures being saved or last saved. */
    val savingImage: Boolean = false,
    val image: SavedFile? = null,
    val imageError: String? = null,
) {
    val busy: Boolean get() = phase is RewindPhase.Working
    val durationMs: Long get() = RewindPlan.totalMs(scenes)
}

/**
 * Gulp Rewind's state and work: one controller for the whole app ([shared]), so that the story survives a rotation
 * and the video keeps being made off its screen. The discussion stays in memory only.
 */
class RewindController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val engine: Engine,
) {
    private val _state = MutableStateFlow(RewindUiState())
    val state: StateFlow<RewindUiState> = _state.asStateFlow()

    /** What is read from the file; [all] covers the whole discussion. */
    private class Source(val all: ChatStats, val name: String)

    @Volatile private var source: Source? = null
    private var readJob: Job? = null
    private var imageJob: Job? = null
    private var workJob: Job? = null
    private val generation = AtomicInteger(0)

    /** Changes with each file read and each change of period or names: a stale job writes nothing. */
    private val reads = AtomicInteger(0)

    /** Reads [uri]; false while a video is being made. */
    fun open(uri: Uri): Boolean = read { ChatExport.load(context, uri) }

    fun openSample(): Boolean = read { ChatExport.sample() }

    private fun read(load: suspend () -> ChatPhase): Boolean {
        if (_state.value.busy) return false
        readJob?.cancel()
        imageJob?.cancel()
        source = null
        val token = reads.incrementAndGet()
        _state.update { RewindUiState(phase = RewindPhase.Loading, names = it.names) }
        readJob = scope.launch(Dispatchers.Default) {
            val phase = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ChatPhase.Failed("Impossible de lire cette discussion.")
            }
            if (reads.get() != token) return@launch
            if (phase is ChatPhase.Ready) {
                // The photos and stickers of a .zip are not used: let them go.
                val stats = phase.stats.copy(media = null)
                val periods = RewindPlan.periods(stats.messages)
                val read = Source(stats, phase.name)
                source = read
                refresh(token) { it.copy(periods = periods, period = periods.first(), sample = phase.sample) }
                build(read, token)
            } else {
                refresh(token) { it.copy(phase = RewindPhase.Unreadable((phase as? ChatPhase.Failed)?.message ?: ChatExport.NOT_WHATSAPP)) }
            }
        }
        return true
    }

    fun setPeriod(period: RewindPeriod) = rebuild { it.copy(period = period) }

    fun setNames(mode: NameMode) = rebuild { it.copy(names = mode) }

    private fun rebuild(change: (RewindUiState) -> RewindUiState) {
        val from = source ?: return
        if (_state.value.phase !is RewindPhase.Ready) return
        readJob?.cancel()
        imageJob?.cancel()
        val token = reads.incrementAndGet()
        _state.update { change(it).copy(building = true, savingImage = false, image = null, imageError = null) }
        readJob = scope.launch(Dispatchers.Default) { build(from, token) }
    }

    /** Writes the story of the current period and names. */
    private fun build(from: Source, token: Int) {
        val now = _state.value
        val messages = RewindPlan.slice(from.all.messages, now.period)
        val stats = if (messages.size == from.all.messages.size) from.all else messages.takeIf { it.isNotEmpty() }?.let { ChatStats.of(it) }
        val painter = RewindPainter.of(context)
        val names = RewindNames(from.all.people.map { it.name }, now.names)
        val scenes = stats?.let { RewindPlan.scenes(it, from.name, names, painter::canShow) }.orEmpty()
        refresh(token) { it.copy(phase = RewindPhase.Ready, scenes = scenes, messages = messages.size, building = false) }
    }

    private inline fun refresh(token: Int, crossinline change: (RewindUiState) -> RewindUiState) {
        _state.update { if (reads.get() == token) change(it) else it }
    }

    /** Another discussion. The choice about names stays. */
    fun reset() {
        if (_state.value.busy) return
        readJob?.cancel()
        imageJob?.cancel()
        source = null
        reads.incrementAndGet()
        _state.update { RewindUiState(names = it.names) }
    }

    /** From a result or an error, back to the story. */
    fun backToStory() = _state.update { if (it.phase is RewindPhase.Done || it.phase is RewindPhase.Failed) it.copy(phase = RewindPhase.Ready) else it }

    fun cancel() {
        generation.incrementAndGet()
        workJob?.cancel()
        _state.update { if (it.busy) it.copy(phase = RewindPhase.Ready) else it }
    }

    /** Saves the scene at [index] as a picture. */
    fun saveImage(index: Int) {
        val now = _state.value
        val scene = now.scenes.getOrNull(index) ?: return
        if (now.phase !is RewindPhase.Ready || now.building || now.savingImage) return
        val token = reads.get()
        _state.update { it.copy(savingImage = true, image = null, imageError = null) }
        imageJob = scope.launch(Dispatchers.IO) {
            var dir: File? = null
            try {
                val folder = WorkDir.create(context).also { dir = it }
                val file = File(folder, "Rewind ${stamp()} (${index + 1}).png")
                RewindVideo.renderStill(scene, file, RewindPainter.of(context))
                val saved = MediaExporter.export(context, file)
                refresh(token) { it.copy(savingImage = false, image = saved) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                refresh(token) { it.copy(savingImage = false, imageError = "L'image n'a pas pu être enregistrée. Vérifie l'espace libre et réessaie.") }
            } finally {
                withContext(NonCancellable) { dir?.let { WorkDir.delete(context, it) } }
            }
        }
    }

    /** Makes the video of the story and saves it to the Gallery. */
    fun start() {
        val now = _state.value
        val scenes = now.scenes
        if (now.busy || now.building || scenes.isEmpty() || (now.phase !is RewindPhase.Ready && now.phase !is RewindPhase.Failed)) return
        val token = generation.incrementAndGet()
        _state.update { it.copy(phase = RewindPhase.Working(0f, DRAWING)) }
        val previous = workJob
        workJob = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            var dir: File? = null
            try {
                val folder = WorkDir.create(context).also { dir = it }
                if (folder.usableSpace < RewindVideo.SPACE_NEEDED) throw ConversionError("Pas assez de place : libère environ 400 Mo et réessaie.")
                val frames = File(folder, "frames").apply { mkdirs() }
                val out = File(folder, "out").apply { mkdirs() }
                RewindVideo.renderFrames(scenes, frames, { RewindPainter.of(context) }) { working(token, DRAW_SHARE * it, DRAWING) }
                coroutineContext.ensureActive()
                val work = File(out, "rewind.mp4")
                working(token, DRAW_SHARE, JOINING)
                val args = RewindPlan.args(WorkDir.root(context).absolutePath, frames.absolutePath, work.absolutePath)
                FfmpegRunner(context, engine).run(args, work, Target.MP4, RewindPlan.totalMs(scenes) / 1_000.0) {
                    working(token, DRAW_SHARE + (1f - DRAW_SHARE) * it.coerceIn(0f, 1f), JOINING)
                }
                frames.deleteRecursively()
                val named = File(out, "Rewind ${stamp()}.mp4")
                if (!work.renameTo(named)) throw ConversionError("Impossible d'enregistrer la vidéo.")
                coroutineContext.ensureActive()
                val saved = MediaExporter.export(context, named)
                update(token) { it.copy(phase = RewindPhase.Done(saved, RewindPlan.totalMs(scenes))) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConversionError) {
                fail(token, e.message ?: FfmpegErrors.GENERIC, e.debug)
            } catch (e: OutOfMemoryError) {
                fail(token, "Pas assez de mémoire libre : ferme d'autres apps et réessaie.", null)
            } catch (e: IOException) {
                fail(token, "Écriture impossible : vérifie l'espace libre et réessaie.", e.toString())
            } catch (e: Throwable) {
                fail(token, FfmpegErrors.GENERIC, e.toString())
            } finally {
                withContext(NonCancellable) { dir?.let { WorkDir.delete(context, it) } }
            }
        }
    }

    private inline fun update(token: Int, crossinline change: (RewindUiState) -> RewindUiState) {
        _state.update { if (generation.get() == token) change(it) else it }
    }

    /** Workers report out of order: the bar never goes back. */
    private fun working(token: Int, progress: Float, step: String) = update(token) {
        val phase = it.phase
        if (phase is RewindPhase.Working && progress >= phase.progress) it.copy(phase = RewindPhase.Working(progress, step)) else it
    }

    private fun fail(token: Int, message: String, debug: String?) = update(token) { it.copy(phase = RewindPhase.Failed(message, debug)) }

    /** "13-10-2026 14h05": nothing about the group, the file's name travels with it. */
    private fun stamp(): String {
        val c = Calendar.getInstance()
        return String.format(
            Locale.ROOT, "%02d-%02d-%04d %02dh%02d",
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.YEAR), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
        )
    }

    companion object {
        /** Share of the bar for drawing the frames; the rest is FFmpeg's. */
        const val DRAW_SHARE = 0.7f
        private const val DRAWING = "Gulp dessine ton Rewind…"
        private const val JOINING = "Montage de la vidéo…"

        val shared: RewindController by lazy { RewindController(App.instance, App.instance.scope, App.instance.engine) }
    }
}
