package com.powermaxv2.ytdownloader.core.dossier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.BlurOptions
import com.powermaxv2.ytdownloader.core.blur.BlurPlan
import com.powermaxv2.ytdownloader.core.blur.BlurRender
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.blur.ZoneShape
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.FileTooLarge
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import com.powermaxv2.ytdownloader.core.scan.ScanImages
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

sealed interface DossierPhase {
    /** The stored draft is being read. */
    data object Loading : DossierPhase

    /** A draft with pages was found: go on, or erase it. */
    data object Resume : DossierPhase

    /** The guided steps ([DossierDraft.step]; the first one while there is no draft). */
    data object Edit : DossierPhase

    /** Frame, turn and cleaning of one page. */
    data class Crop(val pageId: Long) : DossierPhase

    /** Zones to hide on one page. */
    data class Mask(val pageId: Long) : DossierPhase

    data class Working(val progress: Float, val text: String) : DossierPhase

    data class Done(val saved: SavedFile, val pages: Int, val verdict: WeightVerdict, val redrawn: Int) : DossierPhase

    data class Failed(val message: String, val debug: String? = null) : DossierPhase
}

data class DossierUiState(
    val phase: DossierPhase = DossierPhase.Loading,
    val draft: DossierDraft? = null,
    /** Small pictures of the pages as they will come out (hidden zones and watermark included), by page id. */
    val thumbs: Map<Long, Bitmap> = emptyMap(),
    /** Pages of files sent from elsewhere, waiting for a piece. */
    val inbox: List<DossierPage> = emptyList(),
    /** Files being read, by piece (0 = the inbox). */
    val importing: Map<Long, Int> = emptyMap(),
    /** The page open in an editor: the bare photo (Crop), or the page with its zones hidden (Mask). */
    val editorImage: Bitmap? = null,
    val selectedZone: Int? = null,
    /** Shape of the next zone. */
    val zoneShape: ZoneShape = ZoneShape.RECT,
    val notice: String? = null,
    /** Today, as written on the pages. */
    val date: String = Watermark.today(),
) {
    val reading: Boolean get() = importing.values.any { it > 0 }
}

/**
 * Mon dossier's state and work, held by the App. The draft and private copies of the papers live in
 * `filesDir/dossier` until [erase], so the user can close the app and come back to it.
 */
class DossierController(private val context: Context, private val scope: CoroutineScope) {
    private val store = DossierStore(File(context.filesDir, "dossier"))
    private val render = DossierRender(store::file)
    private val _state = MutableStateFlow(DossierUiState())
    val state: StateFlow<DossierUiState> = _state.asStateFlow()

    /** Reads and writes of the draft on disk, one at a time. */
    private val disk = Mutex()

    /** Big pictures, one at a time (memory). */
    private val pictures = Mutex()
    private val loaded = CompletableDeferred<Unit>()

    /** Goes up when the draft is erased: imports still running then throw their copies away. */
    private val session = AtomicInteger(0)

    /** Copies being read, not in the draft yet: never swept. */
    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val thumbQueue = LinkedHashSet<Long>()
    private var thumbJob: Job? = null
    private var saveJob: Job? = null
    private var editorJob: Job? = null
    private var stampJob: Job? = null
    private var makeJob: Job? = null
    private val makeToken = AtomicInteger(0)

    /** The page in the mask editor without anything hidden. Never published. */
    private var maskBase: Bitmap? = null
    private val history = ArrayDeque<List<BlurZone>>()

    val busy: Boolean get() = _state.value.phase is DossierPhase.Working

    init {
        scope.launch(Dispatchers.IO) {
            try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = DossierPhase.Edit, notice = tr("Le brouillon n'a pas pu être relu.")) }
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    // MARK: - Draft on disk

    private suspend fun load() = disk.withLock {
        when (val stored = store.load()) {
            StoredDraft.None -> {
                store.sweep { emptySet() }
                _state.update { it.copy(phase = DossierPhase.Edit) }
            }
            is StoredDraft.Found -> {
                val draft = stored.draft
                val notes = listOfNotNull(
                    if (stored.lostPages > 0) tr("{0} du brouillon : introuvable ou illisible.", DossierPlan.pagesText(stored.lostPages)) else null,
                    if (stored.lostMasks) tr("Des zones masquées n'ont pas été relues : vérifie l'étape Protéger.") else null,
                )
                store.sweep { draft.pages.map { it.file }.toSet() }
                _state.update {
                    it.copy(
                        phase = if (draft.pages.isEmpty()) DossierPhase.Edit else DossierPhase.Resume,
                        draft = draft,
                        notice = notes.joinToString("\n").ifEmpty { null },
                    )
                }
                refreshThumbs(draft.pages.map { it.id })
            }
            is StoredDraft.Damaged -> recover(stored.files)
        }
    }

    /** The draft is unreadable but copies are there: they go into one piece rather than being lost. */
    private fun recover(files: List<File>) {
        val pages = files.sortedBy { it.lastModified() }.flatMap {
            runCatching { probe(it, it.name.endsWith(".pdf"), it.name, camera = false) }.getOrDefault(emptyList())
        }
        if (pages.isEmpty()) {
            store.wipe()
            _state.update { it.copy(phase = DossierPhase.Edit, notice = tr("Le brouillon était abîmé : il a été effacé.")) }
            return
        }
        val empty = DossierPlan.create(DossierKind.OTHER)
        val piece = DossierPiece(empty.nextId, tr("Pages retrouvées"), watermark = true)
        val draft = DossierPlan.addPages(empty.copy(pieces = empty.pieces + piece, step = DossierStep.PIECES), piece.id, pages)
        _state.update {
            it.copy(
                phase = DossierPhase.Resume,
                draft = draft,
                notice = tr("Le brouillon était abîmé. Les pages sont là, mais les zones masquées sont à refaire."),
            )
        }
        refreshThumbs(draft.pages.map { it.id })
        saveSoon()
    }

    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(SAVE_DELAY_MS)
            withContext(NonCancellable) { save() }
        }
    }

    private suspend fun save() = disk.withLock {
        val draft = _state.value.draft ?: return@withLock
        try {
            store.save(draft)
            // Copies are deleted only once the saved draft has stopped naming them.
            store.sweep {
                val reading = inFlight.toSet()
                val now = _state.value
                reading + now.inbox.map { it.file } + now.draft?.pages.orEmpty().map { it.file } + draft.pages.map { it.file }
            }
        } catch (e: IOException) {
            _state.update { it.copy(notice = tr("Le brouillon n'a pas pu être enregistré : vérifie l'espace libre.")) }
        }
    }

    /** Changes the draft, then saves it a moment later. Nothing happens while the PDF is being made. */
    private inline fun edit(crossinline change: (DossierDraft) -> DossierDraft) {
        _state.update { s ->
            val draft = s.draft
            if (draft == null || s.phase is DossierPhase.Working) s else s.copy(draft = change(draft).copy(updatedAt = System.currentTimeMillis()))
        }
        saveSoon()
    }

    fun resume() = _state.update { if (it.phase == DossierPhase.Resume) it.copy(phase = DossierPhase.Edit) else it }

    /** Deletes the draft and every private copy (the PDF already saved in Download stay). */
    fun erase() {
        if (busy) return
        session.incrementAndGet()
        listOf(saveJob, editorJob, stampJob, thumbJob).forEach { it?.cancel() }
        maskBase = null
        history.clear()
        synchronized(thumbQueue) { thumbQueue.clear() }
        // Files just sent to the tool belong to the next draft when the old one is erased from the resume card.
        val inbox = if (_state.value.phase == DossierPhase.Resume) _state.value.inbox else emptyList()
        _state.update { DossierUiState(phase = DossierPhase.Edit, inbox = inbox, importing = it.importing) }
        scope.launch(Dispatchers.IO) {
            val clean = disk.withLock { store.wipe(keep = inbox.map { it.file }.toSet()) }
            _state.update {
                it.copy(notice = if (clean) tr("Dossier effacé de ce téléphone.") else tr("Tout n'a pas pu être supprimé : réessaie."))
            }
        }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    // MARK: - Model and pieces

    fun setKind(kind: DossierKind) {
        if (_state.value.phase != DossierPhase.Edit) return
        if (_state.value.draft == null) {
            _state.update { it.copy(draft = DossierPlan.create(kind), notice = null) }
            saveSoon()
        } else {
            edit { DossierPlan.withKind(it, kind) }
            restamp()
        }
    }

    fun goTo(step: DossierStep) {
        closeEditor()
        _state.update { s ->
            if (s.draft == null || s.phase is DossierPhase.Working) s else s.copy(phase = DossierPhase.Edit, notice = null, date = Watermark.today())
        }
        edit { it.copy(step = step) }
    }

    fun addPiece(name: String) = edit { DossierPlan.addPiece(it, name) }

    fun renamePiece(id: Long, name: String) = edit { DossierPlan.renamePiece(it, id, name) }

    fun removePiece(id: Long) {
        edit { DossierPlan.removePiece(it, id) }
        _state.update { s -> s.copy(thumbs = s.thumbs.filterKeys { s.draft?.page(it) != null }) }
    }

    fun movePiece(id: Long, delta: Int) = edit { DossierPlan.movePiece(it, id, delta) }

    // MARK: - Adding papers

    /** Files picked for piece [pieceId]. */
    fun add(pieceId: Long, uris: List<Uri>) = import(pieceId, uris)

    /** Files handed over by another app or tool: read now (their permission does not last), sorted by the user after. */
    fun offer(uris: List<Uri>) = import(INBOX, uris)

    private fun import(pieceId: Long, uris: List<Uri>) {
        if (uris.isEmpty() || busy) return
        counting(pieceId) { mine ->
            val notes = LinkedHashSet<String>()
            for (uri in uris.distinct()) {
                if (session.get() != mine) return@counting
                try {
                    val (file, pages) = copy(uri)
                    deliver(pieceId, file, pages, mine)?.let { notes += it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    notes += tr("Android a refusé l'accès à un fichier.")
                } catch (e: Exception) {
                    notes += e.message ?: tr("Un fichier n'a pas pu être lu.")
                }
            }
            if (notes.isNotEmpty()) _state.update { it.copy(notice = notes.joinToString("\n")) }
        }
    }

    /** Runs [work] off the main thread once the draft is loaded, counted as an import of [pieceId] meanwhile. */
    private fun counting(pieceId: Long, work: suspend (Int) -> Unit) {
        fun count(by: Int) = _state.update { s ->
            val n = (s.importing[pieceId] ?: 0) + by
            s.copy(importing = if (n > 0) s.importing + (pieceId to n) else s.importing - pieceId)
        }
        count(1)
        scope.launch(Dispatchers.IO) {
            try {
                loaded.await()
                work(session.get())
            } catch (e: OutOfMemoryError) {
                _state.update { it.copy(notice = tr("Pas assez de mémoire pour ce fichier.")) }
            } finally {
                count(-1)
            }
        }
    }

    private fun copy(uri: Uri): Pair<File, List<DossierPage>> {
        val info = FileIntake.describe(context, uri)
        val head = runCatching { FileIntake.readHead(context, uri) }.getOrDefault(ByteArray(0))
        val kind = FileKind.detect(info.name, info.mime, head)
        if (kind != FileKind.PDF && kind != FileKind.IMAGE) throw IOException(tr("« {0} » n'est ni une photo ni un PDF.", info.name))
        val pdf = kind == FileKind.PDF
        val file = store.newFile(pdf)
        inFlight += file.name
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException(tr("« {0} » n'a pas pu être lu.", info.name))
            input.use { from -> file.outputStream().use { to -> FileIntake.copyCapped(from, to, if (pdf) PDF_MAX_BYTES else PHOTO_MAX_BYTES) } }
            return file to probe(file, pdf, info.name, camera = false)
        } catch (e: Throwable) {
            file.delete()
            inFlight -= file.name
            throw if (e is FileTooLarge) IOException(tr("« {0} » est trop lourd ({1} au plus).", info.name, if (pdf) tr("100 Mo") else tr("40 Mo"))) else e
        }
    }

    /** The pages of a copy: every page of a PDF, or one photo (with the sheet found in it). */
    private fun probe(file: File, pdf: Boolean, name: String, camera: Boolean): List<DossierPage> {
        if (pdf) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val renderer = try {
                    PdfRenderer(fd)
                } catch (e: SecurityException) {
                    throw IOException(tr("« {0} » est protégé par un mot de passe.", name))
                } catch (e: Exception) {
                    throw IOException(tr("« {0} » est illisible ou abîmé.", name))
                }
                renderer.use { r ->
                    val count = r.pageCount
                    if (count == 0) throw IOException(tr("« {0} » n'a aucune page.", name))
                    return (0 until minOf(count, DossierPlan.MAX_PAGES)).map { i ->
                        r.openPage(i).use { p ->
                            DossierPage(0, file.name, true, i, count, p.width.coerceAtLeast(1).toFloat(), p.height.coerceAtLeast(1).toFloat())
                        }
                    }
                }
            }
        }
        val photo = try {
            Images.decode(file, WORK_SIDE)
        } catch (e: ConversionError) {
            throw IOException(tr("« {0} » est une photo illisible.", name))
        }
        try {
            val found = runCatching { ScanImages.detect(photo) }.getOrNull()
            return listOf(
                DossierPage(
                    0, file.name, false, width = photo.width.toFloat(), height = photo.height.toFloat(),
                    // A photo just taken is framed at once; a picked picture is left whole, "Cadre auto" is one tap away.
                    quad = found?.takeIf { camera } ?: Quad.FULL,
                    detected = found,
                    filter = if (camera) ScanFilter.DEFAULT else ScanFilter.ORIGINAL,
                ),
            )
        } finally {
            photo.recycle()
        }
    }

    /** Puts [pages] of [file] in their piece, or in the inbox. Gives back what the user must know, if anything. */
    private fun deliver(pieceId: Long, file: File, pages: List<DossierPage>, mine: Int): String? {
        var before = 0
        var after = 0
        _state.update { s ->
            val draft = s.draft
            before = draft?.pages?.size ?: 0
            when {
                session.get() != mine -> s.also { after = before }
                pieceId == INBOX -> s.copy(inbox = s.inbox + pages).also { after = before + pages.size }
                draft == null || draft.pieces.none { it.id == pieceId } -> s.also { after = before }
                else -> DossierPlan.addPages(draft, pieceId, pages).copy(updatedAt = System.currentTimeMillis()).let {
                    after = it.pages.size
                    s.copy(draft = it)
                }
            }
        }
        inFlight -= file.name
        if (after == before) file.delete()
        saveSoon()
        refreshMissing()
        return if (after - before < pages.size && session.get() == mine) tr("{0} pages au plus : la suite n'est pas prise.", DossierPlan.MAX_PAGES) else null
    }

    /** The waiting files go to [pieceId]; null = a new piece. */
    fun fileInbox(pieceId: Long?) {
        _state.update { s ->
            val draft = s.draft ?: return@update s
            val room = if (pieceId == null) DossierPlan.addPiece(draft, tr("Autre pièce")) else draft
            val target = pieceId ?: room.pieces.last().id
            s.copy(draft = DossierPlan.addPages(room, target, s.inbox), inbox = emptyList())
        }
        goTo(DossierStep.PIECES)
        refreshMissing()
    }

    fun dropInbox() {
        _state.update { it.copy(inbox = emptyList()) }
        // With a draft, saving sweeps the copies; without one there is nothing else to keep.
        if (_state.value.draft != null) saveSoon() else scope.launch(Dispatchers.IO) { disk.withLock { store.sweep { inFlight.toSet() } } }
    }

    /** An empty file for the camera app, in the only folder it is given access to. */
    fun newShot(): File = store.newShot()

    /** The camera is back with [name] for [pieceId] (maybe after Android restarted the app meanwhile). */
    fun onShot(pieceId: Long, name: String, ok: Boolean) {
        val shot = store.shot(name) ?: return
        counting(pieceId) { mine ->
            if (!ok || !shot.isFile || shot.length() == 0L) {
                shot.delete()
                return@counting
            }
            val file = store.newFile(pdf = false)
            inFlight += file.name
            try {
                if (!shot.renameTo(file)) throw IOException(tr("La photo n'a pas pu être gardée."))
                val pages = probe(file, false, tr("Photo"), camera = true)
                resume()
                val pieces = _state.value.draft?.pieces.orEmpty()
                val target = pieces.firstOrNull { it.id == pieceId } ?: pieces.firstOrNull() ?: throw IOException(tr("Choisis d'abord un modèle."))
                val note = deliver(target.id, file, pages, mine)
                if (note != null) _state.update { it.copy(notice = note) }
                _state.value.draft?.pages?.firstOrNull { it.file == file.name }?.let { openCrop(it.id) }
            } catch (e: IOException) {
                file.delete()
                inFlight -= file.name
                _state.update { it.copy(notice = e.message) }
            }
        }
    }

    // MARK: - One page

    fun removePage(id: Long) {
        closeEditor()
        edit { DossierPlan.removePage(it, id) }
        _state.update { it.copy(thumbs = it.thumbs - id) }
    }

    fun movePage(id: Long, delta: Int) = edit { DossierPlan.movePage(it, id, delta) }

    private fun change(id: Long, change: (DossierPage) -> DossierPage) {
        edit { DossierPlan.editPage(it, id, change) }
        refreshThumbs(listOf(id))
    }

    fun openCrop(id: Long) {
        val page = _state.value.draft?.page(id) ?: return
        if (busy) return
        _state.update { it.copy(phase = DossierPhase.Crop(id), editorImage = null, notice = null) }
        editorJob?.cancel()
        editorJob = scope.launch(Dispatchers.Default) {
            val image = picture {
                // The bare photo for the frame editor (it turns it itself); a PDF page as it is.
                if (page.pdf) render.plain(page.copy(rotation = 0), EDITOR_SIDE) else Images.decode(store.file(page.file), EDITOR_SIDE)
            }
            coroutineContext.ensureActive()
            _state.update { s -> if ((s.phase as? DossierPhase.Crop)?.pageId == id) s.copy(editorImage = image) else s }
        }
    }

    /** Moving the frame would move the page under its hidden zones: refused while there are some. */
    fun setQuad(id: Long, quad: Quad) = change(id) { if (quad.isValid && it.zones.isEmpty()) it.copy(quad = quad) else it }

    fun autoQuad(id: Long) = change(id) { if (it.zones.isEmpty()) it.copy(quad = it.detected ?: Quad.FULL) else it }

    fun fullQuad(id: Long) = change(id) { if (it.zones.isEmpty()) it.copy(quad = Quad.FULL) else it }

    fun rotate(id: Long) = change(id, DossierPlan::rotate)

    fun setFilter(id: Long, filter: ScanFilter) = change(id) { it.copy(filter = filter) }

    fun clearZones(id: Long) = change(id) { it.copy(zones = emptyList()) }

    fun closeEditor() {
        refreshMasked()
        editorJob?.cancel()
        maskBase = null
        history.clear()
        _state.update { s ->
            if (s.phase is DossierPhase.Crop || s.phase is DossierPhase.Mask) s.copy(phase = DossierPhase.Edit, editorImage = null, selectedZone = null) else s
        }
    }

    // MARK: - Hiding

    fun openMask(id: Long) {
        val page = _state.value.draft?.page(id) ?: return
        if (busy) return
        refreshMasked()
        maskBase = null
        history.clear()
        _state.update { it.copy(phase = DossierPhase.Mask(id), editorImage = null, selectedZone = null, notice = null) }
        editorJob?.cancel()
        editorJob = scope.launch(Dispatchers.Default) {
            val base = picture { render.plain(page, EDITOR_SIDE) } ?: return@launch _state.update { it.copy(notice = tr("Cette page n'a pas pu être dessinée.")) }
            coroutineContext.ensureActive()
            maskBase = base
            redraw(id, base)
        }
    }

    private suspend fun redraw(id: Long, base: Bitmap) {
        val page = _state.value.draft?.page(id) ?: return
        val shown = picture { BlurRender.render(base, page.zones, BlurOptions(effect = page.effect)) } ?: return
        coroutineContext.ensureActive()
        _state.update { s ->
            if ((s.phase as? DossierPhase.Mask)?.pageId == id && s.draft?.page(id) == page) s.copy(editorImage = shown) else s
        }
    }

    private fun maskPage(): DossierPage? = (_state.value.phase as? DossierPhase.Mask)?.let { _state.value.draft?.page(it.pageId) }

    /** The small picture of the page leaving the mask editor (redrawing it at every move would slow the finger down). */
    private fun refreshMasked() {
        maskPage()?.let { refreshThumbs(listOf(it.id)) }
    }

    private fun setZones(zones: List<BlurZone>, selected: Int?) {
        val page = maskPage() ?: return
        edit { d -> DossierPlan.editPage(d, page.id) { it.copy(zones = zones) } }
        _state.update { it.copy(selectedZone = selected) }
        redrawSoon(page.id)
    }

    private fun redrawSoon(id: Long) {
        val base = maskBase ?: return
        editorJob?.cancel()
        editorJob = scope.launch(Dispatchers.Default) {
            delay(PREVIEW_DELAY_MS)
            redraw(id, base)
        }
    }

    fun drawZone(x0: Float, y0: Float, x1: Float, y1: Float) {
        val page = maskPage() ?: return
        if (page.zones.size >= BlurPlan.MAX_ZONES || maskBase == null) return
        beginEdit()
        val id = (page.zones.maxOfOrNull { it.id } ?: 0) + 1
        setZones(page.zones + BlurPlan.fromDrag(id, x0, y0, x1, y1, _state.value.zoneShape), id)
    }

    fun selectZone(id: Int?) = _state.update { it.copy(selectedZone = id) }

    fun beginEdit() {
        val page = maskPage() ?: return
        history.addLast(page.zones)
        if (history.size > MAX_UNDO) history.removeFirst()
    }

    fun moveZone(id: Int, dx: Float, dy: Float) = onZone(id) { BlurPlan.move(it, dx, dy) }

    fun resizeZone(id: Int, dw: Float, dh: Float) = onZone(id) { BlurPlan.resize(it, dw, dh) }

    private inline fun onZone(id: Int, crossinline change: (BlurZone) -> BlurZone) {
        val page = maskPage() ?: return
        setZones(page.zones.map { if (it.id == id) change(it) else it }, id)
    }

    fun deleteZone(id: Int) {
        val page = maskPage() ?: return
        beginEdit()
        setZones(page.zones.filterNot { it.id == id }, null)
    }

    fun undoZone() {
        setZones(history.removeLastOrNull() ?: return, null)
    }

    fun setEffect(effect: BlurEffect) {
        val page = maskPage() ?: return
        edit { d -> DossierPlan.editPage(d, page.id) { it.copy(effect = effect) } }
        redrawSoon(page.id)
    }

    fun setShape(shape: ZoneShape) {
        _state.update { it.copy(zoneShape = shape) }
        val page = maskPage() ?: return
        val selected = _state.value.selectedZone ?: return
        beginEdit()
        setZones(page.zones.map { if (it.id == selected) it.copy(shape = shape) else it }, selected)
    }

    // MARK: - Watermark

    fun setWatermark(pieceId: Long, on: Boolean) {
        edit { d -> DossierPlan.editPiece(d, pieceId) { it.copy(watermark = on) } }
        refreshThumbs(_state.value.draft?.pieces?.firstOrNull { it.id == pieceId }?.pages.orEmpty().map { it.id })
    }

    fun setStampText(text: String) {
        edit { it.copy(stampText = text.take(Watermark.MAX_TEXT)) }
        restamp()
    }

    fun setStampDate(on: Boolean) {
        edit { it.copy(stampDate = on) }
        restamp()
    }

    /** Redraws the stamped pages shortly after the last letter typed. */
    private fun restamp() {
        stampJob?.cancel()
        stampJob = scope.launch {
            delay(STAMP_DELAY_MS)
            refreshThumbs(_state.value.draft?.pieces.orEmpty().filter { it.watermark }.flatMap { it.pages }.map { it.id })
        }
    }

    // MARK: - Small pictures

    private fun refreshMissing() {
        val s = _state.value
        refreshThumbs(s.draft?.pages.orEmpty().map { it.id }.filter { it !in s.thumbs })
    }

    private fun refreshThumbs(ids: List<Long>) {
        if (ids.isEmpty()) return
        synchronized(thumbQueue) {
            thumbQueue += ids
            if (thumbJob?.isActive == true) return
            thumbJob = scope.launch(Dispatchers.Default) { while (true) drawThumb(nextThumb() ?: break) }
        }
    }

    /** The next page to draw; ends the worker under the lock, so a page asked for just then starts a new one. */
    private fun nextThumb(): Long? = synchronized(thumbQueue) {
        val id = thumbQueue.firstOrNull()
        if (id == null) thumbJob = null else thumbQueue.remove(id)
        id
    }

    private suspend fun drawThumb(id: Long) {
        val s = _state.value
        val draft = s.draft ?: return
        val page = draft.page(id) ?: return
        val label = DossierPlan.stampLabel(draft, s.date).takeIf { draft.pieceOf(id)?.watermark == true }
        val full = picture { render.finished(page, label, THUMB_SIDE) } ?: return
        // No transparency on paper: half the memory.
        val small = full.copy(Bitmap.Config.RGB_565, false)?.also { full.recycle() } ?: full
        coroutineContext.ensureActive()
        _state.update { if (it.draft?.page(id) == null) it else it.copy(thumbs = it.thumbs + (id to small)) }
    }

    /** [draw] alone with the memory; null when the page cannot be drawn. */
    private suspend fun picture(draw: () -> Bitmap): Bitmap? = pictures.withLock {
        try {
            draw()
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    // MARK: - Making

    fun setCover(on: Boolean) = edit { it.copy(cover = on) }

    fun setLimit(limit: WeightLimit) = edit { it.copy(limit = limit) }

    fun setName(name: String) = edit { it.copy(name = name.take(100)) }

    fun make() {
        val s = _state.value
        val draft = s.draft ?: return
        if (busy || s.reading || draft.pages.isEmpty()) return
        val token = makeToken.incrementAndGet()
        val date = Watermark.today()
        _state.update { it.copy(phase = DossierPhase.Working(0f, tr("Préparation")), date = date, notice = null) }
        makeJob = scope.launch(Dispatchers.IO) {
            var dir: File? = null
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
                val work = WorkDir.create(context).also { dir = it }
                val made = DossierMaker(store::file).make(draft, work, DossierPlan.fileName(draft, date), date) { progress, text ->
                    show(token) { if (it is DossierPhase.Working) DossierPhase.Working(progress, text) else it }
                }
                coroutineContext.ensureActive()
                show(token) { DossierPhase.Working(1f, tr("Enregistrement")) }
                val saved = MediaExporter.export(context, made.file, ToolRegistry.DOSSIER)
                show(token) { DossierPhase.Done(saved, made.pages, made.verdict, made.redrawn) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConversionError) {
                fail(token, e.message ?: GENERIC, e.debug)
            } catch (e: SecurityException) {
                fail(token, tr("Android a refusé l'enregistrement : autorise le stockage et réessaie."), e.toString())
            } catch (e: IOException) {
                fail(token, tr("Lecture ou écriture impossible : vérifie l'espace libre et réessaie."), e.toString())
            } catch (e: OutOfMemoryError) {
                fail(token, tr("Pas assez de mémoire : ferme d'autres apps ou choisis une limite de poids."), e.toString())
            } catch (e: Throwable) {
                fail(token, GENERIC, e.toString())
            } finally {
                dir?.let { withContext(NonCancellable) { WorkDir.delete(context, it) } }
            }
        }
    }

    private inline fun show(token: Int, crossinline phase: (DossierPhase) -> DossierPhase) {
        _state.update { if (makeToken.get() == token) it.copy(phase = phase(it.phase)) else it }
    }

    private fun fail(token: Int, message: String, debug: String?) = show(token) { DossierPhase.Failed(message, debug) }

    fun cancel() {
        makeToken.incrementAndGet()
        makeJob?.cancel()
        _state.update { if (it.phase is DossierPhase.Working) it.copy(phase = DossierPhase.Edit) else it }
    }

    /** From the result or an error back to the last step. */
    fun back() = goTo(DossierStep.MAKE)

    private companion object {
        const val INBOX = 0L
        const val PHOTO_MAX_BYTES = 40L * 1024 * 1024
        const val PDF_MAX_BYTES = 100L * 1024 * 1024
        const val WORK_SIDE = 1200
        const val EDITOR_SIDE = 1500
        const val THUMB_SIDE = 380
        const val MAX_UNDO = 30
        const val SAVE_DELAY_MS = 400L
        const val STAMP_DELAY_MS = 450L
        const val PREVIEW_DELAY_MS = 60L
        val GENERIC = tr("Le PDF n'a pas pu être créé.")
    }
}
