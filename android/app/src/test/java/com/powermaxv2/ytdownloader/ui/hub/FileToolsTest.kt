package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.files.ChatSniffer
import com.powermaxv2.ytdownloader.core.files.DocType
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.ImportedFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileToolsTest {
    /** Bytes that say nothing: the name decides. */
    private val none = byteArrayOf(0, 1, 2, 0)
    private val chat = "12/03/2024, 18:04 - Léa: Salut !\n12/03/2024, 18:05 - Tom: Coucou\n12/03/2024, 18:06 - Léa: Ça va ?\n".toByteArray()

    private fun type(name: String, head: ByteArray = none, whatsApp: Boolean = false) =
        ImportedFile.typeOf(name, FileKind.detect(name, null, head), head, whatsApp)

    private fun ids(name: String, type: DocType = type(name)) = FileTools.ids(type, FileKind.detect(name, null, none), name, null)

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes) } }
        return ByteArrayInputStream(out.toByteArray())
    }

    @Test fun typesFollowTheFile() {
        assertEquals(DocType.VIDEO, type("a.mp4"))
        assertEquals(DocType.GIF, type("a.gif"))
        assertEquals("the bytes win over the name", DocType.GIF, type("a.jpg", "GIF89a".toByteArray()))
        assertEquals(DocType.PHOTO, type("a.heic"))
        assertEquals(DocType.PDF, type("a.pdf"))
        assertEquals(DocType.AUDIO, type("a.mp3"))
        assertEquals(DocType.ZIP, type("a.zip"))
        assertEquals(DocType.WHATSAPP, type("a.zip", whatsApp = true))
        assertEquals(DocType.TEXT, type("a.docx"))
        assertEquals(DocType.TEXT, type("a.csv"))
        assertEquals(DocType.OTHER, type("a.apk"))
        assertEquals(DocType.OTHER, type("a.bin"))
    }

    @Test fun theMostUsefulToolComesFirst() {
        assertEquals(ToolRegistry.TRIMMER, ids("a.mp4").first())
        assertEquals(ToolRegistry.STICKERS, ids("a.gif").first())
        assertEquals(ToolRegistry.SIGN_PDF, ids("a.pdf").first())
        assertEquals(ToolRegistry.CHAT_STATS, ids("a.zip", DocType.WHATSAPP).first())
        assertFalse(ToolRegistry.PHOTO_BLUR in ids("a.tiff"))
        assertTrue(ToolRegistry.CONVERTER in ids("a.csv"))
        assertFalse(ToolRegistry.CONVERTER in ids("a.txt"))
    }

    @Test fun everyListedToolExistsOnce() {
        val known = ToolRegistry.tools.map { it.id }.toSet()
        for (name in listOf("a.mp4", "a.gif", "a.pdf", "a.jpg", "a.mp3", "a.zip", "a.txt", "a.md", "a.bin")) {
            val ids = ids(name)
            assertEquals(name, ids.distinct(), ids)
            assertTrue("$name: ${ids - known}", known.containsAll(ids))
        }
        assertTrue(known.containsAll(ids("a.zip", DocType.WHATSAPP)))
    }

    @Test fun aChatIsFoundInItsZip() {
        assertTrue(ChatSniffer.isChat(chat))
        assertFalse(ChatSniffer.isChat("Liste de courses\n- pain\n".toByteArray()))
        assertEquals(ChatSniffer.Holds.CHAT, ChatSniffer.zipHolds(zip("IMG-1.jpg" to ByteArray(90_000), "_chat.txt" to chat)))
        assertEquals(ChatSniffer.Holds.OTHER, ChatSniffer.zipHolds(zip("notes.txt" to "bonjour".toByteArray(), "a.jpg" to ByteArray(10))))
        assertEquals(ChatSniffer.Holds.OTHER, ChatSniffer.zipHolds(ByteArrayInputStream(ByteArray(0))))
    }

    @Test fun theDataOfAnAppGoesToRewind() {
        val data = zip("media/a.jpg" to ByteArray(9_000), "json/snap_history.json" to "{}".toByteArray())
        assertEquals(ChatSniffer.Holds.SOCIAL, ChatSniffer.zipHolds(data))
        assertEquals(ToolRegistry.REWIND, ids("a.zip", DocType.SOCIAL).first())
        assertTrue(ToolRegistry.tools.map { it.id }.containsAll(ids("a.zip", DocType.SOCIAL)))
    }
}
