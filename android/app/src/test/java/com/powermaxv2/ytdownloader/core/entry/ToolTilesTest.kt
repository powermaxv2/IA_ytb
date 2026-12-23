package com.powermaxv2.ytdownloader.core.entry

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A tile opens its tool, at once or once the phone is unlocked. Not on API 34: Robolectric has no tile service there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 33], application = Application::class)
class ToolTilesTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test fun opensTheScanner() = opens(ScannerTile::class.java, QuickTool.SCANNER, locked = false)

    @Test fun opensTheRecorderOnceUnlocked() = opens(RecorderTile::class.java, QuickTool.RECORDER, locked = true)

    private fun opens(tile: Class<out ToolTile>, tool: QuickTool, locked: Boolean) {
        val service = Robolectric.buildService(tile).create().get()
        shadowOf(service).setLocked(locked)
        assertNull(shadowOf(app).peekNextStartedActivity())
        service.onStartListening()
        service.onClick()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(ToolRequest(tool), ToolEntry.opened(started))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
