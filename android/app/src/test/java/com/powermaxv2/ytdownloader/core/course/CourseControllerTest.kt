package com.powermaxv2.ytdownloader.core.course

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.recorder.RecPhase
import com.powermaxv2.ytdownloader.core.voice.VoiceStep
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The controller on a real folder, with a pretend microphone, sound and recogniser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CourseControllerTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var scope: CoroutineScope
    private lateinit var root: File

    @Volatile private var now = 0L
    private val mic = object : CourseMic {
        var opened = 0
        var works = true
        override fun open(file: File): Boolean {
            if (works) file.writeText("part${++opened};")
            return works
        }
        override fun level() = 0.5f
        override fun silenced() = false
        override fun failed() = false
        override fun close() = true
    }
    private var total = 400_000L
    private val sound = object : CourseSound {
        override fun describe(uri: Uri) = LocalFile(uri, "Droit_civil.mp3", 10, "audio/mpeg")
        override suspend fun import(uri: Uri, out: File, onProgress: (Float) -> Unit) = out.writeText("imported")
        override suspend fun join(parts: List<File>, out: File, onProgress: (Float) -> Unit) = out.writeText(parts.joinToString("") { it.readText() })
        override suspend fun <T> piece(audio: File, fromMs: Long, lengthMs: Long, use: suspend (File) -> T): T = use(File(folder.root, "$lengthMs"))
        override fun durationMs(audio: File) = total
    }
    private var heardFrom = ArrayList<Long>()
    private var failAt = -1L
    private var speaks = true
    private var gate: CompletableDeferred<Unit>? = null
    private val ear = object : CourseEar {
        override val ready = true
        override suspend fun prepare(report: (VoiceStep, Float, String?) -> Unit) = Unit
        override suspend fun <T> session(block: suspend (CourseEar.Listener) -> T): T = block(object : CourseEar.Listener {
            override suspend fun listen(pcm: File, fromMs: Long, onProgress: (String, Long) -> Unit): CourseEar.Heard {
                heardFrom += fromMs
                gate?.await()
                if (fromMs == failAt) throw ConversionError("Coupé.")
                val length = pcm.name.toLong()
                onProgress("bonjour", fromMs + length / 2)
                val said = if (speaks) listOf(Spoken(fromMs + 1_000, fromMs + 5_000, "la cellule de $fromMs est une cellule")) else emptyList()
                return CourseEar.Heard(said, List((length / CourseText.PEAK_MS).toInt()) { 0.4f }, length)
            }
        })
    }

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        root = File(folder.root, "courses")
        PDFBoxResourceLoader.init(context)
    }

    @After fun tearDown() = scope.cancel()

    private fun controller() = CourseController(context, scope, CourseStore(root), mic, sound, ear, main = Dispatchers.Unconfined, clock = { now })

    private fun CourseController.wait(what: (CourseUiState) -> Boolean): CourseUiState = runBlocking { withTimeout(10_000) { state.first(what) } }

    private fun recorded(c: CourseController): String {
        c.wait { it.loaded }
        // Not "rec != null": it shows just before the controller reads the clock, on another thread here.
        val recording = CountDownLatch(1)
        c.record { recording.countDown() }
        assertTrue(recording.await(10, TimeUnit.SECONDS))
        now += 200_000
        c.mark()
        c.mark()
        c.nameMark(0, "La cellule")
        c.pause(CoursePause.AWAY)
        assertEquals(RecPhase.PAUSED, c.state.value.rec!!.phase)
        now += 1_000_000
        assertTrue(c.resume())
        now += 200_000
        c.stop()
        return c.wait { it.open != null }.open!!.id
    }

    /** A save that was already on its way when the recording ends must not put its own length back. */
    @Test fun aLateSaveDoesNotUndoTheStop() {
        val me = Thread.currentThread()
        val late = CountDownLatch(1)
        val asked = CountDownLatch(1)
        val c = CourseController(context, scope, CourseStore(root), mic, sound, ear, main = Dispatchers.Unconfined, clock = {
            if (Thread.currentThread() != me) {
                asked.countDown()
                late.await(5, TimeUnit.SECONDS)
            }
            now
        })
        c.wait { it.loaded }
        c.record()
        c.wait { it.rec != null }
        now += 200_000
        c.mark()
        c.nameMark(0, "La cellule")
        assertTrue(asked.await(5, TimeUnit.SECONDS))
        Thread.sleep(1_000)
        c.stop()
        now += 50_000
        late.countDown()
        Thread.sleep(300)
        assertEquals(200_000L, c.state.value.current!!.durationMs)
    }

    @Test fun recordsThenWrites() {
        val c = controller()
        val id = recorded(c)
        val info = c.state.value.current!!
        // The pause does not count, a double touch is one mark.
        assertEquals(400_000L, info.durationMs)
        assertEquals(listOf(CourseMark(200_000, "La cellule")), info.marks)
        c.write(id)
        val open = c.wait { it.open?.moments != null }.open!!
        assertTrue(open.fresh)
        assertEquals(listOf(0L, 180_000L, 360_000L), heardFrom)
        assertEquals("part1;part2;", File(root, "$id/audio.m4a").readText())
        val done = c.wait { it.work == null }.current!!
        assertTrue(done.written && done.words > 0)

        // A new start finds everything, corrections included.
        c.editParagraph(0, 0, "Corrigé à la main")
        Thread.sleep(300)
        val again = controller()
        again.wait { it.loaded && it.courses.isNotEmpty() }
        again.open(id)
        assertEquals("Corrigé à la main", again.wait { it.open?.moments != null }.open!!.moments!![0].paragraphs[0].text)
    }

    @Test fun writingStartsAgainWhereItStopped() {
        val c = controller()
        val id = recorded(c)
        failAt = 180_000
        c.write(id)
        assertEquals("Coupé.", c.wait { it.failure != null && it.work == null }.failure!!.message)
        assertEquals(180_000L, c.state.value.current!!.heardMs)
        failAt = -1
        heardFrom = ArrayList()
        val again = controller()
        again.wait { it.courses.isNotEmpty() }
        again.open(id)
        again.write(id)
        again.wait { it.current?.written == true }
        assertEquals(listOf(180_000L, 360_000L), heardFrom)
    }

    @Test fun stoppingTheWritingKeepsTheLesson() {
        val c = controller()
        val id = recorded(c)
        gate = CompletableDeferred()
        c.write(id)
        c.wait { heardFrom.isNotEmpty() || it.work == null }
        Thread.sleep(200)
        c.cancelWork()
        assertNull(c.wait { it.work == null }.failure)
        assertFalse(c.state.value.current!!.written)
        assertTrue(File(root, "$id/audio.m4a").exists())
    }

    @Test fun silenceIsSaidPlainly() {
        speaks = false
        val c = controller()
        val id = recorded(c)
        c.write(id)
        assertTrue("Aucune parole" in c.wait { it.failure != null }.failure!!.message)
        assertTrue(File(root, "$id/audio.m4a").exists())
    }

    @Test fun importsAndDropsTheSound() {
        val c = controller()
        c.wait { it.loaded }
        assertTrue(c.import(Uri.parse("content://x/1")))
        val info = c.wait { it.current != null && it.work == null }.current!!
        assertEquals("Droit civil", info.title)
        c.setKeepAudio(info.id, false)
        c.write(info.id)
        val done = c.wait { it.current?.written == true && it.work == null }
        assertFalse(done.current!!.hasAudio)
        assertNotNull(done.open!!.moments)
        c.delete(info.id)
        c.wait { it.courses.isEmpty() }
        Thread.sleep(300)
        assertTrue(root.list().orEmpty().isEmpty())
    }

    @Test fun aRefusedMicrophoneLeavesNothing() {
        mic.works = false
        val c = controller()
        c.wait { it.loaded }
        val asked = CompletableDeferred<Boolean>()
        c.record { asked.complete(it) }
        assertFalse(runBlocking { withTimeout(5_000) { asked.await() } })
        assertTrue(c.state.value.courses.isEmpty() && root.list().orEmpty().isEmpty())
    }

    @Test fun aDamagedFileIsRebuilt() {
        val c = controller()
        val id = recorded(c)
        c.write(id)
        c.wait { it.current?.written == true && it.work == null }
        Thread.sleep(300)
        File(root, "$id/info.json").writeText("{ oups")
        val again = controller()
        val state = again.wait { it.loaded }
        assertEquals(1, state.damaged)
        assertTrue(state.courses.single().written)
    }

    @Test fun pdfHoldsRealText() {
        val moments = List(12) { m -> CourseMoment("Moment n°$m", m * 400_000L, List(14) { p -> CourseParagraph(m * 400_000L + p * 20_000L, 0, "Le cœur de l'été numéro $m et $p " + "encore des mots ".repeat(20)) }) }
        val info = CourseInfo("aaaaaaaa", "Biologie", 0, 4_800_000)
        val out = File(folder.root, "cours.pdf")
        val made = CoursePdf.of(context).write(info, moments, LocalDateTime.of(2026, 5, 1, 9, 5), out)
        PDDocument.load(out).use { doc ->
            assertEquals(made.pages, doc.numberOfPages)
            assertTrue(made.pages > 5)
            val text = PDFTextStripper().getText(doc)
            assertTrue("Sommaire" in text && "Le cœur de l'été numéro 11 et 13" in text)
            assertNotNull(doc.documentCatalog.documentOutline)
        }
        assertEquals(0, made.missing)
        out.copyTo(File("build/outputs/cours-test.pdf"), overwrite = true)
    }
}
