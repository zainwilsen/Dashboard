package com.system.dashboard

import java.io.File

data class Capacity(val total: Long, val available: Long) {
    val used get() = total - available
    val fraction get() = used.toDouble() / total
    companion object {
        fun of(total: Long, available: Long) =
            if (total > 0 && available in 0..total) Capacity(total, available) else null
    }
}

fun rate(previous: Long?, current: Long, millis: Long): Double? =
    if (previous != null && previous >= 0 && current >= previous && millis > 0)
        (current - previous) * 1000.0 / millis else null

data class Ticks(val fields: List<Long>) {
    fun busy(previous: Ticks?): Double? {
        if (previous == null || fields.size != previous.fields.size) return null
        val delta = fields.zip(previous.fields) { now, before -> now - before }
        if (delta.any { it < 0 }) return null
        val total = delta.sumOf { it.toDouble() }
        return if (total > 0) 1.0 - (delta[3].toDouble() + (delta.getOrNull(4) ?: 0)) / total else null
    }
}

fun ticks(raw: String): Map<String, Ticks> = buildMap {
    raw.lineSequence().forEach { line ->
        val words = line.trim().split(Regex("\\s+"), limit = 10)
        if (words.size >= 5 && words.first().matches(Regex("cpu[0-9]*"))) {
            val values = words.drop(1).take(8).map { it.toLongOrNull() }
            if (values.all { it != null && it >= 0 }) put(words.first(), Ticks(values.filterNotNull()))
        }
    }
}

internal fun readNode(path: String, max: Int = 256): String? = try {
    File(path).bufferedReader().use { reader ->
        val buffer = CharArray(max)
        val count = reader.read(buffer)
        if (count > 0) String(buffer, 0, count).trim() else null
    }
} catch (_: Exception) { null }

internal fun coreIds(raw: String?): List<Int> = raw.orEmpty().split(',').flatMap { piece ->
    val ends = piece.trim().split('-')
    val start = ends.first().toIntOrNull()
    val end = ends.last().toIntOrNull()
    if (ends.size <= 2 && start != null && end != null && start in 0..4095 && end in start..4095)
        (start..end).toList() else emptyList()
}.distinct().sorted()

internal fun degrees(tenths: Int?) = tenths?.takeIf { it in -1000..2000 }?.div(10.0)
internal fun milliamps(micro: Int?) = micro?.takeUnless { it == Int.MIN_VALUE || it == Int.MAX_VALUE }?.div(1000.0)
internal fun sleepMillis(elapsed: Long, awake: Long) = (elapsed - awake).takeIf { awake >= 0 && awake <= elapsed }
