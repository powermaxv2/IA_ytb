package com.powermaxv2.ytdownloader.ui.hub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextToolsTest {
    private fun ids(from: String?, vararg files: Pair<String, String>) =
        NextTools.after(from, files.map { it.first }, files.map { it.second }).map { it.id }

    private val pdf = "bail.pdf" to "application/pdf"
    private val photo = "photo.jpg" to "image/jpeg"
    private val video = "film.mp4" to "video/mp4"
    private val sound = "son.mp3" to "audio/mpeg"

    @Test fun `a scan can be signed, watermarked or made lighter`() {
        assertEquals(listOf(ToolRegistry.SIGN_PDF, ToolRegistry.WATERMARK, ToolRegistry.COMPRESSOR), ids(ToolRegistry.SCANNER, pdf))
    }

    @Test fun `a tool never suggests itself`() {
        val files = listOf(pdf, photo, video, sound)
        ToolRegistry.available.forEach { tool ->
            files.forEach { assertFalse("${tool.id} ${it.first}", tool.id in ids(tool.id, it)) }
        }
    }

    @Test fun `at most three tools, all of them openable`() {
        listOf(pdf, photo, video, sound).forEach { file ->
            val found = ids(null, file)
            assertEquals(file.first, NextTools.SHOWN, found.size)
            found.forEach { assertTrue(it, ToolRegistry.find(it) != null) }
        }
    }

    @Test fun `several files only go to tools that take several`() {
        assertEquals(listOf(ToolRegistry.COLLAGE, ToolRegistry.PDF_JOIN, ToolRegistry.COMPRESSOR), ids(ToolRegistry.FRAME_GRAB, photo, photo))
        assertEquals(listOf(ToolRegistry.COMPRESSOR), ids(ToolRegistry.STATUS_SPLIT, video, video))
        assertEquals(emptyList<String>(), ids(null, sound, sound))
    }

    @Test fun `too many photos for a collage or a PDF`() {
        assertFalse(ToolRegistry.COLLAGE in ids(null, *Array(10) { photo }))
        assertFalse(ToolRegistry.PDF_JOIN in ids(null, *Array(21) { photo }))
        assertEquals(emptyList<String>(), ids(null, *Array(51) { photo }))
    }

    @Test fun `mixed files keep only the tools that take them all`() {
        assertEquals(listOf(ToolRegistry.COMPRESSOR, ToolRegistry.PDF_JOIN), ids(null, pdf, photo))
        assertEquals(emptyList<String>(), ids(null, "note.txt" to "text/plain", sound))
    }

    @Test fun `no round trips`() {
        assertFalse(ToolRegistry.PDF_JOIN in ids(ToolRegistry.PDF_IMAGES, photo, photo))
        assertFalse(ToolRegistry.VOICE_TEXT in ids(ToolRegistry.READ_ALOUD, sound))
        assertEquals(emptyList<String>(), ids(ToolRegistry.CONVERTER, "table.csv" to "text/csv"))
    }

    @Test fun `a GIF is not sent to the photo tools`() {
        assertEquals(listOf(ToolRegistry.PREVIEW), ids(ToolRegistry.GIF_MAKER, "chat.gif" to "image/gif"))
    }

    @Test fun `a TIFF goes nowhere, Android cannot read it`() {
        assertEquals(emptyList<String>(), ids(ToolRegistry.CONVERTER, "scan.tiff" to "image/tiff"))
        assertEquals(emptyList<String>(), ids(null, "scan.tif" to "application/octet-stream"))
    }

    @Test fun `the name tells the kind when the type does not`() {
        assertEquals(ids(null, pdf), ids(null, "BAIL.PDF" to "application/octet-stream"))
        assertEquals(emptyList<String>(), ids(null, "truc.xyz" to "application/octet-stream"))
        assertEquals(emptyList<String>(), ids(null))
    }
}
