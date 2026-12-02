package dev.ilha.app

import android.app.PendingIntent
import dev.ilha.core.CallKind

/** A call the island is showing. Intents come from the dialer's own notification. */
data class ActiveCall(
    /** Notification key, to know when this call's notification goes away. */
    val key: String,
    val caller: String,
    val kind: CallKind,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
)
