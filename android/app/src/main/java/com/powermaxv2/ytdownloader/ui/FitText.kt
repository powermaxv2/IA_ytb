package com.powermaxv2.ytdownloader.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import kotlin.math.floor

/** The smallest a label may get, against its normal size; below that it ends in an ellipsis. */
private const val SMALLEST = 0.62f

/**
 * A label on one line that gets smaller when its place is too narrow (small phone, big letters), so that it keeps all its
 * letters. Where there is room, it is a plain Text and costs nothing more.
 */
@Composable
internal fun FitText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
) {
    val fontScale = LocalDensity.current.fontScale
    var ratio by remember(text, fontSize, fontWeight, fontScale) { mutableFloatStateOf(1f) }
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = fontSize * ratio,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = if (letterSpacing == TextUnit.Unspecified) letterSpacing else letterSpacing * ratio,
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            val room = layout.layoutInput.constraints.maxWidth
            val wanted = layout.multiParagraph.maxIntrinsicWidth
            if (layout.layoutInput.constraints.hasBoundedWidth && room > 0 && wanted > room && ratio > SMALLEST) {
                // Rounded down: a size never comes back up, so this settles in one or two passes.
                ratio = (floor(ratio * room / wanted * 100f) / 100f).coerceIn(SMALLEST, ratio - 0.01f)
            }
        },
    )
}
