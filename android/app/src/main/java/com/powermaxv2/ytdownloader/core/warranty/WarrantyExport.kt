package com.powermaxv2.ytdownloader.core.warranty

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.powermaxv2.ytdownloader.core.compress.JpegPdfWriter
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.min

/** The files made from the cards: a sheet as a picture or a PDF, and the archive of everything. Blocking. */
object WarrantyExport {
    private const val W = 1240
    private const val H = 1754
    private const val MARGIN = 96f

    /** One A4 page: what the card says, then its first picture. */
    fun sheet(w: Warranty, photo: File?): Bitmap {
        val page = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        canvas.drawColor(Color.WHITE)
        var y = MARGIN

        fun text(value: String, size: Float, color: Int, bold: Boolean = false, maxLines: Int = 2, gap: Float = 14f) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size
                this.color = color
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, (W - 2 * MARGIN).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(maxLines)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + gap
        }

        text(tr("TICKET ET GARANTIE"), 26f, GREY, bold = true)
        text(w.name, 62f, INK, bold = true, gap = 26f)
        lines(w).forEach { text(it, 34f, INK) }
        if (w.note.isNotBlank()) text(w.note, 30f, GREY, maxLines = 6)
        y += 16f
        canvas.drawLine(
            MARGIN, y, W - MARGIN, y,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = GREY
                strokeWidth = 3f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
            },
        )
        y += 36f
        val picture = photo?.takeIf { it.isFile }?.let { runCatching { Images.decode(it, 1600) }.getOrNull() } ?: return page
        val scale = min((W - 2 * MARGIN) / picture.width, (H - MARGIN - y) / picture.height)
        val pw = picture.width * scale
        val left = (W - pw) / 2
        canvas.drawBitmap(picture, null, RectF(left, y, left + pw, y + picture.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
        picture.recycle()
        return page
    }

    /** The facts of a card, one per line. */
    fun lines(w: Warranty): List<String> = listOfNotNull(
        w.store.takeIf { it.isNotBlank() }?.let { tr("Magasin : {0}", it) },
        tr("Acheté le {0}", WarrantyDates.long(w.purchase)),
        tr("Garantie : {0}, jusqu'au {1}", WarrantyDates.duration(w.months), WarrantyDates.long(w.end)),
        w.priceCents?.let { tr("Prix : {0}", Price.format(it)) },
    )

    fun picture(w: Warranty, photo: File?, dir: File): File {
        val out = File(dir, "${baseName(w)}.jpg")
        val page = sheet(w, photo)
        try {
            Images.encode(page, Target.JPG, 90, out)
        } finally {
            page.recycle()
        }
        return out
    }

    /** The sheet, then every picture full page (their JPEG goes in as is, nothing is lost). */
    fun pdf(w: Warranty, photos: List<File>, dir: File, checkpoint: () -> Unit): File {
        val out = File(dir, "${baseName(w)}.pdf")
        JpegPdfWriter(out.outputStream().buffered()).use { pdf ->
            val page = sheet(w, photos.firstOrNull())
            val first = ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            page.recycle()
            pdf.addPage(first.toByteArray(), W, H, A4_W, A4_H)
            photos.forEach { file ->
                checkpoint()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                val pw = bounds.outWidth
                val ph = bounds.outHeight
                if (pw <= 0 || ph <= 0) return@forEach
                val wide = pw > ph
                val sheetW = if (wide) A4_H else A4_W
                val sheetH = if (wide) A4_W else A4_H
                val scale = min((sheetW - 2 * PDF_MARGIN) / pw, (sheetH - 2 * PDF_MARGIN) / ph)
                val dw = pw * scale
                val dh = ph * scale
                pdf.addPage(file.readBytes(), pw, ph, sheetW, sheetH, (sheetW - dw) / 2, (sheetH - dh) / 2, dw, dh)
            }
            pdf.finish()
        }
        return out
    }

    /** Names of the pictures of [items] in the archive, by card id: "photos/001 Lave-linge 1.jpg". */
    fun archiveNames(items: List<Warranty>): Map<String, List<String>> = items.withIndex().associate { (i, w) ->
        val base = "${(i + 1).toString().padStart(3, '0')} ${SafeNames.sanitize(w.name, tr("objet")).take(60).trim()}"
        w.id to w.photos.indices.map { "photos/$base ${it + 1}.jpg" }
    }

    /** `garanties.csv` and the pictures; [photo] gives the file of a picture, skipped when it is gone. */
    fun zip(items: List<Warranty>, photo: (String) -> File, out: File, checkpoint: () -> Unit) {
        val names = archiveNames(items)
        val kept = items.associate { w -> w.id to w.photos.mapIndexedNotNull { i, p -> photo(p).takeIf { it.isFile }?.let { names.getValue(w.id)[i] to it } } }
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("garanties.csv"))
            zip.write(WarrantyCsv.write(items) { w -> kept.getValue(w.id).map { it.first } }.toByteArray())
            zip.closeEntry()
            // Pictures are already compressed.
            zip.setLevel(0)
            kept.values.flatten().forEach { (name, file) ->
                checkpoint()
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun baseName(w: Warranty) = tr("Garantie {0}", SafeNames.sanitize(w.name, tr("objet")).take(60).trim())

    private const val A4_W = 595f
    private const val A4_H = 842f
    private const val PDF_MARGIN = 24f
    private val INK = Color.rgb(0x2A, 0x0F, 0x0A)
    private val GREY = Color.rgb(0x7A, 0x60, 0x58)
}
