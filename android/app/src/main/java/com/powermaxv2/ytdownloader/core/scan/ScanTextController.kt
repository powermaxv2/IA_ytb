package com.powermaxv2.ytdownloader.core.scan

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.BaseColumns
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** A page whose words were just found (its small picture is the Scanner's, by [pageId]). */
data class ReadPage(val index: Int, val pageId: Long, val text: PageText)

/** A reading going on: page [index] of [pageIds], [fraction] 0..1 of that page. */
data class Reading(val pageIds: List<Long>, val index: Int = 0, val fraction: Float = 0f, val last: ReadPage? = null) {
    val progress: Float get() = if (pageIds.isEmpty()) 0f else ((index + fraction) / pageIds.size).coerceIn(0f, 1f)
}

/** What was read in the scan just saved. */
data class ReadResult(
    val saved: SavedFile,
    val pages: List<ReadPage>,
    /** The words are now in the PDF itself. */
    val inPdf: Boolean,
    /** Kept in "Mes scans". */
    val kept: Boolean,
    /** Pages that could not be read. */
    val failed: Int = 0,
) {
    val words: Int = pages.sumOf { it.text.words.size }
}

/** The text screen: a scan just read (with its pictures) or one of "Mes scans". */
data class OpenText(
    val name: String,
    val pages: List<String>,
    val page: Int = 0,
    /** Where the words are, when the pictures are still here. */
    val read: List<ReadPage> = emptyList(),
    /** What was searched, to mark it. */
    val query: String = "",
    val truncated: Boolean = false,
) {
    val all: String get() = pages.filter { it.isNotBlank() }.joinToString("\n\n")
}

enum class ScannerTab(val label: String) { SCAN(tr("Scanner")), LIBRARY(tr("Mes scans")) }

data class ScanLibrary(
    val loading: Boolean = true,
    val scans: List<IndexedScan> = emptyList(),
    /** Ids of the scans whose PDF is no longer on the phone. */
    val missing: Set<String> = emptySet(),
    /** Texts that could not be read back this time (set aside). */
    val damaged: Int = 0,
    val query: String = "",
    /** Null while nothing is searched. */
    val hits: List<ScanHit>? = null,
)

data class ScanTextState(
    /** False on a 32-bit phone: nothing of this is shown. */
    val available: Boolean = false,
    /** "Lire le texte de mes scans": each new PDF is read at once. */
    val auto: Boolean = false,
    val reading: Reading? = null,
    val result: ReadResult? = null,
    val error: String? = null,
    val tab: ScannerTab = ScannerTab.SCAN,
    val library: ScanLibrary = ScanLibrary(),
    val open: OpenText? = null,
)

/**
 * Reads the words of the PDF the Scanner just saved, one page at a time, puts them in the PDF as an invisible layer and
 * keeps them to find the scan again. Nothing leaves the phone. Held by the App: a reading survives leaving the screen,
 * and stops when the user goes back to the pages or starts a new scan (its photos are gone).
 */
class ScanTextController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val scanner: ScanController,
    available: Boolean = TesseractReader.isAvailable(),
    private val openReader: () -> TextReader = { TesseractReader.open(context) },
) {
    private val prefs = context.getSharedPreferences("scanner", Context.MODE_PRIVATE)
    private val index = ScanIndex(File(context.filesDir, ScanIndex.FOLDER))
    private val indexLock = Mutex()
    private val _state = MutableStateFlow(ScanTextState(available = available, auto = available && prefs.getBoolean(KEY_AUTO, false)))
    val state: StateFlow<ScanTextState> = _state.asStateFlow()

    private var readJob: Job? = null
    private var searchJob: Job? = null

    init {
        if (available) {
            scope.launch {
                scanner.state.map { it.phase as? ScanPhase.Done }.distinctUntilChanged().collect { done ->
                    stop()
                    if (done != null && _state.value.auto) read()
                }
            }
        }
    }

    fun setAuto(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, on).apply()
        _state.update { it.copy(auto = on) }
    }

    // MARK: - Reading

    /** Stops the reading and forgets its result (the PDF and "Mes scans" stay as they are). */
    private fun stop() {
        synchronized(this) {
            readJob?.cancel()
            readJob = null
            _state.update { it.copy(reading = null, result = null, error = null, open = it.open?.takeIf { o -> o.read.isEmpty() }) }
        }
    }

    fun cancel() = stop()

    /** Reads the scan just saved. */
    fun read() {
        val scan = scanner.state.value
        val done = scan.phase as? ScanPhase.Done ?: return
        val pages = scan.pages
        synchronized(this) {
            if (!_state.value.available || readJob?.isActive == true || pages.isEmpty()) return
            _state.update { it.copy(reading = Reading(pages.map(ScanPage::id)), result = null, error = null) }
            readJob = scope.launch(Dispatchers.Default) {
                val job = coroutineContext[Job]
                try {
                    val result = readAll(done.saved, pages)
                    show(job) { it.copy(reading = null, result = result) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val message = when (e) {
                        is TextReadException -> e.message
                        is OutOfMemoryError -> tr("Pas assez de mémoire pour lire ces pages.")
                        else -> null
                    }
                    show(job) { it.copy(reading = null, error = message ?: tr("Le texte n'a pas pu être lu.")) }
                }
            }
        }
    }

    /** Changes the state only while [job] is still the reading wanted. */
    private fun show(job: Job?, change: (ScanTextState) -> ScanTextState) = synchronized(this) {
        if (job?.isActive == true && readJob === job) _state.update(change)
    }

    private suspend fun readAll(saved: SavedFile, pages: List<ScanPage>): ReadResult {
        val context = kotlin.coroutines.coroutineContext
        val job = context[Job]
        val read = ArrayList<ReadPage>()
        var failed = 0
        var error: Exception? = null
        openReader().use { reader ->
            pages.forEachIndexed { i, page ->
                context.ensureActive()
                show(job) { s -> s.copy(reading = s.reading?.copy(index = i, fraction = 0f)) }
                val text = try {
                    // The page's pixels live only for the length of this call.
                    scanner.pageToRead(page)?.let { gray ->
                        reader.read(
                            gray.evenLight(),
                            onProgress = { f -> show(job) { s -> s.copy(reading = s.reading?.copy(fraction = f)) } },
                            cancelled = { !context.isActive },
                        )
                    }
                } catch (e: TextReadException) {
                    error = e
                    null
                } catch (e: ConversionError) {
                    error = e
                    null
                }
                context.ensureActive()
                if (text == null) failed++
                val done = ReadPage(i, page.id, text ?: PageText.EMPTY)
                read += done
                show(job) { s -> s.copy(reading = s.reading?.copy(fraction = 1f, last = done)) }
            }
        }
        if (failed == pages.size) throw TextReadException(error?.message ?: tr("Ces pages n'ont pas pu être lues."))
        val texts = read.map { it.text }
        val empty = texts.all { it.words.isEmpty() }
        val inPdf = !empty && withContext(Dispatchers.IO) { addToPdf(saved.uri, texts) }
        context.ensureActive()
        val kept = !empty && withContext(Dispatchers.IO) {
            keep(IndexedScan(IndexedScan.newId(), saved.uri.toString(), saved.name, System.currentTimeMillis(), texts.map { it.text }))
        }
        return ReadResult(saved, read, inPdf, kept, failed)
    }

    private suspend fun keep(scan: IndexedScan): Boolean = try {
        indexLock.withLock { index.add(scan) }
        true
    } catch (e: IOException) {
        false
    }

    /**
     * Adds the invisible words at the end of the saved PDF: what is there is never rewritten, and the file goes back to
     * its length when the phone refuses the write. False = the PDF is as it was.
     */
    private suspend fun addToPdf(uri: Uri, texts: List<PageText>): Boolean {
        val dir = runCatching { WorkDir.create(context) }.getOrNull() ?: return false
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
            val original = File(dir, "scan.pdf")
            val resolver = context.contentResolver
            resolver.openInputStream(uri)?.use { from -> original.outputStream().use { from.copyTo(it) } } ?: return false
            val searchable = File(dir, "searchable.pdf")
            if (!PdfTextLayer.write(original, searchable, texts)) return false
            kotlin.coroutines.coroutineContext.ensureActive()
            withContext(NonCancellable) { append(resolver, uri, original.length(), searchable) }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return false
        } catch (e: OutOfMemoryError) {
            return false
        } finally {
            WorkDir.delete(context, dir)
        }
    }

    /** Writes what [full] has after its first [length] bytes at the end of [uri]. */
    private fun append(resolver: ContentResolver, uri: Uri, length: Long, full: File) {
        try {
            full.inputStream().use { from ->
                from.channel.position(length)
                resolver.openOutputStream(uri, "wa")?.use { from.copyTo(it) } ?: throw IOException(tr("Écriture refusée."))
            }
        } catch (e: Exception) {
            runCatching {
                resolver.openFileDescriptor(uri, "rw")?.use { fd -> FileOutputStream(fd.fileDescriptor).channel.truncate(length) }
            }
            throw e
        }
    }

    // MARK: - Text screen

    fun openResult() {
        val result = _state.value.result ?: return
        val first = result.pages.indexOfFirst { it.text.words.isNotEmpty() }.coerceAtLeast(0)
        _state.update { it.copy(open = OpenText(result.saved.name, result.pages.map { p -> p.text.text }, first, result.pages)) }
    }

    fun openScan(id: String, page: Int = -1) {
        val library = _state.value.library
        val scan = library.scans.firstOrNull { it.id == id } ?: return
        val first = page.takeIf { it in scan.pages.indices } ?: scan.pages.indexOfFirst { it.isNotBlank() }.coerceAtLeast(0)
        _state.update { it.copy(open = OpenText(scan.name, scan.pages, first, query = library.query, truncated = scan.truncated)) }
    }

    fun showPage(page: Int) = _state.update { s -> s.copy(open = s.open?.let { if (page in it.pages.indices) it.copy(page = page) else it }) }

    fun closeText() = _state.update { it.copy(open = null) }

    // MARK: - Mes scans

    fun showTab(tab: ScannerTab) {
        if (!_state.value.available) return
        _state.update { it.copy(tab = tab) }
        if (tab == ScannerTab.LIBRARY) refresh()
    }

    /** Reads the texts kept, then looks for the PDFs that are gone. */
    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val loaded = indexLock.withLock { index.load() }
            _state.update {
                val known = loaded.scans.mapTo(HashSet()) { s -> s.id }
                it.copy(library = it.library.copy(loading = false, scans = loaded.scans, damaged = it.library.damaged + loaded.damaged, missing = it.library.missing intersect known))
            }
            search(_state.value.library.query)
            val gone = loaded.scans.filterNot { exists(Uri.parse(it.uri)) }.mapTo(HashSet()) { it.id }
            _state.update { it.copy(library = it.library.copy(missing = gone)) }
        }
    }

    private fun exists(uri: Uri): Boolean = try {
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            // A PDF in the phone's bin is no longer listed, though it can still be opened.
            val listed = context.contentResolver.query(uri, arrayOf(BaseColumns._ID), null, null, null)?.use { it.count > 0 } ?: true
            listed && context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        } else {
            uri.path?.let { File(it).isFile } ?: false
        }
    } catch (e: Exception) {
        false
    }

    fun search(query: String) {
        _state.update { it.copy(library = it.library.copy(query = query, hits = if (query.isBlank()) null else it.library.hits)) }
        searchJob?.cancel()
        if (query.isBlank()) return
        searchJob = scope.launch(Dispatchers.Default) {
            delay(SEARCH_DELAY_MS)
            val hits = ScanSearch.search(_state.value.library.scans, query)
            ensureActive()
            _state.update { if (it.library.query == query) it.copy(library = it.library.copy(hits = hits)) else it }
        }
    }

    /** "Oublier ce texte": the PDF stays. */
    fun forget(id: String) {
        _state.update { s ->
            val l = s.library
            s.copy(library = l.copy(scans = l.scans.filter { it.id != id }, hits = l.hits?.filter { it.scan.id != id }))
        }
        scope.launch(Dispatchers.IO) { indexLock.withLock { index.forget(id) } }
    }

    fun forgetAll() {
        searchJob?.cancel()
        _state.update { it.copy(library = ScanLibrary(loading = false)) }
        scope.launch(Dispatchers.IO) {
            val clean = indexLock.withLock { index.forgetAll() }
            // Whatever could not be deleted is shown again rather than hidden.
            if (!clean) refresh()
        }
    }

    private companion object {
        const val KEY_AUTO = "readText"
        const val SEARCH_DELAY_MS = 120L
    }
}
