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
