package com.powermaxv2.ytdownloader.ui.tools.history

import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.FitText
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.history.HistoryEntry
import com.powermaxv2.ytdownloader.core.history.HistoryKind
import com.powermaxv2.ytdownloader.core.history.SavingsFacts
import com.powermaxv2.ytdownloader.core.history.SavingsState
import com.powermaxv2.ytdownloader.core.history.toSavedFile
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.SuccessBurst
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.tools.SendTo
import com.powermaxv2.ytdownloader.ui.tools.cleaner.CountingBytes
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import java.text.SimpleDateFormat
import java.util.Date

// Pieces of "Le ventre de Gulp": the counter with its milestones, the milestone card, the search field, the rows.

internal fun toolName(id: String): String = ToolRegistry.find(id)?.name ?: "Gulp"

private fun icon(kind: HistoryKind): ImageVector = when (kind) {
    HistoryKind.PHOTO -> Icons.Rounded.Image
    HistoryKind.VIDEO -> Icons.Rounded.Movie
    HistoryKind.SOUND -> Icons.Rounded.Audiotrack
    HistoryKind.PDF -> Icons.Rounded.PictureAsPdf
    HistoryKind.OTHER -> Icons.Rounded.Description
}

// MARK: - Counter

/** "1,2 Go avalés", what was really freed, and the way to the next milestone. */
@Composable
internal fun SavingsBlock(savings: SavingsState, onShareCard: () -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val accent = LocalAccent.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (savings.swallowed == 0L) {
            Text(
                if (terminal) tr("0 MO AVALÉ") else tr("0 Mo avalé"),
                color = Palette.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
            )
            Caption(tr("Compresse, redimensionne ou fais le ménage : Gulp compte le poids gagné, et il grossit."))
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            CountingBytes(savings.swallowed, accent.start, 34.sp)
            Text(
                if (terminal) tr(" AVALÉS") else tr(" avalés"),
                color = Palette.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = LocalTokens.current.display,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Caption(
            if (savings.freed > 0) {
                tr("C'est le poids gagné. {0} vraiment libérés par des suppressions.", Fmt.bytes(savings.freed.toDouble()))
            } else {
                tr("C'est le poids gagné sur tes copies. La place se libère quand tu supprimes les originaux.")
            },
        )
        Spacer(Modifier.height(14.dp))
        MilestoneBar(savings)
        Spacer(Modifier.height(8.dp))
        Text(
            SavingsFacts.nextLabel(savings.swallowed),
            color = Palette.TextPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (savings.level > 0 && savings.celebrate == 0) {
            Spacer(Modifier.height(12.dp))
            SideButton(tr("Partager ma carte {0}", SavingsFacts.milestoneLabel(savings.level)), Icons.Rounded.Share, Modifier.fillMaxWidth(), onClick = onShareCard)
        }
    }
}

@Composable
private fun Caption(text: String) {
    Spacer(Modifier.height(4.dp))
    Text(
        if (LocalSkin.current == Skin.TERMINAL) "# $text" else text,
        color = Palette.TextSecondary,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        textAlign = TextAlign.Center,
    )
}

/** Six cells, one per milestone: the passed ones full, the current one filling. */
@Composable
private fun MilestoneBar(savings: SavingsState) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val track = Palette.TextPrimary.copy(alpha = 0.09f)
    val target = savings.level + if (SavingsFacts.next(savings.swallowed) == null) 0f else SavingsFacts.progress(savings.swallowed)
    val grown = remember { Animatable(0f) }
    LaunchedEffect(target) { grown.animateTo(target, spring(dampingRatio = 0.8f, stiffness = 60f)) }
    val count = SavingsFacts.MILESTONES.size
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(12.dp),
        ) {
            val gap = 5.dp.toPx()
            val cell = (size.width - gap * (count - 1)) / count
            val corner = CornerRadius(if (terminal) 0f else size.height / 2)
            val fill = Brush.horizontalGradient(listOf(accent.start, accent.end), endX = size.width)
            for (i in 0 until count) {
                val x = i * (cell + gap)
                drawRoundRect(track, Offset(x, 0f), Size(cell, size.height), corner)
                val part = (grown.value - i).coerceIn(0f, 1f)
                if (part > 0f) {
                    val w = if (terminal) cell * part else maxOf(size.height, cell * part)
                    drawRoundRect(fill, Offset(x, 0f), Size(w, size.height), corner)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            for (level in 1..count) {
                FitText(
                    SavingsFacts.milestoneLabel(level),
                    color = if (level <= savings.level) accent.start else Palette.TextTertiary,
                    fontSize = 10.5.sp,
                    fontWeight = if (level <= savings.level) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 3.dp),
                )
            }
        }
    }
}

/** A milestone was just passed: the big figure bounces in under a burst, with the card to share. */
@Composable
internal fun MilestoneReached(level: Int, onShare: () -> Unit, onClose: () -> Unit) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    val pop = remember(level) { Animatable(0f) }
    LaunchedEffect(level) { pop.animateTo(1f, spring(dampingRatio = 0.38f, stiffness = 220f)) }
    Box(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .background(accent.start.copy(alpha = 0.08f)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (terminal) tr("PALIER PASSÉ") else tr("Palier passé"), color = Palette.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Box(contentAlignment = Alignment.Center) {
                SuccessBurst(play = true, color = accent.start, modifier = Modifier.size(110.dp))
                Text(
                    SavingsFacts.milestoneLabel(level).let { if (terminal) it.uppercase() else it },
                    color = accent.start,
                    fontSize = 58.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalTokens.current.display,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        val p = pop.value
                        scaleX = 0.4f + 0.6f * p
                        scaleY = 0.4f + 0.6f * p
                        alpha = p.coerceIn(0f, 1f)
                    },
                )
            }
            Text(tr("Gulp a grossi. Montre-le !"), color = Palette.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            MainButton(tr("Partager la carte"), icon = Icons.Rounded.Share, onClick = onShare)
        }
        RoundIcon(Icons.Rounded.Close, tr("Fermer"), Modifier.align(Alignment.TopEnd), onClose)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(48.dp)
            .bounceClick(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(20.dp))
    }
}

// MARK: - Search

@Composable
internal fun HistorySearchField(text: String, onText: (String) -> Unit) {
    val tokens = LocalTokens.current
    val shape = RoundedCornerShape(tokens.fieldRadius)
    val focus = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(if (tokens.isLight) tokens.surface else tokens.surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = text,
            onValueChange = { onText(it.take(80)) },
            singleLine = true,
            textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontFamily = tokens.body),
            cursorBrush = SolidColor(LocalAccent.current.start),
            interactionSource = interaction,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = tr("Chercher dans le ventre") },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(tr("Un nom, un outil…"), color = Palette.TextTertiary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (text.isNotEmpty()) RoundIcon(Icons.Rounded.Close, tr("Effacer la recherche")) { onText("") } else Spacer(Modifier.width(14.dp))
    }
}

// MARK: - Rows

/** One file: its picture, where it comes from; a touch unfolds what can be done with it. */
@Composable
internal fun HistoryRow(
    entry: HistoryEntry,
    open: Boolean,
    actions: HistoryActions,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Checked when the row comes on screen, off the main thread; assumed there until then.
    val exists by produceState(true, entry.id, open) { value = actions.exists(entry) }
    val terminal = LocalSkin.current == Skin.TERMINAL
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "chevron")
    Column(
        modifier
            .fillMaxWidth()
            .toolCard(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.98f, onClick = onToggle)
                .semantics { stateDescription = if (open) tr("Déplié") else tr("Replié") }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumb(entry, exists)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    color = if (exists) Palette.TextPrimary else Palette.TextTertiary,
                    fontSize = 14.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val time = remember(entry.date) { SimpleDateFormat("HH:mm", Lang.locale).format(Date(entry.date)) }
                val from = entry.tool?.let(::toolName)
                val line = listOfNotNull(time, Fmt.bytes(entry.size.toDouble()), from).joinToString(" · ")
                Text(
                    if (terminal) "# $line" else line,
                    color = Palette.TextSecondary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!exists) Text(tr("Introuvable : supprimé ou déplacé"), color = Palette.Danger, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = Palette.TextTertiary,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = turn },
            )
        }
        AnimatedVisibility(
            open,
            enter = expandVertically(spring(dampingRatio = 0.75f, stiffness = 320f)) + fadeIn(tween(200, delayMillis = 60)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(120)),
        ) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (exists) {
                        RowAction(Icons.AutoMirrored.Rounded.OpenInNew, tr("Ouvrir"), Modifier.weight(1f)) { actions.onOpen(entry) }
                        RowAction(Icons.Rounded.Share, tr("Partager"), Modifier.weight(1f)) { actions.onShare(entry) }
                    }
                    if (entry.tool != null && entry.tool != ToolRegistry.HISTORY && ToolRegistry.find(entry.tool) != null) {
                        RowAction(Icons.Rounded.Refresh, tr("Refaire"), Modifier.weight(1f), tr("Refaire pareil avec {0}", toolName(entry.tool))) {
                            actions.onRedo(entry)
                        }
                    }
                    RowAction(Icons.Rounded.DeleteOutline, tr("Oublier"), Modifier.weight(1f), tr("Retirer de l'historique")) { actions.onForget(entry) }
                }
                if (exists) SendTo(remember(entry) { listOf(entry.toSavedFile()) })
            }
        }
    }
}

@Composable
private fun RowAction(icon: ImageVector, label: String, modifier: Modifier, description: String = label, onClick: () -> Unit) {
    val tokens = LocalTokens.current
    val shape = RoundedCornerShape(tokens.fieldRadius)
    Column(
        modifier
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clip(shape)
            .background(tokens.surface2)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
        FitText(label, color = Palette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** The file's picture (first frame of a video), or the sign of its kind. */
@Composable
private fun Thumb(entry: HistoryEntry, exists: Boolean) {
    val kind = entry.kind
    val terminal = LocalSkin.current == Skin.TERMINAL
    val accent = LocalAccent.current.start
    val shape = RoundedCornerShape(if (terminal) LocalTokens.current.cardRadius else 14.dp)
    val tint = if (terminal) accent else kindColor(kind)
    var drawn by remember(entry.uri) { mutableStateOf(false) }
    Box(
        Modifier
            .size(56.dp)
            .clip(shape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!drawn || !exists) {
            Icon(
                if (exists) icon(kind) else Icons.Rounded.LinkOff,
                contentDescription = null,
                tint = if (exists) tint else Palette.TextTertiary,
                modifier = Modifier.size(26.dp),
            )
        }
        if (exists && (kind == HistoryKind.PHOTO || kind == HistoryKind.VIDEO)) {
            val context = LocalContext.current
            val request = remember(entry.uri) {
                ImageRequest.Builder(context)
                    .data(entry.uri)
                    .apply { if (kind == HistoryKind.VIDEO) decoderFactory(VideoFrameDecoder.Factory()).videoFrameMillis(500) }
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { drawn = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** "3 fichiers oubliés · Annuler", at the bottom of the screen for a few seconds. */
@Composable
internal fun UndoBar(text: String, onUndo: () -> Unit) {
    val tokens = LocalTokens.current
    Row(
        Modifier
            .clip(RoundedCornerShape(tokens.buttonRadius))
            .background(tokens.toastBackground)
            .border(1.dp, tokens.toastText.copy(alpha = 0.14f), RoundedCornerShape(tokens.buttonRadius))
            .padding(start = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = tokens.toastText, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Box(
            Modifier
                .height(52.dp)
                .bounceClick(onClick = onUndo)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Annuler"), color = if (tokens.isLight) Color(0xFFFFB27A) else LocalAccent.current.start, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
