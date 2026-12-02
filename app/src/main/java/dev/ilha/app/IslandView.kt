package dev.ilha.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.animation.OvershootInterpolator
import dev.ilha.core.MusicTimeline
import android.view.animation.AccelerateDecelerateInterpolator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextPaint
import android.text.TextWatcher
import android.text.Editable
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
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
import dev.ilha.core.ButtonKind
import dev.ilha.core.CallKind
import dev.ilha.core.Geometry
import dev.ilha.core.Placement

/**
 * The pill. It is the root of the overlay window and the window wraps it,
 * so the area around the pill never takes touches from the app underneath.
 *
 * It starts as the camera cut-out and grows sideways. Compact stays solid black so it blends with the
 * camera. Expanded turns to glass that follows the system theme, light or dark.
 */
class IslandView(context: Context, private val listener: Listener) : FrameLayout(context) {
    enum class Action { ANSWER, DECLINE, OPEN, PREVIOUS, PLAY_PAUSE, NEXT, OUTPUT }

    interface Listener {
        fun onAction(action: Action)
        /** The user swiped along the pill. [direction] is 1 for the next activity and -1 for the previous. */
        fun onSwipe(direction: Int)
        /** The user chose another place in the song, in milliseconds. */
        fun onSeek(positionMs: Long)
        /** Send [text] as the answer to the message on the pill. */
        fun onReply(text: String)
        /** One of the app's own buttons on the pill (Pause, Stop), by its place in the list. */
        fun onLiveButton(index: Int)
        /** The user began or stopped typing. The window must take focus for the keyboard to open. */
        fun onTypingChanged(active: Boolean)
        /** A key was pressed: the pill must not time out while the user is still typing. */
        fun onTypingActivity()
        fun onExpandedChanged(expanded: Boolean)
        /** The user closed an open message: it goes away at once, it does not wait on the pill. */
        fun onDismiss()
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private val screenWidthDp = resources.displayMetrics.widthPixels / density

    private val pill = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.BLACK, Color.BLACK),
    )
    private var glass = 0f
    private var glassAnimator: ValueAnimator? = null

    private val compactRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val expandedColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private var content: IslandContent? = null
    private var placement = Placement(89f, 20f, 7f, 0f)
    private var appearance = Appearance()
    private var night = true
    private var expanded = false

    private var compactW = 165f
    private var compactH = 20f
    private var expandedW = 296f
    private var expandedH = 90f

    private var curW = 0f
    private var curH = 0f
    private var leaving: Runnable? = null
    private var outAnimator: ValueAnimator? = null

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
        setOnClickListener { onTap() }
        setOnLongClickListener { onLongPress(); true }
    }

    /** Shows [next]. A pill already showing the same activity keeps its open or closed state. */
    fun bind(
        next: IslandContent, placement: Placement, appearance: Appearance, defaultExpanded: Boolean,
        swapDir: Int = 0, keepExpanded: Boolean = false,
    ) {
        val nightNow = isNight()
        val hadContent = content != null
        // The controller calls this every poll. Nothing to redo unless something changed.
        // A pill that was folding away and is wanted again must be redrawn: the fold left it small and see-through.
        val restore = needsRestore
        needsRestore = false
        if (!restore && content === next && this.placement == placement && this.appearance == appearance && night == nightNow) return

        val prev = content
        if (!restore && prev != null && prev !== next && this.placement == placement && this.appearance == appearance && night == nightNow &&
            onlySongStateChanged(prev, next)
        ) {
            content = next
            next.media?.let { applyMusicState(it, animate = true) }
            return
        }
        if (!restore && prev != null && prev !== next && this.placement == placement && this.appearance == appearance && night == nightNow &&
            onlyLiveTextChanged(prev, next)
        ) {
            content = next
            liveCompactText?.text = next.compact.orEmpty()
            liveSubtitle?.text = next.subtitle.orEmpty()
            next.progress?.let { liveProgress?.setProgress(it) }
            return
        }

        val same = content?.id == next.id
        if (typingActive && (!same || next.reply == null)) endTyping()
        // Another activity taking the pill that is already here: slide, do not start over from the camera.
        val swap = !same && swapDir != 0 && hadContent
        content = next
        this.placement = placement
        this.appearance = appearance
        night = nightNow
        if (!same) {
            cancelOut()
            expanded = if (swap && keepExpanded) expanded else defaultExpanded && next.kind != ActivityKind.GUIDE
        }

        val slot = slotWidthDp(next)
        compactW = placement.cameraWidthDp + 2 * CAMERA_GAP_DP + 2 * slot
        // The compact pill reaches past the camera, into the chin, so there is real room below the status
        // bar's own band for a finger to land. Icon and name centre in this full height, not just the camera's.
        compactH = placement.cameraHeightDp + appearance.chinDp
        expandedW = Geometry.expandedWidth(appearance.expandedWidthDp, screenWidthDp)
        expandedH = placement.cameraHeightDp + bodyHeight(next)

        buildCompact(next, slot)
        buildExpanded(next)
        applyState(animate = same || swap, entrance = !same && !swap)
        if (restore) { compactRow.animate().cancel(); compactRow.alpha = if (expanded) 0f else 1f }
        if (swap) slideIn(swapDir)
        if (!same) {
            listener.onExpandedChanged(expanded)
            if (appearance.haptics && next.kind != ActivityKind.GUIDE) haptic()
        }
    }

    /**
     * Folds the pill into the camera hole and fades it, then calls [onEnd].
     *
     * The springs are stopped for this. Their overshoot made the pill thinner than the camera before it
     * vanished, and a fixed timer then removed it while it was still visible: a black capsule that sat there
     * and popped out. Now the size follows one smooth curve to the real hole size and the pill fades at the end.
     */
    fun animateOut(onEnd: () -> Unit) {
        if (leaving != null) return
        endTyping()
        val r = Runnable { leaving = null; outAnimator = null; onEnd() }
        leaving = r
        widthSpring.cancel(); heightSpring.cancel()
        val hole = (minOf(placement.cameraWidthDp, placement.cameraHeightDp) - 4f).coerceAtLeast(8f)
        val w0 = curW; val h0 = curH
        val w1 = dp(hole); val h1 = dp(hole)
        compactRow.animate().alpha(0f).setStartDelay(0).setDuration(90).start()
        expandedColumn.animate().alpha(0f).setStartDelay(0).setDuration(90).start()
        animateGlass(0f)
        outAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = OUT_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { a ->
                val t = a.animatedFraction
                curW = w0 + (w1 - w0) * t
                curH = h0 + (h1 - h0) * t
                updateCorners()
                // The last part fades, so nothing is left sitting over the status bar.
                this@IslandView.alpha = if (t > 0.6f) 1f - (t - 0.6f) / 0.4f else 1f
                requestLayout()
            }
            start()
        }
        postDelayed(r, OUT_MS + 20)
    }

    private var needsRestore = false

    fun cancelOut() {
        if (leaving != null || outAnimator != null) needsRestore = true
        leaving?.let { removeCallbacks(it) }
        leaving = null
        outAnimator?.cancel()
        outAnimator = null
        alpha = 1f
        // The springs were stopped mid-way. Give them the size on screen now, or the next move would jump.
        widthSpring.setStartValue(curW / density)
        heightSpring.setStartValue(curH / density)
    }

    private fun isLive(kind: ActivityKind) =
        kind == ActivityKind.TIMER || kind == ActivityKind.TRANSFER || kind == ActivityKind.NAV || kind == ActivityKind.LIVE

    private fun accent(kind: ActivityKind): Int = when (kind) {
        ActivityKind.TIMER -> 0xFFFF9F0A.toInt()
        ActivityKind.TRANSFER -> 0xFF0A84FF.toInt()
        ActivityKind.NAV -> GREEN
        else -> 0xFFFFC24A.toInt()
    }

    private fun liveGlyph(c: IslandContent): Int = when (c.kind) {
        ActivityKind.TIMER -> R.drawable.ic_timer
        ActivityKind.TRANSFER -> if (c.upload) R.drawable.ic_upload else R.drawable.ic_download
        ActivityKind.NAV -> R.drawable.ic_nav
        else -> R.drawable.ic_bag
    }

    /** Only the numbers and words changed: update them in place, without rebuilding the pill. */
    private fun onlyLiveTextChanged(old: IslandContent, next: IslandContent) =
        isLive(next.kind) && old.kind == next.kind && old.id == next.id && old.title == next.title &&
            old.appIcon === next.appIcon && old.upload == next.upload &&
            old.buttons.map { it.kind } == next.buttons.map { it.kind } && (old.progress == null) == (next.progress == null)

    // Parts of a clock or a download that are updated in place.
    private var liveCompactText: TextView? = null
    private var liveSubtitle: TextView? = null
    private var liveProgress: ProgressLine? = null

    private fun slideIn(direction: Int) {
        val from = dp(26f) * direction
        for (layer in listOf(compactRow, expandedColumn)) {
            layer.translationX = from
            layer.animate().translationX(0f).setDuration(240).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    /** A small bounce that says "nothing more that way". */
    fun nudge(direction: Int) {
        for (layer in listOf(compactRow, expandedColumn)) {
            layer.animate().translationX(-direction * dp(6f)).setDuration(80)
                .withEndAction { layer.animate().translationX(0f).setDuration(160).start() }.start()
        }
    }

    private var downX = 0f
    private var downY = 0f
    private var swiped = false

    private fun isHorizontalSwipe(e: MotionEvent): Boolean {
        val dx = e.x - downX
        val dy = e.y - downY
        return Math.abs(dx) > dp(36f) && Math.abs(dx) > 1.5f * Math.abs(dy)
    }

    private fun isVerticalSwipe(e: MotionEvent): Boolean {
        val dx = e.x - downX
        val dy = e.y - downY
        return Math.abs(dy) > dp(24f) && Math.abs(dy) > 1.5f * Math.abs(dx)
    }

    // A swipe may start on a button, so the pill takes the gesture over once it is clearly sideways.
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) NotificationLog.addNote("toque na janela (x=${e.x.toInt()}, y=${e.y.toInt()}, tela ${width}x${height})")
        return super.dispatchTouchEvent(e)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false; NotificationLog.addNote("toque: a pílula recebeu (${content?.kind})") }
            MotionEvent.ACTION_MOVE -> if (!swiped && (isHorizontalSwipe(e) || isVerticalSwipe(e))) return true
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> { endTyping(); return false }
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (!swiped && isHorizontalSwipe(e)) {
                swiped = true
                // End the press, so it is neither a tap nor a long press.
                val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(cancel)
                cancel.recycle()
                listener.onSwipe(if (e.x < downX) 1 else -1)
                return true
            } else if (!swiped && isVerticalSwipe(e)) {
                swiped = true
                val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(cancel)
                cancel.recycle()
                NotificationLog.addNote("arrasto vertical")
                // Down opens the pill, up closes it, like pulling the island.
                val c = content
                if (c != null && c.kind != ActivityKind.GUIDE) {
                    val open = e.y > downY
                    if (open != expanded) { if (open) setExpanded(true) else closeOrDismiss() }
                }
                return true
            }
        }
        if (swiped) return true
        return super.onTouchEvent(e)
    }

    private fun isNight() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun haptic() { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    // ---- state

    private fun applyState(animate: Boolean, entrance: Boolean) {
        updateBreath()
        val w = if (expanded) expandedW else compactW
        val h = if (expanded) expandedH else compactH
        val guide = content?.kind == ActivityKind.GUIDE

        if (entrance) {
            // Start as the camera cut-out and grow sideways from it.
            curW = dp(placement.cameraWidthDp); curH = dp(placement.cameraHeightDp)
            widthSpring.cancel(); heightSpring.cancel()
            widthSpring.setStartValue(placement.cameraWidthDp); heightSpring.setStartValue(placement.cameraHeightDp)
            updateCorners(); requestLayout()
            widthSpring.animateToFinalPosition(w)
            heightSpring.animateToFinalPosition(h)
            compactRow.alpha = 0f
            compactRow.animate().alpha(if (expanded) 0f else 1f).setStartDelay(90).setDuration(180).start()
        } else if (animate && curW > 0f) {
            widthSpring.animateToFinalPosition(w)
            heightSpring.animateToFinalPosition(h)
            compactRow.animate().alpha(if (expanded) 0f else 1f).setStartDelay(0).setDuration(160).start()
        } else {
            widthSpring.cancel(); heightSpring.cancel()
            curW = dp(w); curH = dp(h)
            widthSpring.setStartValue(w); heightSpring.setStartValue(h)
            compactRow.alpha = if (expanded) 0f else 1f
            updateCorners(); requestLayout()
        }

        if (expanded) {
            expandedColumn.visibility = VISIBLE
            expandedColumn.animate().alpha(1f).setStartDelay(60).setDuration(200).start()
        } else {
            // Hidden, not just transparent, so its buttons cannot take touches while the pill is small.
            expandedColumn.animate().alpha(0f).setStartDelay(0).setDuration(140)
                .withEndAction { if (!expanded) expandedColumn.visibility = INVISIBLE }.start()
        }
        if (guide) setGlassNow(0f) else if (animate || entrance) animateGlass(if (expanded) 1f else 0f) else setGlassNow(if (expanded) 1f else 0f)
    }

    private fun updateCorners() {
        pill.cornerRadius = minOf(curH / 2f, dp(26f))
        invalidateOutline()
    }

    // ---- glass

    private fun animateGlass(target: Float) {
        glassAnimator?.cancel()
        glassAnimator = ValueAnimator.ofFloat(glass, target).apply {
            duration = 240
            addUpdateListener { setGlassNow(it.animatedValue as Float) }
            start()
        }
    }

    /** [f] is 0 for solid black (compact) and 1 for full glass (expanded). */
    private fun setGlassNow(f: Float) {
        glass = f
        if (content?.kind == ActivityKind.GUIDE) {
            pill.colors = intArrayOf(GUIDE_GREY, GUIDE_GREY)
            pill.setStroke(0, 0)
            return
        }
        val a = appearance.opacityPercent / 100f
        val top = if (night) argb(a * 0.95f, 58, 58, 68) else argb(a, 255, 255, 255)
        val bottom = if (night) argb(a * 0.80f, 18, 18, 24) else argb(a * 0.88f, 232, 232, 240)
        val ev = ArgbEvaluator()
        pill.colors = intArrayOf(ev.evaluate(f, Color.BLACK, top) as Int, ev.evaluate(f, Color.BLACK, bottom) as Int)
        // A thin bright edge is what makes it read as glass rather than a grey box.
        val edge = if (night) 0x55FFFFFF else 0x44000000
        pill.setStroke(dp(1f).toInt(), (ev.evaluate(f, 0x00000000, edge) as Int))
    }

    private fun argb(a: Float, r: Int, g: Int, b: Int) = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), r, g, b)

    private val textPrimary get() = if (night) Color.WHITE else 0xFF111114.toInt()
    private val textSecondary get() = if (night) 0xFFC4C4CC.toInt() else 0xFF55555E.toInt()
    private val tileColour get() = if (night) 0x33FFFFFF else 0x14000000

    // ---- touch

    private fun onTap() {
        val c = content ?: return
        NotificationLog.addNote("toque curto em ${c.kind}, aberta=$expanded")
        if (c.kind == ActivityKind.GUIDE) return
        // A message: a quick touch goes straight to the conversation. Holding opens the pill to answer.
        if (c.kind == ActivityKind.MESSAGE && c.open != null) { listener.onAction(Action.OPEN); return }
        // Everything else opens up first, and a second tap opens the app.
        if (!expanded) {
            setExpanded(true)
        } else if (c.open != null) {
            listener.onAction(Action.OPEN)
        } else {
            setExpanded(false)
        }
    }

    /** Opens or closes the pill from outside, for example when a call starts ringing. */
    fun requestExpanded(value: Boolean) {
        if (expanded != value && content?.kind != ActivityKind.GUIDE) setExpanded(value)
    }

    private fun onLongPress() {
        val c = content ?: return
        NotificationLog.addNote("toque longo em ${c.kind}, aberta=$expanded")
        if (c.kind == ActivityKind.GUIDE) return
        // Message: a long press goes straight to typing the reply.
        if (c.kind == ActivityKind.MESSAGE && c.reply != null) {
            if (!expanded) setExpanded(true)
            val f = replyField
            if (f != null) beginTyping(f)
            else postDelayed({ replyField?.let { beginTyping(it) } }, 350)
            return
        }
        // Music: a long press on the small pill plays or pauses, since a tap opens it.
        if (c.kind == ActivityKind.MUSIC && !expanded && c.media?.playPause != null) {
            if (appearance.haptics) haptic()
            listener.onAction(Action.PLAY_PAUSE)
            return
        }
        if (expanded) closeOrDismiss() else setExpanded(true)
    }

    /** Closing an open message ends it, all at once. Anything else folds back to the small pill. */
    private fun closeOrDismiss() {
        if (content?.kind == ActivityKind.MESSAGE) {
            NotificationLog.addNote("mensagem fechada: some de vez")
            endTyping()
            listener.onDismiss()
        } else setExpanded(false)
    }

    private fun setExpanded(value: Boolean) {
        NotificationLog.addNote("pílula ${if (value) "abrindo" else "fechando"}")
        if (!value) endTyping()
        expanded = value
        applyState(animate = true, entrance = false)
        listener.onExpandedChanged(value)
        if (appearance.haptics) haptic()
    }

    // ---- compact: [icon] [camera] [indicator]

    /** Side room in the compact pill. A message needs more, to fit the sender's name. */
    private fun slotWidthDp(c: IslandContent): Float {
        val base = appearance.compactSideMarginDp
        if (isLive(c.kind)) {
            // Sized for the widest text it can show, so a clock ticking over does not outgrow the pill.
            val sample = when (c.kind) { ActivityKind.TIMER -> "88:88:88"; ActivityKind.TRANSFER -> "100%"; ActivityKind.NAV -> "8,8 km"; else -> "88 min" }
            val p = TextPaint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics); isFakeBoldText = true }
            val w = maxOf(p.measureText(sample), p.measureText(c.compact.orEmpty())) / density
            return (w + 22f).coerceIn(base, slotLimit())
        }
        if (c.kind != ActivityKind.MESSAGE) return base
        val paint = TextPaint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics) }
        val nameDp = paint.measureText(c.title) / density
        // Both sides get the same room so the camera stays in the middle of the pill.
        val badge = if (c.count > 1) 20f else 0f
        // A long name is cut short with "…" rather than letting the pill run over the status bar's icons.
        return (nameDp + 20f + badge).coerceIn(base, slotLimit())
    }

    private fun slotLimit() = Geometry.compactSlotLimit(placement.cameraWidthDp + 2 * CAMERA_GAP_DP, appearance.compactMaxWidthDp, appearance.compactSideMarginDp)

    private fun buildCompact(c: IslandContent, slotDp: Float) {
        liveCompactText = null
        musicEq = null; musicPauseMark = null; musicArtSmall = null
        compactRow.removeAllViews()
        compactRow.layoutParams = (compactRow.layoutParams as LayoutParams).also { it.width = dp(compactW).toInt() }
        if (c.kind == ActivityKind.GUIDE) return
        val slot = dp(slotDp).toInt()
        // The camera zone is the hole plus a little room on each side. The icon and the text are centred in
        // their own sides, so neither is stuck against the hole and the pill stays balanced around the camera.
        val cam = dp(placement.cameraWidthDp + 2 * CAMERA_GAP_DP).toInt()
        compactRow.addView(slot(leadingIcon(c, dp(16f).toInt()), slot, Gravity.CENTER))
        compactRow.addView(View(context), LinearLayout.LayoutParams(cam, 1))
        compactRow.addView(slot(trailing(c, slot), slot, Gravity.CENTER))
    }

    private fun slot(child: View?, width: Int, gravity: Int) = FrameLayout(context).also { f ->
        if (child != null) {
            val lp = LayoutParams(child.layoutParams?.width ?: LayoutParams.WRAP_CONTENT, child.layoutParams?.height ?: LayoutParams.WRAP_CONTENT, gravity)
            lp.marginStart = dp(8f).toInt(); lp.marginEnd = dp(8f).toInt()
            f.addView(child, lp)
        }
        f.layoutParams = LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.MATCH_PARENT)
    }

    private fun appIcon(c: IslandContent): Drawable? = when (c.kind) {
        ActivityKind.CALL -> context.getDrawable(R.drawable.ic_call)?.mutate()?.also { it.setTint(GREEN) }
        ActivityKind.CHARGING -> context.getDrawable(android.R.drawable.ic_lock_idle_charging)?.mutate()?.also { it.setTint(GREEN) }
        ActivityKind.AUDIO -> context.getDrawable(audioIcon(c.audio?.type))?.mutate()
        ActivityKind.TIMER, ActivityKind.TRANSFER, ActivityKind.NAV, ActivityKind.LIVE ->
            if (c.appIcon != null) c.appIcon.constantState?.newDrawable()?.mutate() ?: c.appIcon
            else context.getDrawable(liveGlyph(c))?.mutate()?.also { it.setTint(accent(c.kind)) }
        // The app's own icon, as the phone shows it. Failing that, its small icon (a one-colour shape meant to be
        // tinted), and failing that a chat bubble.
        ActivityKind.MESSAGE -> if (c.appIcon != null) c.appIcon.constantState?.newDrawable()?.mutate() ?: c.appIcon
            else (c.icon?.constantState?.newDrawable() ?: context.getDrawable(android.R.drawable.sym_action_chat))
                ?.mutate()?.also { it.setTint(Color.WHITE) }
        else -> c.icon?.constantState?.newDrawable()?.mutate()
    }

    private fun roundOutline(radius: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
    }

    private fun audioIcon(type: AudioType?) = when (type) {
        AudioType.CAR, AudioType.CAR_OFF -> R.drawable.ic_car
        AudioType.BUDS_OFF -> R.drawable.ic_buds_off
        else -> R.drawable.ic_buds
    }

    /** The compact pill is always black, so the part of the ring still to come is always a light shade. */
    private fun stageRing(c: IslandContent, size: Int) =
        StageIconView(context, c.stage ?: 0, c.accent ?: 0xFFFFC24A.toInt(), 0x47FFFFFF).apply { layoutParams = LayoutParams(size, size) }

    private fun leadingIcon(c: IslandContent, size: Int): View = if (c.kind == ActivityKind.LIVE && c.stage != null) stageRing(c, dp(22f).toInt()) else ImageView(context).apply {
        setImageDrawable(appIcon(c))
        layoutParams = LayoutParams(size, size)
        if (c.kind == ActivityKind.MUSIC) { musicArtSmall = this; alpha = if (c.media?.playing != false) 1f else 0.55f }
        if (c.kind == ActivityKind.MUSIC || ((c.kind == ActivityKind.MESSAGE || isLive(c.kind)) && c.appIcon != null)) {
            clipToOutline = true
            outlineProvider = roundOutline(dp(4f))
        }
    }

    private fun trailing(c: IslandContent, slotPx: Int): View? = when {
        c.kind == ActivityKind.MUSIC -> FrameLayout(context).also { box ->
            box.layoutParams = LayoutParams(dp(14f).toInt(), dp(12f).toInt())
            val eq = EqualizerView(context)
            val pauseMark = ImageView(context).apply {
                setImageResource(R.drawable.ic_pause_small)
                setColorFilter(0xFFFFC24A.toInt(), PorterDuff.Mode.SRC_IN)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            box.addView(eq, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            box.addView(pauseMark, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            musicEq = eq; musicPauseMark = pauseMark
            val playing = c.media?.playing != false
            eq.visibility = if (playing) VISIBLE else GONE
            pauseMark.visibility = if (playing) GONE else VISIBLE
        }
        isLive(c.kind) -> label(c.compact.orEmpty(), 11f, Color.WHITE, bold = true).also { liveCompactText = it }
        c.kind == ActivityKind.CALL -> View(context).apply {
            layoutParams = LayoutParams(dp(7f).toInt(), dp(7f).toInt())
            this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GREEN) }
        }
        // The sender's name, small and plain, right of the camera.
        c.kind == ActivityKind.MESSAGE -> LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(slotPx - dp(16f).toInt(), LayoutParams.WRAP_CONTENT)
            val room = slotPx - dp(16f).toInt() - (if (c.count > 1) dp(26f).toInt() else 0)
            addView(label(c.title, 12f, Color.WHITE, bold = true).apply { maxWidth = room })
            if (c.count > 1) addView(
                TextView(context).apply {
                    text = c.count.toString()
                    textSize = 10f
                    setTextColor(0xFF1A1206.toInt())
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    minWidth = dp(14f).toInt()
                    setPadding(dp(4f).toInt(), 0, dp(4f).toInt(), 0)
                    this.background = GradientDrawable().apply { cornerRadius = dp(8f); setColor(0xFFFF7A59.toInt()) }
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(14f).toInt()).apply { marginStart = dp(5f).toInt() },
            )
        }
        c.kind == ActivityKind.AUDIO -> when (c.audio?.type) {
            AudioType.BUDS -> c.audio.level?.let { label("$it%", 11f, GREEN, bold = true) }
            AudioType.CAR -> label("Carro", 11f, Color.WHITE)
            else -> null
        }
        c.trailing != null -> label(c.trailing, 11f, if (c.kind == ActivityKind.CHARGING) GREEN else Color.WHITE, bold = c.kind == ActivityKind.CHARGING)
        else -> null
    }

    // ---- expanded: space for the camera, then icon, texts and controls

    private fun buildExpanded(c: IslandContent) {
        // A redraw while the user types must not eat what they typed.
        val keepText = if (typingActive) replyField?.text?.toString() else null
        replyField = null
        liveSubtitle = null
        liveProgress = null
        musicBreath?.cancel(); musicBreath = null
        musicArt = null; musicProgress = null; musicIcoPause = null; musicIcoPlay = null
        expandedColumn.removeAllViews()
        expandedColumn.layoutParams = (expandedColumn.layoutParams as LayoutParams).also { it.width = dp(expandedW).toInt() }
        if (c.kind == ActivityKind.GUIDE) return
        val pad = dp(16f).toInt()
        expandedColumn.setPadding(pad, dp(placement.cameraHeightDp + 4f).toInt(), pad, dp(12f).toInt())

        if (c.kind == ActivityKind.CHARGING) { buildCharging(c); return }
        if (c.kind == ActivityKind.LIVE && c.stage != null) { buildDelivery(c); return }
        if (hasCaseScene(c)) { buildCaseScene(c); return }
        if (c.kind == ActivityKind.MUSIC && c.media != null) { buildMusic(c); return }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bigIcon(c)?.let { row.addView(it, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()).apply { marginEnd = dp(12f).toInt() }) }

        val scale = appearance.textScalePercent / 100f
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(if (c.sent != null) context.getString(R.string.reply_sent) else c.title, 16f * scale, textPrimary, bold = true))
        val sub = if (c.sent != null) c.sent else c.subtitle
        if (!sub.isNullOrBlank() || isLive(c.kind)) {
            texts.addView(label(sub.orEmpty(), 13f * scale, textSecondary, lines = if (c.kind == ActivityKind.MESSAGE) 2 else 1).also {
                if (isLive(c.kind)) liveSubtitle = it
            })
        }
        c.progress?.let { p ->
            val bar = ProgressLine(context, tileColour, accent(c.kind)).also { it.setProgress(p); liveProgress = it }
            texts.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4f).toInt()).apply { topMargin = dp(6f).toInt() })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        controls(c).forEach { row.addView(it) }
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // The last few messages of the conversation, the newest in full colour.
        if (c.kind == ActivityKind.MESSAGE && c.sent == null && c.history.size > 1) {
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            c.history.forEachIndexed { i, line ->
                list.addView(
                    label(line, 12f, if (i == c.history.lastIndex) textPrimary else textSecondary).apply { gravity = Gravity.CENTER_VERTICAL },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(17f).toInt()),
                )
            }
            expandedColumn.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })
        }
        if (c.reply != null && c.sent == null) addReplyUi(c.reply, keepText)

        // Music has four buttons, too many to share a row with the title. They get a row of their own.
        c.media?.let { m ->
            val transport = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            transport.addView(circle(android.R.drawable.ic_media_previous, 0, textPrimary, 0, 40f) { listener.onAction(Action.PREVIOUS) })
            transport.addView(circle(
                if (m.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                tileColour, textPrimary, 0, 40f,
            ) { listener.onAction(Action.PLAY_PAUSE) })
            transport.addView(circle(android.R.drawable.ic_media_next, 0, textPrimary, 0, 40f) { listener.onAction(Action.NEXT) })
            expandedColumn.addView(transport, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })
        }
    }

    // ---- music: cover, progress bar, controls, and what happens when it pauses

    private var musicEq: View? = null
    private var musicPauseMark: ImageView? = null
    private var musicArtSmall: ImageView? = null
    private var musicArt: ImageView? = null
    private var musicProgress: MusicProgressView? = null
    private var musicIcoPause: ImageView? = null
    private var musicIcoPlay: ImageView? = null
    private var musicBreath: ValueAnimator? = null

    /** Same song, same cover: only play or pause, or the position, changed. Nothing needs to be rebuilt. */
    private fun onlySongStateChanged(old: IslandContent, next: IslandContent) =
        next.kind == ActivityKind.MUSIC && old.kind == ActivityKind.MUSIC && old.id == next.id &&
            old.media != null && next.media != null && old.title == next.title && old.subtitle == next.subtitle &&
            old.artKey == next.artKey && musicArt != null

    private fun buildMusic(c: IslandContent) {
        val m = c.media ?: return
        val accent = c.accent ?: 0xFFFF7A59.toInt()
        val scale = appearance.textScalePercent / 100f

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val art = ImageView(context).apply {
            setImageDrawable(c.icon?.constantState?.newDrawable()?.mutate() ?: c.appIcon?.constantState?.newDrawable()?.mutate())
            scaleType = ImageView.ScaleType.CENTER_CROP
            this.background = GradientDrawable().apply { cornerRadius = dp(10f); setColor(tileColour) }
            clipToOutline = true
            outlineProvider = roundOutline(dp(10f))
        }
        musicArt = art
        row.addView(art, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()).apply { marginEnd = dp(12f).toInt() })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(c.title, 16f * scale, textPrimary, bold = true))
        if (!c.subtitle.isNullOrBlank()) texts.addView(label(c.subtitle, 13f * scale, textSecondary))
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(circle(android.R.drawable.stat_sys_speakerphone, 0, textSecondary, R.string.output, 36f) { listener.onAction(Action.OUTPUT) })
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val elapsed = label("0:00", 10f, textSecondary)
        val remaining = label("-0:00", 10f, textSecondary)
        val bar = MusicProgressView(context, accent, tileColour).apply {
            media = m
            onSeek = { fraction -> if (m.durationMs > 0) listener.onSeek((fraction * m.durationMs).toLong()) }
            onTime = { pos, total ->
                elapsed.text = MusicTimeline.clock(pos)
                remaining.text = if (total > 0) "-" + MusicTimeline.clock(total - pos) else ""
            }
        }
        musicProgress = bar
        expandedColumn.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16f).toInt()).apply { topMargin = dp(8f).toInt() })
        val times = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        times.addView(elapsed, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(remaining)
        expandedColumn.addView(times, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // previous, play or pause (the two marks swap with a turn), next
        val transport = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        transport.addView(circle(android.R.drawable.ic_media_previous, 0, textPrimary, 0, 40f) { listener.onAction(Action.PREVIOUS) })
        val pp = FrameLayout(context).apply {
            this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tileColour) }
            setOnClickListener { listener.onAction(Action.PLAY_PAUSE) }
        }
        val pause = ImageView(context).apply { setImageResource(android.R.drawable.ic_media_pause); setColorFilter(textPrimary, PorterDuff.Mode.SRC_IN); scaleType = ImageView.ScaleType.CENTER }
        val play = ImageView(context).apply { setImageResource(android.R.drawable.ic_media_play); setColorFilter(textPrimary, PorterDuff.Mode.SRC_IN); scaleType = ImageView.ScaleType.CENTER }
        pp.addView(pause, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pp.addView(play, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        musicIcoPause = pause; musicIcoPlay = play
        transport.addView(pp, LinearLayout.LayoutParams(dp(46f).toInt(), dp(46f).toInt()).apply { marginStart = dp(14f).toInt(); marginEnd = dp(14f).toInt() })
        transport.addView(circle(android.R.drawable.ic_media_next, 0, textPrimary, 0, 40f) { listener.onAction(Action.NEXT) })
        expandedColumn.addView(transport, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f).toInt() })

        applyMusicState(m, animate = false)
    }

    /** Play and pause: the mark turns, the cover shrinks and dims, the breathing stops. Everything eases. */
    private fun applyMusicState(m: MediaInfo, animate: Boolean) {
        val playing = m.playing
        val ms = if (animate) 320L else 0L
        musicProgress?.media = m
        musicEq?.visibility = if (playing) VISIBLE else GONE
        musicPauseMark?.visibility = if (playing) GONE else VISIBLE
        musicArtSmall?.animate()?.alpha(if (playing) 1f else 0.55f)?.setDuration(ms)?.start()
        musicIcoPause?.animate()?.alpha(if (playing) 1f else 0f)?.scaleX(if (playing) 1f else .3f)?.scaleY(if (playing) 1f else .3f)
            ?.rotation(if (playing) 0f else 60f)?.setDuration(ms)?.setInterpolator(OvershootInterpolator(1.6f))?.start()
        musicIcoPlay?.animate()?.alpha(if (playing) 0f else 1f)?.scaleX(if (playing) .3f else 1f)?.scaleY(if (playing) .3f else 1f)
            ?.rotation(if (playing) -60f else 0f)?.setDuration(ms)?.setInterpolator(OvershootInterpolator(1.6f))?.start()
        musicArt?.animate()?.alpha(if (playing) 1f else 0.78f)?.setDuration(ms)?.start()
        updateBreath()
    }

    /** The cover breathes while the song plays and the pill is open. Paused, it settles smaller. */
    private fun updateBreath() {
        val art = musicArt ?: return
        val playing = content?.media?.playing == true
        if (playing && expanded) {
            if (musicBreath?.isRunning == true) return
            musicBreath = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { v -> val s = 1f + 0.05f * (v.animatedValue as Float); art.scaleX = s; art.scaleY = s }
                start()
            }
        } else {
            musicBreath?.cancel()
            musicBreath = null
            val rest = if (playing) 1f else 0.9f
            art.animate().scaleX(rest).scaleY(rest).setDuration(300).setInterpolator(OvershootInterpolator(1.6f)).start()
        }
    }

    // ---- replying from the pill

    private var replyField: EditText? = null
    private var typingActive = false

    private fun addReplyUi(reply: ReplyInfo, keepText: String?) {
        if (reply.replies.isNotEmpty()) {
            val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            reply.replies.forEachIndexed { i, text ->
                chips.addView(
                    TextView(context).apply {
                        this.text = text
                        textSize = 11f
                        setTextColor(textPrimary)
                        setTypeface(typeface, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(6f).toInt(), dp(7f).toInt(), dp(6f).toInt(), dp(7f).toInt())
                        this.background = GradientDrawable().apply { cornerRadius = dp(14f); setColor(tileColour) }
                        setOnClickListener { listener.onReply(text) }
                    },
                    // Longer answers get more room, so none of them is cut.
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, text.length.coerceAtLeast(4).toFloat())
                        .apply { if (i > 0) marginStart = dp(6f).toInt() },
                )
            }
            expandedColumn.addView(chips, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10f).toInt() })
        }
        if (!reply.typed) return

        val field = EditText(context).apply {
            hint = context.getString(R.string.reply_hint)
            textSize = 12f
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            filters = arrayOf(InputFilter.LengthFilter(500))
            this.background = GradientDrawable().apply { cornerRadius = dp(17f); setColor(tileColour) }
            setPadding(dp(12f).toInt(), 0, dp(12f).toInt(), 0)
            // The window cannot take the keyboard until it is allowed to take focus.
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) beginTyping(this); false }
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { sendTyped(); true } else false
            }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = listener.onTypingActivity()
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
        }
        replyField = field
        if (keepText != null) { field.setText(keepText); field.setSelection(keepText.length); post { field.requestFocus() } }

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(field, LinearLayout.LayoutParams(0, dp(34f).toInt(), 1f))
        row.addView(
            circle(R.drawable.ic_send, 0xFF0A84FF.toInt(), Color.WHITE, R.string.send, 32f) { sendTyped() },
            LinearLayout.LayoutParams(dp(32f).toInt(), dp(32f).toInt()).apply { marginStart = dp(6f).toInt() },
        )
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8f).toInt() })
    }

    private fun sendTyped() {
        val text = replyField?.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) listener.onReply(text)
    }

    private fun beginTyping(field: EditText) {
        if (typingActive) return
        typingActive = true
        listener.onTypingChanged(true)
        val imm = context.getSystemService(InputMethodManager::class.java)
        // The window needs a moment to become focusable before the keyboard can attach to it.
        postDelayed({ field.requestFocus(); imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 120)
        postDelayed({ if (typingActive) imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 450)
    }

    /** Closes the keyboard and gives the window back, so the app underneath works normally again. */
    fun endTyping() {
        if (!typingActive) return
        typingActive = false
        replyField?.clearFocus()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        listener.onTypingChanged(false)
    }

    /** The earbuds scene needs at least one battery figure from the AirPods' own signal. */
    private fun hasCaseScene(c: IslandContent): Boolean {
        val a = c.audio ?: return false
        return c.kind == ActivityKind.AUDIO && a.type == AudioType.BUDS && (a.left != null || a.right != null || a.caseLevel != null)
    }

    private fun fadeIn(v: View, delayMs: Long) {
        v.alpha = 0f
        v.animate().alpha(1f).setStartDelay(delayMs).setDuration(450).start()
    }

    /** The case opens at the left; the batteries of the two earbuds and the case fill in at the right. */
    private fun buildCaseScene(c: IslandContent) {
        val a = c.audio ?: return
        val title = label(c.title, 15f, textPrimary, bold = true).apply { gravity = Gravity.CENTER_HORIZONTAL }
        fadeIn(title, 300)
        expandedColumn.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(CaseView(context, night), LinearLayout.LayoutParams(dp(76f).toInt(), dp(74f).toInt()))
        val rings = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        listOf("Esq." to a.left, "Dir." to a.right, "Estojo" to a.caseLevel).forEach { (name, level) ->
            if (level == null) return@forEach
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(RingView(context, level, tileColour, textPrimary, animateDelay = 1050), LinearLayout.LayoutParams(dp(38f).toInt(), dp(38f).toInt()))
                addView(label(name, 10f, textSecondary).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
            fadeIn(cell, 1100)
            rings.addView(cell, LinearLayout.LayoutParams(dp(54f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        row.addView(rings, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f).toInt() })
    }

    /** An order: the ring and its step on the left, what it says in the middle, when it arrives on the right. */
    private fun buildDelivery(c: IslandContent) {
        val scale = appearance.textScalePercent / 100f
        val ring = StageIconView(context, c.stage ?: 0, c.accent ?: 0xFFFFC24A.toInt(), if (night) 0x38FFFFFF else 0x24000000)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(ring, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()).apply { marginEnd = dp(10f).toInt() })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(c.title, 14f * scale, textPrimary, bold = true))
        if (!c.subtitle.isNullOrBlank()) texts.addView(label(c.subtitle, 12f * scale, textSecondary))
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (c.etaValue != null) {
            val eta = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
            c.etaLabel?.let { eta.addView(label(it, 10f, textSecondary)) }
            eta.addView(label(c.etaValue, 19f, textPrimary, bold = true))
            row.addView(eta, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f).toInt() })
        }
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
    }

    /** "Carregando" over a big percentage on the left; the battery filling on the right. */
    private fun buildCharging(c: IslandContent) {
        val level = c.level ?: 0
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f).toInt(), 0, dp(4f).toInt(), 0)
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(c.title, 12f, textSecondary))
        texts.addView(label("$level%", 34f, textPrimary, bold = true))
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(BatteryView(context, level, textSecondary), LinearLayout.LayoutParams(dp(64f).toInt(), dp(32f).toInt()))
        expandedColumn.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun bigIcon(c: IslandContent): View? {
        if (isLive(c.kind)) {
            if (c.appIcon != null) {
                return ImageView(context).apply {
                    setImageDrawable(c.appIcon.constantState?.newDrawable()?.mutate() ?: c.appIcon)
                    scaleType = ImageView.ScaleType.FIT_XY
                    clipToOutline = true
                    outlineProvider = roundOutline(dp(10f))
                }
            }
            val glyph = context.getDrawable(liveGlyph(c))?.mutate()?.also { it.setTint(accent(c.kind)) } ?: return null
            return ImageView(context).apply {
                setImageDrawable(glyph)
                scaleType = ImageView.ScaleType.CENTER
                this.background = GradientDrawable().apply { cornerRadius = dp(22f); setColor((accent(c.kind) and 0x00FFFFFF) or 0x33000000) }
            }
        }
        if (c.sent != null) {
            return ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(GREEN, PorterDuff.Mode.SRC_IN)
                scaleType = ImageView.ScaleType.CENTER
                this.background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(0x3330D158) }
            }
        }
        if (c.kind == ActivityKind.MESSAGE && c.appIcon != null) {
            return ImageView(context).apply {
                setImageDrawable(c.appIcon.constantState?.newDrawable()?.mutate() ?: c.appIcon)
                scaleType = ImageView.ScaleType.FIT_XY
                clipToOutline = true
                outlineProvider = roundOutline(dp(10f))
            }
        }
        val round = c.kind == ActivityKind.CALL || c.kind == ActivityKind.CHARGING || c.kind == ActivityKind.AUDIO
        val drawable: Drawable = when (c.kind) {
            ActivityKind.CALL, ActivityKind.CHARGING -> appIcon(c)
            ActivityKind.AUDIO -> appIcon(c)?.also {
                val off = c.audio?.type == AudioType.BUDS_OFF || c.audio?.type == AudioType.CAR_OFF
                it.setTint(if (off) textSecondary else textPrimary)
            }
            // The glass is light in the light theme, so the app's mark is drawn dark there.
            ActivityKind.MESSAGE -> appIcon(c)?.also { it.setTint(textPrimary) }
            else -> appIcon(c)
        } ?: return null
        return ImageView(context).apply {
            setImageDrawable(drawable)
            scaleType = if (c.kind == ActivityKind.MUSIC) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.CENTER
            this.background = GradientDrawable().apply {
                cornerRadius = dp(if (round) 22f else 10f)
                setColor(if (c.kind == ActivityKind.CALL || c.kind == ActivityKind.CHARGING) 0x3330D158 else tileColour)
            }
            if (c.kind == ActivityKind.MESSAGE) setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt())
            clipToOutline = true
        }
    }

    private fun controls(c: IslandContent): List<View> {
        val out = mutableListOf<View>()
        c.call?.let { call ->
            out += circle(R.drawable.ic_call_end, RED, Color.WHITE, R.string.decline) { listener.onAction(Action.DECLINE) }
            if (call.kind == CallKind.INCOMING) out += circle(R.drawable.ic_call, GREEN, Color.WHITE, R.string.answer) { listener.onAction(Action.ANSWER) }
        }
        c.audio?.let { a ->
            val level = a.level
            if (a.type == AudioType.BUDS && level != null) {
                out += RingView(context, level, tileColour, textPrimary).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(40f).toInt(), dp(40f).toInt()).apply { marginStart = dp(6f).toInt() }
                }
            }
        }
        // The app's own Pause and Stop. Buttons it labels some other way are left out: they could be anything.
        c.buttons.forEachIndexed { i, b ->
            when (b.kind) {
                ButtonKind.PAUSE -> out += circle(android.R.drawable.ic_media_pause, tileColour, textPrimary, R.string.pause, 40f) { listener.onLiveButton(i) }
                ButtonKind.RESUME -> out += circle(android.R.drawable.ic_media_play, tileColour, textPrimary, R.string.resume, 40f) { listener.onLiveButton(i) }
                ButtonKind.STOP -> out += circle(R.drawable.ic_stop, RED, Color.WHITE, R.string.stop, 40f) { listener.onLiveButton(i) }
                ButtonKind.OTHER -> Unit
            }
        }
        // The transport row (previous, play, next) is built in buildExpanded. Only the output button shares the title row.
        if (c.media != null) {
            out += circle(android.R.drawable.stat_sys_speakerphone, 0, textSecondary, R.string.output, 36f) { listener.onAction(Action.OUTPUT) }
        }
        return out
    }

    private fun circle(icon: Int, fill: Int, tint: Int, description: Int, size: Float = 44f, onClick: () -> Unit) =
        ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(tint, PorterDuff.Mode.SRC_IN)
            scaleType = ImageView.ScaleType.CENTER
            if (fill != 0) this.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
            if (description != 0) contentDescription = context.getString(description)
            layoutParams = LinearLayout.LayoutParams(dp(size).toInt(), dp(size).toInt()).apply { marginStart = dp(4f).toInt() }
            setOnClickListener { onClick() }
        }

    private fun label(text: CharSequence, size: Float, colour: Int, lines: Int = 1, bold: Boolean = false) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(colour)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun bodyHeight(c: IslandContent): Float = when (c.kind) {
        ActivityKind.MUSIC -> 140f
        ActivityKind.MESSAGE -> {
            val r = c.reply?.takeIf { c.sent == null }
            // The ready-made answers add a row, and the typing field adds another. The history adds a line each.
            72f + (if (r != null && r.replies.isNotEmpty()) 36f else 0f) + (if (r != null && r.typed) 44f else 0f) +
                (if (c.sent == null && c.history.size > 1) 8f + 17f * c.history.size else 0f)
        }
        ActivityKind.CALL -> 70f
        ActivityKind.CHARGING -> 74f
        ActivityKind.AUDIO -> if (hasCaseScene(c)) 138f else 60f
        ActivityKind.LIVE -> if (c.stage != null) 76f else if (c.progress != null) 76f else 60f
        ActivityKind.TRANSFER -> if (c.progress != null) 76f else 60f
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
        val GUIDE_GREY = 0xFF555555.toInt()
        const val OUT_MS = 300L
        /** Room between the camera hole and the icon on one side and the text on the other. */
        const val CAMERA_GAP_DP = 6f
    }
}
