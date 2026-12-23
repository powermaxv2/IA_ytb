package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.watermark.WatermarkController
import com.powermaxv2.ytdownloader.core.watermark.WatermarkPhase
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.tools.gif.GIF_TITLE
import com.powermaxv2.ytdownloader.ui.tools.watermark.WATERMARK_TITLE
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Envoyer vers" in the real app: one tool leaves while the next one comes in and takes the file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class SendToTransitionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun theNextToolComesInWithTheFile() {
        composeRule.mainClock.autoAdvance = false
        val vm = MainViewModel(RuntimeEnvironment.getApplication())
        vm.openTool(ToolRegistry.GIF_MAKER)
        composeRule.setContent { AppRoot(vm) }
        composeRule.mainClock.advanceTimeBy(3_000)
        titles(GIF_TITLE, 1)

        composeRule.runOnUiThread { vm.openToolWithFiles(ToolRegistry.WATERMARK, listOf(Uri.parse("content://media/1"))) }
        composeRule.mainClock.advanceTimeBy(100)
        titles(GIF_TITLE, 1)
        titles(WATERMARK_TITLE, 1)

        composeRule.mainClock.advanceTimeBy(2_000)
        titles(GIF_TITLE, 0)
        titles(WATERMARK_TITLE, 1)
        assertNull(vm.pendingFile)
        assertNotEquals(WatermarkPhase.Idle, WatermarkController.shared.state.value.phase)
    }

    private fun titles(title: String, count: Int) {
        composeRule.onAllNodes(hasText(title)).assertCountEquals(count)
    }
}
