package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.sin

/** Three bouncing bars, the "music is playing" mark on the right of the compact pill. */
class EqualizerView(context: Context, private val colour: Int = Color.parseColor("#FF9F0A")) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }
    private val rect = RectF()
    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
        duration = 900
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val barW = width / 5f
        for (i in 0 until 3) {
            // Each bar is a little out of step with the next so they do not move as one.
            val h = height * (0.3f + 0.7f * abs(sin(phase + i * 1.3f)))
            val left = barW * (i * 2)
            rect.set(left, (height - h) / 2f, left + barW, (height + h) / 2f)
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint)
        }
    }
}
