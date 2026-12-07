package com.system.dashboard

import java.time.Instant
import java.time.ZoneId

internal enum class Kind { ENTER, LEAVE, STOP, ON, OFF, LOCK, UNLOCK, RESET }
internal data class Event(val time: Long, val kind: Kind, val pkg: String = "", val activity: String = "")
internal data class Totals(val daily: List<Long?>, val apps: Map<String, Long>, val sessions: Int?, val active: Set<String> = emptySet(), val partial: Boolean = false)

// Each interval is charged once to the device and once per distinct resumed app.
internal class Timeline(private val bounds: List<Long>, private val include: (String) -> Boolean = { true }) {
    private val active = mutableMapOf<String, MutableSet<String>>()
    private val daily = LongArray(bounds.size - 1)
    private val observed = BooleanArray(daily.size)
    private val apps = mutableMapOf<String, Long>()
    private var sessions = 0
    private var incomplete = false
    private var screen: Boolean? = null
    private var locked = false
    private var last: Long? = null
    private var day = 0

    private fun advance(end: Long) {
        var cursor = maxOf(last ?: end, bounds.first())
        while (cursor < minOf(end, bounds.last()) && day < daily.size) {
            val next = minOf(end, bounds[day + 1])
            if (next > cursor && (screen != null || locked || active.isNotEmpty())) {
                observed[day] = true
                if (screen != false && !locked && active.isNotEmpty()) {
                    val duration = next - cursor
                    daily[day] += duration
                    active.keys.forEach { apps[it] = (apps[it] ?: 0L) + duration }
                }
            }
            if (next >= bounds[day + 1]) day++
            cursor = next
        }
        last = end
    }

    fun accept(e: Event) {
        if (e.time < (last ?: Long.MIN_VALUE) || e.time > bounds.last()) return
        // A boot without a shutdown has an unknown preceding power-off time.
        if (e.kind == Kind.RESET && e.activity == "boot") {
            if (active.isNotEmpty() && e.time >= bounds.first()) incomplete = true
            active.clear()
            screen = null
            locked = false
        }
        advance(e.time)
        when (e.kind) {
            Kind.ENTER -> if (e.pkg.isNotEmpty() && include(e.pkg)) {
                val set = active.getOrPut(e.pkg) { mutableSetOf() }
                if (set.isEmpty() && screen != false && !locked && e.time >= bounds.first()) sessions++
                set.add(e.activity)
            }
            Kind.LEAVE, Kind.STOP -> {
                val set = active[e.pkg]
                val removed = set?.remove(e.activity) == true
                if (!removed && e.kind == Kind.LEAVE && include(e.pkg) && e.time >= bounds.first() && screen != false && !locked) incomplete = true
                if (set?.isEmpty() == true) active.remove(e.pkg)
            }
            Kind.OFF -> { screen = false; active.clear() }
            Kind.ON -> screen = true
            Kind.LOCK -> { locked = true; active.clear() }
            Kind.UNLOCK -> locked = false
            Kind.RESET -> { active.clear(); screen = null; locked = false }
        }
    }
    fun finish(): Totals {
        advance(bounds.last())
        return Totals(daily.mapIndexed { i, value -> value.takeIf { observed[i] } }, apps.toMap(),
            sessions.takeIf { observed.any { it } },
            if (screen != false && !locked) active.keys.toSet() else emptySet(), incomplete)
    }
}

internal fun dayBounds(now: Long, days: Int, zone: ZoneId): List<Long> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return (days - 1 downTo 0).map { today.minusDays(it.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() } + now
}
