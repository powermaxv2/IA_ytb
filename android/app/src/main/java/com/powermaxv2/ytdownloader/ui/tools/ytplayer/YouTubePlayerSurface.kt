package com.powermaxv2.ytdownloader.ui.tools.ytplayer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.ytplayer.StreamKind
import com.powermaxv2.ytdownloader.core.ytplayer.StreamOption
import com.powermaxv2.ytdownloader.core.ytplayer.WatchableVideo
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import kotlinx.coroutines.delay

/** Holds the live Media3 ExoPlayer state for the currently playing YouTube video. */
@Stable
internal class YouTubePlayerBridge(val player: ExoPlayer) {
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(true)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var muted by mutableStateOf(false)
    var playerError by mutableStateOf<String?>(null)

    fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            player.playWhenReady = true
            player.play()
        } else if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        player.seekTo(target)
        positionMs = target
    }

    fun seekBy(deltaMs: Long) {
        seekTo(player.currentPosition + deltaMs)
    }

    fun toggleMute() {
        muted = !muted
        player.volume = if (muted) 0f else 1f
    }

    fun setSpeed(speed: Float) {
        player.playbackParameters = PlaybackParameters(speed.coerceIn(0.25f, 2.5f))
    }
}

/** Creates and manages a Media3 ExoPlayer bound to [video] + [stream], pausing on background and releasing on exit. */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberYouTubePlayerBridge(
    video: WatchableVideo,
    stream: StreamOption,
    speed: Float,
    onSavePosition: (Long) -> Unit,
): YouTubePlayerBridge {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val bridge = remember(context) {
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val exo = ExoPlayer.Builder(context)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        YouTubePlayerBridge(exo)
    }

    // Listen to ExoPlayer events.
    DisposableEffect(bridge) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                bridge.isPlaying = playing
                if (!playing) onSavePosition(bridge.player.currentPosition)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                bridge.isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = bridge.player.duration
                if (dur != C.TIME_UNSET && dur > 0L) bridge.durationMs = dur
                if (playbackState == Player.STATE_READY) bridge.playerError = null
            }

            override fun onPlayerError(error: PlaybackException) {
                bridge.isBuffering = false
                bridge.isPlaying = false
                bridge.playerError = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    -> tr("Le flux vidéo a été interrompu ou a expiré. Recharge le flux pour continuer.")
                    else -> tr("Lecture impossible pour cette qualité ({0}). Essaie une autre qualité ou recharge le flux.", error.errorCodeName)
                }
            }
        }
        bridge.player.addListener(listener)
        onDispose {
            onSavePosition(bridge.player.currentPosition)
            bridge.player.removeListener(listener)
            bridge.player.release()
        }
    }

    // Pause when the app leaves the foreground.
    DisposableEffect(lifecycleOwner, bridge) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (bridge.player.isPlaying) bridge.player.pause()
                onSavePosition(bridge.player.currentPosition)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Load / reload media source whenever the video or chosen stream changes.
    LaunchedEffect(video.id, video.watchUrl, stream.id, stream.videoUrl, stream.audioUrl) {
        bridge.playerError = null
        bridge.isBuffering = true
        bridge.durationMs = ((video.durationSeconds ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
        bridge.positionMs = video.initialPositionMs
        val source = buildMediaSource(stream)
        if (source == null) {
            bridge.isBuffering = false
            bridge.playerError = tr("Flux invalide pour cette qualité.")
            return@LaunchedEffect
        }
        bridge.player.setMediaSource(source, video.initialPositionMs)
        bridge.player.playbackParameters = PlaybackParameters(speed.coerceIn(0.25f, 2.5f))
        bridge.player.playWhenReady = true
        bridge.player.prepare()
    }

    // Apply playback speed changes live.
    LaunchedEffect(speed) {
        bridge.setSpeed(speed)
    }

    // Poll current playback position & buffered position smoothly.
    LaunchedEffect(bridge) {
        var tick = 0
        while (true) {
            val pos = bridge.player.currentPosition.coerceAtLeast(0L)
            val buf = bridge.player.bufferedPosition.coerceAtLeast(0L)
            val dur = bridge.player.duration
            bridge.positionMs = pos
            bridge.bufferedMs = buf
            if (dur != C.TIME_UNSET && dur > 0L) bridge.durationMs = dur
            if (bridge.isPlaying && ++tick % 20 == 0) {
                onSavePosition(pos)
            }
            delay(250)
        }
    }

    return bridge
}

@OptIn(UnstableApi::class)
private fun buildMediaSource(stream: StreamOption): MediaSource? {
    val httpFactory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
    stream.headers["User-Agent"]?.let { httpFactory.setUserAgent(it) }
    val extraHeaders = stream.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
    if (extraHeaders.isNotEmpty()) httpFactory.setDefaultRequestProperties(extraHeaders)

    fun progressive(url: String): MediaSource =
        ProgressiveMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(Uri.parse(url)))

    fun hls(url: String): MediaSource =
        HlsMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(Uri.parse(url)))

    return when (stream.kind) {
        StreamKind.PROGRESSIVE -> stream.videoUrl?.let(::progressive)
        StreamKind.HLS -> stream.videoUrl?.let(::hls)
        StreamKind.ADAPTIVE_MERGED -> {
            val v = stream.videoUrl ?: return null
            val a = stream.audioUrl ?: return null
            MergingMediaSource(progressive(v), progressive(a))
        }
        StreamKind.AUDIO_ONLY -> stream.audioUrl?.let(::progressive)
    }
}

/** Inline 16:9 YouTube player surface + fullscreen landscape modal sharing the same ExoPlayer instance. */
@OptIn(UnstableApi::class)
@Composable
internal fun LiveYouTubePlayerSurface(
    video: WatchableVideo,
    stream: StreamOption,
    bridge: YouTubePlayerBridge,
    fullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onReload: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(bridge.isPlaying) {
        view.keepScreenOn = bridge.isPlaying
        onDispose { view.keepScreenOn = false }
    }

    val shape = RoundedCornerShape(LocalTokens.current.cardRadius)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, Palette.Stroke, shape),
    ) {
        if (!fullscreen) {
            PlayerCanvas(
                video = video,
                stream = stream,
                bridge = bridge,
                fullscreen = false,
                onToggleFullscreen = { onFullscreenChange(true) },
                onReload = onReload,
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(tr("Lecture en plein écran…"), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
    }

    if (fullscreen) {
        FullscreenPlayerDialog(
            video = video,
            stream = stream,
            bridge = bridge,
            onDismiss = { onFullscreenChange(false) },
            onReload = onReload,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenPlayerDialog(
    video: WatchableVideo,
    stream: StreamOption,
    bridge: YouTubePlayerBridge,
    onDismiss: () -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insetsController?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = prevOrientation
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        BackHandler(onBack = onDismiss)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            PlayerCanvas(
                video = video,
                stream = stream,
                bridge = bridge,
                fullscreen = true,
                onToggleFullscreen = onDismiss,
                onReload = onReload,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerCanvas(
    video: WatchableVideo,
    stream: StreamOption,
    bridge: YouTubePlayerBridge,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onReload: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var skipFlash by remember { mutableStateOf<String?>(null) }

    // Auto-hide controls while playing.
    LaunchedEffect(controlsVisible, bridge.isPlaying) {
        if (controlsVisible && bridge.isPlaying && !stream.isAudioOnly) {
            delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(skipFlash) {
        if (skipFlash != null) {
            delay(750)
            skipFlash = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        if (offset.x < size.width * 0.4f) {
                            bridge.seekBy(-10_000L)
                            skipFlash = "-10 s"
                        } else if (offset.x > size.width * 0.6f) {
                            bridge.seekBy(10_000L)
                            skipFlash = "+10 s"
                        } else {
                            bridge.togglePlay()
                        }
                    },
                )
            },
    ) {
        if (stream.isAudioOnly) {
            AudioOnlyBackdrop(video)
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = bridge.player
                    }
                },
                update = { view ->
                    if (view.player !== bridge.player) view.player = bridge.player
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Error state overlay
        bridge.playerError?.let { err ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(err, color = Color.White, fontSize = 13.5.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(LocalAccent.current.start)
                            .bounceClick(onClick = onReload)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Text(tr("Recharger le flux"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            return@Box
        }

        // Skip visual flash (-10s / +10s)
        AnimatedVisibility(
            visible = skipFlash != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(skipFlash.orEmpty(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Overlay controls
        PlayerOverlayControls(
            title = if (fullscreen) video.title else null,
            qualityLabel = stream.label,
            isPlaying = bridge.isPlaying,
            isBuffering = bridge.isBuffering,
            positionMs = bridge.positionMs,
            durationMs = bridge.durationMs,
            bufferedMs = bridge.bufferedMs,
            muted = bridge.muted,
            fullscreen = fullscreen,
            visible = controlsVisible || !bridge.isPlaying || bridge.isBuffering || stream.isAudioOnly,
            onTogglePlay = {
                bridge.togglePlay()
                controlsVisible = true
            },
            onRewind = {
                bridge.seekBy(-10_000L)
                skipFlash = "-10 s"
            },
            onForward = {
                bridge.seekBy(10_000L)
                skipFlash = "+10 s"
            },
            onSeekFraction = { f ->
                bridge.seekTo((bridge.durationMs * f).toLong())
                controlsVisible = true
            },
            onToggleMute = bridge::toggleMute,
            onToggleFullscreen = onToggleFullscreen,
        )
    }
}

@Composable
private fun AudioOnlyBackdrop(video: WatchableVideo) {
    Box(Modifier.fillMaxSize().background(Color(0xFF141110)), contentAlignment = Alignment.Center) {
        video.thumbnail?.let { thumb ->
            AsyncImage(
                model = thumb,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                alpha = 0.32f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Rounded.Headphones, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            Text(tr("Audio seul"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Shared overlay controls drawn over both live playback and Roborazzi screenshot frames. */
@Composable
internal fun PlayerOverlayControls(
    title: String?,
    qualityLabel: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    muted: Boolean,
    fullscreen: Boolean,
    visible: Boolean,
    onTogglePlay: () -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.55f),
                            Color.Black.copy(alpha = 0.18f),
                            Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
                ),
        ) {
            // Top bar: video title (fullscreen) + quality badge
            Row(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title != null) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(if (terminal) 3.dp else 50.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(if (terminal) 3.dp else 50.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        if (terminal) qualityLabel.uppercase() else qualityLabel,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (terminal) FontFamily.Monospace else FontFamily.Default,
                    )
                }
            }

            // Center controls: -10s, Play/Pause (or buffering), +10s
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                OverlayIconCircle(
                    icon = Icons.Rounded.Replay10,
                    contentDescription = tr("Reculer de 10 secondes"),
                    size = 42.dp,
                    onClick = onRewind,
                )
                Box(
                    Modifier
                        .size(58.dp)
                        .clip(if (terminal) RoundedCornerShape(6.dp) else CircleShape)
                        .background(accent.start.copy(alpha = 0.92f))
                        .bounceClick(pressedScale = 0.9f, onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = Palette.OnAccent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp),
                        )
                    } else {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) tr("Pause") else tr("Lire"),
                            tint = Palette.OnAccent,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                OverlayIconCircle(
                    icon = Icons.Rounded.Forward10,
                    contentDescription = tr("Avancer de 10 secondes"),
                    size = 42.dp,
                    onClick = onForward,
                )
            }

            // Bottom bar: scrub bar + times + mute + fullscreen
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val playedFrac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                val bufferedFrac = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                VideoScrubBar(
                    playedFraction = playedFrac,
                    bufferedFraction = bufferedFrac,
                    enabled = durationMs > 0L,
                    onSeek = onSeekFraction,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val posText = Fmt.duration(positionMs / 1000.0)
                    val durText = if (durationMs > 0L) Fmt.duration(durationMs / 1000.0) else "--:--"
                    Text(
                        if (terminal) "[$posText/$durText]" else "$posText / $durText",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .bounceClick(onClick = onToggleMute),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (muted) tr("Rétablir le son") else tr("Couper le son"),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .bounceClick(onClick = onToggleFullscreen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (fullscreen) tr("Quitter le plein écran") else tr("Plein écran"),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayIconCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.52f))
            .bounceClick(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun VideoScrubBar(
    playedFraction: Float,
    bufferedFraction: Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
) {
    val accent = LocalAccent.current
    val terminal = LocalSkin.current == Skin.TERMINAL
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: playedFraction

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragging?.let(onSeek)
                        dragging = null
                    },
                    onDragCancel = { dragging = null },
                ) { change, _ ->
                    change.consume()
                    dragging = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        val h = 4.dp.toPx()
        val y = size.height / 2f
        val cap = if (terminal) StrokeCap.Butt else StrokeCap.Round
        val startX = h / 2f
        val endX = size.width - h / 2f
        val span = (endX - startX).coerceAtLeast(1f)

        // Track background
        drawLine(Color.White.copy(alpha = 0.25f), Offset(startX, y), Offset(endX, y), strokeWidth = h, cap = cap)
        // Buffered track
        val bufX = startX + span * bufferedFraction.coerceIn(0f, 1f)
        if (bufX > startX) {
            drawLine(Color.White.copy(alpha = 0.48f), Offset(startX, y), Offset(bufX, y), strokeWidth = h, cap = cap)
        }
        // Played track
        val x = startX + span * shown.coerceIn(0f, 1f)
        drawLine(accent.start, Offset(startX, y), Offset(x, y), strokeWidth = h, cap = cap)
        // Thumb
        val r = if (dragging != null) 7.dp.toPx() else 5.5.dp.toPx()
        drawCircle(Color.White, r, Offset(x, y))
        drawCircle(accent.start, r * 0.52f, Offset(x, y))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
