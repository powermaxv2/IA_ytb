package com.powermaxv2.ytdownloader.core.shop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.qr.QrCodec
import com.powermaxv2.ytdownloader.core.qr.QrMatrix
import java.io.File
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/** Letters of a sheet. */
class ShopFonts(val title: Typeface, val bold: Typeface, val text: Typeface) {
    companion object {
        fun of(context: Context, style: ShopStyle): ShopFonts {
            fun font(id: Int) = runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: Typeface.DEFAULT_BOLD
            return when (style) {
                ShopStyle.BLOCK -> ShopFonts(font(R.font.archivo_black), font(R.font.bricolage_semibold), font(R.font.bricolage_regular))
                ShopStyle.FRAME -> ShopFonts(font(R.font.bricolage_extrabold), font(R.font.bricolage_semibold), font(R.font.bricolage_regular))
                ShopStyle.CHALK -> font(R.font.patrick_hand).let { ShopFonts(it, it, it) }
            }
        }
    }
}

/** A poster or a menu laid out on A4 pages, drawn the same way on screen, in a picture and in the PDF. */
class ShopSheet internal constructor(val pages: Int, private val paint: (Canvas, Int) -> Unit) {
    /** Draws page [page] (from 0) on a [W] × [H] canvas. */
    fun draw(canvas: Canvas, page: Int) = paint(canvas, page)

    fun bitmap(page: Int, width: Int): Bitmap {
        val scale = width / W
        val bitmap = Bitmap.createBitmap(width, (H * scale).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { scale(scale, scale) }.let { draw(it, page) }
        return bitmap
    }

    fun writePdf(out: File) = out.outputStream().buffered().use(::writePdf)

    fun writePdf(out: OutputStream) {
        val doc = PdfDocument()
        try {
            repeat(pages) { i ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), i + 1).create())
                draw(page.canvas, i)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    companion object {
        /** A4 in points. */
        const val W = 595f
        const val H = 842f
    }
}

/** Lays out the sheets of a [shop] with the [fonts] of its style. */
class ShopPrint(private val shop: Shop, private val fonts: ShopFonts) {
    private val style = shop.style
    private val main = shop.color.argb
    private val chalk = style == ShopStyle.CHALK
    private val background = if (chalk) SLATE else WHITE
    private val ink = if (chalk) 0xFFF6F4EC.toInt() else 0xFF1B1715.toInt()
    private val soft = if (chalk) 0xFFC9CFC8.toInt() else 0xFF6A615C.toInt()

    /** The shop's colour, lightened to show on the slate. */
    private val accent = if (chalk) ColorUtils.blendARGB(main, WHITE, 0.62f) else main
    private val ready = shop.ready
    private val code: QrMatrix? = ready?.takeIf { it.qrFits }?.let { QrCodec.encode(it.link) }
    private val name = shop.name.trim().ifEmpty { tr("Ma boutique") }

    fun sheet(doc: ShopDoc): ShopSheet = if (doc == ShopDoc.POSTER) poster() else menu()

    // MARK: - Poster

    private fun poster(): ShopSheet = ShopSheet(1) { canvas, _ ->
        canvas.drawColor(background)
        val header = buildList {
            add(fit(name, fonts.title, 82f, 34f, if (style == ShopStyle.BLOCK) 0xFFFFFFFF.toInt() else accent, TEXT_W, 2))
            if (shop.trade.isNotBlank()) add(fit(shop.trade.trim(), fonts.bold, 27f, 17f, if (style == ShopStyle.BLOCK) 0xFFFFFFFF.toInt() else soft, TEXT_W, 2))
        }
        val top: Float
        if (style == ShopStyle.BLOCK) {
            canvas.drawRect(0f, 0f, W, BLOCK_H, fill(main))
            // Scalloped edge, like the awning of a shop.
            val n = 9
            val step = W / n
            repeat(n) { canvas.drawCircle(step * (it + 0.5f), BLOCK_H, step / 2, fill(main)) }
            val height = header.sumOf { it.height.toDouble() }.toFloat() + 12f * (header.size - 1)
            var y = (BLOCK_H + 14f - height) / 2
            header.forEach { it.draw(canvas, (W - TEXT_W) / 2, y); y += it.height + 12f }
            top = BLOCK_H + step / 2 + 6f
        } else {
            border(canvas)
            top = 58f
        }
        val bottom = H - if (style == ShopStyle.BLOCK) 34f else 58f

        // What does not stretch, then the code with the room left.
        val blocks = ArrayList<Text?>()
        if (style != ShopStyle.BLOCK) blocks += header
        if (ready != null) {
            blocks += fit(shop.call.poster, fonts.title, 32f, 20f, ink, TEXT_W, 2)
            if (code != null) blocks += null
            blocks += fit(shop.phone, fonts.title, 34f, 20f, accent, TEXT_W, 1)
        }
        val large = if (ready == null) 1.35f else 1f
        shop.hours.trim().takeIf { it.isNotEmpty() }?.let { blocks += fit(it, fonts.bold, 19f * large, 11f, ink, TEXT_W, 9) }
        shop.address.trim().takeIf { it.isNotEmpty() }?.let { blocks += fit(it, fonts.text, 17f * large, 11f, soft, TEXT_W, 4) }
        val fixed = blocks.sumOf { (it?.height ?: 0).toDouble() }.toFloat()
        val room = bottom - top - fixed - MIN_GAP * (blocks.size + 1)
        val side = if (null in blocks) min(room, 300f).coerceAtLeast(120f) else 0f
        val gap = ((bottom - top - fixed - side) / (blocks.size + 1)).coerceIn(4f, 46f)
        var y = top + (bottom - top - fixed - side - gap * (blocks.size - 1)) / 2
        blocks.forEach { block ->
            if (block == null) {
                qr(canvas, W / 2 - side / 2, y, side)
                y += side + gap
            } else {
                block.draw(canvas, (W - TEXT_W) / 2, y)
                y += block.height + gap
            }
        }
    }

    // MARK: - Menu

    /** One line of the menu once measured: [before] is the space above it, dropped at the top of a column. */
    private class Line(val before: Float, val height: Float, val heading: Boolean, val draw: (Canvas, Float, Float) -> Unit)

    /** Pages → columns → lines. */
    private fun flow(lines: List<Line>, columns: Int, firstH: Float, nextH: Float): List<List<List<Line>>> {
        val cols = ArrayList<ArrayList<Line>>().apply { add(ArrayList()) }
        var used = 0f
        fun room() = if (cols.size <= columns) firstH else nextH
        lines.forEachIndexed { i, line ->
            // A heading keeps its first item with it.
            val next = lines.getOrNull(i + 1)?.takeIf { line.heading }
            val before = if (cols.last().isEmpty()) 0f else line.before
            if (cols.last().isNotEmpty() && used + before + line.height + (next?.let { it.before + it.height } ?: 0f) > room()) {
                cols += ArrayList<Line>()
                used = 0f
            }
            used += (if (cols.last().isEmpty()) 0f else line.before) + line.height
            cols.last() += line
        }
        return cols.chunked(columns)
    }

    private fun menu(): ShopSheet {
        val sections = shop.sections
        val side = if (style == ShopStyle.BLOCK) 44f else 58f
        val width = W - 2 * side
        val title = fit(name, fonts.title, 46f, 26f, if (style == ShopStyle.BLOCK) 0xFFFFFFFF.toInt() else accent, width, 1)
        val trade = shop.trade.trim().takeIf { it.isNotEmpty() }?.let { fit(it, fonts.bold, 17f, 12f, if (style == ShopStyle.BLOCK) 0xFFFFFFFF.toInt() else soft, width, 1) }
        val headTop = if (style == ShopStyle.BLOCK) 26f else 52f
        val headH = title.height + (trade?.height ?: 0)
        val first = headTop + headH + if (style == ShopStyle.BLOCK) 54f else 34f
        val next = if (style == ShopStyle.BLOCK) 74f else 84f
        val footTop = H - (if (style == ShopStyle.BLOCK) 28f else 54f) - FOOT_H
        val hasFoot = ready != null || shop.address.isNotBlank()
        val bottom = if (hasFoot) footTop - 16f else H - 60f

        // The largest letters with which everything holds on one page; past that, more pages.
        var columns = 1
        var scale = 1f
        var pages: List<List<List<Line>>> = emptyList()
        for ((c, s) in listOf(1 to 1.6f, 1 to 1.4f, 1 to 1.2f, 1 to 1.05f, 2 to 1.05f, 2 to 0.95f, 2 to 0.85f)) {
            columns = c
            scale = s
            pages = flow(lines(sections, s, colW(width, c)), c, bottom - first, bottom - next)
            if (pages.size == 1) break
        }
        if (columns == 2 && pages.size == 1) {
            // Both columns end at about the same height.
            val lines = lines(sections, scale, colW(width, 2))
            var h = lines.sumOf { (it.before + it.height).toDouble() }.toFloat() / 2
            while (h < bottom - first && flow(lines, 2, h, h).size > 1) h += 6f
            pages = flow(lines, 2, min(h, bottom - first), bottom - next)
        }
        val layout = pages
        val col = colW(width, columns)
        return ShopSheet(max(1, layout.size)) { canvas, page ->
            canvas.drawColor(background)
            if (style != ShopStyle.BLOCK) border(canvas)
            val top: Float
            if (page == 0) {
                if (style == ShopStyle.BLOCK) {
                    val edge = first - 30f
                    canvas.drawRect(0f, 0f, W, edge, fill(main))
                    repeat(15) { canvas.drawCircle(W / 15 * (it + 0.5f), edge, W / 30, fill(main)) }
                } else {
                    canvas.drawLine(W / 2 - 40f, first - 17f, W / 2 + 40f, first - 17f, stroke(accent, 2f))
                }
                title.draw(canvas, side, headTop)
                trade?.draw(canvas, side, headTop + title.height)
                top = first
            } else {
                fit(tr("{0}, suite", name), fonts.bold, 15f, 11f, soft, width, 1).draw(canvas, side, next - 32f)
                top = next
            }
            val columnsHere = layout.getOrElse(page) { emptyList() }
            val tallest = columnsHere.maxOfOrNull { c -> c.withIndex().sumOf { (i, l) -> (l.height + if (i == 0) 0f else l.before).toDouble() } }?.toFloat() ?: 0f
            val start = top + ((bottom - top - tallest) * 0.35f).coerceIn(0f, 70f)
            columnsHere.forEachIndexed { i, lines ->
                val x = side + i * (col + GUTTER)
                var y = start
                lines.forEachIndexed { n, line ->
                    if (n > 0) y += line.before
                    line.draw(canvas, x, y)
                    y += line.height
                }
            }
            if (hasFoot) foot(canvas, side, footTop, width)
        }
    }

    private fun colW(width: Float, columns: Int) = (width - GUTTER * (columns - 1)) / columns

    private fun lines(sections: List<MenuSection>, scale: Float, width: Float): List<Line> = buildList {
        val size = 14f * scale
        sections.forEach { section ->
            section.title?.let { title ->
                val text = Text(title, paint(fonts.title, size * 1.35f, accent), width, Layout.Alignment.ALIGN_NORMAL, 2)
                add(Line(20f * scale, text.height + 5f * scale, true) { c, x, y -> text.draw(c, x, y) })
            }
            section.items.forEach { item ->
                val pricePaint = paint(fonts.bold, size, accent)
                val priceW = item.price?.let(pricePaint::measureText) ?: 0f
                val label = Text(item.name, paint(fonts.bold, size, ink), width - priceW - if (priceW > 0) 14f else 0f, Layout.Alignment.ALIGN_NORMAL, 3)
                val detail = item.detail?.let { Text(it, paint(fonts.text, size * 0.82f, soft), width - priceW, Layout.Alignment.ALIGN_NORMAL, 3) }
                add(
                    Line(7f * scale, (label.height + (detail?.height ?: 0)).toFloat(), false) { c, x, y ->
                        label.draw(c, x, y)
                        if (item.price != null) {
                            // The price sits on the last line of the name, after a row of dots.
                            val base = y + label.lastBaseline
                            c.drawText(item.price, x + width - priceW, base, pricePaint)
                            val dots = fill(ColorUtils.setAlphaComponent(soft, 120))
                            var at = x + label.lastWidth + 6f
                            while (at < x + width - priceW - 5f) {
                                c.drawCircle(at, base - 1f, 0.8f * scale, dots)
                                at += 5f * scale
                            }
                        }
                        detail?.draw(c, x, y + label.height)
                    },
                )
            }
        }
    }

    /** Bottom of the menu: the code to order, the number and the address. */
    private fun foot(canvas: Canvas, x: Float, y: Float, width: Float) {
        canvas.drawLine(x, y - 6f, x + width, y - 6f, stroke(accent, 1.2f))
        var left = x
        if (code != null) {
            qr(canvas, x, y + 2f, FOOT_H - 2f)
            left += FOOT_H + 14f
        }
        val room = x + width - left
        val texts = listOfNotNull(
            ready?.let { fit(shop.call.poster, fonts.bold, 14f, 10f, ink, room, 1, Layout.Alignment.ALIGN_NORMAL) },
            ready?.let { fit(shop.phone, fonts.title, 19f, 12f, accent, room, 1, Layout.Alignment.ALIGN_NORMAL) },
            shop.address.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }
                ?.let { fit(it, fonts.text, 11f, 8f, soft, room, 2, Layout.Alignment.ALIGN_NORMAL) },
        )
        var top = y + (FOOT_H - texts.sumOf { it.height.toDouble() }.toFloat()) / 2
        texts.forEach { it.draw(canvas, left, top); top += it.height }
    }

    // MARK: - Pieces

    private fun border(canvas: Canvas) {
        if (chalk) {
            // The wooden frame of the slate.
            canvas.drawRect(RectF(9f, 9f, W - 9f, H - 9f), stroke(0xFF9A6B3F.toInt(), 18f))
            canvas.drawRect(RectF(20f, 20f, W - 20f, H - 20f), stroke(0xFF6F4A29.toInt(), 3f))
        } else {
            canvas.drawRoundRect(RectF(22f, 22f, W - 22f, H - 22f), 20f, 20f, stroke(main, 5f))
            canvas.drawRoundRect(RectF(31f, 31f, W - 31f, H - 31f), 13f, 13f, stroke(main, 1.2f))
        }
    }

    /** The code in the shop's colour on a white card, with its initial in the middle when the code allows it. */
    private fun qr(canvas: Canvas, x: Float, y: Float, side: Float) {
        val matrix = code ?: return
        canvas.drawRoundRect(RectF(x, y, x + side, y + side), side * 0.06f, side * 0.06f, fill(WHITE))
        // Four empty modules all around: a scanner needs them.
        val cell = side / (matrix.size + 8)
        val o = cell * 4
        val dark = fill(main)
        // Without smoothing, no white hairline shows between two modules.
        dark.isAntiAlias = false
        val hole = matrix.logoSpan()?.takeIf { initial != null }
        for (row in 0 until matrix.size) {
            var col = 0
            while (col < matrix.size) {
                fun on(c: Int) = matrix[c, row] && !(hole != null && c in hole && row in hole)
                if (!on(col)) {
                    col++
                    continue
                }
                var end = col
                while (end < matrix.size && on(end)) end++
                canvas.drawRect(x + o + col * cell, y + o + row * cell, x + o + end * cell, y + o + (row + 1) * cell, dark)
                col = end
            }
        }
        if (hole != null && initial != null) {
            val from = o + hole.first * cell + cell * 0.6f
            val to = o + (hole.last + 1) * cell - cell * 0.6f
            canvas.drawRoundRect(RectF(x + from, y + from, x + to, y + to), (to - from) * 0.28f, (to - from) * 0.28f, fill(main))
            val letter = paint(fonts.title, (to - from) * 0.66f, WHITE).apply { textAlign = Paint.Align.CENTER }
            val middle = (from + to) / 2
            canvas.drawText(initial, x + middle, y + middle - (letter.ascent() + letter.descent()) / 2, letter)
        }
    }

    private val initial: String? = shop.name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase()

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun stroke(color: Int, width: Float) = fill(color).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
    }

    private fun paint(face: Typeface, size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        // The handwriting is small for its size.
        textSize = if (chalk) size * 1.18f else size
        this.color = color
    }

    /** [text] in the largest size from [max] down to [min] that holds in [lines] lines without cutting a word. */
    private fun fit(text: String, face: Typeface, max: Float, min: Float, color: Int, width: Float, lines: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER): Text {
        var size = max
        while (true) {
            val paint = paint(face, size, color)
            val whole = text.split(' ', '\n').all { paint.measureText(it) <= width }
            val made = Text(text, paint, width, align, lines)
            if (size <= min || (whole && !made.cut)) return made
            size = (size - 1.5f).coerceAtLeast(min)
        }
    }

    private class Text(text: String, paint: TextPaint, width: Float, align: Layout.Alignment, lines: Int) {
        private val layout: StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(align)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()
        val height: Int get() = layout.height
        val cut: Boolean = layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0
        val lastBaseline: Float get() = layout.getLineBaseline(layout.lineCount - 1).toFloat()
        val lastWidth: Float get() = layout.getLineWidth(layout.lineCount - 1)

        fun draw(canvas: Canvas, x: Float, y: Float) {
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private companion object {
        const val W = ShopSheet.W
        const val H = ShopSheet.H
        const val TEXT_W = 470f
        const val BLOCK_H = 230f
        const val MIN_GAP = 13f
        const val GUTTER = 30f
        const val FOOT_H = 96f
        const val WHITE = 0xFFFFFFFF.toInt()
        const val SLATE = 0xFF26312D.toInt()
    }
}
