package com.powermaxv2.ytdownloader.core.rewind

import android.graphics.Bitmap
import android.graphics.Canvas
import com.powermaxv2.ytdownloader.core.convert.ConversionError
import com.powermaxv2.ytdownloader.core.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

/** Turns scenes into pictures on disk: every frame of the video (FFmpeg joins them), or one still. */
object RewindVideo {
    /** Room the frames, the video and its copy take, at most. */
    const val SPACE_NEEDED = 600L * 1024 * 1024

    /**
     * Draws every frame of [scenes] into [dir] as [RewindPlan.frameName], a few at a time ([painter] is called once
     * per worker), and tells how far it is (0..1). Cancellable between two frames.
     */
    suspend fun renderFrames(scenes: List<RewindScene>, dir: File, painter: () -> RewindPainter, onProgress: (Float) -> Unit) {
        val total = RewindPlan.totalFrames(scenes)
        val next = AtomicInteger(0)
        val done = AtomicInteger(0)
        val workers = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, MAX_WORKERS)
        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.Default) {
                    val own = painter()
                    val bitmap = Bitmap.createBitmap(RewindPlan.WIDTH, RewindPlan.HEIGHT, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        while (true) {
                            ensureActive()
                            val frame = next.getAndIncrement()
                            if (frame >= total) break
                            val (scene, t) = RewindPlan.at(scenes, frame)
                            own.draw(canvas, scene, t, RewindPlan.WIDTH.toFloat(), RewindPlan.HEIGHT.toFloat())
                            write(bitmap, File(dir, RewindPlan.frameName(frame)), Bitmap.CompressFormat.JPEG, 92)
                            val n = done.incrementAndGet()
                            if (n % 6 == 0) onProgress(n.toFloat() / total)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    /** [scene] once everything has landed, as a PNG: 1080 × 1920, or 1080 × 1080 when [square]. */
    suspend fun renderStill(scene: RewindScene, out: File, painter: RewindPainter, square: Boolean = false) = withContext(Dispatchers.Default) {
        val bitmap = Bitmap.createBitmap(STILL_WIDTH, if (square) STILL_WIDTH else STILL_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            if (square) {
                painter.square(Canvas(bitmap), scene, STILL_WIDTH.toFloat())
            } else {
                painter.draw(Canvas(bitmap), scene, RewindScene.POSE, STILL_WIDTH.toFloat(), STILL_HEIGHT.toFloat())
            }
            write(bitmap, out, Bitmap.CompressFormat.PNG, 100)
        } finally {
            bitmap.recycle()
        }
    }

    private fun write(bitmap: Bitmap, file: File, format: Bitmap.CompressFormat, quality: Int) {
        val written = FileOutputStream(file).use { bitmap.compress(format, quality, it) }
        if (!written) throw ConversionError(tr("Impossible d'écrire les images : vérifie l'espace libre."))
    }

    private const val MAX_WORKERS = 3
    private const val STILL_WIDTH = 1_080
    private const val STILL_HEIGHT = 1_920
}
