package com.system.dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

internal const val NETWORK_BASE = "https://dashboard-network.zainwilsen.workers.dev"
internal data class NetworkResult(val down: Double, val up: Double, val ping: Double, val jitter: Double, val bytes: Long)
internal fun mbps(bytes: Long, nanos: Long): Double = bytes * 8000.0 / nanos.coerceAtLeast(1)
internal fun jitter(samples: List<Double>): Double =
    samples.zipWithNext { a, b -> abs(b - a) }.average().takeIf { it.isFinite() } ?: 0.0

internal class NetworkTest(private val base: String = NETWORK_BASE) {
    private fun connection(path: String): HttpURLConnection =
        (URL(base + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Cache-Control", "no-cache")
        }

    suspend fun publicIp(): String = withContext(Dispatchers.IO) {
        val c = connection("/ip")
        try {
            check(c.responseCode == 200) { "IP lookup failed" }
            val result = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                .getString("ip")
            check(result.isNotBlank() && result.length <= 64) { "IP unavailable" }
            result
        } finally { c.disconnect() }
    }

    suspend fun run(stage: suspend (String) -> Unit): NetworkResult = withContext(Dispatchers.IO) {
        stage("Measuring latency")
        // Warm up the HTTPS connection, then measure application-level RTT.
        ping()
        val pings = List(5) { ping() }
        val buffer = ByteArray(65536).also { SecureRandom().nextBytes(it) }
        var total = 0L
        suspend fun measure(upload: Boolean): Double {
            var result = 0.0
            for (size in listOf(1, 4, 8).map { it * 1024 * 1024 }) {
                coroutineContext.ensureActive()
                stage(if (upload) "Testing upload" else "Testing download")
                val c = connection(if (upload) "/upload" else "/download?bytes=$size")
                val start = System.nanoTime()
                try {
                    if (upload) {
                        c.requestMethod = "POST"
                        c.doOutput = true
                        c.setFixedLengthStreamingMode(size)
                        c.setRequestProperty("Content-Type", "application/octet-stream")
                        c.outputStream.use { out ->
                            var left = size
                            while (left > 0) {
                                coroutineContext.ensureActive()
                                val n = minOf(left, buffer.size)
                                out.write(buffer, 0, n)
                                left -= n
                            }
                        }
                        check(c.responseCode == 200) { "Upload failed" }
                        val count = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getInt("bytes")
                        check(count == size) { "Incomplete upload" }
                    } else {
                        check(c.responseCode == 200) { "Download failed" }
                        var count = 0L
                        c.inputStream.use { input ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                count += n
                                check(count <= size) { "Invalid download size" }
                            }
                        }
                        check(count == size.toLong()) { "Incomplete download" }
                    }
                    val elapsed = System.nanoTime() - start
                    total += size
                    result = mbps(size.toLong(), elapsed)
                    // Cap data on slower connections; use the largest completed sample.
                    if (elapsed >= 2_000_000_000L) break
                } finally { c.disconnect() }
            }
            return result
        }
        val down = measure(false)
        val up = measure(true)
        NetworkResult(down, up, pings.average(), jitter(pings), total)
    }

    private suspend fun ping(): Double {
        coroutineContext.ensureActive()
        val c = connection("/ping")
        val start = System.nanoTime()
        try {
            check(c.responseCode == 204) { "Latency test failed" }
            return (System.nanoTime() - start) / 1_000_000.0
        } finally { c.disconnect() }
    }
}
