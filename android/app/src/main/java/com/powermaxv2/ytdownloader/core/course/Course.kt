package com.powermaxv2.ytdownloader.core.course

import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.voice.VoiceText
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** One breath of speech as the recogniser gives it: lower case, no punctuation. */
data class Spoken(val startMs: Long, val endMs: Long, val text: String) {
    val words: Int get() = text.split(' ').count { it.isNotBlank() }
}

/** "Marquer ce moment", touched while recording; the [title] is optional. */
data class CourseMark(val atMs: Long, val title: String = "")

data class CourseParagraph(val startMs: Long, val endMs: Long, val text: String)

/** A chapter of the lesson; [suggested] when Gulp made up the title from the words of the passage. */
data class CourseMoment(
    val title: String,
    val startMs: Long,
    val paragraphs: List<CourseParagraph>,
    val suggested: Boolean = false,
)

/** A lesson as the library lists it. The text itself is in a separate file, read only when it is opened. */
data class CourseInfo(
    val id: String,
    val title: String,
    val createdAt: Long,
    /** 0 while unknown (recording cut short by a crash). */
    val durationMs: Long = 0,
    /** Whether the sound stays once the text is written. */
    val keepAudio: Boolean = true,
    /** Name of the imported file, null for a recording. */
    val source: String? = null,
    val marks: List<CourseMark> = emptyList(),
    /** Loudness, one value 0..1 per [CourseText.PEAK_MS] of sound. */
    val wave: List<Float> = emptyList(),
    val written: Boolean = false,
    /** Where the writing will start again, when it was interrupted. */
    val heardMs: Long = 0,
    val words: Int = 0,
    val moments: Int = 0,
    // Read from the disk, not stored:
    val bytes: Long = 0,
    val hasAudio: Boolean = false,
) {
    val progress: Float get() = if (durationMs > 0) (heardMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Text helpers of the tool. Pure, unit tested. */
object CourseText {
    const val PEAK_MS = 10_000L
    const val MAX_TITLE = 80

    /** A pause this long always starts a paragraph; a shorter one only when the paragraph already says something. */
    private const val LONG_PAUSE_MS = 2_500L
    private const val PAUSE_MS = 1_100L
    private const val PAUSE_WORDS = 14

    /** Without any pause, the next breath after this many words starts a paragraph. */
    private const val MAX_WORDS = 60

    /**
     * [spoken] in paragraphs, by the pauses. Only the first letter is touched: the recogniser gives no punctuation,
     * and Gulp does not invent any.
     */
    fun paragraphs(spoken: List<Spoken>): List<CourseParagraph> {
        val out = ArrayList<CourseParagraph>()
        val group = ArrayList<Spoken>()
        var words = 0
        fun flush() {
            if (group.isEmpty()) return
            out += CourseParagraph(group.first().startMs, group.last().endMs, capital(join(group.map { it.text })))
            group.clear()
            words = 0
        }
        spoken.filter { it.text.isNotBlank() }.forEach { s ->
            val gap = group.lastOrNull()?.let { s.startMs - it.endMs } ?: 0
            if (gap >= LONG_PAUSE_MS || (gap >= PAUSE_MS && words >= PAUSE_WORDS) || words >= MAX_WORDS) flush()
            group += s
            words += s.words
        }
        flush()
        return out
    }

    private fun join(parts: List<String>): String = parts.joinToString(" ") { it.trim() }
        .replace(Regex("(['’]) +"), "$1").replace(Regex("\\s+"), " ").trim()

    fun capital(text: String): String = text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }

    fun words(moments: List<CourseMoment>): Int = moments.sumOf { m -> m.paragraphs.sumOf { p -> p.text.split(' ', '\n').count { it.isNotBlank() } } }

    /** Moment and paragraph being said at [ms], or null before the first word. */
    fun at(moments: List<CourseMoment>, ms: Long): Pair<Int, Int>? {
        var found: Pair<Int, Int>? = null
        moments.forEachIndexed { m, moment ->
            if (moment.paragraphs.isNotEmpty() && moment.paragraphs.first().startMs <= ms) {
                found = m to moment.paragraphs.indexOfLast { it.startMs <= ms }
            }
        }
        return found
    }

    /** The title typed by the user on one line, or [fallback] when nothing is left. */
    fun cleanTitle(input: String, fallback: String): String =
        input.replace(Regex("\\s+"), " ").trim().take(MAX_TITLE).trim().ifEmpty { fallback }

    fun defaultTitle(at: LocalDateTime): String = tr("Cours du {0} à {1}", date(at, year = false), "%dh%02d".format(at.hour, at.minute))

    fun date(at: LocalDateTime, year: Boolean = true): String {
        val day = if (at.dayOfMonth == 1) tr("1er") else "${at.dayOfMonth}"
        return "$day ${MONTHS[at.monthValue - 1]}" + if (year) " ${at.year}" else ""
    }

    /** "1 h 05", "47 min", "40 s". */
    fun length(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 500) / 1000
        return when {
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min"
            else -> "${s / 3600} h ${"%02d".format((s % 3600) / 60)}"
        }
    }

    fun momentsLabel(n: Int): String = if (n <= 1) tr("{0} moment", n) else tr("{0} moments", n)

    private val MONTHS = listOf(
        tr("janvier"), tr("février"), tr("mars"), tr("avril"), tr("mai"), tr("juin"), tr("juillet"), tr("août"), tr("septembre"), tr("octobre"), tr("novembre"), tr("décembre"),
    )
}

/** Cuts a lesson into moments. Pure, unit tested. */
object CourseCut {
    const val MIN_MS = 5 * 60_000L
    const val MAX_MS = 8 * 60_000L
    private const val TARGET_MS = 390_000L

    /** Shortest last moment: a shorter tail stays with the one before. */
    private const val TAIL_MS = 150_000L

    /** A silence this long (a break, a film being set up) cuts even a short moment. */
    private const val BREAK_MS = 20_000L
    private const val BREAK_AFTER_MS = 120_000L

    /** Between two marks, a stretch longer than this is still cut by the silences. */
    private const val LONG_SPAN_MS = 15 * 60_000L

    /** People touch the button a bit after the teacher moved on, sometimes just before. */
    private const val MARK_LATE_MS = 10_000L
    private const val MARK_EARLY_MS = 5_000L

    /** Less speech than this before the first mark belongs to it. */
    private const val INTRO_MS = 20_000L

    private class Cut(val ms: Long, val title: String)

    /** The moments of the lesson: the user's [marks] first, else silences near a length of 5 to 8 minutes. */
    fun moments(spoken: List<Spoken>, marks: List<CourseMark>): List<CourseMoment> {
        val said = spoken.filter { it.text.isNotBlank() }.sortedBy { it.startMs }
        if (said.isEmpty()) return emptyList()
        val byUser = userCuts(said, marks)
        val cuts = if (byUser.isEmpty()) {
            listOf(Cut(0, "")) + auto(said).map { Cut(it, "") }
        } else {
            val first = if (byUser.first().ms - said.first().startMs > INTRO_MS) listOf(Cut(0, "")) + byUser else byUser
            first.flatMapIndexed { i, cut ->
                val from = if (i == 0) 0 else cut.ms
                val to = first.getOrNull(i + 1)?.ms ?: Long.MAX_VALUE
                val inside = said.filter { it.startMs in from until to }
                val span = if (inside.isEmpty()) 0 else inside.last().endMs - inside.first().startMs
                listOf(cut) + if (span > LONG_SPAN_MS) auto(inside).map { Cut(it, "") } else emptyList()
            }
        }
        val groups = cuts.indices.map { i ->
            val from = if (i == 0) Long.MIN_VALUE else cuts[i].ms
            val to = cuts.getOrNull(i + 1)?.ms ?: Long.MAX_VALUE
            CourseText.paragraphs(said.filter { it.startMs in from until to })
        }
        val suggested = CourseTitles.suggest(groups.map { g -> g.joinToString(" ") { it.text } })
        return cuts.mapIndexed { i, cut ->
            CourseMoment(cut.title.ifBlank { suggested[i] }, if (i == 0) 0 else cut.ms, groups[i], suggested = cut.title.isBlank())
        }
    }

    /** Each mark moved to the clearest pause around it; two marks on the same pause become one. */
    private fun userCuts(said: List<Spoken>, marks: List<CourseMark>): List<Cut> {
        val cuts = marks.sortedBy { it.atMs }.map { mark ->
            val near = said.indices.filter { said[it].startMs in (mark.atMs - MARK_LATE_MS)..(mark.atMs + MARK_EARLY_MS) }
            val index = near.maxByOrNull { gap(said, it) }
            val ms = when {
                index != null -> said[index].startMs
                else -> said.firstOrNull { it.endMs > mark.atMs }?.startMs?.coerceAtMost(mark.atMs) ?: mark.atMs
            }
            Cut(ms.coerceAtLeast(0), mark.title.trim())
        }
        val out = ArrayList<Cut>()
        cuts.sortedBy { it.ms }.forEach { cut ->
            val last = out.lastOrNull()
            if (last != null && last.ms == cut.ms) {
                out[out.lastIndex] = Cut(cut.ms, listOf(last.title, cut.title).filter { it.isNotEmpty() }.distinct().joinToString(" / "))
            } else {
                out += cut
            }
        }
        return out
    }

    private fun gap(said: List<Spoken>, i: Int): Long = if (i == 0) Long.MAX_VALUE else said[i].startMs - said[i - 1].endMs

    private fun auto(said: List<Spoken>): List<Long> {
        val out = ArrayList<Long>()
        val end = said.last().endMs
        var start = said.first().startMs
        while (true) {
            val rest = end - start
            val pause = said.indices.firstOrNull {
                val t = said[it].startMs - start
                it > 0 && t in BREAK_AFTER_MS..MAX_MS && gap(said, it) >= BREAK_MS && end - said[it].startMs >= BREAK_AFTER_MS
            }
            val next = when {
                pause != null -> said[pause].startMs
                rest <= MAX_MS -> null
                else -> {
                    val latest = min(MAX_MS, (rest - TAIL_MS).coerceAtLeast(MIN_MS + 1_000))
                    said.indices.filter { it > 0 && said[it].startMs - start in MIN_MS..latest }.maxByOrNull { i ->
                        val far = abs(said[i].startMs - start - TARGET_MS) / TARGET_MS.toFloat()
                        gap(said, i).coerceAtMost(6_000) / 6_000f - far
                    }?.let { said[it].startMs } ?: said.firstOrNull { it.startMs - start > latest }?.startMs
                }
            }
            if (next == null || next <= start) return out
            out += next
            start = next
        }
    }
}

/**
 * Names a passage with the two or three words that come back in it and little elsewhere. A label to find one's way,
 * not a summary. Pure, unit tested.
 */
object CourseTitles {
    private const val WORDS = 3
    private const val MIN_LETTERS = 4
    private val SPLIT = Regex("[^\\p{L}-]+")

    fun suggest(texts: List<String>): List<String> {
        val counts = texts.map { text ->
            val forms = LinkedHashMap<String, MutableMap<String, Int>>()
            text.lowercase(Locale.FRENCH).split(SPLIT).map { it.trim('-') }.forEach { word ->
                val folded = CourseSearch.fold(word).text
                if (folded.length >= MIN_LETTERS && folded !in STOP) forms.getOrPut(root(folded)) { LinkedHashMap() }.merge(word, 1, Int::plus)
            }
            forms
        }
        val spread = HashMap<String, Int>()
        counts.forEach { forms -> forms.keys.forEach { spread.merge(it, 1, Int::plus) } }
        return counts.mapIndexed { i, forms ->
            forms.filterValues { it.values.sum() >= 2 }
                .map { (key, seen) ->
                    val rare = Math.log(1.0 + texts.size.toDouble() / spread.getValue(key))
                    val form = seen.maxByOrNull { it.value }!!.key
                    Triple(form, seen.values.sum() * rare * (if (form.length >= 7) 1.2 else 1.0), key)
                }
                .sortedByDescending { it.second }
                .take(WORDS)
                .joinToString(", ") { it.first }
                .let { if (it.isEmpty()) tr("Moment {0}", i + 1) else CourseText.capital(it) }
        }
    }

    /** Singular and plural count together ("cellules" and "cellule"). */
    private fun root(word: String): String = if (word.length > MIN_LETTERS && (word.endsWith("s") || word.endsWith("x"))) word.dropLast(1) else word

    /** Everyday words and class talk, without accents. */
    private val STOP = (
        "aussi avec avait avaient avez avoir avons ainsi alors apres assez autre autres aucun aucune aujourd avant beaucoup bien bonjour " +
            "bon bonne cela celle celles celui cette ceux chaque chez chose choses comme comment contre cours dans dela deja dernier derniere " +
            "depuis dessus dessous deux devant dire disait disons dites dois doit doivent donc donne donner dont elle elles encore enfin ensuite " +
            "entre esque est-ce etaient etait etant etes etre euh exemple facon faire fait faites faut fois font forcement genre grand grande gens " +
            "hein ici jamais jour jusqu jusque juste justement leur leurs lequel laquelle lesquels loin lors lorsque maintenant mais meme memes " +
            "merci mettre mieux moins mois mettez monde notre nous nouveau nouvelle parce parler parle part partie pareil parfois pendant peut " +
            "peuvent peux petit petite petits petites peut-etre plus plusieurs plutot point pour pourquoi pourrait pouvez pouvoir pouvait premier premiere " +
            "prend prendre pres presque puis puisque quand quatre quel quelle quelles quelque quelques quels quoi rien regarde regarder regardez " +
            "sais sait savez savoir sans selon sera serait seront seule seulement sinon soit sommes sont souvent suis suite surtout " +
            "tandis tant tellement tient toujours tous tout toute toutes tres trois trop trouve trouver truc trucs vais vers veut veux veulent " +
            "vient viens voici voila voir voit vois voyez vont votre vous vraiment vrai cinq huit neuf onze cent mille " +
            "effectivement evidemment finalement normalement simplement exactement absolument quelqu quelque-chose ceci celles-ci voulez voulait " +
            "allez aller allait allons etc petit-peu c'est-a-dire arrive arriver appelle appeler existe permet permettre passe passer question " +
            "questions reponse compris comprendre retenir retenez notez noter important importante importants attention accord cote maniere moment"
        ).split(' ').toSet()
}

/** Accent-blind, case-blind search. Pure, unit tested. */
object CourseSearch {
    /** [text] without accents or capitals; [at] gives the place in the original of each letter (one more for the end). */
    class Folded(val text: String, val at: IntArray)

    /** Where [query] was found: a paragraph, or the title of the moment ([paragraph] = -1), and the ranges to light up. */
    data class Hit(val moment: Int, val paragraph: Int, val ranges: List<IntRange>)

    fun fold(text: String): Folded {
        val out = StringBuilder(text.length)
        val at = ArrayList<Int>(text.length + 1)
        text.forEachIndexed { i, c ->
            val plain = when (c) {
                'œ', 'Œ' -> "oe"
                'æ', 'Æ' -> "ae"
                '’' -> "'"
                '\u00A0', '\u202F', '\n' -> " "
                else -> if (c.code < 128) {
                    c.lowercaseChar().toString()
                } else {
                    java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).filterNot { it in '\u0300'..'\u036F' }.lowercase(Locale.ROOT)
                }
            }
            plain.forEach {
                out.append(it)
                at += i
            }
        }
        at += text.length
        return Folded(out.toString(), at.toIntArray())
    }

    fun ranges(text: String, query: String): List<IntRange> {
        val q = fold(query.trim().replace(Regex("\\s+"), " ")).text
        if (q.isEmpty()) return emptyList()
        val folded = fold(text)
        val out = ArrayList<IntRange>()
        var from = folded.text.indexOf(q)
        while (from >= 0) {
            out += folded.at[from]..folded.at[from + q.length - 1]
            from = folded.text.indexOf(q, from + q.length)
        }
        return out
    }

    fun find(moments: List<CourseMoment>, query: String): List<Hit> = moments.flatMapIndexed { m, moment ->
        (listOf(moment.title) + moment.paragraphs.map { it.text }).mapIndexedNotNull { p, text ->
            ranges(text, query).takeIf { it.isNotEmpty() }?.let { Hit(m, p - 1, it) }
        }
    }
}

/** The changes made by hand. Pure, unit tested. */
object CourseEdit {
    /** The paragraph with its new [text]; an empty text removes it. Moments and times do not move. */
    fun paragraph(moments: List<CourseMoment>, m: Int, p: Int, text: String): List<CourseMoment> {
        val moment = moments.getOrNull(m) ?: return moments
        if (p !in moment.paragraphs.indices) return moments
        val clean = text.trim()
        val next = if (clean.isEmpty()) {
            moment.paragraphs.filterIndexed { i, _ -> i != p }
        } else {
            moment.paragraphs.mapIndexed { i, old -> if (i == p) old.copy(text = clean) else old }
        }
        return moments.mapIndexed { i, old -> if (i == m) old.copy(paragraphs = next) else old }
    }

    fun title(moments: List<CourseMoment>, m: Int, title: String): List<CourseMoment> = moments.mapIndexed { i, old ->
        val clean = CourseText.cleanTitle(title, old.title)
        if (i == m && clean != old.title) old.copy(title = clean, suggested = false) else old
    }
}

/** Splits the writing in pieces that can be picked up again. Pure, unit tested. */
object CoursePieces {
    /** Sound listened to at a time: what an interruption costs at most. */
    const val PIECE_MS = 3 * 60_000L

    /** Speech ending this close to the end of a piece is probably cut in the middle of a word. */
    private const val EDGE_MS = 700L

    /** Sound left under this is not worth a piece. */
    const val CRUMB_MS = 400L

    class Kept(val spoken: List<Spoken>, val nextMs: Long)

    /**
     * What to keep of a piece heard from [fromMs] to [toMs], and where the next one starts: a breath cut by the end of
     * the piece is dropped and heard again whole, unless it fills the piece (then it is kept, to always move on).
     */
    fun keep(spoken: List<Spoken>, fromMs: Long, toMs: Long, last: Boolean): Kept {
        val tail = spoken.lastOrNull()
        if (last || tail == null || tail.endMs < toMs - EDGE_MS) return Kept(spoken, toMs)
        if (tail.startMs - fromMs < PIECE_MS / 4) return Kept(spoken, toMs)
        return Kept(spoken.dropLast(1), tail.startMs - 150)
    }

    /** Time left, from the speed of this run; null while it is too early to tell. */
    fun remainingMs(heardMs: Long, tookMs: Long, leftMs: Long): Long? =
        if (heardMs < 15_000 || tookMs < 3_000) null else (leftMs.coerceAtLeast(0).toDouble() * tookMs / heardMs).toLong()

    fun remainingText(ms: Long): String {
        val minutes = (ms + 30_000) / 60_000
        return when {
            minutes < 1 -> tr("moins d'une minute")
            minutes < 60 -> tr("environ {0} min", minutes)
            else -> tr("environ {0} h {1}", minutes / 60, "%02d".format(minutes % 60))
        }
    }
}

/** Room on the phone for a recording. Pure, unit tested. */
object CourseSpace {
    /** 64 kbit/s of sound, counted twice: the pieces are joined into a second file before the first ones go. */
    private const val BYTES_PER_MS = 16L

    /** Under this no recording starts, and one under way stops and keeps what it has. */
    const val START_BYTES = 150_000_000L
    const val STOP_BYTES = 60_000_000L

    /** Longest recording. */
    const val MAX_MS = 3 * 3_600_000L

    fun recordableMs(freeBytes: Long): Long = ((freeBytes - STOP_BYTES).coerceAtLeast(0) / BYTES_PER_MS).coerceAtMost(MAX_MS)
}

/** The lesson as plain text and Markdown. Pure, unit tested. */
object CourseFiles {
    val NOTICE = tr("Écrit automatiquement par Gulp à partir du son : des mots peuvent être faux et la ponctuation manque. Relis-le.")

    fun facts(info: CourseInfo, words: Int, at: LocalDateTime): String =
        listOfNotNull(
            CourseText.date(at),
            info.durationMs.takeIf { it > 0 }?.let { CourseText.length(it) },
            VoiceText.words(words),
        ).joinToString(" · ")

    fun text(info: CourseInfo, moments: List<CourseMoment>, at: LocalDateTime): String = buildString {
        append(info.title).append('\n')
        append(facts(info, CourseText.words(moments), at)).append('\n')
        append(NOTICE).append("\n\n")
        if (moments.size > 1) {
            append("SOMMAIRE\n")
            moments.forEachIndexed { i, m -> append("${i + 1}. ${m.title} (${VoiceText.clock(m.startMs)})\n") }
            append('\n')
        }
        moments.forEachIndexed { i, m ->
            append("${i + 1}. ${m.title} (${VoiceText.clock(m.startMs)})\n\n")
            m.paragraphs.forEach { append(it.text).append("\n\n") }
        }
    }.trimEnd() + "\n"

    fun markdown(info: CourseInfo, moments: List<CourseMoment>, at: LocalDateTime): String = buildString {
        append("# ").append(escape(info.title)).append("\n\n")
        append(escape(facts(info, CourseText.words(moments), at))).append("\n\n")
        append("> ").append(NOTICE).append("\n\n")
        moments.forEachIndexed { i, m ->
            append("## ${i + 1}. ${escape(m.title)}\n\n")
            append("*${VoiceText.clock(m.startMs)}*\n\n")
            m.paragraphs.forEach { p -> append(p.text.lines().joinToString("  \n") { escapeLine(it) }).append("\n\n") }
        }
    }.trimEnd() + "\n"

    private fun escape(text: String): String = text.replace(Regex("[\\\\`*_\\[\\]<>|]")) { "\\" + it.value }

    /** Also what would turn a line of text into a heading, a quote or a list. */
    private fun escapeLine(line: String): String =
        escape(line).replace(Regex("^(\\s*)([#+-])")) { "${it.groupValues[1]}\\${it.groupValues[2]}" }
            .replace(Regex("^(\\s*\\d+)([.)])")) { "${it.groupValues[1]}\\${it.groupValues[2]}" }
}
