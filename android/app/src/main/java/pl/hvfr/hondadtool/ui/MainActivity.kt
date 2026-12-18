package pl.hvfr.hondadtool.ui

import android.content.Context
import android.hardware.usb.UsbDevice
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.hvfr.hondadtool.BuildConfig
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.sim.SimTransport
import pl.hvfr.hondadtool.transport.Transport
import pl.hvfr.hondadtool.transport.UsbSerialTransport
import pl.hvfr.hondadtool.update.Installer
import pl.hvfr.hondadtool.update.Updater
import java.io.File
import kotlin.math.roundToInt

/** How many samples the live loop keeps in memory (~9 min at 150 ms). */
const val MAX_SAMPLES = 3600
/** How many samples fit on one chart screen (~22 s at 150 ms). */
const val CHART_WINDOW = 150
const val RPM_MAX = 12000f
val RPM_COLOR = Color(0xFFFF453A)
val METRIC_COLOR = Color(0xFF0A84FF)

data class LiveSample(
    val rpm: Int, val ect: Double, val tps: Double,
    val map: Int, val bat: Double, val speed: Int, val inj: Double, val ign: Double,
)

/** Second (blue) series on the chart: selectable by the user next to the fixed red RPM. */
enum class LiveMetric(
    val label: String,
    val short: String,
    val unit: String,
    val yMin: Float,
    val yMax: Float,
    val decimals: Int,
    val pick: (LiveSample) -> Float,
) {
    ECT("ECT — temperatura cieczy", "ECT", "°C", 0f, 120f, 0, { it.ect.toFloat() }),
    TPS("TPS — przepustnica", "TPS", "%", 0f, 100f, 0, { it.tps.toFloat() }),
    MAP("MAP — ciśnienie", "MAP", "mBar", 0f, 1000f, 0, { it.map.toFloat() }),
    BAT("Akumulator", "Akumulator", "V", 8f, 16f, 1, { it.bat.toFloat() }),
    SPEED("Prędkość", "Prędkość", "km/h", 0f, 200f, 0, { it.speed.toFloat() }),
    INJ("Wtrysk", "Wtrysk", "ms", 0f, 10f, 1, { it.inj.toFloat() }),
}

/** Active ECU session (transport + protocol object) shared by the live loop and DTC read. */
class LiveSession(val transport: Transport, val ecu: HondaEcu)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("rozłączono") }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<UsbDevice>>(emptyList()) }
    var dtcs by remember { mutableStateOf<List<Int>>(emptyList()) }
    var samples by remember { mutableStateOf(listOf<LiveSample>()) }
    var sampleTotal by remember { mutableStateOf(0) }      // absolute samples since connect
    var liveMetric by remember { mutableStateOf(LiveMetric.ECT) }

    // chart view state: pause freezes the chart; samples keep being recorded
    var chartPaused by remember { mutableStateOf(false) }
    var chartEndAbs by remember { mutableStateOf(0) }      // absolute index of the window end

    var liveSession by remember { mutableStateOf<LiveSession?>(null) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }
    var sessionToken by remember { mutableStateOf(0L) }
    val ioLock = remember { Mutex() }

    // self-update state (dialog opened from the top-bar menu)
    var menuOpen by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<Updater.UpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var updateProgress by remember { mutableStateOf(-1) }
    var updateBusy by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun refreshDevices() {
        // never let USB enumeration break the simulator / UI
        devices = runCatching { UsbSerialTransport.listAdapters(ctx) }.getOrElse { emptyList() }
    }

    fun disconnect() {
        sessionToken = System.nanoTime()   // invalidates the old coroutine's `finally`
        sessionJob?.cancel()
        sessionJob = null
        val s = liveSession
        liveSession = null
        runCatching { s?.transport?.close() }
        connected = false
        busy = false
        status = "rozłączono"
        samples = emptyList()
        sampleTotal = 0
        chartEndAbs = 0
        chartPaused = false
    }

    fun connect(useSim: Boolean, device: UsbDevice?) {
        if (busy) return
        disconnect()
        val token = System.nanoTime()
        sessionToken = token
        busy = true
        status = if (useSim) "łączę z symulatorem..." else "łączę USB..."
        sessionJob = scope.launch {
            try {
                val transport: Transport = if (useSim) {
                    SimTransport()
                } else {
                    val manager =
                        ctx.getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
                    UsbSerialTransport(manager, device ?: throw IllegalStateException("brak urządzenia USB"))
                }
                withContext(Dispatchers.IO) {
                    transport.open()
                    val ecu = HondaEcu(KLineLink(transport))
                    if (!ecu.wakeAndInit()) {
                        throw IllegalStateException("ECU nie odpowiedział (czy zapłon jest ON?)")
                    }
                    val table = ecu.detectLiveTable()
                    val session = LiveSession(transport, ecu)
                    withContext(Dispatchers.Main) {
                        liveSession = session
                        connected = true
                        busy = false
                        status = "połączono (${if (useSim) "SYMULATOR" else "USB"}, tabela 0x%02X)".format(table)
                    }
                    while (isActive) {
                        try {
                            val d = ioLock.withLock { ecu.readLive() }
                            val s = LiveSample(
                                rpm = (d["rpm"] ?: 0.0).toInt(),
                                ect = d["ect_c"] ?: 0.0,
                                tps = d["throttle_pct"] ?: 0.0,
                                map = (d["map_mbar"] ?: 0.0).toInt(),
                                bat = d["battery_v"] ?: 0.0,
                                speed = (d["speed_kmh"] ?: 0.0).toInt(),
                                inj = d["injector_ms"] ?: 0.0,
                                ign = d["ignition_deg"] ?: 0.0,
                            )
                            withContext(Dispatchers.Main) {
                                // data is ALWAYS recorded; the chart only follows when not paused
                                val next = samples + s
                                sampleTotal += 1
                                samples = if (next.size > MAX_SAMPLES) next.takeLast(MAX_SAMPLES) else next
                                if (!chartPaused) chartEndAbs = sampleTotal
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            try {
                                ecu.wakeAndInit()
                            } catch (_: Exception) {
                            }
                        }
                        delay(150)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    status = "BŁĄD: ${e.message?.take(120)}"
                    connected = false
                    liveSession = null
                }
            } finally {
                if (sessionToken == token) busy = false
            }
        }
    }

    fun readDtcs() {
        val session = liveSession
        if (!connected || busy || session == null) return
        busy = true
        scope.launch {
            try {
                val list = ioLock.withLock {
                    withContext(Dispatchers.IO) { session.ecu.readDtcs() }
                }
                dtcs = list
                status = "DTC odczytane: ${list.size}"
            } catch (e: Exception) {
                status = "BŁĄD DTC: ${e.message?.take(80)}"
            } finally {
                busy = false
            }
        }
    }

    fun toggleChartPause() {
        chartPaused = !chartPaused
        if (!chartPaused) chartEndAbs = sampleTotal   // resume: jump back to live
    }

    fun seekChart(endAbs: Int) {
        chartPaused = true                            // touching the scrollbar auto-pauses
        chartEndAbs = endAbs.coerceIn(0, sampleTotal)
    }

    fun checkUpdates(silent: Boolean) {
        if (updateChecking) return
        updateChecking = true
        if (!silent) updateStatus = "Sprawdzam aktualizacje..."
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    Updater.checkForUpdate(BuildConfig.VERSION_CODE)
                }
                updateInfo = info
                if (info == null) {
                    updateStatus = if (silent) "" else "Masz najnowszą wersję (${BuildConfig.VERSION_NAME})."
                } else {
                    updateStatus = "Dostępna wersja ${info.version} (masz ${BuildConfig.VERSION_NAME})."
                }
            } catch (e: Exception) {
                if (!silent) updateStatus = "Błąd sprawdzania: ${e.message?.take(100)}"
            } finally {
                updateChecking = false
            }
        }
    }

    fun installDownloaded() {
        val file = downloadedApk ?: return
        if (!Installer.canInstall(ctx)) {
            updateStatus = "Zezwól na instalację z tej aplikacji, wróć i kliknij \"Zainstaluj\" ponownie."
            runCatching { Installer.openInstallPermissionSettings(ctx) }
                .onFailure { updateStatus = "Nie udało się otworzyć ustawień: ${it.message?.take(80)}" }
            return
        }
        runCatching { Installer.installApk(ctx, file) }
            .onFailure { updateStatus = "Błąd instalatora: ${it.message?.take(80)}" }
    }

    fun downloadUpdate() {
        val info = updateInfo ?: return
        if (updateBusy) return
        val existing = downloadedApk
        if (existing != null && existing.isFile) {
            installDownloaded()
            return
        }
        updateBusy = true
        updateProgress = 0
        updateStatus = "Pobieram ${info.version}..."
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Updater.download(
                        info,
                        File(ctx.filesDir, "updates"),
                        onProgress = { pct, done, total ->
                            scope.launch(Dispatchers.Main) {
                                val p = pct.coerceIn(0, 100)
                                updateProgress = p
                                updateStatus = "Pobieranie $p%" +
                                    if (total > 0) " (${done / 1048576} / ${total / 1048576} MB)" else ""
                            }
                        },
                    )
                }
                downloadedApk = file
                updateProgress = 100
                updateStatus = "Pobrano wersję ${info.version}."
                installDownloaded()
            } catch (e: Exception) {
                updateProgress = -1
                updateStatus = "Błąd pobierania: ${e.message?.take(100)}"
            } finally {
                updateBusy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshDevices()
        checkUpdates(silent = true)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Honda Diagnostic Tool") },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Text("⋮", fontSize = 24.sp)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (!connected) {
                                DropdownMenuItem(
                                    text = { Text("SYMULATOR") },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connect(true, null)
                                    },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Rozłącz") },
                                    onClick = {
                                        menuOpen = false
                                        disconnect()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Odśwież USB") },
                                enabled = !busy,
                                onClick = {
                                    menuOpen = false
                                    refreshDevices()
                                },
                            )
                            devices.forEach { dev ->
                                DropdownMenuItem(
                                    text = { Text("Połącz USB: ${dev.deviceName}") },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connect(false, dev)
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Aktualizacje…") },
                                onClick = {
                                    menuOpen = false
                                    showUpdates = true
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Row(
                    Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("📈" to "LIVE", "⚠" to "DTC").forEachIndexed { i, (icon, label) ->
                        val selected = tab == i
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(
                                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                                    else Color.Transparent
                                )
                                .clickable { tab = i },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(icon, fontSize = 14.sp)
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .padding(12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            when (tab) {
                0 -> LiveTab(
                    samples = samples,
                    sampleTotal = sampleTotal,
                    chartEndAbs = chartEndAbs,
                    chartPaused = chartPaused,
                    onTogglePause = { toggleChartPause() },
                    onSeek = { seekChart(it) },
                    liveMetric = liveMetric,
                    onMetricChange = { liveMetric = it },
                    status = status,
                )
                else -> DtcTab(connected, dtcs, onRead = { readDtcs() })
            }
        }
    }

    // -- updates dialog (opened from the top-bar menu) ------------------------
    val info = updateInfo
    if (showUpdates) {
        AlertDialog(
            onDismissRequest = { showUpdates = false },
            title = { Text("Aktualizacje") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Zainstalowana wersja: ${BuildConfig.VERSION_NAME}")
                    if (updateStatus.isNotEmpty()) {
                        Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                    }
                    if (updateProgress in 0..100) {
                        LinearProgressIndicator(
                            progress = { updateProgress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (info != null) {
                        val notes = info.notesPl.ifBlank { info.notesEn }
                        if (notes.isNotBlank()) {
                            Text(notes, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        "Źródło: http://88.156.223.110/android/ (weryfikacja SHA-256). " +
                            "Android poprosi o zgodę na instalację nieznanej aplikacji.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { checkUpdates(silent = false) },
                        enabled = !updateChecking,
                    ) {
                        Text(if (updateChecking) "Sprawdzam..." else "Sprawdź aktualizacje")
                    }
                    if (info != null) {
                        Button(
                            onClick = {
                                if (downloadedApk?.isFile == true) installDownloaded() else downloadUpdate()
                            },
                            enabled = !updateBusy,
                        ) {
                            Text(
                                when {
                                    downloadedApk?.isFile == true -> "Zainstaluj ${info.version}"
                                    updateBusy -> "Pobieram..."
                                    else -> "Pobierz ${info.version}"
                                }
                            )
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdates = false }) { Text("Zamknij") }
            },
        )
    }
}

@Composable
fun LiveTab(
    samples: List<LiveSample>,
    sampleTotal: Int,
    chartEndAbs: Int,
    chartPaused: Boolean,
    onTogglePause: () -> Unit,
    onSeek: (Int) -> Unit,
    liveMetric: LiveMetric,
    onMetricChange: (LiveMetric) -> Unit,
    status: String,
) {
    val last = samples.lastOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // -- status: single line (connection buttons live in the top-bar menu) --
        Text(
            "Status: $status",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth(),
        )

        // -- live values: 3 columns x 3 rows, "parameter value unit" per line --
        val cells = listOf(
            "RPM" to "${last?.rpm ?: "—"}",
            "ECT" to (last?.let { "%.1f °C".format(it.ect) } ?: "—"),
            "TPS" to (last?.let { "%.1f %%".format(it.tps) } ?: "—"),
            "MAP" to (last?.let { "${it.map} mBar" } ?: "—"),
            "Akumulator" to (last?.let { "%.1f V".format(it.bat) } ?: "—"),
            "Prędkość" to (last?.let { "${it.speed} km/h" } ?: "—"),
            "Wtrysk" to (last?.let { "%.1f ms".format(it.inj) } ?: "—"),
            "Zapłon" to (last?.let { "%.1f °".format(it.ign) } ?: "—"),
            "Próbki" to "${samples.size}",
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cells.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (name, value) ->
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                name,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                value,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // -- second (blue) value selector -------------------------------------
        var metricMenuOpen by remember { mutableStateOf(false) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Druga wartość:", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { metricMenuOpen = true }) {
                    Text("${liveMetric.short} ▾")
                }
                DropdownMenu(expanded = metricMenuOpen, onDismissRequest = { metricMenuOpen = false }) {
                    LiveMetric.entries.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m.label) },
                            onClick = {
                                onMetricChange(m)
                                metricMenuOpen = false
                            },
                        )
                    }
                }
            }
        }

        // -- one chart: red RPM + blue selected value, pause + scrollbar ------
        DualLiveChart(
            samples = samples,
            totalSamples = sampleTotal,
            endAbs = chartEndAbs,
            paused = chartPaused,
            metric = liveMetric,
            onTogglePause = onTogglePause,
            onSeek = onSeek,
        )
    }
}

/**
 * Single chart on a black background with two Y axes:
 *  - red  = RPM (left axis, 0..RPM_MAX)
 *  - blue = selected metric (right axis, its own range/unit)
 *
 * Shows a window of CHART_WINDOW samples ending at [endAbs] (or at the newest
 * sample when not paused). Pause / "Wznów" button + horizontal scrollbar
 * (touching the scrollbar auto-pauses; recording keeps running in background).
 */
@Composable
fun DualLiveChart(
    samples: List<LiveSample>,
    totalSamples: Int,
    endAbs: Int,
    paused: Boolean,
    metric: LiveMetric,
    onTogglePause: () -> Unit,
    onSeek: (Int) -> Unit,
) {
    val base = (totalSamples - samples.size).coerceAtLeast(0)
    val lo = minOf(totalSamples, base + CHART_WINDOW)
    val hi = totalSamples
    val curEnd = (if (paused) endAbs else totalSamples).coerceIn(lo, hi)
    val winStart = maxOf(base, curEnd - CHART_WINDOW)
    val from = (winStart - base).coerceIn(0, samples.size)
    val to = (curEnd - base).coerceIn(from, samples.size)
    val shown = if (to > from) samples.subList(from, to) else emptyList()
    val rpmVals = shown.map { it.rpm.toFloat() }
    val metVals = shown.map { metric.pick(it) }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.Black),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("■ RPM", color = RPM_COLOR, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(12.dp))
                Text(
                    "■ ${metric.short} [${metric.unit}]",
                    color = METRIC_COLOR,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.weight(1f))
                if (paused) {
                    Text("PAUZA", color = Color(0xFFFFD60A), style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(Modifier.fillMaxWidth().height(190.dp)) {
                // left axis: RPM (red)
                Column(
                    Modifier.fillMaxHeight().width(42.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    for (i in 4 downTo 0) {
                        Text(
                            "%.0f".format(RPM_MAX * i / 4f),
                            color = RPM_COLOR,
                            fontSize = 10.sp,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                    val w = size.width
                    val h = size.height
                    val grid = Color(0x33FFFFFF)
                    val axisColor = Color(0xCCFFFFFF)
                    for (i in 1..3) {
                        val y = h * i / 4f
                        drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                        val x = w * i / 4f
                        drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                    }
                    drawRect(axisColor, topLeft = Offset.Zero, size = Size(w, h), style = Stroke(width = 2f))

                    if (rpmVals.size >= 2) {
                        val n = rpmVals.size
                        val span = (metric.yMax - metric.yMin).coerceAtLeast(1f)
                        fun px(i: Int) = w * i / (n - 1).toFloat()
                        fun pyRpm(v: Float) = h - (v / RPM_MAX).coerceIn(0f, 1f) * h
                        fun pyMet(v: Float) = h - ((v - metric.yMin) / span).coerceIn(0f, 1f) * h
                        for (i in 1 until n) {
                            drawLine(
                                RPM_COLOR,
                                Offset(px(i - 1), pyRpm(rpmVals[i - 1])),
                                Offset(px(i), pyRpm(rpmVals[i])),
                                strokeWidth = 3f,
                            )
                        }
                        for (i in 1 until n) {
                            drawLine(
                                METRIC_COLOR,
                                Offset(px(i - 1), pyMet(metVals[i - 1])),
                                Offset(px(i), pyMet(metVals[i])),
                                strokeWidth = 3f,
                            )
                        }
                        drawCircle(RPM_COLOR, radius = 4f, center = Offset(px(n - 1), pyRpm(rpmVals[n - 1])))
                        drawCircle(METRIC_COLOR, radius = 4f, center = Offset(px(n - 1), pyMet(metVals[n - 1])))
                    }
                }
                Spacer(Modifier.width(4.dp))
                // right axis: selected metric (blue)
                Column(
                    Modifier.fillMaxHeight().width(44.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start,
                ) {
                    for (i in 4 downTo 0) {
                        val v = metric.yMin + (metric.yMax - metric.yMin) * (i / 4f)
                        Text(
                            "%.${metric.decimals}f".format(v),
                            color = METRIC_COLOR,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(start = 46.dp, end = 48.dp)) {
                Text("−${shown.size} próbek", color = Color(0xFFAAAAAA), fontSize = 10.sp)
                Spacer(Modifier.weight(1f))
                Text("teraz", color = Color(0xFFAAAAAA), fontSize = 10.sp)
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onTogglePause, enabled = totalSamples > 0) {
                    Text(if (paused) "▶ Wznów" else "⏸ Pauza")
                }
                if (hi > lo) {
                    Slider(
                        value = curEnd.toFloat(),
                        onValueChange = { onSeek(it.roundToInt()) },
                        valueRange = lo.toFloat()..hi.toFloat(),
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = METRIC_COLOR,
                            inactiveTrackColor = Color(0xFF555555),
                        ),
                    )
                } else {
                    Slider(
                        value = 0f,
                        onValueChange = {},
                        valueRange = 0f..1f,
                        enabled = false,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = METRIC_COLOR,
                            inactiveTrackColor = Color(0xFF555555),
                        ),
                    )
                }
            }
            Text(
                "Próbki w buforze: ${samples.size} / $MAX_SAMPLES",
                color = Color(0xFFAAAAAA),
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
fun DtcTab(connected: Boolean, dtcs: List<Int>, onRead: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRead, enabled = connected) { Text("Odczytaj DTC") }
        }
        if (dtcs.isEmpty()) Text("Brak kodów błędów (albo brak połączenia)")
        dtcs.forEach { code ->
            Text("DTC: 0x%02X".format(code), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "Pełna diagnostyka, zapis ROM i replay — w wersji na laptopa.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
