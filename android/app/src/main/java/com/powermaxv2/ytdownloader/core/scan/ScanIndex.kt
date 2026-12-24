package com.powermaxv2.ytdownloader.core.scan

import com.powermaxv2.ytdownloader.core.i18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** A saved PDF whose text was read: enough to find it again and show its words. */
data class IndexedScan(
    val id: String,
    /** The saved PDF. */
    val uri: String,
    val name: String,
    /** When it was read, in ms. */
    val date: Long,
    /** The text of each page. */
    val pages: List<String>,
    /** The end of a very long text was left out. */
    val truncated: Boolean = false,
) {
    val length: Int get() = pages.sumOf { it.length }

    /** The pages made ready for searching, once: a search runs at each letter typed. */
    val folded: List<ScanSearch.Folded> by lazy { pages.map(ScanSearch::fold) }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** What the folder held; [damaged] files were set aside. */
data class LoadedScans(val scans: List<IndexedScan>, val damaged: Int)

/**
 * The texts of the scans in [dir] (private, never backed up nor sent): one JSON file each, so a damaged one costs one
 * scan and not all of them. At most [maxScans], [maxChars] in all: the oldest texts are forgotten first (never the
 * PDFs). Blocking.
 */
class ScanIndex(private val dir: File, private val maxScans: Int = MAX_SCANS, private val maxChars: Int = MAX_CHARS) {
    /** Newest first. Damaged files are renamed, not deleted, and never read again. */
    fun load(): LoadedScans {
        var damaged = 0
        val scans = files().mapNotNull { file ->
            val scan = try {
                decode(file.readText()).takeIf { it.id == file.nameWithoutExtension }
            } catch (e: IOException) {
                // Not readable just now: left where it is.
                return@mapNotNull null
            } catch (e: Exception) {
                null
            }
            if (scan == null) {
                damaged++
                file.renameTo(File(dir, file.name + BAD))
            }
            scan
        }
        return LoadedScans(scans.sortedByDescending { it.date }, damaged)
    }

    /**
     * Keeps [scan] (instead of an older reading of the same PDF) and gives what is left, newest first. Throws
     * [IOException] when the phone refuses the write.
     */
    fun add(scan: IndexedScan): List<IndexedScan> {
        val kept = cap(scan)
        write(kept)
        val all = listOf(kept) + load().scans.filter { it.id != kept.id }
        val room = ArrayList<IndexedScan>()
        var chars = 0
        for (s in all) {
            val same = s !== kept && s.uri == kept.uri
            if (same || room.size >= maxScans || (room.isNotEmpty() && chars + s.length > maxChars)) {
                forget(s.id)
            } else {
                room += s
                chars += s.length
            }
        }
        return room
    }

    fun forget(id: String) {
        if (ID.matches(id)) File(dir, "$id.json").delete()
    }

    /** Every text, damaged files included. False when something could not be deleted. */
    fun forgetAll(): Boolean = !dir.exists() || dir.deleteRecursively()

    private fun files(): List<File> = dir.listFiles().orEmpty().filter { it.isFile && it.extension == "json" && ID.matches(it.nameWithoutExtension) }

    private fun cap(scan: IndexedScan): IndexedScan {
        val limit = minOf(MAX_SCAN_CHARS, maxChars)
        if (scan.length <= limit) return scan
        var left = limit
        val pages = scan.pages.map { page -> page.take(left).also { left -= it.length } }
        return scan.copy(pages = pages, truncated = true)
    }

    private fun write(scan: IndexedScan) {
        require(ID.matches(scan.id))
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        val tmp = File(dir, "${scan.id}.tmp")
        try {
            tmp.outputStream().use {
                it.write(encode(scan).toByteArray())
                it.fd.sync()
            }
            if (!tmp.renameTo(File(dir, "${scan.id}.json"))) throw IOException(tr("Écriture refusée."))
        } finally {
            tmp.delete()
        }
    }

    companion object {
        const val FOLDER = "scan-texts"
        const val MAX_SCANS = 300
        const val MAX_CHARS = 2_000_000

        /** One scan's share: about a hundred full pages. */
        const val MAX_SCAN_CHARS = 300_000
        private const val BAD = ".bad"
        private val ID = Regex("[0-9a-f-]{8,40}")

        fun encode(s: IndexedScan): String = JSONObject()
            .put("version", 1)
            .put("id", s.id)
            .put("uri", s.uri)
            .put("name", s.name)
            .put("date", s.date)
            .put("pages", JSONArray(s.pages))
            .put("truncated", s.truncated)
            .toString()

        /** Throws when the text is not a scan. */
        fun decode(text: String): IndexedScan {
            val o = JSONObject(text)
            val pages = o.getJSONArray("pages")
            return IndexedScan(
                id = o.getString("id").also { require(ID.matches(it)) },
                uri = o.getString("uri"),
                name = o.getString("name"),
                date = o.getLong("date"),
                pages = List(pages.length()) { pages.getString(it) },
                truncated = o.optBoolean("truncated"),
            )
        }
    }
}
