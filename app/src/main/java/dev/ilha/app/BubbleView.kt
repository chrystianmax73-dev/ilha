package dev.ilha.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.animation.OvershootInterpolator
import dev.ilha.core.MusicTimeline

/**
 * The round button that stays beside the pill after a song is paused: the cover, dimmed, a play mark on top,
 * and a ring that shows where the song stopped. A touch plays again; press and hold sends it away.
 */
class BubbleView(context: Context, private val listener: Listener) : View(context) {
    interface Listener {
        fun onTap()
        fun onDismiss()
    }

    private val d = resources.displayMetrics.density
    private var content: IslandContent? = null
    private var art: Drawable? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f * d; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()
    private val dim = PorterDuffColorFilter(Color.argb(165, 0, 0, 0), PorterDuff.Mode.SRC_ATOP)

    init {
        setOnClickListener { listener.onTap() }
        setOnLongClickListener { listener.onDismiss(); true }
        contentDescription = context.getString(R.string.resume)
    }

    fun bind(c: IslandContent) {
        val newArt = c.icon ?: c.appIcon
        if (content?.artKey != c.artKey || art == null) art = newArt?.constantState?.newDrawable()?.mutate() ?: newArt
        content = c
        invalidate()
    }

    fun popIn() {
        scaleX = 0f; scaleY = 0f
        animate().scaleX(1f).scaleY(1f).setDuration(450).setInterpolator(OvershootInterpolator(2.2f)).start()
    }

    fun popOut(end: () -> Unit) {
        animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(220).withEndAction(end).start()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val c = w / 2f
        paint.color = Color.BLACK
        canvas.drawCircle(c, c, c, paint)

        val inset = 3.4f * d
        path.reset()
        path.addCircle(c, c, c - inset, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        val a = art
        if (a != null) {
            a.setBounds(inset.toInt(), inset.toInt(), (w - inset).toInt(), (w - inset).toInt())
            a.colorFilter = dim
            a.draw(canvas)
        } else {
            paint.color = 0xFF2C2C34.toInt()
            canvas.drawCircle(c, c, c - inset, paint)
        }
        canvas.restore()

        // the play mark
        val s = w * 0.2f
        path.reset()
        path.moveTo(c - s * 0.38f, c - s * 0.7f)
        path.lineTo(c - s * 0.38f, c + s * 0.7f)
        path.lineTo(c + s * 0.78f, c)
        path.close()
        paint.color = Color.WHITE
        canvas.drawPath(path, paint)

        // where the song stopped
        val m = content?.media
        val frac = if (m == null) 0f else MusicTimeline.fraction(
            MusicTimeline.positionMs(m.positionMs, m.reportedAtMs, 0f, SystemClock.elapsedRealtime(), m.durationMs), m.durationMs,
        )
        val r = 1.4f * d
        rect.set(r, r, w - r, w - r)
        ring.color = 0x38FFFFFF
        canvas.drawArc(rect, 0f, 360f, false, ring)
        ring.color = content?.accent ?: 0xFFFFC24A.toInt()
        canvas.drawArc(rect, -90f, 360f * frac, false, ring)
    }
}
