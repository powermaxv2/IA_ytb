package com.powermaxv2.ytdownloader.ui

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.GulpActivity
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream

/** "Partager → Gulp": one entry for files, one for links, and where each one leads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class ShareEntryTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun entries(action: String, type: String): List<String> =
        app.packageManager.queryIntentActivities(Intent(action).setType(type).setPackage(app.packageName), 0)
            .map { it.activityInfo.name.substringAfterLast('.') }.distinct().sorted()

    @Test fun oneEntryForEachThingShared() {
        for (type in listOf("image/jpeg", "video/mp4", "audio/ogg", "application/pdf", "application/zip", "text/csv")) {
            assertEquals(type, listOf("ShareEntry"), entries(Intent.ACTION_SEND, type))
        }
        // Two SEND text/plain filters made some phones refuse the APK.
        assertEquals(listOf("GulpActivity"), entries(Intent.ACTION_SEND, "text/plain"))
        assertEquals(listOf("ShareEntry"), entries(Intent.ACTION_SEND_MULTIPLE, "image/*"))
    }

    private fun open(intent: Intent, entry: String): MainViewModel {
        intent.component = ComponentName(app, entry)
        val activity = Robolectric.buildActivity(GulpActivity::class.java, intent).create().get()
        return ViewModelProvider(activity)[MainViewModel::class.java]
    }

    private fun file(name: String): Uri = Uri.parse("content://test/$name").also {
        shadowOf(app.contentResolver).registerInputStreamSupplier(it) { ByteArrayInputStream("%PDF-1.7".toByteArray()) }
    }

    private fun MainViewModel.read() {
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (!importing) return
            Thread.sleep(20)
        }
    }

    @Test fun filesComeToTheHomeScreen() {
        val both = arrayListOf(file("a.pdf"), file("b.pdf"))
        val vm = open(Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, both), GulpActivity.SHARE_ENTRY)
        vm.read()
        assertEquals(Place.HOME, vm.place)
        assertEquals(both, vm.imported!!.all.map { it.file.uri })
    }

    @Test fun aPathOfThePhoneIsRefused() {
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///data/data/x/secret"))
        val vm = open(intent, GulpActivity.SHARE_ENTRY)
        vm.read()
        assertNull(vm.imported)
    }

    @Test fun aLinkStillGoesToTheDownloader() {
        val vm = open(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "https://youtu.be/dQw4w9WgXcQ"), GulpActivity::class.java.name)
        assertEquals(ToolRegistry.DOWNLOADER, vm.toolId)
        assertEquals(Place.TOOL, vm.place)
        assertNull(vm.imported)
    }
}
