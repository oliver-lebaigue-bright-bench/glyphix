package com.glyphix.app.logic.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.view.WindowManager
import com.glyphix.app.model.DeviceProfile

/** Read only public local system APIs. No account, serial, network identifiers, or background service. */
internal data class DeviceSnapshot(
    val name: String,
    val glyphSupport: String,
    val android: String,
    val securityPatch: String,
    val batteryPercent: Int = -1,
    val charging: String = "Not reported",
    val temperature: Double? = null,
    val condition: String = "Not reported",
    val powerSaver: Boolean? = null,
    val storageTotal: Long = -1,
    val storageAvailable: Long = -1,
    val memoryTotal: Long = -1,
    val memoryAvailable: Long = -1,
    val displayMode: String = "Not reported",
    val network: String = "Not reported"
) {
    companion object {
        @Suppress("DEPRECATION")
        fun read(context: Context): DeviceSnapshot {
            val app = context.applicationContext
            val profile = DeviceProfile.detectDevice()
            val lite = DeviceProfile.isActualDevicePreviewOnlyLite()
            val name = if (lite) "Nothing Phone (3a) Lite" else if (profile != DeviceProfile.DEVICE_UNKNOWN)
                "Nothing ${DeviceProfile.deviceName(profile)}" else listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { !it.isNullOrBlank() }.distinct().joinToString(" ").ifBlank { "Android device" }
            val support = when {
                lite -> "Preview only; physical Glyph control is not supported"
                profile != DeviceProfile.DEVICE_UNKNOWN -> "Known model; actual Glyph SDK access is verified when used"
                else -> "Screen features only; physical Glyph support not confirmed"
            }
            val battery = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            val status = when (battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                else -> "Not reported"
            }
            val storage = runCatching { StatFs(app.dataDir.absolutePath) }.getOrNull()
            val memory = runCatching {
                val manager = app.getSystemService(ActivityManager::class.java) ?: return@runCatching null
                ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
            }.getOrNull()
            val display = runCatching {
                val manager = context.getSystemService(WindowManager::class.java) ?: return@runCatching null
                manager.defaultDisplay.mode
            }.getOrNull()
            val displayMode = display?.let {
                val hz = if (DeviceReading.validRefreshRate(it.refreshRate)) " · ${it.refreshRate.toInt()} Hz mode" else ""
                "${it.physicalWidth} × ${it.physicalHeight}$hz"
            } ?: "Not reported"
            val network = runCatching {
                val manager = app.getSystemService(ConnectivityManager::class.java) ?: return@runCatching "Not reported"
                val network = manager.activeNetwork ?: return@runCatching "No active network"
                val caps = manager.getNetworkCapabilities(network) ?: return@runCatching "Connected · status unknown"
                val transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    else -> "Connected"
                }
                "$transport · ${if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) "Internet verified by Android" else "Internet not verified"}"
            }.getOrDefault("Not reported")
            val saver = runCatching { app.getSystemService(PowerManager::class.java)?.isPowerSaveMode }.getOrNull()
            return DeviceSnapshot(
                name, support, Build.VERSION.RELEASE ?: "Not reported", Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "Not reported" },
                DeviceReading.percent(battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)?.toLong() ?: -1, battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1)?.toLong() ?: -1),
                status, DeviceReading.celsius(battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE),
                DeviceReading.batteryCondition(battery?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1), saver,
                storage?.totalBytes ?: -1, storage?.availableBytes ?: -1, memory?.totalMem ?: -1, memory?.availMem ?: -1,
                displayMode, network
            )
        }
    }
}
