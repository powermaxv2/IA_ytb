package com.powermaxv2.ytdownloader.core.files

import java.io.File

/**
 * Measures and clears the temporary files of `cacheDir` that nothing is using (image thumbnails, old leftovers).
 * Never touches `filesDir`, so the Vault, voice memos, sticker packs, timers and installed models stay intact, nor
 * [IN_USE]. Pure JVM file logic: unit tested in CacheCleanerTest.
 */
object CacheCleaner {
    /**
     * Folders of the work in progress: downloads, link analysis, files open in the tools, app update being checked or
     * installed, voice model being fetched. Emptying them under a running job breaks it; each one is deleted by its
     * owner, and the first three are swept at every launch ([LaunchSweep]).
     */
    private val IN_USE = setOf("jobs", "analyze", WorkDir.ROOT, "update")

    /** Coil's thumbnails: counted, but emptied through Coil, which keeps the folder open. */
    private const val IMAGES = "image_cache"

    private fun clearable(cacheDir: File): List<File> = cacheDir.listFiles().orEmpty()
        .filterNot { it.name in IN_USE || (it.isFile && it.extension == "zip") }

    /** Total size in bytes of the unused files of [cacheDir], the thumbnails included. */
    fun measureBytes(cacheDir: File): Long = clearable(cacheDir).sumOf { sizeOf(it) }

    /**
     * Deletes the unused entries of [cacheDir] (except the thumbnails, see [IMAGES]) without removing [cacheDir] itself. Returns the approximate number of
     * bytes freed.
     */
    fun clear(cacheDir: File): Long {
        val before = measureBytes(cacheDir)
        clearable(cacheDir).filter { it.name != IMAGES }.forEach { it.deleteRecursively() }
        return (before - measureBytes(cacheDir)).coerceAtLeast(0L)
    }

    private fun sizeOf(file: File): Long = file.walkTopDown()
        .filter { it.isFile && !(it.name.startsWith("journal") && it.parentFile?.name == IMAGES) }
        .sumOf { it.length() }
}
