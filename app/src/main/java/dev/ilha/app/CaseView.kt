package dev.ilha.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The AirPods case opening: the lid turns on a hinge at the back and tips up and backwards, a light comes
 * on at the front, and the two earbuds rise out. It is a small 3D drawing, seen from the front and a little
 * above, worked out with real rotation so the lid moves like a box lid and not like a door.
 */
class CaseView(context: Context, private val night: Boolean) : View(context) {
    private var t = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    // The animation waits for the pill to open, then the lid goes first and the earbuds follow.
    private val animator = ValueAnimator.ofFloat(0f, 1.31f).apply {
        startDelay = 280
        duration = 983
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private val al = Math.toRadians(22.0).toFloat()
    private val ca = cos(al)
    private val sa = sin(al)

    private fun px(x: Float) = 42f + x
    private fun py(y: Float, z: Float) = 53f - (y * ca - z * sa)

    private fun ease(x: Float): Float {
        val c1 = 1.1f
        val u = x - 1f
        return 1f + (c1 + 1f) * u * u * u + c1 * u * u
    }

    private fun clamp(x: Float) = max(0f, min(1f, x))

    private val lo = if (night) intArrayOf(190, 194, 204) else intArrayOf(146, 151, 165)
    private val hi = if (night) intArrayOf(250, 250, 253) else intArrayOf(226, 229, 236)
    private val light = floatArrayOf(-.35f, .55f, .75f).let { v ->
        val len = Math.sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()).toFloat()
        floatArrayOf(v[0] / len, v[1] / len, v[2] / len)
    }

    private fun shade(n: FloatArray): Int {
        val lum = max(0f, n[0] * light[0] + n[1] * light[1] + n[2] * light[2])
        val k = min(1f, .35f + .65f * lum)
        return Color.rgb((lo[0] + (hi[0] - lo[0]) * k).toInt(), (lo[1] + (hi[1] - lo[1]) * k).toInt(), (lo[2] + (hi[2] - lo[2]) * k).toInt())
    }

    private fun poly(canvas: Canvas, pts: List<FloatArray>, color: Int) {
        path.reset()
        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(p[0], p[1]) else path.lineTo(p[0], p[1]) }
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
        // The same colour as an edge rounds the corners.
        stroke.color = color
        stroke.strokeWidth = 2.2f
        canvas.drawPath(path, stroke)
    }

    private fun pt(x: Float, y: Float, z: Float) = floatArrayOf(px(x), py(y, z))

    override fun onDraw(canvas: Canvas) {
        val scale = min(width / VW, height / VH)
        canvas.save()
        canvas.translate((width - VW * scale) / 2f, (height - VH * scale) / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-VX, -VY)
        drawCase(canvas)
        canvas.restore()
    }

    private fun drawCase(canvas: Canvas) {
        val lidP = ease(clamp(t))
        val budP = ease(clamp((t * 750f - 330f) / 650f))
        val th = Math.toRadians(108.0).toFloat() * lidP
        val cth = cos(th)
        val sth = sin(th)

        // base: its top with the opening, then its front
        poly(canvas, listOf(pt(-W / 2, HB, -D / 2), pt(W / 2, HB, -D / 2), pt(W / 2, HB, D / 2), pt(-W / 2, HB, D / 2)), shade(floatArrayOf(0f, 1f, 0f)))
        poly(
            canvas,
            listOf(pt(-W / 2 + 6, HB, -D / 2 + 3.5f), pt(W / 2 - 6, HB, -D / 2 + 3.5f), pt(W / 2 - 6, HB, D / 2 - 3.5f), pt(-W / 2 + 6, HB, D / 2 - 3.5f)),
            if (night) 0xFF5D606B.toInt() else 0xFF7D808C.toInt(),
        )
        poly(canvas, listOf(pt(-W / 2, 0f, D / 2), pt(W / 2, 0f, D / 2), pt(W / 2, HB, D / 2), pt(-W / 2, HB, D / 2)), shade(floatArrayOf(0f, 0f, 1f)))

        // the case light turns green once the lid moves
        val led = pt(0f, HB * .55f, D / 2 + .1f)
        fill.color = if (lidP > .25f) 0xFF30D158.toInt() else if (night) 0xFF9A9AA6.toInt() else 0xFFB4B6BE.toInt()
        canvas.drawCircle(led[0], led[1], 1.1f, fill)

        // the lid, turned about the hinge on the back-top edge of the base
        fun lid(lx: Float, dy: Float, dz: Float) = pt(lx, HB + dy * cth + dz * sth, -D / 2 + (-dy * sth + dz * cth))
        class Face(val n: FloatArray, val v: List<FloatArray>, val inner: Boolean)
        val faces = listOf(
            Face(floatArrayOf(0f, 0f, 1f), listOf(floatArrayOf(-W / 2, 0f, D), floatArrayOf(W / 2, 0f, D), floatArrayOf(W / 2, HL, D), floatArrayOf(-W / 2, HL, D)), false),
            Face(floatArrayOf(0f, 1f, 0f), listOf(floatArrayOf(-W / 2, HL, 0f), floatArrayOf(W / 2, HL, 0f), floatArrayOf(W / 2, HL, D), floatArrayOf(-W / 2, HL, D)), false),
            Face(floatArrayOf(0f, -1f, 0f), listOf(floatArrayOf(-W / 2, 0f, 0f), floatArrayOf(W / 2, 0f, 0f), floatArrayOf(W / 2, 0f, D), floatArrayOf(-W / 2, 0f, D)), true),
            Face(floatArrayOf(0f, 0f, -1f), listOf(floatArrayOf(-W / 2, 0f, 0f), floatArrayOf(W / 2, 0f, 0f), floatArrayOf(W / 2, HL, 0f), floatArrayOf(-W / 2, HL, 0f)), false),
        )
        val drawLid = {
            for (f in faces) {
                val ny = f.n[1] * cth + f.n[2] * sth
                val nz = -f.n[1] * sth + f.n[2] * cth
                if (ny * sa + nz * ca > .001f) {
                    val color = if (f.inner) (if (night) 0xFFD7D9E0.toInt() else 0xFFB6BAC6.toInt()) else shade(floatArrayOf(0f, ny, nz))
                    poly(canvas, f.v.map { lid(it[0], it[1], it[2]) }, color)
                }
            }
        }

        // the earbuds rise from the opening
        val drawBuds = {
            for (bx in floatArrayOf(-8f, 8f)) {
                val h = 15f * budP
                if (h >= .6f) {
                    val sway = (if (bx < 0) -1f else 1f) * 1.6f * budP
                    val a = pt(bx, HB - 1f, 0f)
                    val b = pt(bx + sway, HB - 1f + h, 0f)
                    val body = if (night) 0xFFF4F4F7.toInt() else 0xFFFFFFFF.toInt()
                    val edge = if (night) 0x1A000000 else 0x4D000000
                    stroke.color = edge; stroke.strokeWidth = 3.6f
                    canvas.drawLine(a[0], a[1], b[0], b[1], stroke)
                    stroke.color = body; stroke.strokeWidth = 3f
                    canvas.drawLine(a[0], a[1], b[0], b[1], stroke)
                    fill.color = body
                    canvas.drawCircle(b[0], b[1] - 1.5f, 4.4f, fill)
                    stroke.color = edge; stroke.strokeWidth = .6f
                    canvas.drawCircle(b[0], b[1] - 1.5f, 4.4f, stroke)
                    fill.color = if (night) 0xFFC9C9D0.toInt() else 0xFFD9D9DF.toInt()
                    canvas.drawCircle(b[0] + 1.3f, b[1] - 1f, 1.3f, fill)
                }
            }
        }

        // an open lid stands behind the earbuds; a closed one covers them
        if (th > Math.toRadians(50.0).toFloat()) { drawLid(); drawBuds() } else { drawBuds(); drawLid() }

        if (th > .15f) {
            val h1 = pt(-8f, HB, -D / 2)
            val h2 = pt(8f, HB, -D / 2)
            stroke.color = if (night) 0xFF9AA0AB.toInt() else 0xFF8A909C.toInt()
            stroke.strokeWidth = 1.6f
            canvas.drawLine(h1[0], h1[1], h2[0], h2[1], stroke)
        }
    }

    private companion object {
        // Case size in drawing units, taller than wide-and-flat like the real one.
        const val W = 48f
        const val D = 20f
        const val HB = 26f
        const val HL = 12f
        // The part of the drawing that is shown.
        const val VX = 12f
        const val VY = 2f
        const val VW = 60f
        const val VH = 58f
    }
}
