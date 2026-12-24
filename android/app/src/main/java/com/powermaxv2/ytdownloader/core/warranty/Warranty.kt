package com.powermaxv2.ytdownloader.core.warranty

import com.powermaxv2.ytdownloader.core.convert.Csv
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.Instant
import java.time.temporal.ChronoUnit

// Tickets et garanties: what a card holds, its dates and the words that tell them. Pure, unit tested.

/** When the user wants to hear about the end of a warranty: days before it. */
enum class ReminderChoice(val key: String, val leads: List<Int>, val label: String) {
    BOTH("both", listOf(30, 7), tr("30 j et 7 j avant")),
    MONTH("month", listOf(30), tr("30 jours avant")),
    WEEK("week", listOf(7), tr("7 jours avant")),
    NONE("none", emptyList(), tr("Aucun")),
    ;

    companion object {
        fun of(key: String?): ReminderChoice = entries.firstOrNull { it.key == key } ?: BOTH
    }
}

/** One purchase and its warranty; [photos] are file names in the private photos folder. */
data class Warranty(
    val id: String,
    val name: String,
    val store: String = "",
    val purchase: LocalDate,
    val months: Int = WarrantyDates.DEFAULT_MONTHS,
    val priceCents: Long? = null,
    val note: String = "",
    val photos: List<String> = emptyList(),
    val reminders: ReminderChoice = ReminderChoice.BOTH,
    val archived: Boolean = false,
) {
    /** Last day covered. */
    val end: LocalDate get() = WarrantyDates.end(purchase, months)
}

object WarrantyDates {
    const val DEFAULT_MONTHS = 24
    const val MAX_MONTHS = 600

    /** Durations offered as chips, in months. */
    val PRESETS = listOf(6, 12, 24, 36, 60)

    /** Same day of the month [months] later, or the month's last day when it is shorter (31 August + 6 months = 28 February). */
    fun end(purchase: LocalDate, months: Int): LocalDate = purchase.plusMonths(months.toLong())

    fun daysLeft(end: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(today, end)

    /** The last day still counts: over from the day after. */
    fun isOver(end: LocalDate, today: LocalDate): Boolean = today.isAfter(end)

    /** Share of the warranty still ahead, 0..1. */
    fun fractionLeft(w: Warranty, today: LocalDate): Float {
        val total = ChronoUnit.DAYS.between(w.purchase, w.end).coerceAtLeast(1)
        return (daysLeft(w.end, today).toFloat() / total).coerceIn(0f, 1f)
    }

    /** "encore 5 mois", "finit dans 12 jours", "finit demain", "terminée". */
    fun remaining(end: LocalDate, today: LocalDate): String {
        val days = daysLeft(end, today)
        return when {
            days < 0 -> tr("terminée")
            days == 0L -> tr("finit aujourd'hui")
            days == 1L -> tr("finit demain")
            days < MONTHS_FROM_DAYS -> tr("finit dans {0} jours", days)
            else -> tr("encore {0}", duration(Period.between(today, end).toTotalMonths().toInt()))
        }
    }

    /** Number and unit for the middle of the ring: "12" to "jours", "5" to "mois", "3" to "ans". */
    fun short(end: LocalDate, today: LocalDate): Pair<String, String> {
        val days = daysLeft(end, today)
        val months = if (days >= 0) Period.between(today, end).toTotalMonths().toInt() else 0
        return when {
            days < 0 -> "0" to tr("fini")
            days < MONTHS_FROM_DAYS -> "$days" to if (days > 1) tr("jours") else tr("jour")
            months < 24 -> "$months" to tr("mois")
            else -> "${months / 12}" to tr("ans")
        }
    }

    /** "6 mois", "1 an", "2 ans et 3 mois". */
    fun duration(months: Int): String {
        val y = months / 12
        val m = months % 12
        val years = if (y == 1) tr("1 an") else tr("{0} ans", y)
        return when {
            y == 0 -> tr("{0} mois", m)
            m == 0 -> years
            else -> tr("{0} et {1} mois", years, m)
        }
    }

    /** "1er mars 2027". */
    fun long(date: LocalDate): String =
        "${if (date.dayOfMonth == 1) tr("1er") else "${date.dayOfMonth}"} ${MONTHS[date.monthValue - 1]} ${date.year}"

    /** The Material date picker speaks in UTC midnights, whatever the phone's zone. */
    fun toPicker(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun fromPicker(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    /** Two full months never last longer than this: from there on, "encore 2 mois" is always true. */
    private const val MONTHS_FROM_DAYS = 62

    private val MONTHS = listOf(
        tr("janvier"), tr("février"), tr("mars"), tr("avril"), tr("mai"), tr("juin"), tr("juillet"), tr("août"), tr("septembre"), tr("octobre"), tr("novembre"), tr("décembre"),
    )
}

object Warranties {
    /** Soonest end first; the ones already over come last, latest first. */
    fun sorted(items: List<Warranty>, today: LocalDate): List<Warranty> {
        val (over, running) = items.partition { WarrantyDates.isOver(it.end, today) }
        return running.sortedWith(compareBy({ it.end }, { fold(it.name) }, { it.id })) +
            over.sortedWith(compareByDescending<Warranty> { it.end }.thenBy { fold(it.name) }.thenBy { it.id })
    }

    /** Every word of [query] is found in the name, the shop or the note, whatever the accents and capitals. */
    fun search(items: List<Warranty>, query: String): List<Warranty> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return items
        return items.filter { w ->
            val text = fold("${w.name} ${w.store} ${w.note}")
            words.all { it in text }
        }
    }

    private fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(java.util.Locale.ROOT)

    private val MARKS = Regex("\\p{Mn}+")
}

object Price {
    private const val MAX_CENTS = 99_999_999_99L

    /** "1 299,90", "1.299,90 €", "49.9" → cents; null when it is not a price. */
    fun parse(text: String): Long? {
        val t = text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' || it == '€' }
        if (t.isEmpty() || t.any { it !in '0'..'9' && it != ',' && it != '.' }) return null
        val cut = maxOf(t.lastIndexOf(','), t.lastIndexOf('.'))
        val decimals = if (cut < 0) "" else t.substring(cut + 1)
        // Three digits after the mark: thousands ("1.299"), not a price with three decimals.
        val split = cut >= 0 && decimals.length != 3
        if (split && decimals.length > 2) return null
        val whole = (if (split) t.substring(0, cut) else t).filter { it in '0'..'9' }
        if (whole.isEmpty() && decimals.isEmpty()) return null
        val euros = whole.ifEmpty { "0" }.toLongOrNull() ?: return null
        if (euros > MAX_CENTS / 100) return null
        return euros * 100 + (if (split) decimals.padEnd(2, '0').toLong() else 0L)
    }

    /** "1 299,90 €" ("49 €" when round). */
    fun format(cents: Long): String = field(cents, "\u00A0") + "\u00A0€"

    /** What goes back in the price field, or in a spreadsheet: "1299,90". */
    fun field(cents: Long, group: String = ""): String {
        val whole = (cents / 100).toString().reversed().chunked(3).joinToString(group.reversed()).reversed()
        val rest = (cents % 100).toInt()
        return if (rest == 0) whole else "$whole${Lang.decimal}${rest.toString().padStart(2, '0')}"
    }
}

/** The table of the "Tout exporter" archive: ";" and a byte order mark, what a French spreadsheet opens as is. */
object WarrantyCsv {
    private val HEADER = listOf(
        tr("Objet"), tr("Magasin"), tr("Date d'achat"), tr("Garantie (mois)"), tr("Fin de garantie"), tr("Prix (€)"), tr("Note"), tr("Rappels"), tr("Archivé"), tr("Photos"),
    )

    /** [photos] gives the names the pictures have in the archive. */
    fun write(items: List<Warranty>, photos: (Warranty) -> List<String>): String =
        "\uFEFF" + Csv.write(
            listOf(HEADER) + items.map { w ->
                listOf(
                    guard(w.name),
                    guard(w.store),
                    w.purchase.toString(),
                    w.months.toString(),
                    w.end.toString(),
                    w.priceCents?.let { Price.field(it) }.orEmpty(),
                    guard(w.note),
                    w.reminders.label,
                    if (w.archived) tr("oui") else tr("non"),
                    guard(photos(w).joinToString(", ")),
                )
            },
            delimiter = ';',
        )

    /** A text that a spreadsheet would run as a formula gets a leading apostrophe: it stays a text. */
    fun guard(text: String): String {
        val first = text.firstOrNull { !it.isWhitespace() }
        return if (first != null && first in FORMULA || text.firstOrNull() in listOf('\t', '\r', '\n')) "'$text" else text
    }

    private const val FORMULA = "=+-@＝＋－＠"
}

/** A reminder dealt with (shown, or already past when the card was written), so it never comes twice. */
data class ReminderMark(val id: String, val end: LocalDate, val lead: Int, val on: LocalDate)

/** A warranty to announce now, for one or several of its reminders. */
data class DueReminder(val warranty: Warranty, val leads: List<Int>)

/** Which reminders are due and when the next one is. Times are recomputed from the dates in the phone's current zone. */
object ReminderPlan {
    private val HOUR: LocalTime = LocalTime.of(10, 0)

    /** 10:00 on the phone's clock, [lead] days before the end. */
    fun instant(w: Warranty, lead: Int, zone: ZoneId): Instant =
        w.end.minusDays(lead.toLong()).atTime(HOUR).atZone(zone).toInstant()

    /** Reminders whose time has come (also the ones missed while the phone was off), while the warranty still runs. */
    fun due(items: List<Warranty>, marks: List<ReminderMark>, now: Instant, zone: ZoneId): List<DueReminder> {
        val today = now.atZone(zone).toLocalDate()
        return items.filter { !it.archived && !WarrantyDates.isOver(it.end, today) }.mapNotNull { w ->
            val leads = w.reminders.leads.filter { !handled(marks, w, it, today) && !instant(w, it, zone).isAfter(now) }
            if (leads.isEmpty()) null else DueReminder(w, leads)
        }
    }

    /** The next moment to wake up, or null. */
    fun next(items: List<Warranty>, marks: List<ReminderMark>, now: Instant, zone: ZoneId): Instant? {
        val today = now.atZone(zone).toLocalDate()
        return items.filter { !it.archived }
            .flatMap { w -> w.reminders.leads.filter { !handled(marks, w, it, today) }.map { instant(w, it, zone) } }
            .filter { it.isAfter(now) }
            .minOrNull()
    }

    /** Day of the next reminder of [w], for its card. */
    fun nextDay(w: Warranty, now: Instant, zone: ZoneId): LocalDate? =
        if (w.archived) null else next(listOf(w), emptyList(), now, zone)?.atZone(zone)?.toLocalDate()

    /** Marks for the reminders of [w] already past at [now]: a card written late must not ring at once. */
    fun past(w: Warranty, now: Instant, zone: ZoneId): List<ReminderMark> =
        w.reminders.leads.filter { !instant(w, it, zone).isAfter(now) }.map { ReminderMark(w.id, w.end, it, now.atZone(zone).toLocalDate()) }

    /** Only the marks that still concern a card with the same end date. */
    fun prune(marks: List<ReminderMark>, items: List<Warranty>): List<ReminderMark> {
        val ends = items.associate { it.id to it.end }
        return marks.filter { ends[it.id] == it.end }.distinct()
    }

    /** A mark from a day still to come was made while the phone's clock was wrong: it does not count. */
    private fun handled(marks: List<ReminderMark>, w: Warranty, lead: Int, today: LocalDate): Boolean =
        marks.any { it.id == w.id && it.end == w.end && it.lead == lead && !it.on.isAfter(today) }

    fun encode(marks: List<ReminderMark>): String =
        marks.joinToString("\n") { "${it.id}|${it.end}|${it.lead}|${it.on}" }

    fun decode(text: String?): List<ReminderMark> = text.orEmpty().lines().mapNotNull { line ->
        val p = line.split('|')
        runCatching { ReminderMark(p[0], LocalDate.parse(p[1]), p[2].toInt(), LocalDate.parse(p[3])) }.getOrNull()
    }
}
