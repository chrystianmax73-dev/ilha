package dev.ilha.app

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.drawable.Drawable
import dev.ilha.core.ActivityKind
import dev.ilha.core.ButtonKind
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
    /** Short text right of the camera in the compact pill: a clock, a percentage, a distance, minutes. */
    val compact: String? = null,
    /** 0 to 1, for a download or an order on its way. Null draws no bar. */
    val progress: Float? = null,
    /** A running clock, so the pill can count by itself without being sent a new notification each second. */
    val clock: ClockSpec? = null,
    /** The pause and stop buttons of the app's own notification. */
    val buttons: List<LiveButton> = emptyList(),
    val upload: Boolean = false,
    /** A vivid colour taken from the cover, for the progress bar and the glow. Null when there is no cover. */
    val accent: Int? = null,
    /** Tells two covers apart without comparing pictures, so a song change is told from a play or pause. */
    val artKey: Int? = null,
    /** The pill folds back to compact after this long, then leaves when its own time is up. */
    val collapseAfterMs: Long? = null,
    /** Where an order is, 0 to 3 (confirmed, being prepared, on its way, delivered). Null when the words do not say. */
    val stage: Int? = null,
    /** When it arrives: a label such as "Chega até" and the time or minutes. Both null when unknown. */
    val etaLabel: String? = null,
    val etaValue: String? = null,
    /** The latest messages of a conversation, oldest first. Empty unless the user chose to show message text. */
    val history: List<String> = emptyList(),
)

/**
 * The "Reply" button of a notification: the app's own intent plus the field it expects the text in.
 * [replies] are the ready-made answers; [typed] says if the user may type one.
 */
class ReplyInfo(val action: PendingIntent, val inputs: Array<RemoteInput>, val replies: List<String>, val typed: Boolean)

/** A clock that counts up from [baseMs] (a stopwatch) or down to it (a timer). Wall-clock milliseconds. */
class ClockSpec(val baseMs: Long, val countDown: Boolean)

/** One of the app's own notification buttons, such as Pause or Stop, with the intent that does it. */
class LiveButton(val kind: ButtonKind, val intent: PendingIntent?, val label: String)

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

/**
 * The player's controls and where it is. [positionMs] was true at [reportedAtMs] (the phone's elapsed-time clock);
 * [speed] says how fast it has moved on since, so the bar can run without being told every second.
 */
data class MediaInfo(
    val playing: Boolean,
    val previous: (() -> Unit)?,
    val playPause: (() -> Unit)?,
    val next: (() -> Unit)?,
    val seekTo: ((Long) -> Unit)? = null,
    val positionMs: Long = 0,
    val reportedAtMs: Long = 0,
    val speed: Float = 0f,
    val durationMs: Long = 0,
)
