package com.system.dashboard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.core.graphics.drawable.toBitmap
import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.ZoneId

internal data class AppUse(val pkg: String, val label: String, val icon: Bitmap?, val duration: Long)
internal data class Usage(val state: String = "Loading…", val totals: Totals? = null, val rows: List<AppUse> = emptyList(), val bounds: List<Long> = emptyList(), val normal: Totals? = null, val services: Map<String, Long> = emptyMap())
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
    val pm = c.packageManager
    val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
        .map { it.activityInfo.packageName }.toSet()
    val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.packageName }.toSet()
    val normal = Timeline(bounds) { it in launchable && it !in homes &&
        it != "com.android.systemui" && it != "miui.systemui.plugin" }
    val services = Timeline(bounds)
    fun accept(e: Event) {
        timeline.accept(e); normal.accept(e)
        if (e.kind == Kind.RESET) services.accept(e)
    }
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
                accept(Event(boot, Kind.RESET, activity = "boot")); crossedBoot = true
            }
            if (event.eventType == 19 || event.eventType == 20) {
                services.accept(Event(event.timeStamp, if (event.eventType == 19) Kind.ENTER else Kind.LEAVE,
                    event.packageName.orEmpty(), event.className.orEmpty()))
                continue
            }
            val kind = when (event.eventType) {
                1 -> Kind.ENTER
                2 -> Kind.LEAVE
                23, 24 -> Kind.STOP
                17 -> Kind.LOCK
                18 -> Kind.UNLOCK
                15 -> Kind.ON
                16 -> Kind.OFF
                26, 27 -> Kind.RESET
                else -> continue
            }
            val activity = if (event.eventType == 27) "boot" else event.className.orEmpty()
            accept(Event(event.timeStamp, kind, event.packageName.orEmpty(), activity))
        }
        start = end
    }
    if (!crossedBoot && boot >= bounds.first() - 86400000) accept(Event(boot, Kind.RESET, activity = "boot"))
    val totals = timeline.finish()
    val normalTotals = normal.finish()
    val rows = totals.apps.entries.sortedByDescending { it.value }.map { (pkg, duration) ->
        currentCoroutineContext().ensureActive()
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        AppUse(pkg, info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg,
            info?.let { runCatching { pm.getApplicationIcon(it).toBitmap(64, 64) }.getOrNull() }, duration)
    }
    return Usage(if (totals.daily.all { it == null }) "No usable history" else "Recorded foreground time", totals, rows, bounds, normalTotals, services.finish().apps)
}
