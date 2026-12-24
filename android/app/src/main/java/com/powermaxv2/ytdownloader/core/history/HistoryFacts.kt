package com.powermaxv2.ytdownloader.core.history

import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// "Le ventre de Gulp", pure part: one line per file saved, how they are searched, filtered and grouped by day.

/** Family of a saved file, for the filters and the drawings. */
enum class HistoryKind(val label: String) {
    PHOTO(tr("Photos")),
    VIDEO(tr("Vidéos")),
    SOUND(tr("Sons")),
    PDF("PDF"),
    OTHER(tr("Autres")),
    ;

    companion object {
        fun of(mime: String): HistoryKind = when {
            mime.startsWith("image/") -> PHOTO
            mime.startsWith("video/") -> VIDEO
            mime.startsWith("audio/") -> SOUND
            mime == "application/pdf" -> PDF
            else -> OTHER
        }
    }
}

/** A file Gulp saved at [date] (epoch ms) with the tool [tool] (ToolRegistry id, null when unknown). [id] is unique in the journal. */
data class HistoryEntry(
    val id: Long,
    val uri: String,
    val name: String,
    val mime: String,
    val size: Long,
    val date: Long,
    val tool: String?,
) {
    val kind: HistoryKind get() = HistoryKind.of(mime)
}

/** What may be remembered, and which line is about a given file. */
object HistoryRules {
    /** Tools whose files leave no trace, ever: the vault and the passwords (Wi-Fi QR codes are saved under the latter). */
    val PRIVATE_TOOLS = setOf(ToolRegistry.VAULT, ToolRegistry.PASSWORDS)

    fun remembers(tool: String?): Boolean = tool !in PRIVATE_TOOLS

    /**
     * True when [entry] is the file at [uri]: same address, same MediaStore id (a file picker names it
     * "…media.documents/document/image%3A42" where the gallery says "…/images/media/42"), or same name and size.
     */
    fun sameFile(entry: HistoryEntry, uri: String, name: String, size: Long): Boolean {
        if (entry.uri == uri) return true
        val id = mediaId(uri)
        if (id != null && id == mediaId(entry.uri)) return true
        return size > 0 && entry.size == size && entry.name == name
    }

    private val MEDIA_ID = Regex(
        "^content://(?:media/.*/|com\\.android\\.providers\\.media\\.documents/.*(?:%3A|:)|" +
            "com\\.android\\.providers\\.downloads\\.documents/.*msf(?:%3A|:))(\\d+)$",
        RegexOption.IGNORE_CASE,
    )

    internal fun mediaId(uri: String): Long? = MEDIA_ID.find(uri)?.groupValues?.get(1)?.toLongOrNull()
}

/** The files of one day, the most recent first. */
data class HistoryDay(val date: LocalDate, val label: String, val entries: List<HistoryEntry>)

/** What the user looks for: every part is optional. */
data class HistoryQuery(val text: String = "", val kind: HistoryKind? = null, val tool: String? = null) {
    val active: Boolean get() = text.isNotBlank() || kind != null || tool != null
}

/** What the screen draws: the days that match, and the filters worth offering (from all the entries). */
data class HistoryView(
    val days: List<HistoryDay> = emptyList(),
    val total: Int = 0,
    val shown: Int = 0,
    val kinds: List<HistoryKind> = emptyList(),
    /** Ids of the tools found in the journal, the most used first. */
    val tools: List<String> = emptyList(),
)

object HistoryFacts {
    private val MARKS = Regex("\\p{M}+")
    private val DAY = DateTimeFormatter.ofPattern(Lang.pattern("EEEE d MMMM", spanish = "EEE d 'de' MMMM"), Lang.locale)
    private val DAY_YEAR = DateTimeFormatter.ofPattern(Lang.pattern("EEEE d MMMM yyyy", spanish = "EEE d 'de' MMMM 'de' yyyy"), Lang.locale)

    /** Lower case, without accents. */
    fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "")
        .replace("œ", "oe").replace("Œ", "oe").replace("æ", "ae").replace("Æ", "ae").lowercase(Locale.ROOT)

    /** Every word of the search is in the file's name, its tool's name or its kind. */
    fun matches(entry: HistoryEntry, query: HistoryQuery, toolName: (String) -> String): Boolean {
        if (query.kind != null && entry.kind != query.kind) return false
        if (query.tool != null && entry.tool != query.tool) return false
        val words = fold(query.text).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val haystack = fold("${entry.name} ${entry.tool?.let(toolName).orEmpty()} ${entry.kind.label}")
        return words.all { it in haystack }
    }

    fun view(entries: List<HistoryEntry>, query: HistoryQuery, zone: ZoneId, now: Long, toolName: (String) -> String): HistoryView {
        val found = entries.filter { matches(it, query, toolName) }
        return HistoryView(
            days = days(found, zone, now),
            total = entries.size,
            shown = found.size,
            kinds = HistoryKind.entries.filter { kind -> entries.any { it.kind == kind } },
            tools = entries.mapNotNull { it.tool }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key },
        )
    }

    /** [entries] grouped by day of the phone's [zone], the most recent first. */
    fun days(entries: List<HistoryEntry>, zone: ZoneId, now: Long): List<HistoryDay> {
        val today = dayOf(now, zone)
        return entries.sortedWith(compareByDescending<HistoryEntry> { it.date }.thenByDescending { it.id })
            .groupBy { dayOf(it.date, zone) }
            .map { (date, list) -> HistoryDay(date, dayLabel(date, today), list) }
    }

    private fun dayOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

    fun dayLabel(date: LocalDate, today: LocalDate): String = when {
        date == today -> tr("Aujourd'hui")
        date == today.minusDays(1) -> tr("Hier")
        else -> date.format(if (date.year == today.year) DAY else DAY_YEAR).replaceFirstChar { it.uppercase(Lang.locale) }
    }

    fun files(count: Int): String = if (count == 1) tr("1 fichier") else tr("{0} fichiers", count)
}
