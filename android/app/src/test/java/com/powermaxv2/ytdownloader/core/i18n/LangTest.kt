package com.powermaxv2.ytdownloader.core.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** The catalogs hold every text of the code, with the same values in it. */
class LangTest {
    private val catalogs = Language.entries.mapNotNull { language ->
        language.catalog?.let { path -> language to Catalog.parse(File("src/main/assets/$path").readText()) }
    }

    private fun fill(template: String, vararg args: Any?) = Template.fill(template, args)

    @Test
    fun valuesTakeTheirPlace() {
        assertEquals("3 photos in Gulp", fill("{0} photo{1} in {2}", 3, "s", "Gulp"))
        assertEquals("Gulp: 3", fill("{1}: {0}", 3, "Gulp"))
        assertEquals("null", fill("{0}", null))
    }

    @Test
    fun otherBracesStay() {
        assertEquals("Merci {prénom} ! {} {7} {", fill("Merci {prénom} ! {} {7} {", "x"))
        // A value is never read as a template.
        assertEquals("{1} b", fill("{0} {1}", "{1}", "b"))
    }

    @Test
    fun aWordFollowsTheNumber() {
        val text = "{0} {1?men:man}"
        assertEquals("3 men", fill(text, 3, "s"))
        assertEquals("1 man", fill(text, 1, ""))
        assertEquals("views", fill("{0?views:view}", 0))
        assertEquals("view", fill("{0?views:view}", 1))
        assertEquals("status", fill("status{0?es:}", ""))
    }

    @Test
    fun thePhoneChoosesTheLanguage() {
        assertEquals(Language.FRENCH, Language.forPhone(Locale.CANADA_FRENCH))
        assertEquals(Language.SPANISH, Language.forPhone(Locale("es", "MX")))
        assertEquals(Language.ENGLISH, Language.forPhone(Locale.US))
        assertEquals(Language.ENGLISH, Language.forPhone(Locale.GERMANY))
    }

    @Test
    fun aCatalogIsReadLineByLine() {
        val read = Catalog.parse("Oui¦Yes\n\nsans traduction\n¦rien\nDeux\\nlignes¦Two\\nlines\nA¦B¦C\nFin¦End")
        assertEquals(mapOf("Oui" to "Yes", "Deux\nlignes" to "Two\nlines", "A" to "B¦C", "Fin" to "End"), read)
    }

    @Test
    fun theCatalogsHoldTheSameTexts() {
        val (english, spanish) = catalogs.map { it.second.keys }
        assertEquals(emptySet<String>(), (english - spanish) + (spanish - english))
    }

    @Test
    fun everyTextOfTheCodeIsTranslated() {
        val texts = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { file -> SourceTexts.of(file.readText()).map { it to file.name } }.toList()
        assertTrue(texts.size > 5_000)
        for ((language, catalog) in catalogs) {
            val missing = texts.filter { it.first !in catalog }.map { (text, file) -> "$file: $text" }
            assertTrue("Missing in ${language.catalog} (one line \"French¦translation\"):\n" + missing.joinToString("\n"), missing.isEmpty())
        }
    }

    @Test
    fun translationsUseOnlyTheValuesOfTheirText() {
        val value = Regex("\\{(\\d+)[?}]")
        val format = Regex("%[-,.\\d]*[a-z]")
        for ((language, catalog) in catalogs) catalog.forEach { (french, translated) ->
            val known = value.findAll(french).map { it.groupValues[1] }.toSet()
            assertTrue("${language.name}: $translated", value.findAll(translated).all { it.groupValues[1] in known })
            assertEquals("${language.name}: $translated", format.findAll(french).map { it.value }.toList(), format.findAll(translated).map { it.value }.toList())
        }
    }
}

/** The texts given to tr() and trAs() in a Kotlin source: literals, and literals joined by "+". */
private object SourceTexts {
    private val call = Regex("\\btr(As)?\\(\\s*(?=\")")

    fun of(source: String): List<String> = call.findAll(source).mapNotNull { match ->
        val (first, end) = literal(source, match.range.last + 1)
        if (match.groupValues[1].isEmpty()) return@mapNotNull joined(source, first, end)
        val next = Regex("\\s*,\\s*(?=\")").matchAt(source, end) ?: return@mapNotNull null
        "$first|" + literal(source, next.range.last + 1).first
    }.toList()

    private fun joined(source: String, first: String, end: Int): String {
        val text = StringBuilder(first)
        var at = end
        while (true) {
            val plus = Regex("\\s*\\+\\s*(?=\")").matchAt(source, at) ?: return text.toString()
            val (part, stop) = literal(source, plus.range.last + 1)
            text.append(part)
            at = stop
        }
    }

    /** The literal that opens at [start], unescaped, and where it stops. */
    private fun literal(source: String, start: Int): Pair<String, Int> {
        val text = StringBuilder()
        var i = start + 1
        while (source[i] != '"') {
            if (source[i] != '\\') {
                text.append(source[i++])
                continue
            }
            when (val c = source[i + 1]) {
                'n' -> text.append('\n')
                't' -> text.append('\t')
                'u' -> {
                    text.append(source.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 4
                }
                else -> text.append(c)
            }
            i += 2
        }
        return text.toString() to i + 1
    }
}
