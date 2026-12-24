package com.powermaxv2.ytdownloader.core.dossier

import com.powermaxv2.ytdownloader.core.blur.BlurEffect
import com.powermaxv2.ytdownloader.core.blur.BlurZone
import com.powermaxv2.ytdownloader.core.compress.CompressPlan
import com.powermaxv2.ytdownloader.core.compress.PdfPlan
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.Quad
import com.powermaxv2.ytdownloader.core.scan.ScanFilter
import com.powermaxv2.ytdownloader.core.scan.ScanOrder
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStyle
import java.text.Normalizer
import java.util.Locale

// Mon dossier: papers (photos, PDF) sorted by piece, protected, then made into one PDF. This file is the pure part
// (models, order, what must be flattened, weight, names): tested on the JVM.

/** The ready-made lists. [purpose] ends "Copie pour …", [title] is the cover's and the file's. */
enum class DossierKind(val label: String, val purpose: String, val title: String, val pieces: List<String>) {
    HOUSING(
        tr("Location"), tr("location"), tr("Dossier de location"),
        listOf(DossierPlan.IDENTITY, tr("Justificatif de domicile"), tr("Bulletins de salaire"), tr("Avis d'imposition"), tr("Contrat de travail")),
    ),
    SCHOOL(
        tr("École"), tr("inscription"), tr("Dossier d'inscription"),
        listOf(DossierPlan.IDENTITY, tr("Justificatif de domicile"), tr("Relevés de notes"), tr("Assurance scolaire"), tr("Photo d'identité")),
    ),
    JOB(
        tr("Emploi"), tr("candidature"), tr("Dossier de candidature"),
        listOf("CV", tr("Lettre de motivation"), DossierPlan.IDENTITY, tr("Diplômes"), "RIB"),
    ),
    OTHER(tr("Autre"), tr("dossier"), tr("Mon dossier"), listOf(DossierPlan.IDENTITY, tr("Justificatif de domicile"))),
}

/** Largest weight asked for the PDF. Mo as the app shows them: millions of bytes. */
enum class WeightLimit(val label: String, val bytes: Long?) {
    NONE(tr("Sans limite"), null),
    MB10(tr("10 Mo"), 10_000_000L),
    MB5(tr("5 Mo"), 5_000_000L),
    MB2(tr("2 Mo"), 2_000_000L),
}

/**
 * A page of a piece. [file] is a private copy's name; a photo keeps its frame ([quad]) and cleaning ([filter]); a PDF
 * page is number [index] of the [filePages] its file has. [zones] are in 0..1 of the page as shown (cropped, turned).
 */
data class DossierPage(
    val id: Long,
    val file: String,
    val pdf: Boolean,
    val index: Int = 0,
    val filePages: Int = 1,
    /** Unturned shape: points for a PDF page, pixels for a photo (only their ratio counts then). */
    val width: Float,
    val height: Float,
    val quad: Quad = Quad.FULL,
    val detected: Quad? = null,
    val rotation: Int = 0,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val zones: List<BlurZone> = emptyList(),
    val effect: BlurEffect = BlurEffect.BAR,
)

data class DossierPiece(val id: Long, val name: String, val watermark: Boolean = false, val pages: List<DossierPage> = emptyList()) {
    val ready: Boolean get() = pages.isNotEmpty()
}

enum class DossierStep(val label: String) {
    MODEL(tr("Modèle")),
    PIECES(tr("Pièces")),
    PROTECT(tr("Protéger")),
    MAKE(tr("Envoyer")),
}

/** All that is remembered of the file being put together. */
data class DossierDraft(
    val kind: DossierKind,
    val pieces: List<DossierPiece>,
    val step: DossierStep = DossierStep.MODEL,
    val stampText: String = DossierPlan.stampText(kind),
    val stampDate: Boolean = true,
    val cover: Boolean = true,
    val limit: WeightLimit = WeightLimit.NONE,
    /** Typed name; empty = [DossierPlan.defaultName]. */
    val name: String = "",
    val updatedAt: Long = 0L,
) {
    val pages: List<DossierPage> get() = pieces.flatMap { it.pages }
    val ready: Int get() = pieces.count { it.ready }
    val missing: List<DossierPiece> get() = pieces.filterNot { it.ready }
    val progress: Float get() = if (pieces.isEmpty()) 0f else ready.toFloat() / pieces.size

    fun page(id: Long): DossierPage? = pages.firstOrNull { it.id == id }

    fun pieceOf(pageId: Long): DossierPiece? = pieces.firstOrNull { p -> p.pages.any { it.id == pageId } }

    val nextId: Long get() = (pieces.map { it.id } + pages.map { it.id }).maxOrNull()?.plus(1) ?: 1L
}

/** One page of the result, in order. [flat]: redrawn as a picture, nothing of the original page is kept. */
data class PlannedPage(val page: DossierPage, val piece: DossierPiece, val flat: Boolean)

/** A way of making the PDF: resolution of the pictures, and whether plain PDF pages are kept as they are. */
data class MakePlan(val picture: PdfPlan, val copyPdf: Boolean)

/** How the weight ended up against the limit. */
data class WeightVerdict(val limit: WeightLimit, val size: Long) {
    val reached: Boolean get() = limit.bytes == null || size <= limit.bytes
}

object DossierPlan {
    val IDENTITY = tr("Pièce d'identité")
    const val MAX_PIECES = 20
    const val MAX_PAGES = 100
    const val MAX_NAME = 60

    /** Used without a limit: sharp enough to print. */
    val best = PdfPlan(200, 85)

    fun create(kind: DossierKind): DossierDraft =
        DossierDraft(kind, kind.pieces.mapIndexed { i, name -> DossierPiece(i + 1L, name, watermark = isIdentity(name)) })

    /** In the three languages of Gulp, whichever one the file is written in. */
    private val IDENTITY_WORDS = listOf(
        "identite", "passeport", "titre de sejour", "identity", "passport", "residence permit", "identidad", "pasaporte", "permiso de residencia",
    )
    private val IDENTITY_SHORT = setOf("cni", "id", "dni", "nie")

    /** Whether [name] is an identity paper: those get the watermark unless the user says no. */
    fun isIdentity(name: String): Boolean {
        val plain = plain(name)
        return "photo" !in plain && "foto" !in plain && (IDENTITY_WORDS.any { it in plain } || plain.split(' ').any { it in IDENTITY_SHORT })
    }

    private fun plain(text: String): String =
        Normalizer.normalize(text.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun stampText(kind: DossierKind): String = tr("Copie pour {0}", kind.purpose)

    /** The line written over the pages: "Copie pour location – 23/12/2026". */
    fun stampLabel(draft: DossierDraft, date: String): String {
        val text = draft.stampText.ifBlank { stampText(draft.kind) }
        return Watermark.label(WatermarkStyle(text = text, withDate = draft.stampDate), date)
    }

    /**
     * [draft] with the list of [kind]. Pieces that already hold pages are never lost: they take the place of the
     * piece of the same name, or go last. A watermark text the user wrote stays.
     */
    fun withKind(draft: DossierDraft, kind: DossierKind): DossierDraft {
        if (kind == draft.kind) return draft
        var id = draft.nextId
        val kept = draft.pieces.filter { it.ready }.toMutableList()
        val fresh = kind.pieces.map { name ->
            val same = kept.firstOrNull { plain(it.name) == plain(name) }
            if (same != null) same.also { kept.remove(it) } else DossierPiece(id++, name, watermark = isIdentity(name))
        }
        val text = if (draft.stampText == stampText(draft.kind)) stampText(kind) else draft.stampText
        return draft.copy(kind = kind, pieces = fresh + kept, stampText = text)
    }

    fun addPiece(draft: DossierDraft, name: String): DossierDraft {
        val clean = pieceName(name)
        if (clean.isEmpty() || draft.pieces.size >= MAX_PIECES) return draft
        return draft.copy(pieces = draft.pieces + DossierPiece(draft.nextId, clean, watermark = isIdentity(clean)))
    }

    /** A blank name changes nothing. */
    fun renamePiece(draft: DossierDraft, id: Long, name: String): DossierDraft {
        val clean = pieceName(name)
        return if (clean.isEmpty()) draft else editPiece(draft, id) { it.copy(name = clean) }
    }

    fun removePiece(draft: DossierDraft, id: Long): DossierDraft = draft.copy(pieces = draft.pieces.filterNot { it.id == id })

    fun movePiece(draft: DossierDraft, id: Long, delta: Int): DossierDraft =
        draft.copy(pieces = ScanOrder.move(draft.pieces, draft.pieces.indexOfFirst { it.id == id }, delta))

    fun editPiece(draft: DossierDraft, id: Long, change: (DossierPiece) -> DossierPiece): DossierDraft =
        draft.copy(pieces = draft.pieces.map { if (it.id == id) change(it) else it })

    fun editPage(draft: DossierDraft, id: Long, change: (DossierPage) -> DossierPage): DossierDraft =
        draft.copy(pieces = draft.pieces.map { p -> p.copy(pages = p.pages.map { if (it.id == id) change(it) else it }) })

    fun removePage(draft: DossierDraft, id: Long): DossierDraft =
        draft.copy(pieces = draft.pieces.map { p -> p.copy(pages = p.pages.filterNot { it.id == id }) })

    /** The page [id] moved by [delta] places inside its piece. */
    fun movePage(draft: DossierDraft, id: Long, delta: Int): DossierDraft {
        val piece = draft.pieceOf(id) ?: return draft
        return editPiece(draft, piece.id) { p -> p.copy(pages = ScanOrder.move(p.pages, p.pages.indexOfFirst { it.id == id }, delta)) }
    }

    /** [pages] put at the end of piece [pieceId] with fresh ids; what goes over [MAX_PAGES] is left out. */
    fun addPages(draft: DossierDraft, pieceId: Long, pages: List<DossierPage>): DossierDraft {
        val room = (MAX_PAGES - draft.pages.size).coerceAtLeast(0)
        var id = draft.nextId
        return editPiece(draft, pieceId) { p -> p.copy(pages = p.pages + pages.take(room).map { it.copy(id = id++) }) }
    }

    /** [page] turned a quarter clockwise, its hidden zones with it. */
    fun rotate(page: DossierPage): DossierPage = page.copy(
        rotation = (page.rotation + 90) % 360,
        zones = page.zones.map { it.copy(x = 1f - it.bottom, y = it.x, w = it.h, h = it.w) },
    )

    /**
     * The pages of the result in order. Photos are always redrawn. A PDF is copied page by page only when all its
     * pages are there and none is hidden or stamped: pages of one PDF often share their pictures and fonts, so copying
     * a neighbour could carry what was hidden (or a page left out) into the result.
     */
    fun plan(draft: DossierDraft): List<PlannedPage> {
        val byFile = draft.pieces.flatMap { p -> p.pages.map { it to p } }.groupBy { it.first.file }
        val flatFiles = byFile.filterValues { uses ->
            val first = uses.first().first
            uses.any { (page, piece) -> !page.pdf || page.zones.isNotEmpty() || piece.watermark } ||
                uses.map { it.first.index }.toSet().size < first.filePages
        }.keys
        return draft.pieces.flatMap { p -> p.pages.map { PlannedPage(it, p, flat = it.file in flatFiles) } }
    }

    /**
     * What is tried in turn for [limit]: first the best looking, then lighter pictures, then plain PDF pages redrawn
     * too ([hasCopies]). Stops before papers get unreadable, even if the limit is not reached.
     */
    fun attempts(limit: WeightLimit, hasCopies: Boolean): List<MakePlan> {
        if (limit.bytes == null) return listOf(MakePlan(best, true))
        val lighter = CompressPlan.pdfLadder.filter { it.dpi >= MIN_DPI }
        return (listOf(best) + lighter).map { MakePlan(it, true) } + if (hasCopies) lighter.map { MakePlan(it, false) } else emptyList()
    }

    /** Below this small print on an A4 page cannot be read. */
    const val MIN_DPI = 85

    /** One line of the cover: a piece and its first page number in the PDF. */
    data class CoverLine(val name: String, val page: Int, val pages: Int)

    fun coverLines(draft: DossierDraft): List<CoverLine> {
        var next = if (draft.cover) 2 else 1
        return draft.pieces.filter { it.ready }.map { p -> CoverLine(p.name, next, p.pages.size).also { next += p.pages.size } }
    }

    fun coverTitle(draft: DossierDraft): String = typedName(draft).ifEmpty { draft.kind.title }

    /** Pages of the PDF, cover included. */
    fun pageCount(draft: DossierDraft): Int = draft.pages.size + if (draft.cover) 1 else 0

    /** "Dossier de location 23-12-2026". [date] as [Watermark.today] writes it. */
    fun defaultName(draft: DossierDraft, date: String): String = "${draft.kind.title} ${date.replace('/', '-')}"

    private fun typedName(draft: DossierDraft): String = draft.name.trim().replace(Regex("(?i)\\.pdf$"), "").trim()

    fun fileName(draft: DossierDraft, date: String): String {
        val fallback = defaultName(draft, date)
        // "Dossier v1.2" keeps its ".2": withExtension only drops the ".pdf" added here.
        return SafeNames.withExtension(SafeNames.sanitize(typedName(draft).ifEmpty { fallback }, fallback).replace(Regex("\\s+"), " ") + ".pdf", "pdf")
    }

    fun pieceName(text: String): String = text.replace(Regex("\\s+"), " ").trim().take(MAX_NAME)

    fun pagesText(count: Int): String = if (count > 1) tr("{0} pages", count) else tr("{0} page", count)

    fun progressText(draft: DossierDraft): String {
        val n = draft.ready
        return tr("{0} {1} sur {2}", n, if (n > 1) tr("pièces") else tr("pièce"), draft.pieces.size)
    }
}
