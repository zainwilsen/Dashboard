package com.system.dashboard

import java.time.Instant
import java.time.ZoneId

internal enum class Kind { ENTER, LEAVE, ON, OFF, RESET }
internal data class Event(val time: Long, val kind: Kind, val pkg: String = "", val activity: String = "")
internal data class Totals(val daily: List<Long?>, val apps: Map<String, Long>, val sessions: Int?)

// Each interval is charged once to the device and once per distinct resumed app.
internal class Timeline(private val bounds: List<Long>) {
    private val active = mutableMapOf<String, MutableSet<String>>()
    private val daily = LongArray(bounds.size - 1)
    private val observed = BooleanArray(daily.size)
    private val apps = mutableMapOf<String, Long>()
    private var sessions = 0
    private var incomplete = false
    private var screen: Boolean? = null
    private var last: Long? = null
    private var day = 0

    private fun advance(end: Long) {
        var cursor = maxOf(last ?: end, bounds.first())
        while (cursor < minOf(end, bounds.last()) && day < daily.size) {
            val next = minOf(end, bounds[day + 1])
            if (next > cursor && (screen == false || active.isNotEmpty())) {
                observed[day] = true
                if (screen != false) {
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
        }
        advance(e.time)
        when (e.kind) {
            Kind.ENTER -> if (e.pkg.isNotEmpty()) {
                val set = active.getOrPut(e.pkg) { mutableSetOf() }
                if (set.isEmpty() && screen != false && e.time >= bounds.first()) sessions++
                set.add(e.activity)
            }
            Kind.LEAVE -> {
                val set = active[e.pkg]
                if (set?.remove(e.activity) != true && e.time >= bounds.first()) incomplete = true
                if (set?.isEmpty() == true) active.remove(e.pkg)
            }
            Kind.OFF -> screen = false
            Kind.ON -> screen = true
            Kind.RESET -> { active.clear(); screen = null }
        }
    }
    fun finish(): Totals {
        advance(bounds.last())
        return Totals(daily.mapIndexed { i, value -> value.takeIf { observed[i] } }, apps.toMap(),
            sessions.takeIf { !incomplete && observed.any { it } })
    }
}

internal fun dayBounds(now: Long, days: Int, zone: ZoneId): List<Long> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return (days - 1 downTo 0).map { today.minusDays(it.toLong()).atStartOfDay(zone).toInstant().toEpochMilli() } + now
}
