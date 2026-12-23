package com.powermaxv2.ytdownloader.core.rewind

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.powermaxv2.ytdownloader.core.chat.ChatSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Every scene drawn for real, from its first frame to its last. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class RewindPainterTest {
    private val painter = RewindPainter.of(ApplicationProvider.getApplicationContext())
    private val stats = ChatSample.stats
    private val sample = RewindPlan.scenes(stats, ChatSample.NAME, RewindNames(stats.people.map { it.name }, NameMode.REAL), painter::canShow)

    /** What is hardest to fit: long names, huge numbers, a refrain in one word, two people. */
    private val hard = RewindPlan.story(
        listOf(
            SceneData.Opening("Anniversaire surprise de tata Marie-Françoise 2026 (ne rien dire) 🎂🎉",
                "sept. 2025 – oct. 2026", "128 personnes, une discussion, zéro temps mort.",
            ),
            SceneData.Total(1_284_906, "Soit 3 520 par jour en moyenne.", "À un pas par message, vous auriez marché 899 km."),
            SceneData.Podium(
                "Le duo en chiffres",
                listOf(Rank("Maximilien-Alexandre de la Tour", "984 210", 1f, 0), Rank("🦊", "12", 0.01f, 1)),
                "99 % des messages d'un côté, une belle écoute de l'autre.",
            ),
            SceneData.Fast(
                Rank("Maximilien-Alexandre de la Tour", "23 h 59", 1f, 3),
                listOf(Rank("Jean-Christophe du Moulin", "1,5 j", 0.2f, 1), Rank("B", "12 s", 0.1f, 2)),
            ),
            SceneData.Hour(
                List(24) { if (it == 4) 99_999 else 0 }, 4, "Demain sera difficile, mais ça valait le coup.", "Maximilien-Alexandre", "99 999 messages entre minuit et 5 h",
            ),
            SceneData.Record("mercredi", 30, "septembre 2026", 12_345, "12 fois plus qu'un jour normal. Il s'est passé quoi ?"),
            SceneData.Refrain("Anticonstitutionnellement", 12_345),
            SceneData.Refrain("Est-ce que quelqu'un a vu mes clés dans la voiture hier soir", 3),
            SceneData.Emoji("❤", 3, emptyList()),
            SceneData.Final,
        ),
    )

    private fun draw(scene: RewindScene, t: Float, w: Int = 360, h: Int = 640): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { painter.draw(Canvas(it), scene, t, w.toFloat(), h.toFloat()) }

    @Test fun everySceneDraws() {
        for (scene in sample + hard) {
            for (t in listOf(0f, 0.03f, 0.25f, 0.5f, 0.97f, 1f)) draw(scene, t)
        }
        // Odd sizes, and nothing at all.
        draw(sample[0], 0.5f, 100, 900)
        draw(sample[0], 0.5f, 900, 100)
        painter.draw(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), sample[0], 0.5f, 0f, 0f)
    }

    @Test fun sameMomentSamePicture() {
        val other = RewindPainter.of(ApplicationProvider.getApplicationContext())
        for (scene in sample) {
            val a = draw(scene, 0.4f)
            // Another painter that has drawn something else before, like a video worker.
            draw(scene, 0.9f)
            val b = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
            other.draw(Canvas(b), scene, 0.4f, 360f, 640f)
            assertTrue(scene.kind.name, a.sameAs(b))
        }
    }

    @Test fun aSceneStartsOnTheColourOfTheOneBefore() {
        for (scene in sample) assertEquals(scene.from, draw(scene, 0f).getPixel(180, 20))
    }

    @Test fun framesAndStillAreWritten() {
        val dir = File("build/tmp/rewind-frames").apply { deleteRecursively(); mkdirs() }
        val short = RewindPlan.story(listOf(SceneData.Final))
        var last = 0f
        runBlocking {
            RewindVideo.renderFrames(short, dir, { RewindPainter.of(ApplicationProvider.getApplicationContext()) }) { last = maxOf(last, it) }
            RewindVideo.renderStill(sample[2], File(dir, "still.png"), painter)
        }
        val n = RewindPlan.totalFrames(short)
        assertEquals(n, dir.listFiles()!!.count { it.extension == "jpg" && it.length() > 1_000 })
        assertTrue(File(dir, RewindPlan.frameName(n - 1)).exists())
        assertFalse(File(dir, RewindPlan.frameName(n)).exists())
        assertTrue(last > 0.9f)
        assertTrue(File(dir, "still.png").length() > 10_000)
        dir.deleteRecursively()
    }

    /** Contact sheets to look at: build/outputs/roborazzi/rewind_scenes_*.png. */
    @Test fun contactSheets() {
        sheet("sample", sample)
        sheet("hard", hard)
    }

    private fun sheet(name: String, scenes: List<RewindScene>) {
        val moments = listOf(0.05f, 0.2f, 0.45f, RewindScene.POSE)
        val w = 270
        val h = 480
        val sheet = Bitmap.createBitmap(scenes.size * (w + 8), moments.size * (h + 8), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        scenes.forEachIndexed { x, scene ->
            moments.forEachIndexed { y, t ->
                canvas.save()
                canvas.translate(x * (w + 8f), y * (h + 8f))
                painter.draw(canvas, scene, t, w.toFloat(), h.toFloat())
                canvas.restore()
            }
        }
        val out = File("build/outputs/roborazzi/rewind_scenes_$name.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
