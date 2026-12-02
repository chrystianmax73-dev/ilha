package dev.ilha.app

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import dev.ilha.core.IslandItem
import dev.ilha.core.Orientation
import dev.ilha.core.Presenter
import dev.ilha.core.ScreenContext
import dev.ilha.core.VisibilityPolicy

/**
 * Owns the island window. The window exists only while something is on show and the policy allows it.
 * Otherwise it is removed from the WindowManager, so nothing is left on screen for another app to see.
 */
class IslandController(private val context: Context) : IslandView.Listener {
    private class Entry(val item: IslandItem, var content: IslandContent, val defaultExpanded: Boolean) {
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

    private val poll = object : Runnable {
        override fun run() {
            evaluate()
            // Polling runs only while something is on the list, so an idle phone does no work at all.
            if (entries.isNotEmpty()) handler.postDelayed(this, POLL_MS)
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
        val item = IslandItem(content.id, content.kind, old?.item?.postedAt ?: now, if (old == null || refresh) ttlMs?.let { now + it } else old.item.expiresAt)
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
                    if (prefs.showMessageText) "Chegando em 5 minutos, pode descer?" else context.getString(R.string.new_message),
                ),
                defaultExpanded = true, ttlMs = prefs.screenTime * 1000L,
            )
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
            ActivityKind.GUIDE -> setGuide(true)
        }
    }

    fun simulateAudio(type: AudioType) {
        val c = context
        val content = when (type) {
            AudioType.BUDS -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.buds_title), c.getString(R.string.buds_connected),
                audio = AudioInfo(type, 82), collapseAfterMs = 3_500)
            AudioType.BUDS_OFF -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.buds_off), c.getString(R.string.buds_off_sub), audio = AudioInfo(type))
            AudioType.CAR -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.car_on), c.getString(R.string.car_on_sub),
                audio = AudioInfo(type), collapseAfterMs = 2_600)
            AudioType.CAR_OFF -> IslandContent(SIM_AUDIO, ActivityKind.AUDIO, c.getString(R.string.car_off), null, audio = AudioInfo(type))
        }
        val ttl = when (type) { AudioType.BUDS -> 5_400L; AudioType.CAR -> 4_400L; else -> 2_800L }
        post(content, defaultExpanded = true, ttlMs = ttl)
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        dm.unregisterDisplayListener(displayListener)
        detach()
        entries.clear()
    }

    private fun evaluate() {
        val now = System.currentTimeMillis()
        syncCallStates()
        entries.values.removeAll { e -> e.item.expiresAt?.let { it <= now } == true }
        if (manualId != null && !entries.containsKey(manualId)) manualId = null
        val ranked = Presenter.rank(entries.values.map { it.item }, now)
        val picked = Presenter.choose(ranked, manualId, manualAt, now)
        val entry = picked?.let { entries[it.id] }
        if (entry == null) {
            // Nothing left to show: fold back into the camera.
            detach(animated = true)
            return
        }
        if (!prefs.enabled || !Settings.canDrawOverlays(context)) {
            detach()
            return
        }
        val screen = ScreenContext(
            orientation = orientation(),
            foregroundPackage = foreground.current(),
            screenOn = power.isInteractive,
        )
        // The calibration guide is for placing the pill, so it shows over everything except landscape.
        val allowed = if (entry.item.kind == ActivityKind.GUIDE) {
            screen.orientation == Orientation.PORTRAIT && screen.screenOn
        } else {
            VisibilityPolicy.shouldShow(screen, prefs.visibility())
        }
        // Hiding for landscape or a banking app is immediate: nothing may be left on screen.
        if (allowed) show(entry) else detach()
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

    private fun show(entry: Entry) {
        val appearance = prefs.appearance()
        val placement = Geometry.placement(appearance.calibration, cutout(), screenWidthDp())
        lastPlacement = placement
        if (leaving) { view?.cancelOut(); leaving = false }
        val v = view ?: IslandView(context, this).also { created ->
            val ok = runCatching { wm.addView(created, params(placement)) }.isSuccess
            if (!ok) return
            view = created
        }
        runCatching { wm.updateViewLayout(v, params(placement)) }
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
        runCatching { wm.removeViewImmediate(v) }
    }

    override fun onExpandedChanged(expanded: Boolean) {
        expandedNow = expanded
        val v = view ?: return
        val p = lastPlacement ?: return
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
        if (next == null) { view?.nudge(direction); return }
        manualId = next.id
        manualAt = now
        pendingSwap = direction
        pendingKeep = true
        evaluate()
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
        private const val POLL_MS = 1_500L
    }
}
