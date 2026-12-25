package com.powermaxv2.ytdownloader.core.words

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The real word lists, read as on the phone. */
class WordListTest {
    private fun list(language: WordLanguage) = WordList(File("src/main/assets/${language.asset}").readBytes(), language)
    private val french = list(WordLanguage.FRENCH)

    private fun valid(word: String) = french.check(word)!!.valid

    @Test fun theListsAreWhole() {
        assertEquals(311_537, french.size)
        assertEquals(270_658, list(WordLanguage.ENGLISH).size)
        assertEquals(635_090, list(WordLanguage.SPANISH).size)
    }

    @Test fun wordsAreChecked() {
        listOf("maison", "Été", "mangerions", "chevaux", "cœur", "whisky", "xi", "qi", "ça", "blog").forEach { assertTrue(it, valid(it)) }
        listOf("maizon", "zzz", "kg", "bonjourr", "cm").forEach { assertFalse(it, valid(it)) }
    }

    @Test fun whatIsNotAWordHasNoVerdict() {
        listOf("", "a", "12", "abcdefghijklmnopq").forEach { assertNull(it, french.check(it)) }
    }

    @Test fun pointsFollowTheTiles() {
        assertEquals(10 + 1 + 1 + 1 + 1, french.check("wagon")!!.points - 1)
        assertEquals(1 + 1 + 1, french.check("été")!!.points)
        assertEquals(10 + 1, list(WordLanguage.ENGLISH).check("za")!!.points)
    }

    @Test fun oneMoreLetter() {
        val chat = french.check("chat")!!
        assertTrue("chats" in chat.after)
        assertTrue("achat" in chat.before)
    }

    @Test fun wordsAreMadeFromTheRack() {
        val found = french.find("maisonx", limit = 1000)
        assertTrue(found.words.any { it.word == "maison" })
        assertEquals(found.total, found.words.size)
        found.words.forEach { w -> w.word.groupingBy { it }.eachCount().forEach { (c, n) -> assertTrue(w.word, n <= "maisonx".count { it == c }) } }
        assertEquals(found.words.map { it.points }.sortedDescending(), found.words.map { it.points })
    }

    @Test fun aBlankIsWorthNothing() {
        val zoo = french.find("oo?", limit = 1000).words.first { it.word == "zoo" }
        assertEquals(2, zoo.points)
        assertEquals(setOf(0), zoo.jokers)
    }

    @Test fun lettersOfTheBoardStayTogether() {
        val found = french.find("ers", board = "chat", limit = 1000).words
        assertTrue(found.any { it.word == "chats" })
        assertTrue(found.isNotEmpty() && found.all { "chat" in it.word })
        // A letter of the board can't be spent twice.
        assertFalse(french.find("s", board = "o", limit = 1000).words.any { it.word == "oos" || it.word == "sos" })
    }

    @Test fun anEmptyRackFindsNothing() = assertEquals(0, french.find("", board = "chat").total)

    @Test fun enyeIsALetterInSpanish() {
        val spanish = list(WordLanguage.SPANISH)
        assertTrue(spanish.check("año")!!.valid)
        assertEquals("año", spanish.check("AÑO")!!.word)
        assertEquals(1 + 8 + 1, spanish.check("año")!!.points)
        assertTrue(spanish.find("oañ").words.any { it.word == "año" })
    }
}
