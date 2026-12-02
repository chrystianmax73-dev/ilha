package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * An order's progress: a ring in four parts, one for each step, with a small picture of the step in the middle.
 * The picture moves: the note is written, the pot steams, the bag bobs along, the tick pops in.
 */
class StageIconView(
    context: Context,
    private val stage: Int,
    private val accent: Int,
    private val track: Int,
) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val animators = mutableListOf<ValueAnimator>()

    private val icon = ImageView(context).apply {
        setImageResource(when (stage) { 0 -> R.drawable.ic_clip; 1 -> R.drawable.ic_pot; 2 -> R.drawable.ic_bag; else -> R.drawable.ic_check })
        setColorFilter(accent, PorterDuff.Mode.SRC_IN)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    private val steam = ImageView(context).apply {
        setImageResource(R.drawable.ic_steam)
        setColorFilter(accent, PorterDuff.Mode.SRC_IN)
        scaleType = ImageView.ScaleType.FIT_CENTER
        alpha = 0f
    }

    init {
        setWillNotDraw(false)
        addView(icon)
        if (stage == 1) addView(steam)
    }

    // The pictures are one size, a little under half the ring, and centred. Laid out by hand: no relayout from inside a layout.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val inner = (minOf(w, h) * 0.46f).toInt()
        val x = (w - inner) / 2
        val y = (h - inner) / 2
        for (v in listOf(icon, steam)) {
            if (v.parent !== this) continue
            v.measure(MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(inner, MeasureSpec.EXACTLY))
            v.layout(x, y, x + inner, y + inner)
        }
        icon.pivotX = inner / 2f
        icon.pivotY = inner * 0.85f
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val unit = size / 40f
        paint.strokeWidth = 3.6f * unit
        val r = 15f * unit
        rect.set(size / 2 - r, size / 2 - r, size / 2 + r, size / 2 + r)
        // Four parts with a small gap between them, the first one starting at the top.
        val circumference = (2 * Math.PI * 15).toFloat()
        val gapDeg = 6f / circumference * 360f
        val sweep = 90f - gapDeg
        for (i in 0 until 4) {
            paint.color = if (i <= stage) accent else track
            canvas.drawArc(rect, -90f + gapDeg / 2f + i * 90f, sweep, false, paint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        when (stage) {
            0 -> loop(1100, true) { t -> icon.rotation = -9f + 18f * t }
            1 -> loop(1500, false) { t ->
                steam.alpha = if (t < .45f) t / .45f else 1f - (t - .45f) / .55f
                steam.translationY = (2f - 5f * t) * d
            }
            2 -> loop(700, true) { t -> icon.translationY = (1.2f - 2.6f * t) * d; icon.rotation = -3f + 6f * t }
            else -> {
                icon.scaleX = .2f; icon.scaleY = .2f; icon.alpha = 0f
                animators += ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 600
                    interpolator = OvershootInterpolator(2f)
                    addUpdateListener { val t = it.animatedValue as Float; icon.scaleX = .2f + .8f * t; icon.scaleY = .2f + .8f * t; icon.alpha = t.coerceIn(0f, 1f) }
                    start()
                }
            }
        }
    }

    private fun loop(ms: Long, reverse: Boolean, step: (Float) -> Unit) {
        animators += ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = if (reverse) android.view.animation.AccelerateDecelerateInterpolator() else LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = if (reverse) ValueAnimator.REVERSE else ValueAnimator.RESTART
            addUpdateListener { step(it.animatedValue as Float) }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animators.forEach { it.cancel() }
        animators.clear()
        super.onDetachedFromWindow()
    }
}
