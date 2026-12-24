package com.powermaxv2.ytdownloader.core.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class CapsuleTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 23)
    private fun at(text: String) = LocalDateTime.parse(text).atZone(paris).toInstant().toEpochMilli()
    private fun pick(i: Int, mime: String) = CapsulePick("content://x/$i", "f$i", mime, 10)

    @Test fun countdownInWords() {
        fun said(open: String, now: String) = CapsuleDates.countdown(at(open), at(now), paris)
        assertEquals("c'est le moment", said("2027-01-01T00:00", "2027-01-01T00:00"))
        assertEquals("dans 1 min", said("2027-01-01T00:00", "2026-12-31T23:59:30"))
        assertEquals("dans 3 h 05", said("2027-01-01T00:00", "2026-12-31T20:55"))
        assertEquals("dans 2 jours", said("2027-01-02T00:00", "2026-12-31T00:00"))
        assertEquals("dans 9 jours", said("2027-01-01T00:00", "2026-12-23T18:00"))
        assertEquals("dans 3 mois", said("2027-03-23T00:00", "2026-12-23T18:00"))
        assertEquals("dans 1 an", said("2027-12-23T00:00", "2026-12-23T00:00"))
        assertEquals("dans 5 ans et 2 mois", said("2032-02-23T00:00", "2026-12-23T18:00"))
        // Across the change to summer time.
        assertEquals("dans 2 jours", said("2027-03-29T00:00", "2027-03-27T00:00"))
    }

    @Test fun aClosedCapsuleTellsNothingButItsTitleAndDates() {
        val c = Capsule("a", "Été", "secret", openAt = 100, createdAt = 0, files = listOf(VaultItem("0".repeat(32), "n", "image/jpeg", 1, 1, false)))
        assertEquals("", c.curtained().note)
        assertTrue(c.curtained().files.isEmpty())
        assertEquals(c.copy(opened = true), c.copy(opened = true).curtained())
        assertFalse(c.isDue(99))
        assertTrue(c.isDue(100))
        // Once opened, a clock set back does not shut it again.
        assertTrue(c.copy(opened = true).isDue(0))
        assertEquals(0.5f, c.waited(50), 0.001f)
        assertEquals(1f, c.waited(500), 0f)
    }

    @Test fun whatIsMissingBeforeClosing() {
        val ok = CapsuleDraft(title = "Été", note = "coucou", date = today.plusDays(1))
        assertNull(ok.problem(today))
        assertNotNull(ok.copy(title = "  ").problem(today))
        assertNotNull(ok.copy(note = " ").problem(today))
        assertNull(ok.copy(note = "", picks = listOf(pick(1, "image/png"))).problem(today))
        assertNotNull(ok.copy(date = null).problem(today))
        assertNotNull(ok.copy(date = today).problem(today))
        assertNotNull(ok.copy(date = today.plusYears(51)).problem(today))
    }

    @Test fun photosAndOneVideoOrOneSound() {
        val full = CapsuleDraft().plus(List(14) { pick(it, "image/jpeg") })
        assertEquals(CapsuleDraft.MAX_PHOTOS, full.picks.size)
        assertNotNull(full.message)
        val mixed = CapsuleDraft().plus(listOf(pick(1, "image/jpeg"), pick(2, "video/mp4")))
        assertNull(mixed.message)
        assertEquals(2, mixed.plus(listOf(pick(3, "audio/ogg"))).picks.size)
        assertNotNull(mixed.plus(listOf(pick(3, "audio/ogg"))).message)
        assertNotNull(CapsuleDraft().plus(listOf(pick(4, "application/pdf"))).message)
        // The same file twice counts once, without a fuss.
        assertEquals(mixed.picks, mixed.plus(listOf(pick(1, "image/jpeg"))).picks)
    }

    @Test fun timeNeverGoesBack() {
        val start = CapsuleClock.read(null, wall = 1_000_000_000, elapsed = 5_000, boot = 7)
        assertEquals(1_000_000_000, start.now)
        // Clock set back a day, same start-up: Gulp counts on by itself.
        val back = CapsuleClock.read(start.mark, wall = 913_600_000, elapsed = 65_000, boot = 7)
        assertEquals(1_000_060_000, back.now)
        // Set back, then the phone restarted: the highest time seen stands.
        val reboot = CapsuleClock.read(back.mark, wall = 913_600_000, elapsed = 100, boot = 8)
        assertEquals(1_000_060_000, reboot.now)
        assertFalse(reboot.jumped)
    }

    @Test fun aClockPushedForwardIsCaughtUntilTheNextStart() {
        val start = CapsuleClock.read(null, 1_000_000_000, 5_000, 7)
        val pushed = CapsuleClock.read(start.mark, wall = 9_000_000_000, elapsed = 65_000, boot = 7)
        assertTrue(pushed.jumped)
        assertEquals(1_000_060_000, pushed.now)
        // Put right again: no trace left.
        assertFalse(CapsuleClock.read(pushed.mark, 1_000_120_000, 125_000, 7).jumped)
        // Known limit, told to the user: a restart lets the false date through.
        assertEquals(9_000_000_000, CapsuleClock.read(pushed.mark, 9_000_000_000, 100, 8).now)
        // Small corrections by the network are fine, and an unknown start-up number is never an accusation.
        assertFalse(CapsuleClock.read(start.mark, 1_000_090_000, 65_000, 7).jumped)
        assertFalse(CapsuleClock.read(start.mark.copy(boot = -1), 9_000_000_000, 65_000, -1).jumped)
    }

    @Test fun clockMarkReadsBackAndIgnoresRubbish() {
        val mark = ClockMark(12, 34, 5)
        assertEquals(mark, ClockMark.decode(mark.encode()))
        listOf(null, "", "1;2", "a;b;c", "1;2;x").forEach { assertNull(ClockMark.decode(it)) }
    }

    @Test fun remindersKeepOnlyAnIdAndATime() {
        val waiting = mapOf("aa" to 10L, "bb" to 30L, "cc" to 20L)
        assertEquals(waiting, CapsulePlan.decode(CapsulePlan.encode(waiting)))
        assertEquals(emptyMap<String, Long>(), CapsulePlan.decode(null))
        assertEquals(emptyMap<String, Long>(), CapsulePlan.decode("zz,:4,x:y"))
        assertEquals(setOf("aa"), CapsulePlan.due(waiting, 10))
        assertEquals(20L, CapsulePlan.next(waiting, 10))
        assertNull(CapsulePlan.next(waiting, 30))
        assertEquals(at("2027-07-14T10:00"), CapsulePlan.remindAt(LocalDate.of(2027, 7, 14), paris))
        val words = (CapsuleReminders.TITLE + CapsuleReminders.TEXT).lowercase()
        listOf("capsule", "coffre", "photo", "secret").forEach { assertFalse(it in words) }
    }
}
