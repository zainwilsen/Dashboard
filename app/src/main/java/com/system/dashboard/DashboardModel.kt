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
