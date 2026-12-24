package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.files.DocType
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream

/** The home screen of the real app with a file: its tools come, one opens on it, and removing it brings everything back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class ImportHomeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun start(skin: Skin = Skin.CLASSIC): MainViewModel {
        val app = RuntimeEnvironment.getApplication() as App
        app.prefs.update { it.copy(look = Look.of(skin), launchIntro = false) }
        composeRule.mainClock.autoAdvance = false
        val vm = MainViewModel(app)
        composeRule.setContent { AppRoot(vm) }
        settle()
        return vm
    }

    private fun settle(ms: Long = 2_000) = composeRule.mainClock.advanceTimeBy(ms)

    /** Imports a file named [name] holding [bytes], as the picker does. */
    private fun MainViewModel.import(name: String, bytes: ByteArray) {
        val uri = Uri.parse("content://test/$name")
        shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        composeRule.runOnUiThread { importFile(uri) }
        composeRule.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); !importing }
        assertNotNull(imported)
    }

    private fun count(text: String, n: Int) = composeRule.onAllNodes(hasText(text)).assertCountEquals(n)
    private fun shot(name: String) = composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test fun aFileBringsItsToolsAndLeavesAgain() {
        val vm = start()
        count("Importer un fichier", 1)
        vm.import("contrat.pdf", "%PDF-1.7".toByteArray())
        assertEquals(DocType.PDF, vm.imported!!.type)
        settle(120)
        shot("import_moving")
        settle()
        count("contrat.pdf", 1)
        count("Importer un fichier", 0)
        count("Le plus utile", 1)
        count("Tout", 0)

        composeRule.onNode(hasContentDescription("Retirer le document")).performClick()
        settle(300)
        shot("import_removing")
        settle()
        assertNull(vm.imported)
        count("Importer un fichier", 1)
        count("Annuler", 1)

        composeRule.onNode(hasText("Annuler")).performClick()
        settle()
        count("contrat.pdf", 1)

        composeRule.onNode(hasText("contrat.pdf")).performTouchInput { swipeRight(startX = left, endX = left + 900f) }
        settle()
        assertNull(vm.imported)
        settle(5_000)
        assertNull("the undo goes away", vm.removedFile)
        count("Annuler", 0)
    }

    @Test fun aToolOpensOnTheFileWhichStays() {
        val vm = start()
        vm.import("notes.txt", "Bonjour tout le monde".toByteArray())
        settle()
        composeRule.runOnUiThread { vm.openToolWithFile(ToolRegistry.READ_ALOUD, vm.imported!!.file.uri) }
        settle()
        assertEquals(Place.TOOL, vm.place)
        assertNull("the tool took the file", vm.pendingFile)
        composeRule.runOnUiThread { vm.goHome() }
        settle()
        count("notes.txt", 1)
    }

    @Test fun theScrolledHomeComesBackToTheTop() {
        val vm = start()
        composeRule.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(9)
        settle()
        composeRule.onNode(hasContentDescription("Importer un fichier")).assertExists()
        vm.import("a.gif", "GIF89a".toByteArray())
        settle()
        count("a.gif", 1)
        composeRule.onAllNodes(hasContentDescription("Importer un fichier")).assertCountEquals(0)
    }

    /** Several files at once: only the tools that take them together, and they take them all. */
    @Test fun severalFilesGoTogether() {
        val vm = start()
        fun take(vararg names: String): List<String> {
            val uris = names.map { name ->
                val bytes = when (name.substringAfterLast('.')) {
                    "jpg" -> byteArrayOf(-1, -40, -1, -32)
                    "pdf" -> "%PDF-1.7".toByteArray()
                    "txt" -> "12/03/2024, 18:04 - Léa: Salut !\n12/03/2024, 18:05 - Tom: Coucou\n12/03/2024, 18:06 - Léa: Ok\n".toByteArray()
                    else -> "....ftypisom".toByteArray()
                }
                Uri.parse("content://test/$name").also {
                    shadowOf(RuntimeEnvironment.getApplication().contentResolver).registerInputStreamSupplier(it) { ByteArrayInputStream(bytes) }
                }
            }
            composeRule.runOnUiThread { vm.receiveFiles(uris) }
            composeRule.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); !vm.importing }
            settle()
            return com.powermaxv2.ytdownloader.ui.hub.FileTools.of(vm.imported!!, ToolRegistry.tools).map { it.id }
        }

        val photos = take("a.jpg", "b.jpg", "c.jpg", "d.jpg")
        count("4 photos", 1)
        assertEquals(ToolRegistry.COLLAGE, photos.first())
        assertEquals("one at a time only", false, ToolRegistry.PHOTO_BLUR in photos)
        shot("import_photos")
        val left = photos.filter { id ->
            composeRule.runOnUiThread { vm.openToolWithFiles(id, vm.imported!!.all.map { it.file.uri }) }
            settle(600)
            val waiting = vm.pendingFile != null
            composeRule.runOnUiThread { vm.goHome() }
            settle(600)
            waiting
        }
        assertEquals(emptyList<String>(), left)

        val mixed = take("a.jpg", "b.jpg", "c.pdf")
        count("2 photos et 1 PDF", 1)
        assertEquals(ToolRegistry.PDF_JOIN, mixed.first())
        assertEquals(false, ToolRegistry.COLLAGE in mixed)
        shot("import_mixed")

        take("a.jpg", "chat.txt", "v.mp4")
        assertEquals("a chat shared with its photos is the chat", DocType.WHATSAPP, vm.imported!!.type)
        assertEquals(1, vm.imported!!.all.size)
    }

    /** Every tool shown for a file takes it: none leaves it waiting. */
    @Test fun everyListedToolTakesItsFile() {
        val vm = start()
        val files = listOf(
            "a.mp4" to "....ftypisom".toByteArray(), "a.gif" to "GIF89a".toByteArray(), "a.pdf" to "%PDF-1.7".toByteArray(),
            "a.jpg" to byteArrayOf(-1, -40, -1, -32), "a.mp3" to "ID3".toByteArray(), "a.docx" to "PK".toByteArray(),
            "a.md" to "# Salut".toByteArray(), "a.bin" to byteArrayOf(0, 1, 2, 0),
            "chat.txt" to "12/03/2024, 18:04 - Léa: Salut !\n12/03/2024, 18:05 - Tom: Coucou\n12/03/2024, 18:06 - Léa: Ok\n".toByteArray(),
        )
        val left = mutableSetOf<String>()
        val seen = mutableSetOf<String>()
        for ((name, bytes) in files) {
            vm.import(name, bytes)
            for (tool in com.powermaxv2.ytdownloader.ui.hub.FileTools.of(vm.imported!!, ToolRegistry.tools)) {
                if (!seen.add("${vm.imported!!.type}:${tool.id}")) continue
                composeRule.runOnUiThread { vm.openToolWithFile(tool.id, vm.imported!!.file.uri) }
                settle(600)
                if (vm.pendingFile != null) left += "$name -> ${tool.id}"
                composeRule.runOnUiThread { vm.goHome() }
                settle(600)
            }
        }
        assertEquals(emptySet<String>(), left)
    }

    @Test fun paper() = pictures(Skin.PAPER, "paper")
    @Test fun terminal() = pictures(Skin.TERMINAL, "terminal")
    @Test fun classic() = pictures(Skin.CLASSIC, "classic")

    private fun pictures(skin: Skin, name: String) {
        val vm = start(skin)
        shot("${name}_import_button")
        vm.import("Discussion WhatsApp.txt", "12/03/2024, 18:04 - Léa: Salut !\n12/03/2024, 18:05 - Tom: Coucou\n12/03/2024, 18:06 - Léa: Ok\n".toByteArray())
        settle()
        shot("${name}_import_whatsapp")
        vm.import("vacances.mp4", "....ftypisom".toByteArray())
        settle()
        shot("${name}_import_video")
    }
}
