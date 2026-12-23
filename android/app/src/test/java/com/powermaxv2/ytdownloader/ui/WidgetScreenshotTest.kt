package com.powermaxv2.ytdownloader.ui

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.entry.QuickTool
import com.powermaxv2.ytdownloader.core.entry.ToolEntry
import com.powermaxv2.ytdownloader.core.widget.ToolsWidget
import com.powermaxv2.ytdownloader.core.widget.WidgetPlan
import com.powermaxv2.ytdownloader.core.widget.WidgetTools
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.widget.WidgetConfigScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The widget at several sizes, light and dark, and its setup screen in the three skins. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class WidgetScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun light() = sizes("widget_light")

    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    @Test fun dark() = sizes("widget_dark")

    @Config(sdk = [28])
    @Test fun android9() = sizes("widget_android9")

    @Test fun classicSetup() = setup(Skin.CLASSIC, "classic_widget", WidgetTools.default)
    @Test fun paperSetup() = setup(Skin.PAPER, "paper_widget", listOf(QuickTool.READ, QuickTool.QR))
    @Test fun terminalSetup() = setup(Skin.TERMINAL, "terminal_widget", WidgetTools.default)

    /** The layout as the widget picker shows it, untouched: also the source of drawable-nodpi/widget_preview.webp. */
    @Test fun pickerPreview() {
        composeRule.setContent {
            Box(Modifier.size(320.dp, 84.dp)) {
                AndroidView({ View.inflate(it, R.layout.widget_tools, null) }, Modifier.fillMaxSize())
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/widget_preview.png")
    }

    @Test fun eachButtonOpensItsTool() {
        val context = RuntimeEnvironment.getApplication()
        val options = Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(320f, 84f), SizeF(60f, 60f))) }
        // Whichever size is drawn, the buttons that are visible open the tool they name.
        val views = ToolsWidget.views(context, listOf(QuickTool.LEVEL, QuickTool.BILL), options).apply(context, FrameLayout(context))
        views.findViewById<View>(R.id.widget_button_1).performClick()
        assertEquals(QuickTool.LEVEL, ToolEntry.opened(shadowOf(context).nextStartedActivity)?.tool)
        assertEquals("Niveau", views.findViewById<View>(R.id.widget_button_1).contentDescription)
        assertEquals(View.GONE, views.findViewById<View>(R.id.widget_button_3).visibility)
    }

    @Test fun choiceIsKeptPerWidgetAndForgottenWithIt() {
        val context = RuntimeEnvironment.getApplication()
        ToolsWidget.saveTools(context, 7, listOf(QuickTool.LEVEL))
        assertEquals(listOf(QuickTool.LEVEL), ToolsWidget.tools(context, 7))
        assertEquals(WidgetTools.default, ToolsWidget.tools(context, 8))
        ToolsWidget().onDeleted(context, intArrayOf(7))
        assertEquals(WidgetTools.default, ToolsWidget.tools(context, 7))
    }

    private fun sizes(name: String) {
        composeRule.setContent {
            Column(
                Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF5B7FA6), Color(0xFFB98A86)))).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Widget(360, 92)
                Widget(276, 60)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Widget(70, 92)
                    Widget(145, 92)
                    Widget(57, 57)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Widget(150, 200)
                    Widget(130, 130)
                }
                Widget(340, 210, listOf(QuickTool.READ, QuickTool.PDF, QuickTool.DOWNLOAD, QuickTool.COMPRESS))
                Widget(210, 60, listOf(QuickTool.COUNT, QuickTool.TRANSCRIBE, QuickTool.BILL, QuickTool.LEVEL))
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Composable
    private fun Widget(width: Int, height: Int, tools: List<QuickTool> = WidgetTools.default) {
        fun views(context: Context): RemoteViews = ToolsWidget.render(context, WidgetPlan.of(tools, width.toFloat(), height.toFloat()))
        AndroidView({ context -> FrameLayout(context).apply { addView(views(context).apply(context, this)) } }, Modifier.size(width.dp, height.dp))
    }

    private fun setup(skin: Skin, name: String, tools: List<QuickTool>) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    WidgetConfigScreen(tools, onToggle = {}, onDone = {})
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(3_000)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }
}
