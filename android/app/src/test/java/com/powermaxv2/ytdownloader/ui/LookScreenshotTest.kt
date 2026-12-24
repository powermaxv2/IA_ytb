package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Settings
import com.powermaxv2.ytdownloader.ui.brand.drawGulpMark
import com.powermaxv2.ytdownloader.ui.brand.gulpStyleOf
import com.powermaxv2.ytdownloader.ui.hub.HomeContent
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.simple.SimpleHome
import com.powermaxv2.ytdownloader.ui.simple.SimpleToolFrame
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.skin.tokensFor
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The interfaces to collect, "Pour mamie", their marks and icons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class LookScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val collected = listOf(Look.PIXEL, Look.NOTEBOOK, Look.NEON)

    @Test fun pixelHome() = home(Look.PIXEL)
    @Test fun notebookHome() = home(Look.NOTEBOOK)
    @Test fun neonHome() = home(Look.NEON)
    @Test fun pixelTool() = tool(Look.PIXEL)
    @Test fun notebookTool() = tool(Look.NOTEBOOK)
    @Test fun neonTool() = tool(Look.NEON)

    @Test fun simpleHome() = shot(Look.SIMPLE, "simple_home") {
        SimpleHome(Settings(look = Look.SIMPLE, simpleName = "Mamie"), PaddingValues(vertical = 18.dp), hour = 10, onOpen = {}, onSettings = {})
    }

    @Test fun simpleTool() = shot(Look.SIMPLE, "simple_tool") { SimpleToolFrame(PaddingValues(0.dp), {}) { SampleTool() } }

    @Test fun simpleSettings() = settings(Settings(look = Look.SIMPLE, simpleName = "Mamie", simpleTools = listOf(ToolRegistry.TIMER, ToolRegistry.SCANNER)), "simple_settings")
    @Test fun neonSettings() = settings(Settings(look = Look.NEON, matchIcon = true), "neon_settings")

    /** The four ways to swallow, picture by picture. */
    @Test fun ways() {
        composeRule.setContent {
            Column(Modifier.background(Color(0xFF888888)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf(Look.CLASSIC) + collected).forEach { look ->
                    val style = gulpStyleOf(look, tokensFor(look).youtubeAccent.start)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0f, 0.24f, 0.34f, 0.44f, 0.55f, 0.68f, 0.8f, 1f).forEach { t -> Canvas(Modifier.size(44.dp)) { drawGulpMark(size.minDimension, t, style) } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        R.drawable.ic_launcher_background to R.drawable.ic_launcher_foreground,
                        R.drawable.ic_pixel_background to R.drawable.ic_pixel_foreground,
                        R.drawable.ic_notebook_background to R.drawable.ic_notebook_foreground,
                        R.drawable.ic_neon_background to R.drawable.ic_neon_foreground,
                    ).forEach { (back, front) ->
                        Box(Modifier.size(90.dp)) {
                            Image(painterResource(back), null, Modifier.fillMaxSize())
                            Image(painterResource(front), null, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/look_ways.png")
    }

    private fun home(look: Look) = shot(look, "${look.name.lowercase()}_home") {
        HomeContent(ToolRegistry.tools, lastUsedId = ToolRegistry.QR_CODE, onOpen = {}, onStar = {}, onSettings = {}, contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp))
    }

    private fun tool(look: Look) = shot(look, "${look.name.lowercase()}_tool") { SampleTool() }

    private fun settings(settings: Settings, name: String) = shot(settings.look, name) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsInterfaceSection(settings) {}
            SettingsLanguageSection(null) {}
        }
    }

    @Composable
    private fun SampleTool() = CourseScreenshotTest.Sample()

    private fun shot(look: Look, name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, look) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    content()
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }
}
