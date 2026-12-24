package com.powermaxv2.ytdownloader.core.dossier

import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.BlurPlan
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.blur.ZoneShape
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.Pt
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** What was found on disk. */
sealed interface StoredDraft {
    data object None : StoredDraft

    /** [lostPages] pages whose copy or description is gone; [lostMasks] when hidden zones could not be read back. */
    data class Found(val draft: DossierDraft, val lostPages: Int = 0, val lostMasks: Boolean = false) : StoredDraft

    /** The draft itself is unreadable; [files] are the copies still there. */
    data class Damaged(val files: List<File>) : StoredDraft
}

/**
 * The file being put together, on the phone's private storage (never backed up): `draft.json`, the copies of the
 * papers in `pages/`, and `shots/`, the only folder the camera app is given a file of. Blocking: off the main thread.
 */
class DossierStore(private val root: File) {
    private val json = File(root, "draft.json")
    private val pages = File(root, "pages")
    private val shots = File(root, "shots")

    fun file(name: String): File = File(pages, name)

    /** A new name for a copy. */
    fun newFile(pdf: Boolean): File {
        if (!pages.isDirectory && !pages.mkdirs()) throw IOException(tr("Impossible de préparer le dossier."))
        return File(pages, UUID.randomUUID().toString() + if (pdf) ".pdf" else ".img")
    }

    fun newShot(): File {
        if (!shots.isDirectory && !shots.mkdirs()) throw IOException(tr("Impossible de préparer la photo."))
        return File(shots, UUID.randomUUID().toString() + ".jpg")
    }

    fun shot(name: String): File? = File(shots, name).takeIf { SAFE_NAME.matches(name) }

    /** Written beside, then renamed: a phone that dies half-way leaves the last good draft. */
    fun save(draft: DossierDraft) {
        if (!root.isDirectory && !root.mkdirs()) throw IOException(tr("Impossible d'écrire le brouillon."))
        val tmp = File(root, "draft.json.tmp")
        tmp.outputStream().use { out ->
            out.write(encode(draft).toByteArray())
            out.fd.sync()
        }
        if (!tmp.renameTo(json)) throw IOException(tr("Impossible d'écrire le brouillon."))
    }

    fun load(): StoredDraft {
        val copies = pages.listFiles().orEmpty().filter { it.isFile && it.length() > 0 && SAFE_NAME.matches(it.name) }
        if (!json.isFile) return if (copies.isEmpty()) StoredDraft.None else StoredDraft.Damaged(copies)
        return try {
            decode(json.readText()) { it in copies.mapTo(HashSet()) { f -> f.name } }
        } catch (e: JSONException) {
            StoredDraft.Damaged(copies)
        } catch (e: IOException) {
            StoredDraft.Damaged(copies)
        }
    }

    /**
     * Deletes copies nothing uses and photos abandoned for more than an hour. [used] (names kept) is asked after the
     * folder is listed, so a copy that appears meanwhile is safe.
     */
    fun sweep(now: Long = System.currentTimeMillis(), used: () -> Set<String>) {
        val files = pages.listFiles().orEmpty()
        val kept = used()
        files.filter { it.name !in kept }.forEach { it.delete() }
        shots.listFiles().orEmpty().filter { now - it.lastModified() > SHOT_AGE_MS }.forEach { it.delete() }
    }

    /** Deletes everything, except the copies named in [keep]. True when nothing else is left. */
    fun wipe(keep: Set<String> = emptySet()): Boolean {
        if (keep.isEmpty()) return !root.exists() || root.deleteRecursively()
        json.delete()
        File(root, "draft.json.tmp").delete()
        shots.deleteRecursively()
        pages.listFiles().orEmpty().filter { it.name !in keep }.forEach { it.delete() }
        return !json.exists() && pages.listFiles().orEmpty().all { it.name in keep }
    }

    companion object {
        private const val VERSION = 1
        private const val SHOT_AGE_MS = 60L * 60 * 1000

        /** Names we give ourselves: a tampered draft cannot point outside its folder. */
        private val SAFE_NAME = Regex("[A-Za-z0-9-]{1,64}\\.(img|pdf|jpg)")

        fun encode(draft: DossierDraft): String = JSONObject()
            .put("version", VERSION)
            .put("kind", draft.kind.name)
            .put("step", draft.step.name)
            .put("stampText", draft.stampText)
            .put("stampDate", draft.stampDate)
            .put("cover", draft.cover)
            .put("limit", draft.limit.name)
            .put("name", draft.name)
            .put("updatedAt", draft.updatedAt)
            .put("pieces", JSONArray(draft.pieces.map(::pieceJson)))
            .toString()

        private fun pieceJson(piece: DossierPiece) = JSONObject()
            .put("id", piece.id)
            .put("name", piece.name)
            .put("watermark", piece.watermark)
            .put("pages", JSONArray(piece.pages.map(::pageJson)))

        private fun pageJson(page: DossierPage) = JSONObject()
            .put("id", page.id)
            .put("file", page.file)
            .put("pdf", page.pdf)
            .put("index", page.index)
            .put("filePages", page.filePages)
            .put("width", page.width.toDouble())
            .put("height", page.height.toDouble())
            .put("quad", quadJson(page.quad))
            .put("rotation", page.rotation)
            .put("filter", page.filter.name)
            .put("effect", page.effect.name)
            .apply { page.detected?.let { put("detected", quadJson(it)) } }
            .put(
                "zones",
                JSONArray(
                    page.zones.map { z ->
                        JSONObject().put("id", z.id).put("x", z.x.toDouble()).put("y", z.y.toDouble())
                            .put("w", z.w.toDouble()).put("h", z.h.toDouble()).put("shape", z.shape.name)
                    },
                ),
            )

        private fun quadJson(quad: Quad) = JSONArray(quad.points.flatMap { listOf(it.x.toDouble(), it.y.toDouble()) })

        /**
         * Reads a draft back; [exists] tells whether a copy is still there. A page that cannot be read is left out and
         * counted, never a reason to lose the rest. Throws [JSONException] when nothing can be read.
         */
        fun decode(text: String, exists: (String) -> Boolean): StoredDraft.Found {
            val root = JSONObject(text)
            val kind = enumOf(root.getString("kind"), DossierKind.OTHER)
            var lost = 0
            var masks = false
            val seen = HashSet<Long>()
            val pieces = ArrayList<DossierPiece>()
            val list = root.getJSONArray("pieces")
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val array = o.optJSONArray("pages") ?: JSONArray()
                val pages = ArrayList<DossierPage>()
                for (j in 0 until array.length()) {
                    val source = array.optJSONObject(j)
                    val page = source?.let { runCatching { page(it) }.getOrNull() }
                    if (page == null || !exists(page.file) || !seen.add(page.id)) {
                        lost++
                        continue
                    }
                    if (page.zones.size < (source.optJSONArray("zones")?.length() ?: 1)) masks = true
                    pages += page
                }
                val id = o.optLong("id", -1L)
                val name = DossierPlan.pieceName(o.optString("name")).ifEmpty { tr("Pièce {0}", i + 1) }
                // Two pieces with one id would be edited together: the second gets one of its own.
                val own = if (id > 0 && seen.add(id)) id else generateSequence(1_000_000L + i) { it + 1_000 }.first(seen::add)
                pieces += DossierPiece(own, name, o.optBoolean("watermark", DossierPlan.isIdentity(name)), pages)
            }
            val draft = DossierDraft(
                kind = kind,
                pieces = pieces,
                step = enumOf(root.optString("step"), DossierStep.MODEL),
                stampText = root.optString("stampText", DossierPlan.stampText(kind)),
                stampDate = root.optBoolean("stampDate", true),
                cover = root.optBoolean("cover", true),
                limit = enumOf(root.optString("limit"), WeightLimit.NONE),
                name = root.optString("name"),
                updatedAt = root.optLong("updatedAt"),
            )
            return StoredDraft.Found(draft, lost, masks)
        }

        private fun page(o: JSONObject): DossierPage? {
            val file = o.getString("file").takeIf(SAFE_NAME::matches) ?: return null
            val width = o.getDouble("width").toFloat()
            val height = o.getDouble("height").toFloat()
            if (!(width > 0f) || !(height > 0f) || !width.isFinite() || !height.isFinite()) return null
            val index = o.optInt("index")
            if (index < 0) return null
            return DossierPage(
                id = o.getLong("id"),
                file = file,
                pdf = o.getBoolean("pdf"),
                index = index,
                filePages = o.optInt("filePages", 1).coerceAtLeast(1),
                width = width,
                height = height,
                quad = quad(o.optJSONArray("quad"))?.takeIf { it.isValid } ?: Quad.FULL,
                detected = quad(o.optJSONArray("detected"))?.takeIf { it.isValid },
                rotation = ((o.optInt("rotation") % 360) + 360) % 360 / 90 * 90,
                filter = enumOf(o.optString("filter"), ScanFilter.ORIGINAL),
                zones = zones(o.optJSONArray("zones") ?: JSONArray()),
                effect = enumOf(o.optString("effect"), BlurEffect.BAR),
            )
        }

        private fun zones(array: JSONArray): List<BlurZone> = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val n = listOf("x", "y", "w", "h").map { o.optDouble(it, Double.NaN).toFloat() }
            if (n.any { !it.isFinite() } || n[2] <= 0f || n[3] <= 0f) return@mapNotNull null
            BlurPlan.fit(BlurZone(i + 1, n[0], n[1], n[2], n[3], enumOf(o.optString("shape"), ZoneShape.RECT)))
        }

        private fun quad(array: JSONArray?): Quad? {
            if (array == null || array.length() != 8) return null
            val n = (0 until 8).map { array.optDouble(it, Double.NaN).toFloat() }
            if (n.any { !it.isFinite() }) return null
            val p = n.chunked(2) { Pt(it[0], it[1]).clamped() }
            return Quad(p[0], p[1], p[2], p[3])
        }

        private inline fun <reified T : Enum<T>> enumOf(name: String?, fallback: T): T =
            enumValues<T>().firstOrNull { it.name == name } ?: fallback
    }
}
