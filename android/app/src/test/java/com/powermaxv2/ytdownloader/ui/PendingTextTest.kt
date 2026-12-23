package com.powermaxv2.ytdownloader.ui

import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.ViewModelProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.MainActivity
import com.powermaxv2.ytdownloader.core.entry.QuickTool
import com.powermaxv2.ytdownloader.core.entry.SelectedText
import com.powermaxv2.ytdownloader.core.entry.ToolEntry
import com.powermaxv2.ytdownloader.core.entry.ToolRequest
import com.powermaxv2.ytdownloader.core.readaloud.ReadAloudController
import com.powermaxv2.ytdownloader.core.readaloud.SpeechText
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A text selected in another app, from the intent to the field of its tool, in the real app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class PendingTextTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val vm by lazy { MainViewModel(RuntimeEnvironment.getApplication()) }

    @Test fun addressedAndTakenOnce() {
        vm.openToolWithText(ToolRegistry.TEXT_COUNTER, "bonjour")
        assertEquals(ToolRegistry.TEXT_COUNTER, vm.toolId)
        assertNull(vm.consumePendingText(ToolRegistry.QR_CODE))
        assertEquals("bonjour", vm.consumePendingText(ToolRegistry.TEXT_COUNTER))
        assertNull(vm.consumePendingText(ToolRegistry.TEXT_COUNTER))
        assertNull(vm.pendingText)
    }

    @Test fun cappedAndNeverForAnUnknownTool() {
        vm.openToolWithText("nope", "bonjour")
        assertEquals(Place.HOME, vm.place)
        assertNull(vm.pendingText)
        vm.openToolWithText(ToolRegistry.READ_ALOUD, "a".repeat(250_000))
        assertEquals(SelectedText.MAX_CHARS, vm.pendingText!!.length)
        // Opened again with nothing: the older text is not kept for later.
        vm.openToolWithText(ToolRegistry.READ_ALOUD, null)
        assertNull(vm.pendingText)
    }

    @Test fun eachToolTakesItsText() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AppRoot(vm) }
        send(ToolRegistry.TEXT_COUNTER, "Trois petits mots")
        shows("Trois petits mots")
        // The tool is already open: the next text replaces the first one.
        send(ToolRegistry.TEXT_COUNTER, "Encore un texte")
        shows("Encore un texte")

        send(ToolRegistry.QR_CODE, "Code promo GULP")
        shows("Code promo GULP")
        shot("select_qr")
        send(ToolRegistry.QR_CODE, "x".repeat(2_000))
        shows("Texte coupé", substring = true)
        shot("select_qr_cut")

        send(ToolRegistry.READ_ALOUD, "Il était une fois. " + "Un très long texte. ".repeat(2_000))
        val read = ReadAloudController.shared.state.value
        assertEquals(SpeechText.MAX_TYPED, read.text.length)
        assertFalse(read.playing)
        shows("20\u00A0000 premiers", substring = true)
        shot("select_read_cut")
        assertNull(vm.pendingText)
    }

    @Test fun mainActivityOnlyListensToItsOwnEntry() {
        val app = RuntimeEnvironment.getApplication()
        fun opened(intent: Intent): Pair<Place, String> {
            val activity = Robolectric.buildActivity(MainActivity::class.java, intent).create().get()
            return ViewModelProvider(activity)[MainViewModel::class.java].let { it.place to it.toolId }
        }
        val good = ToolEntry.intent(app, ToolRequest(QuickTool.TIMER))
        assertEquals(Place.TOOL to ToolRegistry.TIMER, opened(good))
        // The same intent aimed at the exported activity by another app.
        assertEquals(Place.HOME, opened(Intent(good).setComponent(ComponentName(app, MainActivity::class.java))).first)
        assertEquals(Place.HOME, opened(Intent(good).putExtra(ToolEntry.EXTRA_TOOL, "nope")).first)
        assertEquals(Place.HOME, opened(Intent(good).apply { removeExtra(ToolEntry.EXTRA_TOOL) }).first)
    }

    private fun send(tool: String, text: String) {
        composeRule.runOnUiThread { vm.openToolWithText(tool, text) }
        composeRule.mainClock.advanceTimeBy(3_000)
    }

    private fun shows(text: String, substring: Boolean = false) {
        composeRule.onAllNodes(hasText(text, substring = substring)).assertCountEquals(1)
    }

    private fun shot(name: String) = composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
}
