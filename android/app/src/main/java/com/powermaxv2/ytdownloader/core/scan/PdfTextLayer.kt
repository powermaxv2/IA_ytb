package com.powermaxv2.ytdownloader.core.scan

import com.tom_roush.harmony.awt.geom.AffineTransform
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import java.text.Normalizer
import kotlin.math.min

/**
 * Writes the words read into a scan's PDF, invisible and exactly over their picture, so any PDF reader can search,
 * select and copy them. The file is only added to at its end (an incremental update): its first bytes stay the
 * original PDF.
 */
object PdfTextLayer {
    /** Share of a word's box below the line the letters stand on, for a word with (or without) p, q, g… */
    private const val DESCENT = 0.21f
    private const val LOW_LETTERS = "gjpqyçQJ,;()[]{}|/@§"

    /**
     * [output] = [input] + the words of [pages] (one per page of the PDF, in order). False when there is no word to
     * write. PDFBoxResourceLoader must be ready. Throws [IOException] when the PDF is not one of the Scanner's.
     */
    fun write(input: File, output: File, pages: List<PageText>): Boolean {
        PDDocument.load(input, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            if (doc.numberOfPages != pages.size) throw IOException("${doc.numberOfPages} pages, ${pages.size} lues")
            val font = PDType1Font.HELVETICA
            var written = false
            pages.forEachIndexed { i, text ->
                if (text.words.isNotEmpty() && writePage(doc, doc.getPage(i), text, font)) written = true
            }
            if (!written) return false
            touch(doc.documentCatalog.cosObject)
            output.outputStream().buffered().use { doc.saveIncremental(it) }
        }
        return true
    }

    private fun writePage(doc: PDDocument, page: PDPage, text: PageText, font: PDFont): Boolean {
        val picture = pictureBox(page) ?: return false
        if (page.resources == null) page.resources = PDResources()
        // The Scanner's own page leaves its graphics state clean or not: reset before writing.
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { out ->
            out.beginText()
            out.setRenderingMode(RenderingMode.NEITHER)
            for (line in text.lines) for (word in line.words) {
                val shown = encodable(word.text, font)
                if (shown.isBlank()) continue
                val height = (word.bottom - word.top) * picture.height
                val width = (word.right - word.left) * picture.width
                val low = if (word.text.any { it in LOW_LETTERS }) DESCENT else 0f
                val natural = font.getStringWidth(shown) / 1000f * height
                if (natural <= 0f || height <= 0f) continue
                out.setFont(font, height)
                out.setHorizontalScaling(100f * width / natural)
                val x = picture.x + word.left * picture.width
                val y = picture.y + (1f - word.bottom + (word.bottom - word.top) * low) * picture.height
                out.setTextMatrix(Matrix(AffineTransform.getTranslateInstance(x.toDouble(), y.toDouble())))
                // The space keeps words apart in readers that copy the text as written.
                out.showText("$shown ")
            }
            out.endText()
        }
        touch(page.cosObject)
        touch(page.resources.cosObject)
        var parent = page.cosObject.getDictionaryObject(COSName.PARENT) as? COSDictionary
        var depth = 0
        while (parent != null && depth++ < 32) {
            touch(parent)
            parent = parent.getDictionaryObject(COSName.PARENT) as? COSDictionary
        }
        return true
    }

    private class Box(val x: Float, val y: Float, val width: Float, val height: Float)

    /** Where the page's only picture is: as [ScanPlan.place] put it, centred and as large as the page allows. */
    private fun pictureBox(page: PDPage): Box? {
        val names = page.resources?.xObjectNames?.toList().orEmpty()
        val image = names.singleOrNull()?.let { page.resources.cosObject.getCOSDictionary(COSName.XOBJECT)?.getDictionaryObject(it) } as? COSDictionary
            ?: return null
        val w = image.getInt(COSName.WIDTH)
        val h = image.getInt(COSName.HEIGHT)
        if (w <= 0 || h <= 0) return null
        val media = page.mediaBox
        val k = min(media.width / w, media.height / h)
        return Box(media.lowerLeftX + (media.width - w * k) / 2f, media.lowerLeftY + (media.height - h * k) / 2f, w * k, h * k)
    }

    private fun touch(dictionary: COSDictionary) {
        dictionary.isNeedToBeUpdated = true
    }

    /** [text] with only what the font can write: French letters, €, œ and « » all can; the rest loses its accent or goes. */
    internal fun encodable(text: String, font: PDFont): String = buildString {
        for (c in text) {
            val same = when (c) {
                '\u00A0', '\u202F', '\t' -> ' '
                '\u2010', '\u2011' -> '-'
                else -> c
            }
            if (writes(font, same.toString())) {
                append(same)
            } else {
                Normalizer.normalize(c.toString(), Normalizer.Form.NFKD).forEach { if (it.code < 128 && writes(font, it.toString())) append(it) }
            }
        }
    }

    private fun writes(font: PDFont, char: String): Boolean = runCatching { font.encode(char) }.isSuccess
}
