package com.powermaxv2.ytdownloader.core.course

import android.annotation.SuppressLint
import android.content.Context
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.voice.VoiceText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.File
import java.io.InputStream
import java.time.LocalDateTime

/**
 * The lesson as an A4 PDF with real text: title and facts, table of contents with links and page numbers, then each
 * moment with the time of its paragraphs in the margin, page numbers, bookmarks. Blocking.
 */
class CoursePdf(private val regular: () -> InputStream, private val bold: () -> InputStream, private val spare: () -> InputStream?) {
    class Made(val pages: Int, /** Characters none of the fonts can draw (emoji…), left out. */ val missing: Int)

    private enum class Face { REGULAR, BOLD }

    private class Style(val face: Face, val size: Float, val leading: Float, val grey: Int)

    /** One string at its place, from the top left of the page. */
    private class Piece(val x: Float, val y: Float, val text: String, val style: Style, val accent: Boolean = false)

    private class Sheet {
        val pieces = ArrayList<Piece>()

        /** y of the hairlines, across the text. */
        val rules = ArrayList<Float>()
    }

    /** Where a moment starts: page in the body and height on it. */
    private class Anchor(val page: Int, val y: Float)

    fun write(info: CourseInfo, moments: List<CourseMoment>, at: LocalDateTime, out: File, checkpoint: () -> Unit = {}): Made {
        PDDocument().use { doc ->
            val fonts = Fonts(doc)
            val summary = moments.size > 1
            val front = Flow(fonts)
            front.y = MARGIN + 8f
            front.line(tr("MES COURS EN TEXTE"), KICKER, accent = true)
            front.y += 6f
            front.block(info.title, TITLE)
            front.y += 4f
            front.block(CourseFiles.facts(info, CourseText.words(moments), at), FACTS)
            front.y += 8f
            front.rule()
            front.y += 8f
            front.block(CourseFiles.NOTICE, NOTE)
            front.y += 18f

            // A single moment follows the title; a table of contents gets the first page(s) for itself.
            val body = if (summary) Flow(fonts) else front
            val anchors = moments.mapIndexed { i, m ->
                checkpoint()
                body.moment(i, m, numbered = summary, first = i == 0)
            }
            val links = ArrayList<Triple<Int, Float, Int>>()
            if (summary) {
                front.need(60f)
                front.line(tr("Sommaire"), HEADING)
                front.y += 6f
                // Its length does not depend on the page numbers: laid out once to count, once to write.
                val probe = Flow(fonts, front.sheets.size, front.y)
                moments.indices.forEach { probe.entry(it, moments[it], "000") }
                val offset = probe.pageCount
                moments.forEachIndexed { i, m ->
                    val (page, top) = front.entry(i, m, "${offset + anchors[i].page + 1}")
                    links += Triple(page, top, i)
                }
            }
            val sheets = if (summary) front.sheets + body.sheets else front.sheets
            val offset = if (summary) front.sheets.size else 0
            val pages = sheets.map { PDPage(PDRectangle.A4).also(doc::addPage) }
            sheets.forEachIndexed { n, sheet ->
                checkpoint()
                draw(doc, fonts, pages[n], sheet, footer(fonts, info.title, n + 1, pages.size))
            }
            fun target(i: Int) = PDPageXYZDestination().apply {
                page = pages[offset + anchors[i].page]
                top = (PAGE_H - anchors[i].y + 12f).toInt()
                left = 0
                zoom = 0f
            }
            links.forEach { (page, top, i) ->
                pages[page].annotations.add(
                    PDAnnotationLink().apply {
                        action = PDActionGoTo().apply { destination = target(i) }
                        rectangle = PDRectangle(MARGIN, PAGE_H - top - ENTRY.leading, PAGE_W - 2 * MARGIN, ENTRY.leading)
                        borderStyle = PDBorderStyleDictionary().apply { width = 0f }
                    },
                )
            }
            if (summary) {
                val outline = PDDocumentOutline()
                moments.forEachIndexed { i, m -> outline.addLast(PDOutlineItem().apply { title = "${i + 1}. ${m.title}"; destination = target(i) }) }
                doc.documentCatalog.documentOutline = outline
            }
            doc.documentCatalog.language = "fr-FR"
            doc.documentInformation.apply {
                title = info.title
                creator = "Gulp"
            }
            doc.save(out)
            return Made(pages.size, fonts.missing.size)
        }
    }

    private fun footer(fonts: Fonts, title: String, page: Int, pages: Int): List<Piece> {
        val y = PAGE_H - 34f
        val number = tr("page {0} / {1}", page, pages)
        val room = PAGE_W - 2 * MARGIN - fonts.width(number, SMALL) - 20f
        var name = title
        while (name.length > 1 && fonts.width("$name…", SMALL) > room) name = name.dropLast(1)
        return listOf(
            Piece(MARGIN, y, if (name == title) name else name.trimEnd() + "…", SMALL),
            Piece(PAGE_W - MARGIN - fonts.width(number, SMALL), y, number, SMALL),
        )
    }

    private fun draw(doc: PDDocument, fonts: Fonts, page: PDPage, sheet: Sheet, footer: List<Piece>) {
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { s ->
            s.setLineWidth(0.6f)
            s.setStrokingColor(0.8f, 0.78f, 0.76f)
            (sheet.rules + (PAGE_H - 48f)).forEach { y ->
                s.moveTo(MARGIN, PAGE_H - y)
                s.lineTo(PAGE_W - MARGIN, PAGE_H - y)
                s.stroke()
            }
            (sheet.pieces + footer).forEach { p ->
                if (p.accent) s.setNonStrokingColor(0.85f, 0.18f, 0.12f) else (p.style.grey / 255f).let { s.setNonStrokingColor(it, it, it) }
                s.beginText()
                // y is the top of the line: the baseline sits about four fifths down the letters.
                s.newLineAtOffset(p.x, PAGE_H - p.y - p.style.size)
                fonts.runs(p.text, p.style.face).forEach { (font, text) ->
                    s.setFont(font, p.style.size)
                    s.showText(text)
                }
                s.endText()
            }
        }
    }

    /** Fills sheets from top to bottom. */
    private class Flow(private val fonts: Fonts, startPage: Int = 1, startY: Float = MARGIN) {
        val sheets = MutableList(startPage) { Sheet() }
        var y = startY
        val pageCount: Int get() = sheets.size

        fun need(height: Float) {
            if (y + height <= BOTTOM) return
            sheets += Sheet()
            y = MARGIN
        }

        fun rule() {
            sheets.last().rules += y
        }

        fun line(text: String, style: Style, x: Float = MARGIN, accent: Boolean = false) {
            need(style.leading)
            sheets.last().pieces += Piece(x, y, text, style, accent)
            y += style.leading
        }

        fun block(text: String, style: Style, x: Float = MARGIN) = fonts.wrap(text, style, PAGE_W - MARGIN - x).forEach { line(it, style, x) }

        fun moment(i: Int, m: CourseMoment, numbered: Boolean, first: Boolean): Anchor {
            if (!first) y += 18f
            val title = if (numbered) "${i + 1}. ${m.title}" else m.title
            val lines = fonts.wrap(title, HEADING, PAGE_W - 2 * MARGIN)
            // A heading never stays alone at the bottom of a page.
            need(lines.size * HEADING.leading + 8f + 3 * BODY.leading)
            val anchor = Anchor(sheets.size - 1, y)
            lines.forEach { line(it, HEADING) }
            y += 8f
            m.paragraphs.forEach { p ->
                val body = fonts.wrap(p.text, BODY, PAGE_W - 2 * MARGIN - GUTTER)
                need(BODY.leading * minOf(2, body.size))
                sheets.last().pieces += Piece(MARGIN, y + 2f, VoiceText.clock(p.startMs), SMALL)
                body.forEachIndexed { n, text ->
                    // Two lines at least go over to the next page.
                    if (n == body.size - 2) need(BODY.leading * 2)
                    line(text, BODY, MARGIN + GUTTER)
                }
                y += 7f
            }
            return anchor
        }

        /** A line of the table of contents: page (from 0) and top of the line. */
        fun entry(i: Int, m: CourseMoment, page: String): Pair<Int, Float> {
            need(ENTRY.leading)
            val number = "${i + 1}."
            val clock = VoiceText.clock(m.startMs)
            val pageX = PAGE_W - MARGIN - fonts.width(page, ENTRY)
            val clockX = PAGE_W - MARGIN - 40f - fonts.width(clock, SMALL)
            val titleX = MARGIN + 24f
            var title = m.title
            while (title.length > 1 && fonts.width("$title…", ENTRY) > clockX - titleX - 14f) title = title.dropLast(1)
            if (title != m.title) title = title.trimEnd() + "…"
            sheets.last().pieces += listOf(
                Piece(MARGIN, y, number, ENTRY),
                Piece(titleX, y, title, ENTRY),
                Piece(clockX, y + 2f, clock, SMALL),
                Piece(pageX, y, page, ENTRY),
            )
            val top = y
            y += ENTRY.leading
            return sheets.size - 1 to top
        }
    }

    /** The two fonts of the page, and a spare one for the letters they lack (Greek, Cyrillic…). */
    private inner class Fonts(doc: PDDocument) {
        private val main = mapOf(
            Face.REGULAR to regular().use { PDType0Font.load(doc, it, true) },
            Face.BOLD to bold().use { PDType0Font.load(doc, it, true) },
        )
        private val other: PDFont? = runCatching { spare()?.use { PDType0Font.load(doc, it, true) } }.getOrNull()

        /** Width per 1000 of each letter, by font; a letter a font lacks is null. */
        private val widths = HashMap<Pair<PDFont, Int>, Float?>()
        val missing = HashSet<Int>()

        private fun widthOf(font: PDFont, code: Int): Float? = widths.getOrPut(font to code) {
            runCatching { font.getStringWidth(String(Character.toChars(code))) }.getOrNull()
        }

        /** [text] cut into stretches of one font, without the characters no font has. */
        fun runs(text: String, face: Face): List<Pair<PDFont, String>> {
            val out = ArrayList<Pair<PDFont, StringBuilder>>()
            codes(text) { code ->
                val font = fontOf(code, face) ?: return@codes
                if (out.lastOrNull()?.first !== font) out += font to StringBuilder()
                out.last().second.appendCodePoint(code)
            }
            return out.map { it.first to it.second.toString() }
        }

        private fun fontOf(code: Int, face: Face): PDFont? {
            val font = main.getValue(face)
            if (widthOf(font, code) != null) return font
            if (other != null && widthOf(other, code) != null) return other
            missing += code
            return null
        }

        private inline fun codes(text: String, use: (Int) -> Unit) {
            var i = 0
            while (i < text.length) {
                val code = text.codePointAt(i)
                i += Character.charCount(code)
                use(if (Character.isWhitespace(code) || Character.isISOControl(code) || code == 0xA0 || code == 0x202F) ' '.code else code)
            }
        }

        fun width(text: String, style: Style): Float {
            var sum = 0f
            codes(text) { code -> fontOf(code, style.face)?.let { sum += widthOf(it, code) ?: 0f } }
            return sum / 1000f * style.size
        }

        /** [text] in lines of at most [max] points; a word longer than a line is cut. */
        fun wrap(text: String, style: Style, max: Float): List<String> = text.lines().flatMap { wrapLine(it, style, max) }.ifEmpty { listOf("") }

        private fun wrapLine(text: String, style: Style, max: Float): List<String> {
            val out = ArrayList<String>()
            val line = StringBuilder()
            var used = 0f
            val space = width(" ", style)
            text.split(' ', '\t').filter { it.isNotEmpty() }.forEach { word ->
                var rest = word
                var w = width(rest, style)
                if (line.isNotEmpty() && used + space + w > max) {
                    out += line.toString()
                    line.clear()
                    used = 0f
                }
                while (w > max && rest.length > 1) {
                    var n = rest.length
                    while (n > 1 && width(rest.take(n), style) > max) n = if (n > 200) n / 2 else n - 1
                    if (Character.isHighSurrogate(rest[n - 1]) && n > 1) n--
                    out += rest.take(n)
                    rest = rest.drop(n)
                    w = width(rest, style)
                }
                if (rest.isEmpty()) return@forEach
                if (line.isNotEmpty()) {
                    line.append(' ')
                    used += space
                }
                line.append(rest)
                used += w
            }
            if (line.isNotEmpty()) out += line.toString()
            return out
        }
    }

    companion object {
        private const val PAGE_W = 595.28f
        private const val PAGE_H = 841.89f
        private const val MARGIN = 56f
        private const val BOTTOM = PAGE_H - 62f

        /** Room for the times, left of the text. */
        private const val GUTTER = 44f

        private val KICKER = Style(Face.BOLD, 8.5f, 14f, 0)
        private val TITLE = Style(Face.BOLD, 26f, 31f, 25)
        private val FACTS = Style(Face.REGULAR, 11f, 16f, 90)
        private val NOTE = Style(Face.REGULAR, 9f, 13f, 120)
        private val HEADING = Style(Face.BOLD, 15f, 20f, 25)
        private val ENTRY = Style(Face.REGULAR, 11f, 20f, 40)
        private val BODY = Style(Face.REGULAR, 10.5f, 15.5f, 30)
        private val SMALL = Style(Face.REGULAR, 8f, 12f, 125)

        // A font is read as raw bytes: Android allows it, lint does not know.
        @SuppressLint("ResourceType")
        fun of(context: Context): CoursePdf {
            PDFBoxResourceLoader.init(context.applicationContext)
            return CoursePdf(
                { context.resources.openRawResource(R.font.bricolage_regular) },
                { context.resources.openRawResource(R.font.bricolage_extrabold) },
                { runCatching { context.assets.open("com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf") }.getOrNull() },
            )
        }
    }
}
