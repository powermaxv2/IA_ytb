package com.powermaxv2.ytdownloader.core.entry

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.powermaxv2.ytdownloader.EntryActivity
import com.powermaxv2.ytdownloader.GulpActivity
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Which intents open which tool, and what the manifest lets in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ToolEntryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val pkg = "com.powermaxv2.ytdownloader"

    private fun open(tool: String?) = Intent(ToolEntry.ACTION_OPEN_TOOL).apply { tool?.let { putExtra(ToolEntry.EXTRA_TOOL, it) } }

    private fun selection(entry: String, text: CharSequence?, action: String = Intent.ACTION_PROCESS_TEXT) =
        Intent(action).setComponent(ComponentName(pkg, "$pkg.$entry")).apply { text?.let { putExtra(Intent.EXTRA_PROCESS_TEXT, it) } }

    @Test fun everyQuickToolExists() {
        QuickTool.entries.forEach { assertNotNull(it.id, ToolRegistry.find(it.id)) }
        assertEquals(QuickTool.entries.size, QuickTool.entries.map { it.id.hashCode() }.toSet().size)
    }

    @Test fun onlyKnownToolsOpen() {
        assertEquals(ToolRequest(QuickTool.SCANNER), ToolEntry.opened(open("scanner")))
        assertNull(ToolEntry.opened(open(null)))
        assertNull(ToolEntry.opened(open("../scanner")))
        assertNull(ToolEntry.opened(open("rewind")))
        // A real tool that is not on the white list.
        assertNotNull(ToolRegistry.find(ToolRegistry.VAULT))
        assertNull(ToolEntry.opened(open(ToolRegistry.VAULT)))
        // Not even a text.
        assertNull(ToolEntry.opened(Intent(ToolEntry.ACTION_OPEN_TOOL).putExtra(ToolEntry.EXTRA_TOOL, 12)))
        assertNull(ToolEntry.opened(open("scanner").setAction(Intent.ACTION_VIEW)))
    }

    @Test fun reopenedFromTheRecentAppsDoesNothing() {
        assertNull(ToolEntry.opened(open("scanner").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }

    @Test fun theTextIsTakenOutOfTheIntent() {
        val intent = ToolEntry.intent(context, ToolRequest(QuickTool.COUNT, "bonjour"))
        assertEquals(ToolRequest(QuickTool.COUNT, "bonjour"), ToolEntry.opened(intent))
        assertEquals(ToolRequest(QuickTool.COUNT), ToolEntry.opened(intent))
        // A tool that takes no text never gets one.
        assertNull(ToolEntry.opened(ToolEntry.intent(context, ToolRequest(QuickTool.TIMER, "bonjour")))!!.text)
    }

    @Test fun selectedTextGoesToItsTool() {
        assertEquals(ToolRequest(QuickTool.READ, "Salut"), ToolEntry.relayed(selection("ReadTextEntry", "Salut")))
        assertEquals(ToolRequest(QuickTool.COUNT, "Salut"), ToolEntry.relayed(selection("CountTextEntry", StringBuilder("Salut"))))
        assertEquals(ToolRequest(QuickTool.QR, "Salut"), ToolEntry.relayed(selection("QrTextEntry", "Salut")))
        assertEquals(ToolRequest(QuickTool.READ), ToolEntry.relayed(selection("ReadTextEntry", null)))
        assertEquals(ToolRequest(QuickTool.READ), ToolEntry.relayed(selection("ReadTextEntry", "  \n ")))
        assertEquals(SelectedText.MAX_CHARS, ToolEntry.relayed(selection("ReadTextEntry", "a".repeat(300_000)))!!.text!!.length)
    }

    @Test fun anExportedEntryCannotChooseAnotherTool() {
        val sneaky = selection("ReadTextEntry", "Salut").putExtra(ToolEntry.EXTRA_TOOL, "scanner")
        assertEquals(QuickTool.READ, ToolEntry.relayed(sneaky)!!.tool)
        assertNull(ToolEntry.relayed(selection("ReadTextEntry", "Salut", ToolEntry.ACTION_OPEN_TOOL).putExtra(ToolEntry.EXTRA_TOOL, "scanner")))
        assertNull(ToolEntry.relayed(null))
        assertNull(ToolEntry.relayed(Intent()))
    }

    @Test fun relayOpensGulpActivityOnceAndLeaves() {
        val activity = Robolectric.buildActivity(EntryActivity::class.java, selection("CountTextEntry", "Salut")).create().get()
        assertTrue(activity.isFinishing)
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(ToolEntry.ENTRY, started.component!!.className)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(ToolRequest(QuickTool.COUNT, "Salut"), ToolEntry.opened(started))

        val unknown = Robolectric.buildActivity(EntryActivity::class.java, open("nope")).create().get()
        assertTrue(unknown.isFinishing)
        assertNull(shadowOf(unknown).nextStartedActivity)
    }

    @Test fun pendingIntentsAreImmutableAndDistinct() {
        val scanner = ToolEntry.pendingIntent(context, QuickTool.SCANNER)
        val timer = ToolEntry.pendingIntent(context, QuickTool.TIMER)
        assertNotEquals(scanner, timer)
        assertTrue(scanner.isImmutable)
        assertTrue(shadowOf(scanner).flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals("scanner", shadowOf(scanner).savedIntent.getStringExtra(ToolEntry.EXTRA_TOOL))
        assertEquals("timer", shadowOf(timer).savedIntent.getStringExtra(ToolEntry.EXTRA_TOOL))
    }

    // MARK: - Manifest

    @Config(qualifiers = "fr")
    @Test fun theSelectionMenuOffersThreeEntries() {
        val found = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain"), PackageManager.MATCH_ALL)
            .map { it.activityInfo }
        assertEquals(ToolEntry.selectionEntries.keys, found.map { it.name }.toSet())
        found.forEach {
            assertTrue(it.name, it.exported)
            assertEquals(EntryActivity::class.java.name, it.targetActivity)
        }
        assertEquals(
            setOf("Lire avec Gulp", "Compter avec Gulp", "QR code avec Gulp"),
            found.map { it.loadLabel(context.packageManager).toString() }.toSet(),
        )
    }

    @Test fun ownEntriesAreNotExported() {
        val pm = context.packageManager
        val entry = pm.getActivityInfo(ComponentName(pkg, ToolEntry.ENTRY), 0)
        assertFalse(entry.exported)
        assertEquals(GulpActivity::class.java.name, entry.targetActivity)
        assertFalse(pm.getActivityInfo(ComponentName(context, EntryActivity::class.java), 0).exported)
        listOf(ScannerTile::class.java, RecorderTile::class.java).forEach {
            assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", pm.getServiceInfo(ComponentName(context, it), 0).permission)
        }
    }

    /** Same rule as android/ci/check-text-filters.sh, on the source: one shared text/plain, the rest PROCESS_TEXT alone. */
    @Test fun oneSharedTextFilterOnly() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val filters = document.getElementsByTagName("intent-filter")
        val withText = (0 until filters.length).map { filters.item(it) as Element }
            .filter { "text/plain" in it.values("data", "android:mimeType") }
            .map { it.values("action", "android:name") }
        assertEquals(listOf(listOf(Intent.ACTION_SEND)), withText.filter { it != listOf(Intent.ACTION_PROCESS_TEXT) })
        assertEquals(3, withText.count { it == listOf(Intent.ACTION_PROCESS_TEXT) })
    }

    private fun Element.values(tag: String, attribute: String): List<String> =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { (list.item(it) as Element).getAttribute(attribute) } }

    @Test fun shortcutsOpenKnownTools() {
        val parser = context.resources.getXml(R.xml.shortcuts)
        val android = "http://schemas.android.com/apk/res/android"
        val tools = ArrayList<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "shortcut" -> assertNotNull(context.getDrawable(parser.getAttributeResourceValue(android, "icon", 0)))
                "intent" -> {
                    assertEquals(EntryActivity::class.java.name, parser.getAttributeValue(android, "targetClass"))
                    assertEquals(context.packageName, parser.getAttributeValue(android, "targetPackage"))
                    assertEquals(ToolEntry.ACTION_OPEN_TOOL, parser.getAttributeValue(android, "action"))
                }
                "extra" -> {
                    assertEquals(ToolEntry.EXTRA_TOOL, parser.getAttributeValue(android, "name"))
                    tools += parser.getAttributeValue(android, "value")
                }
            }
        }
        assertEquals(listOf(QuickTool.SCANNER, QuickTool.RECORDER, QuickTool.TIMER, QuickTool.QR), tools.map { QuickTool.find(it) })
    }

    @Test fun aSharedLinkStillGoesToTheDownloaderOnly() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").setClassName(pkg, GulpActivity::class.java.name)
            .putExtra(Intent.EXTRA_TEXT, "https://youtu.be/x").setData(Uri.EMPTY)
        assertNull(ToolEntry.opened(send))
    }
}
