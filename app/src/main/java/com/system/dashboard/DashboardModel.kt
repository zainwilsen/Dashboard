package com.system.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn

internal class DashboardModel(app: Application) : AndroidViewModel(app) {
    val advanced = Advanced(app)
    private val reader = HardwareReader(app, advanced)
    val hardware = MutableStateFlow(Hardware())
    val usage = MutableStateFlow(Usage())
    val processes = MutableStateFlow<List<ProcessRow>?>(null)
    suspend fun processLoop() {
        try {
            while (currentCoroutineContext().isActive) {
                processes.value = withContext(Dispatchers.IO) {
                    advanced.readProcesses()?.mapNotNull(::parseProcess)
                }
                delay(15000)
            }
        } finally { processes.value = null }
    }
    val memory = MutableStateFlow(MemoryView())
    suspend fun memoryLoop() {
        var tick = 0
        try {
            while (currentCoroutineContext().isActive) {
                val detailed = tick % 10 == 0
                val data = withContext(Dispatchers.IO) { advanced.readMemory(detailed) }
                val previous = memory.value
                val mem = parseMeminfo(data?.getString("meminfo").orEmpty())
                val zram = data?.getStringArrayList("zram")?.mapNotNull(::parseZram)
                val pss = if (detailed) data?.getStringArrayList("pss")?.mapNotNull(::decodePss) else previous.pss
                memory.value = MemoryView(mem, zram?.takeIf { it.isNotEmpty() }?.sum(),
                    pss, if (detailed) pss?.let { System.currentTimeMillis() } else previous.pssAt)
                tick = (tick + 1) % 10
                delay(3000)
            }
        } finally { memory.value = MemoryView() }
    }
    suspend fun hardwareLoop() = reader.samples(hardware.value.copy(
        cpuHistory = emptyList(), temps = emptyList(), traffic = emptyList(), sensors = emptyList()
    )).flowOn(Dispatchers.IO).collect { hardware.value = it }
    suspend fun usageLoop(days: Int) {
        usage.value = Usage()
        while (currentCoroutineContext().isActive) {
            usage.value = try { withContext(Dispatchers.IO) { readUsage(getApplication(), days) } }
                catch (e: CancellationException) { throw e }
                catch (_: SecurityException) { Usage("Usage access required") }
                catch (_: RuntimeException) { Usage("History unavailable") }
            delay(30000)
        }
    }
}

internal data class ProcessRow(val pid: Int, val uid: String, val state: String, val policy: String,
    val rss: Long?, val cpuTime: String, val name: String) {
    val background: Boolean get() = policy == "bg"
}
internal fun parseProcess(line: String): ProcessRow? {
    val fields = line.trim().split(Regex("\\s+"), limit = 7)
    if (fields.size != 7) return null
    val pid = fields[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
    return ProcessRow(pid, fields[1], fields[2], fields[3], fields[4].toLongOrNull()?.takeIf { it >= 0 }, fields[5], fields[6])
}

internal data class PssRow(val pid: Int, val kib: Long, val name: String)
internal data class MemoryView(val mem: Map<String, Long> = emptyMap(), val zramBytes: Long? = null,
    val pss: List<PssRow>? = null, val pssAt: Long? = null)

internal fun parseMeminfo(text: String): Map<String, Long> =
    text.lineSequence().mapNotNull { line ->
        val m = Regex("^([A-Za-z_()]+):\\s+([0-9]+)\\s+kB\\s*$").matchEntire(line) ?: return@mapNotNull null
        val value = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
        m.groupValues[1] to value
    }.toMap()

internal fun parseZram(text: String): Long? =
    text.trim().split(Regex("\\s+")).getOrNull(2)?.toLongOrNull()?.takeIf { it >= 0 }

internal fun parsePss(text: String): List<PssRow> {
    val rows = mutableListOf<PssRow>()
    var inSection = false
    val pattern = Regex("^\\s*([0-9,]+)K:\\s+(.+?)\\s+\\(pid\\s+([0-9]+)[^)]*\\)\\s*$")
    for (line in text.lineSequence()) {
        if (line.trim() == "Total PSS by process:") { inSection = true; continue }
        if (!inSection) continue
        if (line.trim().startsWith("Total ") || line.trim().startsWith("Total RAM:")) break
        val m = pattern.matchEntire(line) ?: continue
        val kib = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
        val pid = m.groupValues[3].toIntOrNull() ?: continue
        rows.add(PssRow(pid, kib, m.groupValues[2]))
    }
    return rows.distinctBy { it.pid }.sortedByDescending { it.kib }
}
internal fun decodePss(line: String): PssRow? {
    val parts = line.split('|', limit = 3)
    if (parts.size != 3) return null
    val pid = parts[0].toIntOrNull() ?: return null
    val kib = parts[1].toLongOrNull() ?: return null
    return PssRow(pid, kib, parts[2])
}
