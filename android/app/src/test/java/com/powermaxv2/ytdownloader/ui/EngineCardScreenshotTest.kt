package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.engine.EnginePack
import com.powermaxv2.ytdownloader.core.engine.PackState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The installation card, in each of its states. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1100dp-xxhdpi", application = android.app.Application::class)
class EngineCardScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classic() = shot(Look.CLASSIC)
    @Test fun paper() = shot(Look.PAPER)
    @Test fun terminal() = shot(Look.TERMINAL)

    private fun shot(look: Look) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, look) {
                Column(Modifier.fillMaxWidth().background(Palette.Background).padding(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    listOf(
                        PackState.Asking(EnginePack.MEDIA, 49_491_466),
                        PackState.Working(EnginePack.MEDIA, 31_000_000, 49_491_466),
                        PackState.Working(EnginePack.MEDIA, 49_491_466, 49_491_466, unpacking = true),
                        PackState.Failed(EnginePack.MEDIA, "La connexion a coupé. Ce qui est déjà arrivé est gardé."),
                    ).forEach { EngineCard(it, {}, {}) }
                    listOf(0.05f, 0.18f, 0.3f).forEach { at -> EngineMealDrawing(true) { at } }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/engine_${look.name.lowercase()}.png")
    }
}
