package dev.ilha.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/** Finds the app on screen using Usage Access, which banks do not flag the way they flag accessibility. */
class ForegroundApp(private val context: Context) {
    private val usm = context.getSystemService(UsageStatsManager::class.java)
    private var last: String? = null
    private var since: Long = 0L

    /** Latest foreground package, or null when usage access is off or nothing is known yet. */
    fun current(): String? {
        if (!hasUsageAccess(context)) return null
        val now = System.currentTimeMillis()
        // First look goes back a day: a bank opened long ago raised no new event since.
        // After that only new events are read, so each poll stays cheap.
        val from = if (since == 0L) now - FIRST_LOOKBACK_MS else since
        since = now
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }

    companion object {
        private const val FIRST_LOOKBACK_MS = 24L * 60 * 60 * 1000

        fun hasUsageAccess(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val mode = ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
            )
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
