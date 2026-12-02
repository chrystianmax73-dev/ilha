package dev.ilha.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dev.ilha.core.AirPodsBeacon
import dev.ilha.core.AirPodsParser
import dev.ilha.core.CaseEvent
import dev.ilha.core.CaseTracker

/**
 * Listens for the Bluetooth signal AirPods send when their case opens, and for their battery.
 *
 * It scans only while the screen is on, and only for Apple's earbud signal (the filter is applied by the
 * Bluetooth chip, so the phone's processor is not woken for anything else). Nothing is stored or sent.
 */
@SuppressLint("MissingPermission")
class ProximityMonitor(
    private val context: Context,
    private val onEvent: (CaseEvent) -> Unit,
) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val tracker = CaseTracker()

    private var started = false
    private var scanning = false
    private var scanner: BluetoothLeScanner? = null
    private var lastLogAt = 0L

    /** The last signal heard, so a connection a moment later can show the batteries too. */
    @Volatile var lastBeacon: AirPodsBeacon? = null
        private set
    @Volatile private var lastBeaconAt = 0L

    fun recentBeacon(maxAgeMs: Long = 120_000): AirPodsBeacon? =
        if (System.currentTimeMillis() - lastBeaconAt <= maxAgeMs) lastBeacon else null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> startScan()
                Intent.ACTION_SCREEN_OFF -> stopScan()
            }
        }
    }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val data = result.scanRecord?.getManufacturerSpecificData(AirPodsParser.APPLE_ID)
            val beacon = AirPodsParser.parse(data, result.rssi, result.device.address) ?: return
            val now = System.currentTimeMillis()
            lastBeacon = beacon
            lastBeaconAt = now
            // A line every few seconds, so the diagnostic shows what was heard without filling up.
            if (now - lastLogAt > 4_000) {
                lastLogAt = now
                NotificationLog.addNote(
                    "BLE ${beacon.model.label}  sinal=${beacon.rssi}  E=${beacon.left ?: "?"} D=${beacon.right ?: "?"} " +
                        "estojo=${beacon.case ?: "?"}  tampa=${beacon.lidCounter}",
                )
            }
            tracker.onBeacon(beacon, now)?.let(onEvent)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            NotificationLog.addNote("BLE: o escaneamento falhou (código $errorCode)")
        }
    }

    fun hasPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(
            context, screenReceiver,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (power.isInteractive) startScan()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { context.unregisterReceiver(screenReceiver) }
        stopScan()
    }

    /** Called when a permission was just granted, or Bluetooth was turned on. */
    fun restart() {
        stopScan()
        if (started && power.isInteractive) startScan()
    }

    private fun startScan() {
        if (scanning || !hasPermission()) return
        val adapter = manager?.adapter ?: return
        if (!adapter.isEnabled) return
        val s = adapter.bluetoothLeScanner ?: return
        // Only Apple's earbud advertisements (type 0x07, length 0x19), filtered by the Bluetooth chip.
        val filter = ScanFilter.Builder()
            .setManufacturerData(AirPodsParser.APPLE_ID, byteArrayOf(0x07, 0x19), byteArrayOf(0xFF.toByte(), 0xFF.toByte()))
            .build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build()
        tracker.reset(System.currentTimeMillis())
        runCatching { s.startScan(listOf(filter), settings, callback) }
            .onSuccess { scanner = s; scanning = true }
            .onFailure { NotificationLog.addNote("BLE: não foi possível começar (${it.javaClass.simpleName})") }
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { scanner?.stopScan(callback) }
    }
}
