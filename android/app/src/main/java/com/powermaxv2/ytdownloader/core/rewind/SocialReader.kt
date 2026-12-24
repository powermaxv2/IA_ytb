package com.powermaxv2.ytdownloader.core.rewind

import android.util.JsonReader
import android.util.JsonToken
import java.io.InputStream
import java.io.PushbackReader
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/**
 * Reads the JSON files of an export, one after the other, and keeps the dated events only: never the text of a message.
 * The apps rename and move these files without notice, so an event is recognised by the fields of its record rather
 * than by the exact place of its file. Not thread-safe. [onLines] is told the number of records read, now and then.
 */
class SocialReader(private val zone: ZoneId, private val maxEvents: Int = MAX_EVENTS, private val onLines: (Int) -> Unit = {}) {
    private class Raw(val event: SocialEvent, val thread: String?)

    private val found = RewindApp.entries.associateWith { ArrayList<Raw>() }
    private var kept = 0

    /** The same few names come back all along: one String each. */
    private val names = HashMap<String, String>()
    private val people = HashMap<String, LinkedHashSet<String>>()
    private val servers = HashMap<String, String>()
    private val channels = HashMap<String, String>()

    var lines = 0
        private set
    var truncated = false
        private set

    /** Reads the JSON [input], the file [name] of the export (with its folders). Throws on a damaged file; what was read before stays. */
    fun add(name: String, input: InputStream) {
        val chars = PushbackReader(input.reader(Charsets.UTF_8).buffered(), 1)
        val first = chars.read()
        if (first < 0) return
        if (first != 0xFEFF) chars.unread(first)
        val reader = JsonReader(chars)
        reader.isLenient = true
        walk(reader, name.replace('\\', '/'), ArrayList())
    }

    private fun walk(r: JsonReader, file: String, path: ArrayList<String>) {
        when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                if (path.size > MAX_DEPTH) return r.skipValue()
                r.beginObject()
                while (r.hasNext()) {
                    path.add(r.nextName())
                    walk(r, file, path)
                    path.removeAt(path.lastIndex)
                }
                r.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                r.beginArray()
                while (r.hasNext()) {
                    if (r.peek() == JsonToken.BEGIN_OBJECT) {
                        val left = intArrayOf(MAX_FIELDS)
                        @Suppress("UNCHECKED_CAST")
                        record(file, path, value(r, 0, left) as Map<String, Any?>)
                        if (++lines % 500 == 0) onLines(lines)
                    } else {
                        r.skipValue()
                    }
                }
                r.endArray()
            }
            JsonToken.STRING, JsonToken.NUMBER -> scalar(file, path, r.nextString())
            else -> r.skipValue()
        }
    }

    /** A value whole, its keys in lowercase; what is beyond the limits is left out. */
    private fun value(r: JsonReader, depth: Int, left: IntArray): Any? {
        if (left[0]-- <= 0 || depth > 8) {
            r.skipValue()
            return null
        }
        return when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                val map = LinkedHashMap<String, Any?>()
                r.beginObject()
                while (r.hasNext()) map[r.nextName().lowercase(Locale.ROOT)] = value(r, depth + 1, left)
                r.endObject()
                map
            }
            JsonToken.BEGIN_ARRAY -> {
                val list = ArrayList<Any?>()
                r.beginArray()
                while (r.hasNext()) list.add(value(r, depth + 1, left))
                r.endArray()
                list
            }
            JsonToken.BOOLEAN -> r.nextBoolean()
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            else -> {
                r.skipValue()
                null
            }
        }
    }

    // MARK: - One record

    private fun record(file: String, path: List<String>, m: Map<String, Any?>) {
        when {
            "ts" in m && "ms_played" in m || "endtime" in m && "msplayed" in m -> spotify(m)
            "header" in m && "time" in m && "title" in m -> youTube(m)
            "timestamp" in m && "contents" in m -> discord(file, m)
            "created" in m && ("media type" in m || "issender" in m || "from" in m || "to" in m) -> snapchat(file, path, m)
            "timestamp_ms" in m && "sender_name" in m -> instagramMessage(file, m)
            "string_list_data" in m || "label_values" in m -> instagram(file, path, m)
            path.lastOrNull()?.lowercase(Locale.ROOT) == "participants" && "name" in m ->
                str(m, "name")?.let { people.getOrPut(folder(file)) { LinkedHashSet() } += latin(it) }
            "date" in m -> tikTok(path, m)
        }
    }

    private fun spotify(m: Map<String, Any?>) {
        val time = clock(str(m, "ts") ?: str(m, "endtime")) ?: return
        val ms = (str(m, "ms_played") ?: str(m, "msplayed"))?.toDoubleOrNull()?.toLong()?.takeIf { it in 1..MAX_PLAY_MS } ?: return
        val track = str(m, "master_metadata_track_name") ?: str(m, "trackname") ?: str(m, "episode_name")
        val artist = str(m, "master_metadata_album_artist_name") ?: str(m, "artistname") ?: str(m, "episode_show_name")
        keep(RewindApp.SPOTIFY, SocialEvent(time, EventKind.PLAY, artist, track, ms, skipped = m["skipped"] == true || ms < 30_000))
    }

    private fun youTube(m: Map<String, Any?>) {
        // YouTube Music has its own lines in the same file, and so do the ads.
        if (str(m, "header") != "YouTube" || "details" in m) return
        if (str(m, "titleurl")?.contains("watch?v=") != true) return
        val time = clock(str(m, "time")) ?: return
        val channel = ((m["subtitles"] as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("name") as? String
        val title = str(m, "title")?.replace(WATCHED, "")?.takeUnless { it.startsWith("http") }
        keep(RewindApp.YOUTUBE, SocialEvent(time, EventKind.VIEW, channel, title))
    }

    private fun discord(file: String, m: Map<String, Any?>) {
        val time = clock(str(m, "timestamp")) ?: return
        val words = str(m, "contents")?.split(BLANK)?.count { it.isNotEmpty() } ?: 0
        keep(RewindApp.DISCORD, SocialEvent(time, EventKind.MESSAGE_SENT, size = words.toLong()), channelOf(file))
    }

    private fun snapchat(file: String, path: List<String>, m: Map<String, Any?>) {
        val time = clock(str(m, "created")) ?: return
        val key = path.lastOrNull().orEmpty()
        val box = key.lowercase(Locale.ROOT)
        // Either one list per friend, or (older files) one of what was sent and one of what was received.
        val mailbox = "history" in box && ("sent" in box || "received" in box)
        val sent = if (mailbox) "sent" in box else m["issender"] == true || "from" !in m && "to" in m
        val friend = if (!mailbox && key.isNotEmpty()) key else if (sent) str(m, "to") else str(m, "from")
        val chat = "chat" in file.substringAfterLast('/').lowercase(Locale.ROOT) || "chat" in box && mailbox
        val kind = when {
            chat && sent -> EventKind.MESSAGE_SENT
            chat -> EventKind.MESSAGE_RECEIVED
            sent -> EventKind.SNAP_SENT
            else -> EventKind.SNAP_RECEIVED
        }
        keep(RewindApp.SNAPCHAT, SocialEvent(time, kind, friend))
    }

    private fun instagramMessage(file: String, m: Map<String, Any?>) {
        val time = clock(str(m, "timestamp_ms")) ?: return
        val sender = latin(str(m, "sender_name") ?: return)
        val thread = folder(file)
        people.getOrPut(thread) { LinkedHashSet() } += sender
        // Who is "me" is known at the end only.
        keep(RewindApp.INSTAGRAM, SocialEvent(time, EventKind.MESSAGE_RECEIVED, sender), thread)
    }

    private fun instagram(file: String, path: List<String>, m: Map<String, Any?>) {
        val place = (file + "/" + path.joinToString("/")).lowercase(Locale.ROOT)
        val data = (m["string_list_data"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val time = clock(data?.get("timestamp") as? String ?: str(m, "timestamp")) ?: return
        val kind = when {
            "liked_" in place || "likes_" in place -> EventKind.LIKE
            FOLLOWERS.containsMatchIn(file.lowercase(Locale.ROOT)) -> EventKind.FOLLOWER
            else -> return
        }
        val who = str(m, "title")?.takeIf { it.isNotBlank() } ?: username(m["label_values"], 0) ?: data?.get("value") as? String
        keep(RewindApp.INSTAGRAM, SocialEvent(time, kind, who?.let(::latin)))
    }

    /** The account in the nested "label_values" of the recent files; the labels are in the user's language. */
    private fun username(node: Any?, depth: Int): String? {
        if (depth > 8) return null
        return when (node) {
            is List<*> -> node.firstNotNullOfOrNull { username(it, depth + 1) }
            is Map<*, *> -> {
                val label = (node["label"] as? String)?.let(::latin)?.lowercase(Locale.ROOT)
                val value = node["value"] as? String
                if (label != null && !value.isNullOrBlank() && USERNAME.any { it == label }) {
                    value
                } else {
                    node.values.firstNotNullOfOrNull { if (it is List<*> || it is Map<*, *>) username(it, depth + 1) else null }
                }
            }
            else -> null
        }
    }

    private fun tikTok(path: List<String>, m: Map<String, Any?>) {
        val list = path.lastOrNull()?.lowercase(Locale.ROOT).orEmpty()
        val place = path.joinToString("/").lowercase(Locale.ROOT)
        val time = clock(str(m, "date")) ?: return
        val event = when {
            "chat history with" in list && "from" in m -> {
                val friend = path.last().trim().trimEnd(':').substring("chat history with".length).trim()
                val mine = str(m, "from") != friend
                SocialEvent(time, if (mine) EventKind.MESSAGE_SENT else EventKind.MESSAGE_RECEIVED, friend)
            }
            // "Videos/VideoList" are the ones they posted.
            list == "videolist" && ("watch" in place || "browsing" in place) -> SocialEvent(time, EventKind.VIEW)
            list == "itemfavoritelist" -> SocialEvent(time, EventKind.LIKE)
            list == "searchlist" -> SocialEvent(time, EventKind.SEARCH, what = str(m, "searchterm")?.trim()?.takeIf { it.isNotEmpty() })
            list == "sharehistorylist" -> SocialEvent(time, EventKind.SHARE)
            list == "fanslist" -> SocialEvent(time, EventKind.FOLLOWER)
            else -> return
        }
        keep(RewindApp.TIKTOK, event)
    }

    /** Discord's names of servers: in each channel.json, or in index.json ("general in My server"). */
    private fun scalar(file: String, path: List<String>, text: String) {
        val name = file.substringAfterLast('/').lowercase(Locale.ROOT)
        when {
            name == "channel.json" && path == GUILD_NAME -> servers[channelOf(file)] = text
            name == "index.json" && path.size == 1 && path[0].all(Char::isDigit) && " in " in text ->
                channels[path[0]] = text.substringAfterLast(" in ").trim()
        }
    }

    private fun keep(app: RewindApp, event: SocialEvent, thread: String? = null) {
        if (kept >= maxEvents) {
            truncated = true
            return
        }
        kept++
        found.getValue(app) += Raw(event.copy(who = event.who?.let(::one), what = event.what?.take(120)?.let(::one)), thread?.let(::one))
    }

    private fun one(s: String): String = names.getOrPut(s) { s }

    // MARK: - All of it

    /** What was read, for the app that has the most of it; null when nothing was recognised. */
    fun result(): SocialData? {
        val (app, raw) = found.maxByOrNull { it.value.size }!!
        if (raw.isEmpty()) return null
        val events = when (app) {
            RewindApp.INSTAGRAM -> instagramEvents(raw)
            RewindApp.DISCORD -> raw.map { it.event.copy(who = servers[it.thread] ?: channels[it.thread]) }
            else -> raw.map { it.event }
        }
        // Several files chosen at once may overlap.
        return SocialData(app, if (app == RewindApp.DISCORD) events else events.distinct(), truncated)
    }

    /** The owner of the file is the one who is in the most discussions; in a single one, Instagram names them last. */
    private fun instagramEvents(raw: List<Raw>): List<SocialEvent> {
        val threads = people.filterKeys { k -> raw.any { it.thread == k } }
        val presence = threads.values.flatten().groupingBy { it }.eachCount()
        val best = presence.values.maxOrNull()
        val me = if (threads.size == 1) threads.values.first().lastOrNull() else presence.entries.firstOrNull { it.value == best }?.key
        return raw.map { r ->
            val thread = r.thread ?: return@map r.event
            if (r.event.who != me) return@map r.event
            val others = threads[thread].orEmpty().filter { it != me }
            r.event.copy(kind = EventKind.MESSAGE_SENT, who = others.singleOrNull())
        }
    }

    // MARK: - Fields

    private fun str(m: Map<String, Any?>, key: String): String? = m[key] as? String

    /** Folder of a discussion: "…/inbox/lea_123/message_1.json" → "…/inbox/lea_123". */
    private fun folder(file: String): String = file.substringBeforeLast('/', file)

    /** "Messages/c123/messages.json" → "123". */
    private fun channelOf(file: String): String = folder(file).substringAfterLast('/').removePrefix("c")

    /** Instagram writes each byte of its UTF-8 as a character: "InÃ¨s" is "Inès". */
    private fun latin(s: String): String {
        if (s.none { it.code in 0x80..0xFF } || s.any { it.code > 0xFF }) return s
        val fixed = String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        return if ('\uFFFD' in fixed) s else fixed
    }

    /** A date of any of the apps on the phone's clock, or null. Without a zone, they are in UTC. */
    private fun clock(text: String?): Long? {
        val epoch = SocialTime.epoch(text ?: return null) ?: return null
        return epoch + zone.rules.getOffset(Instant.ofEpochSecond(epoch)).totalSeconds
    }

    private companion object {
        const val MAX_EVENTS = 1_000_000
        const val MAX_DEPTH = 40
        const val MAX_FIELDS = 3_000
        const val MAX_PLAY_MS = 24L * 3_600_000
        val GUILD_NAME = listOf("guild", "name")
        val BLANK = Regex("\\s+")
        val FOLLOWERS = Regex("(^|/)followers(_\\d+)?\\.json$")
        val WATCHED = Regex("^(Vous avez regardé|A regardé|Watched|Has visto|Hai guardato)[\\s\\u00A0]+")
        val USERNAME = setOf("username", "nom d'utilisateur", "nom d’utilisateur", "nom de profil")
    }
}

object SocialTime {
    private val DATE = Regex("""(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?)?\s*(Z|UTC|[+-]\d{2}:?\d{2})?""")

    /** Seconds since 1970 of "1671822660", "1671822660000", "2022-12-23 19:11:00", "2022-12-23T19:11:00.123Z", "… UTC", "…+00:00". */
    fun epoch(text: String): Long? {
        val s = text.trim()
        s.toLongOrNull()?.let { n ->
            val seconds = if (n > 100_000_000_000L) n / 1_000 else n
            return seconds.takeIf { it in OLDEST..NEWEST }
        }
        val g = DATE.matchEntire(s)?.groupValues ?: return null
        val local = runCatching {
            LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, g[6].toIntOrNull() ?: 0)
        }.getOrNull() ?: return null
        val offset = g[7].takeIf { it.startsWith("+") || it.startsWith("-") }?.replace(":", "")?.let {
            val minutes = it.substring(1, 3).toInt() * 60 + it.substring(3).toInt()
            if (it[0] == '-') -minutes else minutes
        } ?: 0
        return (local.toEpochSecond(ZoneOffset.UTC) - offset * 60L).takeIf { it in OLDEST..NEWEST }
    }

    /** 2000 to 2100: a date out of it is a missing one ("1970-01-01"). */
    private const val OLDEST = 946_684_800L
    private const val NEWEST = 4_102_444_800L
}
