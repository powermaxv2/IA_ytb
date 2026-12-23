package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.ui.brand.FileGulp
import com.powermaxv2.ytdownloader.ui.brand.GulpColors
import com.powermaxv2.ytdownloader.ui.brand.GulpStyle
import com.powermaxv2.ytdownloader.ui.brand.drawFileGulp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w760dp-h200dp-xxhdpi")
class FileGulpScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** The whole gulp in one strip. */
    @Test fun frames() {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, Skin.CLASSIC) {
                val sheet = Palette.TextTertiary
                val line = Palette.Surface
                Row {
                    listOf(0.15f, 0.3f, 0.4f, 0.52f, 0.7f, 0.85f, 0.94f).forEach { t ->
                        Canvas(Modifier.padding(2.dp).size(104.dp)) { drawFileGulp(t, GulpStyle.Brand, sheet, GulpColors.Orange, line) }
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/file_gulp.png")
    }

    @Test fun theResultFollowsTheGulp() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { AppTheme(Platform.YOUTUBE, Skin.CLASSIC) { FileGulp(Modifier.size(104.dp), GulpColors.Orange) { Text("fait") } } }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onAllNodes(hasText("fait")).assertCountEquals(0)
        composeRule.mainClock.advanceTimeBy(1500)
        composeRule.onAllNodes(hasText("fait")).assertCountEquals(1)
    }
}
