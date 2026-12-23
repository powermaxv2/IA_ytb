package com.powermaxv2.ytdownloader.core.dossier

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** The draft through a closed app, and its erasure, with the real controller. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class DossierControllerTest {
    private val app = RuntimeEnvironment.getApplication()
    private val root = File(app.filesDir, "dossier")
    private val scopes = ArrayList<CoroutineScope>()

    private fun launchApp(): DossierController =
        DossierController(app, CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it })
            .also { c -> c.until { it.phase != DossierPhase.Loading } }

    private fun closeApp() = scopes.forEach { it.cancel() }

    @After fun tearDown() {
        closeApp()
        root.deleteRecursively()
    }

    private fun DossierController.until(check: (DossierUiState) -> Boolean): DossierUiState = runBlocking {
        withTimeout(20_000) {
            while (!check(state.value)) delay(20)
            state.value
        }
    }

    private fun waitFor(check: () -> Boolean) = runBlocking { withTimeout(20_000) { while (!check()) delay(20) } }

    private fun jpeg(): ByteArray = ByteArrayOutputStream().also { out ->
        Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }.compress(Bitmap.CompressFormat.JPEG, 90, out)
    }.toByteArray()

    private fun offered(n: Int): Uri = Uri.parse("content://test/photo$n.jpg").also { uri ->
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(jpeg()) }
    }

    private fun copies() = File(root, "pages").listFiles().orEmpty().map { it.name }.toSet()

    @Test fun aPhotoSurvivesTheAppAndIsErasedForGood() {
        val first = launchApp()
        first.setKind(DossierKind.HOUSING)
        val piece = first.state.value.draft!!.pieces[1]
        val shot = first.newShot().apply { writeBytes(jpeg()) }
        first.onShot(piece.id, shot.name, true)
        val page = first.until { it.phase is DossierPhase.Crop }.draft!!.pages.single()
        first.closeEditor()
        first.openMask(page.id)
        first.until { it.editorImage != null }
        first.drawZone(0.1f, 0.1f, 0.6f, 0.4f)
        first.goTo(DossierStep.PROTECT)
        waitFor { File(root, "draft.json").let { it.isFile && it.readText().contains("PROTECT") } }
        closeApp()

        val second = launchApp()
        val back = second.state.value
        assertEquals(DossierPhase.Resume, back.phase)
        assertEquals(piece.id, back.draft!!.pieceOf(page.id)!!.id)
        assertEquals(1, back.draft!!.pages.single().zones.size)
        assertEquals(DossierStep.PROTECT, back.draft!!.step)
        second.until { page.id in it.thumbs }

        second.erase()
        second.until { it.notice != null }
        assertTrue(root.walk().none { it.isFile })
        assertEquals(DossierPhase.Edit, launchApp().state.value.phase)
    }

    @Test fun receivedFilesWaitForTheirPiece() {
        val c = launchApp()
        c.offer(listOf(offered(1), offered(2)))
        assertEquals(2, c.until { it.inbox.size == 2 && !it.reading }.inbox.size)
        c.setKind(DossierKind.JOB)
        c.fileInbox(null)
        val draft = c.state.value.draft!!
        assertEquals(DossierStep.PIECES, draft.step)
        assertEquals(2, draft.pieces.last().pages.size)
        assertTrue(c.state.value.inbox.isEmpty())
        // A page taken out: its copy goes too, the other stays.
        c.removePage(draft.pages.first().id)
        waitFor { copies() == setOf(draft.pages.last().file) }
    }

    @Test fun aBrokenDraftGivesThePhotosBack() {
        File(root, "pages").mkdirs()
        File(root, "pages/abc.img").writeBytes(jpeg())
        File(root, "draft.json").writeText("{\"kind\":\"HOU")
        val s = launchApp().state.value
        assertEquals(DossierPhase.Resume, s.phase)
        assertEquals("abc.img", s.draft!!.pages.single().file)
        assertTrue(s.notice!!.contains("masquées"))
    }

    @Test fun aCancelledShotLeavesNothing() {
        val c = launchApp()
        c.setKind(DossierKind.OTHER)
        val shot = c.newShot().apply { createNewFile() }
        c.onShot(1, shot.name, false)
        waitFor { !shot.exists() }
        c.until { !it.reading }
        assertTrue(c.state.value.draft!!.pages.isEmpty())
    }
}
