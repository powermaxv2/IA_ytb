package com.powermaxv2.ytdownloader.core.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.powermaxv2.ytdownloader.core.compress.JpegPdfWriter
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class ScanTextTest {
    @get:Rule val folder = TemporaryFolder()

    private fun scan(id: String, name: String, vararg pages: String, date: Long = 0) = IndexedScan(id, "content://x/$id", name, date, pages.toList())

    @Test fun searchForgivesAccentsCapitalsAndCutWords() {
        val scans = listOf(
            scan("aaaaaaaa", "Bail.pdf", "Le dépôt de garan-\ntie est rendu", date = 1),
            scan("bbbbbbbb", "Autre.pdf", "Rien ici", "DÉPÔT de plainte", date = 2),
        )
        assertEquals(listOf("bbbbbbbb", "aaaaaaaa"), ScanSearch.search(scans, "depot").map { it.scan.id })
        assertEquals(listOf("aaaaaaaa"), ScanSearch.search(scans, "Garantie").map { it.scan.id })
        assertEquals(1, ScanSearch.search(scans, "plainte").single().page)
        assertEquals(listOf("aaaaaaaa"), ScanSearch.search(scans, "bail").map { it.scan.id })
        assertTrue(ScanSearch.search(scans, "loyer").isEmpty())
        val hit = ScanSearch.search(scans, "plainte").single().excerpt!!
        assertEquals("plainte", hit.text.substring(hit.marks.single()))
    }

    @Test fun textsAreKeptOnePerPdfAndDamageCostsOne() {
        val index = ScanIndex(folder.root, maxScans = 2)
        index.add(scan("aaaaaaaa", "A", "un", date = 1))
        index.add(scan("bbbbbbbb", "B", "deux", date = 2))
        index.add(scan("cccccccc", "C", "trois", date = 3))
        assertEquals(listOf("C", "B"), index.load().scans.map { it.name })
        index.add(scan("dddddddd", "B", "relu", date = 4).copy(uri = "content://x/bbbbbbbb"))
        assertEquals(listOf("dddddddd", "cccccccc"), index.load().scans.map { it.id })
        File(folder.root, "cccccccc.json").writeText("{")
        assertEquals(LoadedScans(index.load().scans, 0), index.load())
        assertEquals(listOf("dddddddd"), index.load().scans.map { it.id })
    }

    private val line = "Quittance de loyer"

    private fun page(): Bitmap = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 54f
        }
        canvas.drawText(line, 140f, 300f, ink)
        canvas.drawText("Montant : 640 euros", 140f, 420f, ink)
        // A phone's shadow over the bottom half of the sheet.
        canvas.drawRect(0f, 350f, 1240f, 1754f, Paint().apply { color = Color.argb(110, 0, 0, 0) })
    }

    /** The real engine and the real French model, as on the phone, but built for this computer. */
    private fun reader(): TesseractReader {
        val dir = folder.newFolder("native")
        for (name in listOf("leptonica", "tesseract")) {
            val jar = System.getProperty("java.class.path").split(File.pathSeparator).first { "$name-" in it && it.endsWith("linux-x86_64.jar") }
            ZipInputStream(File(jar).inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.filter { !it.isDirectory && ".so" in it.name && "jni" !in it.name.substringAfterLast('/') }.forEach { e -> File(dir, e.name.substringAfterLast('/')).writeBytes(zip.readBytes()) }
            }
        }
        // By name: the order of a folder's files changes from one computer to the next, and libgomp is in there too.
        val libs = dir.listFiles()!!.associateBy { it.name.substringBefore(".so") }
        System.load(libs.getValue("libleptonica").absolutePath)
        NativeLibrary.addSearchPath("tesseract", dir.absolutePath)
        val api = Native.load(libs.getValue("libtesseract").absolutePath, TesseractApi::class.java)
        return TesseractReader(api, File("src/main/assets/${TesseractReader.MODEL_ASSET}").readBytes())
    }

    @Test fun aPageIsReadEvenInTheShade() {
        reader().use { reader ->
            val seen = ArrayList<Float>()
            val text = reader.read(ScanImages.gray(page()).evenLight(), { seen += it })!!
            assertEquals("$line\nMontant : 640 euros", text.text.replace("\n\n", "\n"))
            assertEquals(1f, seen.last())
            assertNull(reader.read(ScanImages.gray(page()), cancelled = { true }))
            // The words go into the PDF, over the picture, and the file it was stays at its start.
            PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication())
            val pdf = folder.newFile("scan.pdf")
            JpegPdfWriter(pdf.outputStream()).use { w ->
                w.addPage(ScanImages.jpeg(page(), 80), 1240, 1754, 595f, 842f, 0f, 0f, 595f, 842f)
                w.finish()
            }
            val out = folder.newFile("out.pdf")
            assertTrue(PdfTextLayer.write(pdf, out, listOf(text)))
            assertTrue(PDDocument.load(out).use { PDFTextStripper().getText(it) }.contains(line))
            assertArrayEquals(pdf.readBytes(), out.readBytes().copyOf(pdf.length().toInt()))
        }
    }
}
