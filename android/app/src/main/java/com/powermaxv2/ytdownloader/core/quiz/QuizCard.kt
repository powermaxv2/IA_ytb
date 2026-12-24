package com.powermaxv2.ytdownloader.core.quiz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.powermaxv2.ytdownloader.R
import com.powermaxv2.ytdownloader.core.i18n.tr

/** Words of the ranking, the same on screen and on the shared picture. */
object QuizWords {
    fun points(n: Int): String = if (n > 1) tr("{0} points", n) else tr("{0} point", n)

    fun title(ranking: List<QuizRank>, total: Int): String {
        val winners = ranking.filter { it.rank == 1 }.map { it.player }
        return when {
            ranking.size == 1 -> ranking[0].player.let { tr("{0} sur {1}", it.right, total) }
            winners.size == ranking.size -> tr("Égalité parfaite !")
            winners.size == 1 -> tr("{0} l'emporte !", winners[0].name)
            else -> tr("{0} à égalité !", join(winners.map { it.name }))
        }
    }

    /** The gentle forfeit; null alone or when nobody is last. */
    fun forfeit(losers: List<QuizPlayer>): String? = when {
        losers.isEmpty() -> null
        losers.size == 1 -> tr("{0} paie sa tournée… de chips, de sirop ou de blagues, au choix.", losers[0].name)
        losers.size > 3 -> tr("Les derniers partagent la tournée… de chips, de sirop ou de blagues, au choix.")
        else -> tr("{0} partagent la tournée… de chips, de sirop ou de blagues, au choix.", join(losers.map { it.name }))
    }

    fun join(names: List<String>): String = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + tr(" et ") + names.last()
}

/**
 * The ranking as a picture to send: title, one row per player (width of the bar = score), the forfeit. Only the names
 * typed for the game and the scores: nothing of the discussion, not even its name. 1080 px wide.
 */
object QuizCard {
    val FILE_NAME = tr("Gulp-quiz-classement.png")
    private const val WIDTH = 1080
    private const val MARGIN = 72f
    private const val ROW = 124f
    private const val CREAM = 0xFFFBF1E7.toInt()
    private const val INK = 0xFF2A0F0A.toInt()
    private const val SOFT = 0xFF7A6058.toInt()
    private const val RED = 0xFFFF3B30.toInt()
    private const val ORANGE = 0xFFFF8A1F.toInt()
    private const val GOLD = 0xFFF0B940.toInt()

    fun draw(context: Context, game: QuizGame, colors: (Int) -> Int): Bitmap {
        val ranking = game.ranking
        val bold = runCatching { ResourcesCompat.getFont(context, R.font.bricolage_extrabold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        val plain = runCatching { ResourcesCompat.getFont(context, R.font.bricolage_semibold) }.getOrNull() ?: Typeface.DEFAULT
        val inner = WIDTH - 2 * MARGIN
        val forfeit = QuizWords.forfeit(game.losers)?.let { wrap(it, paint(plain, 38f, SOFT), inner) }.orEmpty()
        val height = (430f + ranking.size * ROW + (if (forfeit.isEmpty()) 0f else 30f + forfeit.size * 50f) + 130f).toInt()
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.drawColor(CREAM)

        val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, WIDTH.toFloat(), 0f, RED, ORANGE, Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, WIDTH.toFloat(), 340f, band)
        c.drawText(tr("Qui a écrit ça ?"), MARGIN, 130f, paint(plain, 46f, 0xE6FFFFFF.toInt()))
        val title = paint(bold, 92f, 0xFFFFFFFF.toInt())
        val headline = QuizWords.title(ranking, game.total)
        while (title.measureText(headline) > inner && title.textSize > 50f) title.textSize -= 2f
        c.drawText(fit(headline, title, inner), MARGIN, 245f, title)

        val top = ranking.maxOf { it.player.score }.coerceAtLeast(1)
        var y = 390f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((rank, player) in ranking) {
            val row = RectF(MARGIN, y, MARGIN + inner, y + ROW - 20f)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawRoundRect(row, 30f, 30f, fill)
            // The bar, clipped to the row's round corners.
            c.save()
            c.clipPath(Path().apply { addRoundRect(row, 30f, 30f, Path.Direction.CW) })
            fill.color = (colors(player.index) and 0xFFFFFF) or 0x38000000
            c.drawRect(row.left, row.top, row.left + inner * player.score / top, row.bottom, fill)
            c.restore()
            val mid = row.centerY()
            fill.color = if (rank == 1 && player.score > 0) GOLD else colors(player.index)
            c.drawCircle(row.left + 60f, mid, 34f, fill)
            val number = paint(bold, 40f, if (rank == 1 && player.score > 0) INK else 0xFFFFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
            c.drawText("$rank", row.left + 60f, mid + 14f, number)
            val points = paint(bold, 42f, INK)
            val score = QuizWords.points(player.score)
            val wide = points.measureText(score)
            c.drawText(score, row.right - 34f - wide, mid + 15f, points)
            val name = paint(bold, 48f, INK)
            c.drawText(fit(player.name, name, inner - 120f - 34f - wide - 30f), row.left + 120f, mid + 16f, name)
            y += ROW
        }
        if (forfeit.isNotEmpty()) {
            y += 54f
            val p = paint(plain, 38f, SOFT)
            forfeit.forEach {
                c.drawText(it, MARGIN, y, p)
                y += 50f
            }
        }
        c.drawText(tr("Fait avec Gulp"), MARGIN, height - 60f, paint(plain, 34f, SOFT))
        return bitmap
    }

    private fun paint(face: Typeface, size: Float, ink: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        color = ink
    }

    private fun fit(text: String, paint: TextPaint, width: Float): String = TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString()

    private fun wrap(text: String, paint: TextPaint, width: Float): List<String> {
        val lines = ArrayList<String>()
        var line = ""
        for (word in text.split(' ')) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && paint.measureText(longer) > width) {
                lines.add(line)
                line = word
            } else {
                line = longer
            }
        }
        return lines + line
    }
}
