package dev.ilha.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** A small ring with a percentage inside, for a device's battery. */
class RingView(context: Context, private val level: Int, private val track: Int, private val textColour: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private val rect = RectF()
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
        canvas.drawArc(rect, -90f, 360f * level.coerceIn(0, 100) / 100f, false, arcPaint)
        val y = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("$level", width / 2f, y, textPaint)
    }
}
