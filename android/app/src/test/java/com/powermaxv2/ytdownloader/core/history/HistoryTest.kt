package com.powermaxv2.ytdownloader.core.history

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** The journal on disk, what never enters it, and the file that carries it (org.json: needs Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "history/ventre.jsonl")

    private fun entry(n: Int, tool: String? = ToolRegistry.COMPRESSOR) =
        HistoryEntry(0, "content://media/external/images/media/$n", "photo $n.jpg", "image/jpeg", 100L + n, 1_000L + n, tool)

    @After fun unplug() {
        MediaExporter.onExported = null
    }

    @Test fun keepsAcrossLaunchesNewestFirst() {
        val journal = HistoryJournal(file)
        (1..3).forEach { journal.add(entry(it)) }
        val back = HistoryJournal(file).all()
        assertEquals(listOf("photo 3.jpg", "photo 2.jpg", "photo 1.jpg"), back.map { it.name })
        assertEquals(journal.all(), back)
    }

    @Test fun capKeepsTheNewestOnScreenAndOnDisk() {
        val journal = HistoryJournal(file, cap = 20)
        (1..100).forEach { journal.add(entry(it)) }
        assertEquals((100 downTo 81).map { "photo $it.jpg" }, journal.all().map { it.name })
        assertTrue(file.readLines().size <= 22)
        assertEquals(journal.all(), HistoryJournal(file, cap = 20).all())
    }

    @Test fun manyThreadsLoseNothing() {
        val journal = HistoryJournal(file)
        val go = CountDownLatch(1)
        val threads = (0 until 8).map { t -> thread { go.await(); repeat(50) { journal.add(entry(t * 100 + it)) } } }
        go.countDown()
        threads.forEach { it.join() }
        assertEquals(400, journal.all().size)
        val back = HistoryJournal(file).all()
        assertEquals(400, back.map { it.id }.toSet().size)
        assertEquals(400, back.map { it.name }.toSet().size)
    }

    @Test fun damagedLinesAreSkippedAndTheNextOneIsWhole() {
        HistoryJournal(file).apply { add(entry(1)); add(entry(2)) }
        // A broken line in the middle, a blank one, a line of another shape, and a last line cut by a crash.
        val lines = file.readLines()
        file.writeText(lines[0] + "\n{\"id\":12,\"uri\n\n[1,2]\n" + lines[1] + "\n" + lines[0].take(30))
        val journal = HistoryJournal(file)
        assertEquals(listOf("photo 2.jpg", "photo 1.jpg"), journal.all().map { it.name })
        journal.add(entry(3))
        assertEquals(listOf("photo 3.jpg", "photo 2.jpg", "photo 1.jpg"), HistoryJournal(file).all().map { it.name })
    }

    @Test fun strangeNamesSurvive() {
        val name = "l'été \"fou\"\n\\ 🐟.pdf"
        HistoryJournal(file).add(entry(1).copy(name = name))
        assertEquals(name, HistoryJournal(file).all().single().name)
        assertEquals(1, file.readLines().size)
    }

    @Test fun removeThenRestorePutsBackAtTheSamePlace() {
        val journal = HistoryJournal(file)
        (1..4).forEach { journal.add(entry(it)) }
        val before = journal.all()
        val gone = journal.remove { it.name == "photo 2.jpg" }
        assertEquals(3, HistoryJournal(file).all().size)
        journal.restore(gone)
        journal.restore(gone)
        assertEquals(before, journal.all())
        assertEquals(before, HistoryJournal(file).all())
    }

    private fun history(journal: HistoryJournal) =
        History(ApplicationProvider.getApplicationContext(), CoroutineScope(Dispatchers.Unconfined), journal)

    private fun saved(n: Int) = SavedFile(Uri.parse("content://media/external/images/media/$n"), "image/jpeg", "photo $n.jpg", 100L + n, "")

    @Test fun vaultAndPasswordsNeverWritten() {
        val journal = HistoryJournal(file)
        val history = history(journal)
        MediaExporter.onExported = { s, tool -> history.record(s, tool) }
        MediaExporter.report(saved(1), ToolRegistry.VAULT)
        MediaExporter.report(saved(2), ToolRegistry.PASSWORDS)
        assertFalse(file.exists())
        MediaExporter.report(saved(3), ToolRegistry.QR_CODE)
        MediaExporter.report(saved(4), null)
        assertEquals(listOf(null, ToolRegistry.QR_CODE), journal.all().map { it.tool })
        // Even a line written by hand is not read back.
        file.appendText(HistoryJournal.encode(entry(9, ToolRegistry.VAULT)) + "\n")
        assertEquals(2, HistoryJournal(file).all().size)
    }

    @Test fun aFileEnteringTheVaultIsForgottenForGood() {
        val journal = HistoryJournal(file)
        val history = history(journal)
        (1..4).forEach { history.record(saved(it), ToolRegistry.SCANNER) }
        // The same photo, seen through the file picker and the photo picker.
        history.forgetFile("content://com.android.providers.media.documents/document/image%3A1", "autre.jpg", 5)
        history.forgetFile("content://media/picker/0/com.android.providers.media.photopicker/media/2", "2.jpg", 5)
        history.forgetFile("content://com.example.files/zz", "photo 3.jpg", 103)
        assertEquals(listOf("photo 4.jpg"), journal.all().map { it.name })
        assertFalse(file.readText().contains("photo 1"))
        assertTrue(history.forgotten.value.isEmpty())
    }

    @Test fun switchedOffRemembersNothing() {
        val journal = HistoryJournal(file)
        val history = history(journal)
        history.setRemembering(false)
        history.record(saved(1), ToolRegistry.SCANNER)
        assertTrue(journal.all().isEmpty())
        history.setRemembering(true)
        history.record(saved(2), ToolRegistry.SCANNER)
        assertEquals(1, journal.all().size)
    }

    @Test fun aFailingListenerNeverFailsTheSave() {
        MediaExporter.onExported = { _, _ -> error("disque plein") }
        MediaExporter.report(saved(1), null)
    }

    @Test fun savingsAreKeptAcrossLaunches() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val savings = Savings(context)
        savings.add(60_000_000, ToolRegistry.COMPRESSOR)
        savings.add(-5_000_000, ToolRegistry.IMAGE_RESIZER)
        savings.add(50_000_000, ToolRegistry.CLEANER)
        savings.add(1_000, ToolRegistry.PHOTO_DUPLICATES, freed = false)
        assertEquals(SavingsState(110_001_000, 50_000_000, celebrate = 1), Savings(context).state.value)
        savings.celebrated()
        assertEquals(0, Savings(context).state.value.celebrate)
        assertNotNull(savings.state.value)
    }
}
