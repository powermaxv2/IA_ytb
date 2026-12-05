package com.powermaxv2.ytdownloader.core.files

import uniffi.gulp_core.FfiFileKind
import uniffi.gulp_core.fileKindDetect
import uniffi.gulp_core.fileKindLooksLikeText
import uniffi.gulp_core.fileKindSniff
import java.util.Locale

/**
 * What a file is, as the tools need to know it (which viewer, which conversions). Pure, unit tested.
 *
 * Detection order in [detect]: the first bytes ([sniff], magic numbers) win over the name, the name's extension
 * over the MIME type given by the sending app, and a last look at the bytes ([looksLikeText]) tells text from
 * binary (also for a name or type that claims audio / video without a known signature). Read [HEAD_SIZE] bytes
 * for the head ([FileIntake.readHead] does).
 */
enum class FileKind {
    IMAGE, VIDEO, AUDIO, PDF, TEXT, CODE, JSON, MARKDOWN, CSV, ZIP, OTHER;

    /** Text-like kinds the preview shows as text (and whose size is capped when read). */
    val isText: Boolean get() = this == TEXT || this == CODE || this == JSON || this == MARKDOWN || this == CSV

    /** Audio / video / image: the kinds FFmpeg or the image decoder handle. */
    val isMedia: Boolean get() = this == IMAGE || this == VIDEO || this == AUDIO

    companion object {
        /** Bytes to read from the start of a file for [detect] (magic numbers only need ~40, text detection more). */
        const val HEAD_SIZE = 4096

        private val imageExt = setOf("png", "jpg", "jpeg", "jpe", "gif", "webp", "bmp", "dib", "tif", "tiff", "heic", "heif", "avif", "ico")
        private val videoExt = setOf("mp4", "m4v", "mov", "mkv", "webm", "avi", "3gp", "3g2", "wmv", "flv", "mpg", "mpeg", "m2ts", "mts", "ogv", "vob")
        private val audioExt = setOf("mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "oga", "opus", "wma", "aif", "aiff", "amr", "mka", "weba", "mid", "midi")
        private val zipExt = setOf("zip", "apk", "jar", "aar", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "xapk", "apks")
        private val textExt = setOf("txt", "text", "log", "ini", "cfg", "conf", "srt", "vtt", "ass", "nfo", "env", "rtf")
        private val codeExt = setOf(
            "kt", "kts", "java", "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "swift", "py", "rb", "php", "js", "mjs",
            "cjs", "jsx", "tsx", "html", "htm", "xhtml", "css", "scss", "less", "xml", "svg", "yaml", "yml", "toml", "sh",
            "bash", "zsh", "fish", "sql", "gradle", "properties", "lua", "dart", "r", "pl", "ps1", "bat", "cmd", "vue",
            "m", "mm", "scala", "groovy", "dockerfile", "makefile", "tex",
        )

        private fun FfiFileKind.toKotlin(): FileKind = when (this) {
            FfiFileKind.IMAGE -> IMAGE
            FfiFileKind.VIDEO -> VIDEO
            FfiFileKind.AUDIO -> AUDIO
            FfiFileKind.PDF -> PDF
            FfiFileKind.TEXT -> TEXT
            FfiFileKind.CODE -> CODE
            FfiFileKind.JSON -> JSON
            FfiFileKind.MARKDOWN -> MARKDOWN
            FfiFileKind.CSV -> CSV
            FfiFileKind.ZIP -> ZIP
            FfiFileKind.OTHER -> OTHER
        }

        /** Kind of a file from its first bytes, its [name] and the [mime] type the sender gave (may be null). */
        fun detect(name: String, mime: String?, head: ByteArray): FileKind =
            fileKindDetect(name, mime, head).toKotlin()

        /** Kind of an extension ("jpg", no dot, any case), or null when it says nothing. */
        fun fromExtension(ext: String): FileKind? = when (ext.lowercase(Locale.ROOT)) {
            in imageExt -> IMAGE
            in videoExt -> VIDEO
            in audioExt -> AUDIO
            "pdf" -> PDF
            "json", "geojson", "jsonl", "ndjson" -> JSON
            "md", "markdown", "mdown", "mkd" -> MARKDOWN
            "csv", "tsv" -> CSV
            in zipExt -> ZIP
            in textExt -> TEXT
            in codeExt -> CODE
            else -> null
        }

        /** Kind of a MIME type, or null for a missing / generic one. */
        fun fromMime(mime: String?): FileKind? {
            val m = mime?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim() ?: return null
            return when {
                m.isEmpty() || m == MimeTypes.OCTET_STREAM || m == "*/*" -> null
                m.startsWith("image/svg") -> CODE
                m.startsWith("image/") -> IMAGE
                m.startsWith("video/") -> VIDEO
                m.startsWith("audio/") -> AUDIO
                m == "application/pdf" -> PDF
                m == "application/json" || m.endsWith("+json") -> JSON
                m == "text/markdown" || m == "text/x-markdown" -> MARKDOWN
                m == "text/csv" || m == "text/comma-separated-values" || m == "text/tab-separated-values" -> CSV
                m == "application/zip" || m == "application/x-zip-compressed" || m == "application/vnd.android.package-archive" ||
                    m == "application/java-archive" || m == "application/epub+zip" || m.startsWith("application/vnd.openxmlformats") ||
                    m.startsWith("application/vnd.oasis.opendocument") -> ZIP
                m == "text/html" || m == "text/css" || m == "text/xml" || m == "application/xml" || m.endsWith("+xml") ||
                    m.startsWith("text/x-") || m == "application/javascript" || m == "text/javascript" ||
                    m == "application/x-sh" || m == "application/x-yaml" || m == "application/yaml" -> CODE
                m.startsWith("text/") -> TEXT
                else -> null
            }
        }

        /**
         * Kind and usual extension from magic numbers at the start of a file, or null when no known signature
         * matches. Recognised: PNG, JPEG, GIF, WebP, BMP, TIFF, HEIC / AVIF and MP4 / MOV / M4A / 3GP (ISO BMFF
         * `ftyp` brands), Matroska / WebM (EBML), AVI and WAV (RIFF), MP3 (ID3 or MPEG frame sync), AAC (ADTS),
         * FLAC, Ogg (Opus), PDF, ZIP (`PK\x03\x04`, also docx / xlsx / apk / epub, which are ZIP files).
         */
        fun sniff(head: ByteArray): Sniffed? =
            fileKindSniff(head)?.let { Sniffed(it.kind.toKotlin(), it.ext) }

        /**
         * Whether [head] reads as text: no NUL byte (unless it starts with a UTF-16 byte order mark), and at most
         * 5 % of control characters other than tab, line breaks, form feed and escape. Bytes ≥ 0x80 are accepted
         * (UTF-8 or Latin-1 accents). An empty head counts as text (an empty file).
         */
        fun looksLikeText(head: ByteArray): Boolean = fileKindLooksLikeText(head)
    }
}

/** Result of [FileKind.sniff]: the kind and the extension that matches the bytes ("jpg", "heic", "mkv"…). */
data class Sniffed(val kind: FileKind, val ext: String)
