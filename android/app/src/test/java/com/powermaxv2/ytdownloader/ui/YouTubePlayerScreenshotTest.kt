package com.powermaxv2.ytdownloader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.ytplayer.StreamKind
import com.powermaxv2.ytdownloader.core.ytplayer.StreamOption
import com.powermaxv2.ytdownloader.core.ytplayer.VideoChapter
import com.powermaxv2.ytdownloader.core.ytplayer.WatchHistoryEntry
import com.powermaxv2.ytdownloader.core.ytplayer.WatchPhase
import com.powermaxv2.ytdownloader.core.ytplayer.WatchableVideo
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubePlayerState
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubeSearchResult
import com.powermaxv2.ytdownloader.ui.skin.SkinBackground
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YT_PLAYER_COMMAND
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YT_PLAYER_SUBTITLE
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YT_PLAYER_TITLE
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YouTubePlayerActions
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YouTubePlayerContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lecteur YouTube in the three skins: idle + history, search results, and active video player. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class YouTubePlayerScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test fun classicIdle() = shot(Skin.CLASSIC, "classic_ytplayer_idle", idleState)
    @Test fun paperIdle() = shot(Skin.PAPER, "paper_ytplayer_idle", idleState)
    @Test fun terminalIdle() = shot(Skin.TERMINAL, "terminal_ytplayer_idle", idleState)

    @Test fun classicResults() = shot(Skin.CLASSIC, "classic_ytplayer_results", resultsState)
    @Test fun paperResults() = shot(Skin.PAPER, "paper_ytplayer_results", resultsState)
    @Test fun terminalResults() = shot(Skin.TERMINAL, "terminal_ytplayer_results", resultsState)

    @Test fun classicPlaying() = shot(Skin.CLASSIC, "classic_ytplayer_playing", playingState)
    @Test fun paperPlaying() = shot(Skin.PAPER, "paper_ytplayer_playing", playingState)
    @Test fun terminalPlaying() = shot(Skin.TERMINAL, "terminal_ytplayer_playing", playingState)

    private fun shot(skin: Skin, name: String, state: YouTubePlayerState) {
        composeRule.setContent {
            AppTheme(Platform.YOUTUBE, skin) {
                Box(Modifier.fillMaxSize()) {
                    SkinBackground()
                    ToolScaffold(
                        title = YT_PLAYER_TITLE,
                        command = YT_PLAYER_COMMAND,
                        subtitle = YT_PLAYER_SUBTITLE,
                        onHome = {},
                        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
                    ) {
                        YouTubePlayerContent(
                            state = state,
                            currentPositionMs = 112_000L,
                            actions = YouTubePlayerActions(),
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(2_500)
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val sampleStreams = listOf(
            StreamOption("1080p", "1080p", "60fps", 1080, 60, "https://example.com/1080", "https://example.com/a", StreamKind.ADAPTIVE_MERGED),
            StreamOption("720p", "720p", null, 720, 30, "https://example.com/720", "https://example.com/a", StreamKind.ADAPTIVE_MERGED),
            StreamOption("480p", "480p", null, 480, 30, "https://example.com/480", "https://example.com/a", StreamKind.ADAPTIVE_MERGED),
            StreamOption("360p", "360p", null, 360, 30, "https://example.com/360", null, StreamKind.PROGRESSIVE),
            StreamOption("audio", "Audio", "M4A", null, 0, null, "https://example.com/a", StreamKind.AUDIO_ONLY),
        )

        val sampleVideo = WatchableVideo(
            id = "dQw4w9WgXcQ",
            title = "Comment fonctionne un moteur-fusée Raptor en 8 minutes",
            channel = "Science & Espace",
            durationSeconds = 492.0,
            viewCount = 1_240_000.0,
            uploadDate = "20260318",
            description = "Visite complète du cycle à combustion étagée et des pressions de chambre.",
            thumbnail = null,
            watchUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            chapters = listOf(
                VideoChapter("Introduction", 0.0, 65.0),
                VideoChapter("Turbopompes méthane et oxygène", 65.0, 230.0),
                VideoChapter("Refroidissement de la tuyère", 230.0, 492.0),
            ),
            streams = sampleStreams,
            defaultStreamId = "720p",
            initialPositionMs = 112_000L,
        )

        val sampleResults = listOf(
            YouTubeSearchResult("abc00000001", "Comment fonctionne un moteur-fusée Raptor en 8 minutes", "Science & Espace", 492.0, 1_240_000.0, null, "https://www.youtube.com/watch?v=abc00000001"),
            YouTubeSearchResult("abc00000002", "Décollage Starship en ralenti 4K", "Aéro Lab", 215.0, 380_000.0, null, "https://www.youtube.com/watch?v=abc00000002"),
            YouTubeSearchResult("abc00000003", "Pourquoi le méthane remplace le kérosène", "Atelier Orbital", 740.0, 95_000.0, null, "https://www.youtube.com/watch?v=abc00000003"),
        )

        val idleState = YouTubePlayerState(
            phase = WatchPhase.IDLE,
            history = listOf(
                WatchHistoryEntry("abc00000001", "Comment fonctionne un moteur-fusée Raptor en 8 minutes", "Science & Espace", 492.0, null, "https://www.youtube.com/watch?v=abc00000001", lastPositionMs = 180_000L, watchedAt = 1_792_000_000_000L),
                WatchHistoryEntry("abc00000002", "Décollage Starship en ralenti 4K", "Aéro Lab", 215.0, null, "https://www.youtube.com/watch?v=abc00000002", lastPositionMs = 42_000L, watchedAt = 1_791_900_000_000L),
            ),
        )

        val resultsState = YouTubePlayerState(
            query = "moteur fusée raptor",
            phase = WatchPhase.RESULTS,
            results = sampleResults,
        )

        val playingState = YouTubePlayerState(
            query = "moteur fusée raptor",
            phase = WatchPhase.PLAYING,
            results = sampleResults,
            video = sampleVideo,
            selectedStreamId = "720p",
            playbackSpeed = 1.25f,
        )
    }
}
