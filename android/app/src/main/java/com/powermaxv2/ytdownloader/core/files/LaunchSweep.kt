package com.powermaxv2.ytdownloader.core.files

import java.io.File
import java.util.UUID

/**
 * Leftovers of the previous run of the app. [detach] moves them out of the way with a rename (instant, whatever their
 * size), so that the launch never waits for gigabytes of old copies to be deleted; [delete] then does it in the
 * background. Pure JVM file logic: unit tested in LaunchSweepTest.
 */
object LaunchSweep {
    private const val TRASH = "trash-"

    /** Empties [names] inside [cacheDir] at once; returns what is left to [delete], older trash included. */
    fun detach(cacheDir: File, names: List<String>): List<File> {
        for (name in names) {
            val dir = File(cacheDir, name)
            if (!dir.exists()) continue
            if (!dir.renameTo(File(cacheDir, TRASH + UUID.randomUUID()))) dir.deleteRecursively()
        }
        return cacheDir.listFiles { file -> file.name.startsWith(TRASH) }.orEmpty().toList()
    }

    fun delete(trash: List<File>) = trash.forEach { it.deleteRecursively() }
}
