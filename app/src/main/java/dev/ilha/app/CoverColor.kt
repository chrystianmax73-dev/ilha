package dev.ilha.app

import android.graphics.Bitmap
import android.graphics.Color

/** Picks a vivid colour from an album cover, to tint the progress bar. */
object CoverColor {
    /**
     * The colour that most of the cover's colourful pixels share, made bright enough to show on a dark pill.
     * Null for a cover with no colour in it (black, white or grey).
     */
    fun of(source: Bitmap): Int? {
        val small = runCatching { Bitmap.createScaledBitmap(source, 24, 24, true) }.getOrNull() ?: return null
        val weight = FloatArray(BUCKETS)
        val sum = Array(BUCKETS) { FloatArray(3) }
        val hsv = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            Color.colorToHSV(p, hsv)
            // Grey, white and near-black pixels carry no colour.
            if (hsv[1] < .25f || hsv[2] < .25f) continue
            val bucket = (hsv[0] / 360f * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
            val w = hsv[1] * hsv[2]
            weight[bucket] += w
            sum[bucket][0] += Color.red(p) * w
            sum[bucket][1] += Color.green(p) * w
            sum[bucket][2] += Color.blue(p) * w
        }
        val best = weight.indices.maxByOrNull { weight[it] } ?: return null
        if (weight[best] <= 0f) return null
        val avg = Color.rgb((sum[best][0] / weight[best]).toInt(), (sum[best][1] / weight[best]).toInt(), (sum[best][2] / weight[best]).toInt())
        // Lift it: a dull colour on a black pill looks like dirt.
        Color.colorToHSV(avg, hsv)
        hsv[1] = hsv[1].coerceAtLeast(.55f)
        hsv[2] = hsv[2].coerceAtLeast(.85f)
        return Color.HSVToColor(hsv)
    }

    private const val BUCKETS = 12
}
