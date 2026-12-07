package com.system.dashboard

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

internal enum class Mode { BASIC, CAN_REQUEST, ADVANCED }
internal fun mode(alive: Boolean, granted: Boolean, bound: Boolean) = when {
    !alive -> Mode.BASIC
    !granted -> Mode.CAN_REQUEST
    bound -> Mode.ADVANCED
    else -> Mode.BASIC
}

internal class Advanced(context: Context) {
    val state = MutableStateFlow(Mode.BASIC)
    private val args = Shizuku.UserServiceArgs(ComponentName(context, Probe::class.java))
        .processNameSuffix("hardware").daemon(false).version(6)
    @Volatile private var remote: IProbe? = null
    private var connection: ServiceConnection? = null
    private var active = false
    private val received = Shizuku.OnBinderReceivedListener { refresh() }
    private val died = Shizuku.OnBinderDeadListener { disconnect(); state.value = Mode.BASIC }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    fun start() {
        if (active) return
        active = true
        Shizuku.addBinderDeadListener(died)
        Shizuku.addRequestPermissionResultListener(permission)
        Shizuku.addBinderReceivedListenerSticky(received)
        refresh()
    }

    private fun disconnect() {
        val old = connection
        connection = null
        remote = null
        if (old != null) runCatching { Shizuku.unbindUserService(args, old, true) }
    }

    fun refresh() {
        if (!active) return
        val alive = runCatching { Shizuku.pingBinder() && !Shizuku.isPreV11() }.getOrDefault(false)
        val granted = alive && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        if (!granted) disconnect()
        state.value = mode(alive, granted, remote?.asBinder()?.isBinderAlive == true)
        if (!granted || connection != null) return
        val next = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (connection !== this || !active) return
                remote = IProbe.Stub.asInterface(binder)
                state.value = Mode.ADVANCED
            }
            override fun onServiceDisconnected(name: ComponentName) {
                if (connection === this) { disconnect(); state.value = Mode.BASIC }
            }
        }
        connection = next
        runCatching { Shizuku.bindUserService(args, next) }.onFailure { disconnect() }
    }

    fun request() {
        if (state.value == Mode.CAN_REQUEST) runCatching { Shizuku.requestPermission(41) }
    }
    suspend fun read(thermal: Boolean): Bundle? {
        val service = remote ?: return null
        val reply = CompletableDeferred<Bundle>()
        return try {
            service.sample(thermal, object : IReading.Stub() {
                override fun receive(values: Bundle) { reply.complete(values) }
            })
            withTimeoutOrNull(800) { reply.await() }
        } catch (_: android.os.RemoteException) { null }
        catch (_: SecurityException) { null }
        finally { reply.cancel() }
    }
    suspend fun readProcesses(): List<String>? {
        val service = remote ?: return null
        val reply = CompletableDeferred<Bundle>()
        return try {
            service.processes(object : IReading.Stub() {
                override fun receive(values: Bundle) { reply.complete(values) }
            })
            withTimeoutOrNull(2500) { reply.await() }?.getStringArrayList("processes")
        } catch (_: android.os.RemoteException) { null }
        catch (_: SecurityException) { null }
        finally { reply.cancel() }
    }
    suspend fun readMemory(detailed: Boolean): Bundle? {
        val service = remote ?: return null
        val reply = CompletableDeferred<Bundle>()
        return try {
            service.memory(detailed, object : IReading.Stub() {
                override fun receive(values: Bundle) { reply.complete(values) }
            })
            withTimeoutOrNull(if (detailed) 12000L else 2000L) { reply.await() }
        } catch (_: android.os.RemoteException) { null }
        catch (_: SecurityException) { null }
        finally { reply.cancel() }
    }
    fun stop() {
        active = false
        Shizuku.removeBinderReceivedListener(received)
        Shizuku.removeBinderDeadListener(died)
        Shizuku.removeRequestPermissionResultListener(permission)
        disconnect()
        state.value = Mode.BASIC
    }
}
