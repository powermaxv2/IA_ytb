package com.powermaxv2.ytdownloader.core.password

import uniffi.gulp_core.FfiPasswordMode
import uniffi.gulp_core.FfiPasswordOptions
import uniffi.gulp_core.FfiSeparator
import uniffi.gulp_core.passwordCheck
import uniffi.gulp_core.passwordCrackTime
import uniffi.gulp_core.passwordGenerate
import uniffi.gulp_core.passwordWordCount
import java.security.SecureRandom
import java.util.Random
import kotlin.math.log2

// The Générateur de mots de passe, without Android: random passwords, passphrases of French words and PIN codes drawn
// from a SecureRandom, their strength in bits, and an estimate for a password the user types in. Pure: tests run on
// the JVM with a seeded Random. Nothing is saved or sent: the screen keeps the last few in memory only.

/** What the tool makes. */
enum class PasswordMode(val label: String) {
    RANDOM("Solide"),
    PASSPHRASE("Facile à retenir"),
    PIN("Code PIN"),
    CHECK("Tester le mien"),
}

/** Between the words of a passphrase. */
enum class Separator(val label: String, val text: String) {
    DASH("-", "-"),
    DOT(".", "."),
    UNDERSCORE("_", "_"),
    SPACE("Espace", " "),
}

/** Every setting of the three generators (the ones of the other modes are kept when the user switches). */
data class PasswordOptions(
    val length: Int = 20,
    val lower: Boolean = true,
    val upper: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    /** No I, l, 1, O, 0, o: nothing to misread when it is copied by hand. */
    val avoidAmbiguous: Boolean = false,
    val words: Int = 5,
    val separator: Separator = Separator.DASH,
    val capitalize: Boolean = true,
    /** A number from 0 to 99 glued to one of the words (sites that want a digit). */
    val addNumber: Boolean = true,
    val pinLength: Int = 6,
) {
    /** Same options with every number brought back into its range and at least one kind of character on. */
    fun normalized(): PasswordOptions {
        val any = lower || upper || digits || symbols
        return copy(
            length = length.coerceIn(Passwords.MIN_LENGTH, Passwords.MAX_LENGTH),
            lower = lower || !any,
            words = words.coerceIn(Passwords.MIN_WORDS, Passwords.MAX_WORDS),
            pinLength = pinLength.coerceIn(Passwords.MIN_PIN, Passwords.MAX_PIN),
        )
    }
}

/** A password made by the tool, and how many bits of chance went into it. */
data class GeneratedPassword(val text: String, val bits: Double, val mode: PasswordMode)

/** The five steps of the gauge. */
enum class Strength(val label: String, val segments: Int) {
    VERY_WEAK("Très faible", 1),
    WEAK("Faible", 2),
    FAIR("Moyen", 3),
    STRONG("Fort", 4),
    VERY_STRONG("Très fort", 5),
    ;

    companion object {
        /** Thresholds in bits: under 28 a computer finds it at once, from 80 not before the sun goes out. */
        fun of(bits: Double): Strength = when {
            bits < 28 -> VERY_WEAK
            bits < 40 -> WEAK
            bits < 60 -> FAIR
            bits < 80 -> STRONG
            else -> VERY_STRONG
        }
    }
}

/** What the gauge of a typed password shows: its bits, and what would make it better. */
data class Checked(val bits: Double, val tips: List<String>, val common: Boolean = false) {
    val strength: Strength get() = Strength.of(bits)
}

object Passwords {
    const val MIN_LENGTH = 8
    const val MAX_LENGTH = 64
    const val MIN_WORDS = 3
    const val MAX_WORDS = 8
    const val MIN_PIN = 4
    const val MAX_PIN = 12

    const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    const val DIGITS = "0123456789"

    /** Symbols that every site takes and that type easily: no quotes, backslash or space. */
    const val SYMBOLS = "!#$%&*+-=?@^_~.,;:"
    const val AMBIGUOUS = "Il1O0o"

    /** Guesses per second of an attacker with graphics cards against a fast hash (the pessimistic case). */
    const val GUESSES_PER_SECOND = 1e10

    val wordCount: Int get() = passwordWordCount().toInt()

    /** The generator of the app. One per process is enough; SecureRandom is thread safe. */
    val secure: Random by lazy { SecureRandom() }

    private fun PasswordMode.toFfi(): FfiPasswordMode = when (this) {
        PasswordMode.RANDOM -> FfiPasswordMode.RANDOM
        PasswordMode.PASSPHRASE -> FfiPasswordMode.PASSPHRASE
        PasswordMode.PIN -> FfiPasswordMode.PIN
        PasswordMode.CHECK -> FfiPasswordMode.CHECK
    }

    private fun FfiPasswordMode.toKotlin(): PasswordMode = when (this) {
        FfiPasswordMode.RANDOM -> PasswordMode.RANDOM
        FfiPasswordMode.PASSPHRASE -> PasswordMode.PASSPHRASE
        FfiPasswordMode.PIN -> PasswordMode.PIN
        FfiPasswordMode.CHECK -> PasswordMode.CHECK
    }

    private fun Separator.toFfi(): FfiSeparator = when (this) {
        Separator.DASH -> FfiSeparator.DASH
        Separator.DOT -> FfiSeparator.DOT
        Separator.UNDERSCORE -> FfiSeparator.UNDERSCORE
        Separator.SPACE -> FfiSeparator.SPACE
    }

    private fun PasswordOptions.toFfi(): FfiPasswordOptions = FfiPasswordOptions(
        length = length.coerceAtLeast(0).toUInt(),
        lower = lower,
        upper = upper,
        digits = digits,
        symbols = symbols,
        avoidAmbiguous = avoidAmbiguous,
        words = words.coerceAtLeast(0).toUInt(),
        separator = separator.toFfi(),
        capitalize = capitalize,
        addNumber = addNumber,
        pinLength = pinLength.coerceAtLeast(0).toUInt(),
    )

    /** A new password for [mode] ([PasswordMode.CHECK] makes nothing: random mode then). */
    fun generate(mode: PasswordMode, options: PasswordOptions, random: Random = secure): GeneratedPassword {
        if (random === secure) {
            val generated = passwordGenerate(mode.toFfi(), options.toFfi())
            return GeneratedPassword(generated.text, generated.bits, generated.mode.toKotlin())
        }
        val o = options.normalized()
        return when (mode) {
            PasswordMode.PASSPHRASE -> passphrase(o, random)
            PasswordMode.PIN -> pin(o.pinLength, random)
            else -> randomPassword(o, random)
        }
    }

    /** The kinds of characters [options] asks for, ambiguous ones removed if asked. */
    fun classes(options: PasswordOptions): List<String> {
        val o = options.normalized()
        return buildList {
            if (o.lower) add(LOWER)
            if (o.upper) add(UPPER)
            if (o.digits) add(DIGITS)
            if (o.symbols) add(SYMBOLS)
        }.map { set -> if (o.avoidAmbiguous) set.filterNot { it in AMBIGUOUS } else set }
    }

    /** Characters drawn one by one from the chosen kinds, with at least one of each kind, then shuffled. */
    fun randomPassword(options: PasswordOptions, random: Random = secure): GeneratedPassword {
        if (random === secure) return generate(PasswordMode.RANDOM, options, random)
        val o = options.normalized()
        val classes = classes(o)
        val pool = classes.joinToString("")
        val chars = CharArray(o.length)
        // One of each kind first, so "chiffres" on always gives a digit; the rest from the whole pool.
        classes.forEachIndexed { i, set -> chars[i] = set[random.nextInt(set.length)] }
        for (i in classes.size until o.length) chars[i] = pool[random.nextInt(pool.length)]
        shuffle(chars, random)
        return GeneratedPassword(String(chars), o.length * log2(pool.length.toDouble()), PasswordMode.RANDOM)
    }

    /** [PasswordOptions.words] words of the list, maybe capitalized, with a number glued to one of them. */
    fun passphrase(options: PasswordOptions, random: Random = secure): GeneratedPassword {
        if (random === secure) return generate(PasswordMode.PASSPHRASE, options, random)
        val o = options.normalized()
        val list = WordList.words
        val words = MutableList(o.words) { list[random.nextInt(list.size)] }
        if (o.capitalize) words.replaceAll { w -> w.replaceFirstChar { it.uppercaseChar() } }
        var bits = o.words * log2(list.size.toDouble())
        if (o.addNumber) {
            val at = random.nextInt(words.size)
            words[at] = words[at] + random.nextInt(100)
            bits += log2(100.0) + log2(words.size.toDouble())
        }
        return GeneratedPassword(words.joinToString(o.separator.text), bits, PasswordMode.PASSPHRASE)
    }

    /** [length] digits, never all the same nor a straight run (1234, 9876): those are tried first. */
    fun pin(length: Int, random: Random = secure): GeneratedPassword {
        if (random === secure) return generate(PasswordMode.PIN, PasswordOptions(pinLength = length), random)
        val n = length.coerceIn(MIN_PIN, MAX_PIN)
        var code: String
        do {
            code = buildString { repeat(n) { append(DIGITS[random.nextInt(10)]) } }
        } while (trivialPin(code))
        return GeneratedPassword(code, n * log2(10.0), PasswordMode.PIN)
    }

    fun trivialPin(code: String): Boolean {
        if (code.length < 2) return false
        val steps = code.zipWithNext { a, b -> b - a }.toSet()
        return steps.size == 1 && steps.first() in -1..1
    }

    private fun shuffle(chars: CharArray, random: Random) {
        for (i in chars.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val t = chars[i]
            chars[i] = chars[j]
            chars[j] = t
        }
    }

    // MARK: - Strength

    /** Rough strength of a password typed by the user: pool size × length, minus repeats, runs and known words. */
    fun check(password: String): Checked {
        val checked = passwordCheck(password)
        return Checked(bits = checked.bits, tips = checked.tips, common = checked.common)
    }

    /** How long a guesser needs on average for [bits] bits of chance, in French ("3 jours", "des siècles"). */
    fun crackTime(bits: Double): String = passwordCrackTime(bits)

    /** Bits shown to the user, rounded down ("128 bits"). */
    fun bitsText(bits: Double): String = "${bits.toInt()} bits"

    /** Most used passwords (French and worldwide lists), lowercase. */
    private val COMMON = setOf(
        "123456", "1234567", "12345678", "123456789", "1234567890", "000000", "111111", "123123", "654321",
        "password", "motdepasse", "azerty", "azertyuiop", "qwerty", "qwertyuiop", "soleil", "doudou", "loulou",
        "chouchou", "bonjour", "marseille", "nicolas", "camille", "jetaime", "iloveyou", "princesse",
        "football", "coucou", "chocolat", "admin", "welcome", "dragon", "monkey", "sunshine", "superman", "batman",
        "pokemon", "liverpool", "abc123", "letmein", "master", "secret", "toto", "test", "minecraft", "naruto",
        "chelsea", "arsenal", "psg", "paris", "france", "julien", "thomas", "marie", "nathalie", "anniversaire",
    )

    /** Keyboard rows people type as a "random" password. */
    private val KEYBOARD = setOf("azerty", "qwerty", "qsdfgh", "asdfgh", "wxcvbn", "zxcvbn", "uiop", "1234", "abcd")
}
