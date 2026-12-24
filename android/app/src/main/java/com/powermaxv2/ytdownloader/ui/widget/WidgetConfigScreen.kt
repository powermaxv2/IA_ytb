package com.powermaxv2.ytdownloader.ui.widget

import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.entry.QuickTool
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.widget.ToolsWidget
import com.powermaxv2.ytdownloader.core.widget.WidgetPlan
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard

private val PREVIEW_HEIGHT = 92.dp

/** Setup of the "Outils Gulp" widget: the real widget with the chosen [tools], and the tools to pick from. */
@Composable
fun WidgetConfigScreen(tools: List<QuickTool>, onToggle: (QuickTool) -> Unit, onDone: () -> Unit) {
    val insets = WindowInsets.systemBars.asPaddingValues()
    ToolScaffold(
        title = tr("Ton widget"),
        command = "widget",
        subtitle = tr("Choisis jusqu'à {0} outils, dans l'ordre où tu les veux.", WidgetPlan.MAX_TOOLS),
        onHome = null,
        contentPadding = PaddingValues(top = insets.calculateTopPadding() + 16.dp, bottom = insets.calculateBottomPadding() + 32.dp),
    ) {
        BlockLabel(tr("Aperçu"), Modifier.padding(start = 4.dp).staggeredEntrance(0, baseDelay = 40))
        // The widget itself (same RemoteViews), its buttons asleep; the list below already says what it holds.
        AndroidView(
            factory = { FrameLayout(it) },
            update = { frame ->
                val density = frame.resources.displayMetrics
                val width = density.widthPixels / density.density - 32f
                val views = ToolsWidget.render(frame.context, WidgetPlan.of(tools, width, PREVIEW_HEIGHT.value), live = false)
                frame.removeAllViews()
                frame.addView(views.apply(frame.context, frame))
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(PREVIEW_HEIGHT)
                .staggeredEntrance(1, baseDelay = 40)
                .clearAndSetSemantics {},
        )
        val full = tools.size >= WidgetPlan.MAX_TOOLS
        Hint(
            if (full) tr("C'est complet : retire un outil pour en mettre un autre.") else tr("Un widget réduit montre les premiers. Étire-le pour voir les autres."),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
        QuickTool.entries.chunked(2).forEachIndexed { i, pair ->
            Row(Modifier.fillMaxWidth().staggeredEntrance(2 + i, baseDelay = 40), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { tool -> ToolChoice(tool, tools.indexOf(tool), full, Modifier.weight(1f)) { onToggle(tool) } }
            }
        }
        MainButton(tr("C'est bon"), icon = Icons.Rounded.Check, onClick = onDone)
    }
}

/** One tool: [place] in the widget (0-based), or -1; faded when the widget is [full] without it. */
@Composable
private fun ToolChoice(tool: QuickTool, place: Int, full: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val chosen = place >= 0
    val shape = RoundedCornerShape(LocalTokens.current.cardRadius)
    val fade by animateFloatAsState(if (full && !chosen) 0.45f else 1f, spring(stiffness = 400f), label = "fade")
    val name = stringResource(tool.label)
    Row(
        modifier
            .graphicsLayer { alpha = fade }
            .bounceClick(onClick = onClick)
            .semantics {
                selected = chosen
                stateDescription = if (chosen) tr("Place {0} dans le widget", place + 1) else tr("Pas dans le widget")
            }
            .toolCard()
            .then(if (chosen) Modifier.border(1.5.dp, accent.start, shape) else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(tool.icon),
            contentDescription = null,
            tint = if (chosen) accent.start else Palette.TextSecondary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (terminal) name.uppercase() else name,
                color = Palette.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedContent(
            targetState = place,
            transitionSpec = { (scaleIn(spring(dampingRatio = 0.45f, stiffness = 500f)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
            label = "place",
        ) { shown ->
            if (shown >= 0) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(accent.start), contentAlignment = Alignment.Center) {
                    Text("${shown + 1}", color = Palette.OnAccent, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Spacer(Modifier.size(22.dp))
            }
        }
    }
}
