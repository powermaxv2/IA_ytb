package com.powermaxv2.ytdownloader.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.ui.tools.chess.ChessTool
import com.powermaxv2.ytdownloader.ui.tools.darts.DartsTool
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real tools of the "Jeux" menu, played with the finger. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class GamesPlayTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun open(tool: @Composable (MainViewModel) -> Unit) {
        val vm = MainViewModel(RuntimeEnvironment.getApplication())
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AppTheme(Platform.YOUTUBE, Skin.CLASSIC) { tool(vm) } }
        settle()
    }

    private fun settle() = composeRule.mainClock.advanceTimeBy(1_500)

    @Test fun aDartCountsWhereItLands() {
        open { DartsTool(it) }
        composeRule.onNodeWithText("Commencer").performScrollTo().performClick()
        settle()
        val board = composeRule.onNodeWithContentDescription("Cible : touche l'endroit où la fléchette s'est plantée")
        board.performScrollTo().performTouchInput { click(center) }
        settle()
        composeRule.onNodeWithText("= 50").assertExists()
        // Straight up, in the ring of the triples.
        board.performTouchInput { click(center - Offset(0f, width / 2f * 0.86f * 0.57f)) }
        settle()
        composeRule.onNodeWithText("T20").assertExists()
        composeRule.onNodeWithText("= 110").assertExists()
        composeRule.onNodeWithText("Annuler").performScrollTo().performClick()
        settle()
        composeRule.onNodeWithText("= 50").assertExists()
    }

    @Test fun theClockChangesSides() {
        open { ChessTool(it) }
        composeRule.onNodeWithText("Ouvrir la pendule").performScrollTo().performClick()
        settle()
        val waiting = "Les noirs touchent ici pour lancer les blancs"
        composeRule.onAllNodes(hasContentDescription(waiting, substring = true))[0].performTouchInput { down(center); up() }
        settle()
        val turn = composeRule.onNode(hasContentDescription("À toi, touche quand tu as joué", substring = true))
        turn.assertIsDisplayed().performTouchInput { down(center); up() }
        settle()
        composeRule.onNodeWithText("1 coup").assertExists()
        composeRule.onNodeWithContentDescription("Pause").performClick()
        settle()
        composeRule.onAllNodes(hasContentDescription("En pause", substring = true))[0].assertExists()
    }
}
