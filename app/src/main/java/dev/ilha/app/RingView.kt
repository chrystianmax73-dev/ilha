package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator

/** A small ring with a percentage inside, for a device's battery. */
class RingView(
    context: Context,
    private val level: Int,
    private val track: Int,
    private val textColour: Int,
    /** Delay before the ring fills, in ms. Negative draws it full at once. */
    animateDelay: Long = -1L,
) : View(context) {
    private val d = resources.displayMetrics.density
    private val rect = RectF()
    private var progress = if (animateDelay >= 0) 0f else 1f
    private val animator = if (animateDelay >= 0) ValueAnimator.ofFloat(0f, 1f).apply {
        startDelay = animateDelay
        duration = 800
        interpolator = DecelerateInterpolator(2f)
        addUpdateListener { progress = it.animatedValue as Float; invalidate() }
    } else null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator?.start()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.5f * d; color = track }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3.5f * d; strokeCap = Paint.Cap.ROUND; color = 0xFF30D158.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColour; textAlign = Paint.Align.CENTER; isFakeBoldText = true; textSize = 10.5f * d
    }

    override fun onDraw(canvas: Canvas) {
        val inset = trackPaint.strokeWidth / 2 + 1f * d
        rect.set(inset, inset, width - inset, height - inset)
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        canvas.drawArc(rect, -90f, 360f * level.coerceIn(0, 100) / 100f * progress, false, arcPaint)
        val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("$level", width / 2f, y, textPaint)
    }
}
