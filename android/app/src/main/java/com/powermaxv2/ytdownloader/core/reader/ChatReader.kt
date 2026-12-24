package com.powermaxv2.ytdownloader.core.reader

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.Kind
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// Lecteur de discussion: a WhatsApp export read back as the chat it was, in bubbles, one day after the other,
// with a search and a jump to any month. This part only lays the messages out (pure Kotlin, tested on the JVM);
// the screen draws the rows and ChatPdf prints them.

/** One line of the reader: a day's header, or a message. */
sealed interface ReaderRow {
    /** Stable key for the list. */
    val key: String

    data class Day(val date: LocalDate, val label: String) : ReaderRow {
        override val key: String get() = "d$date"
    }

    /**
     * Message number [index] of the discussion. [mine] = written by the person picked as "moi" (right side).
     * [showAuthor] = first of a run by the same person in a group (the name is written above the bubble).
     * [last] = last of a run: the bubble gets its little tail.
     */
    data class Message(
        val index: Int,
        val message: ChatMessage,
        val mine: Boolean,
        val showAuthor: Boolean,
        val last: Boolean,
        val time: String,
    ) : ReaderRow {
        override val key: String get() = "m$index"
    }
}

/** A month that can be jumped to, and the first message written in it. */
data class ReaderMonth(val month: YearMonth, val label: String, val firstIndex: Int)

object ChatReader {
    private val DAY = DateTimeFormatter.ofPattern(Lang.pattern("EEEE d MMMM yyyy", spanish = "EEEE d 'de' MMMM 'de' yyyy"), Lang.locale)
    private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Lang.locale)
    private val SHORT = DateTimeFormatter.ofPattern("d MMM yyyy", Lang.locale)

    /** Two messages by the same person less than this apart share their run (one name, one tail). */
    private const val RUN_SECONDS = 10 * 60

    /** The people who wrote, the most talkative first (same count: alphabetical). */
    fun authors(messages: List<ChatMessage>): List<String> = messages
        .groupingBy { it.author }
        .eachCount()
        .entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key }

    private val MINE = Regex("^(vous avez supprimé ce message|you deleted this message|eliminaste este mensaje)", RegexOption.IGNORE_CASE)

    /**
     * Who exported the discussion, when the export tells: WhatsApp writes "Vous avez supprimé ce message" only for
     * the phone's owner. Else the most talkative person, so that the right side is never empty.
     */
    fun guessMe(messages: List<ChatMessage>): String? =
        messages.firstOrNull { it.kind == Kind.DELETED && MINE.containsMatchIn(it.text) }?.author
            ?: authors(messages).firstOrNull()

    fun date(message: ChatMessage): LocalDate = LocalDateTime.ofEpochSecond(message.clock, 0, ZoneOffset.UTC).toLocalDate()

    /** "18:02" as the export wrote it. */
    fun time(message: ChatMessage): String {
        // Once per message of a discussion that can hold a hundred thousand: no formatter here.
        val minutes = Math.floorMod(message.clock, DAY_SECONDS).toInt() / 60
        val hour = minutes / 60
        val minute = minutes % 60
        return buildString(5) {
            append('0' + hour / 10).append('0' + hour % 10).append(':').append('0' + minute / 10).append('0' + minute % 10)
        }
    }

    private const val DAY_SECONDS = 86_400L

    private fun dayNumber(message: ChatMessage): Long = Math.floorDiv(message.clock, DAY_SECONDS)

    /** "Mardi 15 septembre 2026". */
    fun dayLabel(date: LocalDate): String = DAY.format(date).replaceFirstChar { it.titlecase(Lang.locale) }

    /** "15 sept. 2026". */
    fun shortDate(date: LocalDate): String = SHORT.format(date)

    /** The rows of the discussion, oldest first: a header at each new day, then its messages. */
    fun rows(messages: List<ChatMessage>, me: String?, group: Boolean = authors(messages).size > 2): List<ReaderRow> {
        val rows = ArrayList<ReaderRow>(messages.size + messages.size / 8)
        var day: Long? = null
        messages.forEachIndexed { i, m ->
            val d = dayNumber(m)
            val newDay = d != day
            if (newDay) {
                rows.add(date(m).let { ReaderRow.Day(it, dayLabel(it)) })
                day = d
            }
            val prev = messages.getOrNull(i - 1)
            val next = messages.getOrNull(i + 1)
            val sameAsPrev = !newDay && prev != null && prev.author == m.author && m.time - prev.time < RUN_SECONDS
            val sameAsNext = next != null && next.author == m.author && dayNumber(next) == d && next.time - m.time < RUN_SECONDS
            val mine = m.author == me
            rows.add(
                ReaderRow.Message(
                    index = i,
                    message = m,
                    mine = mine,
                    showAuthor = group && !mine && !sameAsPrev,
                    last = !sameAsNext,
                    time = time(m),
                ),
            )
        }
        return rows
    }

    /** The row showing message number [index] (0 when it is not there). */
    fun rowOf(rows: List<ReaderRow>, index: Int): Int =
        rows.indexOfFirst { it is ReaderRow.Message && it.index == index }.coerceAtLeast(0)

    /** Each month of the discussion, with its first message. */
    fun months(messages: List<ChatMessage>): List<ReaderMonth> {
        val out = ArrayList<ReaderMonth>()
        messages.forEachIndexed { i, m ->
            val month = YearMonth.from(date(m))
            if (out.lastOrNull()?.month != month) out.add(ReaderMonth(month, MONTH.format(month), i))
        }
        return out
    }

    /** Shortest search: one letter would light up the whole discussion. */
    const val MIN_QUERY = 2

    /** Messages (their index) whose text or author holds [query], accents and case ignored; oldest first. */
    fun search(messages: List<ChatMessage>, query: String): List<Int> {
        val q = fold(query).trim()
        if (q.length < MIN_QUERY) return emptyList()
        return messages.indices.filter { i ->
            val m = messages[i]
            q in fold(m.text) || q in fold(m.author) || (m.file != null && q in fold(m.file))
        }
    }

    /** Where [query] is in [text] (start, end), accents and case ignored, for the highlight. */
    fun matches(text: String, query: String): List<IntRange> {
        val q = fold(query).trim()
        if (q.length < MIN_QUERY) return emptyList()
        // fold() keeps one character per character (accents dropped, not the letters), so offsets line up.
        val t = fold(text)
        if (t.length != text.length) return emptyList()
        val out = ArrayList<IntRange>()
        var from = 0
        while (true) {
            val at = t.indexOf(q, from)
            if (at < 0) break
            out.add(at until at + q.length)
            from = at + q.length
        }
        return out
    }

    /** Lower case without accents, one character per character ("Élodie" → "elodie"). */
    internal fun fold(text: String): String {
        val out = CharArray(text.length)
        for (i in text.indices) out[i] = fold(text[i])
        return String(out)
    }

    /** The letters already folded (0 = not yet): the search reads the whole discussion again at each key pressed. */
    private val folded = CharArray(0x3000)

    private fun fold(ch: Char): Char {
        if (ch < '\u0080') return if (ch in 'A'..'Z') ch + 32 else ch
        if (ch.isSurrogate()) return ch
        if (ch.code >= folded.size) return slowFold(ch)
        val known = folded[ch.code]
        return if (known != '\u0000') known else slowFold(ch).also { folded[ch.code] = it }
    }

    private fun slowFold(ch: Char): Char {
        val base = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).firstOrNull() ?: ch
        return if (base.isSurrogate()) ch else base.lowercaseChar()
    }

    /** "1 234 messages · 3 personnes · du 15 sept. 2026 au 6 oct. 2026". */
    fun summary(messages: List<ChatMessage>): String {
        if (messages.isEmpty()) return tr("Aucun message")
        val people = authors(messages).size
        val first = shortDate(date(messages.first()))
        val last = shortDate(date(messages.last()))
        val count = "%,d".format(Lang.locale, messages.size).replace('\u202F', ' ').replace('\u00A0', ' ')
        val span = if (first == last) tr("le {0}", first) else tr("du {0} au {1}", first, last)
        return tr("{0} message{1} · {2} personne{3} · {4}", count, if (messages.size > 1) "s" else "", people, if (people > 1) "s" else "", span)
    }

    /** What WhatsApp put instead of a text, said for people ("📷 Photo", "🎤 Vocal"…); null for a written message. */
    fun mediaLabel(kind: Kind): String? = when (kind) {
        Kind.TEXT -> null
        Kind.PHOTO -> tr("📷 Photo")
        Kind.VIDEO -> tr("🎬 Vidéo")
        Kind.VOICE -> tr("🎤 Message vocal")
        Kind.AUDIO -> "🎵 Audio"
        Kind.STICKER -> "🏷️ Sticker"
        Kind.GIF -> "🎞️ GIF"
        Kind.DOCUMENT -> tr("📄 Document")
        Kind.CONTACT -> "👤 Contact"
        Kind.LOCATION -> tr("📍 Position")
        Kind.POLL -> tr("📊 Sondage")
        Kind.CALL -> tr("📞 Appel")
        Kind.MEDIA -> tr("📎 Média non inclus")
        Kind.DELETED -> tr("🚫 Message supprimé")
    }

    /** The text a message shows under its media label (the file's line is dropped, a caption is kept). */
    fun body(message: ChatMessage): String {
        val text = message.text
        return when (message.kind) {
            Kind.TEXT, Kind.POLL, Kind.LOCATION, Kind.CALL -> text
            Kind.DELETED, Kind.MEDIA -> ""
            else -> {
                // "IMG-….jpg (fichier joint)\nLa légende" → "La légende".
                text.lines().drop(1).joinToString("\n").trim()
            }
        }
    }
}
