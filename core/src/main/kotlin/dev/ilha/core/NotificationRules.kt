package dev.ilha.core

/** What the island needs to know about a notification to decide on it. No text: only facts about it. */
data class NotifInfo(
    val packageName: String,
    /** `Notification.category`, such as "msg", "call", "email". Many apps leave it empty. */
    val category: String?,
    /** `Notification.EXTRA_TEMPLATE`, which says if the app used the messaging style. */
    val template: String?,
    val ongoing: Boolean = false,
    val groupSummary: Boolean = false,
    val foregroundService: Boolean = false,
    val hasTitleOrText: Boolean = true,
    /** Size of the progress bar, or 0 when there is none. */
    val progressMax: Int = 0,
    /** A spinner with no end, which says nothing worth showing. */
    val progressIndeterminate: Boolean = false,
    /** The notification shows a running clock. */
    val chronometer: Boolean = false,
    val isMedia: Boolean = false,
    val ownPackage: Boolean = false,
    /** Only used to recognise an arrival time. Never stored or logged. */
    val title: String? = null,
    val text: String? = null,
)

data class NotifSettings(
    val showMessages: Boolean = true,
    /** Notifications that are not messages: email, social, reminders, and apps with no category. */
    val showOthers: Boolean = true,
    /** Timers, downloads, navigation, orders: things that go on for a while. */
    val showLive: Boolean = true,
    val hideBanks: Boolean = true,
    /** Apps whose notifications the island never reads, and never shows over. */
    val hiddenPackages: Set<String> = emptySet(),
    /** Apps the user chose to ignore for notifications only. */
    val ignoredPackages: Set<String> = emptySet(),
)

enum class NotifKind { CALL, MESSAGE, OTHER, TIMER, TRANSFER, NAV, LIVE }

enum class SkipReason {
    OWN, SUMMARY, SERVICE, ONGOING, MEDIA, PROGRESS, CATEGORY, SYSTEM, HIDDEN_APP, IGNORED_APP, EMPTY, MESSAGES_OFF, OTHERS_OFF, LIVE_OFF, DUPLICATE,
}

sealed interface NotifDecision {
    data class Show(val kind: NotifKind) : NotifDecision
    data class Skip(val reason: SkipReason) : NotifDecision
}

object NotificationRules {
    private val SYSTEM_PACKAGES = setOf("android", "com.android.systemui")

    /** Categories that belong to other kinds of activity (progress, navigation, timers) or to the system. */
    private val OTHER_ACTIVITY_CATEGORIES = setOf("service", "sys", "err", "alarm", "status", "workout", "location_sharing")

    fun decide(n: NotifInfo, s: NotifSettings): NotifDecision {
        if (n.ownPackage) return skip(SkipReason.OWN)
        // A call always gets through, ongoing or not, whatever else is true.
        if (n.category == "call") return NotifDecision.Show(NotifKind.CALL)
        if (n.groupSummary) return skip(SkipReason.SUMMARY)
        if (n.isMedia || n.category == "transport") return skip(SkipReason.MEDIA)
        if (n.packageName in SYSTEM_PACKAGES) return skip(SkipReason.SYSTEM)
        // Banking apps carry codes and balances: the island never reads them, whatever kind of notification.
        if (n.packageName in s.hiddenPackages || (s.hideBanks && HiddenApps.isBank(n.packageName))) return skip(SkipReason.HIDDEN_APP)
        if (n.packageName in s.ignoredPackages) return skip(SkipReason.IGNORED_APP)

        // Things that go on for a while are often "ongoing" or run as a background service, so they are
        // recognised first, by a clock, a progress bar, the navigation category or an arrival time.
        live(n)?.let { return if (s.showLive) NotifDecision.Show(it) else skip(SkipReason.LIVE_OFF) }

        if (n.foregroundService) return skip(SkipReason.SERVICE)
        if (n.progressIndeterminate || n.category == "progress") return skip(SkipReason.PROGRESS)
        if (n.category in OTHER_ACTIVITY_CATEGORIES) return skip(SkipReason.CATEGORY)
        if (n.ongoing) return skip(SkipReason.ONGOING)
        if (!n.hasTitleOrText) return skip(SkipReason.EMPTY)

        val isMessage = n.category == "msg" || n.category == "missed_call" || n.template?.endsWith("MessagingStyle") == true
        return if (isMessage) {
            if (s.showMessages) NotifDecision.Show(NotifKind.MESSAGE) else skip(SkipReason.MESSAGES_OFF)
        } else {
            if (s.showOthers) NotifDecision.Show(NotifKind.OTHER) else skip(SkipReason.OTHERS_OFF)
        }
    }

    private fun live(n: NotifInfo): NotifKind? = when {
        n.chronometer || n.category == "stopwatch" -> NotifKind.TIMER
        n.progressMax > 0 && !n.progressIndeterminate -> NotifKind.TRANSFER
        n.category == "navigation" -> NotifKind.NAV
        // A window such as "20:54-21:09" is what order trackers show; it is rare enough elsewhere to need no "ongoing" flag.
        (n.ongoing || n.foregroundService || LiveText.hasWindow(n.title, n.text)) && LiveText.looksLikeArrival(n.title, n.text) -> NotifKind.LIVE
        else -> null
    }

    private fun skip(r: SkipReason) = NotifDecision.Skip(r)
}

/**
 * Drops an update that says the same thing as the last one for the same notification.
 * Apps repost a notification to change a progress bar or a badge; each repost would otherwise reopen the island.
 */
class RateGate(private val sameWithinMs: Long = 60_000) {
    private val last = HashMap<String, Pair<Int, Long>>()

    fun allow(key: String, signature: Int, now: Long): Boolean {
        val prev = last[key]
        if (prev != null && prev.first == signature && now - prev.second < sameWithinMs) return false
        last[key] = signature to now
        if (last.size > 200) last.entries.removeAll { now - it.value.second > sameWithinMs }
        return true
    }
}
