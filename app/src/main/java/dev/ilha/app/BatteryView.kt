package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator

/** The charging battery: an outline that fills with green up to [level], with a bolt on top. */
class BatteryView(context: Context, private val level: Int, outline: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private var progress = 0f

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = outline; alpha = 150
    }
    private val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = outline; alpha = 150 }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF30D158.toInt() }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2FFFFFF.toInt() }
    private val rect = RectF()
    private val bolt = Path().apply {
        // The same bolt as the app's other icons, on a 24 by 24 grid.
        moveTo(13f, 2f); lineTo(5f, 14f); lineTo(11f, 14f); lineTo(10f, 22f)
        lineTo(18f, 10f); lineTo(12f, 10f); close()
    }
    private val boltOut = Path()
    private val matrix = android.graphics.Matrix()

    private val animator = ValueAnimator.ofFloat(0f, level.coerceIn(0, 100) / 100f).apply {
        duration = 900
        startDelay = 150
        interpolator = DecelerateInterpolator(2f)
        addUpdateListener { progress = it.animatedValue as Float; invalidate() }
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
        val w = width.toFloat()
        val h = height.toFloat()
        val tipW = 3f * d
        val stroke = outlinePaint.strokeWidth
        val bodyW = w - tipW - 1f * d
        val r = h * 0.3f

        rect.set(stroke / 2, stroke / 2, bodyW - stroke / 2, h - stroke / 2)
        canvas.drawRoundRect(rect, r, r, outlinePaint)
        rect.set(bodyW + 1f * d, h * 0.32f, bodyW + 1f * d + tipW, h * 0.68f)
        canvas.drawRoundRect(rect, tipW / 2, tipW / 2, tip)

        val inset = stroke + 1.5f * d
        val full = bodyW - 2 * inset
        rect.set(inset, inset, inset + full * progress, h - inset)
        if (rect.width() > 0f) canvas.drawRoundRect(rect, r * 0.7f, r * 0.7f, fill)

        val s = (h * 0.62f) / 20f
        matrix.reset()
        matrix.postTranslate(-11.5f, -12f)
        matrix.postScale(s, s)
        matrix.postTranslate(bodyW / 2, h / 2)
        bolt.transform(matrix, boltOut)
        canvas.drawPath(boltOut, boltPaint)
    }
}
