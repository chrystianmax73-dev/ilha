package dev.ilha.app

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * Notices headphones and cars connecting and disconnecting.
 *
 * Connection comes from the audio system, which needs no permission. The name, the car-or-headphones
 * guess and the battery come from Bluetooth and need the "nearby devices" permission. Without it the
 * island still shows the connection, just with a generic name.
 */
class AudioMonitor(
    private val context: Context,
    private val handler: Handler,
    private val onEvent: (Event) -> Unit,
    private val onBattery: (address: String, level: Int) -> Unit,
) {
    enum class Kind { BUDS, CAR }

    data class Event(val connected: Boolean, val kind: Kind, val name: String?, val address: String?, val level: Int?)

    private val audio = context.getSystemService(AudioManager::class.java)
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val known = HashMap<String, Kind>()
    private val levels = HashMap<String, Int>()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            for (d in added) {
                if (!relevant(d)) continue
                val key = keyOf(d)
                if (known.containsKey(key)) continue
                val kind = kindOf(d)
                known[key] = kind
                onEvent(Event(true, kind, nameOf(d), addressOf(d), levelOf(d)))
            }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            for (d in removed) {
                if (!relevant(d)) continue
                val kind = known.remove(keyOf(d)) ?: continue
                onEvent(Event(false, kind, nameOf(d), addressOf(d), null))
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
            if (level !in 0..100) return
            levels[device.address] = level
            onBattery(device.address, level)
        }
    }

    fun start() {
        // What is already connected when the app starts is the starting state, not news.
        for (d in audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (relevant(d)) known[keyOf(d)] = kindOf(d)
        audio.registerAudioDeviceCallback(callback, handler)
        runCatching {
            ContextCompat.registerReceiver(context, batteryReceiver, IntentFilter(ACTION_BATTERY_LEVEL_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    fun stop() {
        audio.unregisterAudioDeviceCallback(callback)
        runCatching { context.unregisterReceiver(batteryReceiver) }
        known.clear()
    }

    private fun relevant(d: AudioDeviceInfo): Boolean {
        if (!d.isSink) return false
        return when (d.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET -> true
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    private fun isBluetooth(d: AudioDeviceInfo) =
        d.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    /** One physical device can show up as several audio devices; its address ties them together. */
    private fun keyOf(d: AudioDeviceInfo) = addressOf(d) ?: "${d.type}:${d.id}"

    private fun addressOf(d: AudioDeviceInfo): String? = d.address?.takeIf { it.isNotBlank() }

    private fun nameOf(d: AudioDeviceInfo): String? = d.productName?.toString()?.takeIf { it.isNotBlank() }

    private fun canReadBluetooth() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun kindOf(d: AudioDeviceInfo): Kind {
        if (!isBluetooth(d)) return Kind.BUDS
        val byClass = canReadBluetooth() && runCatching {
            adapter?.getRemoteDevice(addressOf(d))?.bluetoothClass?.deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO
        }.getOrDefault(false)
        val name = nameOf(d)?.lowercase().orEmpty()
        return if (byClass || CAR_WORDS.any { it in name }) Kind.CAR else Kind.BUDS
    }

    /** The battery, if the phone knows it. The call is not part of the public API, so it can fail on some phones. */
    private fun levelOf(d: AudioDeviceInfo): Int? {
        val address = addressOf(d) ?: return null
        levels[address]?.let { return it }
        if (!isBluetooth(d) || !canReadBluetooth()) return null
        return runCatching {
            val device = adapter?.getRemoteDevice(address) ?: return null
            (BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as Int).takeIf { it in 0..100 }
        }.getOrNull()
    }

    private companion object {
        // String values of constants Android keeps out of its public API.
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        val CAR_WORDS = listOf("car", "carro", "carplay", "android auto", "uconnect", "multimidia", "multimídia", "head unit")
    }
}
