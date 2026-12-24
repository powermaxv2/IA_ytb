package com.powermaxv2.ytdownloader.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.powermaxv2.ytdownloader.core.AudioFormat
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.InstagramMedia
import com.powermaxv2.ytdownloader.core.InstagramPost
import com.powermaxv2.ytdownloader.core.Links
import com.powermaxv2.ytdownloader.core.MediaMode
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.PlaylistEntry
import com.powermaxv2.ytdownloader.core.PlaylistInfo
import com.powermaxv2.ytdownloader.core.PlaylistQuality
import com.powermaxv2.ytdownloader.core.VideoContainer
import com.powermaxv2.ytdownloader.core.VideoInfo
import com.powermaxv2.ytdownloader.core.i18n.tr

internal fun modeIcon(mode: MediaMode) = if (mode == MediaMode.VIDEO) Icons.Rounded.Movie else Icons.Rounded.MusicNote

@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context).data(url).crossfade(350).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

/** Card holding an analysis result. */
@Composable
internal fun Modifier.resultCard(): Modifier = this
    .fillMaxWidth()
    .panel()
    .padding(16.dp)

// MARK: - Playlists and carousels of videos

@Composable
fun PlaylistCard(playlist: PlaylistInfo, vm: MainViewModel) {
    val gate = LocalDownloadGate.current
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    val available = remember(playlist) { playlist.entries.filterNot { it.isUnavailable } }
    var selected by remember(playlist) { mutableStateOf(available.map { it.id }.toSet()) }
    var mode by remember(playlist) { mutableStateOf(MediaMode.VIDEO) }
    var quality by remember(playlist) { mutableStateOf(PlaylistQuality.ladder.first()) }
    var container by remember(playlist) { mutableStateOf(settings.container) }
    var audioFormat by remember(playlist) { mutableStateOf(settings.audioFormat) }
    var expanded by remember(playlist) { mutableStateOf(false) }
    val preview = 40

    Column(
        Modifier
            .resultCard()
            .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 300f)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.VideoLibrary, size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(playlist.title, color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(tr("{0} vidéos", playlist.entries.size), playlist.uploader).joinToString(" · "),
                    color = Palette.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SegmentedControl(MediaMode.entries, mode, { it.title }, ::modeIcon, { mode = it })
        AnimatedContent(targetState = mode, label = "playlistMode") { current ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current == MediaMode.VIDEO) {
                    SectionTitle(tr("Qualité maximale"))
                    ChoiceChips(PlaylistQuality.ladder, quality, { it.title }, { quality = it })
                    SectionTitle(tr("Format"), Modifier.padding(top = 4.dp))
                    ChoiceChips(VideoContainer.entries, container, { it.title }, { container = it })
                } else {
                    SectionTitle(tr("Format audio"))
                    ChoiceChips(AudioFormat.entries, audioFormat, { "${it.title} · ${it.badge}" }, { audioFormat = it })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr("{0} / {1} sélectionnées", selected.size, available.size),
                color = Palette.TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            val all = selected.size == available.size
            TonalButton(if (all) tr("Aucune") else tr("Toutes"), null, compact = true) {
                selected = if (all) emptySet() else available.map { it.id }.toSet()
            }
        }
        val shown = if (expanded) playlist.entries else playlist.entries.take(preview)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEachIndexed { index, entry ->
                PlaylistRow(
                    entry = entry,
                    checked = entry.id in selected,
                    modifier = Modifier.staggeredEntrance(index, key = playlist.id),
                ) {
                    if (!entry.isUnavailable) selected = if (entry.id in selected) selected - entry.id else selected + entry.id
                }
            }
        }
        if (!expanded && playlist.entries.size > preview) {
            TonalButton(tr("Afficher les {0} autres", playlist.entries.size - preview), Icons.Rounded.ExpandMore, Modifier.fillMaxWidth()) {
                expanded = true
            }
        }
        val count = selected.size
        val what = when {
            mode == MediaMode.AUDIO -> if (count > 1) tr("pistes audio") else tr("piste audio")
            count > 1 -> tr("vidéos")
            else -> tr("vidéo")
        }
        PrimaryButton(
            tr("Télécharger {0} {1}", count, what),
            Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Download,
            subtitle = if (mode == MediaMode.VIDEO) "${quality.summaryLabel} · ${container.title}" else "Audio · ${audioFormat.title}",
            enabled = count > 0,
        ) {
            gate {
                vm.downloadPlaylist(playlist, playlist.entries.filter { it.id in selected }, mode, quality, container, audioFormat)
            }
        }
    }
}

@Composable
private fun PlaylistRow(entry: PlaylistEntry, checked: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val background by animateColorAsState(
        if (checked) LocalAccent.current.tint(0.10f) else Color.Transparent, label = "rowBg",
    )
    Row(
        modifier
            .bounceClick(enabled = !entry.isUnavailable, pressedScale = 0.98f, onClick = onToggle)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .graphicsLayer { alpha = if (entry.isUnavailable) 0.4f else 1f }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AnimatedCheckbox(checked && !entry.isUnavailable)
        Box(
            Modifier
                .width(96.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Palette.Surface2),
        ) {
            RemoteImage(entry.thumbnail, Modifier.fillMaxSize())
            entry.duration?.let {
                Text(
                    Fmt.duration(it),
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            entry.title,
            color = Palette.TextPrimary,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

// MARK: - Instagram photos / carousels

@Composable
fun PhotosCard(post: InstagramPost, vm: MainViewModel) {
    val gate = LocalDownloadGate.current
    var selected by remember(post) { mutableStateOf(post.items.indices.toSet()) }

    Column(Modifier.resultCard(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .panel(RoundedCornerShape(15.dp), Palette.Surface2),
                contentAlignment = Alignment.Center,
            ) {
                PlatformGlyph(Platform.INSTAGRAM, Modifier.size(28.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    post.owner?.let { "@$it" } ?: "Instagram",
                    color = Palette.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(countLabel(post.photoCount, post.videoCount), color = Palette.TextSecondary, fontSize = 13.sp)
            }
            if (post.items.size > 1) {
                val all = selected.size == post.items.size
                TonalButton(if (all) tr("Aucun") else tr("Tout"), null, compact = true) {
                    selected = if (all) emptySet() else post.items.indices.toSet()
                }
            }
        }
        post.caption?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        TileGrid(post.items, columns = 3, equalHeight = false) { index, media, cell ->
            MediaThumb(
                media = media,
                selected = index in selected,
                modifier = cell
                    .aspectRatio(1f)
                    .staggeredEntrance(index, key = post.shortcode),
            ) {
                selected = if (index in selected) selected - index else selected + index
            }
        }
        val chosen = post.items.filterIndexed { index, _ -> index in selected }
        PrimaryButton(
            if (chosen.size > 1) tr("Télécharger {0} éléments", chosen.size) else tr("Télécharger"),
            Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Download,
            subtitle = if (chosen.isEmpty()) tr("Touchez les images à garder") else countLabel(chosen.count { !it.isVideo }, chosen.count { it.isVideo }),
            enabled = chosen.isNotEmpty(),
        ) {
            gate { vm.downloadPhotos(post, selected.toList()) }
        }
    }
}

private fun countLabel(photos: Int, videos: Int): String = listOfNotNull(
    photos.takeIf { it > 0 }?.let { if (it > 1) tr("{0} photos", it) else tr("1 photo") },
    videos.takeIf { it > 0 }?.let { if (it > 1) tr("{0} vidéos", it) else tr("1 vidéo") },
).joinToString(" · ")

@Composable
private fun MediaThumb(media: InstagramMedia, selected: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val accent = LocalAccent.current
    val dim by animateFloatAsState(if (selected) 0f else 0.55f, tween(220), label = "dim")
    val outline by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "outline")
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .bounceClick(pressedScale = 0.94f, onClick = onToggle)
            .clip(shape)
            .background(Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .drawWithContent {
                drawContent()
                drawRect(Color.Black, alpha = dim)
                if (outline > 0f) {
                    drawRoundRect(
                        accent.start,
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        alpha = outline,
                        style = Stroke(2.5.dp.toPx()),
                    )
                }
            },
    ) {
        RemoteImage(media.thumbnail, Modifier.fillMaxSize())
        if (media.isVideo) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        AnimatedCheckbox(
            selected,
            Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp),
        )
    }
}
