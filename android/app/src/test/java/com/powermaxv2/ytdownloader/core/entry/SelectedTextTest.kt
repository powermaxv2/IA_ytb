package com.powermaxv2.ytdownloader.core.entry

import com.powermaxv2.ytdownloader.core.qr.QrCodec
import com.powermaxv2.ytdownloader.core.qr.QrKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectedTextTest {
    @Test fun nothingToRead() {
        assertNull(SelectedText.of(null))
        assertNull(SelectedText.of(""))
        assertNull(SelectedText.of(" \n\t"))
    }

    @Test fun longTextIsCapped() {
        assertEquals(SelectedText.MAX_CHARS, SelectedText.of("a".repeat(SelectedText.MAX_CHARS + 5_000))!!.length)
        assertEquals("abc", SelectedText.of(StringBuilder("abc")))
    }

    @Test fun neverHalfAnEmoji() {
        assertEquals("ab", SelectedText.cut("ab😀c", 3))
        assertEquals("ab😀", SelectedText.cut("ab😀c", 4))
        assertEquals("", SelectedText.cut("😀", 0))
        assertEquals("ab", SelectedText.cut("ab", 2))
    }

    @Test fun whatIsKeptAlwaysMakesAQrCode() {
        val texts = listOf("a", "é", "漢", "😀", "a漢é😀").map { it.repeat(3_000) }
        texts.forEach { text ->
            val kept = SelectedText.forQr(text)
            assertTrue(text.startsWith(kept))
            assertNotNull(text.take(4), QrCodec.encode(kept))
        }
        assertEquals(QrCodec.MAX_CHARS, SelectedText.forQr("a".repeat(3_000)).length)
        assertTrue(SelectedText.forQr("漢".repeat(3_000)).length < QrCodec.MAX_CHARS)
        assertEquals("court", SelectedText.forQr("  court \n"))
    }

    @Test fun anAddressFillsTheLinkField() {
        val link = SelectedText.qrDraft(" https://exemple.fr/page?a=1 ")
        assertEquals(QrKind.LINK, link.kind)
        assertEquals("https://exemple.fr/page?a=1", link.encoded())
        val text = SelectedText.qrDraft("Rendez-vous sur https://exemple.fr à 18 h")
        assertEquals(QrKind.TEXT, text.kind)
        assertEquals("Rendez-vous sur https://exemple.fr à 18 h", text.encoded())
        val long = SelectedText.qrDraft("https://exemple.fr/" + "a".repeat(400))
        assertEquals(QrKind.TEXT, long.kind)
        assertEquals(419, long.encoded()!!.length)
    }

    @Test fun numbersAreGrouped() {
        assertEquals("900", SelectedText.grouped(900))
        assertEquals("20\u00A0000", SelectedText.grouped(20_000))
        assertEquals("100\u00A0000", SelectedText.grouped(100_000))
    }
}
