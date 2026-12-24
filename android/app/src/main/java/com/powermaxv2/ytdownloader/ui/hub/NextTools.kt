package com.powermaxv2.ytdownloader.ui.hub

import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr

/** One suggestion of "Envoyer vers": the tool to open, and the short verb its tile shows. */
data class NextTool(val id: String, val verb: String)

/**
 * "Envoyer vers": the tools that make sense for what another tool just saved. Pure, unit tested.
 * A tool listed here must take its files with `MainViewModel.consumePendingFile(s)`.
 */
object NextTools {
    /** Tiles shown under a result. */
    const val SHOWN = 3

    /** A candidate: the tool, its verb, and how many files it takes at once. */
    private class Candidate(val id: String, val verb: String, val files: IntRange = 1..1)

    private val compress = Candidate(ToolRegistry.COMPRESSOR, tr("Alléger"), 1..50)
    private val join = Candidate(ToolRegistry.PDF_JOIN, tr("Assembler"), 1..20)
    private val watermark = Candidate(ToolRegistry.WATERMARK, tr("Filigrane"))
    private val preview = Candidate(ToolRegistry.PREVIEW, tr("Aperçu"))

    // The most useful first: only the first [SHOWN] that fit are drawn.
    private val pdf = listOf(Candidate(ToolRegistry.SIGN_PDF, tr("Signer")), watermark, compress, join, Candidate(ToolRegistry.PDF_IMAGES, tr("En images")))
    private val image = listOf(
        Candidate(ToolRegistry.COLLAGE, tr("Collage"), 2..9),
        Candidate(ToolRegistry.PDF_JOIN, tr("En PDF"), 2..20),
        Candidate(ToolRegistry.PHOTO_BLUR, tr("Flouter")),
        compress,
        watermark,
        Candidate(ToolRegistry.WIPER, tr("Anonymiser"), 1..50),
        Candidate(ToolRegistry.IMAGE_RESIZER, tr("Réduire"), 1..50),
    )
    private val video = listOf(
        Candidate(ToolRegistry.TRIMMER, tr("Couper")),
        compress,
        Candidate(ToolRegistry.GIF_MAKER, tr("En GIF")),
        Candidate(ToolRegistry.VIDEO_SPEED, tr("Vitesse")),
        Candidate(ToolRegistry.STATUS_SPLIT, tr("En statuts")),
    )
    private val audio = listOf(
        Candidate(ToolRegistry.RINGTONES, tr("Sonnerie")),
        Candidate(ToolRegistry.TRIMMER, tr("Couper")),
        Candidate(ToolRegistry.VOICE_TEXT, tr("Transcrire")),
        Candidate(ToolRegistry.CONVERTER, tr("Convertir")),
    )

    /** Round trips that lead nowhere, on top of the tool itself. */
    private val pointless = mapOf(
        ToolRegistry.PDF_IMAGES to setOf(ToolRegistry.PDF_JOIN),
        ToolRegistry.PDF_JOIN to setOf(ToolRegistry.PDF_IMAGES),
        ToolRegistry.READ_ALOUD to setOf(ToolRegistry.VOICE_TEXT),
        // Its result already has a "Voir dans Aperçu" button.
        ToolRegistry.CONVERTER to setOf(ToolRegistry.PREVIEW),
    )

    /** Suggestions for the files named [names] (with their [mimes]) saved by the tool [from]; empty when nothing fits. */
    fun after(from: String?, names: List<String>, mimes: List<String>): List<NextTool> {
        if (names.isEmpty()) return emptyList()
        val lists = names.mapIndexed { i, name -> candidates(name, mimes.getOrNull(i).orEmpty()) }.distinct()
        // Files of several kinds: only the tools that take them all.
        val common = lists.first().filter { c -> lists.all { list -> list.any { it.id == c.id } } }
        val skipped = pointless[from].orEmpty()
        return common
            .filter { it.id != from && it.id !in skipped && names.size in it.files && ToolRegistry.find(it.id) != null }
            .take(SHOWN)
            .map { NextTool(it.id, it.verb) }
    }

    private fun candidates(name: String, mime: String): List<Candidate> {
        val ext = SafeNames.extensionOf(name).lowercase()
        // An animated GIF would lose its animation in every photo tool.
        if (ext == "gif" || mime == "image/gif") return listOf(preview)
        // Android cannot decode a TIFF: every photo tool would refuse it.
        if (ext == "tif" || ext == "tiff" || mime == "image/tiff") return emptyList()
        val kind = when {
            mime.startsWith("video/") -> FileKind.VIDEO
            mime.startsWith("audio/") -> FileKind.AUDIO
            mime.startsWith("image/") -> FileKind.IMAGE
            mime == "application/pdf" -> FileKind.PDF
            else -> FileKind.fromExtension(ext)
        }
        return when (kind) {
            FileKind.PDF -> pdf
            FileKind.IMAGE -> image
            FileKind.VIDEO -> video
            FileKind.AUDIO -> audio
            null, FileKind.OTHER -> emptyList()
            else -> listOf(preview)
        }
    }
}
