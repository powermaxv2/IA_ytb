package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.speed.SpeedPhase
import com.powermaxv2.ytdownloader.core.speed.SpeedSound
import com.powermaxv2.ytdownloader.core.speed.SpeedSource
import com.powermaxv2.ytdownloader.core.speed.SpeedUiState
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.speed.SPEED_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.speed.SPEED_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.speed.SPEED_TITLE
import com.powermaxv2.ytdownloader.ui.tools.speed.SpeedActions
import com.powermaxv2.ytdownloader.ui.tools.speed.SpeedContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Envoyer vers" under a result, in the three skins, and what its tiles do. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class SendToScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val pdf = SavedFile(Uri.parse("content://media/1"), "application/pdf", "Bail.pdf", 182_000, "Download/Gulp")

    @Test fun classicDone() = shot(Skin.CLASSIC, "classic_sendto")
    @Test fun paperDone() = shot(Skin.PAPER, "paper_sendto")
    @Test fun terminalDone() = shot(Skin.TERMINAL, "terminal_sendto")

    @Test fun oneTouchSendsOnce() {
        val sent = ArrayList<Pair<String, List<SavedFile>>>()
        show(listOf(pdf), SendTarget(ToolRegistry.SCANNER) { id, files -> sent += id to files })
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithContentDescription("Envoyer vers Filigrane").performClick()
        composeRule.onNodeWithContentDescription("Envoyer vers Filigrane").performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle { assertEquals(listOf(ToolRegistry.WATERMARK to listOf(pdf)), sent) }
    }

    @Test fun nothingWithoutAContentUri() {
        show(listOf(pdf.copy(uri = Uri.parse("file:///sdcard/Bail.pdf"))), SendTarget(ToolRegistry.SCANNER) { _, _ -> })
        composeRule.onAllNodesWithText("Envoyer vers").assertCountEquals(0)
    }

    private fun show(files: List<SavedFile>, target: SendTarget) = composeRule.setContent {
        AppTheme(Platform.YOUTUBE, Skin.CLASSIC) {
            CompositionLocalProvider(LocalSendTarget provides target) { SendTo(files) }
        }
    }

    private fun shot(skin: Skin, name: String) {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    CompositionLocalProvider(LocalSendTarget provides SendTarget(ToolRegistry.VIDEO_SPEED) { _, _ -> }) {
                        ToolScaffold(SPEED_TITLE, SPEED_COMMAND, SPEED_SUBTITLE, onHome = {}, contentPadding = PaddingValues(vertical = 24.dp)) {
                            SpeedContent(done, SpeedActions())
                        }
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val video = SpeedSource(LocalFile(Uri.parse("content://sample/1"), "saut-plongeoir.mp4", 48_000_000L, "video/mp4"), 14_000L, true, 1080, 1920, 60.0, 48_000)
        val done = SpeedUiState(
            SpeedPhase.Done(
                SavedFile(Uri.parse("content://media/1"), "video/mp4", "saut-plongeoir (ralenti ×0,25).mp4", 61_000_000L, "Movies/Gulp"),
                0.25,
                SpeedSound.NATURAL,
                56_000L,
            ),
            video,
            speed = 0.25,
            sound = SpeedSound.NATURAL,
        )
    }
}
