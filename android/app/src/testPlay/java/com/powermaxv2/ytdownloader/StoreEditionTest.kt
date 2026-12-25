package com.powermaxv2.ytdownloader

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.entry.QuickTool
import com.powermaxv2.ytdownloader.ui.AppRoot
import com.powermaxv2.ytdownloader.ui.AppTheme
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Place
import com.powermaxv2.ytdownloader.ui.StoreAbout
import com.powermaxv2.ytdownloader.ui.StoreNotices
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.hub.Wishes
import com.powermaxv2.ytdownloader.ui.simple.SimpleButtons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The Google Play edition: the real app, without what Google Play refuses. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = App::class)
class StoreEditionTest {
    private val compose = createComposeRule()

    /** The empty activity that holds the screens is only in the debug build's manifest. */
    private val activity = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(activity).around(compose)

    private val app get() = RuntimeEnvironment.getApplication() as App
    private val refused = listOf(ToolRegistry.DOWNLOADER, ToolRegistry.YT_PLAYER, ToolRegistry.PHOTO_DUPLICATES)

    private fun start(look: Look = Look.CLASSIC): MainViewModel {
        app.prefs.update { it.copy(look = look, launchIntro = false) }
        compose.mainClock.autoAdvance = false
        val vm = MainViewModel(app)
        compose.setContent { AppRoot(vm) }
        settle()
        return vm
    }

    private fun settle(ms: Long = 1_500) = compose.mainClock.advanceTimeBy(ms)
    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/play_$name.png")

    @Test fun nothingLeadsToTheToolsLeftOut() {
        assertTrue(Edition.STORE)
        refused.forEach { assertNull(it, ToolRegistry.find(it)) }
        assertFalse(QuickTool.offered.any { it.id in refused })
        assertFalse(SimpleButtons.choices.any { it.toolId in refused })
        listOf("télécharger une vidéo youtube", "regarder youtube", "supprimer les photos en double").forEach { wish ->
            assertFalse(wish, Wishes.read(wish).any { it.toolId in refused })
        }
    }

    @Test fun everyToolOpens() {
        val vm = start()
        shot("home")
        for (tool in ToolRegistry.available) {
            compose.runOnUiThread { vm.openTool(tool.id) }
            settle()
            assertEquals(Place.TOOL, vm.place)
            assertEquals(tool.id, vm.toolId)
            compose.runOnUiThread { vm.goHome() }
            settle()
        }
    }

    @Test fun theHomeScreenOfEveryLook() {
        val vm = start()
        for (look in Look.entries) {
            compose.runOnUiThread { app.prefs.update { it.copy(look = look) } }
            settle()
            shot("home_${look.name.lowercase()}")
            assertEquals(Place.HOME, vm.place)
        }
    }

    @Test fun aSharedLinkBecomesAQrCodeAndATextIsCounted() {
        val vm = start()
        compose.runOnUiThread { vm.onSharedText("Regarde https://youtu.be/dQw4w9WgXcQ") }
        assertEquals(ToolRegistry.QR_CODE, vm.toolId)
        assertEquals("https://youtu.be/dQw4w9WgXcQ", vm.pendingText)
        settle()
        shot("shared_link")
        compose.runOnUiThread { vm.onSharedText("Bonjour tout le monde") }
        assertEquals(ToolRegistry.TEXT_COUNTER, vm.toolId)
        settle()
    }

    @Test fun theSettingsSayNothingOfDownloads() {
        val vm = start()
        compose.runOnUiThread { vm.openSettings() }
        settle()
        shot("settings")
        listOf("Moteur yt-dlp", "Formats par défaut", "Mises à jour de l'app", "Notification à la fin").forEach { compose.onAllNodes(hasText(it)).assertCountEquals(0) }
        compose.onAllNodes(hasText("Licences des composants")).assertCountEquals(1)
    }

    @Test fun theLicencesOpenInTheSettings() {
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(Platform.YOUTUBE, Look.CLASSIC) { Column(Modifier.fillMaxSize().background(Color(0xFF120B0A)).padding(18.dp)) { StoreAbout() } } }
        settle()
        compose.onNode(hasText("Licences des composants")).performClick()
        compose.waitUntil(5_000) { settle(100); compose.onAllNodes(hasText("FFmpeg 8", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        settle()
        shot("licences")
        val notices = StoreNotices.read(app.assets).joinToString("\n")
        listOf("GNU LESSER GENERAL PUBLIC LICENSE", "GNU GENERAL PUBLIC LICENSE", "Apache License", "SIL OPEN FONT LICENSE").forEach { assertTrue(it, it in notices) }
    }

    @Test fun onlyThePermissionsOfItsToolsAreAsked() {
        assertEquals("com.powermaxv2.gulp", app.packageName)
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().filter { it.startsWith("android.") }
        assertEquals(
            setOf(
                Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE, Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.RECEIVE_BOOT_COMPLETED, Manifest.permission.CAMERA, Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.RECORD_AUDIO, Manifest.permission.USE_BIOMETRIC, Manifest.permission.WRITE_SETTINGS,
                Manifest.permission.SCHEDULE_EXACT_ALARM,
            ),
            asked.toSet(),
        )
    }

    /** src/play has its own copy: a shortcut names the package it opens. */
    @Test fun theShortcutsAreTheSameInBothEditions() {
        fun read(folder: String) = File("src/$folder/res/xml/shortcuts.xml").readText().substringAfter("<shortcuts")
        assertEquals(read("main").replace("targetPackage=\"com.powermaxv2.ytdownloader\"", "targetPackage=\"com.powermaxv2.gulp\""), read("play"))
    }
}
