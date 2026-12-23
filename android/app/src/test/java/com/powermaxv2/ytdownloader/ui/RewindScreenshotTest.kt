package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chat.ChatSample
import com.powermaxv2.ytdownloader.core.rewind.NameMode
import com.powermaxv2.ytdownloader.core.rewind.RewindNames
import com.powermaxv2.ytdownloader.core.rewind.RewindPeriod
import com.powermaxv2.ytdownloader.core.rewind.RewindPhase
import com.powermaxv2.ytdownloader.core.rewind.RewindPlan
import com.powermaxv2.ytdownloader.core.rewind.RewindUiState
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.rewind.REWIND_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.rewind.REWIND_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.rewind.REWIND_TITLE
import com.powermaxv2.ytdownloader.ui.tools.rewind.RewindActions
import com.powermaxv2.ytdownloader.ui.tools.rewind.RewindContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Gulp Rewind in the three skins, and the story's gestures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1500dp-xhdpi", application = android.app.Application::class)
class RewindScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicIdle() = shot(Skin.CLASSIC, "classic_rewind_idle", RewindUiState())
    @Test fun paperIdle() = shot(Skin.PAPER, "paper_rewind_idle", RewindUiState())
    @Test fun terminalIdle() = shot(Skin.TERMINAL, "terminal_rewind_idle", RewindUiState())
    @Test fun classicReady() = shot(Skin.CLASSIC, "classic_rewind_ready", ready)
    @Test fun paperReady() = shot(Skin.PAPER, "paper_rewind_ready", ready.copy(image = image))
    @Test fun terminalReady() = shot(Skin.TERMINAL, "terminal_rewind_ready", ready.copy(names = NameMode.NUMBERS))
    @Test fun classicShort() = shot(Skin.CLASSIC, "classic_rewind_short", ready.copy(scenes = emptyList(), messages = 4, sample = false))
    @Test fun classicLoading() = shot(Skin.CLASSIC, "classic_rewind_loading", RewindUiState(RewindPhase.Loading))
    @Test fun classicWorking() = shot(Skin.CLASSIC, "classic_rewind_working", working)
    @Test fun terminalWorking() = shot(Skin.TERMINAL, "terminal_rewind_working", working)
    @Test fun classicDone() = shot(Skin.CLASSIC, "classic_rewind_done", done)
    @Test fun paperDone() = shot(Skin.PAPER, "paper_rewind_done", done)
    @Test fun terminalDone() = shot(Skin.TERMINAL, "terminal_rewind_done", done)

    @Test fun storyGestures() {
        composeRule.mainClock.autoAdvance = false
        show(Skin.CLASSIC, ready)
        composeRule.mainClock.advanceTimeBy(1_500)
        fun at(n: Int) = composeRule.onNodeWithContentDescription("Scène $n sur 9", substring = true)
        fun settle() = composeRule.mainClock.advanceTimeBy(400)
        at(1).assertIsDisplayed()
        at(1).performTouchInput { click(centerRight.copy(x = width * 0.8f)) }
        settle()
        at(2).assertIsDisplayed()
        at(2).performTouchInput { click(centerLeft.copy(x = width * 0.1f)) }
        settle()
        at(1).assertIsDisplayed()
        // Holding stops the time.
        at(1).performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(8_000)
        at(1).assertIsDisplayed()
        at(1).performTouchInput { up() }
        // Then it goes on by itself, and stops at the end.
        composeRule.mainClock.advanceTimeBy(4_500)
        at(2).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        composeRule.mainClock.advanceTimeBy(8_000)
        at(2).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Lecture").performClick()
        composeRule.mainClock.advanceTimeBy(45_000)
        at(9).assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription("Pause").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Revoir depuis le début").performClick()
        settle()
        at(1).assertIsDisplayed()
    }

    private fun show(skin: Skin, state: RewindUiState) = composeRule.setContent {
        AppTheme(Platform.YOUTUBE, skin) {
            Box(Modifier.fillMaxSize()) {
                SkinBackground()
                CompositionLocalProvider(LocalSendTarget provides SendTarget(ToolRegistry.REWIND) { _, _ -> }) {
                    ToolScaffold(REWIND_TITLE, REWIND_COMMAND, REWIND_SUBTITLE, onHome = {}, contentPadding = PaddingValues(vertical = 24.dp)) {
                        RewindContent(state, RewindActions())
                    }
                }
            }
        }
    }

    private fun shot(skin: Skin, name: String, state: RewindUiState) {
        composeRule.mainClock.autoAdvance = false
        show(skin, state)
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val stats = ChatSample.stats
        val scenes = RewindPlan.scenes(stats, ChatSample.NAME, RewindNames(stats.people.map { it.name }, NameMode.REAL))
        val ready = RewindUiState(
            RewindPhase.Ready,
            scenes,
            periods = listOf(RewindPeriod.LastYear, RewindPeriod.Year(2026), RewindPeriod.Year(2025), RewindPeriod.All),
            period = RewindPeriod.LastYear,
            messages = stats.messages.size,
            sample = true,
        )
        val image = SavedFile(Uri.parse("content://media/2"), "image/png", "Rewind 23-12-2026 18h05 (3).png", 900_000L, "Pictures/Gulp")
        val working = ready.copy(phase = RewindPhase.Working(0.42f, "Gulp dessine ton Rewind…"))
        val done = ready.copy(
            phase = RewindPhase.Done(
                SavedFile(Uri.parse("content://media/1"), "video/mp4", "Rewind 23-12-2026 18h05.mp4", 18_000_000L, "Movies/Gulp"),
                RewindPlan.totalMs(scenes),
            ),
        )
    }
}
