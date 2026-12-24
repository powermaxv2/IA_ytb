package com.powermaxv2.ytdownloader.core.ytplayer

import android.content.Context
import com.powermaxv2.ytdownloader.core.DownloadError
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.Errors
import com.powermaxv2.ytdownloader.core.commonArguments
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.yausername.youtubedl_android.YoutubeDLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

enum class WatchPhase {
    IDLE,
    SEARCHING,
    RESULTS,
    LOADING_VIDEO,
    PLAYING,
    ERROR,
}

data class YouTubePlayerState(
    val query: String = "",
    val phase: WatchPhase = WatchPhase.IDLE,
    val loadingTitle: String? = null,
    val results: List<YouTubeSearchResult> = emptyList(),
    val video: WatchableVideo? = null,
    val selectedStreamId: String? = null,
    val playbackSpeed: Float = 1f,
    val error: String? = null,
    val history: List<WatchHistoryEntry> = emptyList(),
) {
    val activeStream: StreamOption?
        get() = video?.streamById(selectedStreamId)
}

/**
 * App-scoped controller of the Lecteur YouTube tool: resolves YouTube streams and search queries through Gulp's
 * embedded yt-dlp engine, keeps the current video and search results alive when leaving the screen, and stores a
 * small local watch history.
 */
class YouTubePlayerController(
    context: Context,
    private val scope: CoroutineScope,
    private val engine: Engine,
) {
    private val store = WatchHistoryStore(context)

    private val _state = MutableStateFlow(YouTubePlayerState(history = store.load()))
    val state: StateFlow<YouTubePlayerState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var activeProcessId: String? = null

    fun setQuery(text: String) {
        _state.update { it.copy(query = text) }
    }

    /** Submits either a YouTube link (plays immediately) or search terms (lists matching YouTube videos). */
    fun submit(raw: String = _state.value.query) {
        val text = raw.trim()
        _state.update { it.copy(query = text) }
        when (val parsed = YouTubeInput.parse(text)) {
            YouTubeInput.Empty -> {
                _state.update {
                    it.copy(
                        phase = if (it.video != null) WatchPhase.PLAYING else if (it.results.isNotEmpty()) WatchPhase.RESULTS else WatchPhase.IDLE,
                        error = null,
                    )
                }
            }
            is YouTubeInput.Video -> openVideo(
                watchUrl = parsed.watchUrl,
                titleHint = null,
                startMs = parsed.startSeconds * 1000L,
            )
            is YouTubeInput.Search -> search(parsed.query)
            is YouTubeInput.UnsupportedUrl -> {
                cancelPending()
                _state.update {
                    it.copy(
                        phase = WatchPhase.ERROR,
                        error = tr("Ce lecteur lit uniquement les vidéos YouTube. Pour les autres sites, utilise le Téléchargeur vidéo."),
                    )
                }
            }
        }
    }

    /** Runs a YouTube search via yt-dlp (`ytsearch12:`), returning up to 12 video results without any account. */
    fun search(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        cancelPending()
        val pid = "ytplayer-search-${UUID.randomUUID()}"
        activeProcessId = pid
        _state.update {
            it.copy(
                query = clean,
                phase = WatchPhase.SEARCHING,
                loadingTitle = clean,
                error = null,
            )
        }
        activeJob = scope.launch {
            try {
                val json = executeJson(
                    args = commonArguments + listOf(
                        "-J", "--flat-playlist", "--no-warnings",
                        "--", "ytsearch$SEARCH_LIMIT:$clean",
                    ),
                    processId = pid,
                )
                val items = YouTubeSearch.parse(json)
                if (items.isEmpty()) {
                    _state.update {
                        it.copy(
                            phase = WatchPhase.ERROR,
                            results = emptyList(),
                            error = tr("Aucune vidéo trouvée pour « {0} ».", clean),
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            phase = WatchPhase.RESULTS,
                            results = items,
                            error = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        phase = WatchPhase.ERROR,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: tr("Recherche YouTube impossible."),
                    )
                }
            }
        }
    }

    /** Resolves playable stream URLs for [watchUrl] via yt-dlp and opens the native player. */
    fun openVideo(
        watchUrl: String,
        titleHint: String? = null,
        startMs: Long = 0L,
    ) {
        cancelPending()
        val pid = "ytplayer-load-${UUID.randomUUID()}"
        activeProcessId = pid
        _state.update {
            it.copy(
                phase = WatchPhase.LOADING_VIDEO,
                loadingTitle = titleHint ?: watchUrl,
                error = null,
            )
        }
        activeJob = scope.launch {
            try {
                val json = executeJson(
                    args = commonArguments + listOf(
                        "-J", "--no-playlist", "--no-warnings",
                        "--", watchUrl,
                    ),
                    processId = pid,
                )
                val parsed = YouTubeStreams.parse(
                    json = json,
                    fallbackUrl = watchUrl,
                    startSeconds = (startMs / 1000L).toInt(),
                )
                val video = if (startMs > 0L) parsed.copy(initialPositionMs = startMs) else parsed
                val updatedHistory = WatchHistoryCodec.record(
                    current = _state.value.history,
                    video = video,
                    positionMs = video.initialPositionMs,
                    now = System.currentTimeMillis(),
                )
                store.save(updatedHistory)
                _state.update {
                    it.copy(
                        phase = WatchPhase.PLAYING,
                        video = video,
                        selectedStreamId = video.defaultStreamId,
                        error = null,
                        loadingTitle = null,
                        history = updatedHistory,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        phase = WatchPhase.ERROR,
                        loadingTitle = null,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: tr("Impossible de charger cette vidéo."),
                    )
                }
            }
        }
    }

    /** Switches video quality (or Audio-only) while remembering the current playback position. */
    fun selectStream(streamId: String, currentPositionMs: Long) {
        _state.update { s ->
            val v = s.video ?: return@update s
            if (v.streams.none { it.id == streamId }) return@update s
            s.copy(
                selectedStreamId = streamId,
                video = v.copy(initialPositionMs = currentPositionMs.coerceAtLeast(0L)),
            )
        }
    }

    fun setSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed.coerceIn(0.25f, 2.5f)) }
    }

    /** Refreshes the YouTube stream URLs (e.g. if a link expired or the network dropped) at [currentPositionMs]. */
    fun reloadCurrentVideo(currentPositionMs: Long) {
        val current = _state.value.video ?: return
        openVideo(current.watchUrl, titleHint = current.title, startMs = currentPositionMs)
    }

    /** Saves the current playback position in local watch history so the user can resume later. */
    fun savePosition(positionMs: Long) {
        val current = _state.value.video ?: return
        val key = current.id.ifBlank { current.watchUrl }
        val updated = WatchHistoryCodec.updatePosition(_state.value.history, key, positionMs)
        if (updated != _state.value.history) {
            store.save(updated)
            _state.update { it.copy(history = updated) }
        }
    }

    fun removeHistoryEntry(id: String) {
        val updated = WatchHistoryCodec.remove(_state.value.history, id)
        store.save(updated)
        _state.update { it.copy(history = updated) }
    }

    fun clearHistory() {
        store.clear()
        _state.update { it.copy(history = emptyList()) }
    }

    /** Cancels an ongoing search/load or returns from a video to search results / home of the tool. */
    fun cancelOrBack() {
        cancelPending()
        _state.update { s ->
            when {
                s.phase == WatchPhase.PLAYING && s.results.isNotEmpty() -> s.copy(phase = WatchPhase.RESULTS, error = null)
                s.phase == WatchPhase.PLAYING -> s.copy(phase = WatchPhase.IDLE, video = null, error = null)
                s.results.isNotEmpty() -> s.copy(phase = WatchPhase.RESULTS, error = null)
                else -> s.copy(phase = WatchPhase.IDLE, error = null)
            }
        }
    }

    private fun cancelPending() {
        activeProcessId?.let { engine.cancel(it) }
        activeProcessId = null
        activeJob?.cancel()
        activeJob = null
    }

    private suspend fun executeJson(args: List<String>, processId: String): JSONObject = withContext(Dispatchers.IO) {
        val response = try {
            engine.execute(args, processId = processId, needed = Engine.PYTHON)
        } catch (e: YoutubeDLException) {
            throw DownloadError(Errors.friendly((e.message ?: "").lines()))
        }
        runCatching { JSONObject(response.out.trim()) }.getOrElse {
            val reason = response.err.lines().map { it.trim().take(300) }.filter { it.isNotEmpty() }
            throw DownloadError(
                if (reason.isEmpty()) tr("Réponse YouTube illisible : mets à jour yt-dlp dans les réglages.")
                else Errors.friendly(reason.takeLast(5)),
            )
        }
    }

    private companion object {
        const val SEARCH_LIMIT = 12
    }
}
