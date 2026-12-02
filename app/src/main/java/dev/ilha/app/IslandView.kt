package dev.ilha.app

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.ilha.core.ActivityKind
import dev.ilha.core.Appearance
import dev.ilha.core.CallKind
import dev.ilha.core.Geometry
import dev.ilha.core.Placement

/**
 * The pill. It is the root of the overlay window and the window wraps it,
 * so the area around the pill never takes touches from the app underneath.
 */
class IslandView(context: Context, private val listener: Listener) : FrameLayout(context) {
    enum class Action { ANSWER, DECLINE, OPEN, PREVIOUS, PLAY_PAUSE, NEXT }

    interface Listener {
        fun onAction(action: Action)
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private val screenWidthDp = resources.displayMetrics.widthPixels / density

    private val pill = GradientDrawable().apply { setColor(Color.BLACK) }

    private val compactRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val expandedColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private var content: IslandContent? = null
    private var placement = Placement(89f, 20f, 7f, 0f)
    private var appearance = Appearance()
    private var expanded = false

    private var compactW = 165f
    private var compactH = 20f
    private var expandedW = 296f
    private var expandedH = 90f

    private var curW = 0f
    private var curH = 0f

    private val widthSpring = SpringAnimation(FloatValueHolder(0f)).setSpring(spring())
    private val heightSpring = SpringAnimation(FloatValueHolder(0f)).setSpring(spring())

    init {
        this.background = pill
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, pill.cornerRadius)
            }
        }
        addView(compactRow, LayoutParams(0, 0, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addView(expandedColumn, LayoutParams(0, 0, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        widthSpring.addUpdateListener { _, value, _ -> curW = dp(value); requestLayout() }
        heightSpring.addUpdateListener { _, value, _ ->
            curH = dp(value)
            updateCorners()
            requestLayout()
        }
        setOnClickListener { onBodyTap() }
    }

    /** Shows [next]. A pill already showing the same activity keeps its open or closed state. */
    fun bind(next: IslandContent, placement: Placement, appearance: Appearance, defaultExpanded: Boolean) {
        val same = content?.id == next.id
        content = next
        this.placement = placement
        this.appearance = appearance
        if (!same) expanded = defaultExpanded && next.kind != ActivityKind.GUIDE

        compactW = Geometry.compactWidth(placement, appearance.compactSideMarginDp)
        compactH = placement.cameraHeightDp
        expandedW = Geometry.expandedWidth(appearance.expandedWidthDp, screenWidthDp)
        expandedH = placement.cameraHeightDp + bodyHeight(next.kind)

        buildCompact(next)
        buildExpanded(next)
        applyLook(next)
        applyState(animate = same)
        if (!same && appearance.haptics && next.kind != ActivityKind.GUIDE) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun applyLook(c: IslandContent) {
        val guide = c.kind == ActivityKind.GUIDE
        val alpha = if (expanded) (appearance.opacityPercent * 255 / 100) else 255
        val colour = if (guide) 0xFF555555.toInt() else Color.BLACK
        pill.setColor(if (guide) colour else Color.argb(alpha, 0, 0, 0))
    }

    private fun applyState(animate: Boolean) {
        val w = if (expanded) expandedW else compactW
        val h = if (expanded) expandedH else compactH
        compactRow.animate().alpha(if (expanded) 0f else 1f).setDuration(160).start()
        if (expanded) {
            expandedColumn.visibility = VISIBLE
            expandedColumn.animate().alpha(1f).setStartDelay(60).setDuration(200).start()
        } else {
            // Hidden, not just transparent, so its buttons cannot take touches while the pill is small.
            expandedColumn.animate().alpha(0f).setStartDelay(0).setDuration(140)
                .withEndAction { if (!expanded) expandedColumn.visibility = INVISIBLE }.start()
        }
        if (animate && curW > 0f) {
            widthSpring.animateToFinalPosition(w)
            heightSpring.animateToFinalPosition(h)
        } else {
            widthSpring.cancel(); heightSpring.cancel()
            curW = dp(w); curH = dp(h)
            widthSpring.setStartValue(w); heightSpring.setStartValue(h)
            updateCorners()
            requestLayout()
        }
    }

    private fun updateCorners() {
        pill.cornerRadius = minOf(curH / 2f, dp(26f))
        invalidateOutline()
    }

    private fun onBodyTap() {
        val c = content ?: return
        if (c.kind == ActivityKind.GUIDE) return
        if (!expanded) {
            expanded = true
            applyLook(c)
            applyState(animate = true)
            if (appearance.haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (c.open != null) {
            listener.onAction(Action.OPEN)
        } else {
            expanded = false
            applyLook(c)
            applyState(animate = true)
        }
    }

    // ---- compact: [icon] [camera gap] [indicator]

    private fun buildCompact(c: IslandContent) {
        compactRow.removeAllViews()
        compactRow.layoutParams = (compactRow.layoutParams as LayoutParams).also { it.width = dp(compactW).toInt() }
        if (c.kind == ActivityKind.GUIDE) return
        val side = dp(appearance.compactSideMarginDp).toInt()
        val cam = dp(placement.cameraWidthDp).toInt()
        compactRow.addView(slot(leadingIcon(c, dp(16f).toInt()), side))
        compactRow.addView(View(context), LinearLayout.LayoutParams(cam, 1))
        compactRow.addView(slot(trailing(c), side))
    }

    private fun slot(child: View?, width: Int) = FrameLayout(context).also { f ->
        if (child != null) f.addView(child, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        f.layoutParams = LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.MATCH_PARENT)
    }

    private fun leadingIcon(c: IslandContent, size: Int): View? {
        val drawable: Drawable? = when (c.kind) {
            ActivityKind.CALL -> context.getDrawable(R.drawable.ic_call)?.mutate()?.also { it.setTint(GREEN) }
            ActivityKind.CHARGING -> context.getDrawable(android.R.drawable.ic_lock_idle_charging)?.mutate()?.also { it.setTint(GREEN) }
            ActivityKind.MESSAGE -> c.icon?.constantState?.newDrawable()?.mutate()?.also { it.setTint(Color.WHITE) }
            else -> c.icon?.constantState?.newDrawable()?.mutate()
        }
        return ImageView(context).apply {
            setImageDrawable(drawable)
            layoutParams = LayoutParams(size, size)
            if (c.kind == ActivityKind.MUSIC) {
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(4f))
                }
            }
        }
    }

    private fun trailing(c: IslandContent): View? = when {
        c.kind == ActivityKind.MUSIC -> EqualizerView(context).also { it.layoutParams = LayoutParams(dp(14f).toInt(), dp(12f).toInt()) }
        c.kind == ActivityKind.CALL -> View(context).apply {
            layoutParams = LayoutParams(dp(7f).toInt(), dp(7f).toInt())
            this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GREEN) }
        }
        c.trailing != null -> label(c.trailing, 11f, Color.WHITE)
        else -> null
    }

    // ---- expanded: space for the camera, then icon, texts and controls

    private fun buildExpanded(c: IslandContent) {
        expandedColumn.removeAllViews()
        expandedColumn.layoutParams = (expandedColumn.layoutParams as LayoutParams).also { it.width = dp(expandedW).toInt() }
        if (c.kind == ActivityKind.GUIDE) return
        val pad = dp(16f).toInt()
        expandedColumn.setPadding(pad, dp(placement.cameraHeightDp + 4f).toInt(), pad, dp(12f).toInt())

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = bigIcon(c)
        if (icon != null) row.addView(icon, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()).apply { marginEnd = dp(12f).toInt() })

        val scale = appearance.textScalePercent / 100f
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(c.title, 16f * scale, Color.WHITE, lines = 1, bold = true))
        if (!c.subtitle.isNullOrBlank()) {
            texts.addView(label(c.subtitle, 13f * scale, 0xFFB0B0B8.toInt(), lines = if (c.kind == ActivityKind.MESSAGE) 2 else 1))
        }
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        controls(c).forEach { row.addView(it) }
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun bigIcon(c: IslandContent): View? {
        val round = c.kind == ActivityKind.CALL || c.kind == ActivityKind.CHARGING
        val drawable: Drawable? = when (c.kind) {
            ActivityKind.CALL -> context.getDrawable(R.drawable.ic_call)?.mutate()
            ActivityKind.CHARGING -> context.getDrawable(android.R.drawable.ic_lock_idle_charging)?.mutate()
            ActivityKind.MESSAGE -> c.icon?.constantState?.newDrawable()?.mutate()?.also { it.setTint(Color.WHITE) }
            else -> c.icon?.constantState?.newDrawable()?.mutate()
        } ?: return null
        return ImageView(context).apply {
            setImageDrawable(drawable)
            scaleType = if (c.kind == ActivityKind.MUSIC) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.CENTER
            val tile = GradientDrawable().apply {
                cornerRadius = dp(if (round) 22f else 10f)
                setColor(
                    when (c.kind) {
                        ActivityKind.CALL, ActivityKind.CHARGING -> 0x3330D158
                        ActivityKind.MESSAGE -> 0xFF2C2C34.toInt()
                        else -> 0xFF2C2C34.toInt()
                    },
                )
            }
            this.background = tile
            if (c.kind == ActivityKind.MESSAGE) setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt())
            clipToOutline = true
            if (c.kind == ActivityKind.CALL || c.kind == ActivityKind.CHARGING) drawable.setTint(GREEN)
        }
    }

    private fun controls(c: IslandContent): List<View> {
        val out = mutableListOf<View>()
        c.call?.let { call ->
            out += circle(R.drawable.ic_call_end, RED, R.string.decline) { listener.onAction(Action.DECLINE) }
            if (call.kind == CallKind.INCOMING) out += circle(R.drawable.ic_call, GREEN, R.string.answer) { listener.onAction(Action.ANSWER) }
        }
        c.media?.let { m ->
            out += circle(android.R.drawable.ic_media_previous, 0, 0, 36f) { listener.onAction(Action.PREVIOUS) }
            out += circle(if (m.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, 0x33FFFFFF, 0, 40f) {
                listener.onAction(Action.PLAY_PAUSE)
            }
            out += circle(android.R.drawable.ic_media_next, 0, 0, 36f) { listener.onAction(Action.NEXT) }
        }
        return out
    }

    private fun circle(icon: Int, colour: Int, description: Int, size: Float = 44f, onClick: () -> Unit) =
        ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            scaleType = ImageView.ScaleType.CENTER
            if (colour != 0) this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colour) }
            if (description != 0) contentDescription = context.getString(description)
            layoutParams = LinearLayout.LayoutParams(dp(size).toInt(), dp(size).toInt()).apply { marginStart = dp(6f).toInt() }
            setOnClickListener { onClick() }
        }

    private fun label(text: CharSequence, size: Float, colour: Int, lines: Int = 1, bold: Boolean = false) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(colour)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun bodyHeight(kind: ActivityKind) = when (kind) {
        ActivityKind.MUSIC -> 76f
        ActivityKind.MESSAGE -> 72f
        ActivityKind.CALL -> 70f
        else -> 60f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = curW.toInt()
        val h = curH.toInt()
        // Each layer keeps its own final width, so text does not reflow while the pill grows.
        compactRow.measure(
            MeasureSpec.makeMeasureSpec(dp(compactW).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(compactH).toInt(), MeasureSpec.EXACTLY),
        )
        expandedColumn.measure(
            MeasureSpec.makeMeasureSpec(dp(expandedW).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(expandedH).toInt(), MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(w, h)
    }

    private fun spring() = SpringForce().setStiffness(350f).setDampingRatio(0.7f)

    private companion object {
        val GREEN = 0xFF30D158.toInt()
        val RED = 0xFFFF453A.toInt()
    }
}
