package com.powermaxv2.ytdownloader.core.dossier

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.TextPaint
import android.text.TextUtils
import com.powermaxv2.ytdownloader.core.blur.BlurOptions
import com.powermaxv2.ytdownloader.core.blur.BlurRender
import com.powermaxv2.ytdownloader.core.compress.JpegPdfWriter
import com.powermaxv2.ytdownloader.core.compress.PdfPlan
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinPage
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinPlan
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinSource
import com.powermaxv2.ytdownloader.core.pdfjoin.PdfAssembler
import com.powermaxv2.ytdownloader.core.scan.PageSize
import com.powermaxv2.ytdownloader.core.scan.Placement
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import com.powermaxv2.ytdownloader.core.scan.ScanGeometry
import com.powermaxv2.ytdownloader.core.scan.ScanImages
import com.powermaxv2.ytdownloader.core.scan.ScanPlan
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStamper
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStyle
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws a page of a private PDF copy, unturned, on white; the longest side is about the last argument. Blocking. */
typealias PdfDrawer = (File, Int, Int) -> Bitmap

/** Turns the pages of the draft into pictures: small ones for the screen, sharp ones for the PDF. Blocking. */
class DossierRender(private val fileOf: (String) -> File, private val drawPdf: PdfDrawer = ::drawPdfPage) {
    /** Page cropped, turned and cleaned, nothing hidden yet: at most [side] pixels long. */
    fun plain(page: DossierPage, side: Int): Bitmap {
        val file = fileOf(page.file)
        if (!file.isFile) throw ConversionError(tr("Une page a disparu : retire-la et ajoute-la à nouveau."))
        val source = if (page.pdf) {
            drawPdf(file, page.index, side)
        } else {
            // A small frame in a big photo needs more of the photo's pixels; 1.5 keeps the straightening crisp.
            val xs = page.quad.points.map { it.x }
            val ys = page.quad.points.map { it.y }
            val span = max(xs.max() - xs.min(), ys.max() - ys.min()).coerceIn(0.1f, 1f)
            Images.decode(file, (side * 1.5f / span).roundToInt().coerceIn(1, Images.MAX_SIDE))
        }
        if (page.pdf && page.rotation == 0) return source
        return try {
            ScanImages.render(source, page.quad, page.rotation, if (page.pdf) ScanFilter.ORIGINAL else page.filter, side)
        } finally {
            source.recycle()
        }
    }

    /** What will be seen of [page]: hidden zones painted over, then the [label] (if any) on top. */
    fun finished(page: DossierPage, label: String?, side: Int): Bitmap {
        val plain = plain(page, side)
        if (page.zones.isEmpty() && label == null) return plain
        val out = BlurRender.render(plain, page.zones, BlurOptions(effect = page.effect))
        plain.recycle()
        if (label != null) WatermarkStamper.paint(out, label, WatermarkStyle())
        return out
    }

    companion object {
        /** [PdfDrawer] of the phone. */
        fun drawPdfPage(file: File, index: Int, side: Int): Bitmap {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val renderer = try {
                    PdfRenderer(fd)
                } catch (e: Exception) {
                    throw ConversionError(tr("Ce PDF est illisible ou protégé."), e.toString())
                }
                renderer.use { r ->
                    r.openPage(index).use { p ->
                        val k = side.toFloat() / max(p.width, p.height).coerceAtLeast(1)
                        val w = max(1, (p.width * k).roundToInt())
                        val h = max(1, (p.height * k).roundToInt())
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        return bitmap
                    }
                }
            }
        }
    }
}

/** The PDF made: [pages] in all, [size] bytes against the limit, [redrawn] PDF pages that became pictures. */
data class MadeDossier(val file: File, val pages: Int, val verdict: WeightVerdict, val redrawn: Int)

/**
 * Puts the PDF together. Pages that must lose something (hidden zones, watermark) and photos are redrawn as JPEG
 * pages ([JpegPdfWriter]: only pixels, no text, no metadata); untouched PDF are copied by [PdfAssembler], text
 * still text. With a weight limit, lighter settings are tried in turn and the lightest result is kept.
 */
class DossierMaker(private val fileOf: (String) -> File, private val drawPdf: PdfDrawer = DossierRender::drawPdfPage) {
    private val render = DossierRender(fileOf, drawPdf)

    /** Works in [dir] (emptied by the caller) and names the result [name]. [onStep] gets 0..1 and a French line. */
    suspend fun make(draft: DossierDraft, dir: File, name: String, date: String, onStep: (Float, String) -> Unit): MadeDossier {
        val plan = DossierPlan.plan(draft)
        if (plan.isEmpty()) throw ConversionError(tr("Ajoute au moins une page."))
        val attempts = DossierPlan.attempts(draft.limit, hasCopies = plan.any { !it.flat })
        var best: File? = null
        var bestPlan = attempts.first()
        for ((i, attempt) in attempts.withIndex()) {
            val out = File(dir, "essai-$i.pdf")
            write(draft, plan, attempt, dir, out, date) { done, total ->
                if (i == 0) onStep(done.toFloat() / total, tr("Page {0} sur {1}", done, total)) else onStep(1f, tr("Allègement, essai {0} : page {1} sur {2}", i + 1, done, total))
            }
            val previous = best
            if (previous == null || out.length() < previous.length()) {
                previous?.delete()
                best = out
                bestPlan = attempt
            } else {
                out.delete()
            }
            if (WeightVerdict(draft.limit, best!!.length()).reached) break
        }
        coroutineContext.ensureActive()
        val made = File(dir, name)
        if (!best!!.renameTo(made)) throw ConversionError(tr("Impossible de préparer le PDF."))
        val redrawn = plan.count { it.page.pdf && (it.flat || !bestPlan.copyPdf) }
        return MadeDossier(made, DossierPlan.pageCount(draft), WeightVerdict(draft.limit, made.length()), redrawn)
    }

    private suspend fun write(
        draft: DossierDraft,
        plan: List<PlannedPage>,
        attempt: MakePlan,
        dir: File,
        out: File,
        date: String,
        onPage: (Int, Int) -> Unit,
    ) {
        val total = plan.size
        val label = DossierPlan.stampLabel(draft, date)
        val flatPages = plan.map { it.flat || !attempt.copyPdf }
        val flat = File(dir, "flat.pdf")
        var done = 0
        try {
            if (draft.cover || flatPages.any { it }) {
                JpegPdfWriter(flat.outputStream().buffered()).use { writer ->
                    if (draft.cover) writeCover(writer, draft, date, attempt.picture)
                    plan.forEachIndexed { i, planned ->
                        if (!flatPages[i]) return@forEachIndexed
                        coroutineContext.ensureActive()
                        writeFlat(writer, planned.page, label.takeIf { planned.piece.watermark }, attempt.picture)
                        onPage(++done, total)
                    }
                    writer.finish()
                }
            }
            coroutineContext.ensureActive()
            if (flatPages.all { it }) {
                if (!flat.renameTo(out)) throw ConversionError(tr("Impossible de préparer le PDF."))
                return
            }
            join(draft, plan, flatPages, flat, out, attempt.picture) { copied -> onPage(min(total, done + copied), total) }
        } finally {
            flat.delete()
        }
    }

    /** The redrawn pages (all in [flat], in order) and the copied ones, back in the order of the draft. */
    private suspend fun join(
        draft: DossierDraft,
        plan: List<PlannedPage>,
        flatPages: List<Boolean>,
        flat: File,
        out: File,
        picture: PdfPlan,
        onCopied: (Int) -> Unit,
    ) {
        val names = plan.filterIndexed { i, _ -> !flatPages[i] }.map { it.page.file }.distinct()
        fun source(file: File) = JoinSource(LocalFile(Uri.EMPTY, file.name, file.length(), "application/pdf"), true, file, 0)
        val sources = listOf(source(flat)) + names.map { source(fileOf(it)) }
        var flatIndex = 0
        var id = 0L
        val pages = ArrayList<JoinPage>()
        if (draft.cover) pages += JoinPage(id++, 0, flatIndex++, JoinPlan.A4_SHORT_PT, JoinPlan.A4_LONG_PT)
        plan.forEachIndexed { i, planned ->
            val page = planned.page
            pages += if (flatPages[i]) {
                JoinPage(id++, 0, flatIndex++, page.width, page.height)
            } else {
                JoinPage(id++, 1 + names.indexOf(page.file), page.index, page.width, page.height, page.rotation)
            }
        }
        PdfAssembler(sources) { page ->
            // A PDF Android draws but PdfBox cannot copy.
            drawPdf(sources[page.source].work, page.index, side(page.widthPt, page.heightPt, picture.dpi))
        }.use { it.write(pages, out) { n -> onCopied((0 until n).count { k -> pages[k].source != 0 }) } }
    }

    private fun writeFlat(writer: JpegPdfWriter, page: DossierPage, label: String?, picture: PdfPlan) {
        val place = place(page)
        val bitmap = render.finished(page, label, side(place.width, place.height, picture.dpi))
        try {
            val quality = picture.quality
            writer.addPage(
                ScanImages.jpeg(bitmap, quality), bitmap.width, bitmap.height,
                place.pageWidth, place.pageHeight, place.x, place.y, place.width, place.height,
            )
        } finally {
            bitmap.recycle()
        }
    }

    /** A PDF page keeps its size; a photo sits on an A4 page. */
    private fun place(page: DossierPage): Placement {
        val turned = page.rotation % 180 != 0
        if (page.pdf) {
            val w = if (turned) page.height else page.width
            val h = if (turned) page.width else page.height
            return Placement(w, h, 0f, 0f, w, h)
        }
        // Only the shape counts: bring it to a size where rounding does not show.
        val k = SHAPE_SIDE / max(page.width, page.height)
        val pw = (page.width * k).roundToInt().coerceAtLeast(1)
        val ph = (page.height * k).roundToInt().coerceAtLeast(1)
        val (w, h) = ScanGeometry.outputSize(page.quad, pw, ph, SHAPE_SIDE.toInt())
        val (rw, rh) = ScanGeometry.rotated(w, h, page.rotation)
        return ScanPlan.place(rw, rh, PageSize.A4)
    }

    private fun side(widthPt: Float, heightPt: Float, dpi: Int): Int =
        (max(widthPt, heightPt) / 72f * dpi).roundToInt().coerceIn(64, ScanGeometry.MAX_OUTPUT_SIDE)

    private fun writeCover(writer: JpegPdfWriter, draft: DossierDraft, date: String, picture: PdfPlan) {
        val w = PageSize.A4.widthPt
        val h = PageSize.A4.heightPt
        val k = max(COVER_DPI, picture.dpi) / 72f
        val bitmap = Bitmap.createBitmap((w * k).roundToInt(), (h * k).roundToInt(), Bitmap.Config.ARGB_8888)
        try {
            DossierCover.draw(bitmap, draft, date)
            writer.addPage(ScanImages.jpeg(bitmap, COVER_QUALITY), bitmap.width, bitmap.height, w, h)
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val SHAPE_SIDE = 2000f
        const val COVER_DPI = 110
        const val COVER_QUALITY = 82
    }
}

/** The optional first page: title, date, and the pieces with their page numbers. */
object DossierCover {
    fun draw(bitmap: Bitmap, draft: DossierDraft, date: String) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val k = bitmap.width / PageSize.A4.widthPt
        canvas.scale(k, k)
        val width = PageSize.A4.widthPt
        val left = 64f
        val right = width - 64f
        val ink = Color.rgb(28, 24, 22)
        val soft = Color.rgb(120, 112, 106)
        fun paint(size: Float, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val title = paint(32f, ink, true)
        val text = DossierPlan.coverTitle(draft)
        // A long title shrinks before it is cut.
        title.textSize = (32f * min(1f, (right - left) / title.measureText(text))).coerceAtLeast(18f)
        canvas.drawText(TextUtils.ellipsize(text, title, right - left, TextUtils.TruncateAt.END).toString(), left, 150f, title)
        val small = paint(13f, soft, false)
        val lines = DossierPlan.coverLines(draft)
        val pieces = if (lines.size > 1) tr("{0} pièces", lines.size) else tr("1 pièce")
        canvas.drawText("$pieces · ${DossierPlan.pagesText(draft.pages.size)} · $date", left, 176f, small)
        val rule = Paint().apply { color = ink }
        canvas.drawRect(left, 200f, right, 202f, rule)
        val hair = Paint().apply { color = Color.rgb(226, 220, 214) }
        val row = min(34f, 540f / lines.size.coerceAtLeast(1))
        val body = paint(min(15f, row * 0.55f), ink, false)
        val number = paint(body.textSize, soft, true)
        lines.forEachIndexed { i, line ->
            val base = 202f + row * (i + 1) - row * 0.32f
            canvas.drawText("${i + 1}", left, base, number)
            val page = "p. ${line.page}"
            val pageWidth = small.measureText(page)
            canvas.drawText(page, right - pageWidth, base, small)
            val room = right - left - 30f - pageWidth - 16f
            canvas.drawText(TextUtils.ellipsize(line.name, body, room, TextUtils.TruncateAt.END).toString(), left + 30f, base, body)
            canvas.drawRect(left, 202f + row * (i + 1), right, 202.6f + row * (i + 1), hair)
        }
    }
}
