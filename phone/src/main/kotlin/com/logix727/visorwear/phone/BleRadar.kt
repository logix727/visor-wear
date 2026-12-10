package com.logix727.visorwear.phone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** One BLE sighting of what is probably the user's glasses. */
data class RadarHit(val name: String, val address: String, val rssi: Int, val atMs: Long) {
    /** Rough hot/cold label; Meta glasses advertise weakly, so thresholds are generous. */
    val heat: String
        get() = when {
            rssi >= -55 -> "Hot — within a metre or two"
            rssi >= -70 -> "Warm — same room"
            rssi >= -85 -> "Cool — nearby"
            else -> "Cold — far or blocked"
        }
}

/**
 * Hot/cold finder: scans BLE advertisements and keeps those that look like the glasses (name match
 * with the Visor-reported glasses name, a bonded address, or a Ray-Ban/Oakley/Meta name).
 * Glasses only advertise while they are awake and not connected, which is exactly the lost case.
 */
internal object BleRadar {
    private val GENERIC_NAMES = listOf("ray-ban", "rayban", "oakley", "meta")

    /** Bluetooth SIG company IDs for Meta (Facebook / Meta Platforms Technologies). */
    private val META_COMPANY_IDS = intArrayOf(0x01AB, 0x058E)

    /** 16-bit service UUID registered to Meta Platforms Technologies. */
    private val META_SERVICE = android.os.ParcelUuid.fromString("0000fd5f-0000-1000-8000-00805f9b34fb")

    private fun looksLikeMeta(result: ScanResult): Boolean {
        val record = result.scanRecord ?: return false
        if (META_COMPANY_IDS.any { record.getManufacturerSpecificData(it) != null }) return true
        return record.serviceUuids?.contains(META_SERVICE) == true || record.serviceData?.containsKey(META_SERVICE) == true
    }

    @SuppressLint("MissingPermission")
    fun scan(context: Context, glassesName: String?): Flow<RadarHit> = callbackFlow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || !adapter.isEnabled) {
            close(IllegalStateException("Bluetooth is off"))
            return@callbackFlow
        }
        val bonded = runCatching {
            adapter.bondedDevices.filter { d ->
                val n = d.name.orEmpty().lowercase()
                (glassesName != null && n.contains(glassesName.lowercase())) || GENERIC_NAMES.any { n.contains(it) }
            }.map { it.address }.toSet()
        }.getOrDefault(emptySet())

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: ""
                val lower = name.lowercase()
                val match = result.device.address in bonded ||
                    (glassesName != null && glassesName.isNotBlank() && lower.contains(glassesName.lowercase())) ||
                    GENERIC_NAMES.any { lower.contains(it) } ||
                    looksLikeMeta(result)
                if (match) {
                    trySend(RadarHit(name.ifBlank { "Meta glasses" }, result.device.address, result.rssi, System.currentTimeMillis()))
                }
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("BLE scan failed ($errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }
}
