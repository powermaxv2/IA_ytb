package com.powermaxv2.ytdownloader.core.words

import android.content.Context
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.Language
import java.text.Normalizer

/** The languages of the letter games: the word list (an asset) and what each letter is worth on its tile. */
enum class WordLanguage(val label: String, val asset: String, private val points: String) {
    FRENCH("Français", "words/fr.txt", "1:aeilnorstu 2:dgm 3:bcp 4:fhv 8:jq 10:kwxyz"),
    ENGLISH("English", "words/en.txt", "1:aeilnorstu 2:dg 3:bcmp 4:fhvwy 5:k 8:jx 10:qz"),
    SPANISH("Español", "words/es.txt", "1:aeilnorstu 2:dg 3:bcmp 4:fhvy 5:q 8:jñxkw 10:z"),
    ;

    private val values: Map<Char, Int> = points.split(' ').flatMap { group ->
        val (value, letters) = group.split(':')
        letters.map { it to value.toInt() }
    }.toMap()

    fun value(letter: Char): Int = values[letter] ?: 0

    companion object {
        /** The list opened first: the one of the app. */
        val default: WordLanguage
            get() = when (Lang.current) {
                Language.FRENCH -> FRENCH
                Language.ENGLISH -> ENGLISH
                Language.SPANISH -> SPANISH
            }
    }
}

/** A word that can be made: [jokers] are the places of the letters played with a blank, worth nothing. */
data class FoundWord(val word: String, val points: Int, val jokers: Set<Int> = emptySet())

/** What can be made: the best [words] first, and how many there are in all. */
data class WordSearch(val words: List<FoundWord> = emptyList(), val total: Int = 0)

/**
 * The verdict on a word: is it in the list, its [points] without the board's bonuses, and the longer words one letter away
 * ([before]: a letter in front, [after]: a letter at the end).
 */
data class WordVerdict(val word: String, val valid: Boolean, val points: Int, val before: List<String> = emptyList(), val after: List<String> = emptyList())

/**
 * The words of one language, kept packed as in the asset (scripts/build_words.py) and read through from end to end for
 * each question: 300 000 words cost 1.4 MB instead of the 20 MB of as many strings.
 */
class WordList(private val packed: ByteArray, val language: WordLanguage) {
    /** Calls [visit] with each word, in the first `length` places of the same array every time. */
    private inline fun forEach(visit: (word: ByteArray, length: Int) -> Unit) {
        val word = ByteArray(MAX_LENGTH)
        var i = 0
        while (i < packed.size) {
            var length = packed[i++] - ZERO
            while (i < packed.size && packed[i] >= LETTER_A) word[length++] = packed[i++]
            visit(word, length)
        }
    }

    val size: Int by lazy {
        var n = 0
        forEach { _, _ -> n++ }
        n
    }

    /** Null when [typed] is not a word one could play (fewer than two letters, too long). */
    fun check(typed: String): WordVerdict? {
        val word = letters(typed)
        if (word.length !in 2..MAX_LENGTH) return null
        val wanted = encode(word)
        val n = wanted.size
        var valid = false
        val before = mutableListOf<String>()
        val after = mutableListOf<String>()
        forEach { w, length ->
            if (length == n) {
                if (!valid && same(w, 0, wanted)) valid = true
            } else if (length == n + 1) {
                if (same(w, 0, wanted)) after += decode(w, length)
                if (same(w, 1, wanted)) before += decode(w, length)
            }
        }
        return WordVerdict(word, valid, word.sumOf(language::value), before, after)
    }

    /**
     * The words made with the letters of [rack] ("?" is a blank), the dearest first. With [board], a run of letters already
     * laid, each word holds that run and spends the rack on the rest.
     */
    fun find(rack: String, board: String = "", limit: Int = 60): WordSearch {
        val tiles = rack.lowercase().count { it == JOKER }
        val mine = encode(letters(rack))
        val laid = encode(letters(board))
        if (mine.size + tiles == 0) return WordSearch()
        val have = IntArray(ALPHABET)
        mine.forEach { have[it - LETTER_A]++ }
        laid.forEach { have[it - LETTER_A]++ }
        val longest = mine.size + tiles + laid.size
        val left = IntArray(ALPHABET)
        val found = ArrayList<FoundWord>()
        forEach { w, length ->
            if (length in maxOf(2, laid.size + 1)..longest) {
                System.arraycopy(have, 0, left, 0, ALPHABET)
                var missing = 0
                for (i in 0 until length) if (--left[w[i] - LETTER_A] < 0 && ++missing > tiles) break
                // The laid letters count as one's own above; the word must also show them side by side.
                if (missing <= tiles) {
                    val at = if (laid.isEmpty()) 0 else runAt(w, length, laid)
                    if (at >= 0) made(decode(w, length), at, laid.size, mine, tiles)?.let(found::add)
                }
            }
        }
        found.sortWith(compareByDescending<FoundWord> { it.points }.thenByDescending { it.word.length }.thenBy { it.word })
        return WordSearch(found.take(limit), found.size)
    }

    /** [word] paid with the rack, its run of [laid] letters at [at] being on the board; null when the rack is short. */
    private fun made(word: String, at: Int, laid: Int, mine: ByteArray, tiles: Int): FoundWord? {
        val left = IntArray(ALPHABET)
        mine.forEach { left[it - LETTER_A]++ }
        val jokers = LinkedHashSet<Int>()
        word.forEachIndexed { i, c ->
            if (i in at until at + laid) return@forEachIndexed
            if (--left[code(c) - LETTER_A] < 0) jokers += i
        }
        if (jokers.size > tiles) return null
        return FoundWord(word, word.indices.sumOf { if (it in jokers) 0 else language.value(word[it]) }, jokers)
    }

    private fun same(w: ByteArray, from: Int, wanted: ByteArray): Boolean {
        for (i in wanted.indices) if (w[from + i] != wanted[i]) return false
        return true
    }

    private fun runAt(w: ByteArray, length: Int, run: ByteArray): Int = (0..length - run.size).firstOrNull { same(w, it, run) } ?: -1

    /** The letters of [text] as they are on the tiles: no accent, no space; "ñ" stays in Spanish. */
    fun letters(text: String): String = letters(text, language)

    companion object {
        const val MAX_LENGTH = 15
        const val JOKER = '?'
        private const val ZERO = '0'.code
        private const val LETTER_A = 'a'.code

        /** a to z, and "ñ" written as the character after "z". */
        private const val ALPHABET = 27
        private const val ENYE = '{'

        fun load(context: Context, language: WordLanguage): WordList =
            WordList(context.assets.open(language.asset).use { it.readBytes() }, language)

        fun letters(text: String, language: WordLanguage): String {
            val lower = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC).replace("œ", "oe").replace("æ", "ae")
            val kept = if (language == WordLanguage.SPANISH) lower.replace('ñ', ENYE) else lower
            return Normalizer.normalize(kept, Normalizer.Form.NFD).filter { it in 'a'..'z' || it == ENYE }.replace(ENYE, 'ñ')
        }

        private fun code(c: Char): Int = if (c == 'ñ') ENYE.code else c.code
        private fun encode(word: String) = ByteArray(word.length) { code(word[it]).toByte() }
        private fun decode(w: ByteArray, length: Int) = String(CharArray(length) { i -> w[i].toInt().toChar().let { if (it == ENYE) 'ñ' else it } })
    }
}
