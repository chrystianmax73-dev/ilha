package dev.ilha.app

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat
import dev.ilha.core.CallActions
import dev.ilha.core.CallKind
import dev.ilha.core.CallRole

/**
 * Reads the dialer's call notification and hands it to the island.
 *
 * This is the whole reason Answer works without being the default dialer and without an
 * accessibility service: the notification already carries the intents the dialer uses itself.
 * The island also lives here, so no separate foreground service or permanent notification is needed.
 */
class CallListenerService : NotificationListenerService() {
    private var controller: IslandController? = null

    override fun onListenerConnected() {
        controller = IslandController(this).also { IslandController.instance = it }
        // A call may already be ringing when the listener starts.
        runCatching { activeNotifications?.forEach(::handle) }
    }

    override fun onListenerDisconnected() {
        controller?.shutdown()
        controller = null
        IslandController.instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        controller?.onCallEnded(sbn.key)
    }

    private fun handle(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.category != Notification.CATEGORY_CALL) return
        controller?.onCall(toActiveCall(sbn))
    }

    private fun toActiveCall(sbn: StatusBarNotification): ActiveCall {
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

        return ActiveCall(
            key = sbn.key,
            caller = caller,
            kind = CallActions.kind(callType, hasAnswerAction = answer != null),
            answer = answer,
            decline = decline,
        )
    }

    private companion object {
        // String values of the system call template extras, written out so they work on Android 10.
        const val EXTRA_CALL_TYPE = "android.callType"
        const val EXTRA_ANSWER_INTENT = "android.answerIntent"
        const val EXTRA_DECLINE_INTENT = "android.declineIntent"
        const val EXTRA_HANGUP_INTENT = "android.hangUpIntent"
    }
}
