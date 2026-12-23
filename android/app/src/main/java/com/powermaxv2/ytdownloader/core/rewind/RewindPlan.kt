package com.powermaxv2.ytdownloader.core.rewind

import com.powermaxv2.ytdownloader.core.chat.ChatMessage
import com.powermaxv2.ytdownloader.core.chat.ChatStats
import com.powermaxv2.ytdownloader.core.chat.MonthNames
import com.powermaxv2.ytdownloader.core.chat.ReplyOptions
import com.powermaxv2.ytdownloader.core.chat.WeekdayNames
import com.powermaxv2.ytdownloader.core.chat.duration
import com.powermaxv2.ytdownloader.core.convert.FfmpegArgs
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

// What "Gulp Rewind" tells about a discussion: the part of it that is looked at, then up to nine scenes, each one
// only when the discussion has enough to say. Pure Kotlin: the drawing is RewindPainter's.

/** The part of the discussion the story is about. */
sealed interface RewindPeriod {
    val label: String

    data object LastYear : RewindPeriod {
        override val label = "12 derniers mois"
    }

    data class Year(val year: Int) : RewindPeriod {
        override val label = "$year"
    }

    data object All : RewindPeriod {
        override val label = "Tout"
    }
}

/** A person of a ranking: [value] is what is written next to them, [share] 0..1 of the first one's. */
data class Rank(val name: String, val value: String, val share: Float, val color: Int)

/** One scene's content. [texts] = everything about the discussion that gets drawn. */
sealed interface SceneData {
    val kind: SceneKind
    val texts: List<String>

    data class Opening(val group: String, val period: String, val line: String) : SceneData {
        override val kind get() = SceneKind.OPENING
        override val texts get() = listOf("Le Rewind de", group, period, line)
    }

    data class Total(val count: Int, val perDay: String, val line: String) : SceneData {
        override val kind get() = SceneKind.TOTAL
        override val texts get() = listOf("${number(count)} messages", perDay, line)
    }

    /** Two or three people, first one first. */
    data class Podium(val title: String, val ranks: List<Rank>, val line: String) : SceneData {
        override val kind get() = SceneKind.PODIUM
        override val texts get() = listOf(title) + ranks.flatMap { listOf(it.name, it.value) } + line
    }

    data class Fast(val winner: Rank, val others: List<Rank>) : SceneData {
        override val kind get() = SceneKind.FAST
        override val texts get() = listOf("Plus vite que son ombre", winner.name, winner.value) + others.flatMap { listOf(it.name, it.value) }
    }

    /** [hours] = messages per hour of the day; [owl] = who writes most between midnight and 5 a.m. */
    data class Hour(val hours: List<Int>, val peak: Int, val line: String, val owl: String?, val owlLine: String?) : SceneData {
        override val kind get() = SceneKind.HOUR
        override val texts get() = listOfNotNull("L'heure de folie", "$peak h", line, owl, owlLine)
    }

    data class Record(val weekday: String, val day: Int, val month: String, val count: Int, val line: String) : SceneData {
        override val kind get() = SceneKind.RECORD
        override val texts get() = listOf("Le jour record", "$weekday $day $month", "${number(count)} messages", line)
    }

    data class Refrain(val text: String, val count: Int) : SceneData {
        override val kind get() = SceneKind.REFRAIN
        override val texts get() = listOf("Le refrain du groupe", text, "${number(count)} fois")
    }

    data class Emoji(val emoji: String, val count: Int, val others: List<String>) : SceneData {
        override val kind get() = SceneKind.EMOJI
        override val texts get() = listOf("L'emoji fétiche", emoji, "${number(count)} fois") + others
    }

    data object Final : SceneData {
        override val kind get() = SceneKind.FINAL
        override val texts get() = listOf("Et ton groupe ?", "Fais son Rewind avec Gulp")
    }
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
    FINAL(0xFFFF3B30.toInt(), 4_400),
}

/** A scene in its story: [from] is the colour of the scene before, that this one's covers as it opens. */
data class RewindScene(val data: SceneData, val from: Int = INK, val last: Boolean = false) {
    val kind: SceneKind get() = data.kind
    val durationMs: Int get() = kind.durationMs

    /** Read aloud by TalkBack. */
    val description: String get() = data.texts.joinToString(". ")

    companion object {
        const val INK = 0xFF2A0F0A.toInt()

        /** The moment of a scene kept for a still picture: everything has landed, nothing has left. */
        const val POSE = 0.84f
    }
}

object RewindPlan {
    const val WIDTH = 720
    const val HEIGHT = 1280
    const val FPS = 30

    /** Below this, a story would be empty. */
    const val MIN_MESSAGES = 10
    const val TOO_SHORT = "Trop peu de messages pour un Rewind : il en faut au moins $MIN_MESSAGES."

    /** The periods worth offering for [messages], the default first. Never empty; two that hold the same messages are not both offered. */
    fun periods(messages: List<ChatMessage>): List<RewindPeriod> {
        if (messages.isEmpty()) return listOf(RewindPeriod.All)
        val years = messages.mapTo(HashSet()) { dateOf(it.clock).year }.sortedDescending()
        val recent = slice(messages, RewindPeriod.LastYear)
        return buildList {
            if (recent.size < messages.size) add(RewindPeriod.LastYear)
            if (years.size > 1) years.forEach { add(RewindPeriod.Year(it)) }
            add(RewindPeriod.All)
        }
    }

    fun slice(messages: List<ChatMessage>, period: RewindPeriod): List<ChatMessage> = when (period) {
        RewindPeriod.All -> messages
        is RewindPeriod.Year -> messages.filter { dateOf(it.clock).year == period.year }
        RewindPeriod.LastYear -> {
            val last = messages.maxOfOrNull { it.clock }
            if (last == null) {
                messages
            } else {
                val from = dateOf(last).minusYears(1).toEpochDay()
                messages.filter { Math.floorDiv(it.clock, DAY) > from }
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
        val data = listOfNotNull(
            opening(stats, names.group(group)),
            total(stats),
            podium(stats, names),
            fast(stats, names),
            hour(stats, names),
            record(stats),
            refrain(stats, names),
            emoji(stats, canShow),
            SceneData.Final,
        )
        return story(data)
    }

    /** [data] in order, each scene opening over the colour of the one before. */
    fun story(data: List<SceneData>): List<RewindScene> = data.mapIndexed { i, d ->
        RewindScene(d, from = if (i == 0) RewindScene.INK else data[i - 1].kind.background, last = i == data.lastIndex)
    }

    private fun opening(stats: ChatStats, group: String): SceneData {
        val people = stats.people.size
        val line = when {
            people <= 1 -> "Une seule voix, beaucoup à dire."
            people == 2 -> "Deux personnes, une discussion, zéro temps mort."
            else -> "$people personnes, une discussion, zéro temps mort."
        }
        return SceneData.Opening(group, rangeLabel(dateOf(stats.first), dateOf(stats.last)), line)
    }

    private fun total(stats: ChatStats): SceneData {
        val total = stats.messages.size
        val average = (total.toDouble() / stats.days).roundToInt()
        val perDay = when {
            stats.days == 1 -> "Le tout en une seule journée."
            average >= 2 -> "Soit ${number(average)} par jour en moyenne."
            else -> "Répartis sur ${number(stats.days)} jours."
        }
        // A step is about 70 cm.
        val metres = total * 0.7
        val line = when {
            metres >= 2_000 -> "À un pas par message, vous auriez marché ${number((metres / 1_000).roundToInt())} km."
            metres >= 200 -> "À un pas par message, vous auriez fait le tour du quartier."
            else -> "Et ce n'est qu'un échauffement."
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
            tight -> "Ça se joue à presque rien. Belle bataille !"
            top.size == 2 -> "$share % des messages d'un côté, une belle écoute de l'autre."
            else -> "$share % des messages pour la première place. Quelle énergie !"
        }
        return SceneData.Podium(if (stats.people.size == 2) "Le duo en chiffres" else "Le podium des bavards", ranks, line)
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
            in 0..4 -> "Demain sera difficile, mais ça valait le coup."
            in 5..10 -> "Le café n'a pas le temps de refroidir."
            in 11..13 -> "Le repas peut bien attendre un peu."
            in 14..17 -> "La pause de l'après-midi s'éternise."
            in 18..20 -> "Le débrief du soir, c'est sacré."
            else -> "« Allez, je vais dormir. » Ou pas."
        }
        val owl = stats.people.maxByOrNull { it.night }?.takeIf { stats.people.size > 1 && it.night >= 5 }
        return SceneData.Hour(hours, peak, line, owl?.let { names.of(it.name) }, owl?.let { "${number(it.night)} messages entre minuit et 5 h" })
    }

    private fun record(stats: ChatStats): SceneData? {
        val day = stats.busiestDay ?: return null
        // On two or three days there is no record to speak of.
        if (stats.activeDays < 4 || day.messages < 10) return null
        val date = LocalDate.ofEpochDay(day.epochDay)
        val factor = day.messages.toDouble() * stats.activeDays / stats.messages.size
        val line = if (factor >= 1.8) "${factor.roundToInt()} fois plus qu'un jour normal. Il s'est passé quoi ?" else "Vos pouces s'en souviennent encore."
        return SceneData.Record(WeekdayNames[date.dayOfWeek.value - 1], date.dayOfMonth, "${MONTHS[date.monthValue - 1]} ${date.year}", day.messages, line)
    }

    private fun refrain(stats: ChatStats, names: RewindNames): SceneData? {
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

    private fun dateOf(clock: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(clock, DAY))

    private const val DAY = 86_400L
    private val MONTHS = listOf(
        "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre",
    )
    private val LINK = Regex("https?://|www\\.", RegexOption.IGNORE_CASE)

    /** The story is shown to the whole group: no insult gets a scene. */
    private val UNKIND = Regex(
        "\\b(conn?ards?|conn?asses?|cons?|connes?|putes?|salopes?|salauds?|pd|tapettes?|gouines?|b[aâ]tards?|bouffon(ne)?s?|ntm|fdp|tg|ta gueule|" +
            "moches?|débiles?|bitch|enculés?|bougnoules?)\\b|\\b(nique|encul|fuck|nigg|négro)",
        RegexOption.IGNORE_CASE,
    )
}

/** "12 480", with spaces that never break. */
fun number(n: Int): String = String.format(Locale.ROOT, "%,d", n).replace(',', '\u00A0')
