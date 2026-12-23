package com.powermaxv2.ytdownloader.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.warranty.ReminderChoice
import com.powermaxv2.ytdownloader.core.warranty.Warranty
import com.powermaxv2.ytdownloader.core.warranty.WarrantyDraft
import com.powermaxv2.ytdownloader.core.warranty.WarrantyExport
import com.powermaxv2.ytdownloader.core.warranty.WarrantyExportState
import com.powermaxv2.ytdownloader.core.warranty.WarrantyScreen
import com.powermaxv2.ytdownloader.core.warranty.WarrantyUiState
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.warranty.LocalWarrantyPhoto
import com.powermaxv2.ytdownloader.ui.tools.warranty.WarrantyActions
import com.powermaxv2.ytdownloader.ui.tools.warranty.WarrantyContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Tickets et garanties in the three skins: nothing yet, the list, a card, the editor. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class WarrantyScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicEmpty() = shot(Skin.CLASSIC, empty, "classic_warranty_empty")
    @Test fun paperEmpty() = shot(Skin.PAPER, empty, "paper_warranty_empty")
    @Test fun terminalEmpty() = shot(Skin.TERMINAL, empty, "terminal_warranty_empty")

    @Test fun classicPrinting() = shot(Skin.CLASSIC, empty, "classic_warranty_printing", at = 750)

    @Test fun classicList() = shot(Skin.CLASSIC, list, "classic_warranty_list")
    @Test fun paperList() = shot(Skin.PAPER, list, "paper_warranty_list")
    @Test fun terminalList() = shot(Skin.TERMINAL, list, "terminal_warranty_list")

    @Test fun classicListMore() = shot(
        Skin.CLASSIC,
        list.copy(undo = washer, draft = draft, items = items.take(2) + items.last(), damaged = true),
        "classic_warranty_list_more",
    )

    @Test fun classicCard() = shot(Skin.CLASSIC, card, "classic_warranty_card", tall = true)
    @Test fun paperCard() = shot(Skin.PAPER, card, "paper_warranty_card", tall = true)
    @Test fun terminalCard() = shot(Skin.TERMINAL, card, "terminal_warranty_card", tall = true)
    @Test fun paperCardExported() = shot(Skin.PAPER, card.copy(export = exported), "paper_warranty_card_exported", tall = true, alerts = false)

    @Test fun classicEdit() = shot(Skin.CLASSIC, edit, "classic_warranty_edit", tall = true)
    @Test fun paperEdit() = shot(Skin.PAPER, edit, "paper_warranty_edit", tall = true)
    @Test fun terminalEdit() = shot(Skin.TERMINAL, edit, "terminal_warranty_edit", tall = true)

    @Test fun paperDatePicker() {
        show(Skin.PAPER, edit, true, WarrantyActions())
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithContentDescription("Changer la date", useUnmergedTree = true).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Choisir").assertExists()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/paper_warranty_date.png")
    }

    @Test fun theTicketRollsBackBeforeTheCardCloses() {
        var closed = 0
        show(Skin.CLASSIC, card, true, WarrantyActions(onCloseCard = { closed++ }))
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.onNodeWithText("Ranger le ticket").performClick()
        composeRule.onNodeWithText("Ranger le ticket").performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle { assertEquals(1, closed) }
    }

    @Test fun exportedSheet() {
        val file = File("build/outputs/roborazzi/warranty_sheet.jpg").apply { parentFile!!.mkdirs() }
        val photo = File.createTempFile("receipt", ".jpg")
        photo.outputStream().use { receipt.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        file.outputStream().use { WarrantyExport.sheet(washer, photo).compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }

    // A 320 dp phone with big letters: nothing is cut.
    @Test fun smallEmpty() = small("warranty_empty", empty)
    @Test fun smallList() = small("warranty_list", list.copy(undo = washer, draft = draft))
    @Test fun smallCard() = small("warranty_card", card)
    @Test fun smallEdit() = small("warranty_edit", edit)

    private fun small(name: String, state: WarrantyUiState) {
        smallPhoneBigLetters()
        composeRule.mainClock.autoAdvance = false
        val skin = mutableStateOf(Skin.CLASSIC)
        show({ skin.value }, state, true, WarrantyActions())
        val cut = Skin.entries.flatMap { s ->
            skin.value = s
            Snapshot.sendApplyNotifications()
            composeRule.mainClock.advanceTimeBy(3_000)
            composeRule.cutTexts("${s.name.lowercase()}_$name", items.map { it.name }.toSet())
        }
        assertEquals(emptyList<String>(), cut)
    }

    private fun show(skin: Skin, state: WarrantyUiState, alerts: Boolean, actions: WarrantyActions) = show({ skin }, state, alerts, actions)

    private fun show(skin: () -> Skin, state: WarrantyUiState, alerts: Boolean, actions: WarrantyActions) = composeRule.setContent {
        AppTheme(Platform.YOUTUBE, skin()) {
            Box(Modifier.fillMaxSize()) {
                SkinBackground()
                CompositionLocalProvider(
                    LocalSendTarget provides SendTarget(ToolRegistry.WARRANTIES) { _, _ -> },
                    LocalWarrantyPhoto provides { _, modifier, scale ->
                        Image(receipt.asImageBitmap(), contentDescription = null, contentScale = scale, modifier = modifier)
                    },
                ) {
                    WarrantyContent(state, today, alerts, actions, onHome = {}, contentPadding = PaddingValues(vertical = 24.dp))
                }
            }
        }
    }

    private fun shot(skin: Skin, state: WarrantyUiState, name: String, tall: Boolean = false, alerts: Boolean = true, at: Long = 2_500) {
        if (tall) org.robolectric.RuntimeEnvironment.setQualifiers("w411dp-h1350dp-xxhdpi")
        composeRule.mainClock.autoAdvance = false
        show(skin, state, alerts, WarrantyActions())
        composeRule.mainClock.advanceTimeBy(at)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val today: LocalDate = LocalDate.of(2026, 6, 15)

        fun card(n: Int, name: String, store: String, purchase: String, months: Int, photo: Boolean = true) = Warranty(
            id = "0a1b2c3d-000$n", name = name, store = store, purchase = LocalDate.parse(purchase), months = months,
            photos = if (photo) listOf("0a1b2c3d-000$n.jpg", "0a1b2c3d-001$n.jpg") else emptyList(),
        )

        val washer = card(1, "Lave-linge Bosch Série 6", "Darty", "2024-11-20", 24)
            .copy(priceCents = 64_999, note = "Série FD 9907 00123\nSAV : 01 23 45 67 89")
        val items = listOf(
            card(2, "Casque Bluetooth", "Fnac", "2024-06-27", 24),
            washer,
            card(3, "Aspirateur robot avec sa station de vidage automatique", "Boulanger", "2025-08-31", 12),
            card(4, "Vélo électrique", "Décathlon", "2026-05-02", 60, photo = false),
            card(5, "Grille-pain", "Carrefour", "2023-02-10", 24, photo = false),
        )
        val draft = WarrantyDraft(
            purchase = LocalDate.of(2026, 5, 31), name = "Machine à café", store = "Boulanger", price = "249,90",
            photos = listOf("0a1b2c3d-1.jpg"), reminders = ReminderChoice.BOTH,
        )
        val empty = WarrantyUiState(loaded = true)
        val list = WarrantyUiState(loaded = true, items = items + card(6, "Lampe", "Ikea", "2020-01-01", 24).copy(archived = true))
        val card = list.copy(screen = WarrantyScreen.Card(washer.id))
        val edit = list.copy(screen = WarrantyScreen.Edit, draft = draft)
        val exported = WarrantyExportState.Done(
            SavedFile(Uri.parse("content://media/1"), "application/pdf", "Garantie Lave-linge.pdf", 482_000, "Download/Gulp"),
        )

        /** A made-up receipt. */
        val receipt: Bitmap by lazy {
            Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888).also { b ->
                val canvas = Canvas(b)
                canvas.drawColor(Color.rgb(0x8A, 0x76, 0x66))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawRect(90f, 50f, 510f, 860f, paint)
                paint.color = Color.DKGRAY
                paint.textSize = 46f
                canvas.drawText("DARTY", 220f, 130f, paint)
                paint.textSize = 26f
                for (i in 0 until 12) canvas.drawText("Article ${i + 1} ........ ${i * 7 + 3},90", 120f, 220f + i * 50, paint)
            }
        }
    }
}
