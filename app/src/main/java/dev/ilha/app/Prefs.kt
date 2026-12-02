package dev.ilha.app

import android.content.Context
import dev.ilha.core.Appearance
import dev.ilha.core.Calibration
import dev.ilha.core.HiddenApps
import dev.ilha.core.NotifSettings
import dev.ilha.core.VisibilitySettings

/** Settings kept on the phone only. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ilha", Context.MODE_PRIVATE)

    private fun bool(key: String, default: Boolean) = sp.getBoolean(key, default)
    private fun put(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    private fun int(key: String, default: Int) = sp.getInt(key, default)
    private fun put(key: String, v: Int) = sp.edit().putInt(key, v).apply()

    var enabled: Boolean
        get() = bool("enabled", true)
        set(v) = put("enabled", v)

    var hideInLandscape: Boolean
        get() = bool("hide_landscape", true)
        set(v) = put("hide_landscape", v)

    var hideOverBanks: Boolean
        get() = bool("hide_banks", true)
        set(v) = put("hide_banks", v)

    var showMessages: Boolean
        get() = bool("messages", true)
        set(v) = put("messages", v)

    /** Notifications that are not messages. Off would bring back the old behaviour of ignoring them. */
    var showOthers: Boolean
        get() = bool("others", true)
        set(v) = put("others", v)

    /** Apps whose notifications the island ignores. Raw text, as typed. */
    var ignoredNotifRaw: String
        get() = sp.getString("ignored_notif", "").orEmpty()
        set(v) = sp.edit().putString("ignored_notif", v).apply()

    /** One switch for answering from the pill: the ready-made answers and the typing box together. */
    var replyFromIsland: Boolean
        get() = bool("reply", bool("quick", true) || bool("typed", true))
        set(v) = put("reply", v)

    val quickReplies: Boolean get() = replyFromIsland
    val typedReply: Boolean get() = replyFromIsland

    var reply1: String
        get() = sp.getString("r1", "Já respondo").orEmpty()
        set(v) = sp.edit().putString("r1", v).apply()
    var reply2: String
        get() = sp.getString("r2", "Ok").orEmpty()
        set(v) = sp.edit().putString("r2", v).apply()
    var reply3: String
        get() = sp.getString("r3", "Estou ocupado").orEmpty()
        set(v) = sp.edit().putString("r3", v).apply()

    /** The ready-made answers, without the blank ones. */
    fun replies(): List<String> = listOf(reply1, reply2, reply3).map { it.trim() }.filter { it.isNotEmpty() }

    /** Listen for AirPods opening their case. It scans Bluetooth, but only while the screen is on. */
    var detectCase: Boolean
        get() = bool("case", true)
        set(v) = put("case", v)

    /** Timers, downloads, navigation and orders on their way. */
    var showLive: Boolean
        get() = bool("live", true)
        set(v) = put("live", v)

    /** After pausing, the song turns into a round button beside the pill. */
    var resumeButton: Boolean
        get() = bool("resume_button", true)
        set(v) = put("resume_button", v)

    var resumeButtonMinutes: Int
        get() = int("resume_button_min", 3)
        set(v) = put("resume_button_min", v)

    /** The Diagnostics card is hidden until this is switched on, by tapping the app's name seven times. */
    var developerMode: Boolean
        get() = bool("developer", false)
        set(v) = put("developer", v)

    var showMusic: Boolean
        get() = bool("music", true)
        set(v) = put("music", v)

    var showAudio: Boolean
        get() = bool("audio", true)
        set(v) = put("audio", v)

    var showCharging: Boolean
        get() = bool("charging", true)
        set(v) = put("charging", v)

    var hideOriginalMessage: Boolean
        get() = bool("hide_original", false)
        set(v) = put("hide_original", v)

    /** Off by default: the island shows only who wrote, never what they wrote. */
    var showMessageText: Boolean
        get() = bool("message_text", false)
        set(v) = put("message_text", v)

    var realBlur: Boolean
        get() = bool("real_blur", false)
        set(v) = put("real_blur", v)

    var showGuide: Boolean
        get() = bool("guide", false)
        set(v) = put("guide", v)

    var autoAlign: Boolean
        get() = bool("auto_align", true)
        set(v) = put("auto_align", v)

    var haptics: Boolean
        get() = bool("haptics", true)
        set(v) = put("haptics", v)

    // Sliders store whole numbers, in dp unless the name says otherwise.
    var camWidth: Int
        get() = int("cam_w", 89)
        set(v) = put("cam_w", v)
    var camHeight: Int
        get() = int("cam_h", 20)
        set(v) = put("cam_h", v)
    var camTop: Int
        get() = int("cam_top", 7)
        set(v) = put("cam_top", v)
    var camOffsetX: Int
        get() = int("cam_x", 3)
        set(v) = put("cam_x", v)
    var expandedWidth: Int
        get() = int("exp_w", 296)
        set(v) = put("exp_w", v)
    var compactMax: Int
        get() = int("compact_max", 160)
        set(v) = put("compact_max", v)
    var sideMargin: Int
        get() = int("side", 38)
        set(v) = put("side", v)
    var chin: Int
        get() = int("chin", 22)
        set(v) = put("chin", v)
    var opacity: Int
        get() = int("opacity", 86)
        set(v) = put("opacity", v)
    var screenTime: Int
        get() = int("time", 10)
        set(v) = put("time", v)
    var textScale: Int
        get() = int("text", 100)
        set(v) = put("text", v)

    /** Raw text the user typed, kept as is so the field shows what they wrote. */
    var extraHiddenRaw: String
        get() = sp.getString("extra_hidden", "").orEmpty()
        set(v) = sp.edit().putString("extra_hidden", v).apply()

    fun visibility() = VisibilitySettings(
        hideInLandscape = hideInLandscape,
        hideOverBanks = hideOverBanks,
        extraHiddenPackages = HiddenApps.parseUserList(extraHiddenRaw),
    )

    fun notifSettings() = NotifSettings(
        showMessages = showMessages,
        showOthers = showOthers,
        showLive = showLive,
        hideBanks = hideOverBanks,
        hiddenPackages = HiddenApps.parseUserList(extraHiddenRaw),
        ignoredPackages = HiddenApps.parseUserList(ignoredNotifRaw),
    )

    fun appearance() = Appearance(
        calibration = Calibration(camWidth.toFloat(), camHeight.toFloat(), camTop.toFloat(), camOffsetX.toFloat(), autoAlign),
        expandedWidthDp = expandedWidth.toFloat(),
        compactSideMarginDp = sideMargin.toFloat(),
        compactMaxWidthDp = compactMax.toFloat(),
        chinDp = chin.toFloat(),
        opacityPercent = opacity,
        screenTimeSeconds = screenTime,
        textScalePercent = textScale,
        haptics = haptics,
    )
}
