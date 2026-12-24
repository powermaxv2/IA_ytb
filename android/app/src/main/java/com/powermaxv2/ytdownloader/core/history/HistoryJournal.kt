package com.powermaxv2.ytdownloader.core.history

import com.powermaxv2.ytdownloader.core.i18n.tr
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The history on disk: one JSON object per line, the newest last, [cap] lines kept. A new file adds one line; a
 * removal (or too many lines) rewrites the file through a temporary one. A damaged line is skipped, never fatal.
 * Every method is safe from any thread, and blocks on the disk.
 */
class HistoryJournal(private val file: File, private val cap: Int = CAP) {
    /** Oldest first; null until read. */
    private var loaded: ArrayList<HistoryEntry>? = null
    private var linesOnDisk = 0

    /** The last line was cut short (the app was killed while writing): the next one must start on its own. */
    private var tornTail = false

    @Synchronized
    fun all(): List<HistoryEntry> = entries().asReversed().toList()

    /** Adds [entry] under a new unique id, and returns it. */
    @Synchronized
    fun add(entry: HistoryEntry): HistoryEntry {
        val list = entries()
        val added = entry.copy(id = maxOf(entry.date, (list.maxOfOrNull { it.id } ?: 0L) + 1))
        list += added
        while (list.size > cap) list.removeAt(0)
        file.parentFile?.mkdirs()
        // The file may hold a few lines too many: it is only rewritten once in a while.
        if (linesOnDisk + 1 > cap + cap / 10) {
            rewrite()
        } else {
            FileOutputStream(file, true).use { it.write(((if (tornTail) "\n" else "") + encode(added) + "\n").toByteArray()) }
            tornTail = false
            linesOnDisk++
        }
        return added
    }

    /** Forgets the entries [which] picks, and returns them. */
    @Synchronized
    fun remove(which: (HistoryEntry) -> Boolean): List<HistoryEntry> {
        val list = entries()
        val gone = list.filter(which)
        if (gone.isNotEmpty()) {
            list.removeAll(gone.toSet())
            rewrite()
        }
        return gone
    }

    /** Puts back entries just removed, at their place. */
    @Synchronized
    fun restore(back: List<HistoryEntry>) {
        val list = entries()
        val known = list.mapTo(HashSet()) { it.id }
        val merged = (list + back.filter { it.id !in known }).sortedBy { it.id }.takeLast(cap)
        list.clear()
        list += merged
        rewrite()
    }

    private fun entries(): ArrayList<HistoryEntry> = loaded ?: read().also { loaded = it }

    private fun read(): ArrayList<HistoryEntry> {
        val list = ArrayList<HistoryEntry>()
        if (!file.exists()) return list
        file.forEachLine { line ->
            linesOnDisk++
            decode(line)?.let { list += it }
        }
        tornTail = file.length() > 0 && RandomAccessFile(file, "r").use { it.seek(file.length() - 1); it.read() != '\n'.code }
        // Two lines with the same id (a restored backup, a clock set back) would break the list on screen.
        val unique = list.distinctBy { it.id }
        return ArrayList(unique.takeLast(cap))
    }

    private fun rewrite() {
        val list = loaded ?: return
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(list.joinToString("") { encode(it) + "\n" }.toByteArray())
                out.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException(tr("Impossible d'écrire l'historique."))
        } finally {
            temp.delete()
        }
        linesOnDisk = list.size
        tornTail = false
    }

    companion object {
        const val CAP = 1000

        internal fun encode(e: HistoryEntry): String = JSONObject()
            .put("id", e.id).put("uri", e.uri).put("name", e.name).put("mime", e.mime).put("size", e.size).put("date", e.date)
            .apply { e.tool?.let { put("tool", it) } }
            .toString()

        /** Null for a line that is not a whole entry. */
        internal fun decode(line: String): HistoryEntry? = runCatching {
            val o = JSONObject(line)
            HistoryEntry(
                id = o.getLong("id"),
                uri = o.getString("uri").also { require(it.isNotEmpty()) },
                name = o.getString("name"),
                mime = o.getString("mime"),
                size = o.optLong("size").coerceAtLeast(0),
                date = o.getLong("date"),
                tool = o.optString("tool").ifEmpty { null },
            ).takeIf { HistoryRules.remembers(it.tool) }
        }.getOrNull()
    }
}
