package com.powermaxv2.ytdownloader.core.rewind

/** What happened, whatever the app calls it. */
enum class EventKind { VIEW, LIKE, SEARCH, SHARE, PLAY, SNAP_SENT, SNAP_RECEIVED, MESSAGE_SENT, MESSAGE_RECEIVED, FOLLOWER }

/**
 * One line of an export. [clock] = seconds as read on a clock in the phone's time zone (like ChatMessage.clock).
 * [who] = the friend, account, channel, artist or server; [what] = the video, track or search. [size] = milliseconds
 * played, or words written. [skipped]: a track that was passed.
 */
data class SocialEvent(
    val clock: Long,
    val kind: EventKind,
    val who: String? = null,
    val what: String? = null,
    val size: Long = 0,
    val skipped: Boolean = false,
)

/** An export read: [events] in order of time. [truncated] = the file held more than Gulp keeps in memory. */
class SocialData(val app: RewindApp, events: List<SocialEvent>, val truncated: Boolean = false) {
    val events: List<SocialEvent> = events.sortedBy { it.clock }

    /** What the story counts first: a Snapchat file without its snap log still has its messages. */
    val main: EventKind = KINDS.getValue(app).let { kinds ->
        val counts = this.events.groupingBy { it.kind }.eachCount()
        kinds.firstOrNull { (counts[it] ?: 0) >= RewindPlan.MIN_MESSAGES } ?: kinds.maxByOrNull { counts[it] ?: 0 }!!
    }

    companion object {
        private val KINDS = mapOf(
            RewindApp.WHATSAPP to listOf(EventKind.MESSAGE_SENT),
            RewindApp.TIKTOK to listOf(EventKind.VIEW, EventKind.LIKE),
            RewindApp.INSTAGRAM to listOf(EventKind.LIKE, EventKind.MESSAGE_SENT),
            RewindApp.SPOTIFY to listOf(EventKind.PLAY),
            RewindApp.YOUTUBE to listOf(EventKind.VIEW),
            RewindApp.SNAPCHAT to listOf(EventKind.SNAP_SENT, EventKind.MESSAGE_SENT),
            RewindApp.DISCORD to listOf(EventKind.MESSAGE_SENT),
        )
    }
}
