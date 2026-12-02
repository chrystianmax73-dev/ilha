package dev.ilha.core

/** Camera cut-out as reported by the system, in dp from the top-left of the screen. */
data class CutoutDp(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
}

/** Hand-set values for phones where the cut-out is not reported or the user wants a different look. */
data class Calibration(
    val widthDp: Float = 89f,
    val heightDp: Float = 20f,
    val topDp: Float = 7f,
    val offsetXDp: Float = 3f,
    val autoAlign: Boolean = true,
)

/** Everything about how the pill looks, other than what it shows. */
data class Appearance(
    val calibration: Calibration = Calibration(),
    val expandedWidthDp: Float = 296f,
    /** Extra space on each side of the camera in the compact pill, for the icon and the indicator. */
    val compactSideMarginDp: Float = 38f,
    /**
     * The widest the compact pill may get, camera included. Past this it would run over the status bar's
     * own icons (mute, Wi-Fi, signal), so a long name is cut short instead of making the pill wider.
     */
    val compactMaxWidthDp: Float = 160f,
    /**
     * Extra height the compact pill reaches below the camera, past the status bar's own touch band.
     * The system's status bar window sits above ours and takes touches in its band regardless of what
     * we draw there; this is the only part of the compact pill a finger can actually reach.
     */
    val chinDp: Float = 22f,
    val opacityPercent: Int = 85,
    val screenTimeSeconds: Int = 10,
    val textScalePercent: Int = 100,
    val haptics: Boolean = true,
)

/** Where the pill sits and how big its camera part is, in dp. */
data class Placement(
    val cameraWidthDp: Float,
    val cameraHeightDp: Float,
    val topDp: Float,
    /** Horizontal shift from the screen centre. Positive moves right. */
    val offsetXDp: Float,
)

object Geometry {
    /** How far past the camera the pill reaches when it hugs it. */
    private const val HUG_DP = 2f

    fun placement(calibration: Calibration, cutout: CutoutDp?, screenWidthDp: Float): Placement =
        if (calibration.autoAlign && cutout != null && cutout.width > 0f && cutout.height > 0f) {
            Placement(
                cameraWidthDp = cutout.width + 2 * HUG_DP,
                cameraHeightDp = cutout.height + 2 * HUG_DP,
                topDp = (cutout.top - HUG_DP).coerceAtLeast(0f),
                offsetXDp = cutout.centerX - screenWidthDp / 2f,
            )
        } else {
            Placement(calibration.widthDp, calibration.heightDp, calibration.topDp, calibration.offsetXDp)
        }

    /** Keeps the expanded pill inside the screen, with a small gap each side. */
    fun expandedWidth(wanted: Float, screenWidthDp: Float): Float =
        wanted.coerceIn(MIN_EXPANDED_DP, (screenWidthDp - 16f).coerceAtLeast(MIN_EXPANDED_DP))

    /** How much room each side of the camera may have in the compact pill. Never less than [minSlotDp]. */
    fun compactSlotLimit(cameraWidthDp: Float, maxWidthDp: Float, minSlotDp: Float): Float =
        ((maxWidthDp - cameraWidthDp) / 2f).coerceAtLeast(minSlotDp)

    fun compactWidth(placement: Placement, sideMarginDp: Float): Float =
        placement.cameraWidthDp + 2 * sideMarginDp

    private const val MIN_EXPANDED_DP = 200f
}
