package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.ui.hub.HomeScreen
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Smoothness guard: once a screen has settled, its looping animations must only redraw. An animated value read while
 * composing (instead of in a draw or layer block) recomposes the screen on every frame, which is what makes a phone
 * stutter. Every screen is left alone for a second and the composables that still run are counted.
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class IdleRecompositionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @After fun stopTracing() = Composer.setTracer(Silent)

    @Test fun classic() = check(Skin.CLASSIC)
    @Test fun paper() = check(Skin.PAPER)
    @Test fun terminal() = check(Skin.TERMINAL)
    @Test fun pixel() = check(Look.PIXEL, listOf(HOME, ToolRegistry.COMPRESSOR))
    @Test fun notebook() = check(Look.NOTEBOOK, listOf(HOME, ToolRegistry.COMPRESSOR))
    @Test fun neon() = check(Look.NEON, listOf(HOME, ToolRegistry.COMPRESSOR))

    private fun check(skin: Skin) = check(Look.of(skin), listOf(HOME) + ToolRegistry.tools.filter { it.screen != null }.map { it.id })

    private fun check(skin: Look, screens: List<String>) {
        val vm = MainViewModel(RuntimeEnvironment.getApplication())
        var shown by mutableStateOf(HOME)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    key(shown) {
                        if (shown == HOME) HomeScreen(vm, PaddingValues()) else ToolRegistry.find(shown)!!.screen!!.invoke(vm)
                    }
                }
            }
        }
        val report = screens.associateWith { id ->
            shown = id
            composeRule.mainClock.advanceTimeBy(SETTLE_MS)
            val counter = Counter()
            Composer.setTracer(counter)
            repeat(FRAMES) { composeRule.mainClock.advanceTimeByFrame() }
            Composer.setTracer(Silent)
            counter.runs.toMap()
        }
        val busy = report.filterValues { runs -> runs.values.any { it >= FRAMES / 2 } }
        report.forEach { (id, runs) -> println("IDLE $skin $id ${runs.values.sum()}") }
        val detail = busy.entries.joinToString("\n") { (id, runs) ->
            "$id: " + runs.entries.filter { it.value >= FRAMES / 2 }.sortedByDescending { it.value }.joinToString { "${it.key} x${it.value}" }
        }
        if (busy.isNotEmpty()) throw AssertionError("Recomposed on every frame while idle ($skin):\n$detail")
    }

    /** Counts the runs of each composable of Gulp, by name and place in the code. */
    private class Counter : CompositionTracer {
        val runs = mutableMapOf<String, Int>()
        override fun isTraceInProgress() = true
        override fun traceEventEnd() = Unit
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            if (info.startsWith("com.powermaxv2")) runs.merge(info.removePrefix("com.powermaxv2.ytdownloader."), 1, Int::plus)
        }
    }

    private object Silent : CompositionTracer {
        override fun isTraceInProgress() = false
        override fun traceEventEnd() = Unit
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) = Unit
    }

    private companion object {
        const val HOME = "home"
        const val FRAMES = 60

        /** Longer than the entrances (cascades, typed prompts) of every screen. */
        const val SETTLE_MS = 6_000L
    }
}
