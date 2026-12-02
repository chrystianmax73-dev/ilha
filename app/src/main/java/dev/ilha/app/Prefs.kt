package dev.ilha.app

import android.content.Context
import dev.ilha.core.HiddenApps
import dev.ilha.core.VisibilitySettings

/** Settings kept on the phone only. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ilha", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    var hideInLandscape: Boolean
        get() = sp.getBoolean("hide_landscape", true)
        set(v) = sp.edit().putBoolean("hide_landscape", v).apply()

    var hideOverBanks: Boolean
        get() = sp.getBoolean("hide_banks", true)
        set(v) = sp.edit().putBoolean("hide_banks", v).apply()

    /** Raw text the user typed, kept as is so the field shows what they wrote. */
    var extraHiddenRaw: String
        get() = sp.getString("extra_hidden", "").orEmpty()
        set(v) = sp.edit().putString("extra_hidden", v).apply()

    fun visibility() = VisibilitySettings(
        hideInLandscape = hideInLandscape,
        hideOverBanks = hideOverBanks,
        extraHiddenPackages = HiddenApps.parseUserList(extraHiddenRaw),
    )
}
