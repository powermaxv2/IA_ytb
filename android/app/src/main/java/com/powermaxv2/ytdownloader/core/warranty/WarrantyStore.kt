package com.powermaxv2.ytdownloader.core.warranty

import com.powermaxv2.ytdownloader.core.i18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** The card being written; [photos] may hold pictures not in the saved card yet. */
data class WarrantyDraft(
    /** The card being changed, null for a new one. */
    val id: String? = null,
    val name: String = "",
    val store: String = "",
    val purchase: LocalDate,
    /** Chosen duration; null = "autre", typed in [otherMonths]. */
    val preset: Int? = WarrantyDates.DEFAULT_MONTHS,
    val otherMonths: String = "",
    val price: String = "",
    val note: String = "",
    val photos: List<String> = emptyList(),
    val reminders: ReminderChoice = ReminderChoice.BOTH,
) {
    val months: Int? get() = preset ?: otherMonths.trim().toIntOrNull()?.takeIf { it in 1..WarrantyDates.MAX_MONTHS }

    /** What keeps the card from being saved, in French, or null. */
    val problem: String?
        get() = when {
            name.isBlank() -> tr("Donne un nom à l'objet pour enregistrer.")
            months == null -> tr("Indique la durée en mois, de 1 à {0}.", WarrantyDates.MAX_MONTHS)
            price.isNotBlank() && Price.parse(price) == null -> tr("Le prix n'est pas lisible : écris-le comme 49,90.")
            else -> null
        }

    /** The card as saved, or null while there is a [problem]. */
    fun toWarranty(newId: String, archived: Boolean = false): Warranty? {
        if (problem != null) return null
        return Warranty(
            id = id ?: newId,
            name = name.trim(),
            store = store.trim(),
            purchase = purchase,
            months = months ?: return null,
            priceCents = Price.parse(price),
            note = note.trim(),
            photos = photos,
            reminders = reminders,
            archived = archived,
        )
    }

    companion object {
        fun of(w: Warranty) = WarrantyDraft(
            id = w.id,
            name = w.name,
            store = w.store,
            purchase = w.purchase,
            preset = w.months.takeIf { it in WarrantyDates.PRESETS },
            otherMonths = if (w.months in WarrantyDates.PRESETS) "" else w.months.toString(),
            price = w.priceCents?.let { Price.field(it) }.orEmpty(),
            note = w.note,
            photos = w.photos,
            reminders = w.reminders,
        )
    }
}

/** What a file held: [damaged] when something in it could not be read. */
data class Decoded(val items: List<Warranty>, val damaged: Boolean)

object WarrantyJson {
    private const val VERSION = 1

    fun encode(items: List<Warranty>): String =
        JSONObject().put("version", VERSION).put("items", JSONArray().apply { items.forEach { put(toJson(it)) } }).toString()

    fun decode(text: String): Decoded {
        val array = runCatching { JSONObject(text).getJSONArray("items") }.getOrNull() ?: return Decoded(emptyList(), damaged = true)
        val items = (0 until array.length()).mapNotNull { i -> runCatching { fromJson(array.getJSONObject(i)) }.getOrNull() }
            .distinctBy { it.id }
        return Decoded(items, damaged = items.size != array.length())
    }

    private fun toJson(w: Warranty) = JSONObject()
        .put("id", w.id)
        .put("name", w.name)
        .put("store", w.store)
        .put("purchase", w.purchase.toString())
        .put("months", w.months)
        .put("price", w.priceCents ?: JSONObject.NULL)
        .put("note", w.note)
        .put("photos", JSONArray(w.photos))
        .put("reminders", w.reminders.key)
        .put("archived", w.archived)

    /** Throws when the card makes no sense (then the file is kept aside). */
    private fun fromJson(o: JSONObject): Warranty {
        val id = o.getString("id")
        require(WarrantyStore.isId(id))
        val months = o.getInt("months")
        require(months in 1..WarrantyDates.MAX_MONTHS)
        return Warranty(
            id = id,
            name = o.getString("name"),
            store = o.optString("store"),
            purchase = LocalDate.parse(o.getString("purchase")),
            months = months,
            priceCents = if (o.isNull("price")) null else o.getLong("price").takeIf { it >= 0 },
            note = o.optString("note"),
            photos = names(o.optJSONArray("photos")),
            reminders = ReminderChoice.of(o.optString("reminders")),
            archived = o.optBoolean("archived"),
        )
    }

    private fun names(array: JSONArray?): List<String> =
        (0 until (array?.length() ?: 0)).map { array!!.optString(it) }.filter(WarrantyStore::isPhotoName)

    fun encodeDraft(d: WarrantyDraft): String = JSONObject()
        .put("id", d.id ?: JSONObject.NULL)
        .put("name", d.name)
        .put("store", d.store)
        .put("purchase", d.purchase.toString())
        .put("preset", d.preset ?: 0)
        .put("other", d.otherMonths)
        .put("price", d.price)
        .put("note", d.note)
        .put("photos", JSONArray(d.photos))
        .put("reminders", d.reminders.key)
        .toString()

    fun decodeDraft(text: String): WarrantyDraft? = runCatching {
        val o = JSONObject(text)
        WarrantyDraft(
            id = if (o.isNull("id")) null else o.getString("id").also { require(WarrantyStore.isId(it)) },
            name = o.optString("name"),
            store = o.optString("store"),
            purchase = LocalDate.parse(o.getString("purchase")),
            preset = o.optInt("preset").takeIf { it in WarrantyDates.PRESETS },
            otherMonths = o.optString("other"),
            price = o.optString("price"),
            note = o.optString("note"),
            photos = names(o.optJSONArray("photos")),
            reminders = ReminderChoice.of(o.optString("reminders")),
        )
    }.getOrNull()
}

/**
 * The cards on disk, in [dir] (private): `warranties.json` with a copy of its previous version, the pictures in
 * `photos/`, the card being written in `draft.json`. Every write goes through a temporary file. Blocking.
 */
class WarrantyStore(private val dir: File) {
    val photosDir = File(dir, "photos")
    private val main = File(dir, FILE)
    private val previous = File(dir, "$FILE.bak")
    private val draftFile = File(dir, "draft.json")

    val hasData: Boolean get() = main.exists() || previous.exists()

    fun photo(name: String): File = File(photosDir, name)

    /**
     * Reads the cards. A damaged file is set aside (never deleted) and the previous version, when it holds more,
     * takes over.
     */
    fun load(): Decoded {
        val current = read(main)
        if (current != null && !current.damaged) return current
        val older = read(previous)
        if (current == null) return older ?: Decoded(emptyList(), damaged = false)
        setAside(main)
        val best = if (older != null && older.items.size > current.items.size) older else current
        return Decoded(best.items, damaged = true)
    }

    private fun read(file: File): Decoded? {
        if (!file.exists()) return null
        return try {
            WarrantyJson.decode(file.readText())
        } catch (e: IOException) {
            Decoded(emptyList(), damaged = true)
        }
    }

    private fun setAside(file: File) {
        val aside = generateSequence(1) { it + 1 }.map { File(dir, "$DAMAGED$it.json") }.first { !it.exists() }
        if (!file.renameTo(aside)) runCatching { file.copyTo(aside) }
    }

    /** Throws [IOException] when the phone refuses the write (then the old file is intact). */
    fun save(items: List<Warranty>) {
        val text = WarrantyJson.encode(items)
        if (main.exists()) runCatching { writeAtomic(previous, main.readText()) }
        writeAtomic(main, text)
    }

    fun loadDraft(): WarrantyDraft? = runCatching { draftFile.readText() }.getOrNull()?.let(WarrantyJson::decodeDraft)

    fun saveDraft(draft: WarrantyDraft?) {
        if (draft == null) draftFile.delete() else writeAtomic(draftFile, WarrantyJson.encodeDraft(draft))
    }

    /** Pictures no card uses any more; nothing goes while a damaged file, which may still name them, is kept aside. */
    fun sweepPhotos(used: Set<String>) {
        if (dir.list().orEmpty().any { it.startsWith(DAMAGED) }) return
        photosDir.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    private fun writeAtomic(target: File, text: String) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException(tr("Dossier privé indisponible."))
        val tmp = File(dir, "${target.name}.tmp")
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
        const val FILE = "warranties.json"
        const val FOLDER = "warranties"
        private const val DAMAGED = "damaged-"
        private val ID = Regex("[0-9a-f-]{8,40}")
        private val PHOTO = Regex("[0-9a-f-]{8,40}\\.jpg")

        /** Ids and picture names come back from files and intents: only our own shape is taken. */
        fun isId(text: String?): Boolean = text != null && ID.matches(text)

        fun isPhotoName(text: String): Boolean = PHOTO.matches(text)
    }
}
