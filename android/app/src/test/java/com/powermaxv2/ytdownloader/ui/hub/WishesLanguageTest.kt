package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.Language
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The sentences understood in English and Spanish; run with -PtestLang=ENGLISH or SPANISH. The durations work in every language. */
class WishesLanguageTest {
    private fun tool(sentence: String) = Wishes.read(sentence).firstOrNull()?.toolId

    @Test fun durations() {
        assertEquals(10 * 60_000L, Wishes.durationIn("ring in 10 minutes"))
        assertEquals(30 * 60_000L, Wishes.durationIn("tell me in half an hour"))
        assertEquals(90 * 60_000L, Wishes.durationIn("an hour and a half"))
        assertEquals(90 * 60_000L, Wishes.durationIn("una hora y media"))
        assertEquals(5 * 60_000L, Wishes.durationIn("avísame en cinco minutos"))
    }

    @Test fun english() {
        assumeTrue(Lang.current == Language.ENGLISH)
        assertEquals(ToolRegistry.COMPRESSOR, tool("my video is too heavy for Discord"))
        assertEquals(ToolRegistry.TIMER, tool("ring in 10 minutes"))
        assertEquals(ToolRegistry.PHOTO_BLUR, tool("blur a number plate"))
        assertEquals(ToolRegistry.TRIMMER, tool("cut a video"))
        assertEquals(ToolRegistry.BILL_SPLIT, tool("split the bill with friends"))
        assertEquals(ToolRegistry.SCANNER, tool("scan a page"))
        assertEquals(ToolRegistry.CHESS, tool("play chess"))
        assertEquals(ToolRegistry.WORDS, tool("does this word exist"))
    }

    @Test fun spanish() {
        assumeTrue(Lang.current == Language.SPANISH)
        assertEquals(ToolRegistry.COMPRESSOR, tool("mi archivo es demasiado pesado"))
        assertEquals(ToolRegistry.TIMER, tool("avísame en 10 minutos"))
        assertEquals(ToolRegistry.PHOTO_BLUR, tool("difuminar una matrícula"))
        assertEquals(ToolRegistry.TRIMMER, tool("cortar un vídeo"))
        assertEquals(ToolRegistry.BILL_SPLIT, tool("dividir la cuenta entre amigos"))
        assertEquals(ToolRegistry.DARTS, tool("contar los puntos de los dardos"))
    }
}
