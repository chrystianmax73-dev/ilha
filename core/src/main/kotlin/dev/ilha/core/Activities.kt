package dev.ilha.core

/** What the island can show. A higher priority wins the island when two are active. */
enum class ActivityKind(val priority: Int) {
    /** The calibration guide: a plain pill over the camera. Shown above everything while it is on. */
    GUIDE(1000),
    CALL(100),
    MESSAGE(60),
    /** Headphones or a car connecting or disconnecting. */
    AUDIO(55),
    CHARGING(50),
    MUSIC(10),
}

/** Bookkeeping for one activity. The content to draw lives in the app. */
data class IslandItem(
    val id: String,
    val kind: ActivityKind,
    val postedAt: Long,
    /** Epoch millis when it should disappear by itself, or null if it stays until its source ends it. */
    val expiresAt: Long? = null,
)

object Presenter {
    /** Picks what the island shows now: highest priority, newest first on a tie, expired ones skipped. */
    fun pick(items: Collection<IslandItem>, now: Long): IslandItem? =
        items
            .filter { it.expiresAt == null || it.expiresAt > now }
            .maxWithOrNull(compareBy<IslandItem> { it.kind.priority }.thenBy { it.postedAt })
}
