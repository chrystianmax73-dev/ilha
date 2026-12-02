package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import dev.ilha.core.MusicTimeline

/**
 * The song's progress bar. It runs by itself between the player's reports, a light moves along the filled part
 * while the song plays, and it grows when touched, with a knob. Touch and drag to move to another place.
 */
class MusicProgressView(context: Context, private val accent: Int, private val track: Int) : View(context) {
    var media: MediaInfo? = null
    /** Called with the place the user chose, from 0 to 1, when they let go. */
    var onSeek: ((Float) -> Unit)? = null
    /** Called when the second changes, with the position and the length in milliseconds. */
    var onTime: ((Long, Long) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var thick = 0f
    private var thickAnimator: ValueAnimator? = null
    private var dragFraction: Float? = null
    private var lastSecond = -1L
    private var gradient: LinearGradient? = null
    private var gradientWidth = -1f

    private val frame = object : Runnable {
        override fun run() {
            invalidate()
            if (isAttachedToWindow) postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postOnAnimation(frame)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frame)
        thickAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun grow(to: Float) {
        thickAnimator?.cancel()
        thickAnimator = ValueAnimator.ofFloat(thick, to).apply {
            duration = 170
            interpolator = DecelerateInterpolator()
            addUpdateListener { thick = it.animatedValue as Float }
            start()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val m = media ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The pill treats a sideways drag as a swipe to another activity. Not on the bar.
                parent?.requestDisallowInterceptTouchEvent(true)
                grow(1f)
                dragFraction = (e.x / width).coerceIn(0f, 1f)
            }
            MotionEvent.ACTION_MOVE -> dragFraction = (e.x / width).coerceIn(0f, 1f)
            MotionEvent.ACTION_UP -> {
                val f = (e.x / width).coerceIn(0f, 1f)
                dragFraction = f
                onSeek?.invoke(f)
                grow(0f)
                // Keep the chosen place for a moment, until the player reports it, so the bar does not jump back.
                postDelayed({ dragFraction = null }, 900)
            }
            MotionEvent.ACTION_CANCEL -> { dragFraction = null; grow(0f) }
        }
        return m.durationMs > 0
    }

    override fun onDraw(canvas: Canvas) {
        val m = media ?: return
        val now = SystemClock.elapsedRealtime()
        val pos = MusicTimeline.positionMs(m.positionMs, m.reportedAtMs, m.speed, now, m.durationMs)
        val frac = dragFraction ?: MusicTimeline.fraction(pos, m.durationMs)
        val shownPos = if (dragFraction != null) (frac * m.durationMs).toLong() else pos

        val sec = shownPos / 1000
        if (sec != lastSecond) { lastSecond = sec; onTime?.invoke(shownPos, m.durationMs) }

        val w = width.toFloat()
        val h = height.toFloat()
        val bar = (4f * d) * (1f + 0.9f * thick)
        val top = (h - bar) / 2f
        val r = bar / 2f

        paint(track)
        rect.set(0f, top, w, top + bar)
        canvas.drawRoundRect(rect, r, r, fill)

        val fw = (w * frac).coerceAtLeast(if (frac > 0f) bar else 0f)
        if (fw > 0f) {
            if (gradient == null || gradientWidth != w) {
                gradient = LinearGradient(0f, 0f, w, 0f, accent, lighten(accent), Shader.TileMode.CLAMP)
                gradientWidth = w
            }
            fill.shader = gradient
            fill.color = Color.WHITE
            rect.set(0f, top, fw, top + bar)
            canvas.drawRoundRect(rect, r, r, fill)
            fill.shader = null

            // A light that runs along the filled part while it plays.
            if (m.speed > 0f) {
                val band = (fw * 0.34f).coerceAtLeast(16f * d)
                val t = (now % 1900L) / 1900f
                val x = -band + t * (fw + band)
                shine.shader = LinearGradient(x, 0f, x + band, 0f, intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                canvas.save()
                rect.set(0f, top, fw, top + bar)
                canvas.clipRect(rect)
                canvas.drawRoundRect(rect, r, r, shine)
                canvas.restore()
            }
        }

        // The knob appears when touched.
        if (thick > 0.02f) {
            knob.color = Color.WHITE
            knob.setShadowLayer(3f * d, 0f, 1f * d, 0x66000000)
            val kr = 5.5f * d * thick
            canvas.drawCircle(w * frac, h / 2f, kr, knob)
        }
    }

    private fun paint(color: Int) { fill.shader = null; fill.color = color }

    private fun lighten(c: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        hsv[1] = (hsv[1] * 0.7f).coerceIn(0f, 1f)
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }
}
