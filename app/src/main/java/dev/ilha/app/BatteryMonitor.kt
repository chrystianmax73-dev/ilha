package dev.ilha.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import dev.ilha.core.ChargingTracker

/** Calls back once each time the charger is plugged in. */
class BatteryMonitor(private val context: Context, private val onPlugged: (percent: Int) -> Unit) {
    private val tracker = ChargingTracker()
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (tracker.update(charging) && level >= 0) onPlugged(level * 100 / scale)
        }
    }

    fun start() {
        // Battery changes are a sticky broadcast: registering also delivers the current state once.
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    fun stop() = runCatching { context.unregisterReceiver(receiver) }
}
