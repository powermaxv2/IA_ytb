package com.powermaxv2.ytdownloader.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LaunchSweepTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test fun setsLeftoversAsideThenDeletesOnlyThem() {
        val cache = temp.newFolder("cache")
        File(cache, "jobs/1").mkdirs()
        File(cache, "jobs/1/a.mp4").writeText("old")
        File(cache, "image_cache").mkdirs()

        val trash = LaunchSweep.detach(cache, listOf("jobs", "analyze"))
        assertFalse(File(cache, "jobs").exists())
        assertEquals(1, trash.size)

        // A download started before the deletion is over keeps its own new folder.
        val fresh = File(cache, "jobs/2/b.mp4").apply { parentFile?.mkdirs(); writeText("new") }
        LaunchSweep.delete(trash)
        assertTrue(fresh.exists())
        assertEquals(setOf("jobs", "image_cache"), cache.list().orEmpty().toSet())
    }

    @Test fun alsoReturnsTheTrashOfAnInterruptedLaunch() {
        val cache = temp.newFolder("cache-again")
        File(cache, "gulp-work").mkdirs()
        LaunchSweep.detach(cache, listOf("gulp-work"))
        assertEquals(1, LaunchSweep.detach(cache, listOf("gulp-work")).size)
    }
}
