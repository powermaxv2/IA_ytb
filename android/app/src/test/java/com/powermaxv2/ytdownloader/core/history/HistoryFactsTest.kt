package com.powermaxv2.ytdownloader.core.history

import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.sqrt

class HistoryFactsTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(paris).toInstant().toEpochMilli()
    private val now = at(2026, 12, 23, 14)
    private val names = mapOf(ToolRegistry.COMPRESSOR to "Compresseur", ToolRegistry.SCANNER to "Scanner")

    private fun entry(id: Long, name: String, mime: String, date: Long, tool: String?) = HistoryEntry(id, "content://media/$id", name, mime, 10, date, tool)

    private val all = listOf(
        entry(5, "Été à Nice.MP4", "video/mp4", at(2026, 12, 23, 0, 5), ToolRegistry.COMPRESSOR),
        entry(4, "Reçu œuvre.pdf", "application/pdf", at(2026, 12, 22, 23, 59), ToolRegistry.SCANNER),
        entry(3, "chat.jpg", "image/jpeg", at(2026, 12, 21, 8), ToolRegistry.COMPRESSOR),
        entry(2, "voix.m4a", "audio/mp4", at(2025, 12, 23, 8), null),
    )

    private fun find(query: HistoryQuery) = HistoryFacts.view(all, query, paris, now) { names[it] ?: "Gulp" }.days.flatMap { it.entries }.map { it.id }

    @Test fun searchIgnoresAccentsCaseAndOrder() {
        assertEquals(listOf(5L), find(HistoryQuery("ete nice")))
        assertEquals(listOf(5L), find(HistoryQuery("  NICE  été ")))
        assertEquals(listOf(4L), find(HistoryQuery("recu oeuvre")))
        // The tool and the kind are searched too.
        assertEquals(listOf(5L, 3L), find(HistoryQuery("compresseur")))
        assertEquals(listOf(5L), find(HistoryQuery("videos")))
        assertEquals(emptyList<Long>(), find(HistoryQuery("nice pdf")))
    }

    @Test fun filtersAddUp() {
        assertEquals(listOf(3L), find(HistoryQuery(kind = HistoryKind.PHOTO)))
        assertEquals(listOf(5L, 3L), find(HistoryQuery(tool = ToolRegistry.COMPRESSOR)))
        assertEquals(listOf(5L), find(HistoryQuery("e", HistoryKind.VIDEO, ToolRegistry.COMPRESSOR)))
        assertEquals(emptyList<Long>(), find(HistoryQuery(kind = HistoryKind.PDF, tool = ToolRegistry.COMPRESSOR)))
    }

    @Test fun daysFollowThePhonesMidnight() {
        val view = HistoryFacts.view(all.shuffled(), HistoryQuery(), paris, now) { "" }
        assertEquals(listOf("Aujourd'hui", "Hier", "Lundi 21 décembre", "Mardi 23 décembre 2025"), view.days.map { it.label })
        // 00:05 in Paris is still the day before in New York.
        val newYork = HistoryFacts.days(all, ZoneId.of("America/New_York"), now)
        assertEquals(listOf("Hier", "Lundi 21 décembre", "Mardi 23 décembre 2025"), newYork.map { it.label })
        assertEquals("Hier", HistoryFacts.dayLabel(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 1, 1)))
    }

    @Test fun offersOnlyTheFiltersThatExist() {
        val view = HistoryFacts.view(all, HistoryQuery("rien du tout"), paris, now) { "" }
        assertEquals(4, view.total)
        assertEquals(0, view.shown)
        assertEquals(listOf(HistoryKind.PHOTO, HistoryKind.VIDEO, HistoryKind.SOUND, HistoryKind.PDF), view.kinds)
        assertEquals(listOf(ToolRegistry.COMPRESSOR, ToolRegistry.SCANNER), view.tools)
    }

    @Test fun mediaIds() {
        assertEquals(42L, HistoryRules.mediaId("content://media/external_primary/images/media/42"))
        assertEquals(42L, HistoryRules.mediaId("content://com.android.providers.media.documents/document/image%3A42"))
        assertEquals(42L, HistoryRules.mediaId("content://com.android.providers.downloads.documents/document/msf%3A42"))
        assertNull(HistoryRules.mediaId("content://com.android.providers.downloads.documents/document/42"))
        assertNull(HistoryRules.mediaId("content://com.example/42"))
        assertNull(HistoryRules.mediaId("file:///sdcard/42"))
    }

    // MARK: - Savings

    @Test fun totalsNeverGoDown() {
        var state = SavingsState()
        for (won in listOf(-1L, 0L, Long.MIN_VALUE, 500L, -700L, 20L)) state = SavingsFacts.add(state, won, freed = won == 20L)
        assertEquals(SavingsState(520, 20), state)
        assertEquals(Long.MAX_VALUE, SavingsFacts.add(state, Long.MAX_VALUE, freed = false).swallowed)
    }

    @Test fun milestones() {
        val mo = 1_000_000L
        assertEquals(listOf("100 Mo", "500 Mo", "1 Go", "5 Go", "10 Go", "50 Go"), (1..6).map(SavingsFacts::milestoneLabel))
        assertEquals(0, SavingsFacts.level(100 * mo - 1))
        assertEquals(1, SavingsFacts.level(100 * mo))
        assertEquals(6, SavingsFacts.level(80_000 * mo))
        assertEquals(0.5f, SavingsFacts.progress(300 * mo), 0.001f)
        assertEquals(1f, SavingsFacts.progress(50_000 * mo), 0f)
        assertEquals("Encore 200,0 Mo avant 500 Mo", SavingsFacts.nextLabel(300 * mo))
        // Several at once: only the biggest is celebrated; once seen, not again.
        val big = SavingsFacts.add(SavingsState(), 1_200 * mo, freed = false)
        assertEquals(3, big.celebrate)
        assertEquals(0, SavingsFacts.add(big.copy(celebrate = 0), 10 * mo, freed = false).celebrate)
        assertEquals(3, SavingsFacts.add(big, 10 * mo, freed = false).celebrate)
    }

    // MARK: - Physics

    private fun files(n: Int) = List(n) { (it + 1L) to HistoryKind.entries[it % 5] }

    private fun BellyPhysics.run(seconds: Float) = repeat((seconds * 60).toInt()) { advance(1f / 60f) }

    @Test fun everythingEndsUpStillInsideTheBelly() {
        for (n in listOf(1, 2, 7, 14, 40)) for (aspect in listOf(1.2f, 1.6f, 2.1f)) {
            val physics = BellyPhysics(aspect).apply { sync(files(n)) }
            assertFalse(physics.asleep)
            physics.run(BellyPhysics.MAX_AWAKE + 1f)
            assertTrue("$n files", physics.asleep)
            assertEquals(minOf(n, BellyPhysics.MAX_FILES), physics.floaters.count { it.inside })
            for (f in physics.floaters) {
                val x = f.x / (aspect - physics.radius)
                val y = f.y / (1f - physics.radius)
                assertTrue(sqrt(x * x + y * y) <= 1.001f)
                assertTrue("floats in the liquid", f.y > BellyPhysics.SURFACE - physics.radius)
            }
        }
    }

    @Test fun calmsDownByItselfBeforeTheLimit() {
        // Any set of files, not one lucky drop.
        for (n in 1..14) for (from in 0L until 200L step 20) {
            val some = BellyPhysics(1.5f).apply { sync(files(n).map { (id, kind) -> id + from to kind }) }
            some.run(BellyPhysics.MAX_AWAKE - 3f)
            assertTrue("$n files from $from", some.asleep)
        }
        val physics = BellyPhysics(1.5f).apply { sync(files(8)); settle() }
        // Asleep: nothing moves any more.
        val at = physics.floaters.map { it.x to it.y }
        physics.run(1f)
        assertEquals(at, physics.floaters.map { it.x to it.y })
        // A finger wakes it up, and the files move.
        physics.poke(0f, 0f)
        assertFalse(physics.asleep)
        physics.run(0.2f)
        assertTrue(physics.floaters.indices.any { abs(physics.floaters[it].x - at[it].first) > 0.01f })
    }

    @Test fun emptyBellyDoesNotMove() {
        val physics = BellyPhysics().apply { sync(emptyList()) }
        assertTrue(physics.asleep)
        physics.poke(0f, 0f)
        physics.run(BellyPhysics.MAX_AWAKE)
        assertTrue(physics.asleep)
    }

    @Test fun newFilesAreSwallowedAndTheOthersStay() {
        val physics = BellyPhysics().apply { sync(files(3)); settle() }
        val old = physics.floaters.first { it.id == 2L }
        physics.sync(listOf(9L to HistoryKind.PDF) + files(3).drop(1))
        assertTrue(old === physics.floaters.first { it.id == 2L })
        assertEquals(listOf(9L, 2L, 3L), physics.floaters.map { it.id })
        assertFalse(physics.floaters.first().inside)
        physics.settle()
        assertTrue(physics.floaters.first().inside)
    }
}
