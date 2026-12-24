package com.powermaxv2.ytdownloader.core.wipe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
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
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

data class WipePhoto(val file: LocalFile, val facts: PhotoFacts)

/** [after] = what the saved copy still tells (read back from it). */
data class WipeResult(val name: String, val saved: SavedFile, val reencoded: Boolean, val after: PhotoFacts = PhotoFacts())

sealed interface WipePhase {
    data object Idle : WipePhase

    data object Reading : WipePhase

    data class Unsupported(val message: String) : WipePhase

    data object Ready : WipePhase

    data class Working(val done: Int, val total: Int) : WipePhase

    data class Done(val results: List<WipeResult>) : WipePhase

    data class Failed(val message: String, val debug: String? = null) : WipePhase
}

data class WipeUiState(
    val phase: WipePhase = WipePhase.Idle,
    val photos: List<WipePhoto> = emptyList(),
    val choices: WipeChoices = WipeChoices(),
) {
    val withLocation: List<WipePhoto> get() = photos.filter { it.facts.hasLocation }
    val withDevice: List<WipePhoto> get() = photos.filter { it.facts.hasDevice }
    val withAuthor: List<WipePhoto> get() = photos.filter { it.facts.hasAuthor }
    val withDate: List<WipePhoto> get() = photos.filter { it.facts.hasDate }
}

/**
 * The Gomme's state and work, held by the App: photos are read in place (their EXIF), then each is copied into a
 * work dir, cleaned by [MetaStrip] (pixels untouched for JPEG / PNG / WebP; HEIC and others are re-encoded as JPEG,
 * which drops everything), checked again, and saved as a new photo in Pictures/Gulp. The originals never change.
 */
class WipeController(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(WipeUiState())
    val state: StateFlow<WipeUiState> = _state.asStateFlow()

    private var readJob: Job? = null
    private var workJob: Job? = null
    private val generation = AtomicInteger(0)

    val busy: Boolean get() = _state.value.phase is WipePhase.Working

    fun pick(uris: List<Uri>, add: Boolean = false): Boolean {
        if (busy) return false
        if (uris.isEmpty()) return true
        readJob?.cancel()
        val keep = if (add) _state.value.photos else emptyList()
        _state.update { it.copy(phase = WipePhase.Reading) }
        readJob = scope.launch(Dispatchers.IO) {
            val next = try {
                describe(keep, uris)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                WipeUiState(phase = WipePhase.Unsupported(tr("Android a refusé l'accès : choisis les photos à nouveau.")))
            } catch (e: Exception) {
                WipeUiState(phase = WipePhase.Unsupported(e.message ?: tr("Impossible de lire ces photos.")))
            }
            _state.update { current -> if (current.phase is WipePhase.Working) current else next.copy(choices = current.choices) }
        }
        return true
    }

    private suspend fun describe(keep: List<WipePhoto>, uris: List<Uri>): WipeUiState {
        val known = keep.map { it.file.uri }.toSet()
        val fresh = uris.filter { it !in known }
        if (keep.size + fresh.size > MAX_PHOTOS) {
            return WipeUiState(phase = WipePhase.Unsupported(tr("{0} photos au plus à la fois.", MAX_PHOTOS)), photos = keep)
        }
        val refused = ArrayList<String>()
        val photos = keep + fresh.mapNotNull { uri ->
            coroutineContext.ensureActive()
            val info = FileIntake.describe(context, uri)
            val head = runCatching { FileIntake.readHead(context, uri) }.getOrDefault(ByteArray(0))
            if (FileKind.detect(info.name, info.mime, head) != FileKind.IMAGE) {
                refused += info.name
                null
            } else {
                WipePhoto(info, readFacts(uri))
            }
        }
        if (photos.isEmpty()) {
            val what = refused.firstOrNull()?.let { tr("« {0} » n'est pas une photo.", it) } ?: tr("Aucune photo.")
            return WipeUiState(phase = WipePhase.Unsupported(tr("{0} La Gomme prend des photos JPG, PNG, WebP ou HEIC.", what)))
        }
        return WipeUiState(WipePhase.Ready, photos)
    }

    private fun readFacts(uri: Uri): PhotoFacts = runCatching {
        openOriginal(uri).use { WipeWork.facts(ExifInterface(it)) }
    }.getOrNull() ?: PhotoFacts()

    /**
     * The photo as stored. Since Android 10 the system blanks the GPS of a photo read by an app without the
     * "position des contenus multimédias" permission; with it, [MediaStore.setRequireOriginal] gives the real bytes.
     * Either way the copy is cleaned: the blanked GPS tags are dropped like any other.
     */
    private fun openOriginal(uri: Uri): InputStream {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
        ) {
            val media = runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            for (candidate in listOfNotNull(media, uri)) {
                runCatching { resolver.openInputStream(MediaStore.setRequireOriginal(candidate)) }.getOrNull()?.let { return it }
            }
        }
        return resolver.openInputStream(uri) ?: throw IOException(tr("Impossible de lire cette photo."))
    }

    fun setChoices(choices: WipeChoices) {
        _state.update { if (it.phase is WipePhase.Working) it else it.copy(choices = choices) }
    }

    fun remove(photo: WipePhoto) {
        _state.update {
            if (it.phase != WipePhase.Ready) return@update it
            val left = it.photos - photo
            if (left.isEmpty()) WipeUiState(choices = it.choices) else it.copy(photos = left)
        }
    }

    fun reset() {
        if (busy) return
        readJob?.cancel()
        _state.update { WipeUiState(choices = it.choices) }
    }

    fun backToPhotos() {
        _state.update { if (it.photos.isNotEmpty() && !busy) it.copy(phase = WipePhase.Ready) else it }
    }

    fun cancel() {
        generation.incrementAndGet()
        workJob?.cancel()
        _state.update { if (it.phase is WipePhase.Working) it.copy(phase = WipePhase.Ready) else it }
    }

    fun start() {
        val current = _state.value
        if (current.photos.isEmpty() || busy || current.phase is WipePhase.Reading) return
        val token = generation.incrementAndGet()
        val photos = current.photos
        val choices = current.choices
        _state.update { it.copy(phase = WipePhase.Working(0, photos.size)) }
        val previous = workJob
        workJob = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            val dir = try {
                WorkDir.create(context)
            } catch (e: IOException) {
                fail(token, e.message ?: tr("Impossible de préparer le nettoyage."))
                return@launch
            }
            try {
                val results = photos.mapIndexed { index, photo ->
                    coroutineContext.ensureActive()
                    val result = clean(photo, choices, dir)
                    update(token) { if (it.phase is WipePhase.Working) it.copy(phase = WipePhase.Working(index + 1, photos.size)) else it }
                    result
                }
                update(token) { it.copy(phase = WipePhase.Done(results)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NotStrippable) {
                fail(token, e.message ?: tr("Photo abîmée."))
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
                fail(token, tr("Le nettoyage a échoué."), e.toString())
            } finally {
                withContext(NonCancellable) { WorkDir.delete(context, dir) }
            }
        }
    }

    private suspend fun clean(photo: WipePhoto, choices: WipeChoices, dir: File): WipeResult {
        val job = coroutineContext
        val copy = FileIntake.uniqueFile(dir, photo.file.name)
        FileIntake.requireContent(photo.file.uri)
        if ((photo.file.size ?: 0L) > MAX_BYTES) throw FileTooLarge(MAX_BYTES)
        openOriginal(photo.file.uri).use { input ->
            copy.outputStream().use { output -> FileIntake.copyCapped(input, output, MAX_BYTES) { job.ensureActive() } }
        }
        val cleaned = WipeWork.clean(copy, photo.file.name, photo.facts, choices, File(dir, "out"))
        copy.delete()
        val out = cleaned.file
        val saved = MediaExporter.export(context, out, ToolRegistry.WIPER)
        out.delete()
        return WipeResult(saved.name, saved, cleaned.reencoded, cleaned.after)
    }

    private inline fun update(token: Int, crossinline change: (WipeUiState) -> WipeUiState) {
        _state.update { if (generation.get() == token) change(it) else it }
    }

    private fun fail(token: Int, message: String, debug: String? = null) {
        update(token) { it.copy(phase = WipePhase.Failed(message, debug)) }
    }

    companion object {
        const val MAX_PHOTOS = 50
        private const val MAX_BYTES: Long = 64L * 1024 * 1024
    }
}
