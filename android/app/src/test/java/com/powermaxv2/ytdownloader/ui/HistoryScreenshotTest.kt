package com.powermaxv2.ytdownloader.ui

import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.history.HistoryEntry
import com.powermaxv2.ytdownloader.core.history.HistoryFacts
import com.powermaxv2.ytdownloader.core.history.HistoryKind
import com.powermaxv2.ytdownloader.core.history.HistoryQuery
import com.powermaxv2.ytdownloader.core.history.SavingsState
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.history.HistoryActions
import com.powermaxv2.ytdownloader.ui.tools.history.HistoryContent
import com.powermaxv2.ytdownloader.ui.tools.history.HistoryUiState
import com.powermaxv2.ytdownloader.ui.tools.history.MilestoneCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** "Le ventre de Gulp" in the three skins: empty, full, a milestone passed, the list with a missing file, the card. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class HistoryScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicEmpty() = shot(Skin.CLASSIC, "classic_history_empty", HistoryUiState(latest = emptyList()))
    @Test fun paperEmpty() = shot(Skin.PAPER, "paper_history_empty", HistoryUiState(latest = emptyList()))
    @Test fun terminalEmpty() = shot(Skin.TERMINAL, "terminal_history_empty", HistoryUiState(latest = emptyList()))

    @Test fun classicFull() = shot(Skin.CLASSIC, "classic_history_full", full())
    @Test fun paperFull() = shot(Skin.PAPER, "paper_history_full", full())
    @Test fun terminalFull() = shot(Skin.TERMINAL, "terminal_history_full", full())

    @Test fun classicList() = shot(Skin.CLASSIC, "classic_history_list", full(), first = 2, open = 12)
    @Test fun paperList() = shot(Skin.PAPER, "paper_history_list", full().copy(forgotten = 1), first = 2, open = 12)
    @Test fun terminalList() = shot(Skin.TERMINAL, "terminal_history_list", full(), first = 2, open = 12)

    @Test fun classicBottom() = shot(Skin.CLASSIC, "classic_history_bottom", full(), first = 14)

    /** Files still falling: the mouth is open, the liquid moves. */
    @Test fun classicFalling() {
        composeRule.mainClock.autoAdvance = false
        show(Skin.CLASSIC, full(), HistoryActions(), LazyListState(), null, millis = 1_100)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/classic_history_falling.png")
    }

    private val passed get() = full(SavingsState(5_230_000_000, 3_100_000_000, celebrate = 4))

    @Test fun classicMilestone() = shot(Skin.CLASSIC, "classic_history_milestone", passed)
    @Test fun paperMilestone() = shot(Skin.PAPER, "paper_history_milestone", passed)
    @Test fun terminalMilestone() = shot(Skin.TERMINAL, "terminal_history_milestone", passed)

    @Test fun smallCard() = card(1, "history_card_100mo")
    @Test fun bigCard() = card(6, "history_card_50go")

    @Test fun aRowUnfoldsAndForgets() {
        val gone = ArrayList<Long>()
        show(Skin.CLASSIC, full(), HistoryActions(onForget = { gone += it.id }), LazyListState(2), null)
        composeRule.onNodeWithText("Bail appartement signé.pdf").performClick()
        composeRule.mainClock.advanceTimeBy(1_500)
        composeRule.onNodeWithContentDescription("Retirer de l'historique").performClick()
        composeRule.runOnIdle { assertEquals(listOf(12L), gone) }
    }

    private fun shot(skin: Skin, name: String, state: HistoryUiState, first: Int = 0, open: Long? = null) {
        show(skin, state, HistoryActions(exists = { it.id != 11L }), LazyListState(first), open)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    // A 320 dp phone with big letters: nothing is cut.
    @Test fun smallTop() = small("history_top", passed)
    @Test fun smallList() = small("history_list", full().copy(forgotten = 2), first = 2, open = 12)

    private fun small(name: String, state: HistoryUiState, first: Int = 0, open: Long? = null) {
        smallPhoneBigLetters()
        val skin = mutableStateOf(Skin.CLASSIC)
        show({ skin.value }, state, HistoryActions(exists = { it.id != 11L }), LazyListState(first), open)
        val cut = Skin.entries.flatMap { s ->
            skin.value = s
            composeRule.mainClock.advanceTimeBy(3_000)
            composeRule.waitForIdle()
            composeRule.cutTexts("${s.name.lowercase()}_$name")
        }
        assertEquals(emptyList<String>(), cut)
    }

    private fun show(skin: Skin, state: HistoryUiState, actions: HistoryActions, list: LazyListState, open: Long?, millis: Long = 7_000) =
        show({ skin }, state, actions, list, open, millis)

    private fun show(skin: () -> Skin, state: HistoryUiState, actions: HistoryActions, list: LazyListState, open: Long?, millis: Long = 7_000) {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin()) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    CompositionLocalProvider(LocalSendTarget provides SendTarget(ToolRegistry.HISTORY) { _, _ -> }) {
                        HistoryContent(state, actions, onHome = {}, contentPadding = PaddingValues(vertical = 24.dp), listState = list, initiallyOpen = open)
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(millis)
        if (composeRule.mainClock.autoAdvance) composeRule.waitForIdle()
    }

    private fun card(level: Int, name: String) {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val display: Typeface? = ResourcesCompat.getFont(context, R.font.bricolage_extrabold)
        val text: Typeface? = ResourcesCompat.getFont(context, R.font.bricolage_semibold)
        val bitmap = MilestoneCard.draw(level, HistoryKind.entries, display, text)
        composeRule.setContent { Image(bitmap.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val NOW = 1_798_030_800_000L

        fun entry(id: Long, name: String, mime: String, size: Long, hoursAgo: Long, tool: String) =
            HistoryEntry(id, "content://media/external/file/$id", name, mime, size, NOW - hoursAgo * HOUR, tool)

        val files = listOf(
            entry(12, "Bail appartement signé.pdf", "application/pdf", 182_000, 1, ToolRegistry.SIGN_PDF),
            entry(11, "Vacances à Nice (compressé).mp4", "video/mp4", 312_000_000, 2, ToolRegistry.COMPRESSOR),
            entry(10, "collage-4-photos.jpg", "image/jpeg", 612_000, 3, ToolRegistry.COLLAGE),
            entry(9, "Soleil d'été (sonnerie).mp3", "audio/mpeg", 482_000, 26, ToolRegistry.RINGTONES),
            entry(8, "chat-qui-saute (GIF).gif", "image/gif", 2_350_000, 27, ToolRegistry.GIF_MAKER),
            entry(7, "Photos du dimanche.zip", "application/zip", 41_000_000, 28, ToolRegistry.COMPRESSOR),
            entry(6, "concert-lyon (0m50s-2m25s).mp4", "video/mp4", 89_000_000, 75, ToolRegistry.TRIMMER),
            entry(5, "Scan 10-10-2026 14h32.pdf", "application/pdf", 1_150_000, 76, ToolRegistry.SCANNER),
            entry(4, "Rome_005.jpg", "image/jpeg", 3_300_000, 77, ToolRegistry.IMAGE_RESIZER),
        )

        fun full(savings: SavingsState = SavingsState(1_240_000_000, 310_000_000)) = HistoryUiState(
            latest = files,
            view = HistoryFacts.view(files, HistoryQuery(), ZoneId.of("Europe/Paris"), NOW) { ToolRegistry.find(it)?.name ?: "" },
            savings = savings,
        )
    }
}
