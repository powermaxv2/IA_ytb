package com.powermaxv2.ytdownloader.core.recipes

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.collage.Collage
import com.powermaxv2.ytdownloader.core.collage.CollageController
import com.powermaxv2.ytdownloader.core.collage.CollageOptions
import com.powermaxv2.ytdownloader.core.collage.CollageRender
import com.powermaxv2.ytdownloader.core.compress.CompressItem
import com.powermaxv2.ytdownloader.core.compress.CompressSettings
import com.powermaxv2.ytdownloader.core.compress.Compressor
import com.powermaxv2.ytdownloader.core.compress.Media
import com.powermaxv2.ytdownloader.core.compress.MediaInfo
import com.powermaxv2.ytdownloader.core.compress.MediaProbe
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.ConvertOptions
import com.powermaxv2.ytdownloader.core.convert.FfmpegArgs
import com.powermaxv2.ytdownloader.core.convert.FfmpegInput
import com.powermaxv2.ytdownloader.core.convert.FfmpegRunner
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.convert.Quality
import com.powermaxv2.ytdownloader.core.convert.Target
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.files.FileKind
import com.powermaxv2.ytdownloader.core.files.FileTooLarge
import com.powermaxv2.ytdownloader.core.files.LocalFile
import com.powermaxv2.ytdownloader.core.files.MimeTypes
import com.powermaxv2.ytdownloader.core.files.SafeNames
import com.powermaxv2.ytdownloader.core.files.UnsupportedSource
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinPage
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinPlan
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinSource
import com.powermaxv2.ytdownloader.core.pdfjoin.PdfAssembler
import com.powermaxv2.ytdownloader.core.resize.ResizeSettings
import com.powermaxv2.ytdownloader.core.resize.ResizeWork
import com.powermaxv2.ytdownloader.core.speed.SpeedPlan
import com.powermaxv2.ytdownloader.core.speed.SpeedProbe
import com.powermaxv2.ytdownloader.core.watermark.Watermark
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStamper
import com.powermaxv2.ytdownloader.core.watermark.WatermarkStyle
import com.powermaxv2.ytdownloader.core.wipe.NotStrippable
import com.powermaxv2.ytdownloader.core.wipe.PhotoFacts
import com.powermaxv2.ytdownloader.core.wipe.WipeWork
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

enum class FileState { WAITING, WORKING, READY, FAILED }

/** A file that did not make it: its [name], the [step] that refused it (null = opening it) and why, in French. */
data class RecipeFailure(val name: String, val step: StepType?, val reason: String)

/** [fraction] of the whole work (0..1), the [step] running (index in the recipe, null = opening the files) and on what. */
data class RecipeProgress(
    val fraction: Float = 0f,
    val step: Int? = null,
    val current: String? = null,
    val states: List<FileState> = emptyList(),
    val saving: Boolean = false,
)

/** The results, still in the work dir, and the files left behind. */
class RecipeOutput(val files: List<File>, val failures: List<RecipeFailure>)

/** Runs FFmpeg (a real process on the phone; the tests bring their own). */
fun interface MediaRunner {
    suspend fun run(args: List<String>, output: File, target: Target, seconds: Double?, onProgress: (Float) -> Unit)
}

/** A video without its sound: the picture is copied as it is, in the container it came in (so it always fits). */
object MuteArgs {
    fun build(root: String, input: String, output: String): List<String> {
        require(FfmpegArgs.isInside(root, input) && FfmpegArgs.isInside(root, output)) { "Chemins hors du dossier de travail" }
        require(input != output) { "Entrée et sortie identiques" }
        return FfmpegArgs.prefix(input) + listOf("-map", "0:v:0", "-c:v", "copy", "-an") + output
    }
}

/**
 * Runs a recipe without any screen, with the engines of the other tools. Files go one by one through the steps that
 * take one file, then the steps that gather them (collage, one PDF) take what is left, and so on. A file that fails is
 * noted and left out, the others go on. Everything happens inside [dir], which the caller deletes: an intermediate file
 * goes as soon as the next one is written, and nothing is saved here.
 */
class RecipeEngine(
    private val context: Context,
    private val dir: File,
    private val engine: () -> Engine,
    private val media: MediaRunner = MediaRunner { args, out, target, seconds, onProgress -> FfmpegRunner(context, engine()).run(args, out, target, seconds, onProgress) },
) {
    /** A file in the work dir under a neutral name; [name] is what it is called (no extension), [source] where it comes from (-1: several files). */
    private class Piece(val file: File, val name: String, val source: Int)

    /** Steps from [start] to [end] (excluded), one file at a time, or a single step that takes all the files. */
    private class Stage(val start: Int, val end: Int, val gathers: Boolean)

    private val root = WorkDir.root(context).absolutePath
    private val counter = AtomicInteger(0)
    private val failures = ArrayList<RecipeFailure>()

    suspend fun run(recipe: Recipe, sources: List<LocalFile>, onProgress: (RecipeProgress) -> Unit): RecipeOutput {
        require(RecipePlan.problem(recipe) == null)
        val states = MutableList(sources.size) { FileState.WAITING }
        val stages = stages(recipe.steps)
        // One share per step, and one for the copies.
        val shares = (recipe.steps.size + 1).toFloat()
        var before = 0f
        fun report(done: Float, step: Int?, name: String?) =
            onProgress(RecipeProgress(((before + done) / shares).coerceIn(0f, 1f), step, name, states.toList()))

        fun fail(source: Int, name: String, step: Int?, e: Throwable) {
            failures += RecipeFailure(name, step?.let { recipe.steps[it].type }, reason(e))
            if (source >= 0) states[source] = FileState.FAILED
        }

        var pieces: List<Piece> = emptyList()
        stages.forEachIndexed { stageIndex, stage ->
            val steps = stage.end - stage.start
            if (stage.gathers) {
                val step = recipe.steps[stage.start]
                if (pieces.isNotEmpty()) {
                    report(0f, stage.start, null)
                    pieces = gather(step, pieces, recipe.name, { p -> report(p, stage.start, null) }) { piece, e ->
                        fail(piece?.source ?: -1, piece?.name ?: recipe.name, stage.start, e)
                    }
                }
                before += 1f
                return@forEachIndexed
            }
            val first = stageIndex == 0
            val share = if (first) steps + 1 else steps
            val count = if (first) sources.size else pieces.size
            val given = pieces
            val out = ArrayList<Piece>()
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                val source = if (first) i else given[i].source
                val name = if (first) sources[i].name else given[i].name
                if (source >= 0) states[source] = FileState.WORKING
                var step: Int? = null
                var done = 0
                fun inside(p: Float) = report((i + (done + p.coerceIn(0f, 1f)) / share) / count * share, step, name)
                inside(0f)
                try {
                    var current = listOf(if (first) open(sources[i], recipe.input, i).also { done++ } else given[i])
                    for (index in stage.start until stage.end) {
                        step = index
                        inside(0f)
                        val total = current.size
                        val next = ArrayList<Piece>()
                        current.forEachIndexed { n, piece ->
                            coroutineContext.ensureActive()
                            next += apply(recipe.steps[index], piece) { p -> inside((n + p) / total) }
                        }
                        if (out.size + next.size > RecipePlan.MAX_PIECES) throw ConversionError(tr("Trop d'images à la fois : {0} au plus.", RecipePlan.MAX_PIECES))
                        current = next
                        done++
                    }
                    out += current
                    if (source >= 0 && states[source] == FileState.WORKING) states[source] = FileState.READY
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    fail(source, name, step, e)
                }
            }
            pieces = out
            before += share
            report(0f, stage.end.takeIf { it < recipe.steps.size } ?: (stage.end - 1), null)
        }
        return RecipeOutput(publish(recipe, pieces), failures)
    }

    private fun stages(steps: List<RecipeStep>): List<Stage> {
        val out = ArrayList<Stage>()
        var start = 0
        steps.forEachIndexed { i, step ->
            if (step is RecipeStep.MakeCollage || step is RecipeStep.ToPdf && !step.each) {
                // The first stage is always there, even empty: it opens the files.
                if (i > start || i == 0) out += Stage(start, i, gathers = false)
                out += Stage(i, i + 1, gathers = true)
                start = i + 1
            }
        }
        if (start < steps.size) out += Stage(start, steps.size, gathers = false)
        return out
    }

    /** Gives the results their final names, in `out/`. */
    private fun publish(recipe: Recipe, pieces: List<Piece>): List<File> {
        val folder = File(dir, "out").apply { mkdirs() }
        return pieces.map { piece ->
            val name = RecipePlan.finalName(piece.name.takeIf { piece.source >= 0 }, recipe.name, piece.file.extension)
            val target = FileIntake.uniqueFile(folder, name)
            if (!piece.file.renameTo(target)) throw IOException(tr("Impossible de préparer le résultat."))
            target
        }
    }

    // MARK: - Opening

    /** Copies [source] in, under a neutral name with the extension its bytes call for, and checks it is a [wanted]. */
    private suspend fun open(source: LocalFile, wanted: Stuff, index: Int): Piece {
        val job = coroutineContext
        val cap = when (wanted) {
            Stuff.PHOTO -> PHOTO_MAX_BYTES
            Stuff.PDF -> PDF_MAX_BYTES
            else -> FileIntake.MEDIA_MAX_BYTES
        }
        val folder = fresh()
        val copy = FileIntake.copyToWork(context, source.uri, cap, folder) { job.ensureActive() }
        if (copy.length() == 0L) throw ConversionError(tr("Ce fichier est vide."))
        val head = copy.inputStream().use { input -> ByteArray(FileKind.HEAD_SIZE).let { b -> b.copyOf(input.read(b).coerceAtLeast(0)) } }
        val kind = FileKind.detect(source.name, source.mime, head)
        val sniffed = FileKind.sniff(head)
        if (sniffed?.ext == "gif" || Stuff.of(kind, source.name) != wanted) throw ConversionError(tr("Ce n'est pas {0}.", wanted.one))
        val ext = if (wanted == Stuff.VIDEO || wanted == Stuff.SOUND) {
            FfmpegInput.refusal(head)?.let { throw ConversionError(it) }
            FfmpegInput.workExt(head, source.name)
        } else {
            sniffed?.ext ?: FfmpegArgs.safeExt(SafeNames.extensionOf(source.name))
        }
        val file = File(folder, "in.$ext")
        if (copy != file && !copy.renameTo(file)) throw IOException(tr("Impossible de préparer ce fichier."))
        return Piece(file, SafeNames.baseOf(source.name), index)
    }

    /** A new empty folder: each step writes in its own, so names never clash. */
    private fun fresh(): File = File(dir, "s${counter.incrementAndGet()}").apply { if (!mkdirs()) throw IOException(tr("Dossier de travail indisponible.")) }

    /** [made], renamed neutrally, in place of [old], whose folder goes. */
    private fun replace(old: Piece, made: File, name: String = old.name): Piece {
        val file = File(made.parentFile, "in.${made.extension}")
        if (made != file && !made.renameTo(file)) throw IOException(tr("Impossible de préparer ce fichier."))
        old.file.delete()
        return Piece(file, name, old.source)
    }

    // MARK: - One file

    private suspend fun apply(step: RecipeStep, piece: Piece, onProgress: (Float) -> Unit): List<Piece> {
        val file = piece.file
        return when (step) {
            is RecipeStep.Resize -> {
                val settings = ResizeSettings(side = step.side, crop = step.crop)
                one(piece, ResizeWork.run(file, file.name, null, settings, fresh()).file)
            }
            is RecipeStep.Wipe -> {
                val facts = runCatching { WipeWork.facts(ExifInterface(file.absolutePath)) }.getOrDefault(PhotoFacts())
                one(piece, WipeWork.clean(file, file.name, facts, step.scope.choices, fresh()).file)
            }
            is RecipeStep.Stamp -> one(piece, stamp(step, file, onProgress))
            is RecipeStep.Lighten -> lighten(step, file, onProgress)?.let { one(piece, it) } ?: listOf(piece)
            is RecipeStep.ConvertPhoto -> {
                // Already in that format: written again, it would only lose quality.
                if (file.extension == step.target.ext) return listOf(piece)
                val out = File(fresh(), "in.${step.target.ext}")
                val bitmap = Images.decode(file)
                try {
                    Images.encode(bitmap, step.target, Quality.HIGH.imageQuality, out)
                } finally {
                    bitmap.recycle()
                }
                one(piece, out)
            }
            is RecipeStep.ToPdf -> one(piece, assemble(listOf(file), onProgress))
            is RecipeStep.ToImages -> {
                val count = Images.pdfPageCount(file)
                if (count != null && count > Images.MAX_PDF_PAGES) throw ConversionError(tr("{0} pages au plus par PDF.", Images.MAX_PDF_PAGES))
                val made = Images.pdfToImages(file, step.target, Quality.HIGH.imageQuality, fresh(), piece.name) { done, total -> onProgress(done.toFloat() / total) }
                file.delete()
                made.map { Piece(it, it.nameWithoutExtension, piece.source) }
            }
            is RecipeStep.Speed -> {
                val info = probe(file)
                val (fps, rate) = SpeedProbe.tracks(context, Uri.fromFile(file))
                one(
                    piece,
                    ffmpeg("mp4", Target.MP4, info.seconds?.div(step.speed), onProgress) { out ->
                        SpeedPlan.args(root, file.absolutePath, out, step.speed, step.sound, info.sound, fps, rate)
                    },
                )
            }
            RecipeStep.Mute -> one(piece, ffmpeg(file.extension, Target.MP4, probe(file).seconds, onProgress) { MuteArgs.build(root, file.absolutePath, it) })
            is RecipeStep.ConvertVideo -> convert(piece, step.target, ConvertOptions(resolution = step.resolution), onProgress)
            is RecipeStep.ExtractSound -> {
                if (!probe(file).sound) throw ConversionError(tr("Cette vidéo n'a pas de son."))
                convert(piece, step.target, ConvertOptions(), onProgress)
            }
            is RecipeStep.ConvertSound -> if (file.extension == step.target.ext) listOf(piece) else convert(piece, step.target, ConvertOptions(), onProgress)
            is RecipeStep.MakeCollage -> error("Un collage réunit les fichiers.")
        }
    }

    private fun one(old: Piece, made: File): List<Piece> = listOf(replace(old, made))

    private suspend fun stamp(step: RecipeStep.Stamp, file: File, onProgress: (Float) -> Unit): File {
        val style = WatermarkStyle(text = step.text, withDate = step.withDate, opacity = step.strength.opacity, mode = step.mode).clamped()
        val label = Watermark.label(style, Watermark.today())
        if (file.extension == "pdf") {
            PDFBoxResourceLoader.init(context.applicationContext)
            return File(fresh(), "in.pdf").also { out ->
                WatermarkStamper.stampPdf(file, out, label, style) { done, total -> onProgress(done.toFloat() / total) }
            }
        }
        val ext = Watermark.photoExtension(file.name, null)
        return File(fresh(), "in.$ext").also { WatermarkStamper.stampPhoto(file, it, ext, label, style) }
    }

    /** The lighter file, or null when it would not be lighter. */
    private suspend fun lighten(step: RecipeStep.Lighten, file: File, onProgress: (Float) -> Unit): File? {
        val kind = FileKind.fromExtension(file.extension) ?: FileKind.OTHER
        val type = Media.of(kind, file.name)
        val uri = Uri.fromFile(file)
        val info = if (type == Media.VIDEO || type == Media.AUDIO) MediaProbe.read(context, uri, type) else MediaInfo()
        val item = CompressItem(local(file), type, info)
        return Compressor(context, engine(), fresh()) { p, _, _ -> if (p >= 0f) onProgress(p) }
            .shrinkFile(item, file, CompressSettings(level = step.level))
            .file
    }

    private suspend fun convert(piece: Piece, target: Target, options: ConvertOptions, onProgress: (Float) -> Unit): List<Piece> {
        val input = piece.file.absolutePath
        return one(piece, ffmpeg(target.ext, target, probe(piece.file).seconds, onProgress) { out -> FfmpegArgs.build(root, input, out, target, options) })
    }

    private suspend fun ffmpeg(ext: String, target: Target, seconds: Double?, onProgress: (Float) -> Unit, args: (String) -> List<String>): File {
        val out = File(fresh(), "in.$ext")
        media.run(args(out.absolutePath), out, target, seconds, onProgress)
        coroutineContext.ensureActive()
        return out
    }

    private class Track(val seconds: Double?, val sound: Boolean)

    /** Length and sound of a video or a sound; a file the phone cannot read is supposed to have sound, FFmpeg tells. */
    private fun probe(file: File): Track {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
            Track(ms?.div(1000.0), ms == null || retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
        } catch (e: RuntimeException) {
            Track(null, true)
        } finally {
            runCatching { retriever.release() }
        }
    }

    // MARK: - All the files

    /** Collages or one PDF from [pieces]; [onFail] gets the photo that cannot be read, or null when a whole group fails. */
    private suspend fun gather(
        step: RecipeStep,
        pieces: List<Piece>,
        title: String,
        onProgress: (Float) -> Unit,
        onFail: (Piece?, Throwable) -> Unit,
    ): List<Piece> {
        // A damaged photo is found first: it must not take the others down with it.
        val good = pieces.filterIndexed { i, piece ->
            coroutineContext.ensureActive()
            try {
                Images.decode(piece.file, CHECK_SIDE).recycle()
                true
            } catch (e: ConversionError) {
                onFail(piece, e)
                false
            } finally {
                onProgress(0.3f * (i + 1) / pieces.size)
            }
        }
        if (good.isEmpty()) return emptyList()
        if (step is RecipeStep.MakeCollage && good.size < Collage.MIN_PHOTOS) {
            onFail(null, ConversionError(tr("Il ne reste qu'une photo : il en faut au moins {0} pour un collage.", Collage.MIN_PHOTOS)))
            return emptyList()
        }
        val groups = RecipePlan.groups(good, if (step is RecipeStep.MakeCollage) Collage.MAX_PHOTOS else JoinPlan.MAX_PAGES)
        return groups.mapIndexedNotNull { g, group ->
            coroutineContext.ensureActive()
            fun inside(p: Float) = onProgress(0.3f + 0.7f * (g + p) / groups.size)
            try {
                val files = group.map { it.file }
                val made = if (step is RecipeStep.MakeCollage) collage(step, files, ::inside) else assemble(files, ::inside)
                files.forEach { it.delete() }
                // A photo alone keeps its name; several take the recipe's.
                val alone = good.singleOrNull()
                Piece(made, alone?.name ?: title, alone?.source ?: -1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onFail(null, e)
                null
            }
        }
    }

    private suspend fun collage(step: RecipeStep.MakeCollage, files: List<File>, onProgress: (Float) -> Unit): File {
        val photos = ArrayList<Bitmap>()
        try {
            files.forEachIndexed { i, file ->
                coroutineContext.ensureActive()
                photos += Images.decode(file, CollageController.MAX_SIDE)
                onProgress(0.7f * (i + 1) / files.size)
            }
            val options = CollageOptions(layout = step.layout, format = step.format)
            val picture = CollageRender.render(photos, photos.map(CollageRender::mainColor), options, Collage.OUTPUT_LONG_SIDE)
            val out = File(fresh(), "in.jpg")
            try {
                Images.encode(picture, Target.JPG, Quality.HIGH.imageQuality, out)
            } finally {
                picture.recycle()
            }
            return out
        } finally {
            photos.forEach { it.recycle() }
        }
    }

    /** One A4 page per photo, with the Assembleur's writer (it keeps the pages on disk, not in memory). */
    private suspend fun assemble(files: List<File>, onProgress: (Float) -> Unit): File {
        PDFBoxResourceLoader.init(context.applicationContext)
        val sources = files.map { JoinSource(local(it), pdf = false, work = it, pages = 1) }
        val pages = files.indices.map { JoinPage(it.toLong(), it, 0, A4_WIDTH, A4_HEIGHT) }
        val out = File(fresh(), "in.pdf")
        PdfAssembler(sources) { throw IOException(tr("Page illisible.")) }.use { it.write(pages, out) { n -> onProgress(n.toFloat() / files.size) } }
        return out
    }

    private fun local(file: File) = LocalFile(Uri.fromFile(file), file.name, file.length(), MimeTypes.resolve(null, file.name))

    companion object {
        private const val PHOTO_MAX_BYTES: Long = 64L * 1024 * 1024
        private const val PDF_MAX_BYTES: Long = 200L * 1024 * 1024
        private const val CHECK_SIDE = 64
        private const val A4_WIDTH = 595f
        private const val A4_HEIGHT = 842f

        /** Why something failed, for the user. */
        fun reason(e: Throwable): String = when (e) {
            is InvalidPasswordException -> tr("Protégé par un mot de passe.")
            is ConversionError, is FileTooLarge, is UnsupportedSource, is NotStrippable -> e.message ?: tr("Fichier illisible.")
            is SecurityException -> tr("Android a refusé l'accès à ce fichier.")
            is IOException -> tr("Lecture ou écriture impossible : vérifie l'espace libre.")
            is OutOfMemoryError -> tr("Pas assez de mémoire pour ce fichier.")
            else -> tr("Cette étape a échoué.")
        }
    }
}
