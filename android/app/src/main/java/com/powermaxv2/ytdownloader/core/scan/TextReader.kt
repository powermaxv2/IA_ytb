package com.powermaxv2.ytdownloader.core.scan

import java.io.Closeable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A page as one byte of grey per pixel (0 = black), the shape the text reader wants. */
class GrayPage(val width: Int, val height: Int, val pixels: ByteArray) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height)
    }

    /**
     * Evens out the light in place: each pixel is compared with the mean around it, so a phone's shadow over half of
     * the sheet no longer hides the words under it.
     */
    fun evenLight(): GrayPage {
        val half = max(4, max(width, height) / 32)
        // Sums of the rows under the window, one per column: far lighter than a whole integral image.
        val columns = IntArray(width)
        for (y in 0 until min(height, half)) addRow(columns, pixels, y, 1)
        val source = pixels.copyOf()
        for (y in 0 until height) {
            if (y + half < height) addRow(columns, source, y + half, 1)
            if (y - half - 1 >= 0) addRow(columns, source, y - half - 1, -1)
            val rows = min(height - 1, y + half) - max(0, y - half) + 1
            var sum = 0L
            for (x in 0 until min(width, half)) sum += columns[x]
            for (x in 0 until width) {
                if (x + half < width) sum += columns[x + half]
                if (x - half - 1 >= 0) sum -= columns[x - half - 1]
                val count = rows * (min(width - 1, x + half) - max(0, x - half) + 1)
                val mean = max(1f, sum.toFloat() / count)
                val i = y * width + x
                pixels[i] = ((source[i].toInt() and 0xFF) * PAPER / mean).roundToInt().coerceAtMost(255).toByte()
            }
        }
        return this
    }

    private fun addRow(columns: IntArray, from: ByteArray, y: Int, sign: Int) {
        val start = y * width
        for (x in 0 until width) columns[x] += sign * (from[start + x].toInt() and 0xFF)
    }

    private companion object {
        /** Grey the paper is brought to. */
        const val PAPER = 245f
    }
}

/** A word and where it is on its page: 0..1 from the top left corner. */
data class WordBox(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Words read on one line; [paragraph] numbers the paragraphs of the page. */
data class TextLine(val words: List<WordBox>, val paragraph: Int) {
    val text: String get() = words.joinToString(" ") { it.text }
}

/** What was read on one page. */
data class PageText(val lines: List<TextLine>) {
    /** One line per line of the page, an empty line between paragraphs. */
    val text: String = buildString {
        lines.forEachIndexed { i, line ->
            if (i > 0) append(if (line.paragraph != lines[i - 1].paragraph) "\n\n" else "\n")
            append(line.text)
        }
    }

    val words: List<WordBox> = lines.flatMap { it.words }

    companion object {
        val EMPTY = PageText(emptyList())
    }
}

class TextReadException(message: String) : Exception(message)

/** Reads the words of a page, on the phone. One instance reads one page at a time, off the main thread. */
interface TextReader : Closeable {
    /**
     * Blocking. [onProgress] gets 0..1; [cancelled] is asked often, and the reading then stops with null.
     * Throws [TextReadException] when the page cannot be read.
     */
    fun read(page: GrayPage, onProgress: (Float) -> Unit = {}, cancelled: () -> Boolean = { false }): PageText?
}
