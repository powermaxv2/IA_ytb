package com.powermaxv2.ytdownloader.core.ytplayer

import com.powermaxv2.ytdownloader.core.DownloadError
import com.powermaxv2.ytdownloader.core.forEachObject
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.num
import com.powermaxv2.ytdownloader.core.str
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.roundToInt

// Pure models and parsers for the Lecteur YouTube tool: input detection (URL vs search query),
// yt-dlp stream extraction (progressive, HLS, adaptive video+audio, audio-only), chapters and search results.

/** Parsed user input from the search / link field. */
sealed interface YouTubeInput {
    data object Empty : YouTubeInput
    data class Video(val videoId: String, val watchUrl: String, val startSeconds: Int = 0) : YouTubeInput
    data class Search(val query: String) : YouTubeInput
    data class UnsupportedUrl(val url: String) : YouTubeInput

    companion object {
        private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        private val bareUrlRegex = Regex(
            """^(www\.|m\.|mobile\.|music\.)?(youtube\.com|youtu\.be)/\S+$""",
            RegexOption.IGNORE_CASE,
        )
        private val otherBareUrlRegex = Regex(
            """^(www\.|m\.|mobile\.)?(instagram\.com|x\.com|twitter\.com|tiktok\.com|snapchat\.com|facebook\.com|fb\.watch|vimeo\.com|dailymotion\.com|twitch\.tv)/\S+$""",
            RegexOption.IGNORE_CASE,
        )
        private val videoIdRegex = Regex("""^[A-Za-z0-9_-]{11}$""")
        private val hmsRegex = Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?""", RegexOption.IGNORE_CASE)

        /** Classifies [raw] as a YouTube video link, an unsupported external link, or a YouTube search query. */
        fun parse(raw: String): YouTubeInput {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return Empty

            val foundUrl = urlRegex.find(trimmed)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', '»')
                ?: when {
                    bareUrlRegex.matches(trimmed) -> "https://$trimmed"
                    otherBareUrlRegex.matches(trimmed) -> "https://$trimmed"
                    else -> null
                }

            if (foundUrl == null) {
                return Search(trimmed)
            }

            val uri = runCatching { URI(foundUrl) }.getOrNull() ?: return UnsupportedUrl(foundUrl)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "https" && scheme != "http") return UnsupportedUrl(foundUrl)
            val host = uri.host?.lowercase(Locale.ROOT) ?: return UnsupportedUrl(foundUrl)

            val isYouTube = host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
            if (!isYouTube) return UnsupportedUrl(foundUrl)

            val id = extractVideoId(host, uri) ?: return UnsupportedUrl(foundUrl)
            val start = extractStartSeconds(uri)
            return Video(
                videoId = id,
                watchUrl = canonicalWatchUrl(id),
                startSeconds = start,
            )
        }

        fun canonicalWatchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

        fun isValidVideoId(id: String?): Boolean = id != null && videoIdRegex.matches(id)

        private fun extractVideoId(host: String, uri: URI): String? {
            val segments = (uri.path ?: "").split('/').filter { it.isNotEmpty() }
            val query = parseQuery(uri.rawQuery)

            val candidate = when {
                host == "youtu.be" -> segments.firstOrNull()
                segments.firstOrNull() == "watch" -> query["v"]
                segments.size >= 2 && segments[0] in setOf("shorts", "embed", "live", "v") -> segments[1]
                else -> query["v"]
            }
            return candidate?.takeIf { videoIdRegex.matches(it) }
        }

        private fun extractStartSeconds(uri: URI): Int {
            val query = parseQuery(uri.rawQuery)
            val raw = query["t"] ?: query["start"] ?: return 0
            return parseTimestampSeconds(raw)
        }

        internal fun parseTimestampSeconds(raw: String): Int {
            val clean = raw.trim()
            if (clean.isEmpty()) return 0
            clean.toIntOrNull()?.let { return it.coerceAtLeast(0) }
            val match = hmsRegex.matchEntire(clean) ?: return 0
            val h = match.groupValues[1].toIntOrNull() ?: 0
            val m = match.groupValues[2].toIntOrNull() ?: 0
            val s = match.groupValues[3].toIntOrNull() ?: 0
            return (h * 3600 + m * 60 + s).coerceAtLeast(0)
        }

        private fun parseQuery(rawQuery: String?): Map<String, String> {
            if (rawQuery.isNullOrBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (pair in rawQuery.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = runCatching { URLDecoder.decode(pair.substring(0, eq), "UTF-8") }.getOrNull() ?: continue
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrNull() ?: ""
                out[k] = v
            }
            return out
        }
    }
}

enum class StreamKind {
    /** Single HTTPS file containing both video and audio (e.g. YouTube progressive MP4). */
    PROGRESSIVE,

    /** Single HLS (.m3u8) manifest containing video and audio. */
    HLS,

    /** Adaptive video-only HTTPS track paired with a separate audio-only HTTPS track via MergingMediaSource. */
    ADAPTIVE_MERGED,

    /** Audio-only HTTPS track (for music/podcasts or low data usage). */
    AUDIO_ONLY,
}

data class StreamOption(
    val id: String,
    val label: String,
    val badge: String?,
    val height: Int?,
    val fps: Int,
    val videoUrl: String?,
    val audioUrl: String?,
    val kind: StreamKind,
    val headers: Map<String, String> = emptyMap(),
) {
    val isAudioOnly: Boolean get() = kind == StreamKind.AUDIO_ONLY
}

data class VideoChapter(
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double,
) {
    val startMs: Long get() = (startSeconds * 1000.0).toLong().coerceAtLeast(0L)
}

data class WatchableVideo(
    val id: String,
    val title: String,
    val channel: String?,
    val durationSeconds: Double?,
    val viewCount: Double?,
    val uploadDate: String?,
    val description: String?,
    val thumbnail: String?,
    val watchUrl: String,
    val chapters: List<VideoChapter>,
    val streams: List<StreamOption>,
    val defaultStreamId: String,
    val initialPositionMs: Long = 0L,
) {
    fun streamById(id: String?): StreamOption =
        streams.firstOrNull { it.id == id }
            ?: streams.firstOrNull { it.id == defaultStreamId }
            ?: streams.first()

    /** Turns yt-dlp's "YYYYMMDD" into "12 avr. 2025", or null if absent/malformed. */
    fun formattedDate(): String? {
        val raw = uploadDate?.trim() ?: return null
        if (raw.length != 8 || !raw.all { it.isDigit() }) return null
        val year = raw.substring(0, 4)
        val month = raw.substring(4, 6).toIntOrNull() ?: return null
        val day = raw.substring(6, 8).toIntOrNull() ?: return null
        val months = arrayOf(
            tr("janv."), tr("févr."), tr("mars"), tr("avr."), tr("mai"), tr("juin"),
            tr("juil."), tr("août"), tr("sept."), tr("oct."), tr("nov."), tr("déc."),
        )
        if (month !in 1..12 || day !in 1..31) return null
        return "$day ${months[month - 1]} $year"
    }
}

data class YouTubeSearchResult(
    val id: String,
    val title: String,
    val channel: String?,
    val durationSeconds: Double?,
    val viewCount: Double?,
    val thumbnail: String?,
    val watchUrl: String,
)

/** Extracts playable HTTPS stream options and metadata from a yt-dlp `-J` video JSON object. */
object YouTubeStreams {
    private val allowedHeaders = setOf("User-Agent", "Accept", "Accept-Language", "Referer")
    private val playableProtocols = setOf("https", "m3u8", "m3u8_native")

    /** Speed presets shown in the player controls. */
    val speedPresets: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    fun formatSpeed(speed: Float): String = when (speed) {
        0.5f -> "0,5×"
        0.75f -> "0,75×"
        1f -> "1×"
        1.25f -> "1,25×"
        1.5f -> "1,5×"
        2f -> "2×"
        else -> String.format(Lang.locale, "%.2g×", speed)
    }

    private data class RawFormat(
        val id: String,
        val url: String,
        val protocol: String,
        val ext: String,
        val vcodec: String?,
        val acodec: String?,
        val width: Int?,
        val height: Int?,
        val fps: Int,
        val tbr: Double,
        val abr: Double,
        val hasDrm: Boolean,
        val headers: Map<String, String>,
    ) {
        val hasVideo: Boolean get() = vcodec != null && vcodec != "none" && ext != "mhtml"
        val hasAudio: Boolean get() = acodec != null && acodec != "none"
        val isHls: Boolean get() = protocol == "m3u8" || protocol == "m3u8_native" || url.contains(".m3u8")
        val shortSide: Int? get() = if (width != null && height != null) minOf(width, height) else height
    }

    fun parse(json: JSONObject, fallbackUrl: String, startSeconds: Int = 0): WatchableVideo {
        val rawFormats = mutableListOf<RawFormat>()
        var sawDrm = json.optBoolean("has_drm", false)

        val topHeaders = extractHeaders(json.optJSONObject("http_headers"))
        json.optJSONArray("formats")?.forEachObject { _, f ->
            if (isDrm(f)) {
                sawDrm = true
                return@forEachObject
            }
            parseRawFormat(f, topHeaders)?.let { rawFormats += it }
        }
        if (rawFormats.isEmpty()) {
            if (isDrm(json)) sawDrm = true
            else parseRawFormat(json, topHeaders)?.let { rawFormats += it }
        }

        if (rawFormats.isEmpty()) {
            if (sawDrm) {
                throw DownloadError(tr("Cette vidéo est protégée (DRM) : elle ne peut pas être lue ici."))
            }
            throw DownloadError(tr("Aucun flux vidéo lisible trouvé pour cette vidéo YouTube."))
        }

        // Best HTTPS audio-only stream: prefer AAC/M4A (hardware decoded everywhere), then Opus/WebM.
        val bestAudio = rawFormats
            .filter { !it.hasVideo && it.hasAudio && !it.isHls }
            .maxWithOrNull(
                compareBy<RawFormat>(
                    { audioCodecRank(it) },
                    { it.abr.takeIf { v -> v > 0 } ?: it.tbr },
                ),
            )

        val streams = mutableListOf<StreamOption>()

        // Group playable video formats by display resolution (short side handles Shorts cleanly).
        val progressiveByP = rawFormats
            .filter { it.hasVideo && it.hasAudio && it.shortSide != null }
            .groupBy { it.shortSide!! }

        val adaptiveVideoByP = if (bestAudio != null) {
            rawFormats
                .filter { it.hasVideo && !it.hasAudio && !it.isHls && it.shortSide != null }
                .groupBy { it.shortSide!! }
        } else {
            emptyMap()
        }

        val allHeights = (progressiveByP.keys + adaptiveVideoByP.keys).sortedDescending()
        for (p in allHeights) {
            // Prefer adaptive H.264/VP9 + bestAudio for > 360p (higher quality), or progressive MP4/HLS when available.
            val prog = progressiveByP[p]?.maxWithOrNull(
                compareBy<RawFormat>({ !it.isHls }, { videoCodecRank(it) }, { it.fps }, { it.tbr }),
            )
            val adapt = adaptiveVideoByP[p]?.maxWithOrNull(
                compareBy<RawFormat>({ videoCodecRank(it) }, { it.fps }, { it.tbr }),
            )

            // Prefer progressive non-HLS at <= 360p for instant single-stream start; otherwise prefer adaptive for best reliability/clarity, falling back to progressive/HLS.
            val chosen = when {
                prog != null && !prog.isHls && (p <= 360 || adapt == null) -> StreamOption(
                    id = "${p}p",
                    label = "${p}p",
                    badge = qualityBadge(p, prog.fps),
                    height = p,
                    fps = prog.fps,
                    videoUrl = prog.url,
                    audioUrl = null,
                    kind = StreamKind.PROGRESSIVE,
                    headers = prog.headers,
                )
                adapt != null && bestAudio != null -> StreamOption(
                    id = "${p}p",
                    label = "${p}p",
                    badge = qualityBadge(p, adapt.fps),
                    height = p,
                    fps = adapt.fps,
                    videoUrl = adapt.url,
                    audioUrl = bestAudio.url,
                    kind = StreamKind.ADAPTIVE_MERGED,
                    headers = mergeHeaders(adapt.headers, bestAudio.headers),
                )
                prog != null -> StreamOption(
                    id = "${p}p",
                    label = "${p}p",
                    badge = qualityBadge(p, prog.fps),
                    height = p,
                    fps = prog.fps,
                    videoUrl = prog.url,
                    audioUrl = null,
                    kind = if (prog.isHls) StreamKind.HLS else StreamKind.PROGRESSIVE,
                    headers = prog.headers,
                )
                else -> null
            }
            if (chosen != null) streams += chosen
        }

        // Fallback if a live stream or direct HLS manifest did not announce height.
        if (streams.isEmpty()) {
            val unsized = rawFormats
                .filter { it.hasVideo && it.hasAudio }
                .maxWithOrNull(compareBy<RawFormat>({ it.isHls }, { it.tbr }))
            if (unsized != null) {
                streams += StreamOption(
                    id = "auto",
                    label = tr("Auto"),
                    badge = if (unsized.isHls) tr("Direct") else null,
                    height = null,
                    fps = unsized.fps,
                    videoUrl = unsized.url,
                    audioUrl = null,
                    kind = if (unsized.isHls) StreamKind.HLS else StreamKind.PROGRESSIVE,
                    headers = unsized.headers,
                )
            }
        }

        // Always offer an audio-only mode when an audio stream exists.
        if (bestAudio != null) {
            val audioBadge = when {
                bestAudio.ext.equals("m4a", true) || bestAudio.acodec?.startsWith("mp4a", true) == true -> "M4A"
                bestAudio.acodec?.contains("opus", true) == true -> "Opus"
                else -> bestAudio.ext.uppercase(Locale.ROOT).takeIf { it.isNotBlank() }
            }
            streams += StreamOption(
                id = "audio",
                label = tr("Audio"),
                badge = audioBadge,
                height = null,
                fps = 0,
                videoUrl = null,
                audioUrl = bestAudio.url,
                kind = StreamKind.AUDIO_ONLY,
                headers = bestAudio.headers,
            )
        }

        if (streams.isEmpty()) {
            throw DownloadError(tr("Aucun flux compatible trouvé pour cette vidéo."))
        }

        val videoStreams = streams.filterNot { it.isAudioOnly }
        val defaultStream = videoStreams.firstOrNull { (it.height ?: 0) <= 720 }
            ?: videoStreams.lastOrNull()
            ?: streams.first()

        val id = json.str("id")?.takeIf { it.isNotBlank() } ?: ""
        val watchUrl = if (YouTubeInput.isValidVideoId(id)) {
            YouTubeInput.canonicalWatchUrl(id)
        } else {
            json.str("webpage_url")?.takeIf { it.startsWith("https://") } ?: fallbackUrl
        }
        val chapters = parseChapters(json)
        val duration = json.num("duration")
        val safeStartMs = if (startSeconds > 0) {
            val maxMs = duration?.let { (it * 1000.0).toLong() } ?: Long.MAX_VALUE
            (startSeconds * 1000L).coerceAtMost(maxMs)
        } else {
            0L
        }

        return WatchableVideo(
            id = id,
            title = json.str("title") ?: json.str("fulltitle") ?: tr("Sans titre"),
            channel = json.str("channel") ?: json.str("uploader"),
            durationSeconds = duration,
            viewCount = json.num("view_count"),
            uploadDate = json.str("upload_date"),
            description = json.str("description")?.trim()?.takeIf { it.isNotEmpty() },
            thumbnail = safeHttps(json.str("thumbnail"))
                ?: id.takeIf { YouTubeInput.isValidVideoId(it) }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
            watchUrl = watchUrl,
            chapters = chapters,
            streams = streams,
            defaultStreamId = defaultStream.id,
            initialPositionMs = safeStartMs,
        )
    }

    private fun parseRawFormat(o: JSONObject, fallbackHeaders: Map<String, String>): RawFormat? {
        val url = safeHttps(o.str("url")) ?: return null
        val protocol = (o.str("protocol") ?: "https").lowercase(Locale.ROOT)
        if (protocol !in playableProtocols) return null
        val ext = (o.str("ext") ?: "").lowercase(Locale.ROOT)
        if (ext == "mhtml") return null
        val headers = mergeHeaders(fallbackHeaders, extractHeaders(o.optJSONObject("http_headers")))
        return RawFormat(
            id = o.str("format_id") ?: "",
            url = url,
            protocol = protocol,
            ext = ext,
            vcodec = o.str("vcodec"),
            acodec = o.str("acodec"),
            width = o.num("width")?.toInt(),
            height = o.num("height")?.toInt(),
            fps = (o.num("fps") ?: 0.0).roundToInt(),
            tbr = o.num("tbr") ?: 0.0,
            abr = o.num("abr") ?: 0.0,
            hasDrm = isDrm(o),
            headers = headers,
        )
    }

    private fun parseChapters(json: JSONObject): List<VideoChapter> {
        val arr = json.optJSONArray("chapters") ?: return emptyList()
        val out = mutableListOf<VideoChapter>()
        arr.forEachObject { _, item ->
            val title = item.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEachObject
            val start = item.num("start_time") ?: return@forEachObject
            val end = item.num("end_time") ?: start
            out += VideoChapter(title = title, startSeconds = start.coerceAtLeast(0.0), endSeconds = end.coerceAtLeast(start))
        }
        return out
    }

    /** Hardware-decode preference on Android: H.264 > VP9 > AV1 > other. */
    private fun videoCodecRank(f: RawFormat): Int {
        val c = (f.vcodec ?: "").lowercase(Locale.ROOT)
        return when {
            c.startsWith("avc") || c.startsWith("h264") -> 4
            c.startsWith("vp9") || c.startsWith("vp09") -> 3
            c.startsWith("av01") || c.startsWith("av1") -> 2
            else -> 1
        }
    }

    /** Audio preference for universal ExoPlayer compatibility: AAC (M4A) > Opus > other. */
    private fun audioCodecRank(f: RawFormat): Int {
        val c = (f.acodec ?: "").lowercase(Locale.ROOT)
        return when {
            c.startsWith("mp4a") || f.ext == "m4a" -> 3
            c.contains("opus") -> 2
            else -> 1
        }
    }

    private fun qualityBadge(p: Int, fps: Int): String? = when {
        p >= 2160 -> "4K"
        p >= 1440 -> "2K"
        fps >= 50 -> "${fps}fps"
        p >= 1080 -> "HD"
        else -> null
    }

    private fun isDrm(o: JSONObject): Boolean {
        val raw = o.opt("has_drm") ?: return false
        return when (raw) {
            is Boolean -> raw
            is String -> raw.equals("true", ignoreCase = true) || raw.equals("maybe", ignoreCase = true)
            else -> false
        }
    }

    private fun extractHeaders(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (name in allowedHeaders) {
            val value = obj.str(name)?.takeIf { it.isNotBlank() && '\n' !in it && '\r' !in it } ?: continue
            out[name] = value
        }
        return out
    }

    private fun mergeHeaders(base: Map<String, String>, extra: Map<String, String>): Map<String, String> {
        if (extra.isEmpty()) return base
        if (base.isEmpty()) return extra
        return LinkedHashMap<String, String>(base).apply { putAll(extra) }
    }

    internal fun safeHttps(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        return trimmed.takeIf { it.startsWith("https://", ignoreCase = true) }
    }
}

/** Parses flat-playlist JSON returned by `yt-dlp -J --flat-playlist -- ytsearch12:<query>`. */
object YouTubeSearch {
    fun parse(json: JSONObject): List<YouTubeSearchResult> {
        val entries = json.optJSONArray("entries") ?: return emptyList()
        val seen = HashSet<String>()
        val out = mutableListOf<YouTubeSearchResult>()
        entries.forEachObject { _, e ->
            if (e.str("_type") == "playlist") return@forEachObject
            val id = e.str("id")?.takeIf { YouTubeInput.isValidVideoId(it) } ?: return@forEachObject
            if (!seen.add(id)) return@forEachObject
            val title = e.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEachObject
            val thumb = YouTubeStreams.safeHttps(e.str("thumbnail"))
                ?: lastHttpsThumbnail(e)
                ?: "https://i.ytimg.com/vi/$id/mqdefault.jpg"
            out += YouTubeSearchResult(
                id = id,
                title = title,
                channel = e.str("channel") ?: e.str("uploader"),
                durationSeconds = e.num("duration"),
                viewCount = e.num("view_count"),
                thumbnail = thumb,
                watchUrl = YouTubeInput.canonicalWatchUrl(id),
            )
        }
        return out
    }

    private fun lastHttpsThumbnail(o: JSONObject): String? {
        val arr = o.optJSONArray("thumbnails") ?: return null
        for (i in arr.length() - 1 downTo 0) {
            val url = YouTubeStreams.safeHttps(arr.optJSONObject(i)?.str("url"))
            if (url != null) return url
        }
        return null
    }
}
