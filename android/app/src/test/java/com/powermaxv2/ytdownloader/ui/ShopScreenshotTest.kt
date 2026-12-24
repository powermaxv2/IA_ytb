package com.powermaxv2.ytdownloader.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.shop.Shop
import com.powermaxv2.ytdownloader.core.shop.ShopColor
import com.powermaxv2.ytdownloader.core.shop.ShopDoc
import com.powermaxv2.ytdownloader.core.shop.ShopFonts
import com.powermaxv2.ytdownloader.core.shop.ShopPrint
import com.powermaxv2.ytdownloader.core.shop.ShopPrintTest
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.shop.SHOP_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.shop.SHOP_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.shop.SHOP_TITLE
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopActions
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopContent
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopFrontDrawing
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopPreview
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopTab
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/** Gulp Boutique, screen by screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1300dp-xxhdpi", application = android.app.Application::class)
class ShopScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val shop = ShopPrintTest.SAMPLE
    private val green = shop.copy(color = ShopColor.GREEN)

    private fun printed(shop: Shop, doc: ShopDoc): ShopUiState {
        val context: Context = ApplicationProvider.getApplicationContext()
        val sheet = ShopPrint(shop, ShopFonts.of(context, shop.style)).sheet(doc)
        return ShopUiState(shop, ShopTab.PRINT, doc = doc, preview = ShopPreview(doc, List(sheet.pages) { sheet.bitmap(it, 720).asImageBitmap() }))
    }

    @Test fun empty() = shot(Look.CLASSIC, "shop_empty", ShopUiState())
    @Test fun form() = shot(Look.CLASSIC, "shop_form", ShopUiState(shop))
    @Test fun formPaper() = shot(Look.PAPER, "shop_form_paper", ShopUiState(green))
    @Test fun formTerminal() = shot(Look.TERMINAL, "shop_form_terminal", ShopUiState(green))
    @Test fun menu() = shot(Look.CLASSIC, "shop_menu", ShopUiState(shop, ShopTab.MENU))
    @Test fun menuEmpty() = shot(Look.PAPER, "shop_menu_empty", ShopUiState(shop.copy(menu = ""), ShopTab.MENU))
    @Test fun print() = shot(Look.CLASSIC, "shop_print", printed(shop, ShopDoc.POSTER))
    @Test fun printTerminal() = shot(Look.TERMINAL, "shop_print_terminal", printed(green, ShopDoc.MENU))
    @Test fun replies() = shot(Look.PAPER, "shop_replies", ShopUiState(green, ShopTab.REPLIES, now = LocalDateTime.of(2026, 1, 5, 12, 0)))

    @Test fun frontLoop() {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, Look.CLASSIC) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(0.1f, 0.35f, 0.6f, 0.85f).forEachIndexed { i, at -> ShopFrontDrawing(shop.copy(color = ShopColor.entries[i * 2]), { at }, Modifier.fillMaxWidth()) }
                }
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/shop_front_loop.png")
    }

    private fun shot(look: Look, name: String, state: ShopUiState) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, look) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    ToolScaffold(SHOP_TITLE, SHOP_COMMAND, SHOP_SUBTITLE, onHome = {}, contentPadding = PaddingValues(16.dp)) {
                        ShopContent(state, ShopActions())
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(3_300)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }
}
