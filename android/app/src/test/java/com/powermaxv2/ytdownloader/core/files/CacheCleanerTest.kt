package com.powermaxv2.ytdownloader.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CacheCleanerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun File.fill(path: String, bytes: Int) = File(this, path).apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(bytes))
    }

    @Test fun measuresAndClearsNestedCacheWhileKeepingRoot() {
        val cache = temp.newFolder("cache")
        cache.fill("old/sub/a.tmp", 1200)
        cache.fill("b.tmp", 800)

        assertEquals(2000L, CacheCleaner.measureBytes(cache))
        assertEquals(2000L, CacheCleaner.clear(cache))
        assertEquals(0L, CacheCleaner.measureBytes(cache))
        assertTrue(cache.exists())
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }

    /** Clearing the cache during a download, a conversion, an update or a model install must not break them. */
    @Test fun neverTouchesTheWorkInProgress() {
        val cache = temp.newFolder("cache-busy")
        val busy = listOf(
            cache.fill("jobs/job-1/part.mp4", 5000),
            cache.fill("analyze/info.json", 100),
            cache.fill("gulp-work/123/source.mov", 1500),
            cache.fill("update/YT-Downloader-9.0.0.apk", 900),
            cache.fill("vosk-model.zip", 700),
        )
        val scratch = cache.fill("old.tmp", 300)

        assertEquals(300L, CacheCleaner.measureBytes(cache))
        assertEquals(300L, CacheCleaner.clear(cache))
        assertFalse(scratch.exists())
        busy.forEach { assertTrue(it.path, it.exists()) }
    }

    @Test fun leavesTheThumbnailsToCoilButCountsThem() {
        val cache = temp.newFolder("cache-images")
        val thumb = cache.fill("image_cache/abc.1", 400)
        cache.fill("image_cache/journal", 50)

        assertEquals(400L, CacheCleaner.measureBytes(cache))
        assertEquals(0L, CacheCleaner.clear(cache))
        assertTrue(thumb.exists())
    }

    @Test fun emptyOrMissingDirReturnsZero() {
        val missing = File(temp.root, "does-not-exist")
        assertEquals(0L, CacheCleaner.measureBytes(missing))
        assertEquals(0L, CacheCleaner.clear(missing))
    }
}
