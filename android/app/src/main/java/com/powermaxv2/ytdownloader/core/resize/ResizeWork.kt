package com.powermaxv2.ytdownloader.core.resize

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.os.Build
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.convert.Images
import com.powermaxv2.ytdownloader.core.files.FileIntake
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.wipe.ExifWriter
import com.powermaxv2.ytdownloader.core.wipe.KeptExif
import com.powermaxv2.ytdownloader.core.wipe.MetaStrip
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

/** A resized copy, not saved yet: its [file], the size of the original ([from]) and its own ([dims]). */
class Resized(val file: File, val from: Dims, val dims: Dims, val overWeight: Boolean)

/** Resizes one photo already copied into a work dir. Shared by the Redimensionneur and the Recettes. */
object ResizeWork {
    /** Writes the resized [copy] (named after [name]) into [outDir]; [dims] = its upright size when already known. */
    suspend fun run(copy: File, name: String, dims: Dims?, settings: ResizeSettings, outDir: File): Resized {
        val job = coroutineContext
        val source = dims ?: dimsOf(copy) ?: throw ConversionError(tr("Gulp ne peut pas lire la taille de « {0} ».", name))
        val target = ResizePlan.target(source, settings)
        val box = ResizePlan.cropBox(source.width, source.height, settings.crop)
        // Decoded just big enough: the crop of the decoded picture must still be at least the target size.
        val scale = target.longest.toDouble() / max(1, max(box.width, box.height))
        val decodeSide = ResizePlan.decodeSide(source, scale)
        val kept = if (settings.keepExif) keptExif(copy) else null
        var bitmap = Images.decode(copy, decodeSide)
        try {
            bitmap = cropped(bitmap, settings.crop)
            job.ensureActive()
            val alpha = bitmap.hasAlpha() && hasTransparentPixel(bitmap)
            val format = ResizePlan.format(name, settings.format, alpha)
            if (format == OutFormat.JPEG && bitmap.hasAlpha()) bitmap = onWhite(bitmap)
            val exif = kept?.let(ExifWriter::build)
            var size = Dims(bitmap.width, bitmap.height)
            var overWeight = false
            val encoded: ByteArray = if (settings.mode == ResizeMode.WEIGHT) {
                val limit = ResizePlan.weightLimit(settings.weight, exif?.size ?: 0)
                // One scaled picture per size tried (the quality search encodes the same size several times).
                var cache: Pair<Dims, Bitmap>? = null
                fun at(side: Dims): Bitmap = cache?.takeIf { it.first == side }?.second ?: run {
                    cache?.second?.takeIf { it !== bitmap }?.recycle()
                    scaledTo(bitmap, side).also { cache = side to it }
                }
                try {
                    val (attempt, weight) = ResizePlan.fit(ResizePlan.scaled(size, target.longest), ResizePlan.lossy(format), limit) { attempt ->
                        job.ensureActive()
                        encode(at(attempt.dims), format, attempt.quality).size.toLong()
                    }
                    overWeight = weight > limit
                    size = attempt.dims
                    // The search ends on its best try, which may not be the last one encoded: write it again.
                    encode(at(attempt.dims), format, attempt.quality)
                } finally {
                    cache?.second?.takeIf { it !== bitmap }?.recycle()
                }
            } else {
                val scaled = scaledTo(bitmap, target)
                size = Dims(scaled.width, scaled.height)
                try {
                    encode(scaled, format, settings.quality.quality)
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
            }
            job.ensureActive()
            // Bitmap.compress writes no EXIF; the strip also drops any other block, and puts back what was kept.
            val bytes = runCatching { MetaStrip.strip(encoded, exif) }.getOrDefault(encoded)
            outDir.mkdirs()
            val out = FileIntake.uniqueFile(outDir, ResizePlan.outputName(name, size, format))
            out.writeBytes(bytes)
            return Resized(out, source, size, overWeight)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun dimsOf(file: File): Dims? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return upright(bounds.outWidth, bounds.outHeight, orientation)
    }

    /** The centred [crop] of [bitmap] (recycled when a new one is made). */
    private fun cropped(bitmap: Bitmap, crop: CropRatio): Bitmap {
        val box = ResizePlan.cropBox(bitmap.width, bitmap.height, crop)
        if (box.width == bitmap.width && box.height == bitmap.height) return bitmap
        val cut = Bitmap.createBitmap(bitmap, box.left, box.top, box.width, box.height)
        if (cut !== bitmap) bitmap.recycle()
        return cut
    }

    private fun scaledTo(bitmap: Bitmap, dims: Dims): Bitmap =
        if (dims.width == bitmap.width && dims.height == bitmap.height) bitmap else Bitmap.createScaledBitmap(bitmap, dims.width, dims.height, true)

    private fun encode(bitmap: Bitmap, format: OutFormat, quality: Int): ByteArray {
        val compress = when (format) {
            OutFormat.JPEG -> Bitmap.CompressFormat.JPEG
            OutFormat.PNG -> Bitmap.CompressFormat.PNG
            OutFormat.WEBP -> webp()
        }
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(compress, quality.coerceIn(0, 100), out)) throw ConversionError(tr("Impossible d'écrire la photo en {0}.", format.label))
        return out.toByteArray()
    }

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    /** Whether a pixel is really see-through (many PNGs carry an alpha channel that is opaque everywhere). */
    private fun hasTransparentPixel(bitmap: Bitmap): Boolean {
        val step = max(1, min(bitmap.width, bitmap.height) / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (Color.alpha(bitmap.getPixel(x, y)) < 250) return true
                x += step
            }
            y += step
        }
        return false
    }

    /** [bitmap] over white (recycled): JPG has no transparency. */
    private fun onWhite(bitmap: Bitmap): Bitmap {
        val copy = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(copy).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        bitmap.recycle()
        return copy
    }

    /** Date, phone, author and place of the original; the copy is upright, so its orientation is normal. */
    private fun keptExif(file: File): KeptExif? = runCatching {
        val exif = ExifInterface(file.absolutePath)
        fun text(tag: String) = exif.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() && it.any(Char::isLetterOrDigit) }
        val latLong = FloatArray(2)
        val gps = exif.getLatLong(latLong) && !(latLong[0] == 0f && latLong[1] == 0f)
        KeptExif(
            orientation = 1,
            make = text(ExifInterface.TAG_MAKE),
            model = text(ExifInterface.TAG_MODEL),
            artist = text(ExifInterface.TAG_ARTIST),
            copyright = text(ExifInterface.TAG_COPYRIGHT),
            dateTimeOriginal = text(ExifInterface.TAG_DATETIME_ORIGINAL) ?: text(ExifInterface.TAG_DATETIME),
            latitude = if (gps) latLong[0].toDouble() else null,
            longitude = if (gps) latLong[1].toDouble() else null,
        )
    }.getOrNull()

    fun upright(width: Int, height: Int, orientation: Int): Dims = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE,
        ExifInterface.ORIENTATION_TRANSVERSE,
        -> Dims(height, width)
        else -> Dims(width, height)
    }
}
