package com.powermaxv2.ytdownloader.core.recipes

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.samples.Samples
import com.powermaxv2.ytdownloader.core.samples.forgetFileProviderFolders
import com.powermaxv2.ytdownloader.core.speed.SpeedSound
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Before
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class)
class RecipeTest {
    @get:Rule val folder = TemporaryFolder()

    private val context get() = ApplicationProvider.getApplicationContext<App>()

    @Before fun freshFolders() = forgetFileProviderFolders()

    @Test fun readyRecipesHold() = ReadyRecipes.all.forEach { assertNull(it.name, RecipePlan.problem(it)) }

    @Test fun aChainThatBreaksSaysWhere() {
        val steps = listOf(RecipeStep.ToPdf(), RecipeStep.Resize())
        assertEquals(listOf(1), RecipePlan.problems(Stuff.PHOTO, steps).map { it.index })
        val muted = listOf(RecipeStep.Speed(sound = SpeedSound.MUTE), RecipeStep.ExtractSound())
        assertEquals("Le son a été coupé avant : il n'y a plus rien à garder.", RecipePlan.problems(Stuff.VIDEO, muted).single().reason)
        assertFalse(StepType.COLLAGE in RecipePlan.possible(Stuff.PHOTO, listOf(RecipeStep.MakeCollage()), 1))
        assertNotNull(RecipePlan.moveRefusal(Stuff.PHOTO, listOf(RecipeStep.Resize(), RecipeStep.ToPdf()), 0, 1))
    }

    @Test fun filesMustFit() {
        val sale = ReadyRecipes.all.first()
        assertNotNull(RecipePlan.mismatch(sale, listOf(Stuff.PHOTO)))
        assertNotNull(RecipePlan.mismatch(sale, listOf(Stuff.PHOTO, Stuff.PDF)))
        assertNull(RecipePlan.mismatch(sale, listOf(Stuff.PHOTO, Stuff.PHOTO)))
        assertEquals(listOf(5, 5), RecipePlan.groups(List(10) { it }, 9).map { it.size })
    }

    @Test fun savedAndReadBack() {
        val every = Recipe("mine", "Tout « spécial »", Stuff.PHOTO, listOf(RecipeStep.Stamp("à moi"), RecipeStep.ToPdf(each = true), RecipeStep.ToImages(), RecipeStep.Lighten()))
        val store = RecipeStore(folder.root)
        assertEquals(ReadyRecipes.all, store.load().recipes)
        store.save(ReadyRecipes.all + every)
        assertEquals(LoadedRecipes(ReadyRecipes.all + every, damaged = false), store.load())
    }

    @Test fun aDamagedFileIsSetAside() {
        File(folder.root, RecipeStore.FILE).writeText("{oups")
        val loaded = RecipeStore(folder.root).load()
        assertTrue(loaded.damaged)
        assertEquals(ReadyRecipes.all, loaded.recipes)
        assertEquals("{oups", File(folder.root, "damaged-1.json").readText())
    }

    private fun run(recipe: Recipe, uris: List<Uri>): RecipeOutput = runBlocking {
        val seen = ArrayList<Float>()
        val output = RecipeEngine(context, WorkDir.create(context), { App.instance.engine }).run(recipe, uris.map { FileIntake.describe(context, it) }) { seen += it.fraction }
        assertTrue(seen.zipWithNext().all { (a, b) -> b >= a - 0.001f })
        output
    }

    @Test fun photosBecomeOneCollage() {
        val output = run(ReadyRecipes.all.first { it.id == "ready-sale" }, Samples.photos(context, 3))
        assertEquals(output.failures.toString(), listOf("Photos de vente.jpg"), output.files.map { it.name })
        assertTrue(output.files.single().length() > 5_000)
    }

    @Test fun photosBecomeOnePdfAndABrokenOneIsLeftOut() {
        val broken = File(WorkDir.create(context), "casse.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 1, 2, 3)) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", broken)
        val output = run(ReadyRecipes.all.first { it.id == "ready-pdf" }, Samples.photos(context, 2) + uri)
        assertEquals(listOf("Photos en PDF.pdf"), output.files.map { it.name })
        assertEquals("%PDF", output.files.single().readBytes().decodeToString(0, 4))
        assertEquals(listOf("casse.jpg"), output.failures.map { it.name })
    }

    @Test fun eachPhotoKeepsItsName() {
        val output = run(ReadyRecipes.all.first { it.id == "ready-light" }, Samples.photos(context, 2))
        assertEquals(output.failures.toString(), listOf("Exemple 1 - Envoi léger.jpg", "Exemple 2 - Envoi léger.jpg"), output.files.map { it.name })
    }
}
