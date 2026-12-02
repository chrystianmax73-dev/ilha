package dev.ilha.core

enum class Orientation { PORTRAIT, LANDSCAPE }

/** What the phone is doing right now, as far as the island cares. */
data class ScreenContext(
    val orientation: Orientation,
    /** Package of the app on screen, or null when unknown (no usage access). */
    val foregroundPackage: String?,
    val screenOn: Boolean = true,
)

data class VisibilitySettings(
    /** Hide while the screen is landscape, which is how video and games run. */
    val hideInLandscape: Boolean = true,
    /** Hide over banking apps. */
    val hideOverBanks: Boolean = true,
    /** Extra package names the user wants hidden over. */
    val extraHiddenPackages: Set<String> = emptySet(),
)

/**
 * Decides whether the island window may exist at all.
 *
 * "Hidden" means the window is removed from the WindowManager, not made invisible.
 * A banking app that looks for overlays then finds none.
 */
object VisibilityPolicy {
    fun shouldShow(context: ScreenContext, settings: VisibilitySettings): Boolean {
        if (!context.screenOn) return false
        if (settings.hideInLandscape && context.orientation == Orientation.LANDSCAPE) return false
        val pkg = context.foregroundPackage
        if (pkg != null) {
            if (pkg in settings.extraHiddenPackages) return false
            if (settings.hideOverBanks && HiddenApps.isBank(pkg)) return false
        }
        return true
    }
}
