package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.ChatSample
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.WhatsAppChat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RewindPlanTest {
    private fun chat(vararg lines: String): List<ChatMessage> = WhatsAppChat.parse(lines.joinToString("\n"))!!

    /** [n] messages a minute apart, by [people] in turn, on [date]. */
    private fun day(date: String, n: Int, people: List<String>, hour: Int = 20, text: (Int) -> String = { "message numéro $it" }): List<String> =
        (0 until n).map { "$date ${hour + it / 60}:${(it % 60).toString().padStart(2, '0')} - ${people[it % people.size]}: ${text(it)}" }

    private fun story(messages: List<ChatMessage>, group: String = "Les Zinzins", mode: NameMode = NameMode.REAL): List<RewindScene> {
        val stats = ChatStats.of(messages)
        return RewindPlan.scenes(stats, group, RewindNames(stats.people.map { it.name }, mode))
    }

    private fun kinds(scenes: List<RewindScene>) = scenes.map { it.kind }

    @Test fun `the example has every scene, in order`() {
        val scenes = story(ChatSample.stats.messages, ChatSample.NAME)
        assertEquals(
            listOf(
                SceneKind.OPENING, SceneKind.TOTAL, SceneKind.PODIUM, SceneKind.FAST, SceneKind.HOUR, SceneKind.RECORD, SceneKind.STREAK,
                SceneKind.REFRAIN, SceneKind.QUIZ, SceneKind.EMOJI, SceneKind.RECAP,
            ),
            kinds(scenes),
        )
        assertEquals(RewindScene.INK, scenes[0].from)
        assertEquals(SceneKind.OPENING.background, scenes[1].from)
        assertEquals(listOf(false, true), scenes.takeLast(2).map { it.last })
        assertTrue(ChatSample.NAME in scenes[0].description)
    }

    @Test fun `too few messages make no story`() {
        val few = chat(*day("01/03/2026", 9, listOf("Ana", "Bob")).toTypedArray())
        assertEquals(emptyList<RewindScene>(), story(few))
        assertEquals(listOf(RewindPeriod.All), RewindPlan.periods(emptyList()))
        assertEquals(emptyList<ChatMessage>(), RewindPlan.slice(emptyList(), RewindPeriod.LastYear))
    }

    @Test fun `two people on a single day`() {
        val scenes = story(chat(*day("01/03/2026", 40, listOf("Ana", "Bob")).toTypedArray()))
        // No record on one day, no refrain nor emoji in messages that are all different.
        assertEquals(listOf(SceneKind.OPENING, SceneKind.TOTAL, SceneKind.PODIUM, SceneKind.FAST, SceneKind.HOUR, SceneKind.RECAP), kinds(scenes))
        val opening = scenes[0].data as SceneData.Opening
        assertEquals("1 mars 2026", opening.period)
        assertEquals("Deux personnes, une discussion, zéro temps mort.", opening.line)
        assertEquals("Le tout en une seule journée.", (scenes[1].data as SceneData.Total).perDay)
        val podium = scenes[2].data as SceneData.Podium
        assertEquals(2, podium.ranks.size)
        assertEquals("Ça se joue à presque rien. Belle bataille !", podium.line)
    }

    @Test fun `someone alone gets no ranking`() {
        val scenes = story(chat(*day("01/03/2026", 12, listOf("Ana")).toTypedArray()))
        assertFalse(SceneKind.PODIUM in kinds(scenes))
        assertFalse(SceneKind.FAST in kinds(scenes))
        assertNull((scenes.first { it.kind == SceneKind.HOUR }.data as SceneData.Hour).owl)
    }

    @Test fun `night owl and record day`() {
        val people = listOf("Ana", "Bob", "Chloé")
        val lines = day("01/03/2026", 5, people) + day("02/03/2026", 5, people) + day("03/03/2026", 5, people) +
            day("04/03/2026", 60, listOf("Chloé"), hour = 1)
        val scenes = story(chat(*lines.toTypedArray()))
        val hour = scenes.first { it.kind == SceneKind.HOUR }.data as SceneData.Hour
        assertEquals(1, hour.peak)
        assertEquals("Chloé", hour.owl)
        val record = scenes.first { it.kind == SceneKind.RECORD }.data as SceneData.Record
        assertEquals(listOf("mercredi", 4, "mars 2026", 60), listOf(record.weekday, record.day, record.month, record.count))
        assertTrue(record.line.startsWith("3 fois plus"))
    }

    @Test fun `periods offered and cut`() {
        val people = listOf("Ana", "Bob")
        val messages = chat(
            *(day("10/02/2024", 12, people) + day("15/06/2025", 12, people) + day("14/06/2026", 12, people) + day("15/06/2026", 12, people)).toTypedArray(),
        )
        assertEquals(
            listOf(RewindPeriod.LastYear, RewindPeriod.Year(2026), RewindPeriod.Year(2025), RewindPeriod.Year(2024), RewindPeriod.All),
            RewindPlan.periods(messages),
        )
        // A year to the day: 15/06/2025 is out.
        assertEquals(24, RewindPlan.slice(messages, RewindPeriod.LastYear).size)
        assertEquals(12, RewindPlan.slice(messages, RewindPeriod.Year(2024)).size)
        assertEquals(48, RewindPlan.slice(messages, RewindPeriod.All).size)
        val year = story(RewindPlan.slice(messages, RewindPeriod.Year(2025)))
        assertEquals("15 juin 2025", (year[0].data as SceneData.Opening).period)
        assertEquals(12, (year[1].data as SceneData.Total).count)
        // Within one year, there is nothing to choose.
        assertEquals(listOf(RewindPeriod.All), RewindPlan.periods(chat(*day("10/02/2024", 12, people).toTypedArray())))
    }

    @Test fun `an insult, a link or a one-off is not a refrain`() {
        val people = listOf("Ana", "Bob")
        val texts = List(8) { "connard" } + List(7) { "https://youtu.be/x" } + List(6) { "ok" }
        val scenes = story(chat(*day("01/03/2026", texts.size, people) { texts[it] }.toTypedArray()))
        assertEquals("ok", (scenes.first { it.kind == SceneKind.REFRAIN }.data as SceneData.Refrain).text)
        // Words that only start like one are fine.
        val concert = story(chat(*day("01/03/2026", 12, people) { "concert" }.toTypedArray()))
        assertTrue(SceneKind.REFRAIN in kinds(concert))
    }

    @Test fun `only emojis the phone can draw`() {
        val stats = ChatStats.of(chat(*day("01/03/2026", 20, listOf("Ana", "Bob")) { if (it % 3 == 0) "\uD83E\uDEE0" else "\uD83D\uDE02" }.toTypedArray()))
        val names = RewindNames(listOf("Ana", "Bob"), NameMode.REAL)
        val emoji = RewindPlan.scenes(stats, "G", names) { it != "\uD83D\uDE02" }.first { it.kind == SceneKind.EMOJI }.data as SceneData.Emoji
        assertEquals("\uD83E\uDEE0", emoji.emoji)
        assertTrue(RewindPlan.scenes(stats, "G", names) { false }.none { it.kind == SceneKind.EMOJI })
    }

    @Test fun `hidden names never come out`() {
        val people = listOf("Camille Durand", "Inès 🌸", "+33 6 12 34 56 78", "Théo")
        val texts = listOf("Camille arrête", "ineeees !!", "merci Théo", "@33612345678 ?", "Bon anniv Julie", "allez cam", "on mange quand", "THEO")
        val lines = (1..6).flatMap { d ->
            day("0$d/03/2026", 60, people, hour = if (d == 6) 1 else 20) { texts[(it / 2 + d) % texts.size] }
        }
        val messages = chat(*lines.toTypedArray())
        for (mode in listOf(NameMode.NUMBERS, NameMode.INITIALS)) {
            for (group in listOf("Camille", "Anniv de théo", "Les potes à Julie", "+33 6 12 34 56 78")) {
                val drawn = story(messages, group, mode).joinToString(" ") { it.description }
                val plain = RewindNames.normalized(drawn)
                for (secret in listOf("camile", "durand", "ines", "theo", "julie", "🌸", "12 34", "3361")) {
                    assertFalse("$secret in $drawn", secret in plain)
                }
                assertTrue("on mange quand" in drawn)
                assertTrue(RewindNames.GROUP in drawn)
            }
        }
        // A harmless name stays.
        assertTrue("Coloc Belleville" in story(messages, "Coloc Belleville", NameMode.NUMBERS)[0].description)
    }

    @Test fun `labels do not depend on the period`() {
        val names = RewindNames(listOf("Ana", "Bob", "Alex", "🦊"), NameMode.INITIALS)
        assertEquals(listOf("A.", "B.", "A. (2)", "Personne 4"), listOf("Ana", "Bob", "Alex", "🦊").map(names::of))
        assertFalse(names.canQuote("bravo 🦊"))
        assertEquals("Personne 2", RewindNames(listOf("Ana", "Bob"), NameMode.NUMBERS).of("Bob"))
        assertEquals("N° …78", RewindNames(listOf("+33 6 12 34 56 78"), NameMode.REAL).of("+33 6 12 34 56 78"))
        assertEquals("Quelqu'un", names.of("inconnu"))
    }

    @Test fun `group names`() {
        val real = RewindNames(listOf("Ana", "Bob", "Chloé"), NameMode.REAL)
        assertEquals("Coloc", real.group("Coloc (1)"))
        assertEquals(RewindNames.GROUP, real.group("chat"))
        assertEquals("Chez Ana", real.group("Chez Ana"))
        // Two people: the file is named after one of them.
        assertEquals(RewindNames.DUO, RewindNames(listOf("Ana", "Doudou"), NameMode.NUMBERS).group("Mon cœur"))
    }

    @Test fun `a word that is never written in lowercase may be a name`() {
        val names = RewindNames(listOf("Ana", "Bob", "Chloé"), NameMode.NUMBERS)
        assertFalse(names.canQuote("Kiki ?") { false })
        assertTrue(names.canQuote("Grave") { it == "grave" })
        assertTrue(names.canQuote("Mdr") { false })
        assertFalse(names.canQuote("on attend Kiki") { true })
    }

    @Test fun `video frames cover every scene to its end`() {
        val scenes = RewindPlan.story(listOf(SceneData.Total(12, "a", "b"), SceneData.Profile("a", "b", "c", "d")))
        val total = RewindPlan.totalFrames(scenes)
        assertEquals((4_600 + 5_200) * 30 / 1_000, total)
        assertEquals(9_800L, RewindPlan.totalMs(scenes))
        assertEquals(scenes[0] to 0f, RewindPlan.at(scenes, 0))
        assertEquals(scenes[0] to 1f, RewindPlan.at(scenes, 137))
        assertEquals(scenes[1] to 0f, RewindPlan.at(scenes, 138))
        assertEquals(scenes[1] to 1f, RewindPlan.at(scenes, total - 1))
        assertEquals("f00012.jpg", RewindPlan.frameName(12))
    }

    @Test fun `ffmpeg stays in the work folder`() {
        val args = RewindPlan.args("/c/gulp-work", "/c/gulp-work/a/frames", "/c/gulp-work/a/out/r.mp4")
        assertEquals("/c/gulp-work/a/frames/f%05d.jpg", args[args.indexOf("-i") + 1])
        assertEquals("/c/gulp-work/a/out/r.mp4", args.last())
        assertTrue(runCatching { RewindPlan.args("/c/gulp-work", "/sdcard/x", "/c/gulp-work/a/r.mp4") }.isFailure)
    }
}
