package com.powermaxv2.ytdownloader.core.rewind

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The exports of each app, as their files are documented; small and made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SocialImportTest {
    private val paris = ZoneId.of("Europe/Paris")

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()) } }
        return out.toByteArray()
    }

    private fun read(vararg files: Pair<String, ByteArray>): SocialImport.Result {
        val run = SocialImport.Run(paris)
        files.forEach { (n, b) -> assertFalse(run.file(n, ByteArrayInputStream(b))) }
        return run.result()
    }

    private fun social(vararg files: Pair<String, ByteArray>): SocialData = (read(*files) as SocialImport.Result.Social).data

    private fun SocialData.kinds() = events.groupingBy { it.kind }.eachCount()

    @Test fun tikTok() {
        val json = """{"Your Activity":{"Watch History":{"VideoList":[{"Date":"2026-07-01 21:30:00","Link":"https://x"},{"Date":"2026-01-01 23:30:00","Link":"https://y"}]},
            "Like List":{"ItemFavoriteList":[{"date":"2026-07-01 21:31:00","link":"https://x"}]},
            "Searches":{"SearchList":[{"Date":"2026-07-01 21:32:00","SearchTerm":"chat qui parle"}]}},
            "Video":{"Videos":{"VideoList":[{"Date":"2026-07-01 10:00:00","Link":"mine"}]}},
            "Direct Message":{"Direct Messages":{"ChatHistory":{"Chat History with lea.b:":[{"Date":"2026-07-02 10:00:00","From":"moi","Content":"regarde"},
            {"Date":"2026-07-02 10:01:00","From":"lea.b","Content":"mdr"}]}}},"Profile":null}"""
        val data = social("TikTok_Data.zip" to zip("user_data_tiktok.json" to json))
        assertEquals(RewindApp.TIKTOK, data.app)
        assertEquals(
            mapOf(EventKind.VIEW to 2, EventKind.LIKE to 1, EventKind.SEARCH to 1, EventKind.MESSAGE_SENT to 1, EventKind.MESSAGE_RECEIVED to 1), data.kinds(),
        )
        // UTC in the file; an hour later in Paris in winter (so the day after), two in summer.
        assertEquals("2026-01-02", RewindPlan.dateOf(data.events.first().clock).toString())
        assertEquals(23 * 3_600 + 1_800L, data.events.first { it.kind == EventKind.VIEW && it != data.events.first() }.clock % 86_400)
        assertEquals("lea.b", data.events.first { it.kind == EventKind.MESSAGE_SENT }.who)
        assertEquals("chat qui parle", data.events.first { it.kind == EventKind.SEARCH }.what)
        // The older names, in a bare .json with a byte order mark.
        val old = """{"Activity":{"Video Browsing History":{"VideoList":[{"Date":"2023-07-01 21:30:00","Link":"a"}]}}}"""
        assertEquals(1, social("user_data.json" to "\uFEFF$old".toByteArray()).events.size)
    }

    @Test fun instagram() {
        fun thread(other: String, vararg senders: String) = """{"participants":[{"name":"$other"},{"name":"Max"}],"messages":[""" +
            senders.withIndex().joinToString(",") { (i, s) -> """{"sender_name":"$s","timestamp_ms":${1_780_000_000_000 + i * 60_000},"content":"yo"}""" } + "]}"
        val data = social(
            "a.zip" to zip(
                "your_instagram_activity/likes/liked_posts.json" to
                    """{"likes_media_likes":[{"title":"mamie.cuisine","string_list_data":[{"href":"h","value":"\u00f0\u009f\u0091\u008d","timestamp":1780000000}]}]}""",
                "your_instagram_activity/messages/inbox/ines_1/message_1.json" to thread("In\\u00c3\\u00a8s", "In\\u00c3\\u00a8s", "Max", "In\\u00c3\\u00a8s"),
                "media/photo.jpg" to "x".repeat(100_000),
            ),
            // The second archive of the same export.
            "b.zip" to zip(
                "your_instagram_activity/messages/inbox/tom_2/message_1.json" to thread("Tom", "Tom", "Max"),
                "connections/followers_and_following/followers_1.json" to """[{"title":"","string_list_data":[{"href":"h","value":"zoe","timestamp":1780000500}]}]""",
                "connections/followers_and_following/following.json" to
                    """{"relationships_following":[{"title":"","string_list_data":[{"href":"h","value":"bob","timestamp":1780000500}]}]}""",
            ),
        )
        assertEquals(RewindApp.INSTAGRAM, data.app)
        assertEquals(mapOf(EventKind.LIKE to 1, EventKind.MESSAGE_RECEIVED to 3, EventKind.MESSAGE_SENT to 2, EventKind.FOLLOWER to 1), data.kinds())
        assertEquals("mamie.cuisine", data.events.first { it.kind == EventKind.LIKE }.who)
        assertEquals(listOf("Inès", "Inès", "Tom"), data.events.filter { it.kind == EventKind.MESSAGE_RECEIVED }.mapNotNull { it.who }.sorted())
        assertEquals(setOf("Inès", "Tom"), data.events.filter { it.kind == EventKind.MESSAGE_SENT }.map { it.who }.toSet())
        // The recent shape, with labels in the user's language.
        val recent = """[{"timestamp":1780000000,"media":[],"label_values":[{"label":"URL","value":"https://i"},
            {"title":"Propri\u00c3\u00a9taire","dict":[{"title":"","dict":[{"label":"Nom","value":"Le Chat"},{"label":"Nom d'utilisateur","value":"chat.du.jour"}]}]}],"fbid":"1"}]"""
        assertEquals("chat.du.jour", social("z.zip" to zip("likes/liked_posts.json" to recent)).events.single().who)
    }

    @Test fun spotify() {
        val data = social(
            "s.zip" to zip(
                "Spotify Extended Streaming History/Streaming_History_Audio_2026_1.json" to
                    """[{"ts":"2026-03-01T07:10:00Z","ms_played":180000,"master_metadata_track_name":"Néon bleu","master_metadata_album_artist_name":"Les Néons","skipped":false,"offline":null},
                    {"ts":"2026-03-01T07:12:00Z","ms_played":4000,"master_metadata_track_name":"Lundi","master_metadata_album_artist_name":"Mira","skipped":true},
                    {"ts":"2026-03-01T07:40:00Z","ms_played":900000,"master_metadata_track_name":null,"episode_name":"Ep 1","episode_show_name":"Le Pod"},
                    {"ts":"2026-03-01T07:40:00Z","ms_played":0,"master_metadata_track_name":"Rien"}]""",
            ),
        )
        assertEquals(RewindApp.SPOTIFY, data.app)
        assertEquals(listOf("Les Néons", "Mira", "Le Pod"), data.events.map { it.who })
        assertEquals(listOf(false, true, false), data.events.map { it.skipped })
        val account = social("StreamingHistory_music_0.json" to """[{"endTime":"2026-03-01 07:10","artistName":"A","trackName":"T","msPlayed":60000}]""".toByteArray())
        assertEquals(60_000L, account.events.single().size)
    }

    @Test fun youTube() {
        fun line(title: String, more: String = "", header: String = "YouTube") =
            """{"header":"$header","title":"$title","titleUrl":"https://www.youtube.com/watch?v\u003dabc","time":"2026-03-01T20:10:00.123Z","products":["YouTube"]$more}"""
        val json = "[" + listOf(
            line("Vous avez regardé Réparer un évier", ""","subtitles":[{"name":"Bricole","url":"u"}]"""),
            line("Watched an ad", ""","details":[{"name":"From Google Ads"}]"""),
            line("Vous avez regardé Une chanson", header = "YouTube Music"),
        ).joinToString(",") + "]"
        val data = social("t.zip" to zip("Takeout/YouTube et YouTube Music/historique/watch-history.json" to json))
        assertEquals(SocialEvent(data.events[0].clock, EventKind.VIEW, "Bricole", "Réparer un évier"), data.events.single())
        assertEquals(SocialImport.Result.Failed(SocialImport.HTML), read("t.zip" to zip("Takeout/YouTube/watch-history.html" to "<html></html>")))
    }

    @Test fun snapchat() {
        val snaps = """{"tom_b":[{"From":"moi","Media Type":"IMAGE","Created":"2026-03-01 16:00:00 UTC","IsSender":true},
            {"From":"tom_b","Media Type":"VIDEO","Created":"2026-03-01 16:01:00 UTC","IsSender":false}]}"""
        val chats = """{"Received Saved Chat History":[{"From":"lea","Media Type":"TEXT","Created":"2026-03-01 16:02:00 UTC","Text":"a"}],
            "Sent Saved Chat History":[{"To":"lea","Media Type":"TEXT","Created":"2026-03-01 16:03:00 UTC","Text":"b"}]}"""
        val data = social("s.zip" to zip("json/snap_history.json" to snaps, "json/chat_history.json" to chats))
        assertEquals(RewindApp.SNAPCHAT, data.app)
        assertEquals(
            listOf(EventKind.SNAP_SENT to "tom_b", EventKind.SNAP_RECEIVED to "tom_b", EventKind.MESSAGE_RECEIVED to "lea", EventKind.MESSAGE_SENT to "lea"),
            data.events.map { it.kind to it.who },
        )
    }

    @Test fun discord() {
        val data = social(
            "package.zip" to zip(
                "Messages/index.json" to """{"111111111111111111":"general in Les Nocturnes","222222222222222222":"Direct Message with bob#0"}""",
                "Messages/c111111111111111111/channel.json" to """{"id":"111111111111111111","type":"GUILD_TEXT","name":"general"}""",
                "Messages/c111111111111111111/messages.json" to """[{"ID":1,"Timestamp":"2026-03-01 16:00:00","Contents":"salut  tout le monde","Attachments":""}]""",
                "Messages/c222222222222222222/messages.json" to """[{"ID":2,"Timestamp":"2026-03-01 16:05:00","Contents":"","Attachments":"x"}]""",
                "Messages/c333333333333333333/channel.json" to """{"id":"3","guild":{"id":"9","name":"Fac de droit"}}""",
                "Messages/c333333333333333333/messages.json" to """[{"ID":3,"Timestamp":"2026-03-01T16:06:00.120000+00:00","Contents":"ok"}]""",
            ),
        )
        assertEquals(RewindApp.DISCORD, data.app)
        assertEquals(listOf("Les Nocturnes", null, "Fac de droit"), data.events.map { it.who })
        assertEquals(listOf(4L, 0L, 1L), data.events.map { it.size })
    }

    @Test fun whatItCannotRead() {
        assertEquals(SocialImport.Result.Failed(SocialImport.UNKNOWN), read("a.zip" to zip("a.json" to """{"a":[{"b":1}],"c":[1,[2,{"date":"x"}]]}""")))
        assertEquals(SocialImport.Result.Failed(SocialImport.TXT), read("a.zip" to zip("TikTok/Watch History.txt" to "Date: 2026\nLink: x")))
        assertEquals(SocialImport.Result.Failed(SocialImport.UNKNOWN), read("a.json" to "{\"a\":".toByteArray()))
        assertEquals(SocialImport.Result.Failed(SocialImport.UNKNOWN), read("a.bin" to ByteArray(50)))
        val good = """[{"endTime":"2026-03-01 07:10","artistName":"A","trackName":"T","msPlayed":60000}]"""
        // Cut in the middle, or with a damaged file: what can be read is kept.
        val archive = zip("StreamingHistory0.json" to good, "StreamingHistory1.json" to "x".repeat(300_000))
        assertEquals(1, social("a.zip" to archive.copyOf(archive.size - 150)).events.size)
        assertEquals(1, social("a.zip" to zip("bad.json" to "{{{", "StreamingHistory0.json" to good)).events.size)
        assertEquals(SocialImport.Result.Failed(SocialImport.BAD_ZIP), read("a.zip" to archive.copyOf(60)))
        // The same file chosen twice counts once.
        assertEquals(1, social("a.json" to good.toByteArray(), "b.json" to good.toByteArray()).events.size)
    }

    @Test fun aDeepOrHugeFileIsBounded() {
        assertNull(SocialReader(paris).apply { add("a.json", ByteArrayInputStream(("{\"a\":".repeat(500) + "1" + "}".repeat(500)).toByteArray())) }.result())
        val many = (1..50).joinToString(",", "[", "]") { """{"endTime":"2026-03-01 07:${it.toString().padStart(2, '0')}","msPlayed":60000}""" }
        val data = SocialReader(paris, maxEvents = 20).apply { add("a.json", ByteArrayInputStream(many.toByteArray())) }.result()!!
        assertEquals(20, data.events.size)
        assertTrue(data.truncated)
    }

    @Test fun aChatIsHandedOver() {
        val chat = "12/03/2026, 18:04 - Léa: Salut !\n12/03/2026, 18:05 - Tom: Coucou\n"
        assertTrue(SocialImport.Run(paris).file("c.txt", ByteArrayInputStream(chat.toByteArray())))
        assertTrue(SocialImport.Run(paris).file("c.zip", ByteArrayInputStream(zip("a.jpg" to "x", "_chat.txt" to chat))))
        val iPhone = "[12/03/2026 18:04:10] Léa: Salut !\n[12/03/2026 18:05:10] Tom: Coucou\n"
        assertTrue(SocialImport.Run(paris).file("c.txt", ByteArrayInputStream(iPhone.toByteArray())))
    }

    @Test fun dates() {
        val t = 1_767_225_600L
        for (s in listOf("2026-01-01 00:00:00", "2026-01-01T00:00:00Z", "2026-01-01 00:00", "2026-01-01 00:00:00 UTC", "2026-01-01T01:00:00.5+01:00", "2026-01-01", "$t", "${t}123")) {
            assertEquals(s, t, SocialTime.epoch(s))
        }
        for (s in listOf("", "hier", "0", "1970-01-01 00:00:00", "2026-13-40", "N/A")) assertNull(s, SocialTime.epoch(s))
    }

    @Test fun namesOfTheFiles() {
        for (n in listOf("user_data_tiktok.json", "Takeout/YouTube/watch-history.json", "json/snap_history.json", "Messages/c111111111111111111/messages.json",
            "MyData/Streaming_History_Audio_2024.json", "StreamingHistory0.json", "x/likes/liked_posts.json")) assertTrue(n, SocialSniffer.isExport(n))
        for (n in listOf("package.json", "messages.json", "photo.jpg", "a/manifest.json")) assertFalse(n, SocialSniffer.isExport(n))
    }
}
