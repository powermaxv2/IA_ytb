package com.powermaxv2.ytdownloader.core.dossier

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

/** The PDF that comes out: order, weight, and above all nothing left of what was hidden. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class DossierMakerTest {
    private lateinit var dir: File
    private lateinit var out: File
    private val date = "23/12/2026"

    @Before fun setUp() {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())
        dir = Files.createTempDirectory("dossier").toFile()
        out = File(dir, "out").apply { mkdirs() }
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    /** PdfRenderer does not run on the JVM: a white page with a red number at the place [SECRET_ZONE] covers. */
    private val drawer: PdfDrawer = { _, _, side -> secretPicture((side * 0.707f).toInt(), side) }

    private fun maker(draw: PdfDrawer = drawer) = DossierMaker({ File(dir, it) }, draw)

    private fun secretPicture(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        b.eraseColor(Color.WHITE)
        Canvas(b).drawRect(w * 0.3f, h * 0.45f, w * 0.7f, h * 0.55f, Paint().apply { color = Color.RED })
    }

    /** A JPEG with a red secret in the middle, a thumbnail-free EXIF block with a name and a place. */
    private fun photo(name: String = "id.img"): File = File(dir, name).also { f ->
        f.outputStream().use { secretPicture(600, 800).compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(f.absolutePath).apply {
            setAttribute(ExifInterface.TAG_MAKE, "MARQUESECRETE")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "48/1,51/1,24/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            saveAttributes()
        }
    }

    /** Pages whose text is "<word> N". */
    private fun pdf(name: String, word: String, pages: Int): File = File(dir, name).also { f ->
        PDDocument().use { doc ->
            for (n in 1..pages) {
                val page = PDPage(PDRectangle(595f, 842f)).also(doc::addPage)
                PDPageContentStream(doc, page).use { c ->
                    c.beginText()
                    c.setFont(PDType1Font.HELVETICA, 18f)
                    c.newLineAtOffset(200f, 420f)
                    c.showText("$word $n")
                    c.endText()
                }
            }
            doc.documentInformation.author = "AUTEURSECRET"
            doc.save(f)
        }
    }

    private fun photoPage(file: String, vararg zones: BlurZone) = DossierPage(0, file, false, width = 600f, height = 800f, zones = zones.toList())

    private fun pdfPages(file: String, count: Int) = (0 until count).map { DossierPage(0, file, true, it, count, 595f, 842f) }

    /** One piece per list, without watermark or cover. */
    private fun draft(vararg pieces: List<DossierPage>): DossierDraft {
        var d = DossierDraft(DossierKind.OTHER, pieces.indices.map { DossierPiece(it + 1L, "Pièce ${it + 1}") }, cover = false)
        pieces.forEachIndexed { i, pages -> d = DossierPlan.addPages(d, i + 1L, pages) }
        return d
    }

    private fun make(d: DossierDraft, draw: PdfDrawer = drawer): MadeDossier = runBlocking { maker(draw).make(d, out, "Dossier.pdf", date) { _, _ -> } }

    private fun text(doc: PDDocument, page: Int) = PDFTextStripper().apply {
        startPage = page
        endPage = page
    }.getText(doc).trim()

    private fun pictures(page: PDPage): List<Bitmap> =
        page.resources.xObjectNames.mapNotNull { page.resources.getXObject(it) as? PDImageXObject }.map { it.image }

    /** Every byte of the file, the packed streams unpacked too. */
    private fun everything(file: File): String {
        val all = StringBuilder(file.readBytes().toString(Charsets.ISO_8859_1))
        PDDocument.load(file).use { doc ->
            doc.document.objects.forEach { o ->
                (o.getObject() as? COSStream)?.let { s -> runCatching { all.append(s.createInputStream().readBytes().toString(Charsets.ISO_8859_1)) } }
            }
        }
        return all.toString()
    }

    private fun reds(b: Bitmap): Int = (0 until b.height step 3).sumOf { y ->
        (0 until b.width step 3).count { x -> b.getPixel(x, y).let { Color.red(it) > 120 && Color.green(it) < 90 && Color.blue(it) < 90 } }
    }

    @Test fun aHiddenNumberIsGoneFromAPhotoWithItsMetadata() {
        val source = photo()
        assertTrue(source.readBytes().toString(Charsets.ISO_8859_1).contains("MARQUESECRETE"))
        // Without a zone the red number is there: the check below can fail.
        PDDocument.load(make(draft(listOf(photoPage("id.img")))).file).use { assertTrue(reds(pictures(it.getPage(0)).single()) > 100) }

        val made = make(draft(listOf(photoPage("id.img", SECRET_ZONE))))
        PDDocument.load(made.file).use { doc ->
            val picture = pictures(doc.getPage(0)).single()
            assertEquals(0, reds(picture))
            val middle = picture.getPixel(picture.width / 2, picture.height / 2)
            assertTrue("noir : ${Integer.toHexString(middle)}", Color.red(middle) < 40 && Color.green(middle) < 40 && Color.blue(middle) < 40)
            assertTrue(Color.red(picture.getPixel(picture.width / 2, picture.height / 8)) > 240)
        }
        val bytes = everything(made.file)
        listOf("MARQUESECRETE", "Exif", "GPS").forEach { assertFalse(it, bytes.contains(it)) }
    }

    @Test fun aHiddenPdfPageTakesItsTextAndItsNeighboursWithIt() {
        pdf("paie.pdf", "NUMSECRET", 2)
        assertTrue(everything(File(dir, "paie.pdf")).contains("NUMSECRET"))
        val pages = pdfPages("paie.pdf", 2).toMutableList().also { it[0] = it[0].copy(zones = listOf(SECRET_ZONE)) }
        // Another, untouched PDF is in the same result: it is copied, the first one is not.
        pdf("bail.pdf", "Bail", 1)
        val made = make(draft(pages, pdfPages("bail.pdf", 1)))
        assertEquals(2, made.redrawn)
        PDDocument.load(made.file).use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals("", text(doc, 1))
            assertEquals("", text(doc, 2))
            assertEquals("Bail 1", text(doc, 3))
            assertEquals(0, reds(pictures(doc.getPage(0)).single()))
            assertTrue(doc.getPage(0).annotations.isEmpty())
        }
        val bytes = everything(made.file)
        listOf("NUMSECRET", "AUTEURSECRET").forEach { assertFalse(it, bytes.contains(it)) }
    }

    @Test fun aTurnedPageIsHiddenAtTheRightPlace() {
        photo()
        val turned = DossierPlan.rotate(photoPage("id.img", SECRET_ZONE))
        PDDocument.load(make(draft(listOf(turned))).file).use { doc ->
            assertEquals(0, reds(pictures(doc.getPage(0)).single()))
            // The sheet is now wider than tall.
            assertTrue(doc.getPage(0).mediaBox.width > doc.getPage(0).mediaBox.height)
        }
        pdf("p.pdf", "Mot", 1)
        val page = DossierPlan.rotate(pdfPages("p.pdf", 1).single().copy(zones = listOf(SECRET_ZONE)))
        PDDocument.load(make(draft(listOf(page))).file).use { doc ->
            assertEquals(0, reds(pictures(doc.getPage(0)).single()))
            assertEquals(842f, doc.getPage(0).mediaBox.width, 0.5f)
        }
    }

    @Test fun pagesFollowTheOrderOfThePieces() {
        photo()
        pdf("a.pdf", "Alpha", 2)
        pdf("b.pdf", "Beta", 1)
        val base = draft(pdfPages("a.pdf", 2), listOf(photoPage("id.img")), pdfPages("b.pdf", 1)).copy(cover = true)
        val moved = DossierPlan.movePiece(base, 3, -2)
        val d = DossierPlan.movePage(moved, moved.pieces[1].pages[1].id, -1)
        val made = make(d)
        assertEquals(5, made.pages)
        assertEquals(0, made.redrawn)
        PDDocument.load(made.file).use { doc ->
            assertEquals(listOf("", "Beta 1", "Alpha 2", "Alpha 1", ""), (1..5).map { text(doc, it) })
            assertEquals(1, pictures(doc.getPage(0)).size)
            assertEquals(1, pictures(doc.getPage(4)).size)
        }
        assertEquals("Dossier.pdf", made.file.name)
        assertEquals(listOf("Dossier.pdf"), out.list()!!.toList())
    }

    @Test fun aWatermarkIsPartOfThePicture() {
        pdf("id.pdf", "Identite", 1)
        val d = draft(pdfPages("id.pdf", 1)).let { d -> DossierPlan.editPiece(d, 1) { it.copy(watermark = true) } }
        val white: PdfDrawer = { _, _, side -> Bitmap.createBitmap((side * 0.707f).toInt(), side, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) } }
        PDDocument.load(make(d, white).file).use { doc ->
            assertEquals("", text(doc, 1))
            val picture = pictures(doc.getPage(0)).single()
            val inked = (0 until picture.height step 4).sumOf { y -> (0 until picture.width step 4).count { x -> Color.red(picture.getPixel(x, y)) < 225 } }
            assertTrue("$inked", inked > 200)
        }
    }

    /** Noise does not compress: the worst photo there is. */
    private fun noise(name: String) {
        val random = Random(7)
        val b = Bitmap.createBitmap(IntArray(1600 * 2200) { random.nextInt() or (0xFF shl 24) }, 1600, 2200, Bitmap.Config.ARGB_8888)
        File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }

    @Test fun theLimitIsReachedOrSaidNotToBe() {
        noise("n.img")
        val free = make(draft(listOf(photoPage("n.img"))))
        assertTrue(free.verdict.reached)
        val one = make(draft(listOf(photoPage("n.img"))).copy(limit = WeightLimit.MB2))
        assertTrue(one.verdict.reached && one.file.length() <= 2_000_000)
        val many = make(draft(List(20) { photoPage("n.img") }).copy(limit = WeightLimit.MB2))
        assertEquals(many.file.length(), many.verdict.size)
        assertFalse("${many.verdict.size}", many.verdict.reached)
        // Kept: the lightest try, still complete.
        assertTrue(many.verdict.size < 20 * free.verdict.size / 2)
        PDDocument.load(many.file).use { assertEquals(20, it.numberOfPages) }
    }

    @Test fun nothingIsLeftBehindWhenStoppedOrBroken() {
        photo()
        val pages = List(3) { photoPage("id.img") }
        var seen = 0
        val stopped = runCatching {
            runBlocking { maker().make(draft(pages), out, "x.pdf", date) { _, _ -> if (++seen == 2) throw CancellationException("stop") } }
        }
        assertTrue(stopped.exceptionOrNull() is CancellationException)
        assertFalse(File(out, "x.pdf").exists())
        assertFalse(File(out, "flat.pdf").exists())
        val lost = runCatching { make(draft(listOf(photoPage("absent.img")))) }
        assertTrue(lost.exceptionOrNull() is ConversionError)
        assertTrue(runCatching { make(draft(emptyList())) }.exceptionOrNull() is ConversionError)
    }

    private companion object {
        val SECRET_ZONE = BlurZone(1, 0.27f, 0.42f, 0.46f, 0.16f)
    }
}
