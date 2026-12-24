package com.powermaxv2.ytdownloader.ui.hub

import androidx.compose.ui.graphics.Color
import com.powermaxv2.ytdownloader.core.files.DocType
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.ImportedFile
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.readaloud.SpeechText

/**
 * Name on the document card ("Vidéo"), word of the home title ("Outils vidéo") and colour of the document; [one] and
 * [plural] count them ("1 vidéo", "3 vidéos").
 */
class DocLook(val label: String, val word: String, val color: Color, val one: String = word, val plural: String = "${one}s", val what: String = tr("ce fichier")) {
    /** For several files. */
    val together: DocLook get() = DocLook(label, if (word == "fichier") tr("fichiers") else word, color, one, plural, tr("ces fichiers"))
}

/** The look of the whole import: that of its files, or a neutral one when they differ. */
val ImportedFile.look: DocLook get() = (commonType ?: DocType.OTHER).look.let { if (more.isEmpty()) it else it.together }

val DocType.look: DocLook
    get() = when (this) {
        DocType.VIDEO -> DocLook(tr("Vidéo"), tr("vidéo"), Color(0xFFFF3B30))
        DocType.GIF -> DocLook(tr("GIF animé"), "GIF", Color(0xFFE0308A), "GIF", "GIF")
        DocType.WHATSAPP -> DocLook(tr("Discussion WhatsApp"), "WhatsApp", Color(0xFF1FA855), tr("discussion"), tr("discussions"))
        DocType.SOCIAL -> DocLook(tr("Données d'une appli"), "Rewind", Color(0xFFE8487A), tr("export"), tr("exports"))
        DocType.PDF -> DocLook(tr("Document PDF"), "PDF", Color(0xFFE2321F), "PDF", "PDF")
        DocType.PHOTO -> DocLook(tr("Photo"), "photo", Color(0xFFF08A12))
        DocType.AUDIO -> DocLook(tr("Son"), "audio", Color(0xFF8A4FE8), tr("son"), tr("sons"))
        DocType.ZIP -> DocLook(tr("Archive ZIP"), "ZIP", Color(0xFFA9713A), "ZIP", "ZIP")
        DocType.TEXT -> DocLook(tr("Texte"), tr("texte"), Color(0xFF3B82E0))
        DocType.OTHER -> DocLook(tr("Fichier"), "fichier", Color(0xFF8A6A5E))
    }

/**
 * The tools shown when a file is imported on the home screen, the most useful first. Pure, unit tested.
 * A tool listed here must take its file with `MainViewModel.consumePendingFile(s)`.
 */
object FileTools {
    /** What Gulp can do with any file. */
    private val any = listOf(ToolRegistry.VAULT, ToolRegistry.RENAMER)

    private val video = listOf(
        ToolRegistry.TRIMMER, ToolRegistry.COMPRESSOR, ToolRegistry.GIF_MAKER, ToolRegistry.VIDEO_SPEED, ToolRegistry.FRAME_GRAB,
        ToolRegistry.STATUS_SPLIT, ToolRegistry.CONVERTER, ToolRegistry.STICKERS, ToolRegistry.RECIPES, ToolRegistry.PREVIEW,
    )
    private val whatsApp = listOf(ToolRegistry.CHAT_STATS, ToolRegistry.REWIND, ToolRegistry.CHAT_READER, ToolRegistry.CHAT_QUIZ)
    private val pdf = listOf(
        ToolRegistry.SIGN_PDF, ToolRegistry.COMPRESSOR, ToolRegistry.PDF_JOIN, ToolRegistry.WATERMARK, ToolRegistry.PDF_IMAGES,
        ToolRegistry.READ_ALOUD, ToolRegistry.DOSSIER, ToolRegistry.RECIPES, ToolRegistry.PREVIEW,
    )
    private val photo = listOf(
        ToolRegistry.PHOTO_BLUR, ToolRegistry.COMPRESSOR, ToolRegistry.WIPER, ToolRegistry.IMAGE_RESIZER, ToolRegistry.WATERMARK,
        ToolRegistry.COLLAGE, ToolRegistry.STICKERS, ToolRegistry.PROFILE_FIT, ToolRegistry.COLOR_PICKER, ToolRegistry.SLIDESHOW,
        ToolRegistry.PDF_JOIN, ToolRegistry.CONVERTER, ToolRegistry.QR_CODE, ToolRegistry.DOSSIER, ToolRegistry.WARRANTIES,
        ToolRegistry.RECIPES, ToolRegistry.PREVIEW,
    )
    private val audio = listOf(
        ToolRegistry.RINGTONES, ToolRegistry.TRIMMER, ToolRegistry.VOICE_TEXT, ToolRegistry.COURSE, ToolRegistry.CONVERTER,
        ToolRegistry.COMPRESSOR, ToolRegistry.RECIPES, ToolRegistry.PREVIEW,
    )

    /** Ids of the tools for a file of [type] and raw [kind] named [name], whether they are out or not. */
    fun ids(type: DocType, kind: FileKind, name: String, mime: String?): List<String> {
        val ext = SafeNames.extensionOf(name).lowercase()
        return when (type) {
            DocType.VIDEO -> video + any
            // An animated GIF would lose its animation in the photo tools.
            DocType.GIF -> listOf(ToolRegistry.STICKERS, ToolRegistry.PREVIEW) + any
            DocType.WHATSAPP -> whatsApp
            DocType.SOCIAL -> listOf(ToolRegistry.REWIND, ToolRegistry.PREVIEW) + any
            DocType.PDF -> pdf + any
            // Android cannot decode a TIFF: every photo tool would refuse it.
            DocType.PHOTO -> if (ext == "tif" || ext == "tiff" || mime == "image/tiff") any else photo + any
            DocType.AUDIO -> audio + any
            // An export whose files have been renamed is not recognised, but Rewind may still read it.
            DocType.ZIP -> listOf(ToolRegistry.PREVIEW, ToolRegistry.REWIND) + any
            DocType.TEXT -> listOfNotNull(
                ToolRegistry.READ_ALOUD.takeIf { SpeechText.kindOf(name, mime) != null },
                ToolRegistry.PREVIEW,
                ToolRegistry.CONVERTER.takeIf { kind == FileKind.MARKDOWN || kind == FileKind.CSV || kind == FileKind.JSON },
            ) + any
            DocType.OTHER -> listOf(ToolRegistry.PREVIEW, ToolRegistry.COMPRESSOR) + any
        }
    }

    /** The tools that take several files at once. */
    private val many = setOf(
        ToolRegistry.COMPRESSOR, ToolRegistry.PDF_JOIN, ToolRegistry.WIPER, ToolRegistry.IMAGE_RESIZER, ToolRegistry.COLLAGE,
        ToolRegistry.STICKERS, ToolRegistry.SLIDESHOW, ToolRegistry.DOSSIER, ToolRegistry.WARRANTIES, ToolRegistry.VAULT, ToolRegistry.RENAMER,
        ToolRegistry.RECIPES,
    )

    /** What several files are most often sent for: becoming one. */
    private val together = setOf(ToolRegistry.COLLAGE, ToolRegistry.PDF_JOIN, ToolRegistry.SLIDESHOW)

    /** The tools of [from] that are out and take [doc]; for several files, those that take them all together. */
    fun of(doc: ImportedFile, from: List<GulpTool>): List<GulpTool> {
        val out = from.filter { it.available }.associateBy { it.id }
        val lists = doc.all.map { ids(it.type, it.kind, it.file.name, it.file.mime) }
        val first = lists.first()
        val ids = if (lists.size == 1) {
            first
        } else {
            val takes = if (doc.commonType == DocType.SOCIAL) many + ToolRegistry.REWIND else many
            first.filter { id -> id in takes && lists.all { id in it } }.sortedBy { it !in together }
        }
        return ids.mapNotNull(out::get)
    }

    /** "3 photos", "2 vidéos et 1 PDF", "12 fichiers". */
    fun describe(docs: List<ImportedFile>): String {
        val types = docs.groupingBy { it.type }.eachCount().toList().sortedByDescending { it.second }
        if (types.size > 2) return tr("{0} fichiers", docs.size)
        return types.joinToString(tr(" et ")) { (type, n) -> "$n ${if (n > 1) type.look.plural else type.look.one}" }
    }
}
