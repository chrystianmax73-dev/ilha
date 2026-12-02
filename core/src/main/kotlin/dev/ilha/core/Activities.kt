package dev.ilha.core

/** What the island can show. A higher priority wins the island when two are active. */
enum class ActivityKind(val priority: Int) {
    /** The calibration guide: a plain pill over the camera. Shown above everything while it is on. */
    GUIDE(1000),
    CALL(100),
    MESSAGE(60),
    /** An order on its way, a ride arriving: anything with a time of arrival. */
    LIVE(52),
    /** Headphones or a car connecting or disconnecting. */
    AUDIO(55),
    CHARGING(50),
    /** A timer, a stopwatch, a screen recording: anything with a running clock. */
    TIMER(46),
    NAV(30),
    /** A download or an upload, with a progress bar. */
    TRANSFER(20),
    MUSIC(10),
}

/** Bookkeeping for one activity. The content to draw lives in the app. */
data class IslandItem(
    val id: String,
    val kind: ActivityKind,
    val postedAt: Long,
    /** Epoch millis when it should disappear by itself, or null if it stays until its source ends it. */
    val expiresAt: Long? = null,
    /** Epoch millis after which it is no longer put on the pill by itself, but stays in the queue until [expiresAt]. */
    val showUntil: Long? = null,
)

object Presenter {
    /** Picks what the island shows now: highest priority, newest first on a tie, expired ones skipped. */
    fun pick(items: Collection<IslandItem>, now: Long): IslandItem? =
        items
            .filter { it.expiresAt == null || it.expiresAt > now }
            .maxWithOrNull(compareBy<IslandItem> { it.kind.priority }.thenBy { it.postedAt })

    /**
     * The activities the island can hold at once, best first. Up to [limit] of any other kind, and up to [chatLimit]
     * conversations: each person or group is its own activity, so a swipe can reach all of them.
     * The rest wait out of sight.
     */
    fun rank(items: Collection<IslandItem>, now: Long, limit: Int = MAX_ACTIVITIES, chatLimit: Int = MAX_CHATS): List<IslandItem> {
        val live = items
            .filter { it.expiresAt == null || it.expiresAt > now }
            .sortedWith(compareByDescending<IslandItem> { it.kind.priority }.thenByDescending { it.postedAt })
        val others = live.filter { it.kind != ActivityKind.MESSAGE }.take(limit)
        val chats = live.filter { it.kind == ActivityKind.MESSAGE }.take(chatLimit)
        return (others + chats).sortedWith(compareByDescending<IslandItem> { it.kind.priority }.thenByDescending { it.postedAt })
    }

    /**
     * Which of the [ranked] activities is on the pill. The best one, unless the user swiped to another
     * one recently: that choice is kept for [holdMs], so a new notification does not snatch the pill
     * from someone who is reading.
     */
    fun choose(ranked: List<IslandItem>, manualId: String?, manualAt: Long, now: Long, holdMs: Long = HOLD_MS): IslandItem? {
        if (manualId != null && now - manualAt < holdMs) ranked.firstOrNull { it.id == manualId }?.let { return it }
        return ranked.firstOrNull { it.showUntil == null || it.showUntil > now }
    }

    /** The neighbour of [currentId] in [ranked], wrapping round. Null when there is nothing to swipe to. */
    fun neighbour(ranked: List<IslandItem>, currentId: String?, direction: Int): IslandItem? {
        val list = ranked.filter { it.kind != ActivityKind.GUIDE }
        if (list.size < 2) return null
        val at = list.indexOfFirst { it.id == currentId }
        if (at < 0) return list.first()
        return list[Math.floorMod(at + direction, list.size)]
    }

    const val MAX_ACTIVITIES = 3
    /** Conversations that can wait in the queue at once. */
    const val MAX_CHATS = 6
    const val HOLD_MS = 12_000L
}
