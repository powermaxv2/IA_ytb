package com.powermaxv2.ytdownloader.core.warranty

import com.powermaxv2.ytdownloader.core.convert.Csv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class WarrantyTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val today = day("2026-06-15")

    private fun day(text: String) = LocalDate.parse(text)
    private fun at(text: String, zone: ZoneId = paris): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun card(id: String, purchase: String, months: Int = 24, name: String = id, reminders: ReminderChoice = ReminderChoice.BOTH) =
        Warranty(id = id, name = name, purchase = day(purchase), months = months, reminders = reminders)

    // MARK: - Dates

    @Test fun endKeepsTheDayOrTakesTheLastOfTheMonth() {
        assertEquals(day("2028-03-10"), WarrantyDates.end(day("2026-03-10"), 24))
        assertEquals(day("2027-02-28"), WarrantyDates.end(day("2026-08-31"), 6))
        assertEquals(day("2028-02-29"), WarrantyDates.end(day("2027-08-31"), 6))
        assertEquals(day("2025-02-28"), WarrantyDates.end(day("2024-02-29"), 12))
        assertEquals(day("2028-02-29"), WarrantyDates.end(day("2024-02-29"), 48))
        assertEquals(day("2026-04-30"), WarrantyDates.end(day("2026-03-31"), 1))
    }

    @Test fun remainingInWords() {
        fun left(end: String) = WarrantyDates.remaining(day(end), today)
        assertEquals("terminée", left("2026-06-14"))
        assertEquals("finit aujourd'hui", left("2026-06-15"))
        assertEquals("finit demain", left("2026-06-16"))
        assertEquals("finit dans 12 jours", left("2026-06-27"))
        assertEquals("finit dans 61 jours", left("2026-08-15"))
        assertEquals("encore 2 mois", left("2026-08-16"))
        assertEquals("encore 5 mois", left("2026-11-20"))
        assertEquals("encore 1 an", left("2027-06-15"))
        assertEquals("encore 11 mois", left("2027-06-14"))
        assertEquals("encore 1 an et 3 mois", left("2027-09-30"))
        assertEquals("encore 2 ans", left("2028-06-20"))
    }

    @Test fun monthsAreNeverBelowTwo() {
        var from = day("2023-01-01")
        repeat(800) {
            for (days in 55L..70L) assertFalse(WarrantyDates.remaining(from.plusDays(days), from).let { it == "encore 1 mois" || it == "encore 0 mois" })
            from = from.plusDays(1)
        }
    }

    @Test fun ringTexts() {
        assertEquals("12" to "jours", WarrantyDates.short(day("2026-06-27"), today))
        assertEquals("1" to "jour", WarrantyDates.short(day("2026-06-16"), today))
        assertEquals("23" to "mois", WarrantyDates.short(day("2028-06-01"), today))
        assertEquals("2" to "ans", WarrantyDates.short(day("2028-06-15"), today))
        assertEquals("fini", WarrantyDates.short(day("2026-06-14"), today).second)
    }

    @Test fun fractionStaysInBounds() {
        assertEquals(1f, WarrantyDates.fractionLeft(card("a", "2026-06-15"), today), 0f)
        assertEquals(1f, WarrantyDates.fractionLeft(card("a", "2026-07-15"), today), 0f)
        assertEquals(0f, WarrantyDates.fractionLeft(card("a", "2020-01-01"), today), 0f)
        assertEquals(0.5f, WarrantyDates.fractionLeft(card("a", "2025-06-15"), today), 0.01f)
    }

    @Test fun datesInFrenchAndThroughThePicker() {
        assertEquals("1er mars 2027", WarrantyDates.long(day("2027-03-01")))
        assertEquals("31 août 2026", WarrantyDates.long(day("2026-08-31")))
        listOf("2024-02-29", "2026-03-29", "1990-01-01").forEach { assertEquals(day(it), WarrantyDates.fromPicker(WarrantyDates.toPicker(day(it)))) }
    }

    // MARK: - List

    @Test fun soonestFirstAndTheOverLast() {
        val items = listOf(
            card("old", "2020-01-01"), card("late", "2026-06-01"), card("recent", "2024-06-10"), card("soon", "2024-07-01"), card("last", "2024-06-15"),
        )
        assertEquals(listOf("last", "soon", "late", "recent", "old"), Warranties.sorted(items, today).map { it.id })
    }

    @Test fun searchIgnoresAccentsAndCapitals() {
        val items = listOf(
            card("a", "2026-01-01", name = "Télévision").copy(store = "Darty"),
            card("b", "2026-01-01", name = "Casque").copy(note = "Série n° 42"),
        )
        assertEquals(listOf("a"), Warranties.search(items, " tele DARTY ").map { it.id })
        assertEquals(listOf("b"), Warranties.search(items, "serie 42").map { it.id })
        assertEquals(2, Warranties.search(items, "  ").size)
        assertTrue(Warranties.search(items, "vélo").isEmpty())
    }

    // MARK: - Price

    @Test fun pricesAsPeopleTypeThem() {
        assertEquals(129_990L, Price.parse("1 299,90"))
        assertEquals(129_990L, Price.parse("1.299,90 €"))
        assertEquals(129_900L, Price.parse("1.299"))
        assertEquals(4_990L, Price.parse("49.9"))
        assertEquals(4_900L, Price.parse("49,"))
        assertEquals(50L, Price.parse(",50"))
        listOf("", "abc", "-5", "12,3456", ",", "99999999999999999999").forEach { assertNull(it, Price.parse(it)) }
        assertEquals("1\u00A0299,90\u00A0€", Price.format(129_990))
        assertEquals("49\u00A0€", Price.format(4_900))
        assertEquals("0,05", Price.field(5))
        listOf(5L, 4_900L, 123_456_789L).forEach { assertEquals(it, Price.parse(Price.format(it))) }
    }

    // MARK: - Reminders

    @Test fun nextReminderIsAtTenOnThePhoneClock() {
        val w = card("a", "2024-12-31") // Ends on 31 December 2026.
        assertEquals(at("2026-12-01T10:00"), ReminderPlan.next(listOf(w), emptyList(), at("2026-06-15T12:00"), paris))
        assertEquals(at("2026-12-24T10:00"), ReminderPlan.next(listOf(w), emptyList(), at("2026-12-01T10:00"), paris))
        assertNull(ReminderPlan.next(listOf(w), emptyList(), at("2026-12-24T10:00"), paris))
        assertNull(ReminderPlan.next(listOf(w.copy(archived = true)), emptyList(), at("2026-06-15T12:00"), paris))
        assertNull(ReminderPlan.next(listOf(w.copy(reminders = ReminderChoice.NONE)), emptyList(), at("2026-06-15T12:00"), paris))
        assertEquals(at("2026-12-24T10:00"), ReminderPlan.next(listOf(w.copy(reminders = ReminderChoice.WEEK)), emptyList(), at("2026-06-15T12:00"), paris))
    }

    @Test fun tenOClockAcrossTheClockChange() {
        // 30 days before 24 April 2026 is 25 March (UTC+1); 7 days before is 17 April (UTC+2).
        val w = card("a", "2024-04-24")
        assertEquals(Instant.parse("2026-03-25T09:00:00Z"), ReminderPlan.instant(w, 30, paris))
        assertEquals(Instant.parse("2026-04-17T08:00:00Z"), ReminderPlan.instant(w, 7, paris))
        // The very day of the change.
        assertEquals(Instant.parse("2026-03-29T08:00:00Z"), ReminderPlan.instant(card("b", "2024-04-05"), 7, paris))
        // Midnight does not exist that night in Beirut: 10:00 does.
        assertEquals(Instant.parse("2026-03-29T07:00:00Z"), ReminderPlan.instant(card("b", "2024-04-05"), 7, ZoneId.of("Asia/Beirut")))
    }

    @Test fun dueTheSameDayMissedAndOver() {
        val w = card("a", "2024-12-31")
        fun leads(now: String) = ReminderPlan.due(listOf(w), emptyList(), at(now), paris).flatMap { it.leads }
        assertEquals(emptyList<Int>(), leads("2026-12-01T09:59"))
        assertEquals(listOf(30), leads("2026-12-01T10:00"))
        assertEquals("phone off for days", listOf(30), leads("2026-12-05T18:00"))
        assertEquals("both missed: one announcement", listOf(30, 7), leads("2026-12-26T08:00"))
        assertEquals("last day still counts", listOf(30, 7), leads("2026-12-31T23:59"))
        assertEquals(emptyList<Int>(), leads("2027-01-01T00:00"))
    }

    @Test fun aReminderComesOnceEvenInAnotherZone() {
        val w = card("a", "2024-12-31")
        val mark = ReminderMark("a", w.end, 30, day("2026-12-01"))
        val now = at("2026-12-01T10:05")
        assertTrue(ReminderPlan.due(listOf(w), listOf(mark), now, paris).isEmpty())
        val york = ZoneId.of("America/New_York")
        assertTrue(ReminderPlan.due(listOf(w), listOf(mark), at("2026-12-01T10:30", york), york).isEmpty())
        assertEquals("not planned again after flying west", at("2026-12-24T10:00", york), ReminderPlan.next(listOf(w), listOf(mark), now, york))
    }

    @Test fun aNewEndDateOrAClockThatWasWrongBringsRemindersBack() {
        val w = card("a", "2024-12-31")
        val wrongClock = ReminderMark("a", w.end, 30, day("2026-12-30"))
        assertEquals(at("2026-12-01T10:00"), ReminderPlan.next(listOf(w), listOf(wrongClock), at("2026-06-15T12:00"), paris))
        val mark = ReminderMark("a", w.end, 30, day("2026-12-01"))
        val longer = w.copy(months = 36)
        assertEquals(at("2027-12-01T10:00"), ReminderPlan.next(listOf(longer), listOf(mark), at("2026-12-02T12:00"), paris))
        assertTrue(ReminderPlan.prune(listOf(mark), listOf(longer)).isEmpty())
        assertEquals(listOf(mark), ReminderPlan.prune(listOf(mark, mark), listOf(w)))
    }

    @Test fun aCardWrittenLateDoesNotRingForThePast() {
        val w = card("a", "2024-12-31")
        val now = at("2026-12-10T12:00")
        val past = ReminderPlan.past(w, now, paris)
        assertEquals(listOf(30), past.map { it.lead })
        assertTrue(ReminderPlan.due(listOf(w), past, now, paris).isEmpty())
        assertEquals(day("2026-12-24"), ReminderPlan.nextDay(w, now, paris))
        assertTrue("the same morning, before ten: still to come", ReminderPlan.past(w, at("2026-12-01T09:00"), paris).isEmpty())
    }

    @Test fun marksSurviveTheirTextAndGarbage() {
        val marks = listOf(ReminderMark("a", day("2026-12-31"), 30, day("2026-12-01")), ReminderMark("b", day("2027-02-28"), 7, day("2027-02-21")))
        assertEquals(marks, ReminderPlan.decode(ReminderPlan.encode(marks)))
        assertEquals(marks.take(1), ReminderPlan.decode(ReminderPlan.encode(marks.take(1)) + "\nrubbish\na|b|c|d"))
        assertTrue(ReminderPlan.decode(null).isEmpty())
    }

    // MARK: - CSV

    @Test fun csvComesBackWhole() {
        val w = card("a", "2026-08-31", months = 6, name = "Four \"Pro\"; noir").copy(note = "ligne 1\nligne 2", priceCents = 129_990, store = "Darty")
        val table = Csv.parse(WarrantyCsv.write(listOf(w)) { listOf("photos/001 Four 1.jpg") }, ';')
        assertEquals(2, table.rows.size)
        assertEquals(
            listOf(
                "Four \"Pro\"; noir", "Darty", "2026-08-31", "6", "2027-02-28", "1299,90", "ligne 1\nligne 2",
                "30 j et 7 j avant", "non", "photos/001 Four 1.jpg",
            ),
            table.rows[1],
        )
    }

    @Test fun csvNeverStartsAFormula() {
        listOf("=1+1", "+33 6", "-2", "@SUM(A1)", "\t=1", "  =cmd|' /C calc'!A0", "＝1", "\r=1")
            .forEach { assertTrue(it, WarrantyCsv.guard(it).startsWith("'")) }
        listOf("Lave-linge", "", "n° = 3").forEach { assertEquals(it, WarrantyCsv.guard(it)) }
        val csv = WarrantyCsv.write(listOf(card("a", "2026-01-01", name = "=HYPERLINK(\"http://x\";\"y\")"))) { emptyList() }
        assertEquals("'=HYPERLINK(\"http://x\";\"y\")", Csv.parse(csv, ';').rows[1][0])
    }

    // MARK: - Draft

    @Test fun draftSaysWhatIsMissing() {
        val draft = WarrantyDraft(purchase = today)
        assertTrue(draft.problem!!.contains("nom"))
        assertNull(draft.toWarranty("id"))
        val named = draft.copy(name = " Vélo ")
        assertNull(named.problem)
        assertEquals("Vélo", named.toWarranty("id")!!.name)
        assertEquals(24, named.toWarranty("id")!!.months)
        assertTrue(named.copy(price = "cher").problem!!.contains("prix"))
        listOf("", "0", "601", "x").forEach { assertTrue(it, named.copy(preset = null, otherMonths = it).problem!!.contains("mois")) }
        assertEquals(18, named.copy(preset = null, otherMonths = "18").toWarranty("id")!!.months)
    }

    @Test fun draftOfACardGivesTheSameCard() {
        val w = card("0a1b2c3d", "2026-01-31", months = 18).copy(priceCents = 129_990, note = "n", store = "s", reminders = ReminderChoice.WEEK)
        assertEquals(w, WarrantyDraft.of(w).toWarranty("other"))
        assertEquals(w.copy(months = 36), WarrantyDraft.of(w.copy(months = 36)).toWarranty("other"))
    }
}
