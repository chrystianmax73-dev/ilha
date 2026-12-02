package dev.ilha.core

/** Turns battery readings into "just plugged in" moments, so the island shows once per plug. */
class ChargingTracker {
    private var wasCharging: Boolean? = null

    /** Returns true only when the reading shows charging started since the last one. */
    fun update(charging: Boolean): Boolean {
        val previous = wasCharging
        wasCharging = charging
        // The first reading is the starting state, not an event: no pop-up when the app starts on a charger.
        return previous == false && charging
    }
}
