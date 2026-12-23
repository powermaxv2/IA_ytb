package com.powermaxv2.ytdownloader.core.dossier

import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.blur.ZoneShape
import com.powermaxv2.ytdownloader.core.scan.Pt
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** The draft on disk: comes back whole, survives damage, and really goes away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DossierStoreTest {
    private lateinit var parent: File
    private lateinit var root: File
    private lateinit var store: DossierStore

    @Before fun setUp() {
        parent = Files.createTempDirectory("dossier").toFile()
        root = File(parent, "dossier")
        store = DossierStore(root)
    }

    @After fun tearDown() {
        parent.deleteRecursively()
    }

    private fun copy(pdf: Boolean = false): String = store.newFile(pdf).apply { writeText("papier") }.name

    private fun draft(): DossierDraft {
        val base = DossierPlan.create(DossierKind.SCHOOL)
        val photo = DossierPage(
            0, copy(), false, width = 300f, height = 400f,
            quad = Quad(Pt(0.1f, 0.1f), Pt(0.9f, 0.12f), Pt(0.88f, 0.9f), Pt(0.1f, 0.92f)),
            detected = Quad(Pt(0.1f, 0.1f), Pt(0.9f, 0.1f), Pt(0.9f, 0.9f), Pt(0.1f, 0.9f)),
            rotation = 270, filter = ScanFilter.BW,
            zones = listOf(BlurZone(1, 0.25f, 0.5f, 0.5f, 0.125f), BlurZone(2, 0f, 0f, 0.25f, 0.25f, ZoneShape.OVAL)),
            effect = BlurEffect.PIXELS,
        )
        val pdf = DossierPage(0, copy(true), true, 3, 7, 595.5f, 842f)
        val filled = DossierPlan.addPages(DossierPlan.addPages(base, 1, listOf(photo)), 2, listOf(pdf))
        return filled.copy(
            step = DossierStep.PROTECT, stampText = "Pour l'école « Pasteur »", stampDate = false, cover = false,
            limit = WeightLimit.MB5, name = "Léa", updatedAt = 1234L,
        )
    }

    private fun found(): StoredDraft.Found = store.load() as StoredDraft.Found

    @Test fun nothingAtFirst() = assertEquals(StoredDraft.None, store.load())

    @Test fun everythingComesBack() {
        val draft = draft()
        store.save(draft)
        store.save(draft)
        assertEquals(StoredDraft.Found(draft), store.load())
        assertFalse(File(root, "draft.json.tmp").exists())
    }

    @Test fun aLostCopyOnlyLosesItsPage() {
        val draft = draft()
        store.save(draft)
        store.file(draft.pages[0].file).delete()
        val found = found()
        assertEquals(1, found.lostPages)
        assertEquals(draft.pieces.map { it.name }, found.draft.pieces.map { it.name })
        assertEquals(listOf(draft.pages[1]), found.draft.pages)
    }

    @Test fun aCutDraftKeepsTheCopies() {
        val draft = draft()
        store.save(draft)
        val json = File(root, "draft.json")
        json.writeText(json.readText().take(200))
        val damaged = store.load() as StoredDraft.Damaged
        assertEquals(draft.pages.map { it.file }.toSet(), damaged.files.map { it.name }.toSet())
        // No draft at all but copies: same thing.
        json.delete()
        assertTrue(store.load() is StoredDraft.Damaged)
    }

    @Test fun unreadableMasksAreReported() {
        val draft = draft()
        store.save(draft)
        val json = File(root, "draft.json")
        val o = JSONObject(json.readText())
        o.getJSONArray("pieces").getJSONObject(0).getJSONArray("pages").getJSONObject(0).getJSONArray("zones").getJSONObject(0).put("w", "?")
        json.writeText(o.toString())
        assertTrue(found().lostMasks)
        assertEquals(1, found().draft.pages[0].zones.size)
    }

    @Test fun oddValuesFallBackAndPathsStayInside() {
        val name = copy()
        val text = """{"kind":"MARS","step":"?","limit":"?","pieces":[null,{"id":1,"pages":[
            {"id":5,"file":"../../secret.img","pdf":false,"width":1,"height":1},
            {"id":6,"file":"$name","pdf":false,"width":0,"height":1},
            {"id":7,"file":"$name","pdf":false,"width":3,"height":4,"rotation":-90,"quad":[1,2]}]}, {"id":1,"name":"B"}]}"""
        File(root, "draft.json").writeText(text)
        val found = found()
        assertEquals(DossierKind.OTHER, found.draft.kind)
        assertEquals(WeightLimit.NONE, found.draft.limit)
        assertEquals(listOf(name), found.draft.pages.map { it.file })
        assertEquals(270, found.draft.pages.single().rotation)
        assertEquals(Quad.FULL, found.draft.pages.single().quad)
        assertEquals(2, found.draft.pieces.map { it.id }.toSet().size)
        assertNull(store.shot("../draft.json"))
    }

    @Test fun sweepingKeepsWhatIsUsed() {
        val kept = copy()
        val gone = copy()
        val recent = store.newShot().apply { writeText("x") }
        val old = store.newShot().apply { writeText("x") }.also { it.setLastModified(1_000) }
        store.sweep { setOf(kept) }
        assertTrue(store.file(kept).exists())
        assertFalse(store.file(gone).exists())
        assertTrue(recent.exists())
        assertFalse(old.exists())
    }

    @Test fun erasingLeavesNothing() {
        store.save(draft())
        store.newShot().writeText("photo")
        assertTrue(store.wipe())
        assertFalse(root.exists())
        assertEquals(StoredDraft.None, store.load())
    }

    @Test fun erasingCanSpareFilesJustReceived() {
        store.save(draft())
        val inbox = copy()
        assertTrue(store.wipe(setOf(inbox)))
        assertEquals(listOf(inbox), root.walk().filter { it.isFile }.map { it.name }.toList())
    }
}
