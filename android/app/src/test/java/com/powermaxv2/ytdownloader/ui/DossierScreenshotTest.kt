package com.powermaxv2.ytdownloader.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.blur.BlurOptions
import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.BlurRender
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.dossier.DossierCover
import com.powermaxv2.ytdownloader.core.dossier.DossierKind
import com.powermaxv2.ytdownloader.core.dossier.DossierPage
import com.powermaxv2.ytdownloader.core.dossier.DossierPhase
import com.powermaxv2.ytdownloader.core.dossier.DossierPlan
import com.powermaxv2.ytdownloader.core.dossier.DossierStep
import com.powermaxv2.ytdownloader.core.dossier.DossierUiState
import com.powermaxv2.ytdownloader.core.dossier.WeightLimit
import com.powermaxv2.ytdownloader.core.dossier.WeightVerdict
import com.powermaxv2.ytdownloader.core.scan.Pt
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStamper
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStyle
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.LocalSendTarget
import com.powermaxv2.ytdownloader.ui.tools.SendTarget
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.dossier.DOSSIER_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.dossier.DOSSIER_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.dossier.DOSSIER_TITLE
import com.powermaxv2.ytdownloader.ui.tools.dossier.DossierActions
import com.powermaxv2.ytdownloader.ui.tools.dossier.DossierContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The four steps of "Mon dossier", its editors and its result, in the three skins. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1500dp-xhdpi", application = android.app.Application::class)
class DossierScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(DossierUiState())

    @Test fun classicStart() = shot(Skin.CLASSIC, "start", DossierUiState(DossierPhase.Edit))
    @Test fun classicResume() = shot(Skin.CLASSIC, "resume", at(DossierStep.PIECES, DossierPhase.Resume))
    @Test fun classicModel() = shot(Skin.CLASSIC, "1", at(DossierStep.MODEL))
    @Test fun paperModel() = shot(Skin.PAPER, "1", at(DossierStep.MODEL))
    @Test fun terminalModel() = shot(Skin.TERMINAL, "1", at(DossierStep.MODEL))
    @Test fun classicPieces() = shot(Skin.CLASSIC, "2", at(DossierStep.PIECES).copy(importing = mapOf(2L to 1)))
    @Test fun paperPieces() = shot(Skin.PAPER, "2", at(DossierStep.PIECES))
    @Test fun terminalPieces() = shot(Skin.TERMINAL, "2", at(DossierStep.PIECES))
    @Test fun paperInbox() =
        shot(Skin.PAPER, "inbox", at(DossierStep.PIECES).copy(inbox = draft.pages.take(2), notice = "« notes.txt » n'est ni une photo ni un PDF."))
    @Test fun classicCrop() = shot(Skin.CLASSIC, "crop", at(DossierStep.PIECES, DossierPhase.Crop(draft.pages[1].id)).copy(editorImage = payslip))
    @Test fun classicProtect() = shot(Skin.CLASSIC, "3", at(DossierStep.PROTECT))
    @Test fun paperProtect() = shot(Skin.PAPER, "3", at(DossierStep.PROTECT))
    @Test fun terminalProtect() = shot(Skin.TERMINAL, "3", at(DossierStep.PROTECT))
    @Test fun classicMask() = shot(Skin.CLASSIC, "mask", masking)
    @Test fun paperMask() = shot(Skin.PAPER, "mask", masking)
    @Test fun terminalMask() = shot(Skin.TERMINAL, "mask", masking)
    @Test fun classicMake() = shot(Skin.CLASSIC, "4", at(DossierStep.MAKE))
    @Test fun paperMake() = shot(Skin.PAPER, "4", at(DossierStep.MAKE))
    @Test fun terminalMake() = shot(Skin.TERMINAL, "4", at(DossierStep.MAKE))
    @Test fun classicWorking() = shot(Skin.CLASSIC, "working", at(DossierStep.MAKE, DossierPhase.Working(0.45f, "Page 3 sur 6")))
    @Test fun paperWorking() = shot(Skin.PAPER, "working", at(DossierStep.MAKE, DossierPhase.Working(0.45f, "Page 3 sur 6")))
    @Test fun classicDone() = shot(Skin.CLASSIC, "done", at(DossierStep.MAKE, done))
    @Test fun paperDone() = shot(Skin.PAPER, "done", at(DossierStep.MAKE, tooHeavy))
    @Test fun terminalDone() = shot(Skin.TERMINAL, "done", at(DossierStep.MAKE, done))
    @Test fun classicFailed() =
        shot(Skin.CLASSIC, "failed", at(DossierStep.MAKE, DossierPhase.Failed("Lecture ou écriture impossible : vérifie l'espace libre et réessaie.")))

    /** The flap half-way down, sheets inside. */
    @Test fun classicClosing() {
        state = at(DossierStep.MAKE, DossierPhase.Working(1f, "Enregistrement"))
        show(Skin.CLASSIC, DossierActions())
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.runOnUiThread { state = state.copy(phase = done) }
        composeRule.mainClock.advanceTimeBy(480 + 390)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/classic_dossier_closing.png")
    }

    // A 320 dp phone with big letters: nothing is cut.
    @Test fun smallModel() = small("dossier_1", at(DossierStep.MODEL))
    @Test fun smallPieces() = small("dossier_2", at(DossierStep.PIECES))
    @Test fun smallCrop() = small("dossier_crop", at(DossierStep.PIECES, DossierPhase.Crop(draft.pages[1].id)).copy(editorImage = payslip))
    @Test fun smallProtect() = small("dossier_3", at(DossierStep.PROTECT))
    @Test fun smallMask() = small("dossier_mask", masking)
    @Test fun smallMake() = small("dossier_4", at(DossierStep.MAKE))
    @Test fun smallDone() = small("dossier_done", at(DossierStep.MAKE, tooHeavy))

    private fun small(name: String, shown: DossierUiState) {
        smallPhoneBigLetters()
        state = shown
        var skin by mutableStateOf(Skin.CLASSIC)
        show({ skin }, DossierActions())
        val cut = Skin.entries.flatMap { s ->
            skin = s
            composeRule.mainClock.advanceTimeBy(3_000)
            composeRule.waitForIdle()
            composeRule.cutTexts("${s.name.lowercase()}_$name")
        }
        assertEquals(emptyList<String>(), cut)
    }

    @Test fun cover() {
        val page = Bitmap.createBitmap(910, 1287, Bitmap.Config.ARGB_8888)
        DossierCover.draw(page, draft.copy(name = "Dossier de Léa Martin"), "23/12/2026")
        page.captureRoboImage("build/outputs/roborazzi/dossier_cover.png")
    }

    @Test fun erasingAsksTwice() {
        var erased = 0
        state = at(DossierStep.MAKE)
        show(Skin.CLASSIC, DossierActions(onErase = { erased++ }))
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.onNodeWithText("Effacer ce dossier").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(0, erased) }
        composeRule.onNodeWithText("Oui, supprimer 6 pages").performClick()
        composeRule.runOnIdle { assertEquals(1, erased) }
    }

    private fun show(skin: Skin, actions: DossierActions) = show({ skin }, actions)

    private fun show(skin: () -> Skin, actions: DossierActions) = composeRule.setContent {
        AppTheme(Platform.YOUTUBE, skin()) {
            Box(Modifier.fillMaxSize()) {
                SkinBackground()
                CompositionLocalProvider(LocalSendTarget provides SendTarget(ToolRegistry.DOSSIER) { _, _ -> }) {
                    ToolScaffold(DOSSIER_TITLE, DOSSIER_COMMAND, DOSSIER_SUBTITLE, onHome = {}, contentPadding = PaddingValues(vertical = 24.dp)) {
                        DossierContent(state, actions)
                    }
                }
            }
        }
    }

    private fun shot(skin: Skin, name: String, shown: DossierUiState) {
        state = shown
        show(skin, DossierActions())
        composeRule.mainClock.advanceTimeBy(3_000)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/${skin.name.lowercase()}_dossier_$name.png")
    }

    private fun at(step: DossierStep, phase: DossierPhase = DossierPhase.Edit) =
        DossierUiState(phase, draft.copy(step = step), thumbs, date = "23/12/2026")

    private companion object {
        val zone = BlurZone(1, 0.36f, 0.605f, 0.5f, 0.055f)

        fun paint(argb: Int, size: Float = 0f, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = argb
            textSize = size
            isFakeBoldText = bold
        }

        /** A made-up identity card, lying on a sheet. */
        val card: Bitmap = Bitmap.createBitmap(700, 990, Bitmap.Config.ARGB_8888).also { b ->
            b.eraseColor(Color.WHITE)
            Canvas(b).apply {
                drawRoundRect(RectF(60f, 300f, 640f, 670f), 24f, 24f, paint(Color.rgb(205, 226, 240)))
                drawText("CARTE D'IDENTITÉ", 90f, 355f, paint(Color.rgb(30, 60, 110), 32f, true))
                drawRect(90f, 390f, 235f, 580f, paint(Color.rgb(150, 170, 185)))
                drawCircle(162f, 460f, 38f, paint(Color.rgb(240, 205, 175)))
                drawOval(RectF(108f, 505f, 218f, 620f), paint(Color.rgb(70, 90, 130)))
                drawRect(90f, 580f, 235f, 622f, paint(Color.rgb(205, 226, 240)))
                drawText("MARTIN", 260f, 430f, paint(Color.BLACK, 30f, true))
                drawText("Léa, Camille", 260f, 480f, paint(Color.BLACK, 26f))
                drawText("04 07 1999", 260f, 530f, paint(Color.BLACK, 26f))
                drawText("N° 990475X01234", 260f, 640f, paint(Color.rgb(160, 30, 30), 28f, true))
            }
        }

        fun sheet(title: String, tint: Int): Bitmap = Bitmap.createBitmap(700, 990, Bitmap.Config.ARGB_8888).also { b ->
            b.eraseColor(Color.WHITE)
            Canvas(b).apply {
                drawText(title, 60f, 110f, paint(tint, 40f, true))
                for (i in 0 until 16) {
                    val y = 180f + i * 46f
                    drawRect(60f, y, if (i % 4 == 3) 380f else 640f, y + 12f, paint(Color.rgb(205, 205, 210)))
                }
                drawRect(400f, 850f, 640f, 910f, paint(tint and 0x33FFFFFF))
            }
        }

        val payslip = sheet("Bulletin de paie", Color.rgb(20, 90, 160))
        val bill = sheet("Facture d'énergie", Color.rgb(20, 130, 80))
        val tax = sheet("Avis d'impôt", Color.rgb(150, 40, 60))

        val quad = Quad(Pt(0.05f, 0.06f), Pt(0.95f, 0.04f), Pt(0.96f, 0.95f), Pt(0.04f, 0.96f))

        val draft = run {
            fun photo() = DossierPage(0, "a.img", false, width = 700f, height = 990f)
            var d = DossierPlan.create(DossierKind.HOUSING)
            d = DossierPlan.addPages(d, 1, listOf(photo().copy(zones = listOf(zone))))
            d = DossierPlan.addPages(d, 3, List(3) { photo().copy(quad = quad, detected = quad) })
            DossierPlan.addPages(d, 4, List(2) { DossierPage(0, "b.pdf", true, it, 2, 595f, 842f) })
        }

        val hidden: Bitmap = BlurRender.render(card, listOf(zone), BlurOptions(effect = BlurEffect.BAR))
        val stamped: Bitmap = hidden.copy(Bitmap.Config.ARGB_8888, true)
            .also { WatermarkStamper.paint(it, "Copie pour location – 23/12/2026", WatermarkStyle()) }
        val thumbs = draft.pages.map { it.id }.zip(listOf(stamped, payslip, payslip, payslip, tax, bill)).toMap()

        val masking = DossierUiState(
            DossierPhase.Mask(draft.pages[0].id), draft.copy(step = DossierStep.PROTECT), thumbs,
            editorImage = hidden, selectedZone = 1, date = "23/12/2026",
        )
        val saved = SavedFile(Uri.parse("content://media/1"), "application/pdf", "Dossier de location 23-12-2026.pdf", 3_400_000, "Download/Gulp")
        val done = DossierPhase.Done(saved, 7, WeightVerdict(WeightLimit.MB5, 3_400_000), 2)
        val tooHeavy = DossierPhase.Done(saved.copy(size = 2_600_000), 7, WeightVerdict(WeightLimit.MB2, 2_600_000), 0)
    }
}
