package dev.ilha.app

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import dev.ilha.core.CallKind

/**
 * The pill. It is the root of the overlay window and the window wraps it,
 * so the area around the pill never takes touches from the app underneath.
 */
class IslandView(context: Context, private val listener: Listener) : FrameLayout(context) {
    interface Listener {
        fun onAnswer()
        fun onDecline()
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val pill = GradientDrawable().apply { setColor(Color.BLACK) }

    private val title = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 15f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private val subtitle = TextView(context).apply {
        setTextColor(0xFFAAAAAA.toInt())
        textSize = 12f
        maxLines = 1
    }
    private val answerButton = roundButton(R.drawable.ic_call, 0xFF30D158.toInt()) { listener.onAnswer() }
    private val declineButton = roundButton(R.drawable.ic_call_end, 0xFFFF453A.toInt()) { listener.onDecline() }

    private var expanded = false
    private var canAnswer = false

    private val widthSpring = SpringAnimation(FloatValueHolder(COMPACT_W)).setSpring(spring())
    private val heightSpring = SpringAnimation(FloatValueHolder(COMPACT_H)).setSpring(spring())

    private var curW = dp(COMPACT_W)
    private var curH = dp(COMPACT_H)

    init {
        this.background = pill
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, pill.cornerRadius)
            }
        }

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(subtitle)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f).toInt(), 0, dp(10f).toInt(), 0)
            addView(texts, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(declineButton, buttonParams())
            addView(answerButton, buttonParams())
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        widthSpring.addUpdateListener { _, value, _ -> curW = dp(value); requestLayout() }
        heightSpring.addUpdateListener { _, value, _ ->
            curH = dp(value)
            pill.cornerRadius = minOf(curH / 2f, dp(CORNER))
            invalidateOutline()
            requestLayout()
        }

        // Tap on the pill toggles it, except the buttons which handle their own taps.
        setOnClickListener { setExpanded(!expanded, animate = true) }
        applySize(animate = false)
    }

    fun show(call: ActiveCall, startExpanded: Boolean) {
        title.text = call.caller
        subtitle.text = context.getString(
            if (call.kind == CallKind.INCOMING) R.string.call_incoming else R.string.call_ongoing,
        )
        canAnswer = call.kind == CallKind.INCOMING
        answerButton.visibility = if (canAnswer) VISIBLE else GONE
        setExpanded(startExpanded, animate = false)
    }

    fun setExpanded(value: Boolean, animate: Boolean) {
        expanded = value
        val buttonsAlpha = if (value) 1f else 0f
        listOf(answerButton, declineButton).forEach { b ->
            if (b === answerButton && !canAnswer) return@forEach
            b.visibility = if (value) VISIBLE else GONE
            b.alpha = buttonsAlpha
        }
        subtitle.visibility = if (value) VISIBLE else GONE
        applySize(animate)
    }

    private fun applySize(animate: Boolean) {
        val w = if (expanded) EXPANDED_W else COMPACT_W
        val h = if (expanded) EXPANDED_H else COMPACT_H
        if (animate) {
            widthSpring.animateToFinalPosition(w)
            heightSpring.animateToFinalPosition(h)
        } else {
            widthSpring.cancel(); heightSpring.cancel()
            curW = dp(w); curH = dp(h)
            widthSpring.setStartValue(w); heightSpring.setStartValue(h)
            pill.cornerRadius = minOf(curH / 2f, dp(CORNER))
            requestLayout()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = curW.toInt()
        val h = curH.toInt()
        measureChildren(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(w, h)
    }

    private fun buttonParams() = LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()).apply {
        marginStart = dp(8f).toInt()
    }

    private fun roundButton(icon: Int, color: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt())
        this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        contentDescription = context.getString(if (icon == R.drawable.ic_call) R.string.answer else R.string.decline)
        setOnClickListener { onClick() }
    }

    private fun spring() = SpringForce().setStiffness(400f).setDampingRatio(0.72f)

    private companion object {
        // Sizes in dp, tuned by eye. Change them here only.
        const val COMPACT_W = 190f
        const val COMPACT_H = 36f
        const val EXPANDED_W = 340f
        const val EXPANDED_H = 84f
        const val CORNER = 42f
    }
}
