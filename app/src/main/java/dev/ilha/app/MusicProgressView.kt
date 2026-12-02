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
        // Columns: the song as a row of bars of different heights. The ones already played take the cover's colour.
        val colW = 3f * d * (1f + 0.25f * thick)
        val gap = 2f * d
        val n = ((w + gap) / (colW + gap)).toInt().coerceAtLeast(1)
        val step = if (n > 1) (w - colW) / (n - 1) else 0f
        val maxH = h * (0.82f + 0.18f * thick)
        val minH = 4f * d
        val playing = m.speed > 0f
        for (i in 0 until n) {
            // A fixed shape, so it reads like a waveform. The played ones breathe a little while it plays.
            val base = 0.38f + 0.62f * Math.abs((Math.sin(i * 0.83) * 0.55 + Math.sin(i * 0.31 + 1.7) * 0.45).toFloat())
            val live = if (playing && (i + 0.5f) / n <= frac) 1f + 0.12f * Math.sin(now / 260.0 + i * 0.7).toFloat() else 1f
            val ch = (minH + (maxH - minH) * base * live).coerceAtMost(h)
            val x = i * step
            val played = (i + 0.5f) / n <= frac
            fill.shader = null
            fill.color = if (played) accent else track
            rect.set(x, (h - ch) / 2f, x + colW, (h + ch) / 2f)
            canvas.drawRoundRect(rect, colW / 2f, colW / 2f, fill)
        }

        // The knob appears when touched.
        if (thick > 0.02f) {
            knob.color = Color.WHITE
            knob.setShadowLayer(3f * d, 0f, 1f * d, 0x66000000)
            canvas.drawCircle(w * frac, h / 2f, 5.5f * d * thick, knob)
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
