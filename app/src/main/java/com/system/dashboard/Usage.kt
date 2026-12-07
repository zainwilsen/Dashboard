package com.system.dashboard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.core.graphics.drawable.toBitmap
import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.ZoneId

internal data class AppUse(val pkg: String, val label: String, val icon: Bitmap?, val duration: Long)
internal data class Usage(val state: String = "Loading…", val totals: Totals? = null, val rows: List<AppUse> = emptyList(), val bounds: List<Long> = emptyList())
@Suppress("DEPRECATION")
internal fun hasUsage(c: Context): Boolean {
    val ops = c.getSystemService(AppOpsManager::class.java)
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

internal suspend fun readUsage(c: Context, days: Int): Usage {
    if (!hasUsage(c)) return Usage("Usage access required")
    val now = System.currentTimeMillis()
    val bounds = dayBounds(now, days, ZoneId.systemDefault())
    val timeline = Timeline(bounds)
    val mgr = c.getSystemService(UsageStatsManager::class.java)
    val boot = now - SystemClock.elapsedRealtime()
    var crossedBoot = false
    var start = bounds.first() - 86400000
    val event = UsageEvents.Event()
    while (start < now) {
        currentCoroutineContext().ensureActive()
        val end = minOf(now, start + 86400000)
        val events = mgr.queryEvents(start, end) ?: return Usage("History unavailable")
        while (events.hasNextEvent()) {
            currentCoroutineContext().ensureActive()
            events.getNextEvent(event)
            if (!crossedBoot && event.timeStamp >= boot) {
                timeline.accept(Event(boot, Kind.RESET, activity = "boot")); crossedBoot = true
            }
            val kind = when (event.eventType) {
                1 -> Kind.ENTER
                2 -> Kind.LEAVE
                15 -> Kind.ON
                16 -> Kind.OFF
                26, 27 -> Kind.RESET
                else -> continue
            }
            val activity = if (event.eventType == 27) "boot" else event.className.orEmpty()
            timeline.accept(Event(event.timeStamp, kind, event.packageName.orEmpty(), activity))
        }
        start = end
    }
    if (!crossedBoot && boot >= bounds.first() - 86400000) timeline.accept(Event(boot, Kind.RESET, activity = "boot"))
    val totals = timeline.finish()
    val pm = c.packageManager
    val rows = totals.apps.entries.sortedByDescending { it.value }.map { (pkg, duration) ->
        currentCoroutineContext().ensureActive()
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        AppUse(pkg, info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg,
            info?.let { runCatching { pm.getApplicationIcon(it).toBitmap(64, 64) }.getOrNull() }, duration)
    }
    return Usage(if (totals.daily.all { it == null }) "No usable history" else "Recorded foreground time", totals, rows, bounds)
}
