package com.powermaxv2.ytdownloader.core.course

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.FfmpegArgs
import com.powermaxv2.ytdownloader.core.convert.FfmpegInput
import com.powermaxv2.ytdownloader.core.convert.FfmpegRunner
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.recorder.Memos
import com.powermaxv2.ytdownloader.core.voice.VoiceModelStatus
import com.powermaxv2.ytdownloader.core.voice.VoiceModelStore
import com.powermaxv2.ytdownloader.core.voice.VoiceStep
import com.powermaxv2.ytdownloader.core.voice.VoiceText
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

// What the tool needs from the phone, behind small interfaces so that the controller is tested without them.

/** The microphone, one file per stretch of recording. */
interface CourseMic {
    fun open(file: File): Boolean

    /** Loudness since the last call, 0..1. */
    fun level(): Float

    /** Android gives silence instead of the voice: a call, or another app that took the microphone. */
    fun silenced(): Boolean

    /** The recorder stopped on its own (error of the phone). */
    fun failed(): Boolean

    /** Ends the file; false when it holds nothing. */
    fun close(): Boolean
}

/** Raw AAC (ADTS): a file cut short by a crash stays readable, and the pieces join end to end. */
class PhoneMic(private val context: Context) : CourseMic {
    private var recorder: MediaRecorder? = null

    @Volatile
    private var broken = false

    @Suppress("DEPRECATION")
    override fun open(file: File): Boolean {
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        broken = false
        val ok = runCatching {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioChannels(1)
            rec.setAudioSamplingRate(44_100)
            rec.setAudioEncodingBitRate(64_000)
            rec.setOutputFile(file.absolutePath)
            rec.setOnErrorListener { _, _, _ -> broken = true }
            rec.prepare()
            rec.start()
        }.isSuccess
        if (!ok) {
            runCatching { rec.release() }
            file.delete()
            return false
        }
        recorder = rec
        return true
    }

    override fun level(): Float = Memos.level(runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0))

    override fun silenced(): Boolean =
        Build.VERSION.SDK_INT >= 29 && runCatching { recorder?.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)

    override fun failed(): Boolean = broken

    override fun close(): Boolean {
        val rec = recorder ?: return false
        recorder = null
        val ok = runCatching { rec.stop() }.isSuccess
        runCatching { rec.release() }
        return ok
    }
}

/** The sound files: import, joining, and short raw pieces for the recogniser. */
interface CourseSound {
    fun describe(uri: Uri): LocalFile

    /** The sound of [uri] (audio or video) as a light mono .m4a in [out]. */
    suspend fun import(uri: Uri, out: File, onProgress: (Float) -> Unit)

    /** The pieces of a recording as one .m4a in [out], without encoding them again. */
    suspend fun join(parts: List<File>, out: File, onProgress: (Float) -> Unit)

    /** [lengthMs] of [audio] from [fromMs], raw 16 kHz mono, handed to [use] then deleted; null past the end. */
    suspend fun <T> piece(audio: File, fromMs: Long, lengthMs: Long, use: suspend (File) -> T): T?

    fun durationMs(audio: File): Long
}

class FfmpegSound(private val context: Context, engine: Engine) : CourseSound {
    private val runner = FfmpegRunner(context, engine)

    override fun describe(uri: Uri): LocalFile = FileIntake.describe(context, uri)

    override suspend fun import(uri: Uri, out: File, onProgress: (Float) -> Unit) = inWorkDir { dir ->
        val job = coroutineContext
        val info = describe(uri)
        val kind = FileKind.detect(info.name, info.mime, runCatching { FileIntake.readHead(context, uri) }.getOrDefault(ByteArray(0)))
        if (kind != FileKind.AUDIO && kind != FileKind.VIDEO) throw ConversionError(tr("« {0} » n'est ni un son ni une vidéo.", info.name))
        val size = info.size ?: 0
        if (dir.usableSpace < size + CourseSpace.STOP_BYTES) throw ConversionError(tr("Il n'y a pas assez de place libre pour lire ce fichier."))
        val copy = FileIntake.copyToWork(context, uri, FileIntake.MEDIA_MAX_BYTES, dir) { job.ensureActive() }
        val head = copy.inputStream().use { input -> ByteArray(FileKind.HEAD_SIZE).let { b -> b.copyOf(input.read(b).coerceAtLeast(0)) } }
        FfmpegInput.refusal(head)?.let { throw ConversionError(it) }
        val input = File(dir, "input.${FfmpegInput.workExt(head, info.name)}")
        if (copy != input && !copy.renameTo(input)) throw ConversionError(tr("Impossible de préparer ce fichier."))
        val made = File(dir, "output.m4a")
        runner.run(CourseArgs.encode(input.path, made.path), made, Target.M4A, null, onProgress)
        move(made, out)
    }

    override suspend fun join(parts: List<File>, out: File, onProgress: (Float) -> Unit) = inWorkDir { dir ->
        val total = parts.sumOf { it.length() }
        if (dir.usableSpace < total * 2 + 10_000_000) throw ConversionError(tr("Il n'y a pas assez de place libre pour assembler l'enregistrement."))
        val input = File(dir, "input.aac")
        input.outputStream().buffered().use { output ->
            parts.forEach { part ->
                coroutineContext.ensureActive()
                part.inputStream().use { it.copyTo(output, 256 * 1024) }
            }
        }
        val made = File(dir, "output.m4a")
        runner.run(CourseArgs.join(input.path, made.path), made, Target.M4A, null, onProgress)
        move(made, out)
    }

    override suspend fun <T> piece(audio: File, fromMs: Long, lengthMs: Long, use: suspend (File) -> T): T? = inWorkDir { dir ->
        val pcm = File(dir, "piece.pcm")
        val total = durationMs(audio)
        try {
            runner.run(CourseArgs.piece(audio.path, fromMs, lengthMs, pcm.path), pcm, Target.WAV, null) {}
        } catch (e: ConversionError) {
            // The length written in the file is sometimes a little longer than its sound.
            if (total > 0 && fromMs > total - END_SLACK_MS && e.debug.isNullOrBlank()) return@inWorkDir null
            throw e
        }
        use(pcm)
    }

    override fun durationMs(audio: File): Long = runCatching {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(audio.path)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            reader.release()
        }
    }.getOrNull() ?: 0L

    /** In place in one step, under a temporary name first when it has to be copied. */
    private fun move(from: File, to: File) {
        if (from.renameTo(to)) return
        val tmp = File(to.parentFile, "${to.name}.tmp")
        from.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(to)) {
            tmp.delete()
            throw IOException(tr("Écriture refusée."))
        }
    }

    private suspend fun <T> inWorkDir(block: suspend (File) -> T): T {
        val dir = WorkDir.create(context)
        try {
            return block(dir)
        } finally {
            withContext(NonCancellable) { WorkDir.delete(context, dir) }
        }
    }

    private companion object {
        const val END_SLACK_MS = 5_000L
    }
}

/** FFmpeg command lines; every path is one of ours. Pure, unit tested. */
object CourseArgs {
    private val SOUND_ONLY = listOf("-map", "0:a:0", "-vn", "-sn", "-dn")

    fun encode(input: String, output: String): List<String> =
        FfmpegArgs.prefix(input) + SOUND_ONLY + listOf("-ac", "1", "-ar", "44100", "-c:a", "aac", "-b:a", "64k", "-movflags", "+faststart", output)

    fun join(input: String, output: String): List<String> =
        FfmpegArgs.prefix(input) + SOUND_ONLY + listOf("-c:a", "copy", "-movflags", "+faststart", output)

    fun piece(input: String, fromMs: Long, lengthMs: Long, output: String): List<String> {
        val prefix = FfmpegArgs.prefix(input)
        // Before the input: FFmpeg jumps there instead of reading everything before.
        return prefix.dropLast(2) + listOf("-ss", seconds(fromMs), "-t", seconds(lengthMs)) + prefix.takeLast(2) + SOUND_ONLY +
            listOf("-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", "-f", "s16le", output)
    }

    private fun seconds(ms: Long): String = "${ms / 1000}.${"%03d".format(java.util.Locale.ROOT, ms % 1000)}"
}

/** The speech recogniser. */
interface CourseEar {
    val ready: Boolean

    /** Installs the French model if needed. */
    suspend fun prepare(report: (VoiceStep, Float, String?) -> Unit)

    /** Runs [block] with the model loaded once. */
    suspend fun <T> session(block: suspend (Listener) -> T): T

    /** What was heard in a piece, times from the start of the lesson. */
    class Heard(val spoken: List<Spoken>, val peaks: List<Float>, val lengthMs: Long)

    interface Listener {
        /** Listens to [pcm], which starts at [fromMs]; [onProgress] gets the last words and how far it is. */
        suspend fun listen(pcm: File, fromMs: Long, onProgress: (String, Long) -> Unit): Heard
    }
}

/** Vosk with the model of Vocaux en texte: same file, same download, nothing leaves the phone. */
class VoskEar(context: Context) : CourseEar {
    private val models = VoiceModelStore(context)

    override val ready: Boolean get() = models.status() == VoiceModelStatus.READY

    override suspend fun prepare(report: (VoiceStep, Float, String?) -> Unit) {
        models.ensure(report)
    }

    override suspend fun <T> session(block: suspend (CourseEar.Listener) -> T): T {
        val dir = models.ensure { _, _, _ -> }
        runCatching { LibVosk.setLogLevel(LogLevel.WARNINGS) }
        return Model(dir.absolutePath).use { model -> block(PieceListener(model)) }
    }

    private class PieceListener(private val model: Model) : CourseEar.Listener {
        override suspend fun listen(pcm: File, fromMs: Long, onProgress: (String, Long) -> Unit): CourseEar.Heard {
            val spoken = ArrayList<Spoken>()
            val peaks = ArrayList<Float>()
            var read = 0L
            var peak = 0
            var told = 0L
            fun add(json: String) {
                val words = VoiceText.parseResult(json)
                if (words.isEmpty()) return
                spoken += Spoken(fromMs + words.first().startMs, fromMs + words.last().endMs, words.joinToString(" ") { it.text })
            }
            Recognizer(model, 16_000f).use { recognizer ->
                recognizer.setWords(true)
                val buffer = ByteArray(BLOCK_BYTES)
                pcm.inputStream().buffered(64 * 1024).use { input ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = fill(input, buffer)
                        if (n <= 0) break
                        for (i in 0 until n - 1 step 2) {
                            peak = maxOf(peak, abs(((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort().toInt()))
                        }
                        read += n
                        val at = read / BYTES_PER_MS
                        if (at / CourseText.PEAK_MS > peaks.size) {
                            peaks += Memos.level(peak)
                            peak = 0
                        }
                        val breath = recognizer.acceptWaveForm(buffer, n)
                        if (breath) add(recognizer.result)
                        val now = System.currentTimeMillis()
                        if (breath || now - told >= UPDATE_MS) {
                            told = now
                            val words = if (breath) spoken.lastOrNull()?.text.orEmpty() else VoiceText.parsePartial(recognizer.partialResult)
                            onProgress(words, fromMs + at)
                        }
                    }
                }
                add(recognizer.finalResult)
            }
            return CourseEar.Heard(spoken, peaks, read / BYTES_PER_MS)
        }

        private fun fill(input: InputStream, buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n < 0) break
                total += n
            }
            return total
        }
    }

    private companion object {
        /** A quarter of a second of sound. */
        const val BLOCK_BYTES = 8_000
        const val BYTES_PER_MS = 32L
        const val UPDATE_MS = 200L
    }
}
