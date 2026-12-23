package com.powermaxv2.ytdownloader.core.dossier

import com.powermaxv2.ytdownloader.core.blur.BlurZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DossierPlanTest {
    private fun photo(file: String = "a.img") = DossierPage(0, file, false, width = 300f, height = 400f)

    private fun pdf(file: String, index: Int, of: Int) = DossierPage(0, file, true, index, of, 595f, 842f)

    private fun names(d: DossierDraft) = d.pieces.map { it.name }

    @Test fun everyModelHasPiecesAndMarksTheIdentityPaper() {
        for (kind in DossierKind.entries) {
            val draft = DossierPlan.create(kind)
            assertTrue(kind.name, draft.pieces.isNotEmpty())
            assertEquals(draft.pieces.size, draft.pieces.map { it.id }.toSet().size)
            assertEquals(listOf(DossierPlan.IDENTITY), draft.pieces.filter { it.watermark }.map { it.name })
        }
        assertEquals("Copie pour location – 23/12/2026", DossierPlan.stampLabel(DossierPlan.create(DossierKind.HOUSING), "23/12/2026"))
    }

    @Test fun identityIsRecognisedWithOrWithoutAccents() {
        assertTrue(DossierPlan.isIdentity("PIECE D'IDENTITE"))
        assertTrue(DossierPlan.isIdentity("Titre de séjour"))
        assertFalse(DossierPlan.isIdentity("Photo d'identité"))
        assertFalse(DossierPlan.isIdentity("RIB"))
    }

    @Test fun piecesAreAddedRenamedMovedRemoved() {
        var d = DossierPlan.create(DossierKind.OTHER)
        d = DossierPlan.addPiece(d, "  Contrat\n signé ")
        assertEquals("Contrat signé", d.pieces.last().name)
        assertSame(d, DossierPlan.addPiece(d, "   "))
        val id = d.pieces.last().id
        assertEquals(listOf("Contrat signé") + DossierKind.OTHER.pieces, names(DossierPlan.movePiece(d, id, -9)))
        assertEquals(names(d), names(DossierPlan.movePiece(d, id, 1)))
        assertEquals(names(d), names(DossierPlan.movePiece(d, 999, -1)))
        assertEquals("Contrat signé", DossierPlan.renamePiece(d, id, " ").pieces.last().name)
        assertEquals("Bail", DossierPlan.renamePiece(d, id, "Bail").pieces.last().name)
        assertEquals(DossierKind.OTHER.pieces, names(DossierPlan.removePiece(d, id)))
        repeat(40) { d = DossierPlan.addPiece(d, "x$it") }
        assertEquals(DossierPlan.MAX_PIECES, d.pieces.size)
    }

    @Test fun anotherModelNeverLosesPages() {
        var d = DossierPlan.create(DossierKind.HOUSING)
        val identity = d.pieces.first { it.name == DossierPlan.IDENTITY }.id
        val pay = d.pieces.first { it.name == "Bulletins de salaire" }.id
        d = DossierPlan.addPages(d, identity, listOf(photo("id.img")))
        d = DossierPlan.addPages(d, pay, listOf(photo("p1.img"), photo("p2.img")))
        val job = DossierPlan.withKind(d, DossierKind.JOB)
        assertEquals(DossierKind.JOB.pieces + "Bulletins de salaire", names(job))
        assertEquals(setOf("id.img", "p1.img", "p2.img"), job.pages.map { it.file }.toSet())
        assertEquals("Copie pour candidature", job.stampText)
        val ids = job.pieces.map { it.id } + job.pages.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("Pour Mme X", DossierPlan.withKind(d.copy(stampText = "Pour Mme X"), DossierKind.JOB).stampText)
    }

    @Test fun pagesMoveInsideTheirPieceAndStopAtTheLimit() {
        var d = DossierPlan.create(DossierKind.OTHER)
        val piece = d.pieces.first().id
        d = DossierPlan.addPages(d, piece, listOf(photo("a.img"), photo("b.img"), photo("c.img")))
        val b = d.pages[1].id
        assertEquals(listOf("b.img", "a.img", "c.img"), DossierPlan.movePage(d, b, -1).pages.map { it.file })
        assertEquals(listOf("a.img", "c.img", "b.img"), DossierPlan.movePage(d, b, 5).pages.map { it.file })
        assertEquals(listOf("a.img", "c.img"), DossierPlan.removePage(d, b).pages.map { it.file })
        assertEquals(DossierPlan.MAX_PAGES, DossierPlan.addPages(d, piece, List(150) { photo() }).pages.size)
    }

    @Test fun fourTurnsBringHiddenZonesBack() {
        val zone = BlurZone(1, 0.1f, 0.2f, 0.3f, 0.1f)
        val page = photo().copy(zones = listOf(zone))
        val once = DossierPlan.rotate(page)
        assertEquals(90, once.rotation)
        // Top-left goes to the top-right after a clockwise quarter.
        with(once.zones.single()) {
            assertEquals(0.7f, x, 1e-5f)
            assertEquals(0.1f, y, 1e-5f)
            assertEquals(0.1f, w, 1e-5f)
            assertEquals(0.3f, h, 1e-5f)
        }
        val back = (1..3).fold(once) { p, _ -> DossierPlan.rotate(p) }
        assertEquals(0, back.rotation)
        assertEquals(zone.x, back.zones.single().x, 1e-5f)
        assertEquals(zone.y, back.zones.single().y, 1e-5f)
    }

    @Test fun onlyWholeUntouchedPdfAreCopied() {
        var d = DossierPlan.create(DossierKind.OTHER)
        val (identity, home) = d.pieces.map { it.id }
        d = DossierPlan.addPages(d, identity, listOf(pdf("id.pdf", 0, 1)))
        d = DossierPlan.addPages(d, home, listOf(pdf("bill.pdf", 0, 2), pdf("bill.pdf", 1, 2), photo()))
        // Stamped piece: flat. Untouched PDF: copied. Photo: always redrawn.
        assertEquals(listOf(true, false, false, true), DossierPlan.plan(d).map { it.flat })
        // One hidden zone: the neighbour of the same file is redrawn too.
        val masked = DossierPlan.editPage(d, d.pages[1].id) { it.copy(zones = listOf(BlurZone(1, 0f, 0f, 0.2f, 0.2f))) }
        assertEquals(listOf(true, true, true, true), DossierPlan.plan(masked).map { it.flat })
        // A page left out must not ride along with the ones copied.
        assertEquals(listOf(true, true, true), DossierPlan.plan(DossierPlan.removePage(d, d.pages[1].id)).map { it.flat })
    }

    @Test fun weightIsTriedFromSharpToReadable() {
        assertEquals(listOf(MakePlan(DossierPlan.best, true)), DossierPlan.attempts(WeightLimit.NONE, true))
        val photos = DossierPlan.attempts(WeightLimit.MB2, hasCopies = false)
        assertEquals(DossierPlan.best, photos.first().picture)
        assertTrue(photos.zipWithNext().all { (a, b) -> b.picture.dpi < a.picture.dpi && b.picture.quality < a.picture.quality })
        assertTrue(photos.all { it.copyPdf && it.picture.dpi >= DossierPlan.MIN_DPI })
        val mixed = DossierPlan.attempts(WeightLimit.MB2, hasCopies = true)
        assertEquals(photos, mixed.take(photos.size))
        assertTrue(mixed.size > photos.size && mixed.drop(photos.size).none { it.copyPdf })
    }

    @Test fun theLimitIsJudgedOnRealBytes() {
        assertTrue(WeightVerdict(WeightLimit.NONE, Long.MAX_VALUE).reached)
        assertTrue(WeightVerdict(WeightLimit.MB5, 5_000_000).reached)
        assertFalse(WeightVerdict(WeightLimit.MB5, 5_000_001).reached)
    }

    @Test fun coverGivesTheRealPageNumbers() {
        var d = DossierPlan.create(DossierKind.HOUSING)
        d = DossierPlan.addPages(d, d.pieces[0].id, listOf(photo(), photo()))
        d = DossierPlan.addPages(d, d.pieces[2].id, listOf(photo()))
        assertEquals(listOf(2, 4), DossierPlan.coverLines(d).map { it.page })
        assertEquals(listOf(1, 3), DossierPlan.coverLines(d.copy(cover = false)).map { it.page })
        assertEquals(4, DossierPlan.pageCount(d))
        assertEquals("2 pièces sur 5", DossierPlan.progressText(d))
    }

    @Test fun fileNamesAreClean() {
        val d = DossierPlan.create(DossierKind.HOUSING)
        assertEquals("Dossier de location 23-12-2026.pdf", DossierPlan.fileName(d, "23/12/2026"))
        assertEquals("Dossier Marie_Paul.pdf", DossierPlan.fileName(d.copy(name = " Dossier  Marie/Paul.PDF "), "23/12/2026"))
        assertEquals("Dossier v1.2.pdf", DossierPlan.fileName(d.copy(name = "Dossier v1.2"), "23/12/2026"))
        assertEquals("Dossier de location 23-12-2026.pdf", DossierPlan.fileName(d.copy(name = " .pdf"), "23/12/2026"))
        val long = DossierPlan.fileName(d.copy(name = "x".repeat(300)), "23/12/2026")
        assertTrue(long.length <= 120 && long.endsWith(".pdf"))
        assertEquals("Marie", DossierPlan.coverTitle(d.copy(name = "Marie.pdf")))
    }
}
