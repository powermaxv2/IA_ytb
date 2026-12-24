package com.powermaxv2.ytdownloader.core.files

import android.content.Context
import android.net.Uri
import com.powermaxv2.ytdownloader.core.chat.WhatsAppChat
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.rewind.SocialSniffer
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/** What a file imported on the home screen is, as the user names it: it decides the tools shown for it. */
enum class DocType { VIDEO, GIF, WHATSAPP, SOCIAL, PDF, PHOTO, AUDIO, ZIP, TEXT, OTHER }

/**
 * The file imported on the home screen: [kind] is its raw kind, [type] what it is for the user. When several files come
 * together, this is the first one and [more] holds the others.
 */
data class ImportedFile(val file: LocalFile, val kind: FileKind, val type: DocType, val more: List<ImportedFile> = emptyList()) {
    val all: List<ImportedFile> get() = if (more.isEmpty()) listOf(this) else listOf(copy(more = emptyList())) + more

    /** The type they all have, or null. */
    val commonType: DocType? get() = type.takeIf { t -> more.all { it.type == t } }

    /** Weight of them all, or null when one is unknown. */
    val weight: Long? get() = all.fold(0L as Long?) { sum, f -> f.file.size?.let { sum?.plus(it) } }

    /** What the file's icon says: "MP4", "PDF"; the first letters of a long extension, "FIC" without one. */
    val badge: String get() = SafeNames.extensionOf(file.name).uppercase(Locale.ROOT).take(4).ifEmpty { tr("FIC") }

    companion object {
        /** Most files taken at once. */
        const val MAX_FILES = 100

        // Documents that are ZIP files inside: text to read, or files that are not archives for the user.
        private val textZips = setOf("docx", "odt", "epub")
        private val archives = setOf("zip", "jar", "")

        /**
         * Type of the file [name] of raw kind [kind], whose first bytes are [head]; [whatsApp]: it holds an exported chat;
         * [social]: the personal data of an app. Pure.
         */
        fun typeOf(name: String, kind: FileKind, head: ByteArray, whatsApp: Boolean, social: Boolean = false): DocType {
            val ext = SafeNames.extensionOf(name).lowercase(Locale.ROOT)
            return when {
                whatsApp -> DocType.WHATSAPP
                social -> DocType.SOCIAL
                kind == FileKind.IMAGE -> if ((FileKind.sniff(head)?.ext ?: ext) == "gif") DocType.GIF else DocType.PHOTO
                kind == FileKind.VIDEO -> DocType.VIDEO
                kind == FileKind.AUDIO -> DocType.AUDIO
                kind == FileKind.PDF -> DocType.PDF
                kind.isText -> DocType.TEXT
                kind == FileKind.ZIP -> when (ext) {
                    in textZips -> DocType.TEXT
                    in archives -> DocType.ZIP
                    else -> DocType.OTHER
                }
                else -> DocType.OTHER
            }
        }

        /** Describes [uri] and looks inside just enough to know what it is. Blocking: call off the main thread. */
        fun read(context: Context, uri: Uri): ImportedFile {
            val file = FileIntake.describe(context, uri)
            val head = FileIntake.readHead(context, uri)
            val kind = FileKind.detect(file.name, file.mime, head)
            val archive = kind == FileKind.ZIP && SafeNames.extensionOf(file.name).lowercase(Locale.ROOT) in archives
            val holds = when {
                kind == FileKind.TEXT && ChatSniffer.isChat(head) -> ChatSniffer.Holds.CHAT
                SocialSniffer.isExport(file.name) -> ChatSniffer.Holds.SOCIAL
                // A damaged or protected archive is still an archive.
                archive -> runCatching { context.contentResolver.openInputStream(uri)?.use(ChatSniffer::zipHolds) }.getOrNull() ?: ChatSniffer.Holds.OTHER
                else -> ChatSniffer.Holds.OTHER
            }
            return ImportedFile(
                file, kind, typeOf(file.name, kind, head, whatsApp = holds == ChatSniffer.Holds.CHAT, social = holds == ChatSniffer.Holds.SOCIAL),
            )
        }
    }
}

/** Tells an exported WhatsApp chat from any other text or archive, reading as little as possible. */
object ChatSniffer {
    private const val TEXT_BYTES = 8 * 1024

    /** Unpacked bytes and entries read at most: an export with its media can weigh gigabytes. */
    private const val MAX_BYTES = 96L * 1024 * 1024
    private const val MAX_ENTRIES = 2_000

    fun isChat(start: ByteArray): Boolean = WhatsAppChat.parse(String(start, Charsets.UTF_8)) != null

    enum class Holds { CHAT, SOCIAL, OTHER }

    /** Whether the ZIP [input] is an exported chat, or the personal data of an app (told by the names of its files). */
    fun zipHolds(input: InputStream): Holds {
        val zip = ZipInputStream(input.buffered())
        val buffer = ByteArray(32 * 1024)
        var budget = MAX_BYTES
        repeat(MAX_ENTRIES) {
            val entry = zip.nextEntry ?: return Holds.OTHER
            if (SocialSniffer.isExport(entry.name)) return Holds.SOCIAL
            if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                val start = java.io.ByteArrayOutputStream()
                while (start.size() < TEXT_BYTES) {
                    val n = zip.read(buffer, 0, TEXT_BYTES - start.size())
                    if (n < 0) break
                    start.write(buffer, 0, n)
                }
                if (isChat(start.toByteArray())) return Holds.CHAT
            }
            // Skipped by hand, counted: nextEntry would unpack the rest of the entry whatever its size.
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                budget -= n
                if (budget < 0) return Holds.OTHER
            }
        }
        return Holds.OTHER
    }
}
