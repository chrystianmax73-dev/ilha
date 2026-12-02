package dev.ilha.app

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat
import dev.ilha.core.ActivityKind
import dev.ilha.core.CallActions
import dev.ilha.core.CallRole
import dev.ilha.core.HiddenApps

/**
 * The one background service. It reads notifications (calls and messages), follows the music
 * session and the charger, and hands each to the island.
 *
 * This is why Answer works without being the default dialer and without an accessibility service:
 * the call notification already carries the intents the dialer uses itself. The island also lives
 * here, so no separate foreground service or permanent notification is needed.
 */
class CallListenerService : NotificationListenerService() {
    private var controller: IslandController? = null
    private var media: MediaMonitor? = null
    private var battery: BatteryMonitor? = null
    private lateinit var prefs: Prefs

    override fun onListenerConnected() {
        prefs = Prefs(this)
        val c = IslandController(this).also { controller = it; IslandController.instance = it }

        media = MediaMonitor(this, ComponentName(this, CallListenerService::class.java)) { content ->
            if (content != null && prefs.showMusic) c.post(content, defaultExpanded = false)
            else c.remove(MediaMonitor.MUSIC_ID)
        }.also { it.start() }

        battery = BatteryMonitor(this) { percent ->
            if (prefs.showCharging) {
                c.post(
                    IslandContent("charging", ActivityKind.CHARGING, "Carregando", "$percent%", trailing = "$percent%"),
                    defaultExpanded = true, ttlMs = CHARGING_MS,
                )
            }
        }.also { it.start() }

        // A call may already be ringing when the listener starts.
        runCatching { activeNotifications?.forEach(::handle) }
    }

    override fun onListenerDisconnected() {
        media?.stop(); media = null
        battery?.stop(); battery = null
        controller?.shutdown(); controller = null
        IslandController.instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        controller?.remove(sbn.key)
    }

    private fun handle(sbn: StatusBarNotification) {
        val n = sbn.notification
        when {
            n.category == Notification.CATEGORY_CALL -> controller?.let { callContent(sbn)?.let { c -> it.post(c, defaultExpanded = c.call?.kind == dev.ilha.core.CallKind.INCOMING) } }
            n.category == Notification.CATEGORY_MESSAGE -> messageContent(sbn)?.let {
                controller?.post(it, defaultExpanded = true, ttlMs = prefs.screenTime * 1000L)
                // Optional: take the original banner away so the message is not shown twice.
                if (prefs.hideOriginalMessage) cancelNotification(sbn.key)
            }
        }
    }

    private fun callContent(sbn: StatusBarNotification): IslandContent? {
        val n = sbn.notification
        val extras = n.extras

        var answer = BundleCompat.getParcelable(extras, EXTRA_ANSWER_INTENT, PendingIntent::class.java)
        var decline = BundleCompat.getParcelable(extras, EXTRA_DECLINE_INTENT, PendingIntent::class.java)
            ?: BundleCompat.getParcelable(extras, EXTRA_HANGUP_INTENT, PendingIntent::class.java)

        // Dialers without the call template only give titled buttons.
        n.actions?.forEach { action ->
            when (CallActions.classify(action.title)) {
                CallRole.ANSWER -> if (answer == null) answer = action.actionIntent
                CallRole.DECLINE -> if (decline == null) decline = action.actionIntent
                CallRole.OTHER -> Unit
            }
        }

        val callType = if (extras.containsKey(EXTRA_CALL_TYPE)) extras.getInt(EXTRA_CALL_TYPE) else null
        val caller = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: getString(R.string.app_name)
        val kind = CallActions.kind(callType, hasAnswerAction = answer != null)

        return IslandContent(
            id = sbn.key,
            kind = ActivityKind.CALL,
            title = caller,
            subtitle = getString(if (kind == dev.ilha.core.CallKind.INCOMING) R.string.call_incoming else R.string.call_ongoing),
            call = CallInfo(kind, answer, decline),
        )
    }

    private fun messageContent(sbn: StatusBarNotification): IslandContent? {
        val n = sbn.notification
        if (!prefs.showMessages) return null
        if (sbn.packageName == packageName) return null
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        // Never read notifications from banking or hidden apps: they can carry codes and balances.
        val extra = HiddenApps.parseUserList(prefs.extraHiddenRaw)
        if (sbn.packageName in extra || (prefs.hideOverBanks && HiddenApps.isBank(sbn.packageName))) return null

        val extras = n.extras
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        if (sender.isBlank() && text.isNullOrBlank()) return null

        val icon = runCatching { n.smallIcon?.loadDrawable(this) }.getOrNull()
        return IslandContent(
            id = sbn.key,
            kind = ActivityKind.MESSAGE,
            title = sender.ifBlank { text.orEmpty() },
            // Privacy: the text is shown only when the user turned that on.
            subtitle = if (prefs.showMessageText) (if (sender.isBlank()) null else text) else getString(R.string.new_message),
            icon = icon,
            open = n.contentIntent,
        )
    }

    private companion object {
        const val CHARGING_MS = 4_000L

        // String values of the system call template extras, written out so they work on Android 10.
        const val EXTRA_CALL_TYPE = "android.callType"
        const val EXTRA_ANSWER_INTENT = "android.answerIntent"
        const val EXTRA_DECLINE_INTENT = "android.declineIntent"
        const val EXTRA_HANGUP_INTENT = "android.hangUpIntent"
    }
}
