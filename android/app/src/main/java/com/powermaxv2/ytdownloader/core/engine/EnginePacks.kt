package com.powermaxv2.ytdownloader.core.engine

import android.content.Context
import android.net.ConnectivityManager
import com.powermaxv2.ytdownloader.core.Http
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.yausername.youtubedl_common.SharedPrefsHelper
import com.yausername.youtubedl_common.utils.ZipUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** What the installation card shows; null when there is nothing to install. */
sealed interface PackState {
    val packs: List<EnginePack>

    /** Mobile data: [bytes] to download, waiting for a yes. */
    data class Asking(override val packs: List<EnginePack>, val bytes: Long) : PackState
    data class Working(override val packs: List<EnginePack>, val done: Long, val total: Long, val unpacking: Boolean = false) : PackState {
        val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    }
    data class Failed(override val packs: List<EnginePack>, val message: String) : PackState
}

/** An engine is not there and will not be: the message is French and shown as is. */
class EngineMissing(message: String) : Exception(message)

/** The bytes [from] to [to] (included) of the archive at [url]. */
fun interface PackSource {
    fun open(url: String, from: Long, to: Long): InputStream
}

/**
 * Installs the engines when a tool first needs them: [ensure] returns at once when they are there, else shows the
 * installation card (AppRoot) and waits for it. A download cut short goes on from where it stopped.
 */
class EnginePacks(
    private val context: Context,
    private val abi: String? = EnginePack.abiOf(context.applicationInfo.nativeLibraryDir.orEmpty()),
    private val slices: (EnginePack) -> PackSlice? = { pack -> pack.slices[abi] },
    private val source: PackSource = PackSource { url, from, to -> Http.openRange(url, from, to) },
    private val metered: () -> Boolean = { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow<PackState?>(null)
    val state: StateFlow<PackState?> = _state.asStateFlow()

    private enum class Answer { YES, LATER }

    private val answers = Channel<Answer>(Channel.CONFLATED)
    private val gate = Mutex()

    /** Grows at each "Plus tard": the jobs that were waiting behind the card give up with it. */
    @Volatile
    private var refusals = 0

    private val root get() = File(context.noBackupFilesDir, "youtubedl-android")
    private fun folder(pack: EnginePack) = File(File(root, "packages"), pack.folder)
    private fun marker(pack: EnginePack) = File(folder(pack), MARKER)

    fun accept() {
        answers.trySend(Answer.YES)
    }

    fun later() {
        answers.trySend(Answer.LATER)
    }

    /** Whether [pack] is ready to use. An engine unpacked by an older Gulp, which carried it, is kept. */
    fun installed(pack: EnginePack): Boolean {
        val slice = slices(pack) ?: return false
        val marker = marker(pack)
        if (runCatching { marker.readText() }.getOrNull() == slice.sha256) return true
        val old = SharedPrefsHelper.get(context, pack.prefKey)
        if (old != slice.size.toString() || !folder(pack).isDirectory) return false
        return runCatching { settle(pack, slice) }.isSuccess
    }

    /** youtubedl-android finds no archive in the APK (size 0) and must take the folder as up to date. */
    private fun settle(pack: EnginePack, slice: PackSlice) {
        SharedPrefsHelper.update(context, pack.prefKey, "0")
        marker(pack).writeText(slice.sha256)
    }

    /** Returns once [wanted] are installed; throws [EngineMissing] when the person says later. */
    suspend fun ensure(wanted: List<EnginePack>) {
        if (withContext(io) { wanted.all(::installed) }) return
        val asked = refusals
        gate.withLock {
            if (refusals != asked) throw EngineMissing(REFUSED)
            val missing = withContext(io) { wanted.filterNot(::installed) }
            if (missing.isEmpty()) return
            try {
                install(missing)
            } finally {
                _state.value = null
            }
        }
    }

    private suspend fun install(missing: List<EnginePack>) {
        val total = missing.sumOf { slices(it)?.packed ?: throw EngineMissing(tr("Ce téléphone n'est pas pris en charge par le {0}.", it.title)) }
        while (answers.tryReceive().isSuccess) Unit // an answer to an earlier card
        if (metered()) {
            _state.value = PackState.Asking(missing, total)
            await()
        }
        while (true) {
            val failure = try {
                working(missing, total)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: EngineMissing) {
                throw e
            } catch (e: PackError) {
                e.message.orEmpty()
            } catch (_: IOException) {
                tr("La connexion a coupé. Ce qui est déjà arrivé est gardé.")
            } catch (_: Exception) {
                tr("L'installation n'a pas pu se terminer.")
            }
            _state.value = PackState.Failed(missing, failure)
            await()
        }
    }

    /** Waits for the card's answer. */
    private suspend fun await() {
        if (answers.receive() == Answer.LATER) refuse()
    }

    private fun refuse(): Nothing {
        refusals++
        throw EngineMissing(REFUSED)
    }

    /** Downloads and unpacks, unless "Plus tard" is touched meanwhile. */
    private suspend fun working(missing: List<EnginePack>, total: Long) = coroutineScope {
        _state.value = PackState.Working(missing, 0, total)
        val stopped = AtomicBoolean(false)
        val job = launch(io) {
            var before = 0L
            missing.forEach { pack ->
                val slice = slices(pack) ?: return@forEach
                val part = File(root, "${pack.folder}-${slice.sha256.take(12)}.part")
                download(pack, slice, part, { ensureActive() }) { _state.value = PackState.Working(missing, before + it, total) }
                before += slice.packed
                ensureActive()
                _state.value = PackState.Working(missing, before, total, unpacking = true)
                unpack(pack, slice, part)
            }
        }
        val watcher = launch {
            while (true) if (answers.receive() == Answer.LATER) {
                stopped.set(true)
                job.cancel()
                break
            }
        }
        job.join()
        watcher.cancel()
        if (stopped.get()) refuse()
    }

    private fun download(pack: EnginePack, slice: PackSlice, part: File, checkpoint: () -> Unit, onProgress: (Long) -> Unit) {
        root.mkdirs()
        // The archive, then its files: about four times its size while both are there.
        if (root.usableSpace < slice.packed + slice.size * 4) {
            throw PackError(tr("Il faut environ {0} Mo libres sur le téléphone.", (slice.packed + slice.size * 4) / 1_000_000))
        }
        if (part.length() > slice.packed) part.delete()
        var failure: IOException? = null
        for (url in pack.urls) {
            if (part.length() == slice.packed) break
            try {
                fetch(url, slice, part, checkpoint, onProgress)
            } catch (e: IOException) {
                failure = e
            }
        }
        if (part.length() != slice.packed) throw failure ?: IOException(tr("Téléchargement incomplet"))
        if (Http.sha256(part) != slice.sha256) {
            part.delete()
            throw PackError(tr("Le fichier reçu n'est pas celui attendu : il a été refusé."))
        }
    }

    private fun fetch(url: String, slice: PackSlice, part: File, checkpoint: () -> Unit, onProgress: (Long) -> Unit) {
        var done = part.length()
        source.open(url, slice.offset + done, slice.offset + slice.packed - 1).use { input ->
            FileOutputStream(part, true).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (done < slice.packed) {
                    checkpoint()
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), slice.packed - done).toInt())
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    onProgress(done)
                }
            }
        }
    }

    private fun unpack(pack: EnginePack, slice: PackSlice, part: File) {
        val zip = File(root, "${pack.folder}.zip")
        val fresh = File(root, "${pack.folder}.new")
        try {
            fresh.deleteRecursively()
            InflaterInputStream(part.inputStream().buffered(), Inflater(true), 64 * 1024).use { input ->
                zip.outputStream().use { input.copyTo(it, 64 * 1024) }
            }
            fresh.mkdirs()
            ZipUtils.unzip(zip, fresh)
            val target = folder(pack)
            target.deleteRecursively()
            target.parentFile?.mkdirs()
            if (!fresh.renameTo(target)) throw IOException(tr("Dossier du moteur impossible à créer"))
            settle(pack, slice)
            part.delete()
        } finally {
            zip.delete()
            fresh.deleteRecursively()
        }
    }

    private class PackError(message: String) : Exception(message)

    companion object {
        private const val MARKER = ".gulp"
        private val REFUSED = tr("Il manque un moteur à Gulp. Réessaie quand tu veux l'installer.")
    }
}
