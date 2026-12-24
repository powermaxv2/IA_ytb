package com.powermaxv2.ytdownloader.core.warranty

import android.content.Context
import android.net.Uri
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.preview.PdfPages
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

sealed interface WarrantyScreen {
    data object List : WarrantyScreen

    /** One card; [justSaved] prints its ticket with more ceremony. */
    data class Card(val id: String, val justSaved: Boolean = false) : WarrantyScreen
    data object Edit : WarrantyScreen
}

sealed interface WarrantyExportState {
    data object None : WarrantyExportState
    data object Working : WarrantyExportState
    data class Done(val saved: SavedFile) : WarrantyExportState
    data class Failed(val message: String) : WarrantyExportState
}

data class WarrantyUiState(
    val loaded: Boolean = false,
    val items: List<Warranty> = emptyList(),
    val screen: WarrantyScreen = WarrantyScreen.List,
    val query: String = "",
    /** The archived cards are listed instead of the current ones. */
    val showArchive: Boolean = false,
    val draft: WarrantyDraft? = null,
    /** Pictures being read. */
    val importing: Int = 0,
    /** Just deleted, can still come back. */
    val undo: Warranty? = null,
    val export: WarrantyExportState = WarrantyExportState.None,
    /** The file of the cards was damaged and set aside. */
    val damaged: Boolean = false,
) {
    fun item(id: String): Warranty? = items.firstOrNull { it.id == id }
}

/**
 * State and storage of Tickets et garanties, held by the App: the card being written survives leaving the screen, and
 * even the phone killing Gulp while its camera app is open ([WarrantyStore.saveDraft]).
 */
class WarrantyController(private val context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, WarrantyStore.FOLDER)
    private val store = WarrantyStore(dir)

    /** Where the camera app writes (the only folder of the cards its FileProvider URI can reach). */
    private val shotsDir = File(dir, "shots")
    private val _state = MutableStateFlow(WarrantyUiState())
    val state: StateFlow<WarrantyUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Short failures to show as a toast. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Cards on disk and reminders: one change at a time. */
    private val lock = Mutex()

    /** Pictures, one at a time (memory). */
    private val importLock = Mutex()
    private var undoJob: Job? = null
    private var exportJob: Job? = null

    init {
        scope.launch(Dispatchers.IO) {
            lock.withLock { ensureLoaded() }
            adoptShots()
            _state.map { it.draft }.distinctUntilChanged().collectLatest {
                delay(DRAFT_DELAY_MS)
                writeDraft()
            }
        }
    }

    fun photo(name: String): File = store.photo(name)

    /** Under [lock]. */
    private fun ensureLoaded() {
        if (_state.value.loaded) return
        val read = store.load()
        val draft = store.loadDraft()?.let { d ->
            // A picture lost with the crash is not worth a broken frame.
            d.copy(photos = d.photos.filter { store.photo(it).isFile }, id = d.id?.takeIf { id -> read.items.any { it.id == id } })
        }
        store.sweepPhotos((read.items.flatMap { it.photos } + draft?.photos.orEmpty()).toSet())
        _state.update { s ->
            // A reminder may have asked for a card before the list was read.
            val asked = s.screen as? WarrantyScreen.Card
            val screen = if (asked != null && read.items.none { it.id == asked.id }) WarrantyScreen.List else s.screen
            s.copy(loaded = true, items = read.items, damaged = read.damaged, draft = s.draft ?: draft, screen = screen)
        }
        if (read.damaged) runCatching { store.save(read.items) }
    }

    /** Saves the changed list, then shows it; false (and a message) when the phone refuses the write. */
    private fun change(block: (List<Warranty>) -> List<Warranty>): Boolean {
        ensureLoaded()
        val items = block(_state.value.items)
        return try {
            store.save(items)
            _state.update { it.copy(items = items) }
            true
        } catch (e: IOException) {
            _messages.tryEmit(tr("Impossible d'enregistrer : vérifie la place libre du téléphone."))
            false
        }
    }

    private suspend fun writeDraft() = lock.withLock {
        try {
            store.saveDraft(_state.value.draft)
        } catch (e: IOException) {
            // Only a safety net: the draft itself stays on screen.
        }
    }

    private fun io(block: suspend () -> Unit) = scope.launch(Dispatchers.IO) { block() }

    /** Shows what is due and sets the next alarm (launch, reboot, clock change, notifications just allowed). */
    suspend fun refreshReminders() = withContext(Dispatchers.IO) {
        lock.withLock {
            ensureLoaded()
            WarrantyReminders.sync(context, _state.value.items)
        }
    }

    // MARK: - Navigation

    fun open(id: String) = _state.update {
        // An unknown id (a card deleted since the notification) leads to the list.
        val screen = if (it.loaded && it.item(id) == null) WarrantyScreen.List else WarrantyScreen.Card(id)
        it.copy(screen = screen, export = WarrantyExportState.None)
    }

    fun openList() {
        cancelExport()
        _state.update { it.copy(screen = WarrantyScreen.List, export = WarrantyExportState.None) }
    }

    fun setQuery(query: String) = _state.update { it.copy(query = query) }

    fun setArchive(shown: Boolean) = _state.update { it.copy(showArchive = shown) }

    fun closeDamaged() = _state.update { it.copy(damaged = false) }

    // MARK: - Writing a card

    /** Opens the editor on a new card, or on the one already being written. */
    fun startNew(today: LocalDate = LocalDate.now()) = _state.update {
        it.copy(screen = WarrantyScreen.Edit, export = WarrantyExportState.None, draft = it.draft ?: WarrantyDraft(purchase = today))
    }

    /** Opens the editor on card [id]; another unfinished card comes first. */
    fun edit(id: String) {
        val unfinished = _state.value.draft
        if (unfinished != null && unfinished.id != id) _messages.tryEmit(tr("Termine ou abandonne d'abord cette fiche."))
        _state.update { s ->
            val draft = s.draft ?: s.item(id)?.let(WarrantyDraft::of) ?: return@update s
            s.copy(screen = WarrantyScreen.Edit, draft = draft, export = WarrantyExportState.None)
        }
    }

    fun setDraft(change: (WarrantyDraft) -> WarrantyDraft) = _state.update { s -> s.copy(draft = s.draft?.let(change)) }

    /** Back out of the editor: a card with nothing new is forgotten, else it waits in the list. */
    fun leaveEditor() {
        val s = _state.value
        val draft = s.draft
        val original = draft?.id?.let(s::item)
        val untouched = draft == null || if (original != null) {
            draft == WarrantyDraft.of(original)
        } else {
            draft.name.isBlank() && draft.store.isBlank() && draft.price.isBlank() && draft.note.isBlank() && draft.photos.isEmpty() && s.importing == 0
        }
        if (untouched) dropDraft() else _state.update { it.copy(screen = WarrantyScreen.List) }
    }

    /** Forgets the card being written, with the pictures added to it. */
    fun dropDraft() {
        val before = _state.value
        val draft = before.draft
        val back = draft?.id?.let { WarrantyScreen.Card(it) } ?: WarrantyScreen.List
        _state.update { it.copy(draft = null, screen = back) }
        io {
            lock.withLock {
                draft?.photos?.forEach(::deleteIfUnused)
                runCatching { store.saveDraft(null) }
            }
        }
    }

    /** Under [lock]. */
    private fun deleteIfUnused(name: String) {
        val s = _state.value
        val used = s.items.any { name in it.photos } || s.undo?.photos.orEmpty().contains(name) || s.draft?.photos.orEmpty().contains(name)
        if (!used) store.photo(name).delete()
    }

    fun save(onSaved: (Warranty) -> Unit = {}) {
        val asked = _state.value.draft ?: return
        if (asked.problem != null || _state.value.importing > 0) return
        io {
            val saved = lock.withLock {
                // A second touch on the button finds the draft gone.
                val draft = _state.value.draft ?: return@io
                val old = draft.id?.let(_state.value::item)
                val card = draft.toWarranty(UUID.randomUUID().toString()) ?: return@io
                val kept = card.copy(archived = old?.archived == true && old.end == card.end)
                if (!change { list -> list.filterNot { it.id == kept.id } + kept }) return@io
                _state.update { it.copy(draft = null, screen = WarrantyScreen.Card(kept.id, justSaved = true), showArchive = kept.archived) }
                runCatching { store.saveDraft(null) }
                old?.photos?.forEach(::deleteIfUnused)
                WarrantyReminders.skipPast(context, kept)
                WarrantyReminders.sync(context, _state.value.items)
                kept
            }
            withContext(Dispatchers.Main) { onSaved(saved) }
        }
    }

    // MARK: - Pictures

    /** An empty file for the camera app. The draft is written first: the phone may kill Gulp while the camera is open. */
    fun newShotFile(): File {
        io { writeDraft() }
        if (!shotsDir.isDirectory && !shotsDir.mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        return File(shotsDir, "${UUID.randomUUID()}.jpg")
    }

    /** Takes the photos the camera left (also those of a Gulp killed meanwhile) into the card being written. */
    fun adoptShots() = io {
        lock.withLock { ensureLoaded() }
        importLock.withLock {
            shotsDir.listFiles().orEmpty().sortedBy { it.lastModified() }.forEach { shot ->
                if (shot.length() > 0 && _state.value.draft != null) importing { addPicture(shot) }
                shot.delete()
            }
        }
    }

    /** Pictures and PDFs chosen on the phone or sent by another tool. Starts a card when none is being written. */
    fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        io {
            // An unfinished card kept on disk must be back first: the pictures go to it.
            lock.withLock { ensureLoaded() }
            startNew()
            importLock.withLock { uris.forEach { importing { addFile(it) } } }
        }
    }

    fun removePhoto(name: String) {
        setDraft { it.copy(photos = it.photos - name) }
        io { lock.withLock { deleteIfUnused(name) } }
    }

    private inline fun importing(block: () -> Unit) {
        _state.update { it.copy(importing = it.importing + 1) }
        try {
            block()
        } catch (e: ConversionError) {
            _messages.tryEmit(e.message ?: UNREADABLE)
        } catch (e: IOException) {
            _messages.tryEmit(e.message?.takeIf { it.endsWith('.') } ?: UNREADABLE)
        } catch (e: SecurityException) {
            _messages.tryEmit(tr("Android a refusé l'accès à ce fichier."))
        } catch (e: OutOfMemoryError) {
            _messages.tryEmit(tr("Pas assez de mémoire pour cette image."))
        } finally {
            _state.update { it.copy(importing = it.importing - 1) }
        }
    }

    private fun room(): Int = MAX_PHOTOS - (_state.value.draft?.photos?.size ?: MAX_PHOTOS)

    private fun addFile(uri: Uri) {
        if (isPdf(uri)) {
            PdfPages.open(context, uri).use { pdf ->
                val count = minOf(pdf.pageCount, room())
                for (i in 0 until count) {
                    val aspect = pdf.aspect(i)
                    val width = if (aspect < 1f) (MAX_SIDE * aspect).roundToInt() else MAX_SIDE
                    pdf.render(i, width)?.let(::keep)
                }
                if (count < pdf.pageCount) _messages.tryEmit(FULL)
            }
            return
        }
        val work = WorkDir.create(context)
        try {
            addPicture(FileIntake.copyToWork(context, uri, MAX_BYTES, work))
        } finally {
            WorkDir.delete(context, work)
        }
    }

    private fun isPdf(uri: Uri): Boolean = String(FileIntake.readHead(context, uri, 1024), Charsets.ISO_8859_1).contains("%PDF-")

    private fun addPicture(file: File) {
        if (room() <= 0) {
            _messages.tryEmit(FULL)
            return
        }
        keep(Images.decode(file, MAX_SIDE))
    }

    /** Writes the pixels as a new JPEG: turned upright, and without the camera's EXIF (place, date, device). */
    private fun keep(bitmap: android.graphics.Bitmap) {
        val photos = store.photosDir
        if (!photos.isDirectory && !photos.mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        val name = "${UUID.randomUUID()}.jpg"
        val tmp = File(photos, "$name.tmp")
        try {
            Images.encode(bitmap, Target.JPG, 85, tmp)
            if (!tmp.renameTo(store.photo(name))) throw IOException(tr("Impossible de garder cette photo."))
        } finally {
            tmp.delete()
            bitmap.recycle()
        }
        setDraft { it.copy(photos = it.photos + name) }
        // The card was dropped while its picture was being read.
        if (_state.value.draft?.photos.orEmpty().none { it == name }) store.photo(name).delete()
    }

    // MARK: - Archive, delete

    fun setArchived(id: String, archived: Boolean) = archive(setOf(id), archived)

    fun archiveOver(today: LocalDate) =
        archive(_state.value.items.filter { !it.archived && WarrantyDates.isOver(it.end, today) }.map { it.id }.toSet(), true)

    private fun archive(ids: Set<String>, archived: Boolean) = io {
        lock.withLock {
            if (!change { list -> list.map { if (it.id in ids) it.copy(archived = archived) else it } }) return@io
            if (archived) ids.forEach { WarrantyReminders.cancel(context, it) }
            if (_state.value.items.none { it.archived }) setArchive(false)
            WarrantyReminders.sync(context, _state.value.items)
        }
    }

    fun delete(id: String) = io {
        lock.withLock {
            val gone = _state.value.item(id) ?: return@io
            if (!change { list -> list.filterNot { it.id == id } }) return@io
            forget()
            _state.update { s ->
                s.copy(
                    undo = gone,
                    screen = WarrantyScreen.List,
                    draft = s.draft?.takeIf { it.id != id },
                    showArchive = s.showArchive && s.items.any { it.archived },
                )
            }
            WarrantyReminders.cancel(context, id)
            WarrantyReminders.sync(context, _state.value.items)
        }
        undoJob = io {
            delay(UNDO_MS)
            lock.withLock { if (_state.value.undo?.id == id) forget() }
        }
    }

    /** Under [lock]: the last deleted card is really gone, with its pictures. */
    private fun forget() {
        undoJob?.cancel()
        val gone = _state.value.undo ?: return
        _state.update { it.copy(undo = null) }
        gone.photos.forEach(::deleteIfUnused)
    }

    fun undoDelete() = io {
        lock.withLock {
            val back = _state.value.undo ?: return@io
            if (!change { it + back }) return@io
            undoJob?.cancel()
            _state.update { it.copy(undo = null) }
            WarrantyReminders.skipPast(context, back)
            WarrantyReminders.sync(context, _state.value.items)
        }
    }

    // MARK: - Export

    fun exportCard(id: String, asPdf: Boolean) = export { work, checkpoint ->
        val w = _state.value.item(id) ?: throw IOException(tr("Cette fiche n'existe plus."))
        val photos = w.photos.map(store::photo).filter { it.isFile }
        if (asPdf) WarrantyExport.pdf(w, photos, work, checkpoint) else WarrantyExport.picture(w, photos.firstOrNull(), work)
    }

    fun exportAll(today: LocalDate = LocalDate.now()) = export { work, checkpoint ->
        File(work, tr("Garanties {0}.zip", today)).also { zip ->
            WarrantyExport.zip(Warranties.sorted(_state.value.items, today), store::photo, zip, checkpoint)
        }
    }

    private fun export(make: (File, () -> Unit) -> File) {
        if (exportJob?.isActive == true) return
        _state.update { it.copy(export = WarrantyExportState.Working) }
        exportJob = io {
            var work: File? = null
            val job = kotlin.coroutines.coroutineContext
            val result = try {
                work = WorkDir.create(context)
                val file = make(work) { job.ensureActive() }
                WarrantyExportState.Done(MediaExporter.export(context, file, ToolRegistry.WARRANTIES))
            } catch (e: CancellationException) {
                WarrantyExportState.None
            } catch (e: Exception) {
                WarrantyExportState.Failed(e.message ?: tr("L'export a échoué."))
            } catch (e: OutOfMemoryError) {
                WarrantyExportState.Failed(tr("Pas assez de mémoire pour cet export."))
            } finally {
                work?.let { WorkDir.delete(context, it) }
            }
            job.ensureActive()
            _state.update { it.copy(export = result) }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        _state.update { it.copy(export = WarrantyExportState.None) }
    }

    companion object {
        const val MAX_PHOTOS = 6
        const val MAX_SIDE = 2000
        const val UNDO_MS = 7_000L
        private const val DRAFT_DELAY_MS = 400L
        private const val MAX_BYTES = 40L * 1024 * 1024
        private val FULL = tr("{0} photos au plus par fiche : le reste n'a pas été ajouté.", MAX_PHOTOS)
        private val UNREADABLE = tr("Ce fichier n'a pas pu être lu.")

        /** Whether there is a card on this phone (checked at launch without opening anything). */
        fun hasData(context: Context): Boolean = WarrantyStore(File(context.filesDir, WarrantyStore.FOLDER)).hasData
    }
}
