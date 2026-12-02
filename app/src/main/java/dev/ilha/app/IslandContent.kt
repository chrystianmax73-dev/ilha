package dev.ilha.app

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.drawable.Drawable
import dev.ilha.core.ActivityKind
import dev.ilha.core.CallKind

/** What the island draws for one activity. */
data class IslandContent(
    val id: String,
    val kind: ActivityKind,
    val title: String = "",
    val subtitle: String? = null,
    val icon: Drawable? = null,
    /** Short text shown right of the camera in the compact pill, like a percentage. */
    val trailing: String? = null,
    val call: CallInfo? = null,
    val media: MediaInfo? = null,
    /** Opens the source app when the pill is tapped. */
    val open: PendingIntent? = null,
    /** Battery percent, for the charging view. */
    val level: Int? = null,
    val audio: AudioInfo? = null,
    /** The app's own launcher icon, for messages and other notifications. */
    val appIcon: Drawable? = null,
    val appName: String? = null,
    /** How many messages the sender has sent in a row. Over one, the pill shows a counter. */
    val count: Int = 1,
    /** How to answer this message from the pill, when the app that sent it allows replying. */
    val reply: ReplyInfo? = null,
    /** Set once a reply was sent: the pill shows it for a moment and then goes. */
    val sent: String? = null,
    /** The pill folds back to compact after this long, then leaves when its own time is up. */
    val collapseAfterMs: Long? = null,
)

/**
 * The "Reply" button of a notification: the app's own intent plus the field it expects the text in.
 * [replies] are the ready-made answers; [typed] says if the user may type one.
 */
class ReplyInfo(val action: PendingIntent, val inputs: Array<RemoteInput>, val replies: List<String>, val typed: Boolean)

enum class AudioType { BUDS, BUDS_OFF, CAR, CAR_OFF }

/** [left], [right] and [caseLevel] are percentages from the AirPods' own signal, when it was heard. */
data class AudioInfo(
    val type: AudioType,
    val level: Int? = null,
    val left: Int? = null,
    val right: Int? = null,
    val caseLevel: Int? = null,
)

/** Intents come from the dialer's own notification. */
data class CallInfo(
    val kind: CallKind,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
)

data class MediaInfo(
    val playing: Boolean,
    val previous: (() -> Unit)?,
    val playPause: (() -> Unit)?,
    val next: (() -> Unit)?,
)
