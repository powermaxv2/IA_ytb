package com.powermaxv2.ytdownloader.ui.tools

import android.content.ContentResolver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.hub.NextTools
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What "Envoyer vers" needs: the tool on screen, and how to open another one with files. */
class SendTarget(val from: String?, val send: (toolId: String, files: List<SavedFile>) -> Unit) {
    companion object {
        /** Sends through [vm], from the tool [from]. */
        fun of(vm: MainViewModel, from: String) = SendTarget(from) { id, files -> vm.openToolWithFiles(id, files.map { it.uri }) }
    }
}

/** Provided by [ToolScaffold] and the downloads list; null (stateless previews) draws no "Envoyer vers". */
val LocalSendTarget = staticCompositionLocalOf<SendTarget?> { null }

/**
 * "Envoyer vers": up to three tools that make sense for the [files] just saved, opened with them in one touch.
 * Draws nothing when no tool fits, or when a file cannot be handed over (Android 9 and older may give a file:// path).
 */
@Composable
internal fun SendTo(files: List<SavedFile>, modifier: Modifier = Modifier) {
    val target = LocalSendTarget.current ?: return
    val next = remember(files, target.from) {
        if (files.any { it.uri.scheme != ContentResolver.SCHEME_CONTENT }) {
            emptyList()
        } else {
            NextTools.after(target.from, files.map { it.name }, files.map { it.mime })
        }
    }
    if (next.isEmpty()) return
    // One touch is enough: the first tile swallows the file, the others stop answering.
    var sent by remember(files) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BlockLabel(tr("Envoyer vers"), Modifier.padding(start = 4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            next.forEachIndexed { index, tool ->
                val info = ToolRegistry.find(tool.id)
                SendTile(
                    verb = tool.verb,
                    toolName = info?.name ?: tool.verb,
                    icon = info?.icon ?: Icons.Rounded.AutoAwesome,
                    index = index,
                    enabled = !sent,
                    modifier = Modifier.weight(1f),
                    onTouch = { sent = true },
                    onSend = { target.send(tool.id, files) },
                )
            }
        }
    }
}

/** A tool as a small tile: springs in, and its icon drops as if swallowed before the tool opens. */
@Composable
private fun SendTile(
    verb: String,
    toolName: String,
    icon: ImageVector,
    index: Int,
    enabled: Boolean,
    modifier: Modifier,
    onTouch: () -> Unit,
    onSend: () -> Unit,
) {
    val tokens = LocalTokens.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(tokens.fieldRadius)
    val enter = remember { Animatable(0f) }
    val swallow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        delay(420L + index * 90L)
        enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 320f))
    }
    Column(
        modifier
            .graphicsLayer {
                val p = enter.value
                alpha = p.coerceIn(0f, 1f)
                translationY = (1f - p) * -18.dp.toPx()
                scaleX = 0.8f + 0.2f * p
                scaleY = 0.8f + 0.2f * p
            }
            .bounceClick(enabled = enabled, pressedScale = 0.92f) {
                onTouch()
                scope.launch {
                    swallow.animateTo(1f, tween(220, easing = FastOutLinearInEasing))
                    onSend()
                }
            }
            .semantics(mergeDescendants = true) { contentDescription = tr("Envoyer vers {0}", toolName) }
            .clip(shape)
            .background(if (tokens.isLight) tokens.surface else tokens.surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = LocalAccent.current.start,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    val p = swallow.value
                    translationY = p * 26.dp.toPx()
                    scaleX = 1f - 0.8f * p
                    scaleY = 1f - 0.8f * p
                    alpha = 1f - p
                },
        )
        Text(
            if (terminal) verb.uppercase() else verb,
            color = Palette.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
