package com.powermaxv2.ytdownloader.ui.simple

import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleButtonsTest {
    private val usual = SimpleButtons.choices.take(6).map { it.toolId }

    @Test fun everyButtonOpensATool() {
        SimpleButtons.choices.forEach { assertNotNull(it.toolId, ToolRegistry.find(it.toolId)) }
        assertEquals(SimpleButtons.choices.size, SimpleButtons.choices.distinctBy { it.toolId }.size)
        // A sentence, not a tool's name.
        SimpleButtons.choices.forEach { assertTrue(it.sentence, ' ' in it.sentence && it.help.endsWith(".")) }
    }

    @Test fun sixButtonsAtMostAndNeverNone() {
        assertEquals(usual, SimpleButtons.of(emptyList()).map { it.toolId })
        assertEquals(usual, SimpleButtons.of(listOf("gone")).map { it.toolId })
        assertNull(SimpleButtons.toggled(emptyList(), ToolRegistry.LEVEL))
        val five = SimpleButtons.toggled(emptyList(), usual[2])!!
        assertEquals(usual - usual[2], five)
        assertEquals(five + ToolRegistry.LEVEL, SimpleButtons.toggled(five, ToolRegistry.LEVEL))
        assertNull(SimpleButtons.toggled(listOf(ToolRegistry.LEVEL), ToolRegistry.LEVEL))
    }

    @Test fun greets() {
        assertEquals("Bonjour Mamie", greeting(" Mamie ", 9))
        assertEquals("Bonsoir", greeting("", 21))
    }
}
