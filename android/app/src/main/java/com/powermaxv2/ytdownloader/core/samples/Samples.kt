package com.powermaxv2.ytdownloader.core.samples

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import androidx.core.content.FileProvider
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.io.File
import kotlin.math.sin

/** Little landscapes painted on the spot, so a tool can be tried without looking for a photo of one's own. */
object Samples {
    private const val WIDTH = 1200
    private const val HEIGHT = 900

    /** Sky top, sky bottom, sun, far hills, near hills: evening, morning, night, noon. */
    private val moods = listOf(
        intArrayOf(0xFF5B2A86.toInt(), 0xFFFF8A5B.toInt(), 0xFFFFE29A.toInt(), 0xFF8A3B72.toInt(), 0xFF3A1B4A.toInt()),
        intArrayOf(0xFF8FD3F4.toInt(), 0xFFFFF1C9.toInt(), 0xFFFFB347.toInt(), 0xFF7FB77E.toInt(), 0xFF2F6B4F.toInt()),
        intArrayOf(0xFF0B1433.toInt(), 0xFF35508C.toInt(), 0xFFF4F1DE.toInt(), 0xFF22315E.toInt(), 0xFF0A1024.toInt()),
        intArrayOf(0xFF2EA6DE.toInt(), 0xFFBDEBFF.toInt(), 0xFFFFF6B0.toInt(), 0xFFF2C36B.toInt(), 0xFFD98B3A.toInt()),
    )

    /** [count] example photos in Gulp's work folder (emptied at the next start). Blocking: call off the main thread. */
    fun photos(context: Context, count: Int): List<Uri> {
        val dir = WorkDir.create(context)
        return List(count) { i ->
            val file = File(dir, tr("Exemple {0}.jpg", i + 1))
            val bitmap = paint(i)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }

    internal fun paint(index: Int): Bitmap {
        val mood = moods[index % moods.size]
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.8f, mood[0], mood[1], Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.color = mood[2]
        canvas.drawCircle(w * (0.3f + 0.13f * (index % 4)), h * 0.36f, h * 0.11f, paint)
        paint.color = mood[3]
        canvas.drawPath(hills(h * 0.62f, h * 0.09f, 1.6f, index), paint)
        paint.color = mood[4]
        canvas.drawPath(hills(h * 0.78f, h * 0.06f, 2.3f, index + 2), paint)
        return bitmap
    }

    private fun hills(base: Float, height: Float, waves: Float, shift: Int): Path = Path().apply {
        moveTo(0f, HEIGHT.toFloat())
        for (x in 0..WIDTH step 20) {
            val t = x / WIDTH.toFloat()
            lineTo(x.toFloat(), base + height * sin((t * waves + shift * 0.37f) * 2 * Math.PI).toFloat())
        }
        lineTo(WIDTH.toFloat(), HEIGHT.toFloat())
        close()
    }
}
