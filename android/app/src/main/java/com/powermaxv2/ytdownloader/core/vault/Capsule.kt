package com.powermaxv2.ytdownloader.core.vault

import com.powermaxv2.ytdownloader.core.i18n.tr
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// "Capsule temporelle": a few photos, a video or a voice note and a short text, sealed in the Coffre-fort and kept out
// of sight until a day chosen by the user. The rules are here (plain JVM, tested off the phone), the disk in CapsuleStore.

/** One capsule. [opened] once is opened for good, whatever the phone's clock says afterwards. */
data class Capsule(
    val id: String,
    val title: String,
    val note: String,
    val openAt: Long,
    val createdAt: Long,
    val files: List<VaultItem> = emptyList(),
    val opened: Boolean = false,
    val remind: Boolean = false,
) {
    fun isDue(now: Long): Boolean = opened || now >= openAt

    /** What the screen may know before it is opened: the title and the dates, not even how many files are inside. */
    fun curtained(): Capsule = if (opened) this else copy(note = "", files = emptyList())

    /** Share of the wait already gone, 0..1. */
    fun waited(now: Long): Float =
        if (isDue(now)) 1f else ((now - createdAt).toFloat() / (openAt - createdAt).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/** A file picked for a capsule being written: only sealed when the capsule closes. */
data class CapsulePick(val uri: String, val name: String, val mime: String, val size: Long) {
    val kind: VaultKind get() = VaultKind.of(mime)
}

/** The capsule being written: in memory only, forgotten when the vault locks. */
data class CapsuleDraft(
    val title: String = "",
    val note: String = "",
    val date: LocalDate? = null,
    val picks: List<CapsulePick> = emptyList(),
    val remind: Boolean = false,
    /** Why the last files were refused, or why the capsule did not close. */
    val message: String? = null,
) {
    /** What is missing before it can close, or null. */
    fun problem(today: LocalDate): String? = when {
        picks.isEmpty() && note.isBlank() -> tr("Mets au moins une photo ou un petit mot dedans.")
        title.isBlank() -> tr("Donne-lui un titre.")
        date == null -> tr("Choisis le jour de l'ouverture.")
        !date.isAfter(today) -> tr("Choisis un jour à partir de demain.")
        date.isAfter(CapsuleDates.latest(today)) -> tr("Pas plus de {0} ans.", CapsuleDates.MAX_YEARS)
        else -> null
    }

    /** [more] added: [MAX_PHOTOS] photos, and one video or one sound. The rest is refused with a [message]. */
    fun plus(more: List<CapsulePick>): CapsuleDraft {
        val kept = picks.toMutableList()
        var refused: String? = null
        more.forEach { pick ->
            when {
                kept.any { it.uri == pick.uri } -> Unit
                pick.kind == VaultKind.PHOTO ->
                    if (kept.count { it.kind == VaultKind.PHOTO } < MAX_PHOTOS) kept += pick else refused = tr("{0} photos au plus par capsule.", MAX_PHOTOS)
                pick.kind == VaultKind.VIDEO || pick.kind == VaultKind.AUDIO ->
                    if (kept.none { it.kind != VaultKind.PHOTO }) kept += pick else refused = tr("Une seule vidéo ou un seul vocal par capsule.")
                else -> refused = tr("Une capsule prend des photos, une vidéo ou un vocal.")
            }
        }
        return copy(picks = kept, message = refused)
    }

    companion object {
        const val MAX_PHOTOS = 12
        const val MAX_TITLE = 60
        const val MAX_NOTE = 2_000
    }
}

object CapsuleDates {
    const val MAX_YEARS = 50

    /** Waits offered as chips, in months. */
    val PRESETS = listOf(1, 6, 12, 60)

    fun latest(today: LocalDate): LocalDate = today.plusYears(MAX_YEARS.toLong())

    /** A capsule opens when its day starts. */
    fun openAt(date: LocalDate, zone: ZoneId): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    fun dayOf(openAt: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(openAt).atZone(zone).toLocalDate()

    /** "dans 2 ans et 3 mois", "dans 12 jours", "demain", "dans 3 h 05", "dans 12 min", "c'est le moment". */
    fun countdown(openAt: Long, now: Long, zone: ZoneId): String {
        val left = openAt - now
        if (left <= 0) return tr("c'est le moment")
        val minutes = (left + 59_999) / 60_000
        if (minutes < 60) return tr("dans {0} min", minutes)
        if (minutes < 24 * 60) return tr("dans {0} h %02d", minutes / 60).format(minutes % 60)
        val today = dayOf(now, zone)
        val day = dayOf(openAt, zone)
        val days = ChronoUnit.DAYS.between(today, day)
        if (days <= 1) return tr("demain")
        if (days < 60) return tr("dans {0} jours", days)
        val period = Period.between(today, day)
        val years = if (period.years == 1) tr("1 an") else tr("{0} ans", period.years)
        return when {
            period.years == 0 -> tr("dans {0} mois", period.months)
            period.months == 0 -> tr("dans {0}", years)
            else -> tr("dans {0} et {1} mois", years, period.months)
        }
    }
}

/** The highest time seen so far, with the phone's running time (which nobody can set) and start-up number at that moment. */
data class ClockMark(val wall: Long, val elapsed: Long, val boot: Int) {
    fun encode(): String = "$wall;$elapsed;$boot"

    companion object {
        fun decode(text: String?): ClockMark? {
            val parts = text?.split(';')?.takeIf { it.size == 3 } ?: return null
            return ClockMark(parts[0].toLongOrNull() ?: return null, parts[1].toLongOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
        }
    }
}

/**
 * The time the capsules believe. Best effort, not a lock: time never goes back, and a clock pushed forward while the
 * phone runs is caught against its running time. Restarting the phone with a false date still gets through.
 */
object CapsuleClock {
    /** The phone corrects its clock by a few seconds on its own. */
    const val TOLERANCE_MS = 10 * 60_000L

    /** [jumped]: the phone's clock leapt forward, so [now] is Gulp's own count. */
    data class Reading(val now: Long, val mark: ClockMark, val jumped: Boolean)

    fun read(mark: ClockMark?, wall: Long, elapsed: Long, boot: Int): Reading {
        if (mark == null) return Reading(wall, ClockMark(wall, elapsed, boot), false)
        val sameBoot = boot >= 0 && boot == mark.boot && elapsed >= mark.elapsed
        val expected = if (sameBoot) mark.wall + (elapsed - mark.elapsed) else mark.wall
        val jumped = sameBoot && wall > expected + TOLERANCE_MS
        val now = if (jumped) expected else maxOf(wall, expected)
        return Reading(now, ClockMark(now, elapsed, boot), jumped)
    }
}

/** The reminders waiting, by capsule: only a random id and a time, since they are kept outside the vault. */
object CapsulePlan {
    /** Ten in the morning of the day. */
    fun remindAt(date: LocalDate, zone: ZoneId): Long = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    fun due(waiting: Map<String, Long>, now: Long): Set<String> = waiting.filterValues { it <= now }.keys

    fun next(waiting: Map<String, Long>, now: Long): Long? = waiting.values.filter { it > now }.minOrNull()

    fun encode(waiting: Map<String, Long>): String = waiting.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun decode(text: String?): Map<String, Long> = text.orEmpty().split(',').mapNotNull { entry ->
        val at = entry.substringAfter(':', "").toLongOrNull()
        val id = entry.substringBefore(':')
        if (at == null || id.isEmpty()) null else id to at
    }.toMap()
}
