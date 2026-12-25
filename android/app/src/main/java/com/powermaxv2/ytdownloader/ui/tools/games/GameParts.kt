package com.powermaxv2.ytdownloader.ui.tools.games

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard

// Shared pieces of the "Jeux" category (Échecs, Fléchettes, Jeux de lettres, Scores et dés).

/** A card of a game tool: comes in with the cascade and grows smoothly with what it holds. */
@Composable
internal fun GameCard(index: Int, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .staggeredEntrance(index, baseDelay = 50)
            .toolCard()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 420f))
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** A player's name, edited in place. */
@Composable
internal fun NameField(name: String, placeholder: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, max: Int = 14) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    Box(
        modifier
            .clip(shape)
            .background(if (skin == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        if (name.isEmpty()) Text(placeholder, color = Palette.TextTertiary, fontSize = 15.sp, maxLines = 1)
        BasicTextField(
            value = name,
            onValueChange = { onChange(it.replace(Regex("[\\t\\n]"), " ").take(max)) },
            singleLine = true,
            textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = LocalTokens.current.body),
            cursorBrush = SolidColor(LocalAccent.current.start),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The name shown for player [index] when none was typed. */
internal fun playerName(name: String, index: Int): String = name.trim().ifEmpty { tr("Joueur {0}", index + 1) }
