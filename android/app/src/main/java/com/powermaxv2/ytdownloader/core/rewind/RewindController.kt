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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

sealed interface RewindPhase {
    data object Idle : RewindPhase

    /** The file is being read; [lines] records of it so far. */
    data class Loading(val lines: Int = 0) : RewindPhase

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
    /** The app the file comes from. */
    val app: RewindApp = RewindApp.WHATSAPP,
    /** Messages, videos, listens… of the chosen period. */
    val messages: Int = 0,
    /** The file held more than Gulp can keep. */
    val truncated: Boolean = false,
    val sample: Boolean = false,
    /** The scenes are being written again after a change of period or names. */
    val building: Boolean = false,
    /** The still pictures being saved or last saved. */
    val savingImage: Boolean = false,
    val image: SavedFile? = null,
    /** [image] was made to be sent: the phone's share sheet opens, once. */
    val shareImage: Boolean = false,
    val imageError: String? = null,
) {
    val busy: Boolean get() = phase is RewindPhase.Working
    val durationMs: Long get() = RewindPlan.totalMs(scenes)
}

/**
 * Gulp Rewind's state and work: one controller for the whole app ([shared]), so that the story survives a rotation
 * and the video keeps being made off its screen. What is read stays in memory only.
 */
class RewindController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val engine: Engine,
) {
    private val _state = MutableStateFlow(RewindUiState())
    val state: StateFlow<RewindUiState> = _state.asStateFlow()

    /** What is read from the file, over its whole length. */
    private sealed interface Source {
        class Chat(val all: ChatStats, val name: String) : Source
        class Social(val data: SocialData) : Source
    }

    @Volatile private var source: Source? = null
    private var readJob: Job? = null
    private var imageJob: Job? = null
    private var workJob: Job? = null
    private val generation = AtomicInteger(0)

    /** Changes with each file read and each change of period or names: a stale job writes nothing. */
    private val reads = AtomicInteger(0)

    /** Reads [uris] (an export can come in several archives); false while a video is being made. */
    fun open(uris: List<Uri>): Boolean = read { token ->
        val job = coroutineContext
        val found = withContext(Dispatchers.IO) {
            SocialImport.read(
                context, uris, ZoneId.systemDefault(),
                onLines = { n -> refresh(token) { if (it.phase is RewindPhase.Loading) it.copy(phase = RewindPhase.Loading(n)) else it } },
                check = { job.ensureActive() },
            )
        }
        when (found) {
            is SocialImport.Result.Chat -> chat(ChatExport.load(context, found.uri))
            is SocialImport.Result.Social -> Source.Social(found.data)
            is SocialImport.Result.Failed -> throw ChatExport.ExportError(found.message)
        }
    }

    fun openSample(app: RewindApp): Boolean =
        read(sample = true) { if (app == RewindApp.WHATSAPP) chat(ChatExport.sample()) else Source.Social(SocialSample.of(app)) }

    private fun chat(phase: ChatPhase): Source {
        if (phase !is ChatPhase.Ready) throw ChatExport.ExportError((phase as? ChatPhase.Failed)?.message ?: ChatExport.NOT_WHATSAPP)
        // The photos and stickers of a .zip are not used: let them go.
        return Source.Chat(phase.stats.copy(media = null), phase.name)
    }

    /** [load] throws an error whose message is for the user. */
    private fun read(sample: Boolean = false, load: suspend (Int) -> Source): Boolean {
        if (_state.value.busy) return false
        readJob?.cancel()
        imageJob?.cancel()
        source = null
        val token = reads.incrementAndGet()
        _state.update { RewindUiState(phase = RewindPhase.Loading(), names = it.names) }
        readJob = scope.launch(Dispatchers.Default) {
            val read = try {
                load(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val message = when (e) {
                    is ChatExport.ExportError, is SocialImport.TooMuch -> e.message.orEmpty()
                    is OutOfMemoryError -> tr("Pas assez de mémoire libre pour ce fichier : ferme d'autres apps et réessaie.")
                    else -> tr("Impossible de lire ce fichier.")
                }
                refresh(token) { it.copy(phase = RewindPhase.Unreadable(message)) }
                return@launch
            }
            if (reads.get() != token) return@launch
            val periods = when (read) {
                is Source.Chat -> RewindPlan.periods(read.all.messages)
                is Source.Social -> SocialPlan.periods(read.data)
            }
            source = read
            refresh(token) {
                it.copy(
                    periods = periods, period = periods.first(), sample = sample,
                    app = (read as? Source.Social)?.data?.app ?: RewindApp.WHATSAPP,
                    truncated = (read as? Source.Social)?.data?.truncated == true,
                )
            }
            build(read, token)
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
        _state.update { change(it).copy(building = true, savingImage = false, image = null, shareImage = false, imageError = null) }
        readJob = scope.launch(Dispatchers.Default) { build(from, token) }
    }

    /** Writes the story of the current period and names. */
    private fun build(from: Source, token: Int) {
        val now = _state.value
        val (scenes, count) = when (from) {
            is Source.Chat -> {
                val messages = RewindPlan.slice(from.all.messages, now.period)
                val stats = if (messages.size == from.all.messages.size) from.all else messages.takeIf { it.isNotEmpty() }?.let { ChatStats.of(it) }
                val names = RewindNames(from.all.people.map { it.name }, now.names)
                stats?.let { RewindPlan.scenes(it, from.name, names, RewindPainter.of(context)::canShow) }.orEmpty() to messages.size
            }
            is Source.Social -> SocialPlan.scenes(from.data, now.period, now.names) to SocialPlan.count(from.data, now.period)
        }
        refresh(token) { it.copy(phase = RewindPhase.Ready, scenes = scenes, messages = count, building = false) }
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

    /** The share sheet has been opened. */
    fun shared() = _state.update { it.copy(shareImage = false) }

    /** Saves the scene at [index] as a picture, [square] or upright, then [share]s it. */
    fun saveImage(index: Int, square: Boolean = false, share: Boolean = false) {
        val now = _state.value
        val scene = now.scenes.getOrNull(index) ?: return
        if (now.phase !is RewindPhase.Ready || now.building || now.savingImage) return
        val token = reads.get()
        _state.update { it.copy(savingImage = true, image = null, shareImage = false, imageError = null) }
        imageJob = scope.launch(Dispatchers.IO) {
            var dir: File? = null
            try {
                val folder = WorkDir.create(context).also { dir = it }
                val file = File(folder, "Rewind ${stamp()} (${index + 1}).png")
                RewindVideo.renderStill(scene, file, RewindPainter.of(context), square)
                val saved = MediaExporter.export(context, file, ToolRegistry.REWIND)
                refresh(token) { it.copy(savingImage = false, image = saved, shareImage = share) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                refresh(token) { it.copy(savingImage = false, imageError = tr("L'image n'a pas pu être enregistrée. Vérifie l'espace libre et réessaie.")) }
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
                if (folder.usableSpace < RewindVideo.SPACE_NEEDED) throw ConversionError(tr("Pas assez de place : libère environ 600 Mo et réessaie."))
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
                if (!work.renameTo(named)) throw ConversionError(tr("Impossible d'enregistrer la vidéo."))
                coroutineContext.ensureActive()
                val saved = MediaExporter.export(context, named, ToolRegistry.REWIND)
                update(token) { it.copy(phase = RewindPhase.Done(saved, RewindPlan.totalMs(scenes))) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConversionError) {
                fail(token, e.message ?: FfmpegErrors.GENERIC, e.debug)
            } catch (e: OutOfMemoryError) {
                fail(token, tr("Pas assez de mémoire libre : ferme d'autres apps et réessaie."), null)
            } catch (e: IOException) {
                fail(token, tr("Écriture impossible : vérifie l'espace libre et réessaie."), e.toString())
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
        private val DRAWING = tr("Gulp dessine ton Rewind…")
        private val JOINING = tr("Montage de la vidéo…")

        val shared: RewindController by lazy { RewindController(App.instance, App.instance.scope, App.instance.engine) }
    }
}
