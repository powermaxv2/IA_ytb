package com.powermaxv2.ytdownloader.core.ytplayer

import android.content.Context
import com.powermaxv2.ytdownloader.core.num
import com.powermaxv2.ytdownloader.core.str
import org.json.JSONArray
import org.json.JSONObject

/** One recently watched YouTube video remembered locally on the phone. */
data class WatchHistoryEntry(
    val id: String,
    val title: String,
    val channel: String?,
    val durationSeconds: Double?,
    val thumbnail: String?,
    val watchUrl: String,
    val lastPositionMs: Long = 0L,
    val watchedAt: Long = 0L,
) {
    /** 0…1 fraction of the video watched, for the subtle progress bar on history thumbnails. */
    val progressFraction: Float
        get() {
            val durMs = (durationSeconds ?: 0.0) * 1000.0
            if (durMs <= 0.0 || lastPositionMs <= 0L) return 0f
            return (lastPositionMs / durMs).toFloat().coerceIn(0f, 1f)
        }
}

/** Pure JSON codec for watch history (up to [MAX_ENTRIES] newest entries, kept only on device). */
object WatchHistoryCodec {
    const val MAX_ENTRIES = 20

    fun record(
        current: List<WatchHistoryEntry>,
        video: WatchableVideo,
        positionMs: Long,
        now: Long,
    ): List<WatchHistoryEntry> {
        val key = video.id.ifBlank { video.watchUrl }
        val entry = WatchHistoryEntry(
            id = key,
            title = video.title,
            channel = video.channel,
            durationSeconds = video.durationSeconds,
            thumbnail = video.thumbnail,
            watchUrl = video.watchUrl,
            lastPositionMs = positionMs.coerceAtLeast(0L),
            watchedAt = now,
        )
        return (listOf(entry) + current.filterNot { it.id == key || it.watchUrl == video.watchUrl })
            .take(MAX_ENTRIES)
    }

    fun updatePosition(
        current: List<WatchHistoryEntry>,
        idOrUrl: String,
        positionMs: Long,
    ): List<WatchHistoryEntry> = current.map { entry ->
        if (entry.id == idOrUrl || entry.watchUrl == idOrUrl) {
            entry.copy(lastPositionMs = positionMs.coerceAtLeast(0L))
        } else {
            entry
        }
    }

    fun remove(current: List<WatchHistoryEntry>, id: String): List<WatchHistoryEntry> =
        current.filterNot { it.id == id }

    fun encode(entries: List<WatchHistoryEntry>): String {
        val arr = JSONArray()
        entries.take(MAX_ENTRIES).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    e.channel?.let { put("channel", it) }
                    e.durationSeconds?.let { put("duration", it) }
                    e.thumbnail?.let { put("thumbnail", it) }
                    put("watchUrl", e.watchUrl)
                    put("lastPositionMs", e.lastPositionMs)
                    put("watchedAt", e.watchedAt)
                },
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<WatchHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<WatchHistoryEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("id")?.takeIf { it.isNotBlank() } ?: continue
            val title = o.str("title")?.takeIf { it.isNotBlank() } ?: continue
            val watchUrl = YouTubeStreams.safeHttps(o.str("watchUrl")) ?: continue
            out += WatchHistoryEntry(
                id = id,
                title = title,
                channel = o.str("channel"),
                durationSeconds = o.num("duration"),
                thumbnail = YouTubeStreams.safeHttps(o.str("thumbnail")),
                watchUrl = watchUrl,
                lastPositionMs = (o.num("lastPositionMs")?.toLong() ?: 0L).coerceAtLeast(0L),
                watchedAt = o.num("watchedAt")?.toLong() ?: 0L,
            )
        }
        return out.take(MAX_ENTRIES)
    }
}

/** Local SharedPreferences storage for the Lecteur YouTube watch history. */
class WatchHistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("gulp_yt_player", Context.MODE_PRIVATE)

    fun load(): List<WatchHistoryEntry> = WatchHistoryCodec.decode(prefs.getString(KEY_HISTORY, null))

    fun save(entries: List<WatchHistoryEntry>) {
        prefs.edit().putString(KEY_HISTORY, WatchHistoryCodec.encode(entries)).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private companion object {
        const val KEY_HISTORY = "history_v1"
    }
}
