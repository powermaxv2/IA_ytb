package com.powermaxv2.ytdownloader.core.i18n

import android.content.Context
import android.content.res.Configuration
import java.io.File
import java.io.InputStream
import java.util.Locale

/** The languages of Gulp. The texts are written in French in the code; [catalog] is the asset that translates them. */
enum class Language(/** In the language itself, for the settings. */ val label: String, val locale: Locale, val catalog: String?) {
    FRENCH("Français", Locale.FRANCE, null),
    ENGLISH("English", Locale.UK, "i18n/en.txt"),
    SPANISH("Español", Locale("es", "ES"), "i18n/es.txt"),
    ;

    companion object {
        /** Languages spoken where French, or Spanish, is read more easily than English. */
        private val readsFrench = setOf("fr", "ar", "br", "co", "oc", "lb", "ln", "mg", "wo")
        private val readsSpanish = setOf("es", "ca", "eu", "gl", "ast")

        /** The language of Gulp on a phone set to [locale]. */
        fun forPhone(locale: Locale): Language = when (locale.language) {
            in readsFrench -> FRENCH
            in readsSpanish -> SPANISH
            else -> ENGLISH
        }

        fun byName(name: String?): Language? = entries.firstOrNull { it.name == name }
    }
}

/**
 * The language in use. It is set once, before anything else runs ([App.attachBaseContext]): many texts live in enums and
 * tables that are read a single time, so changing it takes a restart of the process ([LanguageSwitch]).
 */
object Lang {
    @Volatile
    var current: Language = Language.FRENCH
        private set

    /** For the dates, the decimals and the letter case of what is shown. File names keep their own fixed formats. */
    val locale: Locale get() = current.locale

    val isFrench: Boolean get() = current == Language.FRENCH

    /** Between the units and the tenths: "1,5" or "1.5". */
    val decimal: String get() = if (current == Language.ENGLISH) "." else ","

    @Volatile
    private var texts: Map<String, String> = emptyMap()

    /** The language the unit tests ask for; never set on a phone. Many of them draw a screen without starting the App. */
    internal val forced: Language? = Language.byName(System.getProperty("gulp.lang"))

    init {
        forced?.let { language -> use(language) { File("src/main/assets/$it").inputStream() } }
    }

    /** Reads the texts of [language] from its catalog, given by [open]. */
    internal fun use(language: Language, open: (String) -> InputStream) {
        texts = language.catalog?.let { path -> Catalog.parse(open(path).use { it.readBytes() }.decodeToString()) }.orEmpty()
        current = language
    }

    internal fun find(key: String): String? = texts[key]

    /** [french] of a date pattern, or its English or Spanish counterpart. */
    fun pattern(french: String, english: String = french, spanish: String = french): String = when (current) {
        Language.FRENCH -> french
        Language.ENGLISH -> english
        Language.SPANISH -> spanish
    }

    /** [context] with the resources of the chosen language, for the few texts that Android reads itself (strings.xml). */
    fun wrap(context: Context): Context {
        if (context.resources.configuration.locales[0].language == locale.language) return context
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        return context.createConfigurationContext(configuration)
    }
}

/** The file of a language: one text per line, "French¦translation", with \n and \\ escaped. */
internal object Catalog {
    const val SEPARATOR = '¦'

    /** Read before the first screen shows: the file is decoded in one go, and only the texts themselves are copied out of it. */
    fun parse(file: String): Map<String, String> {
        val map = HashMap<String, String>(12_000)
        var start = 0
        while (start < file.length) {
            val end = file.indexOf('\n', start).let { if (it < 0) file.length else it }
            val cut = file.indexOf(SEPARATOR, start)
            if (cut in start + 1 until end) map[unescape(file.substring(start, cut))] = unescape(file.substring(cut + 1, end))
            start = end + 1
        }
        return map
    }

    private fun unescape(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c != '\\' || i == text.length) out.append(c) else out.append(if (text[i] == 'n') '\n' else text[i]).also { i++ }
        }
        return out.toString()
    }
}

/** [text], written in French, in the language in use; French when it is not translated. */
fun tr(text: String): String = if (Lang.isFrench) text else Lang.find(text) ?: text

/**
 * Same with values: "{0}" is the first of [args], "{1}" the second. A translation may also write "{1?men:man}": the first
 * word when the value means several (a plural "s", a number other than 1), the second one otherwise ("" or 1).
 */
fun tr(text: String, vararg args: Any?): String = Template.fill(tr(text), args)

/** [text] when the same French word has another meaning elsewhere: the catalogs hold it as "[meaning]|[text]". */
fun trAs(meaning: String, text: String): String = if (Lang.isFrench) text else Lang.find("$meaning|$text") ?: tr(text)

internal object Template {
    fun fill(template: String, args: Array<out Any?>): String {
        val out = StringBuilder(template.length + 16 * args.size)
        var i = 0
        while (i < template.length) {
            val open = template.indexOf('{', i)
            if (open < 0) break
            var end = open + 1
            while (end < template.length && template[end].isDigit()) end++
            val index = template.substring(open + 1, end).toIntOrNull()
            val close = when {
                index == null || index >= args.size || end == template.length -> -1
                template[end] == '}' -> end
                template[end] == '?' -> template.indexOf('}', end)
                else -> -1
            }
            // Any other brace is part of the text ("{prénom}" in the quick replies).
            if (close < 0) {
                out.append(template, i, open + 1)
                i = open + 1
                continue
            }
            out.append(template, i, open)
            val value = args[index!!]
            if (close == end) {
                out.append(value)
            } else {
                val choices = template.substring(end + 1, close)
                val several = value.toString().let { it.isNotEmpty() && it != "1" }
                out.append(if (several) choices.substringBefore(':') else choices.substringAfter(':', ""))
            }
            i = close + 1
        }
        return out.append(template, i, template.length).toString()
    }
}
