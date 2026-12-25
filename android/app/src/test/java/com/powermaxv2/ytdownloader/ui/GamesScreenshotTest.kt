package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chess.ChessClock
import com.powermaxv2.ytdownloader.core.chess.Pace
import com.powermaxv2.ytdownloader.core.chess.Side
import com.powermaxv2.ytdownloader.core.darts.Dart
import com.powermaxv2.ytdownloader.core.darts.DartsGame
import com.powermaxv2.ytdownloader.core.scores.ScoreSheet
import com.powermaxv2.ytdownloader.core.words.WordLanguage
import com.powermaxv2.ytdownloader.core.words.WordList
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.chess.CHESS_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.chess.CHESS_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.chess.CHESS_TITLE
import com.powermaxv2.ytdownloader.ui.tools.chess.ChessClockScreen
import com.powermaxv2.ytdownloader.ui.tools.chess.ChessContent
import com.powermaxv2.ytdownloader.ui.tools.chess.ChessTab
import com.powermaxv2.ytdownloader.ui.tools.darts.DARTS_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.darts.DARTS_TITLE
import com.powermaxv2.ytdownloader.ui.tools.darts.DartsActions
import com.powermaxv2.ytdownloader.ui.tools.darts.DartsContent
import com.powermaxv2.ytdownloader.ui.tools.darts.DartsUiState
import com.powermaxv2.ytdownloader.ui.tools.darts.Landed
import com.powermaxv2.ytdownloader.ui.tools.scores.SCORES_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.scores.SCORES_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.scores.SCORES_TITLE
import com.powermaxv2.ytdownloader.ui.tools.scores.ScoresContent
import com.powermaxv2.ytdownloader.ui.tools.words.WORDS_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.words.WORDS_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.words.WORDS_TITLE
import com.powermaxv2.ytdownloader.ui.tools.words.WordsActions
import com.powermaxv2.ytdownloader.ui.tools.words.WordsContent
import com.powermaxv2.ytdownloader.ui.tools.words.WordsMode
import com.powermaxv2.ytdownloader.ui.tools.words.WordsUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The tools of the "Jeux" menu in the three skins, on a tall screen so that whole pages show. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class GamesScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicClock() = clock(Skin.CLASSIC)
    @Test fun paperClock() = clock(Skin.PAPER)
    @Test fun terminalClock() = clock(Skin.TERMINAL)

    @Test fun classicPace() = chess(Skin.CLASSIC, ChessTab.CLOCK)
    @Test @Config(qualifiers = TALL) fun classicMemo() = chess(Skin.CLASSIC, ChessTab.MEMO)
    @Test @Config(qualifiers = TALL) fun paperMemo() = chess(Skin.PAPER, ChessTab.MEMO)
    @Test @Config(qualifiers = TALL) fun terminalMemo() = chess(Skin.TERMINAL, ChessTab.MEMO)
    @Test @Config(qualifiers = TALL) fun paperChessTools() = chess(Skin.PAPER, ChessTab.TOOLS)

    @Test fun classicDarts() = darts(Skin.CLASSIC)
    @Test fun paperDarts() = darts(Skin.PAPER)
    @Test fun terminalDarts() = darts(Skin.TERMINAL)
    @Test fun classicDartsSetup() = tool(Skin.CLASSIC, "darts_setup", DARTS_TITLE, DARTS_COMMAND, null) { DartsContent(DartsUiState(), DartsActions()) }

    @Test fun classicWord() = words(Skin.CLASSIC, WordsMode.CHECK)
    @Test fun terminalWord() = words(Skin.TERMINAL, WordsMode.CHECK)
    @Test fun paperFind() = words(Skin.PAPER, WordsMode.FIND)

    @Test @Config(qualifiers = TALL) fun classicScores() = scores(Skin.CLASSIC)
    @Test @Config(qualifiers = TALL) fun terminalScores() = scores(Skin.TERMINAL)

    private fun clock(skin: Skin) = shot(skin, "clock") {
        val clock = ChessClock(Pace(3, 2)).press(Side.TOP, 0).press(Side.BOTTOM, 21_000).press(Side.TOP, 44_000)
        ChessClockScreen(clock, 52_000, {}, {}, {}, {}, PaddingValues(vertical = 24.dp))
    }

    private fun chess(skin: Skin, tab: ChessTab) = tool(skin, "chess_${tab.name.lowercase()}", CHESS_TITLE, CHESS_COMMAND, CHESS_SUBTITLE) {
        ChessContent(tab, ChessClock(Pace(3, 2)))
    }

    private fun darts(skin: Skin) = tool(skin, "darts", DARTS_TITLE, DARTS_COMMAND, null) {
        val t20 = Dart(20, 3)
        val game = DartsGame(listOf("Léa", "Tom"), darts = listOf(t20, t20, t20, Dart(5), t20, Dart(1), t20, t20, Dart(7), Dart(19, 3), Dart(19), Dart(3), Dart(17, 3)))
        DartsContent(DartsUiState(game = game, landed = listOf(Landed(0.18f, 0.54f, Dart(3, 3)))), DartsActions())
    }

    private fun words(skin: Skin, mode: WordsMode) = tool(skin, "words_${mode.name.lowercase()}", WORDS_TITLE, WORDS_COMMAND, WORDS_SUBTITLE) {
        val list = WordList(File("src/main/assets/words/fr.txt").readBytes(), WordLanguage.FRENCH)
        WordsContent(
            WordsUiState(mode, WordLanguage.FRENCH, "Chat", "zerbai?", "", list.check("chat"), list.find("zerbai?")),
            WordsActions(),
        )
    }

    private fun scores(skin: Skin) = tool(skin, "scores", SCORES_TITLE, SCORES_COMMAND, SCORES_SUBTITLE) {
        ScoresContent(ScoreSheet(listOf("Léa", "Tom", "")).add(0, 35).add(1, 120).add(2, -5))
    }

    private fun tool(skin: Skin, name: String, title: String, command: String, subtitle: String?, content: @Composable ColumnScope.() -> Unit) = shot(skin, name) {
        ToolScaffold(title, command, subtitle, onHome = {}, contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp), content = content)
    }

    private fun shot(skin: Skin, name: String, content: @Composable () -> Unit) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    content()
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(2_300)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/${skin.name.lowercase()}_$name.png")
    }

    private companion object {
        const val TALL = "w411dp-h1900dp-xhdpi"
    }
}
