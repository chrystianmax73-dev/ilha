package dev.ilha.app

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.BundleCompat
import dev.ilha.core.ActivityKind
import dev.ilha.core.CaseEvent
import dev.ilha.core.LiveText
import androidx.core.app.NotificationCompat
import dev.ilha.core.CallActions
import dev.ilha.core.CallRole
import dev.ilha.core.NotifDecision
import dev.ilha.core.NotifInfo
import dev.ilha.core.NotifKind
import dev.ilha.core.NotificationRules
import dev.ilha.core.RateGate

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
    private var audio: AudioMonitor? = null
    private var lastBuds: IslandContent? = null
    private var proximity: ProximityMonitor? = null
    private val gate = RateGate()
    private val counts = HashMap<String, Pair<Int, Long>>()
    private val idByKey = HashMap<String, String>()
    /** Notifications this service removed itself, so their removal is not taken as the user dismissing them. */
    private val cancelledByUs = HashSet<String>()
    private lateinit var prefs: Prefs

    override fun onListenerConnected() {
        prefs = Prefs(this)
        val c = IslandController(this).also { controller = it; IslandController.instance = it }

        media = MediaMonitor(this, ComponentName(this, CallListenerService::class.java)) { content ->
            if (content != null && prefs.showMusic) c.postMusic(content) else c.removeMusic()
        }.also { it.start() }

        battery = BatteryMonitor(this) { percent ->
            if (prefs.showCharging) {
                c.post(
                    IslandContent(
                        "charging", ActivityKind.CHARGING, getString(R.string.charging), "$percent%",
                        trailing = "$percent%", level = percent, collapseAfterMs = 3_000L,
                    ),
                    defaultExpanded = true, ttlMs = 4_600L,
                )
            }
        }.also { it.start() }

        audio = AudioMonitor(this, Handler(Looper.getMainLooper()), { e -> if (prefs.showAudio) onAudio(c, e) }) { _, level ->
            // The battery often arrives a moment after the connection. Update the pill if it is still up.
            val buds = lastBuds
            if (prefs.showAudio && buds != null && c.contains(AUDIO_ID)) {
                val updated = buds.copy(audio = AudioInfo(AudioType.BUDS, level))
                lastBuds = updated
                c.post(updated, defaultExpanded = true)
            }
        }.also { it.start() }

        proximity = ProximityMonitor(this) { e -> if (prefs.showAudio && prefs.detectCase) onCase(c, e) }
            .also { if (prefs.detectCase) it.start() }
        instance = this

        // A call may already be ringing when the listener starts.
        // Only calls: messages already sitting in the shade are old news and would flood the island.
        runCatching { activeNotifications?.forEach { handle(it, initial = true) } }
    }

    override fun onListenerDisconnected() {
        media?.stop(); media = null
        battery?.stop(); battery = null
        audio?.stop(); audio = null
        proximity?.stop(); proximity = null
        instance = null
        controller?.shutdown(); controller = null
        history.clear()
        IslandController.instance = null
        // Android (and phone makers' battery savers) can drop a notification reader. Without this it stays
        // dropped, and no notification reaches the island until the app is opened again.
        if (Prefs(this).enabled) runCatching { requestRebind(ComponentName(this, CallListenerService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (cancelledByUs.remove(sbn.key)) return
        idByKey.remove(sbn.key)?.let { controller?.remove(it) }
        controller?.remove(sbn.key)
    }

    private fun handle(sbn: StatusBarNotification, initial: Boolean = false) {
        val n = sbn.notification
        val extras = n.extras
        val info = NotifInfo(
            packageName = sbn.packageName,
            category = n.category,
            template = extras.getString(Notification.EXTRA_TEMPLATE),
            ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            foregroundService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            hasTitleOrText = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
                .any { !extras.getCharSequence(it).isNullOrBlank() },
            progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
            progressIndeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false),
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString(),
            isMedia = extras.containsKey(Notification.EXTRA_MEDIA_SESSION),
            ownPackage = sbn.packageName == packageName,
        )
        val decision = NotificationRules.decide(info, prefs.notifSettings())
        if (!initial) NotificationLog.add(sbn.packageName, n.category, info.template, decision)
        if (decision !is NotifDecision.Show) return
        when (decision.kind) {
            NotifKind.CALL -> controller?.let { c ->
                callContent(sbn)?.let { content -> c.post(content, defaultExpanded = content.call?.kind == dev.ilha.core.CallKind.INCOMING) }
            }
            NotifKind.MESSAGE, NotifKind.OTHER -> if (!initial) postNotification(sbn)
            // Something already running when the listener starts (a timer, say) is worth showing at once.
            NotifKind.TIMER, NotifKind.TRANSFER, NotifKind.NAV, NotifKind.LIVE -> postLive(sbn, decision.kind)
        }
    }

    private fun onAudio(c: IslandController, e: AudioMonitor.Event) {
        // Only short plain titles. The device's own name can be a model code, and a second line adds nothing.
        val content = when {
            e.kind == AudioMonitor.Kind.BUDS && e.connected -> {
                // If the case was heard a moment ago, the batteries of both earbuds and the case are known too.
                val beacon = proximity?.recentBeacon()
                IslandContent(
                    AUDIO_ID, ActivityKind.AUDIO, getString(R.string.buds_on), null,
                    audio = AudioInfo(AudioType.BUDS, e.level ?: listOfNotNull(beacon?.left, beacon?.right).minOrNull(),
                        beacon?.left, beacon?.right, beacon?.case),
                    collapseAfterMs = if (beacon != null) 5_000L else 3_500L,
                ).also { lastBuds = it }
            }
            e.kind == AudioMonitor.Kind.BUDS -> IslandContent(
                AUDIO_ID, ActivityKind.AUDIO, getString(R.string.buds_off), null, audio = AudioInfo(AudioType.BUDS_OFF),
            ).also { lastBuds = null }
            e.connected -> IslandContent(
                AUDIO_ID, ActivityKind.AUDIO, getString(R.string.car_on), null,
                audio = AudioInfo(AudioType.CAR), collapseAfterMs = 2_600L,
            )
            else -> IslandContent(AUDIO_ID, ActivityKind.AUDIO, getString(R.string.car_off), null, audio = AudioInfo(AudioType.CAR_OFF))
        }
        val ttl = when {
            e.kind == AudioMonitor.Kind.BUDS && e.connected -> 5_400L
            e.connected -> 4_400L
            else -> 2_800L
        }
        // A new event replaces the last one: connecting right after disconnecting must show the new one.
        c.remove(AUDIO_ID)
        c.post(content, defaultExpanded = true, ttlMs = ttl)
    }

    private class FoundReply(val intent: PendingIntent, val inputs: Array<android.app.RemoteInput>, val source: String)

    private fun Notification.Action.hasTypingField() =
        actionIntent != null && remoteInputs?.any { it.allowFreeFormInput } == true

    private fun foundIn(a: Notification.Action, source: String) =
        FoundReply(a.actionIntent, a.remoteInputs.filter { it.allowFreeFormInput }.toTypedArray(), source)

    /**
     * The app's own "Reply" button, if it has one. Messaging apps are not all alike, so it is looked for in four
     * places, from the most to the least certain: the action the app marks as "reply", any button with a typing
     * field, the watch version, and the car version that apps fill in for Android Auto.
     */
    private fun findReply(n: Notification): FoundReply? {
        val actions = n.actions?.toList().orEmpty()
        actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && it.hasTypingField() }
            ?.let { return foundIn(it, "ação de resposta") }
        actions.firstOrNull { it.hasTypingField() }?.let { return foundIn(it, "botão") }
        Notification.WearableExtender(n).actions.firstOrNull { it.hasTypingField() }?.let { return foundIn(it, "relógio") }
        runCatching { NotificationCompat.CarExtender(n).unreadConversation }.getOrNull()?.let { conversation ->
            val input = conversation.remoteInput
            val intent = conversation.replyPendingIntent
            if (input != null && intent != null) {
                return FoundReply(intent, arrayOf(android.app.RemoteInput.Builder(input.resultKey).build()), "carro")
            }
        }
        return null
    }

    /**
     * Something that goes on for a while: a timer, a download, directions, an order on its way.
     * The notification's own facts (clock, progress bar, buttons) drive the pill, so no app needs a special case.
     */
    private fun postLive(sbn: StatusBarNotification, kind: NotifKind) {
        val c = controller ?: return
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()
        val appName = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrNull()
        val appIcon = runCatching { packageManager.getApplicationIcon(sbn.packageName) }.getOrNull()
        val now = System.currentTimeMillis()

        var compact: String? = null
        var subtitle: String? = text
        var progress: Float? = null
        var clock: ClockSpec? = null
        var upload = false
        var stage: Int? = null
        var eta: LiveText.Arrival? = null
        var shownTitle = title
        when (kind) {
            NotifKind.TIMER -> {
                // "when" is where the clock counts from; the countdown flag says which way it runs.
                val countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
                clock = ClockSpec(n.`when`, countDown)
                compact = LiveText.clockText(n.`when`, countDown, now)
                subtitle = compact
            }
            NotifKind.TRANSFER -> {
                val pct = LiveText.percent(extras.getInt(Notification.EXTRA_PROGRESS, 0), extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0))
                progress = pct / 100f
                compact = "$pct%"
                upload = LiveText.isUpload(title, text)
                subtitle = listOfNotNull("$pct%", text).joinToString(" · ")
            }
            NotifKind.NAV -> compact = LiveText.distance(title, text) ?: LiveText.minutes(title, text)
            else -> {
                // An order: where it is and when it arrives, as far as the words of the notification say.
                eta = LiveText.arrival(title, text)
                compact = eta?.value
                stage = LiveText.deliveryStage(title, text)
                // Some apps put only the arrival window in the title. The words are then in the text.
                if (LiveText.isWindowOnly(title) && !text.isNullOrBlank()) { shownTitle = text; subtitle = appName }
                // Counts and yes or no only, never the words.
                @Suppress("DEPRECATION")
                val custom = n.contentView != null || n.bigContentView != null
                NotificationLog.addNote("pedido: etapa=${stage ?: "?"}, previsão=${if (eta != null) "sim" else "não"}, layout próprio=${if (custom) "sim" else "não"}")
            }
        }

        // The app's own Pause and Stop buttons. Reply fields are left to the messages.
        val buttons = (n.actions ?: emptyArray())
            .filter { it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }
            .take(2)
            .map { LiveButton(LiveText.buttonKind(it.title), it.actionIntent, it.title?.toString().orEmpty()) }

        val id = "live:${sbn.key}"
        idByKey[sbn.key] = id
        val activity = when (kind) {
            NotifKind.TIMER -> ActivityKind.TIMER
            NotifKind.TRANSFER -> ActivityKind.TRANSFER
            NotifKind.NAV -> ActivityKind.NAV
            else -> ActivityKind.LIVE
        }
        c.post(
            IslandContent(
                id = id, kind = activity, title = shownTitle.ifBlank { appName.orEmpty() }, subtitle = subtitle,
                appIcon = appIcon, appName = appName, open = n.contentIntent,
                compact = compact, progress = progress, clock = clock, buttons = buttons, upload = upload,
                stage = stage, etaLabel = eta?.label, etaValue = eta?.value,
                accent = if (stage != null) appIcon?.let { runCatching { CoverColor.of(it.toBitmap(48, 48)) }.getOrNull() } else null,
            ),
            defaultExpanded = false,
        )
    }

    /** The AirPods case was opened (or its battery changed): show the case, the earbuds and their batteries. */
    private fun onCase(c: IslandController, e: CaseEvent) {
        val b = when (e) { is CaseEvent.Opened -> e.beacon; is CaseEvent.Updated -> e.beacon }
        val content = IslandContent(
            AUDIO_ID, ActivityKind.AUDIO, getString(R.string.case_open), null,
            audio = AudioInfo(AudioType.BUDS, listOfNotNull(b.left, b.right).minOrNull(), b.left, b.right, b.case),
            collapseAfterMs = 5_000L,
        )
        lastBuds = content
        when (e) {
            is CaseEvent.Opened -> { c.remove(AUDIO_ID); c.post(content, defaultExpanded = true, ttlMs = 7_000L) }
            // A battery that changed while the pill is up only updates the numbers.
            is CaseEvent.Updated -> if (c.contains(AUDIO_ID)) c.post(content, defaultExpanded = true)
        }
    }

    /** Called from the settings screen after a permission or switch changed. */
    fun updateCaseListening() {
        val p = proximity ?: return
        if (prefs.detectCase) { p.start(); p.restart() } else p.stop()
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

    /** Messages and other notifications share one look: the app's icon, who it is from, and a counter. */
    private val history = HashMap<String, ArrayDeque<String>>()

    private fun postNotification(sbn: StatusBarNotification) {
        val c = controller ?: return
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()

        // An app reposting the same words (to move a badge, say) must not reopen the island.
        val now = System.currentTimeMillis()
        if (!gate.allow(sbn.key, (title + "\u0000" + text).hashCode(), now)) {
            NotificationLog.addDuplicate(sbn.packageName)
            return
        }

        val appName = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrNull()
        val appIcon = runCatching { packageManager.getApplicationIcon(sbn.packageName) }.getOrNull()

        // A conversation is one pill with a counter, not a new pill each time. It is told apart by the app's own
        // shortcut for it when there is one, else by its name without the count some apps add ("Família (3 mensagens)").
        // A group is a conversation like any other.
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val name = LiveText.conversationName(style?.conversationTitle?.toString()?.takeIf { it.isNotBlank() } ?: title)
        val id = "msg:${sbn.packageName}:${n.shortcutId?.takeIf { it.isNotBlank() } ?: name}"
        val previous = counts[id]
        val running = if (previous != null && now - previous.second < COUNT_WINDOW_MS && c.contains(id)) previous.first + 1 else 1
        // The notification may carry the unread messages itself, which is a better count than our own.
        val count = maxOf(running, style?.messages?.size ?: 0)
        counts[id] = count to now
        idByKey[sbn.key] = id

        // The last few messages, kept in memory only and only when the user chose to show message text.
        if (!c.contains(id)) history.remove(id)
        val lines: List<String> = if (!prefs.showMessageText) emptyList() else {
            val isGroup = style?.isGroupConversation == true
            val fromStyle = style?.messages?.takeLast(HISTORY_MAX)?.mapNotNull { m ->
                val t = m.text?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val who = m.person?.name?.toString()
                if (isGroup && !who.isNullOrBlank()) "$who: $t" else t
            }.orEmpty()
            if (fromStyle.isNotEmpty()) fromStyle else {
                val kept = history.getOrPut(id) { ArrayDeque() }
                if (!text.isNullOrBlank()) kept.addLast(text)
                while (kept.size > HISTORY_MAX) kept.removeFirst()
                kept.toList()
            }
        }
        if (lines.isEmpty()) history.remove(id)
        if (history.size > 40) history.clear()

        // Privacy: the words are shown only when the user turned that on.
        val body = when {
            lines.size > 1 -> if (count > lines.size) getString(R.string.last_n_of, lines.size, count) else getString(R.string.n_messages, lines.size)
            prefs.showMessageText && !text.isNullOrBlank() -> text
            count > 1 -> getString(R.string.n_new_messages, count)
            else -> getString(R.string.new_message)
        }
        val found = if (!prefs.hideOriginalMessage && prefs.replyFromIsland) findReply(n) else null
        val reply = found?.let { ReplyInfo(it.intent, it.inputs, prefs.replies(), typed = true) }
        // For the diagnostic: why a message could not be answered from the pill. Counts only, never words.
        NotificationLog.addNote(
            "resposta: " + when {
                !prefs.replyFromIsland -> "desligada nas configurações"
                prefs.hideOriginalMessage -> "desligada (ocultar notificação original)"
                found != null -> "disponível (${found.source})"
                else -> "o app não oferece (botões=${n.actions?.size ?: 0})"
            },
        )
        val content = IslandContent(
            id = id,
            kind = ActivityKind.MESSAGE,
            title = name.ifBlank { appName ?: text.orEmpty() },
            subtitle = if (appName != null) "$body · $appName" else body,
            icon = runCatching { n.smallIcon?.loadDrawable(this) }.getOrNull(),
            appIcon = appIcon,
            appName = appName,
            count = count,
            open = n.contentIntent,
            reply = reply,
            history = if (lines.size > 1) lines else emptyList(),
        )
        // Compact first, like the prototype. A quick touch opens the app; press and hold opens the pill to reply.
        c.post(content, defaultExpanded = false, ttlMs = prefs.screenTime * 1000L, refresh = true)
        // Optional: take the original banner away so it is not shown twice. Its removal must not end the island.
        if (prefs.hideOriginalMessage) { cancelledByUs.add(sbn.key); cancelNotification(sbn.key) }
    }

    companion object {
        /** The running service, so the settings screen can tell it that a permission was granted. */
        @Volatile
        var instance: CallListenerService? = null

        private const val AUDIO_ID = "audio"
        private const val COUNT_WINDOW_MS = 90_000L
        private const val HISTORY_MAX = 5

        // String values of the system call template extras, written out so they work on Android 10.
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_ANSWER_INTENT = "android.answerIntent"
        private const val EXTRA_DECLINE_INTENT = "android.declineIntent"
        private const val EXTRA_HANGUP_INTENT = "android.hangUpIntent"
    }
}
