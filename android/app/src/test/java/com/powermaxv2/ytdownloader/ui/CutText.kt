package com.powermaxv2.ytdownloader.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.TextLayoutResult
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.onRoot
import org.robolectric.RuntimeEnvironment

/** The smallest phone Gulp runs on, with the letters at their biggest usual size. To call before the content is set. */
internal fun smallPhoneBigLetters() {
    RuntimeEnvironment.setQualifiers("w320dp-h2600dp-xhdpi")
    RuntimeEnvironment.setFontScale(1.5f)
}

/** Texts of the screen that lose letters without saying so, except the [allowed] ones (long names that end in an ellipsis). */
internal fun ComposeContentTestRule.cutTexts(name: String, allowed: Set<String> = emptySet()): List<String> {
    onRoot().captureRoboImage("build/outputs/roborazzi/small_$name.png")
    return onAllNodes(SemanticsMatcher("has text") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
        val layouts = ArrayList<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        layouts.filter(::isCut).map { it.layoutInput.text.text }
    }.filter { it !in allowed }.map { "$name : $it" }
}

/**
 * Letters lost with nothing to show it: past the end of a line without an ellipsis, or a good part of a line under the bottom.
 * An ellipsis is fine, and so are the few pixels of a tight badge.
 */
private fun isCut(layout: TextLayoutResult): Boolean {
    val text = layout.multiParagraph
    val input = layout.layoutInput
    val ellipsis = layout.lineCount > 0 && layout.isLineEllipsized(layout.lineCount - 1)
    val oneLine = input.maxLines == 1 || !input.softWrap
    val wide = oneLine && !ellipsis && text.maxIntrinsicWidth > layout.size.width * 1.03f + 1
    val lost = text.didExceedMaxLines && !ellipsis
    val low = text.height - layout.size.height > text.height / layout.lineCount.coerceAtLeast(1) * 0.3f
    return wide || lost || low
}
