package com.powermaxv2.ytdownloader.core.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yausername.youtubedl_common.SharedPrefsHelper
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Random
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Installing the engines from a pretend server: small archives, laid out like the real ones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class EnginePacksTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Fake(val slice: PackSlice, val archive: ByteArray)

    private fun fake(name: String): Fake {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("usr/lib/$name.so"))
                it.write(ByteArray(400_000).also(Random(name.length.toLong())::nextBytes))
                it.closeEntry()
            }
        }.toByteArray()
        val deflater = Deflater(6, true).apply { setInput(zip); finish() }
        val packed = ByteArray(zip.size + 1_000).let { it.copyOf(deflater.deflate(it)) }
        val sha = MessageDigest.getInstance("SHA-256").digest(packed).joinToString("") { "%02x".format(it) }
        return Fake(PackSlice(777, packed.size.toLong(), zip.size.toLong(), sha), ByteArray(777) + packed + ByteArray(50))
    }

    private val fakes = EnginePack.entries.associateWith { fake(it.folder) }
    private val asked = mutableListOf<Long>()

    /** Serves the archives; [cutAt] ends a download early, as a lost connection does. */
    private fun server(cutAt: (Int) -> Int? = { null }) = PackSource { url, from, to ->
        val pack = EnginePack.entries.first { "/${it.artifact}/" in url }
        val cut = synchronized(asked) { asked += from; cutAt(asked.size) }
        val bytes = fakes.getValue(pack).archive.copyOfRange(from.toInt(), to.toInt() + 1)
        if (cut == null) ByteArrayInputStream(bytes) else object : InputStream() {
            private var at = 0
            override fun read(): Int = if (at == cut) throw IOException("cut") else bytes[at++].toInt() and 0xff
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at == cut) throw IOException("cut")
                val n = minOf(len, cut - at)
                bytes.copyInto(b, off, at, at + n)
                at += n
                return n
            }
        }
    }

    private fun packs(metered: Boolean, source: PackSource = server()) =
        EnginePacks(context, "arm64-v8a", { fakes.getValue(it).slice }, source, { metered })

    private fun file(pack: EnginePack) = File(context.noBackupFilesDir, "youtubedl-android/packages/${pack.folder}/usr/lib/${pack.folder}.so")

    @Test
    fun wifiInstallsByItself() = runBlocking {
        val packs = packs(metered = false)
        withTimeout(20_000) { packs.ensure(EnginePack.MEDIA) }
        EnginePack.entries.forEach {
            assertTrue(packs.installed(it))
            assertEquals(400_000L, file(it).length())
            assertEquals("0", SharedPrefsHelper.get(context, it.prefKey))
        }
        assertNull(packs.state.value)
        assertEquals(listOf(777L, 777L), asked)
        // Nothing but the engines is left behind, and the next tool does not wait.
        assertEquals(listOf("packages"), File(context.noBackupFilesDir, "youtubedl-android").list()!!.toList())
        packs(metered = true, source = { _, _, _ -> error("no download") }).ensure(EnginePack.MEDIA)
    }

    @Test
    fun mobileDataAsksFirst() = runBlocking {
        val packs = packs(metered = true)
        val tool = async(Dispatchers.Default) { runCatching { packs.ensure(listOf(EnginePack.PYTHON)) } }
        val card = withTimeout(20_000) { packs.state.first { it is PackState.Asking } } as PackState.Asking
        assertEquals(fakes.getValue(EnginePack.PYTHON).slice.packed, card.bytes)
        assertTrue(asked.isEmpty())
        packs.accept()
        assertTrue(withTimeout(20_000) { tool.await() }.isSuccess)
        assertTrue(packs.installed(EnginePack.PYTHON))
        assertFalse(packs.installed(EnginePack.FFMPEG))
    }

    @Test
    fun laterFreesEveryToolThatWaits() = runBlocking {
        val packs = packs(metered = true)
        val tools = List(3) { async(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { runCatching { packs.ensure(EnginePack.MEDIA) } } }
        withTimeout(20_000) { packs.state.first { it is PackState.Asking } }
        // Let the two others reach the queue.
        Thread.sleep(200)
        packs.later()
        val results = withTimeout(20_000) { tools.awaitAll() }
        assertTrue(results.all { it.exceptionOrNull() is EngineMissing })
        assertNull(packs.state.value)
        // Asked again, the card comes back.
        val again = async(Dispatchers.Default) { runCatching { packs.ensure(EnginePack.MEDIA) } }
        withTimeout(20_000) { packs.state.first { it is PackState.Asking } }
        again.cancelAndJoin()
        assertNull(packs.state.value)
    }

    @Test
    fun goesOnFromWhereItStopped() = runBlocking {
        // Both mirrors lose the connection, then the first one works.
        val packs = packs(metered = false, source = server { if (it <= 2) 100_000 else null })
        val tool = async(Dispatchers.Default) { runCatching { packs.ensure(listOf(EnginePack.PYTHON)) } }
        withTimeout(20_000) { packs.state.first { it is PackState.Failed } }
        packs.accept()
        assertTrue(withTimeout(20_000) { tool.await() }.isSuccess)
        assertEquals(listOf(777L, 100_777L, 200_777L), asked)
        assertTrue(packs.installed(EnginePack.PYTHON))
    }

    @Test
    fun anotherFileIsRefused() = runBlocking {
        val packs = packs(metered = false, source = { _, from, to -> ByteArrayInputStream(ByteArray((to - from + 1).toInt())) })
        val tool = async(Dispatchers.Default) { runCatching { packs.ensure(listOf(EnginePack.PYTHON)) } }
        val card = withTimeout(20_000) { packs.state.first { it is PackState.Failed } } as PackState.Failed
        assertTrue("refusé" in card.message)
        packs.later()
        assertTrue(withTimeout(20_000) { tool.await() }.exceptionOrNull() is EngineMissing)
        assertFalse(packs.installed(EnginePack.PYTHON))
        assertFalse(file(EnginePack.PYTHON).exists())
    }

    @Test
    fun engineOfAnOlderGulpIsKept() {
        val pack = EnginePack.PYTHON
        file(pack).apply { parentFile!!.mkdirs() }.writeText("old")
        val packs = packs(metered = true)
        assertFalse(packs.installed(pack))
        SharedPrefsHelper.update(context, pack.prefKey, fakes.getValue(pack).slice.size.toString())
        assertTrue(packs.installed(pack))
        assertEquals("old", file(pack).readText())
        assertEquals("0", SharedPrefsHelper.get(context, pack.prefKey))
        assertTrue(packs.installed(pack))
    }
}
