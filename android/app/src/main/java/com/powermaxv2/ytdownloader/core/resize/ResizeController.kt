package com.powermaxv2.ytdownloader.core.resize

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.FileTooLarge
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.files.UnsupportedSource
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/** A chosen photo; [dims] = upright size (EXIF rotation applied), null when the provider would not tell. */
data class ResizePhoto(val file: LocalFile, val dims: Dims?)

/** A saved copy: its size before / after (bytes), its new [dims], and whether it missed the weight goal. */
data class ResizeResult(
    val name: String,
    val saved: SavedFile,
    val before: Long,
    val after: Long,
    val from: Dims,
    val dims: Dims,
    val overWeight: Boolean = false,
)

sealed interface ResizePhase {
    data object Idle : ResizePhase

    data object Reading : ResizePhase

    data class Unsupported(val message: String) : ResizePhase

    data object Ready : ResizePhase

    data class Working(val done: Int, val total: Int) : ResizePhase

    data class Done(val results: List<ResizeResult>) : ResizePhase

    data class Failed(val message: String, val debug: String? = null) : ResizePhase
}

data class ResizeUiState(
    val phase: ResizePhase = ResizePhase.Idle,
    val photos: List<ResizePhoto> = emptyList(),
    val settings: ResizeSettings = ResizeSettings(),
) {
    /** Total weight of the chosen photos, when every provider told it. */
    val totalBytes: Long? get() = photos.map { it.file.size }.takeIf { sizes -> sizes.all { it != null } }?.sumOf { it ?: 0L }
}

/**
 * The Redimensionneur's state and work. Each photo is copied into a work dir, decoded at the size it needs
 * (upright), cut to the chosen shape, scaled, written as JPG / PNG / WebP (for a weight goal, the best quality
 * then the biggest size that fit), given back its date / phone / place if asked, and saved as a new photo in
 * Pictures/Gulp. The originals never change. Held by [shared] so a batch keeps going off its screen.
 */
class ResizeController(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(ResizeUiState())
    val state: StateFlow<ResizeUiState> = _state.asStateFlow()

    private var readJob: Job? = null
    private var workJob: Job? = null
    private val generation = AtomicInteger(0)

    val busy: Boolean get() = _state.value.phase is ResizePhase.Working

    fun pick(uris: List<Uri>, add: Boolean = false): Boolean {
        if (busy) return false
        if (uris.isEmpty()) return true
        readJob?.cancel()
        val keep = if (add) _state.value.photos else emptyList()
        _state.update { it.copy(phase = ResizePhase.Reading) }
        readJob = scope.launch(Dispatchers.IO) {
            val next = try {
                describe(keep, uris)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                ResizeUiState(phase = ResizePhase.Unsupported(tr("Android a refusé l'accès : choisis les photos à nouveau.")))
            } catch (e: Exception) {
                ResizeUiState(phase = ResizePhase.Unsupported(e.message ?: tr("Impossible de lire ces photos.")))
            }
            _state.update { current -> if (current.phase is ResizePhase.Working) current else next.copy(settings = current.settings) }
        }
        return true
    }

    private suspend fun describe(keep: List<ResizePhoto>, uris: List<Uri>): ResizeUiState {
        val known = keep.map { it.file.uri }.toSet()
        val fresh = uris.filter { it !in known }
        if (keep.size + fresh.size > ResizePlan.MAX_PHOTOS) {
            return ResizeUiState(phase = ResizePhase.Unsupported(tr("{0} photos au plus à la fois.", ResizePlan.MAX_PHOTOS)), photos = keep)
        }
        val refused = ArrayList<String>()
        val photos = keep + fresh.mapNotNull { uri ->
            coroutineContext.ensureActive()
            val info = FileIntake.describe(context, uri)
            val head = runCatching { FileIntake.readHead(context, uri) }.getOrDefault(ByteArray(0))
            val gif = info.mime == "image/gif" || info.name.lowercase().endsWith(".gif")
            if (FileKind.detect(info.name, info.mime, head) != FileKind.IMAGE || gif) {
                refused += info.name
                null
            } else {
                ResizePhoto(info, readDims(uri))
            }
        }
        if (photos.isEmpty()) {
            val what = refused.firstOrNull()?.let { tr("« {0} » n'est pas une photo.", it) } ?: tr("Aucune photo.")
            return ResizeUiState(phase = ResizePhase.Unsupported(tr("{0} Le Redimensionneur prend des photos JPG, PNG, WebP ou HEIC.", what)))
        }
        return ResizeUiState(ResizePhase.Ready, photos)
    }

    /** Size without decoding the pixels, turned when the EXIF says the photo is on its side. */
    private fun readDims(uri: Uri): Dims? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        ResizeWork.upright(bounds.outWidth, bounds.outHeight, orientation)
    }.getOrNull()

    fun setSettings(settings: ResizeSettings) {
        _state.update { if (it.phase is ResizePhase.Working) it else it.copy(settings = settings) }
    }

    fun remove(photo: ResizePhoto) {
        _state.update {
            if (it.phase != ResizePhase.Ready) return@update it
            val left = it.photos - photo
            if (left.isEmpty()) ResizeUiState(settings = it.settings) else it.copy(photos = left)
        }
    }

    fun reset() {
        if (busy) return
        readJob?.cancel()
        _state.update { ResizeUiState(settings = it.settings) }
    }

    fun backToPhotos() {
        _state.update { if (it.photos.isNotEmpty() && !busy) it.copy(phase = ResizePhase.Ready) else it }
    }

    fun cancel() {
        generation.incrementAndGet()
        workJob?.cancel()
        _state.update { if (it.phase is ResizePhase.Working) it.copy(phase = ResizePhase.Ready) else it }
    }

    fun start() {
        val current = _state.value
        if (current.photos.isEmpty() || busy || current.phase is ResizePhase.Reading) return
        val token = generation.incrementAndGet()
        val photos = current.photos
        val settings = current.settings
        _state.update { it.copy(phase = ResizePhase.Working(0, photos.size)) }
        val previous = workJob
        workJob = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            val dir = try {
                WorkDir.create(context)
            } catch (e: IOException) {
                fail(token, e.message ?: tr("Impossible de préparer les photos."))
                return@launch
            }
            try {
                val results = photos.mapIndexed { index, photo ->
                    coroutineContext.ensureActive()
                    val result = resize(photo, settings, dir)
                    update(token) { if (it.phase is ResizePhase.Working) it.copy(phase = ResizePhase.Working(index + 1, photos.size)) else it }
                    result
                }
                App.instance.savings.add(results.sumOf { it.before - it.after }, ToolRegistry.IMAGE_RESIZER)
                update(token) { it.copy(phase = ResizePhase.Done(results)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConversionError) {
                fail(token, e.message ?: tr("Photo illisible."), e.debug)
            } catch (e: FileTooLarge) {
                fail(token, e.message ?: tr("Photo trop volumineuse."))
            } catch (e: UnsupportedSource) {
                fail(token, e.message ?: tr("Cette photo ne peut pas être ouverte."))
            } catch (e: SecurityException) {
                fail(token, tr("Android a refusé l'accès : choisis les photos à nouveau, ou autorise le stockage."), e.toString())
            } catch (e: IOException) {
                fail(token, tr("Lecture ou écriture impossible : vérifie l'espace libre et réessaie."), e.toString())
            } catch (e: OutOfMemoryError) {
                fail(token, tr("Pas assez de mémoire pour cette photo."), e.toString())
            } catch (e: Throwable) {
                fail(token, tr("Le redimensionnement a échoué."), e.toString())
            } finally {
                withContext(NonCancellable) { WorkDir.delete(context, dir) }
            }
        }
    }

    private suspend fun resize(photo: ResizePhoto, settings: ResizeSettings, dir: File): ResizeResult {
        val job = coroutineContext
        FileIntake.requireContent(photo.file.uri)
        if ((photo.file.size ?: 0L) > MAX_BYTES) throw FileTooLarge(MAX_BYTES)
        val copy = FileIntake.uniqueFile(dir, photo.file.name)
        val input = context.contentResolver.openInputStream(photo.file.uri) ?: throw IOException(tr("Impossible de lire cette photo."))
        input.use { stream ->
            copy.outputStream().use { output -> FileIntake.copyCapped(stream, output, MAX_BYTES) { job.ensureActive() } }
        }
        val before = copy.length()
        val resized = ResizeWork.run(copy, photo.file.name, photo.dims, settings, File(dir, "out"))
        copy.delete()
        val out = resized.file
        val after = out.length()
        val saved = MediaExporter.export(context, out, ToolRegistry.IMAGE_RESIZER)
        out.delete()
        return ResizeResult(saved.name, saved, before, after, resized.from, resized.dims, resized.overWeight)
    }

    private inline fun update(token: Int, crossinline change: (ResizeUiState) -> ResizeUiState) {
        _state.update { if (generation.get() == token) change(it) else it }
    }

    private fun fail(token: Int, message: String, debug: String? = null) {
        update(token) { it.copy(phase = ResizePhase.Failed(message, debug)) }
    }

    companion object {
        private const val MAX_BYTES: Long = 64L * 1024 * 1024

        /**
         * The one controller of the app, made on first use and kept as long as the app lives (a batch survives
         * leaving the screen), like the other tools' controllers in App.
         */
        val shared: ResizeController by lazy { ResizeController(App.instance, App.instance.scope) }
    }
}
