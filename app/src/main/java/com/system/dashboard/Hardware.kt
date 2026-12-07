package com.system.dashboard

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.*
import android.view.Display
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

internal data class Core(val id: Int, val busy: Double?, val khz: Long?, val online: Boolean?)
internal data class Battery(val percent: Int?, val status: String?, val volts: Double?, val current: Double?, val health: String?, val temp: Double?)
internal data class Hardware(
    val cpu: Double? = null, val cores: List<Core> = emptyList(), val cpuHistory: List<Double?> = emptyList(),
    val ram: Capacity? = null, val disk: Capacity? = null, val battery: Battery? = null,
    val temps: List<Double?> = emptyList(), val thermal: String? = null, val sensors: List<String> = emptyList(),
    val down: Double? = null, val up: Double? = null, val traffic: List<Double?> = emptyList(), val connection: String? = null,
    val elapsed: Long? = null, val awake: Long? = null, val details: List<String> = emptyList(), val chip: String? = null
)

private fun battery(c: Context): Battery? {
    val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    fun extra(key: String) = if (b.hasExtra(key)) b.getIntExtra(key, 0) else null
    val level = extra(BatteryManager.EXTRA_LEVEL)
    val scale = extra(BatteryManager.EXTRA_SCALE)
    val pct = if (level != null && scale != null && scale > 0 && level in 0..scale) (100L * level / scale).toInt() else null
    val current = c.getSystemService(BatteryManager::class.java).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    return Battery(pct, when (extra(BatteryManager.EXTRA_STATUS)) {
        2 -> "Charging"; 3 -> "Discharging"; 4 -> "Not charging"; 5 -> "Full"; else -> null
    }, extra(BatteryManager.EXTRA_VOLTAGE)?.takeIf { it > 0 }?.div(1000.0),
        milliamps(current.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()),
        when (extra(BatteryManager.EXTRA_HEALTH)) {
            2 -> "Good"; 3 -> "Overheat"; 4 -> "Dead"; 5 -> "Overvoltage"; 6 -> "Failure"; 7 -> "Cold"; else -> null
        }, degrees(extra(BatteryManager.EXTRA_TEMPERATURE)))
}

private fun net(c: Context): String? {
    val cm = c.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return "Offline") ?: return null
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        else -> "Connected"
    }
}

private fun List<Double?>.append(value: Double?) = takeLast(59) + listOf(value)
internal class HardwareReader(private val c: Context, private val advanced: Advanced) {
    private val gpu by lazy { runCatching { gpuName() }.getOrNull() }
    fun samples(initial: Hardware) = flow {
        var h = initial
        var ticksBefore = emptyMap<String, Ticks>()
        var rxBefore: Long? = null
        var txBefore: Long? = null
        var last = 0L
        var tick = 0
        while (currentCoroutineContext().isActive) {
            val slow = tick % 6 == 0
            val extra = advanced.read(slow)
            val basic = runCatching { snapshot(false) }.getOrElse { Bundle() }
            val counters = ticks(extra?.getString("ticks") ?: basic.getString("ticks").orEmpty())
            val busy = counters["cpu"]?.busy(ticksBefore["cpu"])
            val ids = (basic.getIntArray("ids").orEmptyList() + extra?.getIntArray("ids").orEmptyList() +
                counters.keys.mapNotNull { it.removePrefix("cpu").toIntOrNull() }).distinct().sorted()
            val cores = ids.map { id ->
                fun source(key: String) = extra?.takeIf { it.containsKey(key) } ?: basic.takeIf { it.containsKey(key) }
                Core(id, counters["cpu$id"]?.busy(ticksBefore["cpu$id"]), source("freq$id")?.getLong("freq$id"), source("on$id")?.getBoolean("on$id"))
            }
            val now = SystemClock.elapsedRealtime()
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val down = rate(rxBefore, rx, now - last)
            val up = rate(txBefore, tx, now - last)
            h = h.copy(cpu = busy, cores = cores, cpuHistory = h.cpuHistory.append(busy),
                down = down, up = up, traffic = h.traffic.append(if (down != null && up != null) down + up else null),
                elapsed = now, awake = SystemClock.uptimeMillis())
            ticksBefore = counters; last = now; rxBefore = rx; txBefore = tx
            if (tick % 3 == 0) {
                val m = ActivityManager.MemoryInfo()
                h = h.copy(ram = runCatching {
                    c.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
                    Capacity.of(m.totalMem, m.availMem)
                }.getOrNull(), connection = runCatching { net(c) }.getOrNull())
            }
            if (slow) {
                val b = runCatching { battery(c) }.getOrNull()
                val status = if (Build.VERSION.SDK_INT >= 29) runCatching {
                    listOf("Normal", "Light", "Moderate", "Severe", "Critical", "Emergency", "Shutdown")
                        .getOrNull(c.getSystemService(PowerManager::class.java).currentThermalStatus)
                }.getOrNull() else null
                h = h.copy(battery = b, temps = h.temps.append(b?.temp), thermal = status, sensors = extra?.getStringArrayList("thermal").orEmpty())
            } else if (extra == null) h = h.copy(sensors = emptyList())
            if (tick % 45 == 0) {
                val disk = runCatching { StatFs(c.filesDir.path).let { Capacity.of(it.totalBytes, it.availableBytes) } }.getOrNull()
                val display = runCatching { c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.mode }.getOrNull()
                h = h.copy(disk = disk, chip = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeUnless { it == Build.UNKNOWN } else null,
                    details = listOfNotNull("${Build.MANUFACTURER} ${Build.MODEL}", "Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "—"}",
                        display?.let { "${it.physicalWidth} × ${it.physicalHeight} · ${it.refreshRate.toInt()} Hz" }, gpu))
            }
            emit(h)
            tick = (tick + 1) % 90
            delay(1000)
        }
    }
}
private fun IntArray?.orEmptyList() = this?.toList().orEmpty()
