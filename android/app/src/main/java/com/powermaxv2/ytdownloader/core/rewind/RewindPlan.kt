package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.MonthNames
import com.powermaxv2.ytdownloader.core.chat.ReplyOptions
import com.powermaxv2.ytdownloader.core.chat.WeekdayNames
import com.powermaxv2.ytdownloader.core.chat.duration
import com.powermaxv2.ytdownloader.core.convert.FfmpegArgs
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

// What "Gulp Rewind" tells about a discussion: the part of it that is looked at, then up to nine scenes, each one
// only when the discussion has enough to say. Pure Kotlin: the drawing is RewindPainter's.

/** The part of the discussion the story is about. */
sealed interface RewindPeriod {
    val label: String

    data object LastYear : RewindPeriod {
        override val label = tr("12 derniers mois")
    }

    data class Year(val year: Int) : RewindPeriod {
        override val label = "$year"
    }

    data object All : RewindPeriod {
        override val label = tr("Tout")
    }
}

/** A person of a ranking: [value] is what is written next to them, [share] 0..1 of the first one's. */
data class Rank(val name: String, val value: String, val share: Float, val color: Int)

/** One scene's content. [texts] = everything about the discussion that gets drawn. */
sealed interface SceneData {
    val kind: SceneKind
    val texts: List<String>
    val background: Int get() = kind.background

    /** How an estimate was made; every "environ" has one. */
    val calc: String? get() = null

    data class Opening(val group: String, val period: String, val line: String) : SceneData {
        override val kind get() = SceneKind.OPENING
        override val texts get() = listOf(tr("Le Rewind de"), group, period, line)
    }

    data class Total(val count: Int, val perDay: String, val line: String) : SceneData {
        override val kind get() = SceneKind.TOTAL
        override val texts get() = listOf(tr("{0} messages", number(count)), perDay, line)
    }

    /** Two or three people, first one first. */
    data class Podium(val title: String, val ranks: List<Rank>, val line: String) : SceneData {
        override val kind get() = SceneKind.PODIUM
        override val texts get() = listOf(title) + ranks.flatMap { listOf(it.name, it.value) } + line
    }

    data class Fast(val winner: Rank, val others: List<Rank>) : SceneData {
        override val kind get() = SceneKind.FAST
        override val texts get() = listOf(tr("Plus vite que son ombre"), winner.name, winner.value) + others.flatMap { listOf(it.name, it.value) }
    }

    /** [hours] = messages per hour of the day; [owl] = who writes most between midnight and 5 a.m. */
    data class Hour(val hours: List<Int>, val peak: Int, val line: String, val owl: String?, val owlLine: String?) : SceneData {
        override val kind get() = SceneKind.HOUR
        override val texts get() = listOfNotNull(tr("L'heure de folie"), "$peak h", line, owl, owlLine)
    }

    data class Record(val weekday: String, val day: Int, val month: String, val count: Int, val line: String) : SceneData {
        override val kind get() = SceneKind.RECORD
        override val texts get() = listOf(tr("Le jour record"), "$weekday $day $month", tr("{0} messages", number(count)), line)
    }

    data class Refrain(val text: String, val count: Int) : SceneData {
        override val kind get() = SceneKind.REFRAIN
        override val texts get() = listOf(tr("Le refrain du groupe"), text, tr("{0} fois", number(count)))
    }

    data class Emoji(val emoji: String, val count: Int, val others: List<String>) : SceneData {
        override val kind get() = SceneKind.EMOJI
        override val texts get() = listOf(tr("L'emoji fétiche"), emoji, tr("{0} fois", number(count))) + others
    }

    /** The first story of an app: a big [count] on its colour. */
    data class Big(val app: RewindApp, val lead: String, val count: Int, val unit: String, val line: String) : SceneData {
        override val kind get() = SceneKind.BIG
        override val texts get() = listOf(lead, "${number(count)} $unit", line)
        override val background get() = app.color
    }

    /** How far the thumb went, [value] in [unit], with [towers] Eiffel towers piled up. */
    data class Thumb(val value: Double, val unit: String, val towers: Int, val line: String, override val calc: String) : SceneData {
        val shown: String get() = decimal(value) + " " + unit
        override val kind get() = SceneKind.THUMB
        override val texts get() = listOf(TITLE, shown, line)

        companion object {
            val TITLE = tr("Ton pouce a couru")
        }
    }

    /** [value] [unit], pictured by [count] times [icon] ([TOWER] is drawn, the others are emojis). */
    data class Equal(
        val title: String, val value: Double, val unit: String, val icon: String, val count: Int, val line: String, override val calc: String,
    ) : SceneData {
        val shown: String get() = decimal(value) + " " + unit
        override val kind get() = SceneKind.EQUAL
        override val texts get() = listOf(title, shown, line)

        companion object {
            const val TOWER = "tower"
        }
    }

    /** Two or three [answers], the good one at [right]; [line] is told once it is revealed. */
    data class Quiz(val title: String, val answers: List<String>, val right: Int, val line: String) : SceneData {
        override val kind get() = SceneKind.QUIZ
        override val texts get() = listOf(title) + answers + tr("Réponse : {0}", answers[right]) + line
    }

    /** The longest run of [days], in the twelve [months] around it. */
    data class Streak(val title: String, val days: Int, val months: List<StreakMonth>, val line: String) : SceneData {
        override val kind get() = SceneKind.STREAK
        override val texts get() = listOf(title, tr("{0} jours", number(days)), line)
    }

    data class Versus(
        val title: String, val change: String, val beforeLabel: String, val before: Int, val afterLabel: String, val after: Int, val line: String,
    ) : SceneData {
        override val kind get() = SceneKind.VERSUS
        override val texts get() = listOf(title, change, "$beforeLabel : ${number(before)}", "$afterLabel : ${number(after)}", line)
    }

    data class Profile(val title: String, val name: String, val emoji: String, val line: String) : SceneData {
        override val kind get() = SceneKind.PROFILE
        override val texts get() = listOf(title, name, line)
    }

    /** The ticket that closes the story, the one made to be sent. */
    data class Recap(val app: RewindApp, val title: String, val rows: List<Pair<String, String>>, val foot: String) : SceneData {
        override val kind get() = SceneKind.RECAP
        override val texts get() = listOf(title) + rows.map { "${it.first} : ${it.second}" } + foot + tr("Et toi ? Fais ton Rewind avec Gulp")
        override val background get() = app.color
    }
}

/** A month of a streak's calendar: [days] has one mark per day. */
data class StreakMonth(val label: String, val days: List<Mark>) {
    enum class Mark { NONE, ACTIVE, STREAK }
}

/** [background] is the scene's colour (ARGB), [durationMs] how long it plays. */
enum class SceneKind(val background: Int, val durationMs: Int) {
    OPENING(0xFFFF3B30.toInt(), 3_800),
    TOTAL(0xFFFF8A1F.toInt(), 4_600),
    PODIUM(0xFFFFF4EA.toInt(), 5_000),
    FAST(0xFFFFC928.toInt(), 4_600),
    HOUR(0xFF24124F.toInt(), 5_000),
    RECORD(0xFF00A97A.toInt(), 4_600),
    REFRAIN(0xFFFF5C8A.toInt(), 4_400),
    EMOJI(0xFF3454F5.toInt(), 4_200),
    BIG(0xFFFF6A4D.toInt(), 5_400),
    THUMB(0xFFFFD84A.toInt(), 6_200),
    EQUAL(0xFFB9A6FF.toInt(), 6_200),
    QUIZ(0xFF7FE0C3.toInt(), 10_000),
    STREAK(0xFFFF9EC2.toInt(), 5_600),
    VERSUS(0xFF8ECBFF.toInt(), 5_600),
    PROFILE(0xFFFF9A4D.toInt(), 5_200),
    RECAP(0xFFFF6A4D.toInt(), 7_000),
}

/** A scene in its story: [from] is the colour of the scene before, that this one's covers as it opens. */
data class RewindScene(val data: SceneData, val from: Int = INK, val last: Boolean = false) {
    val kind: SceneKind get() = data.kind
    val durationMs: Int get() = kind.durationMs
    val background: Int get() = data.background

    /** Read aloud by TalkBack. */
    val description: String get() = data.texts.joinToString(". ")

    companion object {
        const val INK = 0xFF2A0F0A.toInt()

        /** The moment of a scene kept for a still picture: everything has landed, nothing has left. */
        const val POSE = 0.84f

        /** Moment of a quiz when it gives its answer by itself. */
        const val REVEAL = 0.62f
    }
}

object RewindPlan {
    const val WIDTH = 720
    const val HEIGHT = 1280
    const val FPS = 30

    /** Below this, a story would be empty. */
    const val MIN_MESSAGES = 10
    val TOO_SHORT = tr("Trop peu de messages pour un Rewind : il en faut au moins {0}.", MIN_MESSAGES)

    /** The periods worth offering for [messages], the default first. Never empty; two that hold the same messages are not both offered. */
    fun periods(messages: List<ChatMessage>): List<RewindPeriod> = periodsOf(messages) { it.clock }

    fun slice(messages: List<ChatMessage>, period: RewindPeriod): List<ChatMessage> = sliceOf(messages, period) { it.clock }

    fun <T> periodsOf(events: List<T>, clock: (T) -> Long): List<RewindPeriod> {
        if (events.isEmpty()) return listOf(RewindPeriod.All)
        val years = events.mapTo(HashSet()) { dateOf(clock(it)).year }.sortedDescending()
        val recent = sliceOf(events, RewindPeriod.LastYear, clock)
        return buildList {
            if (recent.size < events.size) add(RewindPeriod.LastYear)
            if (years.size > 1) years.forEach { add(RewindPeriod.Year(it)) }
            add(RewindPeriod.All)
        }
    }

    fun <T> sliceOf(events: List<T>, period: RewindPeriod, clock: (T) -> Long): List<T> = when (period) {
        RewindPeriod.All -> events
        is RewindPeriod.Year -> events.filter { dateOf(clock(it)).year == period.year }
        RewindPeriod.LastYear -> {
            val last = events.maxOfOrNull(clock)
            if (last == null) {
                events
            } else {
                val from = dateOf(last).minusYears(1).toEpochDay()
                events.filter { Math.floorDiv(clock(it), DAY) > from }
            }
        }
    }

    /**
     * The story of [stats] (the messages of the chosen period), or nothing when they are too few. [group] is the name
     * read on the file. [canShow] = whether the phone can draw an emoji (older ones miss the recent ones).
     */
    fun scenes(stats: ChatStats, group: String, names: RewindNames, canShow: (String) -> Boolean = { true }): List<RewindScene> {
        val total = stats.messages.size
        if (total < MIN_MESSAGES) return emptyList()
        val refrain = refrain(stats, names)
        val data = listOfNotNull(
            opening(stats, names.group(group)),
            total(stats),
            books(stats),
            podium(stats, names),
            fast(stats, names),
            hour(stats, names),
            record(stats),
            streak(stats),
            refrain,
            refrain?.let { quiz(stats, it, names) },
            emoji(stats, canShow),
        )
        return story(data + recap(stats, names, data))
    }

    /** [data] in order, each scene opening over the colour of the one before. */
    fun story(data: List<SceneData>): List<RewindScene> = data.mapIndexed { i, d ->
        RewindScene(d, from = if (i == 0) RewindScene.INK else data[i - 1].background, last = i == data.lastIndex)
    }

    private fun opening(stats: ChatStats, group: String): SceneData {
        val people = stats.people.size
        val line = when {
            people <= 1 -> tr("Une seule voix, beaucoup à dire.")
            people == 2 -> tr("Deux personnes, une discussion, zéro temps mort.")
            else -> tr("{0} personnes, une discussion, zéro temps mort.", people)
        }
        return SceneData.Opening(group, rangeLabel(dateOf(stats.first), dateOf(stats.last)), line)
    }

    private fun total(stats: ChatStats): SceneData {
        val total = stats.messages.size
        val average = (total.toDouble() / stats.days).roundToInt()
        val perDay = when {
            stats.days == 1 -> tr("Le tout en une seule journée.")
            average >= 2 -> tr("Soit {0} par jour en moyenne.", number(average))
            else -> tr("Répartis sur {0} jours.", number(stats.days))
        }
        // A step is about 70 cm.
        val metres = total * 0.7
        val line = when {
            metres >= 2_000 -> tr("À un pas par message, vous auriez marché {0} km.", number((metres / 1_000).roundToInt()))
            metres >= 200 -> tr("À un pas par message, vous auriez fait le tour du quartier.")
            else -> tr("Et ce n'est qu'un échauffement.")
        }
        return SceneData.Total(total, perDay, line)
    }

    private fun podium(stats: ChatStats, names: RewindNames): SceneData? {
        val top = stats.people.take(3)
        if (top.size < 2) return null
        val best = top[0].messages
        val ranks = top.map { Rank(names.of(it.name), number(it.messages), it.messages.toFloat() / best, it.colorIndex) }
        val share = (best * 100.0 / stats.messages.size).roundToInt()
        val tight = top[1].messages >= best * 0.95
        val line = when {
            tight -> tr("Ça se joue à presque rien. Belle bataille !")
            top.size == 2 -> tr("{0} % des messages d'un côté, une belle écoute de l'autre.", share)
            else -> tr("{0} % des messages pour la première place. Quelle énergie !", share)
        }
        return SceneData.Podium(if (stats.people.size == 2) tr("Le duo en chiffres") else tr("Le podium des bavards"), ranks, line)
    }

    private fun fast(stats: ChatStats, names: RewindNames): SceneData? {
        val podium = stats.replies(ReplyOptions()).podium
        if (podium.size < 2) return null
        val best = podium[0].average ?: return null
        val ranks = podium.map { r ->
            val s = r.average ?: best
            Rank(names.of(r.person.name), duration(s), (best / s.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f), r.person.colorIndex)
        }
        return SceneData.Fast(ranks[0], ranks.drop(1))
    }

    private fun hour(stats: ChatStats, names: RewindNames): SceneData? {
        val hours = stats.hours.toList()
        val peak = hours.indices.maxByOrNull { hours[it] } ?: return null
        if (hours[peak] < 3) return null
        val line = when (peak) {
            in 0..4 -> tr("Demain sera difficile, mais ça valait le coup.")
            in 5..10 -> tr("Le café n'a pas le temps de refroidir.")
            in 11..13 -> tr("Le repas peut bien attendre un peu.")
            in 14..17 -> tr("La pause de l'après-midi s'éternise.")
            in 18..20 -> tr("Le débrief du soir, c'est sacré.")
            else -> tr("« Allez, je vais dormir. » Ou pas.")
        }
        val owl = stats.people.maxByOrNull { it.night }?.takeIf { stats.people.size > 1 && it.night >= 5 }
        return SceneData.Hour(hours, peak, line, owl?.let { names.of(it.name) }, owl?.let { tr("{0} messages entre minuit et 5 h", number(it.night)) })
    }

    private fun books(stats: ChatStats): SceneData? {
        val books = (stats.words.toDouble() / PRINCE_WORDS).roundToInt()
        if (books < 1) return null
        return SceneData.Equal(
            title = tr("Mis bout à bout, vous avez écrit"),
            value = books.toDouble(),
            unit = if (books > 1) tr("livres") else tr("livre"),
            icon = "📖",
            count = books,
            line = tr("Environ {0} mots, ", number(stats.words)) + if (books > 1) tr("soit {0} fois Le Petit Prince.", books) else tr("la longueur du Petit Prince."),
            calc = tr("{0} mots comptés dans la discussion, divisés par environ {1} mots pour Le Petit Prince.", number(stats.words), number(PRINCE_WORDS)),
        )
    }

    private fun streak(stats: ChatStats): SceneData? =
        Streaks.scene(stats.daily.map { it.epochDay }, tr("Votre plus longue série"), tr("à vous écrire sans en rater un seul."))

    /** Who says the refrain most: only when somebody clearly does. */
    private fun quiz(stats: ChatStats, refrain: SceneData.Refrain, names: RewindNames): SceneData? {
        val key = refrain.text.lowercase()
        val said = stats.messages.filter { it.text.trimEnd('.', '!', '?', ' ', '…').lowercase() == key || it.text.lowercase() == key }
            .groupingBy { it.author }.eachCount()
        val rivals = stats.people.map { it.name }.sortedByDescending { said[it] ?: 0 }.take(3)
        if (rivals.size < 2) return null
        val best = said[rivals[0]] ?: 0
        if (best < 3 || best == (said[rivals[1]] ?: 0)) return null
        val right = best % rivals.size
        val answers = rivals.drop(1).toMutableList().apply { add(right, rivals[0]) }.map(names::of)
        return SceneData.Quiz(tr("Qui le dit le plus ?"), answers, right, tr("{0} fois à lui tout seul, ce pouce.", number(best)))
    }

    private fun recap(stats: ChatStats, names: RewindNames, scenes: List<SceneData>): SceneData {
        val rows = buildList {
            add(tr("Messages") to number(stats.messages.size))
            add(tr("Mots écrits") to number(stats.words))
            if (stats.people.size > 1) add(tr("Le plus bavard") to names.of(stats.people[0].name))
            scenes.filterIsInstance<SceneData.Fast>().firstOrNull()?.let { add(tr("Le plus rapide") to "${it.winner.name}, ${it.winner.value}") }
            scenes.filterIsInstance<SceneData.Hour>().firstOrNull()?.let { add(tr("Heure de pointe") to "${it.peak} h") }
            scenes.filterIsInstance<SceneData.Streak>().firstOrNull()?.let { add(tr("Série") to tr("{0} jours", it.days)) }
        }
        return SceneData.Recap(RewindApp.WHATSAPP, tr("Notre Rewind WhatsApp"), rows.take(5), rangeLabel(dateOf(stats.first), dateOf(stats.last)))
    }

    private fun record(stats: ChatStats): SceneData? {
        val day = stats.busiestDay ?: return null
        // On two or three days there is no record to speak of.
        if (stats.activeDays < 4 || day.messages < 10) return null
        val date = LocalDate.ofEpochDay(day.epochDay)
        val factor = day.messages.toDouble() * stats.activeDays / stats.messages.size
        val line = if (factor >= 1.8) tr("{0} fois plus qu'un jour normal. Il s'est passé quoi ?", factor.roundToInt()) else tr("Vos pouces s'en souviennent encore.")
        return SceneData.Record(WeekdayNames[date.dayOfWeek.value - 1], date.dayOfMonth, "${MONTHS[date.monthValue - 1]} ${date.year}", day.messages, line)
    }

    private fun refrain(stats: ChatStats, names: RewindNames): SceneData.Refrain? {
        val seen = HashMap<String, Boolean>()
        val best = stats.refrains.firstOrNull { r ->
            r.count >= 3 && r.label.length <= 60 && '\n' !in r.label && r.label.count { it.isLetter() } >= 2 &&
                !LINK.containsMatchIn(r.label) && !UNKIND.containsMatchIn(r.label) &&
                names.canQuote(r.label) { word -> seen.getOrPut(word) { writtenLowercase(stats.messages, word) } }
        } ?: return null
        return SceneData.Refrain(best.label, best.count)
    }

    private fun writtenLowercase(messages: List<ChatMessage>, word: String): Boolean {
        val alone = Regex("(?<!\\p{L})${Regex.escape(word)}(?!\\p{L})")
        return messages.any { word in it.text && alone.containsMatchIn(it.text) }
    }

    private fun emoji(stats: ChatStats, canShow: (String) -> Boolean): SceneData? {
        val shown = stats.emojis.filter { canShow(it.first) }
        val best = shown.firstOrNull()?.takeIf { it.second >= 3 } ?: return null
        return SceneData.Emoji(best.first, best.second, shown.drop(1).take(4).map { it.first })
    }

    /** "15 septembre 2026", "septembre 2026", "sept. – oct. 2026", "sept. 2025 – oct. 2026". */
    fun rangeLabel(first: LocalDate, last: LocalDate): String = when {
        first == last -> "${first.dayOfMonth} ${MONTHS[first.monthValue - 1]} ${first.year}"
        first.year == last.year && first.month == last.month -> "${MONTHS[first.monthValue - 1]} ${first.year}"
        first.year == last.year -> "${MonthNames[first.monthValue - 1]} – ${MonthNames[last.monthValue - 1]} ${last.year}"
        else -> "${MonthNames[first.monthValue - 1]} ${first.year} – ${MonthNames[last.monthValue - 1]} ${last.year}"
    }

    // MARK: - Video

    fun frames(scene: RewindScene): Int = scene.durationMs * FPS / 1_000

    fun totalFrames(scenes: List<RewindScene>): Int = scenes.sumOf(::frames)

    fun totalMs(scenes: List<RewindScene>): Long = totalFrames(scenes) * 1_000L / FPS

    /** The scene and its moment (0..1) at [frame] of the video. */
    fun at(scenes: List<RewindScene>, frame: Int): Pair<RewindScene, Float> {
        var f = frame
        for (scene in scenes) {
            val n = frames(scene)
            if (f < n) return scene to f.toFloat() / (n - 1)
            f -= n
        }
        return scenes.last() to 1f
    }

    fun frameName(frame: Int): String = String.format(Locale.ROOT, "f%05d.jpg", frame)

    /** FFmpeg arguments joining the JPEG frames of [dir] ([frameName], from 0) into [output]; both inside [root]. */
    fun args(root: String, dir: String, output: String): List<String> {
        require(FfmpegArgs.isInside(root, dir) && FfmpegArgs.isInside(root, output)) { "Chemins hors du dossier de travail" }
        return listOf(
            "-nostdin", "-hide_banner", "-y", "-nostats", "-progress", "pipe:1",
            "-protocol_whitelist", "file", "-format_whitelist", FfmpegArgs.FORMAT_WHITELIST,
            "-f", "image2", "-framerate", "$FPS", "-start_number", "0", "-i", "$dir/f%05d.jpg",
            // JPEG is full range BT.601: said and converted, so that the colours are the preview's.
            "-vf", "scale=in_range=pc:out_range=tv:in_color_matrix=bt601:out_color_matrix=bt709,format=yuv420p",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-r", "$FPS",
            "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv",
            "-movflags", "+faststart", output,
        )
    }

    internal fun dateOf(clock: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(clock, DAY))

    private const val DAY = 86_400L
    private const val PRINCE_WORDS = 16_000
    private val MONTHS = listOf(
        tr("janvier"), tr("février"), tr("mars"), tr("avril"), tr("mai"), tr("juin"), tr("juillet"), tr("août"), tr("septembre"), tr("octobre"), tr("novembre"), tr("décembre"),
    )
    private val LINK = Regex("https?://|www\\.", RegexOption.IGNORE_CASE)

    /** The story is shown to the whole group: no insult gets a scene. */
    internal val UNKIND = Regex(
        "\\b(conn?ards?|conn?asses?|cons?|connes?|putes?|salopes?|salauds?|pd|tapettes?|gouines?|b[aâ]tards?|bouffon(ne)?s?|ntm|fdp|tg|ta gueule|" +
            "moches?|débiles?|bitch|enculés?|bougnoules?)\\b|\\b(nique|encul|fuck|nigg|négro)",
        RegexOption.IGNORE_CASE,
    )
}

/** "12 480", with spaces that never break. */
fun number(n: Int): String = String.format(Locale.ROOT, "%,d", n).replace(',', '\u00A0')

/** "3,4", "254", "61 320": one decimal under ten. */
fun decimal(v: Double): String = when {
    v >= 10 || v == Math.rint(v) -> number(v.roundToInt())
    else -> String.format(Lang.locale, "%.1f", v).removeSuffix(",0").removeSuffix(".0")
}

/** Runs of days, for the calendar story. */
object Streaks {
    /** The longest run in the sorted, distinct [days] (epoch days), the latest one on a tie. */
    fun longest(days: List<Long>): LongRange? {
        var best: LongRange? = null
        var from = 0
        for (i in days.indices) {
            if (i > 0 && days[i] != days[i - 1] + 1) from = i
            val run = days[from]..days[i]
            if (best == null || run.last - run.first >= best.last - best.first) best = run
        }
        return best
    }

    /** The story of the longest run in [active] (epoch days, any order), or null under three days. */
    fun scene(active: List<Long>, title: String, line: String): SceneData.Streak? {
        val days = active.distinct().sorted()
        val run = longest(days) ?: return null
        val length = (run.last - run.first + 1).toInt()
        if (length < 3) return null
        val known = days.toHashSet()
        // Twelve months that hold the end of the run, and stop with the data.
        val end = java.time.YearMonth.from(LocalDate.ofEpochDay(run.last))
        val last = java.time.YearMonth.from(LocalDate.ofEpochDay(days.last()))
        val from = maxOf(minOf(java.time.YearMonth.from(LocalDate.ofEpochDay(run.first)), last.minusMonths(11)), end.minusMonths(11))
        val months = (0L until 12L).map { i ->
            val month = from.plusMonths(i)
            val first = month.atDay(1).toEpochDay()
            StreakMonth(
                MonthNames[month.monthValue - 1],
                (0 until month.lengthOfMonth()).map { d ->
                    val day = first + d
                    when {
                        day in run -> StreakMonth.Mark.STREAK
                        day in known -> StreakMonth.Mark.ACTIVE
                        else -> StreakMonth.Mark.NONE
                    }
                },
            )
        }
        return SceneData.Streak(title, length, months, line)
    }
}
