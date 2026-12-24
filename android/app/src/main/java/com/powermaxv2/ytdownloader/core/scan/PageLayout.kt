package com.powermaxv2.ytdownloader.core.scan

/** Puts the words Tesseract found (its TSV output) back into lines and paragraphs. Pure, unit tested. */
object PageLayout {
    /** Below this confidence (0..100) a word is a guess on a stain or a drawing. */
    private const val MIN_CONFIDENCE = 30f

    /** Marks without a letter or a digit are often table rules or dust: they must be surer than words. */
    private const val MIN_CONFIDENCE_MARK = 70f

    private const val WORD_LEVEL = "5"
    private const val COLUMNS = 12

    /**
     * [tsv]: level, page, block, paragraph, line, word, left, top, width, height, confidence, text. Rows that make no
     * sense are skipped; the boxes are brought to 0..1 for a page of [width] × [height] pixels.
     */
    fun parse(tsv: String, width: Int, height: Int): PageText {
        val lines = ArrayList<TextLine>()
        var words = ArrayList<WordBox>()
        var line: List<String>? = null
        var paragraph = -1
        var lastParagraph: List<String>? = null

        fun flush() {
            if (words.isEmpty()) return
            val key = line?.take(2)
            if (key != lastParagraph) paragraph++
            lastParagraph = key
            lines += TextLine(words, paragraph)
            words = ArrayList()
        }

        for (row in tsv.lineSequence()) {
            val cells = row.split('\t', limit = COLUMNS)
            if (cells.size < COLUMNS || cells[0] != WORD_LEVEL) continue
            val key = cells.subList(2, 5)
            if (key != line) {
                flush()
                line = key
            }
            word(cells, width, height)?.let { words.add(it) }
        }
        flush()
        return PageText(lines)
    }

    private fun word(cells: List<String>, width: Int, height: Int): WordBox? {
        val text = cells[11].trim()
        val confidence = cells[10].toFloatOrNull() ?: return null
        val least = if (text.any { it.isLetterOrDigit() }) MIN_CONFIDENCE else MIN_CONFIDENCE_MARK
        if (text.isEmpty() || confidence < least) return null
        val x = cells[6].toIntOrNull() ?: return null
        val y = cells[7].toIntOrNull() ?: return null
        val w = cells[8].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val h = cells[9].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return WordBox(
            text,
            (x.toFloat() / width).coerceIn(0f, 1f),
            (y.toFloat() / height).coerceIn(0f, 1f),
            ((x + w).toFloat() / width).coerceIn(0f, 1f),
            ((y + h).toFloat() / height).coerceIn(0f, 1f),
        ).takeIf { it.right > it.left && it.bottom > it.top }
    }
}
