package com.powermaxv2.ytdownloader.ui.tools.ytplayer

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.EngineState
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.ytplayer.StreamOption
import com.powermaxv2.ytdownloader.core.ytplayer.VideoChapter
import com.powermaxv2.ytdownloader.core.ytplayer.WatchHistoryEntry
import com.powermaxv2.ytdownloader.core.ytplayer.WatchPhase
import com.powermaxv2.ytdownloader.core.ytplayer.WatchableVideo
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubePlayerState
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubeSearchResult
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubeStreams
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard

val YT_PLAYER_TITLE = tr("Lecteur YouTube")
const val YT_PLAYER_COMMAND = "watch"
val YT_PLAYER_SUBTITLE = tr("Cherche une vidéo ou colle un lien YouTube : lis-la directement dans Gulp, sans compte.")

/** Callbacks of the Lecteur YouTube screen; all default to no-op for screenshot tests. */
data class YouTubePlayerActions(
    val onQueryChange: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onPaste: () -> Unit = {},
    val onClearQuery: () -> Unit = {},
    val onOpenResult: (YouTubeSearchResult) -> Unit = {},
    val onOpenHistory: (WatchHistoryEntry) -> Unit = {},
    val onRemoveHistory: (String) -> Unit = {},
    val onClearHistory: () -> Unit = {},
    val onSelectStream: (StreamOption) -> Unit = {},
    val onSelectSpeed: (Float) -> Unit = {},
    val onSeekChapter: (VideoChapter) -> Unit = {},
    val onReload: () -> Unit = {},
    val onDownload: (WatchableVideo) -> Unit = {},
    val onCopyLink: (WatchableVideo) -> Unit = {},
    val onShareLink: (WatchableVideo) -> Unit = {},
    val onCancelOrBack: () -> Unit = {},
)

/** Live screen of the Lecteur YouTube tool. */
@Composable
fun YouTubePlayerTool(vm: MainViewModel) {
    val controller = remember { App.instance.ytPlayer }
    val state by controller.state.collectAsStateWithLifecycle()
    val engineState by vm.engine.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    var fullscreen by rememberSaveable { mutableStateOf(false) }

    // Back inside the tool: close fullscreen first, or return from video to search results before going home.
    BackHandler(enabled = fullscreen || (state.phase == WatchPhase.PLAYING && state.results.isNotEmpty())) {
        if (fullscreen) {
            fullscreen = false
        } else {
            controller.cancelOrBack()
        }
    }

    val activeVideo = state.video
    val activeStream = state.activeStream

    // Only keep a live ExoPlayer alive while watching a video.
    val bridge = if (state.phase == WatchPhase.PLAYING && activeVideo != null && activeStream != null) {
        rememberYouTubePlayerBridge(
            video = activeVideo,
            stream = activeStream,
            speed = state.playbackSpeed,
            onSavePosition = controller::savePosition,
        )
    } else {
        null
    }

    val actions = YouTubePlayerActions(
        onQueryChange = controller::setQuery,
        onSubmit = {
            focus.clearFocus()
            controller.submit()
        },
        onPaste = {
            val text = clipboard.getText()?.text?.trim()
            if (text.isNullOrEmpty()) {
                vm.toast(tr("Le presse-papiers est vide"), success = false)
            } else {
                focus.clearFocus()
                controller.submit(text)
            }
        },
        onClearQuery = { controller.setQuery("") },
        onOpenResult = { result ->
            focus.clearFocus()
            controller.openVideo(result.watchUrl, titleHint = result.title)
        },
        onOpenHistory = { entry ->
            focus.clearFocus()
            controller.openVideo(entry.watchUrl, titleHint = entry.title, startMs = entry.lastPositionMs)
        },
        onRemoveHistory = controller::removeHistoryEntry,
        onClearHistory = {
            controller.clearHistory()
            vm.toast(tr("Historique effacé"))
        },
        onSelectStream = { option ->
            val pos = bridge?.positionMs ?: activeVideo?.initialPositionMs ?: 0L
            controller.selectStream(option.id, pos)
        },
        onSelectSpeed = { speed ->
            controller.setSpeed(speed)
            bridge?.setSpeed(speed)
        },
        onSeekChapter = { chapter ->
            bridge?.seekTo(chapter.startMs)
        },
        onReload = {
            val pos = bridge?.positionMs ?: activeVideo?.initialPositionMs ?: 0L
            controller.reloadCurrentVideo(pos)
        },
        onDownload = { video ->
            vm.openInDownloader(video.watchUrl)
        },
        onCopyLink = { video ->
            clipboard.setText(AnnotatedString(video.watchUrl))
            vm.toast(tr("Lien YouTube copié"))
        },
        onShareLink = { video ->
            val intent = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, video.title)
                .putExtra(Intent.EXTRA_TEXT, "${video.title}\n${video.watchUrl}")
            runCatching { context.startActivity(Intent.createChooser(intent, tr("Partager la vidéo"))) }
                .onFailure { vm.toast(tr("Partage impossible"), success = false) }
        },
        onCancelOrBack = controller::cancelOrBack,
    )

    ToolScaffold(
        vm = vm,
        title = YT_PLAYER_TITLE,
        command = YT_PLAYER_COMMAND,
        subtitle = YT_PLAYER_SUBTITLE,
    ) {
        YouTubePlayerContent(
            state = state,
            engineStarting = engineState is EngineState.Starting,
            currentPositionMs = bridge?.positionMs ?: activeVideo?.initialPositionMs ?: 0L,
            actions = actions,
            playerSlot = { video, stream ->
                if (bridge != null) {
                    LiveYouTubePlayerSurface(
                        video = video,
                        stream = stream,
                        bridge = bridge,
                        fullscreen = fullscreen,
                        onFullscreenChange = { fullscreen = it },
                        onReload = actions.onReload,
                    )
                }
            },
        )
    }
}

/** Stateless UI body of Lecteur YouTube (also rendered directly by Roborazzi screenshot tests). */
@Composable
fun YouTubePlayerContent(
    state: YouTubePlayerState,
    engineStarting: Boolean = false,
    currentPositionMs: Long = 0L,
    actions: YouTubePlayerActions = YouTubePlayerActions(),
    playerSlot: @Composable (WatchableVideo, StreamOption) -> Unit = { video, stream ->
        StaticPlayerPreview(video, stream, currentPositionMs)
    },
) {
    SearchAndLinkCard(
        query = state.query,
        busy = state.phase == WatchPhase.SEARCHING || state.phase == WatchPhase.LOADING_VIDEO,
        onQueryChange = actions.onQueryChange,
        onSubmit = actions.onSubmit,
        onPaste = actions.onPaste,
        onClear = actions.onClearQuery,
    )

    AnimatedVisibility(
        visible = engineStarting,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .toolCard()
                .shimmer()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(
                color = LocalAccent.current.start,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp),
            )
            Text(
                tr("Préparation du moteur YouTube…"),
                color = Palette.TextSecondary,
                fontSize = 13.sp,
            )
        }
    }

    AnimatedContent(
        targetState = state.phase,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "ytPlayerPhase",
    ) { phase ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (phase) {
                WatchPhase.IDLE -> {
                    IdleGuideCard()
                    if (state.history.isNotEmpty()) {
                        WatchHistoryCard(
                            entries = state.history,
                            onOpen = actions.onOpenHistory,
                            onRemove = actions.onRemoveHistory,
                            onClear = actions.onClearHistory,
                        )
                    }
                }
                WatchPhase.SEARCHING -> LoadingVideoCard(
                    title = tr("Recherche sur YouTube…"),
                    subtitle = state.loadingTitle?.let { tr("« {0} »", it) },
                    onCancel = actions.onCancelOrBack,
                )
                WatchPhase.LOADING_VIDEO -> LoadingVideoCard(
                    title = tr("Chargement de la vidéo…"),
                    subtitle = state.loadingTitle,
                    onCancel = actions.onCancelOrBack,
                )
                WatchPhase.ERROR -> {
                    ToolErrorCard(
                        message = state.error ?: tr("Impossible d'ouvrir cette vidéo YouTube."),
                        title = tr("Lecture interrompue"),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.query.isNotBlank()) {
                            MainButton(tr("Réessayer"), Modifier.weight(1f), icon = Icons.Rounded.Refresh, onClick = actions.onSubmit)
                        }
                        if (state.results.isNotEmpty()) {
                            SideButton(tr("Résultats"), Icons.AutoMirrored.Rounded.ArrowBack, Modifier.weight(1f), onClick = actions.onCancelOrBack)
                        }
                    }
                    if (state.history.isNotEmpty()) {
                        WatchHistoryCard(
                            entries = state.history,
                            onOpen = actions.onOpenHistory,
                            onRemove = actions.onRemoveHistory,
                            onClear = actions.onClearHistory,
                        )
                    }
                }
                WatchPhase.RESULTS -> {
                    SearchResultsList(
                        results = state.results,
                        onOpen = actions.onOpenResult,
                    )
                }
                WatchPhase.PLAYING -> {
                    val video = state.video
                    val stream = state.activeStream
                    if (video != null && stream != null) {
                        if (state.results.isNotEmpty()) {
                            BackToResultsBar(
                                count = state.results.size,
                                onClick = actions.onCancelOrBack,
                            )
                        }
                        playerSlot(video, stream)
                        VideoMetaCard(
                            video = video,
                            onDownload = { actions.onDownload(video) },
                            onCopy = { actions.onCopyLink(video) },
                            onShare = { actions.onShareLink(video) },
                            onReload = actions.onReload,
                        )
                        PlaybackOptionsCard(
                            streams = video.streams,
                            selectedStream = stream,
                            selectedSpeed = state.playbackSpeed,
                            onSelectStream = actions.onSelectStream,
                            onSelectSpeed = actions.onSelectSpeed,
                        )
                        if (video.chapters.isNotEmpty()) {
                            ChaptersCard(
                                chapters = video.chapters,
                                currentPositionMs = currentPositionMs,
                                onSeek = actions.onSeekChapter,
                            )
                        }
                        val others = state.results.filterNot { it.id == video.id }
                        if (others.isNotEmpty()) {
                            SearchResultsList(
                                results = others,
                                header = tr("Autres résultats"),
                                onOpen = actions.onOpenResult,
                            )
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Search / Link card

@Composable
private fun SearchAndLinkCard(
    query: String,
    busy: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    val skin = LocalSkin.current
    val tokens = LocalTokens.current
    val accent = LocalAccent.current
    val fieldShape = RoundedCornerShape(tokens.fieldRadius)

    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Lien ou recherche YouTube"))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(fieldShape)
                .background(if (skin == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
                .border(1.dp, Palette.Stroke, fieldShape)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = null,
                tint = Palette.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        if (skin == Skin.TERMINAL) tr("LIEN YOUTUBE OU RECHERCHE...") else tr("Lien YouTube ou recherche…"),
                        color = Palette.TextTertiary,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = Palette.TextPrimary,
                        fontSize = 14.5.sp,
                        fontFamily = tokens.body,
                    ),
                    cursorBrush = SolidColor(accent.start),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = tr("Effacer"),
                    tint = Palette.TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .bounceClick(onClick = onClear),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SideButton(
                text = tr("Coller"),
                icon = Icons.Rounded.ContentPaste,
                modifier = Modifier.weight(0.9f),
                onClick = onPaste,
            )
            MainButton(
                text = if (query.contains("youtu", ignoreCase = true)) tr("Regarder") else tr("Chercher"),
                icon = if (query.contains("youtu", ignoreCase = true)) Icons.Rounded.PlayArrow else Icons.Rounded.Search,
                enabled = !busy && query.isNotBlank(),
                modifier = Modifier.weight(1.3f),
                onClick = onSubmit,
            )
        }
    }
}

// MARK: - Idle guide & Loading

@Composable
private fun IdleGuideCard() {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(if (terminal) 4.dp else 12.dp))
                    .background(accent.start.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.SmartDisplay, contentDescription = null, tint = accent.start, modifier = Modifier.size(22.dp))
            }
            Column {
                Text(
                    if (terminal) tr("VISIONNER DANS GULP") else tr("Regarde YouTube ici"),
                    color = Palette.TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    tr("Sans compte · Qualité & vitesse au choix · Plein écran"),
                    color = Palette.TextSecondary,
                    fontSize = 12.5.sp,
                )
            }
        }
        GuideStep("1", tr("Tape un sujet ou une chaîne pour chercher sur YouTube, ou colle directement un lien YouTube / Short."))
        GuideStep("2", tr("Choisis la qualité (jusqu'en 4K ou Audio seul), règle la vitesse et passe en plein écran paysage."))
        GuideStep("3", tr("Envie de garder la vidéo ? Le bouton Télécharger l'envoie en un geste dans le Téléchargeur."))
    }
}

@Composable
private fun GuideStep(number: String, text: String) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .size(22.dp)
                .clip(if (terminal) RoundedCornerShape(3.dp) else CircleShape)
                .background(accent.start.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, color = accent.start, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LoadingVideoCard(
    title: String,
    subtitle: String?,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(
            color = LocalAccent.current.start,
            strokeWidth = 3.dp,
            modifier = Modifier.size(34.dp),
        )
        Text(title, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Palette.TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        SideButton(tr("Annuler"), Icons.Rounded.Close, onClick = onCancel)
    }
}

// MARK: - Video info, quality/speed, chapters

@Composable
private fun BackToResultsBar(count: Int, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius)
    Row(
        Modifier
            .clip(shape)
            .background(accent.start.copy(alpha = 0.12f))
            .border(1.dp, accent.start.copy(alpha = 0.35f), shape)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = accent.start, modifier = Modifier.size(16.dp))
        Text(tr("Retour aux {0} résultats", count), color = accent.start, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoMetaCard(
    video: WatchableVideo,
    onDownload: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onReload: () -> Unit,
) {
    var showDescription by remember(video.id) { mutableStateOf(false) }
    val terminal = LocalSkin.current == Skin.TERMINAL

    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            video.title,
            color = Palette.TextPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalTokens.current.display,
            lineHeight = 22.sp,
        )
        val meta = buildList {
            video.channel?.takeIf { it.isNotBlank() }?.let { add(it) }
            video.viewCount?.takeIf { it > 0 }?.let { add(Fmt.views(it)) }
            video.formattedDate()?.let { add(it) }
        }.joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(meta, color = Palette.TextSecondary, fontSize = 12.5.sp)
        }

        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionPill(tr("Télécharger"), Icons.Rounded.Download, highlighted = true, onClick = onDownload)
            ActionPill(tr("Copier"), Icons.Rounded.ContentCopy, onClick = onCopy)
            ActionPill(tr("Partager"), Icons.Rounded.Share, onClick = onShare)
            ActionPill(tr("Recharger"), Icons.Rounded.Refresh, onClick = onReload)
        }

        video.description?.let { desc ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .bounceClick { showDescription = !showDescription }
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (terminal) {
                        if (showDescription) tr("MASQUER DESCRIPTION") else "DESCRIPTION"
                    } else {
                        if (showDescription) tr("Masquer la description") else tr("Afficher la description")
                    },
                    color = LocalAccent.current.start,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    if (showDescription) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = LocalAccent.current.start,
                    modifier = Modifier.size(18.dp),
                )
            }
            AnimatedVisibility(showDescription, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(
                    desc.take(2_500),
                    color = Palette.TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val skin = LocalSkin.current
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius)
    val bg = when {
        highlighted && skin == Skin.TERMINAL -> accent.start
        highlighted -> accent.start.copy(alpha = 0.16f)
        skin == Skin.TERMINAL -> Color.Transparent
        else -> Palette.Surface2
    }
    val fg = when {
        highlighted && skin == Skin.TERMINAL -> Palette.OnAccent
        highlighted -> accent.start
        else -> Palette.TextPrimary
    }
    val borderColor = if (highlighted) accent.start.copy(alpha = 0.6f) else Palette.Stroke
    Row(
        Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
        Text(
            if (skin == Skin.TERMINAL) label.uppercase() else label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PlaybackOptionsCard(
    streams: List<StreamOption>,
    selectedStream: StreamOption,
    selectedSpeed: Float,
    onSelectStream: (StreamOption) -> Unit,
    onSelectSpeed: (Float) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BlockLabel(tr("Qualité"))
        OptionChips(
            options = streams,
            selected = selectedStream,
            label = { opt ->
                if (opt.badge != null && opt.badge != "HD") "${opt.label} · ${opt.badge}" else opt.label
            },
            onSelect = onSelectStream,
        )
        Spacer(Modifier.height(2.dp))
        BlockLabel(tr("Vitesse de lecture"))
        OptionChips(
            options = YouTubeStreams.speedPresets,
            selected = selectedSpeed,
            label = YouTubeStreams::formatSpeed,
            onSelect = onSelectSpeed,
        )
    }
}

@Composable
private fun ChaptersCard(
    chapters: List<VideoChapter>,
    currentPositionMs: Long,
    onSeek: (VideoChapter) -> Unit,
) {
    val accent = LocalAccent.current
    val skin = LocalSkin.current
    val posSec = currentPositionMs / 1000.0
    val activeIdx = chapters.indexOfLast { posSec >= it.startSeconds }.coerceAtLeast(0)

    Column(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BlockLabel(tr("Chapitres ({0})", chapters.size))
        chapters.forEachIndexed { idx, ch ->
            val active = idx == activeIdx
            val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (active) accent.start.copy(alpha = 0.14f) else if (skin == Skin.TERMINAL) Color.Transparent else Palette.Surface2)
                    .border(1.dp, if (active) accent.start.copy(alpha = 0.55f) else Palette.Stroke, shape)
                    .bounceClick(pressedScale = 0.98f) { onSeek(ch) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    Fmt.duration(ch.startSeconds),
                    color = if (active) accent.start else Palette.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    ch.title,
                    color = if (active) Palette.TextPrimary else Palette.TextSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// MARK: - Search results & Watch history

@Composable
private fun SearchResultsList(
    results: List<YouTubeSearchResult>,
    header: String = tr("{0} vidéos trouvées", results.size),
    onOpen: (YouTubeSearchResult) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BlockLabel(header)
        results.forEachIndexed { index, item ->
            VideoResultRow(
                title = item.title,
                channel = item.channel,
                durationSeconds = item.durationSeconds,
                viewCount = item.viewCount,
                thumbnail = item.thumbnail,
                progressFraction = 0f,
                index = index,
                onClick = { onOpen(item) },
            )
        }
    }
}

@Composable
private fun WatchHistoryCard(
    entries: List<WatchHistoryEntry>,
    onOpen: (WatchHistoryEntry) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.History, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            BlockLabel(tr("Récemment regardées"), Modifier.weight(1f))
            Text(
                if (terminal) tr("EFFACER") else tr("Effacer"),
                color = LocalAccent.current.start,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.bounceClick(onClick = onClear),
            )
        }
        entries.forEachIndexed { index, entry ->
            VideoResultRow(
                title = entry.title,
                channel = entry.channel,
                durationSeconds = entry.durationSeconds,
                viewCount = null,
                thumbnail = entry.thumbnail,
                progressFraction = entry.progressFraction,
                index = index,
                onClick = { onOpen(entry) },
                onRemove = { onRemove(entry.id) },
            )
        }
    }
}

@Composable
private fun VideoResultRow(
    title: String,
    channel: String?,
    durationSeconds: Double?,
    viewCount: Double?,
    thumbnail: String?,
    progressFraction: Float,
    index: Int,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    val tokens = LocalTokens.current
    val thumbShape = RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) 3.dp else 12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index.coerceAtMost(8), baseDelay = 40)
            .toolCard()
            .bounceClick(pressedScale = 0.98f, onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(118.dp)
                .aspectRatio(16f / 9f)
                .clip(thumbShape)
                .background(Color(0xFF1A1513)),
        ) {
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Rounded.SmartDisplay,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp).align(Alignment.Center),
                )
            }
            durationSeconds?.takeIf { it > 0 }?.let { dur ->
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        Fmt.duration(dur),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            if (progressFraction > 0.02f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progressFraction)
                            .height(3.dp)
                            .background(LocalAccent.current.start),
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = Palette.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 18.sp,
                fontFamily = tokens.body,
            )
            val sub = buildList {
                channel?.takeIf { it.isNotBlank() }?.let { add(it) }
                viewCount?.takeIf { it > 0 }?.let { add(Fmt.views(it)) }
            }.joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    color = Palette.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onRemove != null) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = tr("Retirer de l'historique"),
                tint = Palette.TextTertiary,
                modifier = Modifier
                    .size(20.dp)
                    .bounceClick(onClick = onRemove),
            )
        }
    }
}

/** Static 16:9 preview frame used in Roborazzi screenshot tests (no real ExoPlayer surface in JVM tests). */
@Composable
internal fun StaticPlayerPreview(
    video: WatchableVideo,
    stream: StreamOption,
    positionMs: Long,
) {
    val shape = RoundedCornerShape(LocalTokens.current.cardRadius)
    val durationMs = ((video.durationSeconds ?: 0.0) * 1000.0).toLong().coerceAtLeast(1L)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF1F1210), Color(0xFF3A1A14), Color(0xFF140D0B)),
                ),
            )
            .border(1.dp, Palette.Stroke, shape),
    ) {
        PlayerOverlayControls(
            title = null,
            qualityLabel = stream.label,
            isPlaying = true,
            isBuffering = false,
            positionMs = positionMs,
            durationMs = durationMs,
            bufferedMs = (positionMs + durationMs / 4).coerceAtMost(durationMs),
            muted = false,
            fullscreen = false,
            visible = true,
            onTogglePlay = {},
            onRewind = {},
            onForward = {},
            onSeekFraction = {},
            onToggleMute = {},
            onToggleFullscreen = {},
        )
    }
}
