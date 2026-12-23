package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chat.ChatPhase
import com.powermaxv2.ytdownloader.core.quiz.QuizCard
import com.powermaxv2.ytdownloader.core.quiz.QuizEngine
import com.powermaxv2.ytdownloader.core.quiz.QuizGame
import com.powermaxv2.ytdownloader.core.quiz.QuizKind
import com.powermaxv2.ytdownloader.core.quiz.QuizPhase
import com.powermaxv2.ytdownloader.core.quiz.QuizPlayer
import com.powermaxv2.ytdownloader.core.quiz.QuizPool
import com.powermaxv2.ytdownloader.core.quiz.QuizPoolResult
import com.powermaxv2.ytdownloader.core.quiz.QuizSample
import com.powermaxv2.ytdownloader.core.quiz.QuizSeat
import com.powermaxv2.ytdownloader.core.quiz.QuizTimer
import com.powermaxv2.ytdownloader.core.quiz.QuizUiState
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.chat.personColor
import com.powermaxv2.ytdownloader.ui.tools.quiz.CHAT_QUIZ_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.quiz.CHAT_QUIZ_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.quiz.CHAT_QUIZ_TITLE
import com.powermaxv2.ytdownloader.ui.tools.quiz.QuizActions
import com.powermaxv2.ytdownloader.ui.tools.quiz.QuizContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Qui a écrit ça ?" in the three skins: empty, settings, passing the phone, question, reveal, podium. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class QuizScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val names = listOf("Léa", "Hugo", "Inès", "Théo")
    private val setup = QuizUiState(QuizPhase.Setup, "Coloc Belleville", true, pool, listOf("Inès", "Camille", "").mapIndexed { i, n -> QuizSeat(i, n) })

    /** A game whose first question is of [kind]. */
    private fun game(kind: QuizKind = QuizKind.QUOTE, players: List<String> = names, long: Boolean = false): QuizGame {
        val deck = QuizEngine.deck(pool, 12, seed = 4)
        val first = deck.first { it.kind == kind && (!long || it.quote.orEmpty().length > 60) }
        return QuizGame.start(players, listOf(first) + (deck - first), 12, people = 2)!!
    }

    private fun playing(game: QuizGame, timer: QuizTimer = QuizTimer.NONE, deadline: Long = 0) =
        QuizUiState(QuizPhase.Playing, pool = pool, game = game, timer = timer, deadline = deadline)

    private fun over(vararg scores: Pair<String, Int>) = playing(
        game().copy(players = scores.mapIndexed { i, (n, s) -> QuizPlayer(i, n, score = s, best = 2, right = s) }).stop(),
    )

    private fun right(game: QuizGame) = game.show().let { it.answer(it.current.answer) }
    private fun wrong(game: QuizGame) = game.show().let { it.answer((it.current.answer + 1) % it.current.choices.size) }

    @Test fun classicIdle() = shot(Skin.CLASSIC, "classic_quiz_idle", QuizUiState())
    @Test fun paperIdle() = shot(Skin.PAPER, "paper_quiz_idle", QuizUiState())
    @Test fun terminalIdle() = shot(Skin.TERMINAL, "terminal_quiz_idle", QuizUiState())

    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun classicSetup() = shot(Skin.CLASSIC, "classic_quiz_setup", setup)
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun paperSetup() = shot(Skin.PAPER, "paper_quiz_setup", setup)
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    @Test fun terminalSetup() = shot(Skin.TERMINAL, "terminal_quiz_setup", setup)

    @Test fun classicPass() = shot(Skin.CLASSIC, "classic_quiz_pass", playing(game()))
    @Test fun paperPass() = shot(Skin.PAPER, "paper_quiz_pass", playing(game()))
    @Test fun terminalPass() = shot(Skin.TERMINAL, "terminal_quiz_pass", playing(game()))

    @Test fun classicQuestion() = shot(Skin.CLASSIC, "classic_quiz_question", playing(game().show(), QuizTimer.LONG, 14_200 + 100))
    @Test fun paperQuestion() = shot(Skin.PAPER, "paper_quiz_question", playing(game(long = true).show()))
    @Test fun terminalQuestion() = shot(Skin.TERMINAL, "terminal_quiz_question", playing(game(QuizKind.FASTEST).show()))
    @Test fun paperMidnight() = shot(Skin.PAPER, "paper_quiz_midnight", playing(game(QuizKind.MIDNIGHT).show()))

    @Test fun classicReveal() = shot(Skin.CLASSIC, "classic_quiz_reveal", playing(right(game())))
    @Test fun paperReveal() = shot(Skin.PAPER, "paper_quiz_reveal", playing(wrong(game())))
    @Test fun terminalReveal() = shot(Skin.TERMINAL, "terminal_quiz_reveal", playing(right(game())))

    @Test fun classicPodium() = shot(Skin.CLASSIC, "classic_quiz_podium", over("Léa" to 5, "Hugo" to 3, "Inès" to 6, "Théo" to 1))
    @Test fun classicConfetti() = shot(Skin.CLASSIC, "classic_quiz_confetti", over("Léa" to 5, "Hugo" to 3, "Inès" to 6), afterMs = 2_300)
    @Test fun paperPodium() = shot(Skin.PAPER, "paper_quiz_podium", over("Léa" to 5, "Maximilien-Alexandre" to 5, "Inès" to 2))
    @Test fun terminalPodium() = shot(Skin.TERMINAL, "terminal_quiz_podium", over("Léa" to 5, "Hugo" to 3))
    @Test fun classicSolo() = shot(Skin.CLASSIC, "classic_quiz_solo", over("Léa" to 8))
    @Test fun classicEmoji() = shot(Skin.CLASSIC, "classic_quiz_emoji", playing(game(QuizKind.EMOJI).show()))
    @Test fun classicLoading() = shot(Skin.CLASSIC, "classic_quiz_loading", QuizUiState(QuizPhase.Loading))
    @Test fun classicFailed() = shot(Skin.CLASSIC, "classic_quiz_failed", QuizUiState(QuizPhase.Failed(QuizEngine.tooFew(3))))

    /** The card halfway: the question must not show through before the edge. */
    @Test fun classicFlip() {
        var state by mutableStateOf(playing(game()))
        content(Skin.CLASSIC) { state }
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            state = playing(game().show())
            Snapshot.sendApplyNotifications()
        }
        composeRule.mainClock.advanceTimeBy(220)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/classic_quiz_flip.png")
    }

    @Test fun sharedPicture() {
        val game = over("Léa" to 5, "Hugo" to 3, "Inès" to 6, "Maximilien-Alexandre" to 1).game!!
        QuizCard.draw(RuntimeEnvironment.getApplication(), game) { personColor(it).toArgb() }.captureRoboImage("build/outputs/roborazzi/quiz_card.png")
    }

    // A 320 dp phone with big letters: nothing is cut.
    @Test fun smallIdle() = small("quiz_idle", QuizUiState())
    @Test fun smallSetup() = small("quiz_setup", setup)
    @Test fun smallPass() = small("quiz_pass", playing(game()))
    @Test fun smallQuestion() = small("quiz_question", playing(game(long = true).show(), QuizTimer.LONG, 14_300))
    @Test fun smallReveal() = small("quiz_reveal", playing(wrong(game())))
    @Test fun smallPodium() = small("quiz_podium", over("Léa" to 5, "Maximilien-Alexandre" to 5, "Inès" to 2, "Théo" to 1))

    private fun small(name: String, state: QuizUiState) {
        smallPhoneBigLetters()
        composeRule.mainClock.autoAdvance = false
        var skin by mutableStateOf(Skin.CLASSIC)
        content({ skin }) { state }
        val cut = Skin.entries.flatMap { s ->
            skin = s
            Snapshot.sendApplyNotifications()
            composeRule.mainClock.advanceTimeBy(6_000)
            composeRule.cutTexts("${s.name.lowercase()}_$name", setOf("Maximilien-Alexandre"))
        }
        assertEquals(emptyList<String>(), cut)
    }

    private fun content(skin: Skin, state: () -> QuizUiState) = content({ skin }, state)

    private fun content(skin: () -> Skin, state: () -> QuizUiState) = composeRule.setContent {
        AppTheme(Platform.YOUTUBE, skin()) {
            Box(Modifier.fillMaxSize()) {
                SkinBackground()
                ToolScaffold(
                    title = CHAT_QUIZ_TITLE,
                    command = CHAT_QUIZ_COMMAND,
                    subtitle = CHAT_QUIZ_SUBTITLE.takeIf { state().phase != QuizPhase.Playing },
                    onHome = {},
                    contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
                ) {
                    QuizContent(state(), QuizActions())
                }
            }
        }
    }

    private fun shot(skin: Skin, name: String, state: QuizUiState, afterMs: Long = 6_000) {
        composeRule.mainClock.autoAdvance = false
        content(skin) { state }
        composeRule.mainClock.advanceTimeBy(afterMs)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val pool: QuizPool by lazy { (QuizEngine.pool((QuizSample.load() as ChatPhase.Ready).stats) as QuizPoolResult.Ready).pool }
    }
}
