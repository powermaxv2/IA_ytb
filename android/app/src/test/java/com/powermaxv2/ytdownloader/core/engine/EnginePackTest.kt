package com.powermaxv2.ytdownloader.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipFile

/** The table of the engines against the very libraries the app is built with (paths given by build.gradle.kts). */
class EnginePackTest {
    private fun library(pack: EnginePack): File =
        System.getProperty("gulp.engines").orEmpty().split(File.pathSeparator).map(::File).single { it.name == "${pack.artifact}-${EnginePack.VERSION}.aar" }

    @Test
    fun tableMatchesTheLibraries() {
        EnginePack.entries.forEach { pack ->
            ZipFile(library(pack)).use { zip ->
                RandomAccessFile(library(pack), "r").use { raw ->
                    assertEquals(4, pack.slices.size)
                    pack.slices.forEach { (abi, slice) ->
                        val entry = zip.getEntry("jni/$abi/${pack.file}")
                        assertEquals("$pack $abi", entry.size, slice.size)
                        assertEquals("$pack $abi", entry.compressedSize, slice.packed)
                        val bytes = ByteArray(slice.packed.toInt())
                        raw.seek(slice.offset)
                        raw.readFully(bytes)
                        assertEquals("$pack $abi", slice.sha256, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
                        // Inflated, it is the file of the library.
                        val crc = CRC32()
                        val inflater = Inflater(true).apply { setInput(bytes) }
                        val out = ByteArray(1 shl 16)
                        while (!inflater.finished()) crc.update(out, 0, inflater.inflate(out))
                        assertEquals("$pack $abi", entry.crc, crc.value)
                    }
                }
            }
        }
    }

    @Test
    fun processorOfTheInstallation() {
        assertEquals("arm64-v8a", EnginePack.abiOf("/data/app/~~x==/com.powermaxv2.ytdownloader-y==/lib/arm64"))
        assertEquals("armeabi-v7a", EnginePack.abiOf("/data/app/x/lib/arm"))
        assertEquals("x86_64", EnginePack.abiOf("/data/app/x/lib/x86_64"))
        assertNull(EnginePack.abiOf(""))
        assertTrue(EnginePack.PYTHON.urls.all { it.startsWith("https://") && it.endsWith("/library/0.18.1/library-0.18.1.aar") })
    }
}
