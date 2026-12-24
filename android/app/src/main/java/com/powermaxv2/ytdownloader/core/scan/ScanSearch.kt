package com.powermaxv2.ytdownloader.core.scan

import java.text.Normalizer
import java.util.Locale

/** A piece of a scan's text around what was searched; [marks] are the matches in [text]. */
data class Excerpt(val text: String, val marks: List<IntRange>)

/** A scan that holds every word searched. [page] = where the excerpt comes from (−1: only the name matches). */
data class ScanHit(val scan: IndexedScan, val excerpt: Excerpt?, val page: Int)

/** Search in the texts read, without caring for accents, capitals or words cut at the end of a line. Pure. */
object ScanSearch {
    private const val BEFORE = 36
    private const val AFTER = 90
    private const val MAX_TERMS = 8

    /** [text] simplified for searching; [origin] gives, for each of its characters, the place in the real text. */
    class Folded(val text: String, private val origin: IntArray, private val real: String) {
        /** The range of the real text behind the simplified characters from [start] until [end]. */
        fun source(start: Int, end: Int): IntRange {
            var last = origin[end - 1]
            // An accent written as a character of its own goes with its letter.
            while (last + 1 < real.length && Character.getType(real[last + 1]) == Character.NON_SPACING_MARK.toInt()) last++
            return origin[start]..last
        }
    }

    fun fold(source: String): Folded {
        val out = StringBuilder(source.length)
        var origin = IntArray(source.length + 16)
        fun put(c: Char, from: Int) {
            if (out.length == origin.size) origin = origin.copyOf(origin.size * 2)
            origin[out.length] = from
            out.append(c)
        }
        var i = 0
        while (i < source.length) {
            val c = source[i]
            val cutAt = if (c == '-' || c == '\u2010' || c == '\u00AD') hyphenEnd(source, i) else -1
            when {
                cutAt > 0 -> {
                    i = cutAt
                    continue
                }
                c.isWhitespace() || c == '\u00A0' || c == '\u202F' -> if (out.isNotEmpty() && out.last() != ' ') put(' ', i)
                c == '’' || c == '‘' || c == 'ʼ' -> put('\'', i)
                c == 'œ' || c == 'Œ' -> "oe".forEach { put(it, i) }
                c == 'æ' || c == 'Æ' -> "ae".forEach { put(it, i) }
                c == 'ß' -> "ss".forEach { put(it, i) }
                c.code < 128 -> put(c.lowercaseChar(), i)
                else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD).lowercase(Locale.ROOT)
                    .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                    .forEach { put(it, i) }
            }
            i++
        }
        return Folded(out.toString(), origin.copyOf(out.length), source)
    }

    /** "recher-\nche": where the word goes on after the hyphen at [at], or −1 when it does not end a line. */
    private fun hyphenEnd(s: String, at: Int): Int {
        if (at == 0 || !s[at - 1].isLetter()) return -1
        var i = at + 1
        while (i < s.length && s[i] == ' ') i++
        if (i >= s.length || s[i] != '\n') return -1
        return (i + 1).takeIf { it < s.length && s[it].isLowerCase() } ?: -1
    }

    /** The words searched, simplified. */
    fun terms(query: String): List<String> = fold(query).text.trim().split(' ').filter { it.isNotEmpty() }.distinct().take(MAX_TERMS)

    /**
     * The scans that hold every word of [query], in their name or their text: those with the words side by side
     * first, then the newest. An empty query gives nothing.
     */
    fun search(scans: List<IndexedScan>, query: String): List<ScanHit> {
        val terms = terms(query)
        if (terms.isEmpty()) return emptyList()
        val phrase = terms.joinToString(" ")
        return scans.mapNotNull { scan -> hit(scan, terms, phrase) }
            .sortedWith(compareByDescending<Pair<ScanHit, Boolean>> { it.second }.thenByDescending { it.first.scan.date })
            .map { it.first }
    }

    private fun hit(scan: IndexedScan, terms: List<String>, phrase: String): Pair<ScanHit, Boolean>? {
        val pages = scan.folded
        val name = fold(scan.name).text
        if (!terms.all { t -> t in name || pages.any { t in it.text } }) return null
        val whole = pages.indexOfFirst { phrase in it.text }
        val page = when {
            whole >= 0 -> whole
            else -> pages.indices.maxByOrNull { p -> terms.count { it in pages[p].text } }?.takeIf { p -> terms.any { it in pages[p].text } } ?: -1
        }
        if (page < 0) return ScanHit(scan, null, -1) to (phrase in name)
        val at = if (whole >= 0) pages[page].text.indexOf(phrase) else terms.mapNotNull { t -> pages[page].text.indexOf(t).takeIf { it >= 0 } }.min()
        return ScanHit(scan, excerpt(scan.pages[page], pages[page], at, terms), page) to (whole >= 0)
    }

    private fun excerpt(text: String, folded: Folded, at: Int, terms: List<String>): Excerpt {
        val hit = folded.source(at, at + 1).first
        var start = (hit - BEFORE).coerceAtLeast(0)
        var end = (hit + AFTER).coerceAtMost(text.length)
        // Whole words only, when one ends nearby.
        if (start > 0) start = (start until hit).firstOrNull { text[it].isWhitespace() }?.plus(1) ?: start
        if (end < text.length) end = (end downTo (hit + AFTER / 2)).firstOrNull { text[it].isWhitespace() } ?: end
        val lead = if (start > 0) "… " else ""
        val tail = if (end < text.length) " …" else ""
        val flat = CharArray(end - start) { k -> text[start + k].let { if (it.isWhitespace()) ' ' else it } }.concatToString()
        val marks = marks(folded, terms)
            .filter { it.first >= start && it.last < end }
            .map { (it.first - start + lead.length)..(it.last - start + lead.length) }
        return Excerpt(lead + flat + tail, marks)
    }

    /** Where the words of [query] are in [text], in order, without overlap. */
    fun marks(text: String, query: String): List<IntRange> = marks(fold(text), terms(query))

    private fun marks(folded: Folded, terms: List<String>): List<IntRange> {
        val found = ArrayList<IntRange>()
        for (term in terms) {
            var i = folded.text.indexOf(term)
            while (i >= 0) {
                found += folded.source(i, i + term.length)
                i = folded.text.indexOf(term, i + term.length)
            }
        }
        val out = ArrayList<IntRange>()
        for (r in found.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }
}
