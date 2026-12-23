package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.samples.Samples
import com.powermaxv2.ytdownloader.core.samples.forgetFileProviderFolders
import com.powermaxv2.ytdownloader.ui.MainViewModel
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class)
class WeeklyToolsTest {
    private val monday = LocalDate.of(2026, 12, 21)

    @Before fun freshFolders() = forgetFileProviderFolders()

    @Test fun oneToolFromMondayToSunday() {
        val tool = WeeklyTools.of(monday)
        (1L..6L).forEach { assertEquals(tool, WeeklyTools.of(monday.plusDays(it))) }
        assertNotEquals(tool, WeeklyTools.of(monday.plusDays(7)))
    }

    @Test fun knownToolsAreSkipped() {
        val first = WeeklyTools.of(monday)!!
        assertNotEquals(first, WeeklyTools.of(monday, listOf(first.toolId)))
        assertNull(WeeklyTools.of(monday, WeeklyTools.all.map { it.toolId }))
    }

    @Test fun everyExampleHasAToolAndSomethingToTry() = WeeklyTools.all.forEach {
        assertTrue(it.toolId, ToolRegistry.find(it.toolId)?.available == true)
        assertTrue(it.toolId, (it.photos > 0) != (it.text != null))
    }

    @Test fun examplesAreReadablePhotos() {
        val context = RuntimeEnvironment.getApplication()
        val photos = Samples.photos(context, 4)
        assertEquals(listOf("Exemple 1.jpg", "Exemple 2.jpg", "Exemple 3.jpg", "Exemple 4.jpg"), photos.map { FileIntake.describe(context, it).name })
        assertTrue(photos.all { FileIntake.describe(context, it).size!! > 5_000 })
    }

    @Test fun aWishOpensItsToolAlreadySet() {
        val vm = MainViewModel(RuntimeEnvironment.getApplication())
        vm.openWish(Wishes.read("ma vidéo est trop lourde pour Discord").first())
        assertEquals(ToolRegistry.COMPRESSOR, vm.toolId)
        assertEquals("Discord", App.instance.compressor.state.value.settings.goal?.label)
        vm.openWish(Wishes.read("sonne dans 10 minutes").first())
        assertEquals(600_000L, Wishes.durationIn(vm.consumePendingText(ToolRegistry.TIMER)!!))
    }
}
