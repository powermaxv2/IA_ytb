package com.powermaxv2.ytdownloader.core.course

import com.powermaxv2.ytdownloader.core.i18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** One finished piece of the writing: a line of `journal.jsonl`. */
data class CoursePiece(val fromMs: Long, val nextMs: Long, val spoken: List<Spoken>, val peaks: List<Float> = emptyList())

object CourseJson {
    fun info(c: CourseInfo): String = JSONObject()
        .put("version", 1)
        .put("title", c.title)
        .put("createdAt", c.createdAt)
        .put("durationMs", c.durationMs)
        .put("keepAudio", c.keepAudio)
        .put("source", c.source ?: JSONObject.NULL)
        .put("marks", JSONArray().apply { c.marks.forEach { put(JSONObject().put("at", it.atMs).put("title", it.title)) } })
        .put("wave", peaks(c.wave))
        .put("written", c.written)
        .put("heardMs", c.heardMs)
        .put("words", c.words)
        .put("moments", c.moments)
        .toString()

    /** Throws when the file makes no sense. */
    fun info(id: String, text: String): CourseInfo {
        val o = JSONObject(text)
        return CourseInfo(
            id = id,
            title = o.getString("title"),
            createdAt = o.getLong("createdAt"),
            durationMs = o.optLong("durationMs").coerceAtLeast(0),
            keepAudio = o.optBoolean("keepAudio", true),
            source = if (o.isNull("source")) null else o.optString("source"),
            marks = objects(o.optJSONArray("marks")).map { CourseMark(it.getLong("at"), it.optString("title")) },
            wave = peaks(o.optJSONArray("wave")),
            written = o.optBoolean("written"),
            heardMs = o.optLong("heardMs").coerceAtLeast(0),
            words = o.optInt("words"),
            moments = o.optInt("moments"),
        )
    }

    fun moments(moments: List<CourseMoment>): String = JSONObject().put("version", 1).put(
        "moments",
        JSONArray().apply {
            moments.forEach { m ->
                val paragraphs = JSONArray().apply {
                    m.paragraphs.forEach { put(JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text)) }
                }
                put(JSONObject().put("title", m.title).put("start", m.startMs).put("suggested", m.suggested).put("paragraphs", paragraphs))
            }
        },
    ).toString()

    /** Throws when the file makes no sense. */
    fun moments(text: String): List<CourseMoment> = objects(JSONObject(text).getJSONArray("moments")).map { m ->
        CourseMoment(
            title = m.getString("title"),
            startMs = m.getLong("start"),
            paragraphs = objects(m.getJSONArray("paragraphs")).map { CourseParagraph(it.getLong("s"), it.getLong("e"), it.getString("t")) },
            suggested = m.optBoolean("suggested"),
        )
    }

    fun piece(p: CoursePiece): String = JSONObject()
        .put("from", p.fromMs)
        .put("next", p.nextMs)
        .put("peaks", peaks(p.peaks))
        .put("said", JSONArray().apply { p.spoken.forEach { put(JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text)) } })
        .toString()

    fun piece(line: String): CoursePiece {
        val o = JSONObject(line)
        return CoursePiece(
            o.getLong("from"),
            o.getLong("next"),
            objects(o.getJSONArray("said")).map { Spoken(it.getLong("s"), it.getLong("e"), it.getString("t")) },
            peaks(o.optJSONArray("peaks")),
        )
    }

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) }

    private fun peaks(values: List<Float>) = JSONArray().apply { values.forEach { put((it.coerceIn(0f, 1f) * 100).toInt()) } }

    private fun peaks(array: JSONArray?): List<Float> = (0 until (array?.length() ?: 0)).map { (array!!.optInt(it) / 100f).coerceIn(0f, 1f) }
}

/**
 * The lessons on disk, one folder each in [root] (private to Gulp): `info.json`, `text.json` once written, the finished
 * pieces of the writing in `journal.jsonl`, the sound in `audio.m4a`, or `rec-001.aac`… until the pieces of a recording
 * are joined. Every rewrite goes through a temporary file. Blocking, one caller at a time.
 */
class CourseStore(private val root: File) {
    class Listed(val courses: List<CourseInfo>, val damaged: Int)

    val freeBytes: Long get() = (generateSequence(root) { it.parentFile }.firstOrNull { it.exists() } ?: root).usableSpace

    private fun dir(id: String): File {
        require(ID.matches(id))
        return File(root, id)
    }

    fun audio(id: String) = File(dir(id), AUDIO)

    fun recordings(id: String): List<File> =
        dir(id).listFiles { f -> f.name.startsWith(REC) && f.length() > 0 }.orEmpty().sortedBy { it.name }

    /** A new file for the next stretch of the recording. */
    fun nextRecording(id: String): File {
        val last = dir(id).list().orEmpty().filter { it.startsWith(REC) }.mapNotNull { it.removePrefix(REC).substringBefore('.').toIntOrNull() }.maxOrNull() ?: 0
        return File(dir(id), "$REC%04d.aac".format(last + 1))
    }

    fun create(info: CourseInfo): CourseInfo {
        if (!dir(info.id).mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        save(info)
        return info
    }

    /** Every lesson, newest first. A damaged file is set aside and the lesson is rebuilt from the rest of its folder. */
    fun load(): Listed {
        sweep()
        var damaged = 0
        val list = root.listFiles { f -> f.isDirectory && ID.matches(f.name) }.orEmpty().mapNotNull { folder ->
            val id = folder.name
            val file = File(folder, INFO)
            val read = runCatching { CourseJson.info(id, file.readText()) }.getOrNull()
            if (read == null && file.exists()) {
                damaged++
                setAside(file)
            }
            val info = read ?: rebuild(id, folder) ?: return@mapNotNull null
            measured(info)
        }
        return Listed(list.sortedByDescending { it.createdAt }, damaged)
    }

    private fun rebuild(id: String, folder: File): CourseInfo? {
        val pieces = pieces(id)
        val text = File(folder, TEXT).exists()
        if (!text && pieces.isEmpty() && !audio(id).exists() && recordings(id).isEmpty()) return null
        val moments = if (text) runCatching { CourseJson.moments(File(folder, TEXT).readText()) }.getOrNull().orEmpty() else emptyList()
        val heard = pieces.lastOrNull()?.nextMs ?: 0
        val info = CourseInfo(
            id = id,
            title = tr("Cours retrouvé"),
            createdAt = folder.lastModified(),
            durationMs = if (moments.isNotEmpty()) heard else 0,
            written = moments.isNotEmpty(),
            heardMs = heard,
            words = CourseText.words(moments),
            moments = moments.size,
        )
        runCatching { save(info) }
        return info
    }

    /** [info] with what its folder weighs now. */
    fun measured(info: CourseInfo): CourseInfo = info.copy(
        bytes = dir(info.id).listFiles().orEmpty().sumOf { it.length() },
        hasAudio = audio(info.id).exists() || recordings(info.id).isNotEmpty(),
    )

    fun save(info: CourseInfo) = write(File(dir(info.id), INFO), CourseJson.info(info))

    fun saveText(id: String, moments: List<CourseMoment>) = write(File(dir(id), TEXT), CourseJson.moments(moments))

    class Read(val moments: List<CourseMoment>, val damaged: Boolean)

    /** The text; a damaged file is set aside and the text is made again from the journal (changes by hand are lost). */
    fun text(info: CourseInfo): Read {
        val file = File(dir(info.id), TEXT)
        runCatching { return Read(CourseJson.moments(file.readText()), damaged = false) }
        if (file.exists()) setAside(file)
        val moments = CourseCut.moments(pieces(info.id).flatMap { it.spoken }, info.marks)
        if (moments.isNotEmpty()) saveText(info.id, moments)
        return Read(moments, damaged = true)
    }

    // MARK: - Journal of the writing

    private fun journal(id: String) = File(dir(id), JOURNAL)

    /** The finished pieces, up to the first line that does not follow (cut by a crash). */
    fun pieces(id: String): List<CoursePiece> {
        val file = journal(id)
        if (!file.exists()) return emptyList()
        val out = ArrayList<CoursePiece>()
        runCatching {
            file.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val piece = CourseJson.piece(line)
                check(piece.fromMs == (out.lastOrNull()?.nextMs ?: 0L) && piece.nextMs > piece.fromMs)
                out += piece
            }
        }
        return out
    }

    /** Adds a piece and waits for it to be on the disk. */
    fun append(id: String, piece: CoursePiece) {
        java.io.FileOutputStream(journal(id), true).use {
            it.write((CourseJson.piece(piece) + "\n").toByteArray())
            it.fd.sync()
        }
    }

    /** Rewrites the journal with [pieces] only: a half-written last line would spoil the next one. */
    fun repair(id: String, pieces: List<CoursePiece>) {
        val file = journal(id)
        val clean = pieces.joinToString("") { CourseJson.piece(it) + "\n" }
        if (file.exists() && file.length() != clean.toByteArray().size.toLong()) write(file, clean)
    }

    // MARK: - Deletion

    /** Deletes the sound and keeps the text. */
    fun deleteAudio(id: String): Boolean {
        val files = recordings(id) + audio(id)
        files.forEach { it.delete() }
        return files.none { it.exists() }
    }

    /** Deletes the whole lesson for good; false when something is left. */
    fun delete(id: String): Boolean {
        val folder = dir(id)
        // Out of the list at once, even if the deletion is cut short: [sweep] finishes it.
        val trash = File(root, TRASH + UUID.randomUUID())
        val gone = if (folder.renameTo(trash)) trash else folder
        return gone.deleteRecursively() && !folder.exists()
    }

    private fun sweep() = root.listFiles { f -> f.name.startsWith(TRASH) }.orEmpty().forEach { it.deleteRecursively() }

    private fun setAside(file: File) {
        val aside = generateSequence(1) { it + 1 }.map { File(file.parentFile, "damaged-$it-${file.name}") }.first { !it.exists() }
        if (!file.renameTo(aside)) runCatching { file.copyTo(aside) }
    }

    private fun write(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.outputStream().use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException(tr("Écriture refusée."))
        }
    }

    companion object {
        const val FOLDER = "courses"
        private const val INFO = "info.json"
        private const val TEXT = "text.json"
        private const val JOURNAL = "journal.jsonl"
        private const val AUDIO = "audio.m4a"
        private const val REC = "rec-"
        private const val TRASH = "trash-"
        private val ID = Regex("[0-9a-f-]{8,40}")

        fun newId(): String = UUID.randomUUID().toString()
    }
}
