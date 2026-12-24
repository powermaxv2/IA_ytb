package com.powermaxv2.ytdownloader.core.rewind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SocialPlanTest {
    private val day = LocalDate.of(2026, 3, 2).toEpochDay() * 86_400

    private fun scenes(data: SocialData, mode: NameMode = NameMode.REAL, period: RewindPeriod = SocialPlan.periods(data).first()) = SocialPlan.scenes(data, period, mode)

    private inline fun <reified T : SceneData> List<RewindScene>.find(): T? = map { it.data }.filterIsInstance<T>().firstOrNull()

    @Test fun `every example tells a full story`() {
        for (app in RewindApp.entries - RewindApp.WHATSAPP) {
            val story = scenes(SocialSample.of(app))
            assertTrue("$app ${story.map { it.kind }}", story.size in 7..10)
            assertEquals(SceneKind.BIG, story.first().kind)
            assertEquals(SceneKind.RECAP, story.last().kind)
            assertEquals(SceneKind.PROFILE, story[story.size - 2].kind)
            assertTrue("$app", story.any { it.kind == SceneKind.QUIZ } && story.any { it.kind == SceneKind.HOUR })
            assertEquals("$app", story.map { it.kind }.distinct(), story.map { it.kind })
            assertTrue((story.last().data as SceneData.Recap).rows.size in 4..5)
            // Whatever says "environ" shows how it was counted.
            for (s in story) if (s.data.texts.any { "nviron" in it }) assertTrue("$app ${s.kind}", s.data.calc != null)
        }
    }

    @Test fun `the thumb and the time spent`() {
        // 5 000 videos, 10 s apart: 350 m of thumb, 13.9 h.
        val data = SocialData(RewindApp.TIKTOK, List(5_000) { SocialEvent(day + it * 10L, EventKind.VIEW) })
        val thumb = scenes(data).find<SceneData.Thumb>()!!
        assertEquals("350 m", thumb.shown)
        assertEquals(1, thumb.towers)
        assertEquals(13.89, scenes(data).find<SceneData.Equal>()!!.value, 0.01)
        // A night between two videos counts for three minutes, not for a night.
        val apart = SocialData(RewindApp.TIKTOK, List(100) { SocialEvent(day + it * 40_000L, EventKind.VIEW) })
        assertEquals(99 * 180 / 3_600.0, scenes(apart).find<SceneData.Equal>()!!.value, 0.001)
        assertTrue("girafes" in scenes(SocialData(RewindApp.TIKTOK, List(300) { SocialEvent(day + it, EventKind.VIEW) })).find<SceneData.Thumb>()!!.line.replace("girafe,", "girafes"))
    }

    @Test fun `too little makes no story`() {
        assertEquals(emptyList<RewindScene>(), scenes(SocialData(RewindApp.TIKTOK, List(9) { SocialEvent(day + it, EventKind.VIEW) })))
        assertEquals(emptyList<RewindScene>(), scenes(SocialData(RewindApp.SPOTIFY, listOf(SocialEvent(day, EventKind.PLAY, size = 10)))))
        val bare = scenes(SocialData(RewindApp.DISCORD, List(10) { SocialEvent(day + it, EventKind.MESSAGE_SENT) }))
        assertEquals(listOf(SceneKind.BIG, SceneKind.HOUR, SceneKind.PROFILE, SceneKind.RECAP), bare.map { it.kind })
    }

    @Test fun `a comparison needs the whole year before`() {
        fun year(y: Int, from: Int, n: Int) = (0 until n).map { SocialEvent(LocalDate.of(y, from, 1).plusDays(it % 28L).toEpochDay() * 86_400 + it, EventKind.VIEW) }
        val full = SocialData(RewindApp.TIKTOK, year(2025, 1, 100) + year(2026, 1, 150) + year(2026, 12, 10))
        val versus = scenes(full, period = RewindPeriod.Year(2026)).find<SceneData.Versus>()!!
        assertEquals(listOf("+60 %", 100, 160), listOf(versus.change, versus.before, versus.after))
        val late = SocialData(RewindApp.TIKTOK, year(2025, 9, 100) + year(2026, 1, 150))
        assertNull(scenes(late, period = RewindPeriod.Year(2026)).find<SceneData.Versus>())
        // In March, this year is compared with last year's January to March.
        val march = SocialData(RewindApp.TIKTOK, year(2025, 1, 100) + year(2025, 10, 900) + year(2026, 1, 100) + year(2026, 3, 20))
        assertEquals(100, scenes(march, period = RewindPeriod.Year(2026)).find<SceneData.Versus>()!!.before)
    }

    @Test fun `hidden names never come out`() {
        for (app in listOf(RewindApp.TIKTOK, RewindApp.INSTAGRAM, RewindApp.SNAPCHAT, RewindApp.DISCORD)) {
            for (mode in listOf(NameMode.NUMBERS, NameMode.INITIALS)) {
                val told = scenes(SocialSample.of(app), mode).joinToString { it.description }
                for (secret in listOf("Léa", "Tom", "Inès", "mamie", "skate", "Nocturnes", "chat qui parle")) assertFalse("$app $secret in $told", secret in told)
            }
        }
        assertTrue("Léa" in scenes(SocialSample.of(RewindApp.SNAPCHAT)).joinToString { it.description })
    }

    @Test fun streaks() {
        assertNull(Streaks.longest(emptyList()))
        assertEquals(10L..12L, Streaks.longest(listOf(1, 2, 5, 10, 11, 12)))
        val from = LocalDate.of(2025, 12, 30).toEpochDay()
        val streak = Streaks.scene((0L..4L).map { from + it } + (from - 90), "t", "l")!!
        assertEquals(5, streak.days)
        assertEquals(12, streak.months.size)
        assertEquals(5, streak.months.sumOf { m -> m.days.count { it == StreakMonth.Mark.STREAK } })
        assertEquals(1, streak.months.sumOf { m -> m.days.count { it == StreakMonth.Mark.ACTIVE } })
        assertNull(Streaks.scene(listOf(1, 2, 9), "t", "l"))
    }

    @Test fun figures() {
        assertEquals(listOf("3,4", "3", "10", "254", "0,3"), listOf(3.42, 3.0, 9.99, 254.4, 0.3).map(::decimal))
    }
}
