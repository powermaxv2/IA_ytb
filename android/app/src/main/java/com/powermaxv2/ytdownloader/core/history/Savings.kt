package com.powermaxv2.ytdownloader.core.history

import android.content.Context
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.SavedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The counter: [swallowed] = weight won in all (before − after), of which [freed] was really deleted from the phone
 * (a lighter copy frees nothing while the original is there). [celebrate] = level just reached, 0 when seen.
 */
data class SavingsState(val swallowed: Long = 0, val freed: Long = 0, val celebrate: Int = 0) {
    val level: Int get() = SavingsFacts.level(swallowed)
}

object SavingsFacts {
    private const val MO = 1_000_000L
    private const val GO = 1_000 * MO

    /** The sizes at which Gulp grows. */
    val MILESTONES = listOf(100 * MO, 500 * MO, GO, 5 * GO, 10 * GO, 50 * GO)

    /** Milestones reached: 0 to 6. */
    fun level(total: Long): Int = MILESTONES.count { it <= total }

    fun next(total: Long): Long? = MILESTONES.firstOrNull { it > total }

    /** Way from the last milestone to the next one, 0..1 (1 past the last). */
    fun progress(total: Long): Float {
        val next = next(total) ?: return 1f
        val from = MILESTONES.lastOrNull { it <= total } ?: 0L
        return ((total - from).toDouble() / (next - from)).toFloat().coerceIn(0f, 1f)
    }

    /** "500 Mo", "5 Go". */
    fun milestoneLabel(level: Int): String {
        val size = MILESTONES[(level - 1).coerceIn(MILESTONES.indices)]
        return if (size >= GO) tr("{0} Go", size / GO) else tr("{0} Mo", size / MO)
    }

    /** What is left before the next milestone. */
    fun nextLabel(total: Long): String = next(total)
        ?.let { tr("Encore {0} avant {1}", Fmt.bytes((it - total).toDouble()), milestoneLabel(level(total) + 1)) }
        ?: tr("Tous les paliers sont passés.")

    /** [bytes] won by one operation; a loss counts for nothing, so the totals never go down. */
    fun add(state: SavingsState, bytes: Long, freed: Boolean): SavingsState {
        val won = bytes.coerceAtLeast(0)
        if (won == 0L) return state
        fun plus(a: Long) = if (a > Long.MAX_VALUE - won) Long.MAX_VALUE else a + won
        val next = state.copy(swallowed = plus(state.swallowed), freed = if (freed) plus(state.freed) else state.freed)
        return if (next.level > state.level) next.copy(celebrate = next.level) else next
    }
}

/** "Mégaoctets avalés", kept across launches. Safe from any thread. */
class Savings(context: Context) {
    private val prefs = context.getSharedPreferences("savings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        SavingsState(
            swallowed = prefs.getLong(KEY_SWALLOWED, 0).coerceAtLeast(0),
            freed = prefs.getLong(KEY_FREED, 0).coerceAtLeast(0),
            celebrate = prefs.getInt(KEY_CELEBRATE, 0).coerceIn(0, SavingsFacts.MILESTONES.size),
        ),
    )
    val state: StateFlow<SavingsState> = _state.asStateFlow()

    /** The last milestone card saved (its level, its file): sharing it again saves nothing twice. */
    @Volatile
    var savedCard: Pair<Int, SavedFile>? = null

    /**
     * Counts one successful operation of [toolId] that won [bytes] (before − after). [freed]: the bytes really left
     * the phone; by default only for the tools that delete.
     */
    fun add(bytes: Long, toolId: String, freed: Boolean = toolId in DELETING) = store { SavingsFacts.add(it, bytes, freed) }

    /** The milestone card has been seen. */
    fun celebrated() = store { it.copy(celebrate = 0) }

    @Synchronized
    private fun store(change: (SavingsState) -> SavingsState) {
        val old = _state.value
        val next = change(old)
        if (next == old) return
        _state.value = next
        prefs.edit().putLong(KEY_SWALLOWED, next.swallowed).putLong(KEY_FREED, next.freed).putInt(KEY_CELEBRATE, next.celebrate).apply()
    }

    private companion object {
        val DELETING = setOf(ToolRegistry.CLEANER, ToolRegistry.PHOTO_DUPLICATES)
        const val KEY_SWALLOWED = "swallowed"
        const val KEY_FREED = "freed"
        const val KEY_CELEBRATE = "celebrate"
    }
}
