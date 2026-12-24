package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The stories told from an app's export. Each one is there only when the file has enough to say, and every estimate
 * comes with its calculation. Pure Kotlin, like [RewindPlan].
 */
object SocialPlan {
    /** A swipe of the thumb, in metres. */
    private const val SWIPE = 0.07
    private const val EIFFEL = 330.0
    private const val GIRAFFE = 5.0

    /** A snap printed, in metres. */
    private const val SNAP = 0.15
    private const val TAPS_PER_SECOND = 4
    private const val WALK_KMH = 5
    private const val TYPED_PER_MINUTE = 40

    /** Longest time counted between two videos, in seconds. */
    private const val TIKTOK_GAP = 3L * 60
    private const val YOUTUBE_GAP = 20L * 60
    private const val DAY = 86_400L

    private val WEEKDAYS = listOf(tr("Lundi"), tr("Mardi"), tr("Mercredi"), tr("Jeudi"), tr("Vendredi"), tr("Samedi"), tr("Dimanche"))

    /** As the crow flies from Paris, in km. */
    private val TRIPS = listOf(
        390 to tr("de Paris à Lyon"), 660 to tr("de Paris à Marseille"), 1_100 to tr("de Paris à Rome"), 2_250 to tr("de Paris à Istanbul"),
        3_200 to tr("de Paris au Caire"), 5_250 to tr("de Paris à Dubaï"), 9_700 to tr("de Paris à Tokyo"), 17_000 to tr("de Paris à Sydney"),
        40_000 to tr("le tour de la Terre"),
    )

    fun periods(data: SocialData): List<RewindPeriod> = RewindPlan.periodsOf(data.events.filter { it.kind == data.main }) { it.clock }

    /** Number of events the story counts first, in [period]. */
    fun count(data: SocialData, period: RewindPeriod): Int = RewindPlan.sliceOf(data.events.filter { it.kind == data.main }, period) { it.clock }.size

    fun scenes(data: SocialData, period: RewindPeriod, mode: NameMode): List<RewindScene> = Teller(data, period, mode).story()

    private class Teller(private val data: SocialData, private val period: RewindPeriod, mode: NameMode) {
        private val app = data.app
        private val allMain = data.events.filter { it.kind == data.main }
        private val main = RewindPlan.sliceOf(allMain, period) { it.clock }

        /** The same days as [main]: "the last twelve months" end with it. */
        private val events: List<SocialEvent> = if (main.isEmpty()) {
            emptyList()
        } else {
            when (period) {
                RewindPeriod.All -> data.events
                is RewindPeriod.Year -> RewindPlan.sliceOf(data.events, period) { it.clock }
                RewindPeriod.LastYear -> {
                    val last = RewindPlan.dateOf(main.last().clock)
                    data.events.filter { RewindPlan.dateOf(it.clock) > last.minusYears(1) && RewindPlan.dateOf(it.clock) <= last }
                }
            }
        }
        private val hidden = mode != NameMode.REAL

        /** Friends and accounts are people; an artist, a channel or a server is not. */
        private val names by lazy { RewindNames(ranking(data.events.filter { it.kind != EventKind.FOLLOWER }) { it.who }.map { it.first }, mode) }
        private val days = if (main.isEmpty()) 1 else (day(main.last().clock) - day(main.first().clock) + 1).toInt()
        private val hours = IntArray(24).also { h -> main.forEach { h[(Math.floorMod(it.clock, DAY) / 3_600).toInt()] += if (app == RewindApp.SPOTIFY) minutes(it) else 1 } }
        private val weekdays = IntArray(7).also { w -> main.forEach { w[weekday(it.clock)]++ } }
        private val lead = when (period) {
            is RewindPeriod.Year -> tr("En {0}", period.year)
            RewindPeriod.LastYear -> tr("En 12 mois")
            RewindPeriod.All -> tr("En tout")
        }
        private val rows = ArrayList<Pair<String, String>>()

        fun story(): List<RewindScene> {
            if (main.size < RewindPlan.MIN_MESSAGES) return emptyList()
            val told = when (app) {
                RewindApp.TIKTOK -> tikTok()
                RewindApp.INSTAGRAM -> instagram()
                RewindApp.SPOTIFY -> spotify()
                RewindApp.YOUTUBE -> youTube()
                RewindApp.SNAPCHAT -> snapchat()
                RewindApp.DISCORD -> discord()
                RewindApp.WHATSAPP -> emptyList()
            }.filterNotNull()
            told.forEach {
                when (it) {
                    is SceneData.Hour -> rows += tr("Heure de pointe") to "${it.peak} h"
                    is SceneData.Streak -> rows += tr("Série") to tr("{0} jours", it.days)
                    else -> Unit
                }
            }
            val profile = profile()
            val title = when (period) {
                is RewindPeriod.Year -> tr("Mon {0} {1}", period.year, app.label)
                RewindPeriod.LastYear -> tr("Mes 12 mois {0}", app.label)
                RewindPeriod.All -> tr("Mon Rewind {0}", app.label)
            }
            val range = RewindPlan.rangeLabel(RewindPlan.dateOf(main.first().clock), RewindPlan.dateOf(main.last().clock))
            return RewindPlan.story(told + profile + SceneData.Recap(app, title, rows.take(5), "${profile.name} · $range"))
        }

        // MARK: - One app after the other

        private fun tikTok(): List<SceneData?> {
            if (data.main == EventKind.LIKE) return listOf(big(tr("tu as liké"), tr("vidéos sur TikTok"), tr("Vidéos likées")), clock(), weekdayQuiz(), versus(tr("vidéos likées")), streak())
            val metres = main.size * SWIPE
            return listOf(
                big(tr("tu as regardé"), tr("vidéos sur TikTok"), tr("Vidéos vues")),
                thumb(metres),
                hoursScene(watched(TIKTOK_GAP), tr("On additionne l'écart entre deux vidéos, 3 minutes au maximum, car TikTok ne donne pas la durée regardée.")),
                clock(),
                searchQuiz() ?: weekdayQuiz(),
                friends(tr("Ceux qui reçoivent toutes tes trouvailles"), EventKind.MESSAGE_SENT, tr("messages"), tr("Meilleur public")) { name, n ->
                    tr("{0} messages pour {1}. Tout va bien là-bas ?", n, name)
                },
                versus(tr("vidéos")),
                streak(),
            )
        }

        private fun instagram(): List<SceneData?> {
            val likes = data.main == EventKind.LIKE
            val writer = ranking(events.filter { it.kind == EventKind.MESSAGE_RECEIVED }) { it.who }
            return listOf(
                if (likes) big(tr("tu as distribué"), tr("likes sur Instagram"), tr("Likes donnés")) else big(tr("tu as envoyé"), tr("messages sur Instagram"), tr("Messages envoyés")),
                if (likes) taps() else null,
                if (likes) {
                    friends(tr("Tes comptes préférés"), EventKind.LIKE, tr("likes"), tr("Compte préféré")) { name, n -> tr("{0} likes pour {1}. Un vrai fan-club.", n, name) }
                } else {
                    friends(tr("Tes conversations"), EventKind.MESSAGE_SENT, tr("messages"), tr("Pote numéro 1")) { name, n -> tr("{0} messages pour {1}, et ce n'est pas fini.", n, name) }
                },
                quiz(tr("Qui t'a le plus écrit en privé ?"), writer, { names.of(it) }) { tr("{0} messages. Et combien de mèmes sans un mot ?", number(it)) },
                clock(),
                followers() ?: versus(if (likes) tr("likes") else tr("messages")),
                streak(),
            )
        }

        private fun spotify(): List<SceneData?> {
            val minutes = main.sumOf { it.size } / 60_000
            val each = HashMap<String, Long>()
            main.forEach { e -> e.who?.let { each[it] = (each[it] ?: 0) + e.size } }
            val artists = each.entries.sortedByDescending { it.value }.take(3)
            val skips = ranking(main.filter { it.skipped }) { it.what }
            rows += tr("Minutes") to number(minutes.toInt())
            artists.firstOrNull()?.let { rows += tr("Artiste") to it.key }
            return listOf(
                SceneData.Big(app, tr("{0}, tu as écouté", lead), minutes.toInt(), tr("minutes sur Spotify"), perDay(minutes.toDouble() / days, tr("minutes"))),
                walk(minutes),
                if (artists.size < 2) {
                    null
                } else {
                    val ranks = artists.mapIndexed { i, (name, ms) -> Rank(name, played(ms), ms.toFloat() / artists[0].value, i) }
                    SceneData.Podium(tr("Ton podium"), ranks, tr("{0} de {1}. Tes voisins aussi.", ranks[0].value, ranks[0].name))
                },
                quiz(tr("Le titre que tu zappes toujours ?"), skips, { it }) { tr("Passé {0} fois, et toujours là.", number(it)) }
                    ?.also { q -> rows += tr("Le plus zappé") to q.answers[q.right] },
                clock(),
                versusOf(tr("minutes"), { list -> (list.sumOf { it.size } / 60_000).toInt() }),
                streak(tr("Tes jours d'affilée en musique"), tr("d'affilée. Le silence te fait peur ?")),
            )
        }

        private fun youTube(): List<SceneData?> {
            val again = ranking(main) { it.what }
            return listOf(
                big(tr("tu as lancé"), tr("vidéos sur YouTube"), tr("Vidéos")),
                hoursScene(watched(YOUTUBE_GAP), tr("On additionne l'écart entre deux vidéos, 20 minutes au maximum, car YouTube ne donne pas la durée regardée.")),
                podium(tr("Tes chaînes préférées"), ranking(main) { it.who }, { it }, tr("Chaîne préférée")) { name, n -> tr("{0} vidéos de {1}. À ce niveau, c'est la famille.", n, name) },
                quiz(tr("La vidéo que tu as le plus relancée ?"), again, { it }, least = 3) { tr("{0} fois. Tu la connais par cœur ?", number(it)) },
                clock(),
                versus(tr("vidéos")),
                streak(),
            )
        }

        private fun snapchat(): List<SceneData?> {
            val snaps = data.main == EventKind.SNAP_SENT
            return listOf(
                if (snaps) big(tr("tu as envoyé"), tr("snaps"), tr("Snaps envoyés")) else big(tr("tu as envoyé"), tr("messages sur Snapchat"), tr("Messages envoyés")),
                if (snaps) pile() else null,
                friends(tr("Tes meilleurs potes"), data.main, if (snaps) tr("snaps") else tr("messages"), tr("Meilleur pote")) { name, n ->
                    tr("{0} {1} avec {2}. Vous vivez ensemble ?", n, if (snaps) tr("snaps") else tr("messages"), name)
                },
                streak(),
                weekdayQuiz(),
                clock(),
                versus(if (snaps) tr("snaps") else tr("messages")),
            )
        }

        private fun discord(): List<SceneData?> = listOf(
            big(tr("tu as envoyé"), tr("messages sur Discord"), tr("Messages")),
            typed(),
            podium(tr("Tes serveurs préférés"), ranking(main) { it.who }, ::server, tr("Serveur préféré")) { name, n -> tr("{0} messages pour {1}. Tu y as ton rond de serviette.", n, name) },
            weekdayQuiz(),
            clock(),
            versus(tr("messages")),
            streak(),
        )

        // MARK: - Stories

        private fun big(verb: String, unit: String, row: String): SceneData {
            rows += row to number(main.size)
            return SceneData.Big(app, "$lead, $verb", main.size, unit, perDay(main.size.toDouble() / days, null))
        }

        private fun perDay(average: Double, unit: String?): String = when {
            days == 1 -> tr("Le tout en une seule journée.")
            average >= 2 -> tr("Ça fait {0} {1}par jour, dimanches compris.", number(average.roundToInt()), unit?.let { "$it " }.orEmpty())
            else -> tr("Répartis sur {0} jours.", number(days))
        }

        private fun thumb(metres: Double): SceneData? {
            if (metres < 10) return null
            val towers = (metres / EIFFEL).roundToInt()
            val km = metres >= 1_000
            val value = if (km) metres / 1_000 else metres.roundToInt().toDouble()
            rows += tr("Pouce") to "≈ ${decimal(value)} ${if (km) "km" else "m"}"
            val line = when {
                towers >= 2 -> tr("Environ {0} tours Eiffel empilées, sans bouger du canapé.", number(towers))
                towers == 1 -> tr("Environ une tour Eiffel, sans bouger du canapé.")
                else -> tr("Environ {0} girafes, l'une sur l'autre.", (metres / GIRAFFE).roundToInt())
            }
            val calc = tr("{0} vidéos × 7 cm de pouce par swipe = {1} {2}. ", number(main.size), decimal(value), if (km) "km" else "m") +
                if (towers >= 1) tr("La tour Eiffel fait 330 m.") else tr("Une girafe fait environ 5 m.")
            return SceneData.Thumb(value, if (km) "km" else "m", towers, line, calc)
        }

        /** Seconds between each video and the next, each gap cut at [cap]. */
        private fun watched(cap: Long): Long = main.zipWithNext { a, b -> (b.clock - a.clock).coerceIn(0, cap) }.sum()

        private fun hoursScene(seconds: Long, how: String): SceneData? {
            val hours = seconds / 3_600.0
            if (hours < 2) return null
            rows += tr("Temps passé") to "≈ ${decimal(hours)} h"
            val (icon, times, line, why) = when {
                app == RewindApp.YOUTUBE && hours >= 14 -> {
                    val n = (hours / 14).roundToInt()
                    Like("✈️", n, tr("Environ {0} Paris-Tokyo, sans plateau repas.", plural(n, tr("vol"), tr("vols"))), tr("Un vol Paris-Tokyo dure environ 14 h."))
                }
                app != RewindApp.YOUTUBE && hours >= 11.4 -> {
                    val n = (hours / 11.42).roundToInt()
                    Like("🎬", n, tr("Environ {0} fois la trilogie du Seigneur des anneaux en version longue.", number(n)), tr("La trilogie longue dure environ 11 h 25."))
                }
                else -> {
                    val n = (hours / 2).roundToInt()
                    Like("🍿", n, tr("Environ {0} de deux heures, sans pop-corn.", plural(n, tr("film"), tr("films"))), tr("Un film dure ici 2 h."))
                }
            }
            return SceneData.Equal(tr("Tu y as passé"), hours, "h", icon, times, line, "$how $why")
        }

        private data class Like(val icon: String, val times: Int, val line: String, val why: String)

        private fun taps(): SceneData? {
            val seconds = main.size * 2.0 / TAPS_PER_SECOND
            if (seconds < 60) return null
            val long = seconds >= 7_200
            val value = if (long) seconds / 3_600 else seconds / 60
            return SceneData.Equal(
                tr("En double tap, ça donne"), value, if (long) "h" else "min", "❤️", (seconds / 60).roundToInt(),
                tr("Environ {0} {1} d'applaudissements non-stop.", decimal(value), if (long) tr("heures") else tr("minutes")),
                tr("{0} likes × 2 taps = {1} taps, au rythme de {2} par seconde.", number(main.size), number(main.size * 2), TAPS_PER_SECOND),
            )
        }

        private fun walk(minutes: Long): SceneData? {
            val km = minutes / 60.0 * WALK_KMH
            if (km < 5) return null
            val trip = TRIPS.lastOrNull { it.first <= km * 1.05 }
            val line = trip?.let { tr("Environ la distance {0}, casque sur les oreilles.", it.second).replace(tr("la distance le tour"), tr("le tour")) }
                ?: tr("Une belle randonnée, casque sur les oreilles.")
            val calc = tr("{0} minutes = {1} heures, à {2} km/h.", number(minutes.toInt()), number((minutes / 60.0).roundToInt()), WALK_KMH) +
                trip?.let { if (it.first < 40_000) tr(" Il y a environ {0} km {1}, à vol d'oiseau.", number(it.first), it.second) else tr(" La Terre fait 40 000 km de tour.") }.orEmpty()
            return SceneData.Equal(tr("En marchant tout ce temps, tu ferais"), km, "km", "👟", (km / 100).roundToInt().coerceIn(3, 24), line, calc)
        }

        private fun pile(): SceneData? {
            val metres = main.size * SNAP
            if (metres < 10) return null
            val km = metres >= 1_000
            val value = if (km) metres / 1_000 else metres.roundToInt().toDouble()
            val unit = if (km) "km" else "m"
            val towers = (metres / EIFFEL).roundToInt()
            rows += tr("Empilés") to "≈ ${decimal(value)} $unit"
            val times = if (towers >= 1) towers else (metres / GIRAFFE).roundToInt()
            return SceneData.Equal(
                tr("Imprimés et empilés, ils font"), value, unit, if (towers >= 1) SceneData.Equal.TOWER else "🦒", times,
                tr("Environ ") + (if (towers >= 1) plural(times, tr("tour Eiffel"), tr("tours Eiffel")) else plural(times, tr("girafe"), tr("girafes"))) + tr(" de selfies flous."),
                tr("{0} snaps × 15 cm de haut = {1} {2}. ", number(main.size), decimal(value), unit) + if (towers >= 1) tr("La tour Eiffel fait 330 m.") else tr("Une girafe fait environ 5 m."),
            )
        }

        private fun typed(): SceneData? {
            val words = main.sumOf { it.size }
            val hours = words / 60.0 / TYPED_PER_MINUTE
            if (hours < 1) return null
            rows += tr("Au clavier") to "≈ ${decimal(hours)} h"
            val weeks = (hours / 35).roundToInt()
            val line = when {
                weeks >= 1 -> tr("Environ {0} de travail à 35 heures. Non payées.", plural(weeks, tr("semaine"), tr("semaines")))
                else -> tr("Environ {0} de travail. Non payées.", plural((hours / 7).roundToInt().coerceAtLeast(1), tr("journée"), tr("journées")))
            }
            return SceneData.Equal(
                tr("À taper tout ça, tu as passé"), hours, "h", "⌨️", hours.roundToInt(), line,
                tr("{0} mots comptés dans tes messages, à {1} mots par minute.", number(words.toInt()), TYPED_PER_MINUTE),
            )
        }

        private fun clock(): SceneData? {
            val peak = hours.indices.maxByOrNull { hours[it] } ?: return null
            if (hours[peak] < 3) return null
            val line = when (peak) {
                in 0..4 -> tr("Du matin, oui. Ton oreiller demande des nouvelles.")
                in 5..8 -> tr("Avant même le petit-déjeuner.")
                in 9..11 -> tr("En pleine matinée. Personne n'a rien vu.")
                in 12..13 -> tr("Pendant que les pâtes cuisent.")
                in 14..17 -> tr("La pause de l'après-midi s'éternise.")
                in 18..20 -> tr("Le rituel de fin de journée.")
                else -> tr("« Allez, une dernière. » Ce n'était pas la dernière.")
            }
            return SceneData.Hour(hours.toList(), peak, line, null, null)
        }

        private fun streak(title: String = tr("Ta plus longue série"), line: String = tr("d'affilée, sans en rater un seul.")): SceneData? =
            Streaks.scene(main.map { day(it.clock) }, title, line)

        private fun friends(title: String, kind: EventKind, unit: String, row: String, line: (String, String) -> String): SceneData? =
            podium(title, ranking(events.filter { it.kind == kind }) { it.who }, { names.of(it) }, row, unit, line)

        private fun podium(
            title: String, ranking: List<Pair<String, Int>>, label: (String) -> String, row: String, unit: String? = null, line: (String, String) -> String,
        ): SceneData? {
            val top = ranking.take(3)
            if (top.size < 2 || top[0].second < 3) return null
            val ranks = top.mapIndexed { i, (who, n) -> Rank(label(who), number(n), n.toFloat() / top[0].second, i) }
            rows += row to ranks[0].name
            return SceneData.Podium(title, ranks, line(ranks[0].name, ranks[0].value))
        }

        private fun server(name: String): String = if (!hidden) name else tr("Serveur {0}", ranking(data.events) { it.who }.indexOfFirst { it.first == name } + 1)

        /** A question whose answer is the first of [ranking]; null when it does not stand out. */
        private fun quiz(
            title: String, ranking: List<Pair<String, Int>>, label: (String) -> String, least: Int = 5, line: (Int) -> String,
        ): SceneData.Quiz? {
            val top = ranking.take(3)
            if (top.size < 3 || top[0].second < least || top[0].second == top[1].second) return null
            val right = top[0].second % 3
            val answers = top.drop(1).toMutableList().apply { add(right, top[0]) }.map { label(it.first) }
            if (answers.distinct().size < 3) return null
            return SceneData.Quiz(title, answers, right, line(top[0].second))
        }

        /** What was searched is private: never with the names hidden, and never a rude one. */
        private fun searchQuiz(): SceneData? {
            if (hidden) return null
            val searches = ranking(events.filter { it.kind == EventKind.SEARCH && it.what != null && it.what.length <= 40 && !RewindPlan.UNKIND.containsMatchIn(it.what) }) {
                it.what?.lowercase()
            }
            return quiz(tr("Ta recherche numéro 1 ? Devine."), searches, { it }) { tr("Tapée {0} fois. Et tu as trouvé ?", number(it)) }
        }

        private fun weekdayQuiz(): SceneData? {
            if (days < 14) return null
            val ranking = weekdays.indices.sortedByDescending { weekdays[it] }.map { WEEKDAYS[it] to weekdays[it] }
            val share = (ranking[0].second * 100.0 / main.size).roundToInt()
            return quiz(tr("Ton jour le plus actif ?"), ranking, { it }) { tr("{0} % de la semaine part ce jour-là.", share) }?.also {
                rows += tr("Jour préféré") to ranking[0].first
            }
        }

        private fun followers(): SceneData? {
            val now = events.count { it.kind == EventKind.FOLLOWER }
            if (now < 3) return null
            rows += tr("Nouveaux abonnés") to number(now)
            return versusOf(tr("nouveaux abonnés"), { list -> list.count { it.kind == EventKind.FOLLOWER } }, data.events.filter { it.kind == EventKind.FOLLOWER }, tr("Tes nouveaux abonnés"))
        }

        private fun versus(unit: String): SceneData? = versusOf(unit, { it.size })

        /**
         * This period against the one before, when the file covers both whole: some apps only keep the last months, and a
         * year that has just begun would always lose.
         */
        private fun versusOf(
            unit: String, measure: (List<SocialEvent>) -> Int, all: List<SocialEvent> = allMain, title: String? = null,
        ): SceneData? {
            val from: LocalDate
            val to: LocalDate
            val last = RewindPlan.dateOf(allMain.last().clock)
            when (period) {
                is RewindPeriod.Year -> {
                    from = LocalDate.of(period.year, 1, 1)
                    to = minOf(LocalDate.of(period.year, 12, 31), last)
                }
                RewindPeriod.LastYear -> {
                    to = last
                    from = last.minusYears(1).plusDays(1)
                }
                RewindPeriod.All -> return null
            }
            if (RewindPlan.dateOf(allMain.first().clock) > from.minusYears(1).plusDays(31)) return null
            fun between(a: LocalDate, b: LocalDate) = measure(all.filter { RewindPlan.dateOf(it.clock) in a..b })
            val before = between(from.minusYears(1), to.minusYears(1))
            val after = between(from, to)
            if (before < RewindPlan.MIN_MESSAGES || after == 0) return null
            val percent = ((after - before) * 100.0 / before).roundToInt()
            val gap = number(abs(after - before))
            val line = when {
                abs(percent) < 3 -> tr("Une régularité de métronome.")
                percent > 0 -> tr("{0} {1} de plus. Belle progression, on dit bravo ?", gap, unit)
                else -> tr("{0} {1} de moins. Tu t'es mis au sport ?", gap, unit)
            }
            val labels = if (period is RewindPeriod.Year) "${period.year - 1}" to "${period.year}" else tr("12 mois d'avant") to tr("12 derniers mois")
            return SceneData.Versus(
                title ?: tr("Et par rapport à {0} ?", if (period is RewindPeriod.Year) labels.first else tr("l'an dernier")),
                (if (percent > 0) "+" else if (percent < 0) "−" else "") + number(abs(percent)) + " %",
                labels.first, before, labels.second, after, line,
            )
        }

        private fun profile(): SceneData.Profile {
            val total = main.size.toDouble()
            val night = main.count { Math.floorMod(it.clock, DAY) < 5 * 3_600 } / total
            val early = main.count { Math.floorMod(it.clock, DAY) in 5L * 3_600 until 9L * 3_600 } / total
            val weekend = (weekdays[5] + weekdays[6]) / total
            val streak = Streaks.longest(main.map { day(it.clock) }.distinct().sorted())?.let { it.last - it.first + 1 } ?: 0
            val (name, emoji, line) = when {
                night >= 0.22 -> Triple(tr("Le hibou"), "🦉", tr("Tu dors quand la batterie s'arrête."))
                app == RewindApp.SPOTIFY && main.count { it.skipped } / total >= 0.35 -> Triple(tr("Le zappeur pro"), "⏭️", tr("Une chanson a dix secondes pour te convaincre."))
                early >= 0.3 -> Triple(tr("Le lève-tôt"), "🐓", tr("Le coq te demande conseil."))
                days >= 30 && weekend >= 0.42 -> Triple(tr("Le champion du week-end"), "🛋️", tr("Le samedi, c'est ton terrain de jeu."))
                streak >= 100 -> Triple(tr("La flamme éternelle"), "🔥", tr("Rien n'arrête ta série. Rien."))
                else -> when (app) {
                    RewindApp.TIKTOK -> Triple(tr("Le pouce infatigable"), "👍", tr("Ton pouce mérite une médaille et une pause."))
                    RewindApp.INSTAGRAM -> Triple(tr("Le cœur facile"), "💗", tr("Tu likes d'abord, tu regardes après."))
                    RewindApp.SPOTIFY -> Triple(tr("Le mélomane fidèle"), "🎧", tr("Tu écoutes jusqu'à la dernière note."))
                    RewindApp.YOUTUBE -> Triple(tr("Le grand curieux"), "🔭", tr("Tu commences par un tuto, tu finis sur les volcans."))
                    RewindApp.SNAPCHAT -> Triple(tr("Le photographe du plafond"), "📸", tr("Flou, mal cadré, envoyé quand même."))
                    RewindApp.DISCORD -> Triple(tr("Le pilier du salon"), "🎮", tr("Le serveur sans toi, c'est un parking."))
                    RewindApp.WHATSAPP -> Triple(tr("Le moulin à paroles"), "💬", tr("Tu as toujours quelque chose à dire."))
                }
            }
            return SceneData.Profile(tr("Ton profil"), name, emoji, line)
        }

        private fun plural(n: Int, one: String, many: String): String = "${number(n)} ${if (n > 1) many else one}"

        private fun played(ms: Long): String = if (ms >= 3_600_000) "${number((ms / 3_600_000.0).roundToInt())} h" else "${ms / 60_000} min"

        private fun minutes(e: SocialEvent): Int = (e.size / 60_000.0).roundToInt()

        private fun day(clock: Long): Long = Math.floorDiv(clock, DAY)

        private fun weekday(clock: Long): Int = RewindPlan.dateOf(clock).dayOfWeek.value - 1
    }

    /** What comes back most, first one first; the order of the file settles a tie. */
    private fun ranking(events: List<SocialEvent>, key: (SocialEvent) -> String?): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        for (e in events) key(e)?.takeIf { it.isNotBlank() }?.let { counts[it] = (counts[it] ?: 0) + 1 }
        return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
}
