package dev.ilha.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A thin rounded bar that fills from the left. */
class ProgressLine(context: Context, private val track: Int, private val fillColour: Int) : View(context) {
    private var progress = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = track
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, paint)
        if (progress > 0f) {
            paint.color = fillColour
            rect.set(0f, 0f, maxOf(height.toFloat(), width * progress), height.toFloat())
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}
