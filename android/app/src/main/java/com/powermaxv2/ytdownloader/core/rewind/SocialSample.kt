package com.powermaxv2.ytdownloader.core.rewind

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Random

/** Made-up exports, to see a Rewind before having one's own file. Always the same for an app. */
object SocialSample {
    private val FRIENDS = listOf("Léa", "Tom", "Inès", "Hugo")
    private val ACCOUNTS = listOf("mamie.cuisine", "skate.tom", "lea.film", "chat.du.jour")
    private val ARTISTS = listOf("Les Néons", "Mira Vale", "DJ Croûton", "Vingt Heures")
    private val TRACKS = listOf("Lundi encore", "Plage vide", "Néon bleu", "Dernier métro", "Sucre lent")
    private val CHANNELS = listOf("Cuisine de Nuit", "Le Grand Quiz", "Bricole Express", "Volcans & Co")
    private val VIDEOS = listOf("Réparer un évier", "Pluie, 10 heures", "Finale 1998")
    private val SERVERS = listOf("Les Nocturnes", "Minecraft entre potes", "Fac de droit")
    private val SEARCHES = listOf("chat qui parle", "recette pâtes", "comment dormir vite")

    fun of(app: RewindApp): SocialData {
        val random = Random(app.ordinal * 97L + 5)
        val events = ArrayList<SocialEvent>()
        val start = LocalDate.of(2025, 1, 1)
        val end = LocalDate.of(2026, 12, 20)
        var date = start
        // The first one of a list comes back most.
        fun <T> pick(list: List<T>): T = list[(random.nextDouble() * random.nextDouble() * list.size).toInt()]
        val peak = when (app) {
            RewindApp.SPOTIFY -> 8
            RewindApp.SNAPCHAT -> 17
            RewindApp.INSTAGRAM -> 19
            else -> 22
        }
        while (date <= end) {
            val midnight = date.toEpochSecond(java.time.LocalTime.MIN, ZoneOffset.UTC)
            fun at(hour: Double) = midnight + (hour.coerceIn(0.0, 23.99) * 3_600).toLong()
            val growth = if (date.year == 2026) 1.2 else 1.0
            val rest = date.year == 2026 && date.dayOfYear in setOf(38, 39, 262)
            val sessions = if (rest) 0 else 2 + random.nextInt(2) + if (date.dayOfWeek.value == 5) 2 else 0
            repeat(sessions) {
                var clock = at(peak + random.nextGaussian() * if (random.nextInt(3) == 0) 6 else 2)
                repeat((growth * (2 + random.nextInt(6)) * if (app == RewindApp.TIKTOK) 6 else 1).toInt()) {
                    clock += 20 + random.nextInt(if (app == RewindApp.YOUTUBE) 1_500 else 140)
                    if (clock < midnight + 86_400) {
                        events += when (app) {
                            RewindApp.TIKTOK -> SocialEvent(clock, EventKind.VIEW)
                            RewindApp.INSTAGRAM -> SocialEvent(clock, EventKind.LIKE, pick(ACCOUNTS))
                            RewindApp.SPOTIFY -> {
                                val skip = random.nextInt(5) == 0
                                SocialEvent(clock, EventKind.PLAY, pick(ARTISTS), pick(TRACKS), if (skip) 9_000 else 150_000L + random.nextInt(90_000), skip)
                            }
                            RewindApp.YOUTUBE -> SocialEvent(clock, EventKind.VIEW, pick(CHANNELS), if (random.nextInt(60) == 0) pick(VIDEOS) else "Vidéo ${events.size}")
                            RewindApp.SNAPCHAT -> SocialEvent(clock, EventKind.SNAP_SENT, pick(FRIENDS))
                            else -> SocialEvent(clock, EventKind.MESSAGE_SENT, pick(SERVERS), size = 3L + random.nextInt(12))
                        }
                    }
                }
            }
            if (app == RewindApp.TIKTOK && random.nextInt(3) == 0) {
                events += SocialEvent(at(21.0), EventKind.MESSAGE_SENT, pick(FRIENDS))
                events += SocialEvent(at(21.5), EventKind.SEARCH, what = pick(SEARCHES))
            }
            if (app == RewindApp.INSTAGRAM) {
                events += SocialEvent(at(18.5), EventKind.MESSAGE_RECEIVED, pick(FRIENDS))
                if (random.nextInt(if (date.year == 2026) 3 else 5) == 0) events += SocialEvent(at(12.0), EventKind.FOLLOWER)
            }
            date = date.plusDays(1)
        }
        return SocialData(app, events)
    }
}
