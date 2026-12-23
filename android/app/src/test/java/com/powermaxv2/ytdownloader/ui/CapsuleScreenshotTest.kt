package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.vault.Capsule
import com.powermaxv2.ytdownloader.core.vault.CapsuleDraft
import com.powermaxv2.ytdownloader.core.vault.CapsulePick
import com.powermaxv2.ytdownloader.core.vault.VaultItem
import com.powermaxv2.ytdownloader.core.vault.VaultPhase
import com.powermaxv2.ytdownloader.core.vault.VaultUiState
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.vault.VAULT_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.vault.VAULT_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.vault.VAULT_TITLE
import com.powermaxv2.ytdownloader.ui.tools.vault.VaultActions
import com.powermaxv2.ytdownloader.ui.tools.vault.VaultContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The time capsules of the Coffre-fort in the three skins: the list, the one being written, the one that opens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1200dp-xhdpi", application = android.app.Application::class)
class CapsuleScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicList() = shot(Skin.CLASSIC, "classic_capsule_list", list)
    @Test fun paperList() = shot(Skin.PAPER, "paper_capsule_list", list)
    @Test fun terminalList() = shot(Skin.TERMINAL, "terminal_capsule_list", list)

    @Test fun classicEditor() = shot(Skin.CLASSIC, "classic_capsule_editor", editor)
    @Test fun paperEditor() = shot(Skin.PAPER, "paper_capsule_editor", editor)
    @Test fun terminalEditor() = shot(Skin.TERMINAL, "terminal_capsule_editor", editor)

    @Test fun classicOpened() = shot(Skin.CLASSIC, "classic_capsule_opened", opened)
    @Test fun paperOpened() = shot(Skin.PAPER, "paper_capsule_opened", opened)
    @Test fun terminalOpened() = shot(Skin.TERMINAL, "terminal_capsule_opened", opened)

    /** Half way through the opening. */
    @Test fun classicOpening() = shot(Skin.CLASSIC, "classic_capsule_opening", opened, at = 1_080)

    private fun shot(skin: Skin, name: String, state: VaultUiState, at: Long = 3_000) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    ToolScaffold(
                        title = VAULT_TITLE,
                        command = VAULT_COMMAND,
                        subtitle = VAULT_SUBTITLE,
                        onHome = {},
                        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
                    ) { VaultContent(state, entered = 0, actions = VaultActions()) }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(at)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        const val DAY = 86_400_000L
        const val NOW = 1_798_000_000_000L
        private fun file(i: Int, name: String, mime: String) = VaultItem("%032x".format(i), name, mime, 1_200_000L, 1_000L + i, hasThumb = false)
        private val holidays = Capsule(
            "a", "Vacances à Biarritz", "On avait promis de revenir. Alors, on y retourne quand ?", NOW - DAY, NOW - 366 * DAY,
            files = listOf(file(1, "plage.jpg", "image/jpeg"), file(2, "coucher.jpg", "image/jpeg"), file(3, "vocal.ogg", "audio/ogg")),
            opened = true,
        )
        val list = VaultUiState(
            phase = VaultPhase.Open,
            now = NOW,
            capsules = listOf(
                Capsule("b", "Lettre à moi-même", "", NOW - 1_000, NOW - 90 * DAY),
                Capsule("c", "Pour les 18 ans de Léa, à ouvrir tous ensemble", "", NOW + 800 * DAY, NOW - 300 * DAY),
                holidays,
            ),
            capsuleToDelete = "c",
        )
        val editor = VaultUiState(
            phase = VaultPhase.Open,
            now = NOW,
            draft = CapsuleDraft(
                note = "Si tu lis ça, c'est qu'on a tenu un an.",
                date = LocalDate.now().plusMonths(12),
                picks = listOf(CapsulePick("u1", "IMG_2041.jpg", "image/jpeg", 1), CapsulePick("u2", "vocal du 23.ogg", "audio/ogg", 1)),
                remind = true,
                message = "Une seule vidéo ou un seul vocal par capsule.",
            ),
        )
        val opened = VaultUiState(phase = VaultPhase.Open, now = NOW, capsules = listOf(holidays), capsuleShown = "a", capsuleFresh = true)
    }
}
