package com.powermaxv2.ytdownloader.core.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class CourseTest {
    /** Ten words every ten seconds, with a real pause every six and a half minutes. */
    private fun lesson(minutes: Int): List<Spoken> = (0 until minutes * 6).map { i ->
        val start = i * 10_000L + if (i % 39 == 0 && i > 0) 4_000 else 0
        Spoken(start, i * 10_000L + 9_500, List(10) { "mot$i" }.joinToString(" "))
    }

    @Test fun cutsAtTheSilences() {
        val moments = CourseCut.moments(lesson(40), emptyList())
        assertTrue("${moments.size}", moments.size in 5..8)
        assertEquals(0L, moments.first().startMs)
        moments.zipWithNext { a, b -> assertTrue(b.startMs - a.startMs in CourseCut.MIN_MS..CourseCut.MAX_MS + 10_000) }
        // Nothing is lost or said twice.
        assertEquals(40 * 6 * 10, CourseText.words(moments))
        assertTrue(CourseCut.moments(emptyList(), emptyList()).isEmpty())
    }

    @Test fun marksDecideFirst() {
        val moments = CourseCut.moments(lesson(12), listOf(CourseMark(301_000, "Les exceptions"), CourseMark(302_000)))
        assertEquals(2, moments.size)
        assertEquals("Les exceptions", moments[1].title)
        assertFalse(moments[1].suggested)
        assertEquals(12 * 6 * 10, CourseText.words(moments))
    }

    @Test fun titlesComeFromTheWords() {
        val titles = CourseTitles.suggest(listOf("la cellule et les cellules du noyau alors la cellule", "la guerre et la paix puis la guerre", "euh voilà"))
        assertTrue(titles[0], titles[0].startsWith("Cellule"))
        assertTrue(titles[1], titles[1].startsWith("Guerre"))
        assertEquals("Moment 3", titles[2])
    }

    @Test fun searchIgnoresAccents() {
        val moments = listOf(CourseMoment("L'été", 0, listOf(CourseParagraph(0, 1, "Un cœur, des ÉTÉS"))))
        val hits = CourseSearch.find(moments, "ete")
        assertEquals(listOf(-1, 0), hits.map { it.paragraph })
        assertEquals("ÉTÉ", "Un cœur, des ÉTÉS".substring(hits[1].ranges.single()))
        assertEquals("cœur", "Un cœur, des ÉTÉS".substring(CourseSearch.ranges("Un cœur, des ÉTÉS", "coeur").single()))
        assertTrue(CourseSearch.find(moments, "  ").isEmpty())
    }

    @Test fun edits() {
        val moments = listOf(CourseMoment("Un", 0, listOf(CourseParagraph(0, 1, "a"), CourseParagraph(2, 3, "b")), suggested = true))
        assertEquals("c d", CourseEdit.paragraph(moments, 0, 1, " c d ")[0].paragraphs[1].text)
        assertEquals(1, CourseEdit.paragraph(moments, 0, 0, " ")[0].paragraphs.size)
        assertEquals(moments, CourseEdit.paragraph(moments, 3, 0, "x"))
        assertEquals(moments, CourseEdit.title(moments, 0, "  "))
        assertFalse(CourseEdit.title(moments, 0, "Deux")[0].suggested)
    }

    @Test fun piecesDropAWordCutInTwo() {
        val said = listOf(Spoken(0, 60_000, "a"), Spoken(170_000, 179_900, "b"))
        val kept = CoursePieces.keep(said, 0, 180_000, last = false)
        assertEquals(1, kept.spoken.size)
        assertTrue(kept.nextMs in 60_000..170_000)
        assertEquals(2, CoursePieces.keep(said, 0, 180_000, last = true).spoken.size)
        // One breath fills the piece: kept, or it would be heard forever.
        assertEquals(180_000, CoursePieces.keep(listOf(Spoken(0, 180_000, "a")), 0, 180_000, last = false).nextMs)
        assertNull(CoursePieces.remainingMs(1_000, 1_000, 1_000))
        assertEquals(30_000L, CoursePieces.remainingMs(60_000, 30_000, 60_000))
    }

    @Test fun wording() {
        assertEquals("1 h 05", CourseText.length(65 * 60_000L))
        assertEquals("Cours du 1er mai à 9h05", CourseText.defaultTitle(LocalDateTime.of(2026, 5, 1, 9, 5)))
        val info = CourseInfo("aaaaaaaa", "Bio *1*", 0, 60_000)
        val moments = listOf(CourseMoment("Un", 0, listOf(CourseParagraph(0, 1, "- pas une liste"))), CourseMoment("Deux", 61_000, emptyList()))
        val md = CourseFiles.markdown(info, moments, LocalDateTime.of(2026, 5, 1, 9, 5))
        assertTrue(md, md.startsWith("# Bio \\*1\\*\n") && "\\- pas une liste" in md)
        assertTrue("2. Deux (1:01)" in CourseFiles.text(info, moments, LocalDateTime.of(2026, 5, 1, 9, 5)))
    }

    @Test fun commandLines() {
        val line = CourseArgs.piece("/in.m4a", 180_050, 60_000, "/out.pcm")
        assertTrue("$line", line.indexOf("-ss") < line.indexOf("-i") && "180.050" in line && "60.000" in line)
        assertEquals("copy", CourseArgs.join("/a", "/b").let { it[it.indexOf("-c:a") + 1] })
    }
}
