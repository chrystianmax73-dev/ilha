package dev.ilha.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.app.PendingIntent
import android.widget.Toast
import dev.ilha.core.CallKind
import dev.ilha.core.Orientation
import dev.ilha.core.ScreenContext
import dev.ilha.core.VisibilityPolicy

/**
 * Owns the island window. The window exists only while a call is active and the policy allows it.
 * Otherwise it is removed from the WindowManager, so nothing is left on screen for another app to see.
 */
class IslandController(private val context: Context) : IslandView.Listener {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val dm = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val prefs = Prefs(context)
    private val foreground = ForegroundApp(context)
    private val handler = Handler(Looper.getMainLooper())

    private var call: ActiveCall? = null
    private var view: IslandView? = null

    private val poll = object : Runnable {
        override fun run() {
            evaluate()
            // Polling runs only during a call, so an idle phone does no work at all.
            if (call != null) handler.postDelayed(this, POLL_MS)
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

    fun onCall(next: ActiveCall) {
        val previous = call
        call = next
        // A call that goes from ringing to answered collapses; a new call opens expanded.
        if (previous?.key != next.key) detach()
        else view?.show(next, startExpanded = false)
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    fun onCallEnded(key: String) {
        if (call?.key != key) return
        call = null
        handler.removeCallbacks(poll)
        detach()
    }

    /** Fakes an incoming call so the island can be tried without a real one. */
    fun simulate() {
        onCall(ActiveCall(SIMULATED_KEY, "Chamada de teste", CallKind.INCOMING, answer = null, decline = null))
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        dm.unregisterDisplayListener(displayListener)
        detach()
        call = null
    }

    private fun evaluate() {
        val current = call
        if (current == null || !prefs.enabled || !Settings.canDrawOverlays(context)) {
            detach()
            return
        }
        val screen = ScreenContext(
            orientation = orientation(),
            foregroundPackage = foreground.current(),
            screenOn = power.isInteractive,
        )
        if (VisibilityPolicy.shouldShow(screen, prefs.visibility())) attach(current) else detach()
    }

    private fun attach(current: ActiveCall) {
        if (view != null) return
        val v = IslandView(context, this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (context.resources.displayMetrics.density * TOP_MARGIN_DP).toInt()
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "ilha"
        }
        v.show(current, startExpanded = current.kind == CallKind.INCOMING)
        runCatching { wm.addView(v, params) }.onSuccess { view = v }
    }

    private fun detach() {
        val v = view ?: return
        view = null
        runCatching { wm.removeViewImmediate(v) }
    }

    @Suppress("DEPRECATION")
    private fun orientation(): Orientation {
        val m = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return if (m.widthPixels > m.heightPixels) Orientation.LANDSCAPE else Orientation.PORTRAIT
    }

    override fun onAnswer() {
        val c = call ?: return
        if (c.key == SIMULATED_KEY) return simulated("atender")
        if (!send(c.answer)) {
            // The dialer gave no button, or it no longer works. The phone's own answer call is the fallback.
            if (canUseTelecom()) runCatching { telecom().acceptRingingCall() }
            else Toast.makeText(context, "Permita \"Atender chamadas\" nas configurações da Ilha.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDecline() {
        val c = call ?: return
        if (c.key == SIMULATED_KEY) {
            simulated("recusar")
            onCallEnded(SIMULATED_KEY)
            return
        }
        if (!send(c.decline) && canUseTelecom()) runCatching { telecom().endCall() }
    }

    private fun send(intent: PendingIntent?): Boolean =
        intent != null && runCatching { intent.send() }.isSuccess

    private fun simulated(what: String) =
        Toast.makeText(context, "Teste: tocou em $what. Em uma chamada real isso aciona o telefone.", Toast.LENGTH_SHORT).show()

    private fun telecom() = context.getSystemService(TelecomManager::class.java)

    private fun canUseTelecom() =
        context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    companion object {
        /** Set while the listener service is connected, so the app screen can reach the island. */
        @Volatile
        var instance: IslandController? = null

        private const val SIMULATED_KEY = "ilha-simulated"
        private const val POLL_MS = 1_000L
        private const val TOP_MARGIN_DP = 10f
    }
}
