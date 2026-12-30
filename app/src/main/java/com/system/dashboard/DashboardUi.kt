package com.system.dashboard

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val paper = Color(0xfff5f4ee)
private val ink = Color(0xff181818)
private val blue = Color(0xff244bdc)
private val gold = Color(0xffffdb58)
private val orange = Color(0xffff6846)
private val mauve = Color(0xffded6fa)
private val green = Color(0xffc5e4a2)
private val swatches = listOf(blue, orange, green, gold, mauve)
private val shape = RoundedCornerShape(21.dp)
private fun fmt(value: Double?, suffix: String, digits: Int = 1) =
    value?.let { String.format(Locale.getDefault(), "%.${digits}f%s", it, suffix) } ?: "—"
private fun pct(value: Double?) = fmt(value?.times(100), "%", 0)
private fun space(bytes: Long?) = fmt(bytes?.div(1073741824.0), " GiB")
private fun speed(rate: Double?) = if (rate != null && rate >= 1048576) fmt(rate / 1048576, " MiB/s") else fmt(rate?.div(1024), " KiB/s")
private fun duration(ms: Long?): String {
    if (ms == null) return "—"
    val minutes = ms / 60000
    return when {
        minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
        minutes > 0 -> "${minutes}m"
        else -> "${ms / 1000}s"
    }
}

@Composable private fun Label(s: String, color: Color = ink) { Text(s, color = color, fontSize = 14.sp, lineHeight = 19.sp) }
@Composable private fun Number(s: String, color: Color = ink) { Text(s, color = color, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold) }
@Composable private fun Tile(title: String, bg: Color, body: @Composable ColumnScope.(Color) -> Unit) {
    val fg = if (bg == blue || bg == ink) Color.White else ink
    Column(Modifier.fillMaxWidth().background(bg, shape).padding(17.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        body(fg)
    }
}
@Composable private fun PairTiles(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints {
        if (maxWidth.value >= 290 * LocalDensity.current.fontScale) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { first() }; Box(Modifier.weight(1f)) { second() }
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { first(); second() }
    }
}
@Composable private fun Bar(value: Double?, color: Color, segmented: Boolean = false) {
    Canvas(Modifier.fillMaxWidth().height(7.dp).clip(shape)) {
        drawRect(color.copy(alpha = .16f))
        value?.let { drawRect(color, size = size.copy(width = size.width * it.toFloat().coerceIn(0f,1f))) }
        if (segmented) for (i in 1..11) {
            val x = size.width * i / 12
            drawLine(orange, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
        }
    }
}
@Composable private fun Trace(values: List<Double?>, color: Color, fixed: Boolean = false) {
    if (values.none { it != null }) return
    Canvas(Modifier.fillMaxWidth().height(39.dp)) {
        val max = if (fixed) 1.0 else values.filterNotNull().maxOrNull() ?: 1.0
        val min = if (!fixed && values.any { it != null && it < 0 }) values.filterNotNull().min() else 0.0
        var previous: Offset? = null
        values.forEachIndexed { i, v ->
            val point = v?.let { Offset(size.width * i / (values.size - 1).coerceAtLeast(1),
                size.height - 2f - ((it - min) / (max - min).coerceAtLeast(0.001)).toFloat() * (size.height - 4f)) }
            if (point != null) { previous?.let { drawLine(color, it, point, 2.dp.toPx()) }; drawCircle(color, 1.5.dp.toPx(), point) }
            previous = point
        }
    }
}
@Composable private fun Chip(s: String, active: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.clip(shape).background(if (active) gold else paper).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Label(s) }
}

@Composable internal fun DashboardScreen(model: DashboardModel = viewModel()) {
    var hardware by rememberSaveable { mutableStateOf(true) }
    var network by rememberSaveable { mutableStateOf(false) }
    var analyzer by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableIntStateOf(1) }
    var detailed by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("All") }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mode by model.advanced.state.collectAsState()
    LaunchedEffect(lifecycle, hardware, network, paused, days) {
        if (network) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.advanced.start()
            try {
                launch { while (true) { model.advanced.refresh(); delay(4000) } }
                if (hardware && !paused) launch { model.hardwareLoop() }
                if (!hardware) launch { model.usageLoop(days) }
                kotlinx.coroutines.awaitCancellation()
            } finally { model.advanced.stop() }
        }
    }
    LaunchedEffect(lifecycle, hardware, network, detailed, filter, mode) {
        if (!network && !hardware && detailed && filter != "Foreground" && mode == Mode.ADVANCED) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.processLoop() }
        }
    }
    LaunchedEffect(lifecycle, hardware, network, analyzer, paused, mode) {
        if (!network && hardware && analyzer && !paused && mode == Mode.ADVANCED) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.memoryLoop() }
        }
    }
    androidx.activity.compose.BackHandler(enabled = !network && hardware && analyzer) { analyzer = false }
    Column(Modifier.fillMaxSize().background(paper).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 14.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val title = @Composable { Text(buildAnnotatedString {
                append("Dashboard"); withStyle(SpanStyle(color = orange)) { append(".") }
            }, fontWeight = FontWeight.ExtraBold, color = ink, fontSize = 34.sp, letterSpacing = (-1.5).sp) }
            val controls = @Composable {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!network && mode == Mode.CAN_REQUEST) Chip("Basic +", onClick = model.advanced::request)
                    else if (!network) Label(if (mode == Mode.ADVANCED) "Advanced" else "Basic")
                    if (!network && hardware) Chip(if (paused) "Resume" else "Pause") { paused = !paused }
                }
            }
            if (maxWidth.value < 350 * LocalDensity.current.fontScale) Column { title(); controls() }
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { title(); controls() }
        }
        Box(Modifier.weight(1f)) {
            if (network) {
                NetworkPage()
            } else if (hardware) {
                val h by model.hardware.collectAsState()
                if (analyzer) {
                    val memory by model.memory.collectAsState()
                    MemoryPage(h, memory, mode, paused, model.advanced::request) { analyzer = false }
                } else HardwarePage(h) { analyzer = true }
            } else {
                val u by model.usage.collectAsState()
                val processes by model.processes.collectAsState()
                UsagePage(u, days, { days = it }, detailed, { detailed = it }, filter, { filter = it },
                    processes, mode, model.advanced::request)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(ink, shape).padding(5.dp)) {
            listOf("Hardware", "Screen time", "Network").forEachIndexed { i, s ->
                val selected = i == (if (network) 2 else if (hardware) 0 else 1)
                Box(Modifier.weight(1f).clip(shape).background(if (selected) gold else ink)
                    .clickable(role = Role.Tab) { network = i == 2; hardware = i == 0; analyzer = false }.semantics { this.selected = selected }
                    .heightIn(min = 48.dp).padding(6.dp), contentAlignment = Alignment.Center) { Label(s, if (selected) ink else Color.White) }
            }
        }
    }
}

@Composable private fun HardwarePage(h: Hardware, openMemory: () -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { Tile("CPU", blue) { fg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Number(pct(h.cpu), fg); Label(h.chip ?: "System utilization", fg) }
                Canvas(Modifier.size(54.dp).padding(3.dp)) {
                    val stroke = Stroke(4.dp.toPx())
                    drawCircle(fg.copy(alpha = .25f), style = stroke)
                    h.cpu?.let { drawArc(fg, -90f, 360f * it.toFloat(), false, style = stroke) }
                }
            }
            Trace(h.cpuHistory, fg, true)
        } }
        item { PairTiles({ CapacityTile("RAM", gold, h.ram, false, openMemory) }, { CapacityTile("Internal data volume", orange, h.disk, true) }) }
        item { PairTiles({
            Tile("Temperature", mauve) {
                Number(fmt(h.battery?.temp, " °C")); Label("Battery"); Trace(h.temps, ink)
                Label("Thermal status · ${h.thermal ?: "—"}")
            }
        }, {
            Tile("Battery", green) {
                Number(h.battery?.percent?.let { "$it%" } ?: "—"); Label(h.battery?.status ?: "—")
                Label(fmt(h.battery?.volts, " V", 2) + " · " + fmt(h.battery?.current, " mA", 0))
                Label("Health · ${h.battery?.health ?: "—"}")
            }
        }) }
        if (h.sensors.isNotEmpty()) item { Tile("Thermal sensors", mauve) {
            val grouped = h.sensors.groupBy { it.substringBefore('|', "Unverified / electrical") }
            listOf("CPU", "GPU", "Battery", "Modem / radio", "Wi-Fi", "Other temperature", "Unverified / electrical").forEach { category ->
                grouped[category]?.let { readings ->
                    Text(category, color = ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    readings.forEach { Label(it.substringAfter('|')) }
                }
            }
        } }
        item { Tile("Network · ${h.connection ?: "—"}", Color.White) {
            PairTiles({ Column { Label("Download"); Label(speed(h.down)) } }, { Column { Label("Upload"); Label(speed(h.up)) } })
            Trace(h.traffic, blue)
        } }
        item { Tile("Uptime", ink) {
            Number(duration(h.elapsed), gold)
            val sleep = h.elapsed?.let { e -> h.awake?.let { a -> sleepMillis(e, a) } }
            Label("Awake ${duration(h.awake)} · Deep sleep ${duration(sleep)}", Color.White)
        } }
        item { Tile("CPU cores · ${h.cores.size.takeIf { it > 0 } ?: "—"}", Color.White) {
            if (h.cores.isEmpty()) Label("Unavailable")
            h.cores.chunked(2).forEach { row ->
                PairTiles({ CoreCell(row[0]) }, { row.getOrNull(1)?.let { CoreCell(it) } })
            }
        } }
        item { Tile("Device", Color.White) { h.details.forEach { Label(it) } } }
    }
}
@Composable private fun CoreCell(c: Core) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Label("CPU ${c.id} · ${when(c.online) { true -> "Online"; false -> "Offline"; null -> "—" }}")
        Label("${pct(c.busy)} · ${fmt(c.khz?.div(1000.0), " MHz", 0)}")
        Bar(c.busy, blue)
    }
}
@Composable private fun CapacityTile(title: String, bg: Color, c: Capacity?, segmented: Boolean, open: (() -> Unit)? = null) {
    Tile(title, bg) {
        Number(pct(c?.fraction)); Bar(c?.fraction, ink, segmented)
        Label("${space(c?.used)} used"); Label("${space(c?.available)} available"); Label("${space(c?.total)} total")
        if (open != null) Chip("Analyze RAM", true, open)
    }
}

@Composable private fun UsagePage(u: Usage, days: Int, select: (Int) -> Unit,
    detailed: Boolean, setDetailed: (Boolean) -> Unit, filter: String, setFilter: (String) -> Unit,
    processes: List<ProcessRow>?, mode: Mode, request: () -> Unit) {
    val context = LocalContext.current
    var settingsMissing by remember { mutableStateOf(false) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { Row { Chip("Today", days == 1) { select(1) }; Chip("7 days", days == 7) { select(7) } } }
        item { Row { Chip("Normal", !detailed) { setDetailed(false) }; Chip("Advanced", detailed) { setDetailed(true) } } }
        if (detailed) item { Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("All", "Foreground", "Background").forEach { value -> Chip(value, filter == value) { setFilter(value) } }
        } }
        val totals = if (detailed) u.totals else u.normal
        val rows = if (detailed) u.rows else u.rows.filter { it.pkg in (totals?.apps ?: emptyMap()) }
        if (!detailed || filter != "Background") {
        if (totals == null) item {
            Tile(u.state, Color.White) {
                if (u.state == "Usage access required") Chip("Open usage access", true) {
                    settingsMissing = runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.isFailure
                }
                if (settingsMissing) Label("Usage access settings unavailable")
            }
        } else {
            val observed = totals.daily.filterNotNull()
            val total = observed.takeIf { it.isNotEmpty() }?.sum()
            item { Tile("Screen time", blue) { fg ->
                Number(duration(total), fg); Label(if (detailed) u.state else "User-facing app usage (estimated)", fg)
                val max = observed.maxOrNull()?.coerceAtLeast(1) ?: 1
                totals.daily.forEachIndexed { i, ms ->
                    val date = Instant.ofEpochMilli(u.bounds[i]).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE d"))
                    Label("$date   ${duration(ms)}", fg); Bar(ms?.toDouble()?.div(max), fg)
                }
            } }
            item { PairTiles({ Tile("App sessions", gold) { Number(totals.sessions?.toString() ?: "—"); if (totals.partial) Label("Observed · partial history") } },
                { Tile("Apps used", green) { Number(if (total != null) rows.size.toString() else "—") } }) }
            if (rows.isNotEmpty()) item {
                Canvas(Modifier.fillMaxWidth().height(12.dp).clip(shape)) {
                    val sum = rows.sumOf { it.duration }.toDouble()
                    var x = 0f
                    rows.forEachIndexed { i, row ->
                        val width = (size.width * row.duration / sum).toFloat()
                        drawRect(swatches[i % swatches.size], Offset(x, 0f), size.copy(width = width)); x += width
                    }
                }
            }
            items(rows.size, key = { rows[it].pkg }) { i ->
                val app = rows[i]
                Column(Modifier.fillMaxWidth().background(Color.White, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        app.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(32.dp)) }
                        Box(Modifier.weight(1f)) { Label(app.label) }; Label(duration(app.duration))
                    }
                    Bar(total?.takeIf { it > 0 }?.let { app.duration.toDouble() / it }, swatches[i % swatches.size])
                }
            }
        }
        }
        if (detailed && filter != "Foreground") {
            item { Tile("Recorded foreground services", mauve) {
                Label("Today / selected period · service runtime, not screen time. May also run while an app is visible.")
                if (u.totals == null) Label(u.state)
                else if (u.services.isEmpty()) Label("No service intervals recorded")
                if (u.state == "Usage access required") Chip("Open usage access", true) {
                    settingsMissing = runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }.isFailure
                }
                if (settingsMissing) Label("Usage access settings unavailable")
                u.services.entries.sortedByDescending { it.value }.take(100).forEach { (pkg, ms) ->
                    Label("${u.rows.firstOrNull { it.pkg == pkg }?.label ?: pkg} · ${duration(ms)}")
                }
            } }
            item { Tile("Live processes", ink) { fg ->
                Label("Current snapshot · refreshes every 15 seconds", fg)
                Label("Background filter uses Android's bg scheduling group. Sleeping or cached processes are not necessarily working.", fg)
                when {
                    mode == Mode.CAN_REQUEST -> Chip("Allow Shizuku", true, request)
                    mode != Mode.ADVANCED -> Label("Start Shizuku for device process visibility", fg)
                    processes == null -> Label("Waiting for snapshot or unavailable", fg)
                    else -> Number(processes.count { filter != "Background" || it.background }.toString(), gold)
                }
            } }
            if (mode == Mode.ADVANCED && processes != null) {
                val visible = processes.filter { filter != "Background" || it.background }.sortedBy { it.name }
                items(visible, key = { "process-${it.pid}" }) { process ->
                    Tile(process.name, Color.White) {
                        Label("PID ${process.pid} · UID ${process.uid}")
                        Label("State ${process.state} · Group ${process.policy} · RSS ${process.rss?.let { "${it} KiB" } ?: "—"}")
                        Label("CPU time ${process.cpuTime} (cumulative)")
                    }
                }
            }
        }
    }
}

@Composable private fun MemoryPage(h: Hardware, memory: MemoryView, mode: Mode, paused: Boolean,
    request: () -> Unit, back: () -> Unit) {
    fun kib(value: Long?) = fmt(value?.div(1024.0), " MiB")
    val m = memory.mem
    val total = m["MemTotal"]
    val available = m["MemAvailable"]
    val used = if (total != null && available != null && available in 0..total) total - available else null
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { Chip("Back to hardware", onClick = back) }
        item { Tile("RAM Analyzer", gold) {
            Number(pct(if (used != null && total != null && total > 0) used.toDouble() / total else h.ram?.fraction))
            Label("Used estimate · ${if (used != null) kib(used) else space(h.ram?.used)}")
            Label("Available · ${if (available != null) kib(available) else space(h.ram?.available)}")
            Label("Usable total · ${if (total != null) kib(total) else space(h.ram?.total)}")
            Label(if (paused) "Paused · resume to sample" else "Kernel counters · approximately every 3 seconds")
            if (mode == Mode.CAN_REQUEST) Chip("Allow Shizuku", true, request)
            else if (mode != Mode.ADVANCED) Label("Start Shizuku for detailed memory")
        } }
        item { Tile("System memory", Color.White) {
            val fields = listOf("MemFree" to "Completely free", "Cached" to "Page cache",
                "Buffers" to "Buffers", "Shmem" to "Shared memory", "Slab" to "Kernel slab",
                "SReclaimable" to "Reclaimable slab", "SUnreclaim" to "Unreclaimable slab",
                "KernelStack" to "Kernel stacks", "PageTables" to "Page tables",
                "Unevictable" to "Unevictable", "CmaTotal" to "CMA total", "CmaFree" to "CMA free",
                "SwapTotal" to "Swap capacity", "SwapFree" to "Swap free")
            fields.forEach { (key, label) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Label(label); Label(kib(m[key]))
                }
            }
            val swap = m["SwapTotal"]?.let { t -> m["SwapFree"]?.takeIf { it in 0..t }?.let { t - it } }
            Label("Swap used · ${kib(swap)}")
            Label("ZRAM physical allocation · ${fmt(memory.zramBytes?.div(1048576.0), " MiB")}")
            Label("Counters overlap. Swap capacity is not physical RAM. Do not add these rows.")
        } }
        item { Tile("Memory by process · PSS", blue) { fg ->
            Label("Proportional shared memory; not RSS. Refreshes about every 30 seconds plus collection time.", fg)
            val rows = memory.pss
            if (rows == null) Label("Awaiting snapshot or unavailable", fg)
            else {
                Number(kib(rows.sumOf { it.kib }), fg)
                Label("${rows.size} reported processes · sum of listed PSS", fg)
                memory.pssAt?.let { Label("Sampled " + java.text.DateFormat.getTimeInstance().format(java.util.Date(it)), fg) }
            }
            Label("PSS excludes some kernel/device allocations and may include swapped pages depending on Android version. Not a complete RAM ledger.", fg)
        } }
        val rows = memory.pss.orEmpty()
        val max = rows.firstOrNull()?.kib?.coerceAtLeast(1) ?: 1
        items(rows, key = { it.pid }) { row ->
            Tile(row.name, Color.White) {
                Label("PID ${row.pid} · ${kib(row.kib)} PSS")
                Bar(row.kib.toDouble() / max, blue)
            }
        }
    }
}

@Composable private fun NetworkPage() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val engine = remember { NetworkTest() }
    val preferences = remember { context.getSharedPreferences("network_test", android.content.Context.MODE_PRIVATE) }
    var result by remember { mutableStateOf<NetworkResult?>(null) }
    var last by remember { mutableStateOf(preferences.getString("last", null)) }
    var ip by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var active by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val busy = active != null
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) active?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); active?.cancel() }
    }
    fun begin(test: Boolean) {
        if (active != null || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        active = scope.launch {
            status = if (test) "Connecting" else "Looking up IP"
            try {
                if (test) {
                    result = null
                    val value = engine.run { stage -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { status = stage } }
                    result = value
                    last = java.text.DateFormat.getDateTimeInstance().format(java.util.Date()) +
                        "\nDownload " + fmt(value.down, " Mbps") + " · Upload " + fmt(value.up, " Mbps")
                    preferences.edit().putString("last", last).apply()
                } else {
                    ip = null
                    ip = engine.publicIp()
                }
                status = ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                status = "Cancelled"
                throw e
            } catch (_: Exception) {
                status = "Network request failed. Check your connection and try again."
            } finally { active = null }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { Tile("Internet speed test", ink) { fg ->
            Label("Measures throughput to your Cloudflare Worker.", fg)
            Label("Up to 26 MiB of test data, plus network overhead. Wi-Fi or mobile data.", fg)
            val value = result
            if (value != null) {
                Label("Download", fg)
                Number(fmt(value.down, " Mbps"), gold)
                Label(fmt(value.down / 8, " MB/s", 2), fg)
                Label("Upload", fg)
                Number(fmt(value.up, " Mbps"), gold)
                Label(fmt(value.up / 8, " MB/s", 2), fg)
                Label("HTTP latency ${fmt(value.ping, " ms")} · Jitter ${fmt(value.jitter, " ms")}", fg)
                Label("Payload used · ${fmt(value.bytes / 1048576.0, " MiB")}", fg)
                Label("Short single-connection estimate; not guaranteed maximum bandwidth.", fg)
            }
            if (busy) Chip("Cancel", true) { active?.cancel() } else Chip("Start test", true) { begin(true) }
            if (status.isNotEmpty()) Label(status, fg)
        } }
        item { Tile("Public IP", Color.White) {
            Text(ip ?: "—", color = ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Label("Address observed by the test server; VPN or proxy may change it.")
            if (!busy) Chip("Refresh IP", true) { begin(false) }
        } }
        last?.let { saved -> item { Tile("Last test", mauve) { Label(saved); Chip("Clear") {
            preferences.edit().remove("last").apply(); last = null
        } } } }
    }
}
