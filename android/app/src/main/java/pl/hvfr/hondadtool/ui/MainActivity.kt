package pl.hvfr.hondadtool.ui

import android.content.Context
import android.content.res.Configuration
import android.hardware.usb.UsbDevice
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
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
/** Slightly rounded corners for all buttons (instead of pill-shaped defaults). */
val BUTTON_SHAPE = RoundedCornerShape(8.dp)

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

/** Slice of history currently shown on the chart. */
data class ChartWindow(
    val base: Int,          // absolute index of samples[0]
    val lo: Int,            // minimum scrollbar value (absolute sample index)
    val hi: Int,            // newest absolute sample index (scrollbar maximum)
    val curEnd: Int,        // absolute end of the visible window (exclusive)
    val winStart: Int,      // absolute start of the visible window
    val shown: List<LiveSample>,
)

/**
 * Pure window calculation for the live chart.
 *
 * The scrollbar spans the WHOLE buffer (1..totalSamples), so it works right
 * after connecting. When paused, [endAbs] is kept exactly as it is — new
 * samples keep being recorded without moving the view. The visible window is
 * up to CHART_WINDOW samples ending at [curEnd]; only when the buffer
 * overflows (~9 min) and old samples are evicted is the view clamped forward.
 */
fun chartWindow(
    samples: List<LiveSample>,
    totalSamples: Int,
    endAbs: Int,
    paused: Boolean,
): ChartWindow {
    val base = (totalSamples - samples.size).coerceAtLeast(0)
    val hi = totalSamples
    val lo = if (hi > 0) 1 else 0
    val requested = if (paused) endAbs else hi
    val curEnd = when {
        hi == 0 -> 0
        base > 0 && requested <= base -> minOf(hi, base + CHART_WINDOW)
        else -> requested.coerceIn(minOf(hi, base + 1), hi)
    }
    val winStart = maxOf(base, curEnd - CHART_WINDOW)
    val from = (winStart - base).coerceIn(0, samples.size)
    val to = (curEnd - base).coerceIn(from, samples.size)
    val shown = if (to > from) samples.subList(from, to) else emptyList()
    return ChartWindow(base, lo, hi, curEnd, winStart, shown)
}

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
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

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
                                // data is ALWAYS recorded; the paused view is never touched here
                                val next = samples + s
                                sampleTotal += 1
                                samples = if (next.size > MAX_SAMPLES) next.takeLast(MAX_SAMPLES) else next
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
        if (chartPaused) {
            chartPaused = false                      // resume: follow live again
        } else {
            chartEndAbs = sampleTotal                // freeze the view at the current end
            chartPaused = true
        }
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
            Surface(tonalElevation = 3.dp, shadowElevation = 4.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(if (landscape) 42.dp else 46.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Honda Diagnostic Tool",
                        fontSize = if (landscape) 13.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (landscape) {
                        // Landscape: status line + second-value selector live in the title bar
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Status: $status",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        MetricSelector(liveMetric, { liveMetric = it }, compact = true)
                        Spacer(Modifier.width(2.dp))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(if (landscape) 34.dp else 40.dp),
                        ) {
                            Text("⋮", fontSize = if (landscape) 20.sp else 24.sp)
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
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(if (landscape) 30.dp else 38.dp),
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
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(icon, fontSize = if (landscape) 11.sp else 13.sp)
                                Text(
                                    label,
                                    fontSize = if (landscape) 11.sp else 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        if (landscape) {
            Box(
                Modifier
                    .padding(pad)
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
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
                        landscape = true,
                    )
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        DtcTab(connected, dtcs, onRead = { readDtcs() })
                    }
                }
            }
        } else {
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
                        landscape = false,
                    )
                    else -> DtcTab(connected, dtcs, onRead = { readDtcs() })
                }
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
                        shape = BUTTON_SHAPE,
                    ) {
                        Text(if (updateChecking) "Sprawdzam..." else "Sprawdź aktualizacje")
                    }
                    if (info != null) {
                        Button(
                            onClick = {
                                if (downloadedApk?.isFile == true) installDownloaded() else downloadUpdate()
                            },
                            enabled = !updateBusy,
                            shape = BUTTON_SHAPE,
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
                TextButton(onClick = { showUpdates = false }, shape = BUTTON_SHAPE) {
                    Text("Zamknij")
                }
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
    landscape: Boolean,
) {
    val view = chartWindow(samples, sampleTotal, chartEndAbs, chartPaused)
    // When paused (or scrubbing) the values show the sample at the viewed window end,
    // not the live one — the whole view freezes while recording continues in the background.
    val last = view.shown.lastOrNull() ?: samples.lastOrNull()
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

    if (landscape) {
        // Landscape: everything on one screen — parameters in a left column spread
        // evenly over the full height (larger font), chart on the right.
        // Status + second-value selector are in the top title bar.
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                Modifier.width(172.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                cells.forEach { (name, value) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            value,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            DualLiveChart(
                samples = samples,
                totalSamples = sampleTotal,
                endAbs = chartEndAbs,
                paused = chartPaused,
                metric = liveMetric,
                onTogglePause = onTogglePause,
                onSeek = onSeek,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                fillHeight = true,
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // -- status: single line (connection buttons live in the top-bar menu) --
            Text(
                "Status: $status",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth(),
            )

            // -- live values: 2 columns (portrait), "parameter value unit" per line --
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cells.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (name, value) ->
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    name,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    value,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            MetricSelector(liveMetric, onMetricChange, compact = false)

            DualLiveChart(
                samples = samples,
                totalSamples = sampleTotal,
                endAbs = chartEndAbs,
                paused = chartPaused,
                metric = liveMetric,
                onTogglePause = onTogglePause,
                onSeek = onSeek,
                modifier = Modifier.fillMaxWidth(),
                fillHeight = false,
            )
        }
    }
}

@Composable
fun MetricSelector(
    liveMetric: LiveMetric,
    onMetricChange: (LiveMetric) -> Unit,
    compact: Boolean,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!compact) {
            Text("Druga wartość:", style = MaterialTheme.typography.labelLarge)
        }
        Box {
            OutlinedButton(
                onClick = { menuOpen = true },
                shape = BUTTON_SHAPE,
                contentPadding = PaddingValues(
                    horizontal = if (compact) 8.dp else 16.dp,
                    vertical = 0.dp,
                ),
                modifier = if (compact) Modifier.height(28.dp) else Modifier,
            ) {
                Text("${liveMetric.short} ▾", fontSize = if (compact) 10.sp else 13.sp)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                LiveMetric.entries.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(m.label) },
                        onClick = {
                            onMetricChange(m)
                            menuOpen = false
                        },
                    )
                }
            }
        }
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
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
) {
    val view = chartWindow(samples, totalSamples, endAbs, paused)
    val curEnd = view.curEnd
    val lo = view.lo
    val hi = view.hi
    val shown = view.shown
    val rpmVals = shown.map { it.rpm.toFloat() }
    val metVals = shown.map { metric.pick(it) }
    val pad = if (fillHeight) 8.dp else 10.dp
    val gap = if (fillHeight) 4.dp else 6.dp

    Card(
        modifier,
        colors = CardDefaults.cardColors(containerColor = Color.Black),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
                .padding(pad),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "■ RPM",
                    color = RPM_COLOR,
                    fontSize = if (fillHeight) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "■ ${metric.short} [${metric.unit}]",
                    color = METRIC_COLOR,
                    fontSize = if (fillHeight) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                if (paused) {
                    Text(
                        "PAUZA",
                        color = Color(0xFFFFD60A),
                        fontSize = if (fillHeight) 11.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().then(
                    if (fillHeight) Modifier.weight(1f) else Modifier.height(190.dp)
                )
            ) {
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
                val label = if (shown.isEmpty()) "−0 próbek"
                else "${shown.size} próbek (${view.winStart + 1}–$curEnd z $hi)"
                Text(label, color = Color(0xFFAAAAAA), fontSize = 10.sp, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text(
                    if (paused) "zatrzymane" else "teraz",
                    color = Color(0xFFAAAAAA),
                    fontSize = 10.sp,
                    maxLines = 1,
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onTogglePause,
                    enabled = totalSamples > 0,
                    shape = BUTTON_SHAPE,
                    contentPadding = PaddingValues(
                        horizontal = if (fillHeight) 10.dp else 16.dp,
                        vertical = 0.dp,
                    ),
                    modifier = if (fillHeight) Modifier.height(32.dp) else Modifier,
                ) {
                    Text(
                        if (paused) "▶ Wznów" else "⏸ Pauza",
                        fontSize = if (fillHeight) 11.sp else 13.sp,
                    )
                }
                ChartScrollbar(
                    value = curEnd,
                    lo = lo,
                    hi = hi,
                    onSeek = onSeek,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!fillHeight) {
                Text(
                    "Próbki w buforze: ${samples.size} / $MAX_SAMPLES",
                    color = Color(0xFFAAAAAA),
                    fontSize = 10.sp,
                )
            }
        }
    }
}

/**
 * Wide, easy-to-grab horizontal scrollbar for the chart.
 *
 * 40 dp tall touch area across the full width, 26 dp visible thumb.
 * The position spans the whole sample history (lo..hi = 1..totalSamples).
 *
 * A single pointerInput handles both tap and drag (awaitEachGesture +
 * manual pointer loop). The coroutine is keyed on Unit and reads the latest
 * values through rememberUpdatedState, so incoming samples while paused
 * never cancel or restart an ongoing drag.
 */
@Composable
fun ChartScrollbar(
    value: Int,
    lo: Int,
    hi: Int,
    onSeek: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableStateOf(1f) }
    val curLo by rememberUpdatedState(lo)
    val curHi by rememberUpdatedState(hi)
    val curValue by rememberUpdatedState(value)
    val curOnSeek by rememberUpdatedState(onSeek)

    Box(
        modifier
            .height(40.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                val thumbR = 13.dp.toPx()
                fun seekAt(x: Float) {
                    val l = curLo
                    val h = curHi
                    if (h <= l) return
                    val usable = (widthPx - 2 * thumbR).coerceAtLeast(1f)
                    val frac = ((x - thumbR) / usable).coerceIn(0f, 1f)
                    curOnSeek((l + frac * (h - l)).roundToInt().coerceIn(l, h))
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val pointerId = down.id
                    seekAt(down.position.x)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        change.consume()
                        seekAt(change.position.x)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val trackH = 8.dp.toPx()
            val thumbR = 13.dp.toPx()
            val enabled = curHi > curLo
            val trackColor = Color(0xFF666666)
            val accent = if (enabled) METRIC_COLOR else Color(0xFF555555)
            val usable = (w - 2 * thumbR).coerceAtLeast(0f)

            // full track
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(thumbR, cy - trackH / 2f),
                size = Size(usable, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )

            val frac = if (enabled) {
                ((curValue - curLo).toFloat() / (curHi - curLo)).coerceIn(0f, 1f)
            } else 0f
            val thumbX = thumbR + frac * usable

            // active part of the track
            if (enabled) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(thumbR, cy - trackH / 2f),
                    size = Size((thumbX - thumbR).coerceAtLeast(0f), trackH),
                    cornerRadius = CornerRadius(trackH / 2f),
                )
            }

            // big thumb: white ring + coloured core
            drawCircle(
                color = if (enabled) Color.White else Color(0xFF888888),
                radius = thumbR,
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = accent,
                radius = thumbR * 0.55f,
                center = Offset(thumbX, cy),
            )
        }
    }
}

@Composable
fun DtcTab(connected: Boolean, dtcs: List<Int>, onRead: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRead, enabled = connected, shape = BUTTON_SHAPE) { Text("Odczytaj DTC") }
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
