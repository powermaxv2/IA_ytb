package com.powermaxv2.ytdownloader.core.ytplayer

import com.powermaxv2.ytdownloader.core.DownloadError
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class YouTubePlayerCoreTest {

    // MARK: - YouTubeInput.parse

    @Test fun parsesStandardAndShortYouTubeUrls() {
        val watch = YouTubeInput.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s")
        assertEquals(YouTubeInput.Video("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", 90), watch)

        val short = YouTubeInput.parse("https://youtu.be/dQw4w9WgXcQ?t=45")
        assertEquals(YouTubeInput.Video("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", 45), short)

        val shorts = YouTubeInput.parse("https://youtube.com/shorts/AbCdEf12345?feature=share")
        assertEquals(YouTubeInput.Video("AbCdEf12345", "https://www.youtube.com/watch?v=AbCdEf12345", 0), shorts)

        val live = YouTubeInput.parse("m.youtube.com/live/ZzYyXx98765")
        assertEquals(YouTubeInput.Video("ZzYyXx98765", "https://www.youtube.com/watch?v=ZzYyXx98765", 0), live)

        val embeddedInText = YouTubeInput.parse("Regarde ça : https://youtu.be/dQw4w9WgXcQ?t=1h2m3s !")
        assertEquals(YouTubeInput.Video("dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", 3723), embeddedInText)
    }

    @Test fun rejectsNonYouTubeUrlsAndTreatsTextAsSearch() {
        assertTrue(YouTubeInput.parse("https://www.instagram.com/reel/abc/") is YouTubeInput.UnsupportedUrl)
        assertTrue(YouTubeInput.parse("tiktok.com/@user/video/123") is YouTubeInput.UnsupportedUrl)
        assertTrue(YouTubeInput.parse("https://www.youtube.com/@mkbhd") is YouTubeInput.UnsupportedUrl)

        assertEquals(YouTubeInput.Search("recette crêpes faciles"), YouTubeInput.parse("  recette crêpes faciles "))
        // An 11-letter word must stay a search query, not be misread as a video ID.
        assertEquals(YouTubeInput.Search("photographe"), YouTubeInput.parse("photographe"))
        assertEquals(YouTubeInput.Empty, YouTubeInput.parse("   "))
    }

    // MARK: - YouTubeStreams.parse

    @Test fun extractsAdaptiveProgressiveAndAudioStreamsWithCodecPreference() {
        val json = JSONObject().apply {
            put("id", "dQw4w9WgXcQ")
            put("title", "Découverte des Alpes en drone 4K")
            put("channel", "Studio Montagne")
            put("duration", 425.0)
            put("view_count", 142000.0)
            put("upload_date", "20250412")
            put("description", "Survol matinal.")
            put("thumbnail", "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg")
            put(
                "chapters",
                JSONArray().apply {
                    put(JSONObject().put("title", "Décollage").put("start_time", 0.0).put("end_time", 90.0))
                    put(JSONObject().put("title", "Crête nord").put("start_time", 90.0).put("end_time", 425.0))
                },
            )
            put(
                "formats",
                JSONArray().apply {
                    // Storyboard (must be skipped)
                    put(JSONObject().put("format_id", "sb0").put("url", "https://i.ytimg.com/sb").put("ext", "mhtml").put("vcodec", "none").put("acodec", "none"))
                    // Insecure http:// stream (must be skipped)
                    put(JSONObject().put("format_id", "bad").put("url", "http://example.com/v.mp4").put("ext", "mp4").put("vcodec", "avc1").put("acodec", "mp4a").put("width", 1280).put("height", 720))
                    // Audio M4A & Opus
                    put(JSONObject().put("format_id", "140").put("url", "https://rr1.googlevideo.com/a140").put("ext", "m4a").put("vcodec", "none").put("acodec", "mp4a.40.2").put("abr", 128.0))
                    put(JSONObject().put("format_id", "251").put("url", "https://rr1.googlevideo.com/a251").put("ext", "webm").put("vcodec", "none").put("acodec", "opus").put("abr", 160.0))
                    // Progressive 360p MP4
                    put(
                        JSONObject().put("format_id", "18").put("url", "https://rr1.googlevideo.com/v360").put("ext", "mp4")
                            .put("vcodec", "avc1.42001E").put("acodec", "mp4a.40.2").put("width", 640).put("height", 360).put("fps", 30.0)
                            .put("http_headers", JSONObject().put("User-Agent", "Mozilla/5.0").put("X-Weird", "ignored")),
                    )
                    // Adaptive 720p H.264
                    put(JSONObject().put("format_id", "136").put("url", "https://rr1.googlevideo.com/v720").put("ext", "mp4").put("vcodec", "avc1.4d401f").put("acodec", "none").put("width", 1280).put("height", 720).put("fps", 30.0))
                    // Adaptive 1080p AV1 (lower rank) & H.264 (preferred)
                    put(JSONObject().put("format_id", "399").put("url", "https://rr1.googlevideo.com/v1080_av1").put("ext", "mp4").put("vcodec", "av01.0.08M.08").put("acodec", "none").put("width", 1920).put("height", 1080).put("fps", 60.0))
                    put(JSONObject().put("format_id", "299").put("url", "https://rr1.googlevideo.com/v1080_h264").put("ext", "mp4").put("vcodec", "avc1.64002a").put("acodec", "none").put("width", 1920).put("height", 1080).put("fps", 60.0))
                },
            )
        }

        val video = YouTubeStreams.parse(json, "https://www.youtube.com/watch?v=dQw4w9WgXcQ", startSeconds = 30)
        assertEquals("dQw4w9WgXcQ", video.id)
        assertEquals("12 avr. 2025", video.formattedDate())
        assertEquals(30_000L, video.initialPositionMs)
        assertEquals(2, video.chapters.size)
        assertEquals(listOf("1080p", "720p", "360p", "audio"), video.streams.map { it.id })
        assertEquals("720p", video.defaultStreamId)

        val hd1080 = video.streamById("1080p")
        assertEquals(StreamKind.ADAPTIVE_MERGED, hd1080.kind)
        assertEquals("https://rr1.googlevideo.com/v1080_h264", hd1080.videoUrl)
        assertEquals("https://rr1.googlevideo.com/a140", hd1080.audioUrl)
        assertEquals("60fps", hd1080.badge)

        val sd360 = video.streamById("360p")
        assertEquals(StreamKind.PROGRESSIVE, sd360.kind)
        assertNull(sd360.audioUrl)
        assertEquals(mapOf("User-Agent" to "Mozilla/5.0"), sd360.headers)

        val audio = video.streamById("audio")
        assertEquals(StreamKind.AUDIO_ONLY, audio.kind)
        assertTrue(audio.isAudioOnly)
        assertEquals("M4A", audio.badge)
    }

    @Test fun rejectsDrmVideosClearly() {
        val json = JSONObject().apply {
            put("id", "drmVideo123")
            put("title", "Film loué")
            put("has_drm", true)
            put(
                "formats",
                JSONArray().put(
                    JSONObject().put("format_id", "1").put("url", "https://rr1.googlevideo.com/drm").put("has_drm", true),
                ),
            )
        }
        try {
            YouTubeStreams.parse(json, "https://www.youtube.com/watch?v=drmVideo123")
            fail("Expected DownloadError for DRM video")
        } catch (e: DownloadError) {
            assertTrue(e.message!!.contains("DRM"))
        }
    }

    @Test fun supportsHlsLiveFallback() {
        val json = JSONObject().apply {
            put("id", "liveStream1")
            put("title", "Direct")
            put(
                "formats",
                JSONArray().put(
                    JSONObject()
                        .put("format_id", "96")
                        .put("url", "https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8")
                        .put("protocol", "m3u8_native")
                        .put("ext", "mp4")
                        .put("vcodec", "avc1")
                        .put("acodec", "mp4a"),
                ),
            )
        }
        val video = YouTubeStreams.parse(json, "https://www.youtube.com/watch?v=liveStream1")
        assertEquals(1, video.streams.size)
        assertEquals(StreamKind.HLS, video.streams.first().kind)
        assertEquals("Direct", video.streams.first().badge)
    }

    // MARK: - YouTubeSearch.parse

    @Test fun parsesSearchResultsAndDeduplicates() {
        val json = JSONObject().apply {
            put(
                "entries",
                JSONArray().apply {
                    put(JSONObject().put("id", "vid00000001").put("title", "Première vidéo").put("channel", "Chaîne A").put("duration", 125.0).put("view_count", 5400.0))
                    put(JSONObject().put("id", "vid00000001").put("title", "Doublon").put("channel", "Chaîne A"))
                    put(JSONObject().put("_type", "playlist").put("id", "PL123456").put("title", "Playlist ignorée"))
                    put(JSONObject().put("id", "vid00000002").put("title", "Deuxième vidéo").put("uploader", "Chaîne B").put("thumbnail", "https://i.ytimg.com/vi/vid00000002/hqdefault.jpg"))
                },
            )
        }
        val results = YouTubeSearch.parse(json)
        assertEquals(2, results.size)
        assertEquals("vid00000001", results[0].id)
        assertEquals("https://i.ytimg.com/vi/vid00000001/mqdefault.jpg", results[0].thumbnail)
        assertEquals("https://www.youtube.com/watch?v=vid00000002", results[1].watchUrl)
        assertEquals("Chaîne B", results[1].channel)
    }

    // MARK: - WatchHistoryCodec

    @Test fun watchHistoryRoundTripsAndCapsAtMax() {
        val sampleStream = StreamOption("720p", "720p", null, 720, 30, "https://example.com/v", null, StreamKind.PROGRESSIVE)
        var list = emptyList<WatchHistoryEntry>()
        for (i in 1..25) {
            val id = String.format("vid%08d", i)
            val v = WatchableVideo(
                id = id,
                title = "Vidéo $i",
                channel = "Chaîne",
                durationSeconds = 200.0,
                viewCount = null,
                uploadDate = null,
                description = null,
                thumbnail = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                watchUrl = "https://www.youtube.com/watch?v=$id",
                chapters = emptyList(),
                streams = listOf(sampleStream),
                defaultStreamId = "720p",
            )
            list = WatchHistoryCodec.record(list, v, positionMs = i * 1000L, now = i * 10_000L)
        }
        assertEquals(WatchHistoryCodec.MAX_ENTRIES, list.size)
        assertEquals("vid00000025", list.first().id)

        list = WatchHistoryCodec.updatePosition(list, "vid00000025", 100_000L)
        assertEquals(0.5f, list.first().progressFraction, 0.001f)

        val encoded = WatchHistoryCodec.encode(list)
        val decoded = WatchHistoryCodec.decode(encoded)
        assertEquals(list, decoded)

        val removed = WatchHistoryCodec.remove(decoded, "vid00000025")
        assertEquals(WatchHistoryCodec.MAX_ENTRIES - 1, removed.size)
    }
}
