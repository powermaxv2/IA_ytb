package com.powermaxv2.ytdownloader.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.recipes.DraftStep
import com.powermaxv2.ytdownloader.core.recipes.FileState
import com.powermaxv2.ytdownloader.core.recipes.ReadyRecipes
import com.powermaxv2.ytdownloader.core.recipes.RecipeDraft
import com.powermaxv2.ytdownloader.core.recipes.RecipeFailure
import com.powermaxv2.ytdownloader.core.recipes.RecipeInput
import com.powermaxv2.ytdownloader.core.recipes.RecipePhase
import com.powermaxv2.ytdownloader.core.recipes.RecipeProgress
import com.powermaxv2.ytdownloader.core.recipes.RecipesUiState
import com.powermaxv2.ytdownloader.core.recipes.StepType
import com.powermaxv2.ytdownloader.core.recipes.Stuff
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.recipes.RECIPES_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.recipes.RECIPES_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.recipes.RECIPES_TITLE
import com.powermaxv2.ytdownloader.ui.tools.recipes.RecipeActions
import com.powermaxv2.ytdownloader.ui.tools.recipes.RecipeContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Recettes in the three skins (no App, controller or real files). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class RecipeScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val sale = ReadyRecipes.all.first()
    private val browse = RecipesUiState(RecipePhase.Browse, ReadyRecipes.all)
    private val offered = browse.copy(offered = List(3) { RecipeInput(LocalFile(Uri.parse("content://x/$it"), "IMG_$it.jpg", 4_000_000, "image/jpeg"), Stuff.PHOTO) })
    private val edit = RecipesUiState(
        RecipePhase.Edit,
        ReadyRecipes.all,
        draft = RecipeDraft(null, "Vinted", Stuff.PHOTO, sale.steps.mapIndexed { i, s -> DraftStep(i.toLong(), s) } + DraftStep(9, StepType.SPEED.default())),
    )
    private val working = RecipesUiState(
        RecipePhase.Working(
            sale,
            List(6) { "IMG_$it.jpg" },
            RecipeProgress(0.55f, 1, "IMG_3.jpg", listOf(FileState.READY, FileState.READY, FileState.FAILED, FileState.WORKING, FileState.WAITING, FileState.WAITING)),
        ),
    )
    private val done = RecipesUiState(
        RecipePhase.Done(
            sale,
            6,
            listOf(SavedFile(Uri.parse("content://x/1"), "image/jpeg", "Photos de vente.jpg", 900_000, "Galerie › Gulp")),
            listOf(RecipeFailure("IMG_2.jpg", StepType.RESIZE, "Cette image est abîmée.")),
        ),
    )

    @Test fun classicBrowse() = shot(Skin.CLASSIC, "classic_recipe_browse", browse)
    @Test fun paperBrowse() = shot(Skin.PAPER, "paper_recipe_browse", offered)
    @Test fun terminalBrowse() = shot(Skin.TERMINAL, "terminal_recipe_browse", browse)
    @Test fun classicEdit() = shot(Skin.CLASSIC, "classic_recipe_edit", edit)
    @Test fun paperEdit() = shot(Skin.PAPER, "paper_recipe_edit", edit)
    @Test fun terminalEdit() = shot(Skin.TERMINAL, "terminal_recipe_edit", edit)
    @Test fun classicWorking() = shot(Skin.CLASSIC, "classic_recipe_working", working, 900)
    @Test fun paperWorking() = shot(Skin.PAPER, "paper_recipe_working", working, 900)
    @Test fun terminalWorking() = shot(Skin.TERMINAL, "terminal_recipe_working", working, 900)
    @Test fun classicDone() = shot(Skin.CLASSIC, "classic_recipe_done", done, 4_000)
    @Test fun paperDone() = shot(Skin.PAPER, "paper_recipe_done", done, 4_000)
    @Test fun terminalDone() = shot(Skin.TERMINAL, "terminal_recipe_done", done, 4_000)

    private fun shot(skin: Skin, name: String, state: RecipesUiState, settle: Long = 2_500) {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    ToolScaffold(RECIPES_TITLE, RECIPES_COMMAND, RECIPES_SUBTITLE, onHome = {}, contentPadding = PaddingValues(16.dp)) { RecipeContent(state, RecipeActions()) }
                }
            }
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(settle)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }
}
