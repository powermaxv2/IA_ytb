package com.powermaxv2.ytdownloader.core.rewind

import android.content.Context
import android.net.Uri
import com.powermaxv2.ytdownloader.core.files.ChatSniffer
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.ZoneId
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Opens the files given to Gulp Rewind and tells what they are. Archives are read as a stream: nothing is written to
 * the storage, an entry's name is never used as a path, and what is unpacked is counted.
 */
object SocialImport {
    sealed interface Result {
        /** A WhatsApp discussion: ChatExport reads it. */
        data class Chat(val uri: Uri) : Result
        class Social(val data: SocialData) : Result
        data class Failed(val message: String) : Result
    }

    val UNKNOWN = tr("Je n'ai rien reconnu dans ce fichier. Donne-moi l'export d'une discussion WhatsApp, ou le .zip de tes données " +
        "TikTok, Instagram, Spotify, YouTube, Snapchat ou Discord.")
    val HTML = tr("Ces données sont au format HTML, que je ne sais pas lire. Refais la demande en choisissant le format JSON.")
    val TXT = tr("Ces données sont au format TXT, que je ne sais pas lire. Refais la demande en choisissant le format JSON.")
    val BAD_ZIP = tr("Ce .zip est abîmé, protégé ou incomplet. Télécharge-le à nouveau, ou dézippe-le et choisis les fichiers .json.")
    private val UNREADABLE = tr("Impossible de lire ce fichier.")

    /** Unpacked at most, over all the files: beyond, it is a trap or something else than an export. */
    private const val MAX_BYTES = 12L * 1024 * 1024 * 1024
    private const val MAX_ENTRIES = 300_000

    /** Reads [uris]. Blocking: call off the main thread. [check] throws to stop (cancellation). */
    fun read(context: Context, uris: List<Uri>, zone: ZoneId, onLines: (Int) -> Unit, check: () -> Unit): Result {
        val run = Run(zone, onLines, check)
        for (uri in uris) {
            val name = FileIntake.describe(context, uri).name
            val chat = context.contentResolver.openInputStream(uri)?.use { run.file(name, it) } ?: throw IOException(UNREADABLE)
            if (chat) return Result.Chat(uri)
        }
        return run.result()
    }

    /** One reading, over one or several files. */
    internal class Run(zone: ZoneId, onLines: (Int) -> Unit = {}, private val check: () -> Unit = {}) {
        private val reader = SocialReader(zone) {
            check()
            onLines(it)
        }
        private var html = false
        private var txt = false
        private var badZip = false
        private var budget = MAX_BYTES

        /** Reads a file; true when it is a WhatsApp discussion. */
        fun file(name: String, input: InputStream): Boolean {
            val buffered = BufferedInputStream(input, 64 * 1024)
            buffered.mark(SNIFF)
            val head = readUpTo(buffered, SNIFF)
            buffered.reset()
            if (head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte()) return zip(buffered)
            val start = String(head, Charsets.UTF_8).trimStart('\uFEFF').trimStart()
            when {
                start.startsWith("{") || start.startsWith("[") && !ChatSniffer.isChat(head) -> json(name, buffered)
                ChatSniffer.isChat(head) -> return true
                start.startsWith("<") -> html = true
            }
            return false
        }

        private fun zip(input: InputStream): Boolean {
            val zip = ZipInputStream(input)
            try {
                repeat(MAX_ENTRIES) {
                    check()
                    val entry = zip.nextEntry ?: return false
                    if (entry.isDirectory) return@repeat
                    val name = entry.name.lowercase(Locale.ROOT)
                    when {
                        name.endsWith(".json") -> json(entry.name, zip)
                        name.endsWith(".txt") -> if (ChatSniffer.isChat(readUpTo(zip, SNIFF))) return true else txt = true
                        name.endsWith(".html") -> html = true
                    }
                    // What is left of the entry is unpacked here, counted, rather than by nextEntry whatever its size.
                    val rest = Counted(zip)
                    val buffer = ByteArray(64 * 1024)
                    while (rest.read(buffer) >= 0) Unit
                }
            } catch (e: TooMuch) {
                throw e
            } catch (e: IOException) {
                // Damaged, protected or cut short: what was read before stays.
                badZip = true
            } catch (e: IllegalArgumentException) {
                // An entry name in an unknown encoding.
                badZip = true
            }
            return false
        }

        private fun json(name: String, input: InputStream) {
            try {
                reader.add(name, Counted(input))
            } catch (e: ZipException) {
                throw e
            } catch (e: TooMuch) {
                throw e
            } catch (e: IOException) {
                // One damaged file does not spoil the others.
                Unit
            } catch (e: IllegalStateException) {
                Unit
            } catch (e: NumberFormatException) {
                Unit
            }
        }

        fun result(): Result {
            val data = reader.result()
            return when {
                data != null -> Result.Social(data)
                badZip -> Result.Failed(BAD_ZIP)
                html -> Result.Failed(HTML)
                txt -> Result.Failed(TXT)
                else -> Result.Failed(UNKNOWN)
            }
        }

        /** Counts what goes through and leaves the archive open. */
        private inner class Counted(input: InputStream) : FilterInputStream(input) {
            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = super.read(b, off, len)
                if (n > 0) {
                    val before = budget
                    budget -= n
                    if (budget < 0) throw TooMuch()
                    if (before shr 22 != budget shr 22) check()
                }
                return n
            }

            override fun close() = Unit
        }
    }

    class TooMuch : IOException(tr("Ce fichier est trop gros pour Gulp."))

    private const val SNIFF = 8 * 1024

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val out = ByteArray(max)
        var n = 0
        while (n < max) {
            val r = input.read(out, n, max - n)
            if (r < 0) break
            n += r
        }
        return out.copyOf(n)
    }
}

/** Recognises an export of personal data by the names of its files, without reading them. */
object SocialSniffer {
    private val FILES = Regex(
        "(^|/)(user_data[^/]*\\.json|watch-history\\.json|streaming_?history[^/]*\\.json|endsong[^/]*\\.json|snap_history\\.json|" +
            "liked_posts\\.json|followers_1\\.json|inbox/[^/]+/message_1\\.json|c?\\d{15,}/messages\\.json)$",
        RegexOption.IGNORE_CASE,
    )

    fun isExport(entry: String): Boolean = FILES.containsMatchIn(entry.replace('\\', '/'))
}
