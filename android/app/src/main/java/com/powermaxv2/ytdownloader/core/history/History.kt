package com.powermaxv2.ytdownloader.core.history

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.powermaxv2.ytdownloader.core.SavedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Le ventre de Gulp": remembers what the tools saved (address, name, type, size, date, tool), on this phone only.
 * The files themselves are never touched. Held by the App; the journal is read when the screen first asks for it.
 */
class History(
    private val context: Context,
    private val scope: CoroutineScope,
    private val journal: HistoryJournal = HistoryJournal(File(context.filesDir, "history/ventre.jsonl")),
) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val _entries = MutableStateFlow<List<HistoryEntry>?>(null)

    /** Most recent first; null until [open]. */
    val entries: StateFlow<List<HistoryEntry>?> = _entries.asStateFlow()

    private val _remembering = MutableStateFlow(prefs.getBoolean(KEY_ON, true))
    val remembering: StateFlow<Boolean> = _remembering.asStateFlow()

    private val _forgotten = MutableStateFlow<List<HistoryEntry>>(emptyList())

    /** What was just forgotten and can still come back ([undo]); in memory only. */
    val forgotten: StateFlow<List<HistoryEntry>> = _forgotten.asStateFlow()

    private var opened = false

    /** Reads the journal for the screen. */
    fun open() {
        scope.launch(Dispatchers.IO) { change { opened = true } }
    }

    /** One change at a time, then the screen sees the journal as it is. */
    @Synchronized
    private fun change(block: () -> Unit) {
        runCatching(block)
        if (opened) _entries.value = runCatching { journal.all() }.getOrDefault(_entries.value.orEmpty())
    }

    /** Called (off the main thread) for each file saved. Private tools are refused here, whatever the switch says. */
    fun record(saved: SavedFile, tool: String?) {
        if (!_remembering.value || !HistoryRules.remembers(tool)) return
        change {
            journal.add(HistoryEntry(0, saved.uri.toString(), saved.name, saved.mime, saved.size, System.currentTimeMillis(), tool))
        }
    }

    fun setRemembering(on: Boolean) {
        prefs.edit().putBoolean(KEY_ON, on).apply()
        _remembering.value = on
    }

    fun forget(entry: HistoryEntry) = forget { it.id == entry.id }

    /** Forgets everything ("Vider le ventre"); the files stay on the phone. */
    fun clear() = forget { true }

    private fun forget(which: (HistoryEntry) -> Boolean) {
        scope.launch(Dispatchers.IO) { change { _forgotten.value = journal.remove(which) } }
    }

    fun undo() {
        scope.launch(Dispatchers.IO) {
            change {
                val back = _forgotten.value
                _forgotten.value = emptyList()
                if (back.isNotEmpty()) journal.restore(back)
            }
        }
    }

    fun dismissUndo() {
        _forgotten.value = emptyList()
    }

    /** A file that enters the vault: its line goes for good (blocking, no undo). */
    fun forgetFile(uri: String, name: String, size: Long) = change {
        val same = { e: HistoryEntry -> HistoryRules.sameFile(e, uri, name, size) }
        _forgotten.value = _forgotten.value.filterNot(same)
        journal.remove(same)
    }

    /** Whether the file is still there (deleted, moved away or in the bin = no). */
    suspend fun exists(entry: HistoryEntry): Boolean = withContext(Dispatchers.IO) {
        val uri = Uri.parse(entry.uri)
        if (uri.scheme == "file") return@withContext uri.path?.let { File(it).exists() } == true
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val binned = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_TRASHED), null, null, null)
                    ?.use { it.moveToFirst() && it.getInt(0) == 1 } ?: false
                if (binned) return@runCatching false
            }
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private companion object {
        const val KEY_ON = "on"
    }
}

/** The entry as the other parts of Gulp know saved files. */
fun HistoryEntry.toSavedFile() = SavedFile(Uri.parse(uri), mime, name, size, "")
