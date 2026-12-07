package com.system.dashboard

import android.os.Bundle
import android.os.Process
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit

internal const val CPU_DIR = "/sys/devices/system/cpu"
internal fun snapshot(thermal: Boolean): Bundle {
    val data = Bundle()
    readNode("/proc/stat", 65536)?.lineSequence()?.takeWhile { it.startsWith("cpu") }
        ?.joinToString("\n")?.let { data.putString("ticks", it) }
    val ids = coreIds(readNode("$CPU_DIR/present")).ifEmpty {
        File(CPU_DIR).list().orEmpty().mapNotNull { Regex("cpu([0-9]+)").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.sorted()
    }
    data.putIntArray("ids", ids.toIntArray())
    val online = readNode("$CPU_DIR/online")?.let(::coreIds)
    for (id in ids) {
        val dir = "$CPU_DIR/cpu$id"
        readNode("$dir/cpufreq/scaling_cur_freq")?.toLongOrNull()?.takeIf { it > 0 }?.let { data.putLong("freq$id", it) }
        online?.let { data.putBoolean("on$id", id in it) }
    }
    if (thermal) {
        val lines = File("/sys/class/thermal").listFiles().orEmpty()
            .filter { it.name.matches(Regex("thermal_zone[0-9]+")) }.take(80).mapNotNull {
                val name = readNode("${it.path}/type") ?: return@mapNotNull null
                val value = readNode("${it.path}/temp")?.toLongOrNull() ?: return@mapNotNull null
                thermalReading(name, value)
            }
        data.putStringArrayList("thermal", ArrayList(lines.sorted()))
    }
    return data
}

// AIDL exposes a fixed read operation. No caller-controlled file paths or commands.
class Probe : IProbe.Stub() {
    private val busy = AtomicBoolean(false)
    private val processBusy = AtomicBoolean(false)
    override fun processes(listener: IReading) {
        if (!processBusy.compareAndSet(false, true)) return
        val data = Bundle()
        try {
            val process = ProcessBuilder("/system/bin/ps", "-A", "-o", "PID,UID,STAT,PCY,RSS,TIME,NAME")
                .redirectErrorStream(true).start()
            val watchdog = Thread {
                try { Thread.sleep(2000); process.destroyForcibly() } catch (_: InterruptedException) {}
            }.apply { isDaemon = true; start() }
            try {
                val lines = process.inputStream.bufferedReader().use { reader ->
                    reader.lineSequence().take(4097).map { it.take(512) }.toList()
                }
                if (process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0 &&
                    lines.firstOrNull()?.trim()?.startsWith("PID") == true && lines.size <= 4096) {
                    data.putStringArrayList("processes", ArrayList(lines.drop(1)))
                }
            } finally { watchdog.interrupt(); process.destroyForcibly() }
        } catch (_: Exception) {
            // Unsupported or denied by the device.
        } finally {
            try { listener.receive(data) } catch (_: Exception) {} finally { processBusy.set(false) }
        }
    }
    private val memoryBusy = AtomicBoolean(false)
    override fun memory(detailed: Boolean, listener: IReading) {
        if (!memoryBusy.compareAndSet(false, true)) return
        val data = Bundle()
        try {
            readNode("/proc/meminfo", 65536)?.let { data.putString("meminfo", it) }
            val zram = File("/sys/block").listFiles().orEmpty()
                .filter { it.name.matches(Regex("zram[0-9]+")) }.take(32)
                .mapNotNull { readNode("${it.path}/mm_stat") }
            if (zram.isNotEmpty()) data.putStringArrayList("zram", ArrayList(zram))
            if (detailed) {
                val process = ProcessBuilder("/system/bin/dumpsys", "-t", "8", "meminfo")
                    .redirectErrorStream(true).start()
                val watchdog = Thread {
                    try { Thread.sleep(10000); process.destroyForcibly() } catch (_: InterruptedException) {}
                }.apply { isDaemon = true; start() }
                try {
                    val output = process.inputStream.bufferedReader().use { reader ->
                        val buffer = CharArray(4096)
                        val result = StringBuilder()
                        while (result.length < 524288) {
                            val count = reader.read(buffer)
                            if (count < 0) break
                            result.append(buffer, 0, count)
                        }
                        result.toString()
                    }
                    if (process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0 && output.length < 524288) {
                        val rows = parsePss(output)
                        if (rows.isNotEmpty()) data.putStringArrayList("pss", ArrayList(rows.take(1500).map {
                            "${it.pid}|${it.kib}|${it.name.take(160)}"
                        }))
                    }
                } finally { watchdog.interrupt(); process.destroyForcibly() }
            }
        } catch (_: Exception) {
            // Vendor permissions or unavailable counters.
        } finally {
            try { listener.receive(data) } catch (_: Exception) {} finally { memoryBusy.set(false) }
        }
    }
    override fun destroy() { Process.killProcess(Process.myPid()) }
    override fun sample(thermal: Boolean, listener: IReading) {
        if (!busy.compareAndSet(false, true)) return
        try { listener.receive(snapshot(thermal)) } catch (_: Exception) {
            // Caller may already have left the dashboard.
        } finally { busy.set(false) }
    }
}

 // Vendor thermal zones can expose electrical values rather than temperatures.
 internal fun thermalReading(name: String, raw: Long): String {
    val n = name.lowercase(java.util.Locale.ROOT)
    val electrical = Regex("(^|[-_])(vbat|ibat|bcl|voltage|current|soc|lvl[0-9]+)([-_]|$)")
    val category = when {
        electrical.containsMatchIn(n) -> null
        n.startsWith("cpu") -> "CPU"
        n.startsWith("gpu") -> "GPU"
        n == "battery" || n.startsWith("batt_therm") -> "Battery"
        n.startsWith("mdmss") || n.startsWith("modem") || n.startsWith("pa_therm") -> "Modem / radio"
        n.startsWith("wifi_therm") -> "Wi-Fi"
        n.contains("therm") || n.endsWith("_tz") || n.startsWith("aoss-") ||
            n.startsWith("nsphmx-") || n == "video" -> "Other temperature"
        else -> null
    }
    return if (category != null && raw in -50000..200000)
        "$category|$name  ${raw / 1000.0} °C"
    else "Unverified / electrical|$name  $raw (raw; unit unverified)"
 }
