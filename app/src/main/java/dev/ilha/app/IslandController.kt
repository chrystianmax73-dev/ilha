package dev.ilha.app

import android.Manifest
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import dev.ilha.core.ActivityKind
import dev.ilha.core.CallKind
import dev.ilha.core.CutoutDp
import dev.ilha.core.Geometry
import dev.ilha.core.ButtonKind
import dev.ilha.core.IslandItem
import dev.ilha.core.LiveText
import dev.ilha.core.MusicPhase
import dev.ilha.core.MusicTimeline
import dev.ilha.core.Orientation
import dev.ilha.core.Presenter
import dev.ilha.core.ScreenContext
import dev.ilha.core.VisibilityPolicy

/**
 * Owns the island window. The window exists only while something is on show and the policy allows it.
 * Otherwise it is removed from the WindowManager, so nothing is left on screen for another app to see.
 */
class IslandController(private val context: Context) : IslandView.Listener {
    private class Entry(var item: IslandItem, var content: IslandContent, val defaultExpanded: Boolean) {
        /** Set when the island should open or close on its own, for instance when a call starts ringing. */
        var expandNow: Boolean? = null
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    private val dm = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = Prefs(context)
    private val foreground = ForegroundApp(context)
    private val handler = Handler(Looper.getMainLooper())

    private val entries = LinkedHashMap<String, Entry>()
    private var view: IslandView? = null
    private var shownId: String? = null
    private var leaving = false
    private var lastPlacement: dev.ilha.core.Placement? = null
    private var expandedNow = false

    /** What the user swiped to, and which way, so the pill slides instead of starting over. */
    private var manualId: String? = null
    private var manualAt = 0L
    private var pendingSwap = 0
    private var pendingKeep = false

    /** The activity the user is typing a reply to. It stays put, and does not expire, while they type. */
    private var typingId: String? = null
    private val typingTimeout = Runnable { view?.endTyping() }

    // ---- a paused song: it stays a moment, folds small, becomes a round button beside the pill, then goes
    private var musicId: String? = null
    private var musicPausedAt: Long? = null
    private var musicFolded = false
    private var musicGone = false
    private var bubble: BubbleView? = null
    private var bubbleContent: IslandContent? = null

    private val poll = object : Runnable {
        override fun run() {
            evaluate()
            // Polling runs only while something is on the list, so an idle phone does no work at all.
            // A running clock moves every second; everything else can wait.
            if (entries.isNotEmpty() || bubbleContent != null) {
                val fast = entries.values.any { it.content.clock != null } || musicPausedAt != null
                handler.postDelayed(this, if (fast) 1_000L else POLL_MS)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = evaluate()
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    init {
        dm.registerDisplayListener(displayListener, handler)
    }

    /** Adds or updates an activity. [ttlMs] makes it vanish by itself; null keeps it until [remove]. */
    fun post(content: IslandContent, defaultExpanded: Boolean, ttlMs: Long? = null, refresh: Boolean = false) {
        val now = System.currentTimeMillis()
        val old = entries[content.id]
        // An update keeps its place in the queue and its clock; only new activities start fresh.
        val fresh = old == null || refresh
        // A message leaves the pill after its time on screen, but stays in the queue for a while: swiping brings it back.
        val shelf = if (content.kind == ActivityKind.MESSAGE && ttlMs != null) maxOf(ttlMs, MESSAGE_SHELF_MS) else ttlMs
        val item = IslandItem(
            content.id, content.kind, old?.item?.postedAt ?: now,
            if (fresh) shelf?.let { now + it } else old.item.expiresAt,
            if (fresh) (if (shelf != ttlMs) ttlMs?.let { now + it } else null) else old.item.showUntil,
        )
        entries[content.id] = Entry(item, content, defaultExpanded)
        content.collapseAfterMs?.let { ms ->
            handler.postDelayed({ if (shownId == content.id) view?.requestExpanded(false) }, ms)
        }
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    fun contains(id: String) = entries.containsKey(id)

    fun remove(id: String) {
        if (manualId == id) manualId = null
        if (entries.remove(id) != null) evaluate()
    }

    /**
     * The song that is playing, or paused. Playing keeps it on the pill. Pausing keeps it there for a moment, and
     * [advanceMusic] then folds it, turns it into a round button, and finally lets it go.
     */
    fun postMusic(content: IslandContent) {
        musicId = content.id
        val playing = content.media?.playing == true
        if (playing) {
            musicPausedAt = null; musicFolded = false; musicGone = false
            clearBubble(animated = true)
            post(content, defaultExpanded = false)
            return
        }
        // A paused player that was already given up on stays given up on, until it plays again.
        if (musicGone) return
        if (musicPausedAt == null) { musicPausedAt = System.currentTimeMillis(); musicFolded = false }
        if (bubbleContent != null) {
            bubbleContent = content
            bubble?.bind(content)
            return
        }
        post(content, defaultExpanded = false)
    }

    /** The player is gone: no song, no button. */
    fun removeMusic() {
        val id = musicId
        musicPausedAt = null; musicFolded = false; musicGone = false
        clearBubble(animated = true)
        if (id != null) remove(id)
    }

    private fun advanceMusic(now: Long) {
        val pausedAt = musicPausedAt ?: return
        val id = musicId ?: return
        when (MusicTimeline.phase(now - pausedAt, prefs.resumeButtonMinutes * 60_000L, prefs.resumeButton)) {
            MusicPhase.FIXED -> Unit
            MusicPhase.COMPACT -> if (!musicFolded) {
                musicFolded = true
                if (shownId == id && expandedNow) view?.requestExpanded(false)
            }
            MusicPhase.BUTTON -> if (bubbleContent == null) {
                bubbleContent = entries[id]?.content
                entries.remove(id)
                if (manualId == id) manualId = null
            }
            MusicPhase.GONE -> {
                musicGone = true; musicPausedAt = null
                clearBubble(animated = true)
                entries.remove(id)
                if (manualId == id) manualId = null
            }
        }
    }

    /** Re-reads the settings and redraws. Called while the user drags a slider. */
    fun refresh() = evaluate()

    fun setGuide(on: Boolean) {
        if (on) post(IslandContent(GUIDE_ID, ActivityKind.GUIDE), defaultExpanded = false) else remove(GUIDE_ID)
    }

    /** Fakes an activity so each look can be tried without waiting for a real one. */
    fun simulate(kind: ActivityKind) {
        when (kind) {
            ActivityKind.CALL -> post(
                IslandContent(
                    SIM_CALL, kind, "Maria", context.getString(R.string.call_incoming),
                    call = CallInfo(CallKind.INCOMING, null, null),
                ),
                defaultExpanded = true, ttlMs = 15_000,
            )
            ActivityKind.MESSAGE -> post(
                IslandContent(
                    SIM_MSG, kind, "Mãe",
                    (if (prefs.showMessageText) context.getString(R.string.n_messages, 5) else context.getString(R.string.n_new_messages, 5)) + " · Ilha",
                    appIcon = runCatching { context.packageManager.getApplicationIcon(context.packageName) }.getOrNull(),
                    count = 5,
                    history = if (prefs.showMessageText) listOf("Oi filho", "Tá aí?", "Me liga quando puder 🙏", "Esqueceu a chave de novo?", "❤️") else emptyList(),
                    reply = if (prefs.quickReplies || prefs.typedReply) simulatedReply() else null,
                ),
                defaultExpanded = false, ttlMs = prefs.screenTime * 1000L,
            )
            ActivityKind.CHARGING -> post(
                IslandContent(SIM_CHARGE, kind, context.getString(R.string.charging), "54%", trailing = "54%", level = 54, collapseAfterMs = 3_000),
                defaultExpanded = true, ttlMs = 4_600,
            )
            ActivityKind.MUSIC -> simulateMusic(true, 48_000L, SystemClock.elapsedRealtime())
            ActivityKind.CHARGING -> post(
                IslandContent(SIM_CHARGE, kind, context.getString(R.string.charging), "54%", trailing = "54%", level = 54, collapseAfterMs = 3_000),
                defaultExpanded = true, ttlMs = 4_600,
            )
            ActivityKind.AUDIO -> simulateAudio(AudioType.BUDS)
            ActivityKind.MUSIC -> post(
                IslandContent(
                    SIM_MUSIC, kind, "Música de teste", "Artista",
                    media = MediaInfo(true, null, null, null),
                ),
                defaultExpanded = false, ttlMs = 45_000,
            )
            ActivityKind.TIMER -> post(
                IslandContent(
                    SIM_TIMER, kind, "Timer", null, appIcon = ownIcon(),
                    clock = ClockSpec(System.currentTimeMillis() + 30_000, countDown = true),
                    buttons = listOf(LiveButton(ButtonKind.PAUSE, null, "Pausar"), LiveButton(ButtonKind.STOP, null, "Parar")),
                ),
                defaultExpanded = false, ttlMs = 45_000,
            )
            ActivityKind.TRANSFER -> post(
                IslandContent(SIM_TRANSFER, kind, "Baixando arquivo.zip", "42% · 18 MB/s", appIcon = ownIcon(), compact = "42%", progress = .42f),
                defaultExpanded = false, ttlMs = 45_000,
            )
            ActivityKind.NAV -> post(
                IslandContent(SIM_NAV, kind, "Vire à direita em 200 m", "Av. Paulista · chegada 14:32", appIcon = ownIcon(), compact = "200 m"),
                defaultExpanded = false, ttlMs = 45_000,
            )
            ActivityKind.LIVE -> post(
                IslandContent(
                    SIM_LIVE, kind, "Preparando seu pedido", "Pizzaria Exemplo", appIcon = ownIcon(), compact = "21:09",
                    stage = 1, etaLabel = "Chega até", etaValue = "21:09", accent = 0xFFFFC24A.toInt(),
                ),
                defaultExpanded = false, ttlMs = 45_000,
            )
            ActivityKind.GUIDE -> setGuide(true)
        }
    }

    /** A song that pauses and plays for real, so the whole pause story can be tried without a player. */
    private fun simulateMusic(playing: Boolean, positionMs: Long, reportedAt: Long) {
        val speed = if (playing) 1f else 0f
        val total = 215_000L
        val toggle = {
            val now = SystemClock.elapsedRealtime()
            simulateMusic(!playing, MusicTimeline.positionMs(positionMs, reportedAt, speed, now, total), now)
        }
        postMusic(
            IslandContent(
                SIM_MUSIC, ActivityKind.MUSIC, "Música de teste", "Artista", appIcon = ownIcon(),
                accent = 0xFFFF7A59.toInt(), artKey = 1,
                media = MediaInfo(
                    playing, previous = {}, playPause = toggle, next = {},
                    seekTo = { ms -> simulateMusic(playing, ms, SystemClock.elapsedRealtime()) },
                    positionMs = positionMs, reportedAtMs = reportedAt, speed = speed, durationMs = total,
                ),
            ),
        )
    }

    private fun ownIcon() = runCatching { context.packageManager.getApplicationIcon(context.packageName) }.getOrNull()

    /** A reply button that goes nowhere, so the reply part of the pill can be tried without a real message. */
    private fun simulatedReply(): ReplyInfo = ReplyInfo(
        PendingIntent.getBroadcast(context, 0, Intent("dev.ilha.app.NOOP").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE),
        arrayOf(RemoteInput.Builder("ilha_reply").build()),
        if (prefs.quickReplies) prefs.replies() else emptyList(),
        prefs.typedReply,
    )

    fun simulateAudio(type: AudioType) {
        val c = context
        val content = when (type) {
            AudioType.BUDS -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.buds_on), null,
                audio = AudioInfo(type, 82, 82, 80, 65), collapseAfterMs = 5_000)
            AudioType.BUDS_OFF -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.buds_off), null, audio = AudioInfo(type))
            AudioType.CAR -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.car_on), null,
                audio = AudioInfo(type), collapseAfterMs = 2_600)
            AudioType.CAR_OFF -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.car_off), null, audio = AudioInfo(type))
        }
        val ttl = when (type) { AudioType.BUDS -> 7_000L; AudioType.CAR -> 4_400L; else -> 2_800L }
        post(content, defaultExpanded = true, ttlMs = ttl)
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        dm.unregisterDisplayListener(displayListener)
        clearBubble(animated = false)
        detach()
        entries.clear()
    }

    private fun evaluate() {
        val now = System.currentTimeMillis()
        syncCallStates()
        tickClocks(now)
        advanceMusic(now)
        if (manualId != null && !entries.containsKey(manualId)) manualId = null
        entries.values.removeAll { e -> e.item.id != typingId && e.item.expiresAt?.let { it <= now } == true }
        val ranked = Presenter.rank(entries.values.map { it.item }, now)
        // A call is allowed to interrupt typing; nothing else is.
        if (typingId != null && ranked.firstOrNull()?.kind == ActivityKind.CALL) view?.endTyping()
        val picked = typingId?.let { id -> entries[id]?.item } ?: Presenter.choose(ranked, manualId, manualAt, now)
        val entry = picked?.let { entries[it.id] }

        if (!prefs.enabled || !Settings.canDrawOverlays(context)) {
            detach()
            hideBubbleWindow()
            return
        }
        if (entry == null && bubbleContent == null) {
            // Nothing left to show: fold back into the camera.
            detach(animated = true)
            return
        }
        val screen = ScreenContext(
            orientation = orientation(),
            foregroundPackage = foreground.current(),
            screenOn = power.isInteractive,
        )
        if (entry == null) {
            detach(animated = true)
        } else {
            // The calibration guide is for placing the pill, so it shows over everything except landscape.
            val allowed = if (entry.item.kind == ActivityKind.GUIDE) {
                screen.orientation == Orientation.PORTRAIT && screen.screenOn
            } else {
                VisibilityPolicy.shouldShow(screen, prefs.visibility())
            }
            // Hiding for landscape or a banking app is immediate: nothing may be left on screen.
            if (allowed) show(entry) else detach()
        }
        // The round resume button follows the very same rules as the island.
        if (bubbleContent != null && VisibilityPolicy.shouldShow(screen, prefs.visibility())) showBubble() else hideBubbleWindow()
    }

    // ---- the round button that stays beside the pill after a pause

    private fun showBubble() {
        val content = bubbleContent ?: return
        val appearance = prefs.appearance()
        val placement = Geometry.placement(appearance.calibration, cutout(), screenWidthDp())
        val params = bubbleParams(placement, appearance)
        val existing = bubble
        if (existing != null) {
            existing.bind(content)
            runCatching { wm.updateViewLayout(existing, params) }
            return
        }
        val created = BubbleView(context, object : BubbleView.Listener {
            override fun onTap() {
                // Play again. The player then reports it, and the song comes back as a pill by itself.
                val play = bubbleContent?.media?.playPause
                if (play == null) clearBubble(animated = true) else play()
            }
            override fun onDismiss() {
                // Pressing and holding sends the button away for good, until the next song starts.
                musicGone = true; musicPausedAt = null
                clearBubble(animated = true)
            }
        })
        created.bind(content)
        if (runCatching { wm.addView(created, params) }.isSuccess) {
            bubble = created
            created.popIn()
        }
    }

    private fun hideBubbleWindow() {
        val v = bubble ?: return
        bubble = null
        runCatching { wm.removeViewImmediate(v) }
    }

    private fun clearBubble(animated: Boolean) {
        bubbleContent = null
        val v = bubble ?: return
        bubble = null
        if (animated) v.popOut { runCatching { wm.removeViewImmediate(v) } } else runCatching { wm.removeViewImmediate(v) }
    }

    private fun bubbleParams(p: dev.ilha.core.Placement, appearance: dev.ilha.core.Appearance): WindowManager.LayoutParams {
        val d = context.resources.displayMetrics.density
        val size = (BUBBLE_DP * d).toInt()
        return WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Just past the widest the pill can get, so it never lands on the status bar's own icons.
            x = ((p.offsetXDp + appearance.compactMaxWidthDp / 2f + 4f + BUBBLE_DP / 2f) * d).toInt()
            y = (maxOf(0f, p.topDp + (p.cameraHeightDp - BUBBLE_DP) / 2f) * d).toInt()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "ilha-bubble"
        }
    }

    /**
     * Decides ringing or answered from the phone's audio mode. The dialer's notification cannot be trusted
     * for this: some dialers (Samsung's among them) give neither the call type nor a titled Answer button,
     * which used to make a ringing call look like one already in progress, with no Answer button.
     */
    private fun syncCallStates() {
        val mode = audio.mode
        for (e in entries.values) {
            val call = e.content.call ?: continue
            if (e.content.id.startsWith("sim-")) continue
            val kind = when (mode) {
                AudioManager.MODE_RINGTONE -> CallKind.INCOMING
                AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> CallKind.ONGOING
                else -> call.kind
            }
            if (kind == call.kind) continue
            e.content = e.content.copy(
                call = call.copy(kind = kind),
                subtitle = context.getString(if (kind == CallKind.INCOMING) R.string.call_incoming else R.string.call_ongoing),
            )
            e.expandNow = kind == CallKind.INCOMING
        }
    }

    /** Updates the text of timers and stopwatches from the clock, so the pill counts without new notifications. */
    private fun tickClocks(now: Long) {
        for (e in entries.values) {
            val clock = e.content.clock ?: continue
            val text = LiveText.clockText(clock.baseMs, clock.countDown, now)
            if (text != e.content.compact) e.content = e.content.copy(compact = text, subtitle = text)
        }
    }

    private fun show(entry: Entry) {
        val appearance = prefs.appearance()
        val placement = Geometry.placement(appearance.calibration, cutout(), screenWidthDp())
        lastPlacement = placement
        if (leaving) { view?.cancelOut(); leaving = false }
        val v = view ?: IslandView(context, this).also { created ->
            val ok = runCatching { wm.addView(created, params(placement)) }.isSuccess
            if (!ok) return
            view = created
            lastParamsKey = paramsKey(placement)
            NotificationLog.addNote("janela da pílula criada")
        }
        // Touching the window's layout every poll is not needed and may disturb touches: only when it changed.
        val key = paramsKey(placement)
        if (key != lastParamsKey) {
            lastParamsKey = key
            runCatching { wm.updateViewLayout(v, params(placement)) }
        }
        // Another activity taking over a pill that is already on screen slides in. A swipe keeps the pill open
        // or closed as it was. A pill that was not there starts from the camera.
        val swapping = shownId != null && shownId != entry.item.id
        val swapDir = if (swapping) (if (pendingSwap != 0) pendingSwap else 1) else 0
        val keep = swapping && pendingKeep
        pendingSwap = 0; pendingKeep = false
        v.bind(entry.content, placement, appearance, entry.defaultExpanded, swapDir, keep)
        entry.expandNow?.let { v.requestExpanded(it); entry.expandNow = null }
        shownId = entry.item.id
    }

    private var lastParamsKey: String? = null

    private fun paramsKey(p: dev.ilha.core.Placement) = "${p.offsetXDp}|${p.topDp}|${typingId != null}|$expandedNow|${prefs.realBlur}"

    private fun params(p: dev.ilha.core.Placement): WindowManager.LayoutParams {
        val d = context.resources.displayMetrics.density
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = (p.offsetXDp * d).toInt()
            y = (p.topDp * d).toInt()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "ilha"
            // While the user types the window must take focus, or the keyboard will not open. A touch outside
            // ends the typing, so the app underneath gets its focus back.
            if (typingId != null) {
                flags = (flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            }
            // Experimental. The blur covers the whole window rectangle, so corners may look square.
            if (expandedNow && prefs.realBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled) {
                flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                blurBehindRadius = (d * 24).toInt()
            }
        }
    }

    private fun detach(animated: Boolean = false) {
        val v = view ?: return
        if (animated) {
            if (leaving) return
            leaving = true
            v.animateOut { leaving = false; removeNow() }
        } else {
            v.cancelOut()
            leaving = false
            removeNow()
        }
    }

    private fun removeNow() {
        val v = view ?: return
        view = null
        shownId = null
        expandedNow = false
        lastParamsKey = null
        NotificationLog.addNote("janela da pílula removida")
        runCatching { wm.removeViewImmediate(v) }
    }

    override fun onExpandedChanged(expanded: Boolean) {
        expandedNow = expanded
        val v = view ?: return
        val p = lastPlacement ?: return
        lastParamsKey = paramsKey(p)
        runCatching { wm.updateViewLayout(v, params(p)) }
    }

    private fun screenWidthDp() = context.resources.displayMetrics.widthPixels / context.resources.displayMetrics.density

    /** The camera cut-out on the top edge, or null when the phone reports none. */
    private fun cutout(): CutoutDp? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val rect = wm.currentWindowMetrics.windowInsets.displayCutout?.boundingRectTop ?: return null
        if (rect.isEmpty) return null
        val d = context.resources.displayMetrics.density
        CutoutDp(rect.left / d, rect.top / d, rect.right / d, rect.bottom / d)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun orientation(): Orientation {
        val m = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return if (m.widthPixels > m.heightPixels) Orientation.LANDSCAPE else Orientation.PORTRAIT
    }

    private fun current(): IslandContent? = shownId?.let { entries[it]?.content }

    /** A swipe on the pill: go to the next or the previous activity, or nudge if there is only one. */
    override fun onSwipe(direction: Int) {
        val now = System.currentTimeMillis()
        val ranked = Presenter.rank(entries.values.map { it.item }, now)
        val next = Presenter.neighbour(ranked, shownId, direction)
        NotificationLog.addNote("arrasto lateral: ${ranked.size} atividade(s) na fila")
        if (next == null) { view?.nudge(direction); return }
        manualId = next.id
        manualAt = now
        pendingSwap = direction
        pendingKeep = true
        evaluate()
    }

    override fun onTypingChanged(active: Boolean) {
        handler.removeCallbacks(typingTimeout)
        if (active) {
            val id = shownId ?: return
            typingId = id
            entries[id]?.let { it.item = it.item.copy(expiresAt = null) }
            handler.postDelayed(typingTimeout, TYPING_IDLE_MS)
        } else {
            val id = typingId
            typingId = null
            // Not sent after all: give the pill a little more time, then it goes like any other.
            if (id != null) entries[id]?.let { it.item = it.item.copy(expiresAt = System.currentTimeMillis() + TYPING_GRACE_MS) }
        }
        lastPlacement?.let { p -> view?.let { v -> lastParamsKey = paramsKey(p); runCatching { wm.updateViewLayout(v, params(p)) } } }
    }

    override fun onTypingActivity() {
        if (typingId == null) return
        handler.removeCallbacks(typingTimeout)
        handler.postDelayed(typingTimeout, TYPING_IDLE_MS)
    }

    /** An open message was closed by the user: it goes at once, and with it its place in the queue. */
    override fun onDismiss() {
        shownId?.let { remove(it) }
    }

    /** Sends [text] through the message app's own Reply button, as if typed in the notification. */
    override fun onReply(text: String) {
        val c = current() ?: return
        val reply = c.reply ?: return
        val ok = c.id.startsWith("sim-") || runCatching {
            val intent = Intent()
            val results = Bundle()
            reply.inputs.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(reply.inputs, intent, results)
            reply.action.send(context, 0, intent)
        }.isSuccess
        view?.endTyping()
        if (!ok) { toast("Não foi possível responder por aqui."); return }
        // Sent: no notice. The pill just closes, smoothly.
        remove(c.id)
    }

    /** The user dragged the song's bar to a new place. */
    override fun onSeek(positionMs: Long) {
        current()?.media?.seekTo?.invoke(positionMs)
    }

    /** One of the app's own Pause or Stop buttons, pressed on the pill. */
    override fun onLiveButton(index: Int) {
        val c = current() ?: return
        val button = c.buttons.getOrNull(index) ?: return
        if (c.id.startsWith("sim-")) {
            toast("Teste: ${button.label}")
            if (button.kind == ButtonKind.STOP) remove(c.id)
            return
        }
        send(button.intent)
        // Stopping ends it: do not wait for the app to take its notification away.
        if (button.kind == ButtonKind.STOP) remove(c.id)
    }

    override fun onAction(action: IslandView.Action) {
        val c = current() ?: return
        val simulated = c.id.startsWith("sim-")
        when (action) {
            IslandView.Action.ANSWER -> if (simulated) toast("Teste: atender") else answer(c)
            IslandView.Action.DECLINE -> if (simulated) { toast("Teste: recusar"); remove(c.id) } else decline(c)
            IslandView.Action.OPEN -> {
                if (!simulated) send(c.open)
                // Opening a message is the end of it: the island goes away.
                if (c.kind == ActivityKind.MESSAGE) remove(c.id)
            }
            IslandView.Action.OUTPUT -> openOutputPanel()
            IslandView.Action.PREVIOUS -> c.media?.previous?.invoke()
            IslandView.Action.PLAY_PAUSE -> c.media?.playPause?.invoke()
            IslandView.Action.NEXT -> c.media?.next?.invoke()
        }
    }

    /** The system volume panel, which on current Android also switches the audio output. */
    private fun openOutputPanel() {
        val intent = Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun answer(c: IslandContent) {
        val call = c.call ?: return
        if (!send(call.answer)) {
            // The dialer gave no button, or it no longer works. The phone's own answer call is the fallback.
            if (canUseTelecom()) runCatching { telecom().acceptRingingCall() }
            else toast("Permita \"Atender chamadas\" nas configurações da Ilha.")
        }
    }

    private fun decline(c: IslandContent) {
        val call = c.call ?: return
        if (!send(call.decline) && canUseTelecom()) runCatching { telecom().endCall() }
    }

    private fun send(intent: PendingIntent?): Boolean = intent != null && runCatching { intent.send() }.isSuccess

    private fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_SHORT).show()

    private fun telecom() = context.getSystemService(TelecomManager::class.java)

    private fun canUseTelecom() =
        context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** Set while the listener service is connected, so the app screen can reach the island. */
        @Volatile
        var instance: IslandController? = null

        const val GUIDE_ID = "guide"
        private const val SIM_CALL = "sim-call"
        private const val SIM_MSG = "sim-message"
        private const val SIM_CHARGE = "sim-charging"
        private const val SIM_MUSIC = "sim-music"
        private const val SIM_AUDIO = "sim-audio"
        private const val SIM_TIMER = "sim-timer"
        private const val SIM_TRANSFER = "sim-transfer"
        private const val SIM_NAV = "sim-nav"
        private const val SIM_LIVE = "sim-live"
        private const val POLL_MS = 1_500L
        private const val BUBBLE_DP = 26f
        private const val TYPING_IDLE_MS = 30_000L
        private const val TYPING_GRACE_MS = 8_000L
        /** How long a message waits in the queue after leaving the pill, so a swipe can bring it back. */
        private const val MESSAGE_SHELF_MS = 5 * 60_000L
        private const val REPLY_SHOWN_MS = 1_700L
    }
}
