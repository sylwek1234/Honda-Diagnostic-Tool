package pl.hvfr.hondadtool.ui

import android.content.Context
import android.hardware.usb.UsbDevice
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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

data class LiveSample(
    val rpm: Int, val ect: Double, val tps: Double,
    val map: Int, val bat: Double, val speed: Int, val inj: Double,
)

/** Second chart: metric selectable by the user next to the fixed RPM chart. */
enum class LiveMetric(
    val label: String,
    val unit: String,
    val yMin: Float,
    val yMax: Float,
    val decimals: Int,
    val pick: (LiveSample) -> Float,
) {
    ECT("ECT — temperatura cieczy", "°C", 0f, 120f, 0, { it.ect.toFloat() }),
    TPS("TPS — przepustnica", "%", 0f, 100f, 0, { it.tps.toFloat() }),
    MAP("MAP — ciśnienie", "mBar", 0f, 1000f, 0, { it.map.toFloat() }),
    BAT("Akumulator", "V", 8f, 16f, 1, { it.bat.toFloat() }),
    SPEED("Prędkość", "km/h", 0f, 200f, 0, { it.speed.toFloat() }),
    INJ("Wtrysk", "ms", 0f, 10f, 1, { it.inj.toFloat() }),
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
    var liveMetric by remember { mutableStateOf(LiveMetric.ECT) }

    var liveSession by remember { mutableStateOf<LiveSession?>(null) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }
    var sessionToken by remember { mutableStateOf(0L) }
    val ioLock = remember { Mutex() }

    // self-update state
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
                            )
                            withContext(Dispatchers.Main) {
                                samples = (samples + s).takeLast(600)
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
        topBar = { TopAppBar(title = { Text("Honda Diagnostic Tool") }) },
        bottomBar = {
            NavigationBar {
                listOf("LIVE", "DTC").forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        label = { Text(label) },
                        icon = { Text(listOf("📈", "⚠").getOrElse(i) { "" }) },
                    )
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
                    liveMetric = liveMetric,
                    onMetricChange = { liveMetric = it },
                    versionName = BuildConfig.VERSION_NAME,
                    devices = devices,
                    connected = connected,
                    busy = busy,
                    status = status,
                    onRefresh = { refreshDevices() },
                    onConnectSim = { connect(true, null) },
                    onConnectUsb = { connect(false, it) },
                    onDisconnect = { disconnect() },
                    updateChecking = updateChecking,
                    updateInfo = updateInfo,
                    updateStatus = updateStatus,
                    updateProgress = updateProgress,
                    updateBusy = updateBusy,
                    hasApk = downloadedApk?.isFile == true,
                    onCheckUpdate = { checkUpdates(silent = false) },
                    onDownloadUpdate = { downloadUpdate() },
                    onInstallUpdate = { installDownloaded() },
                )
                else -> DtcTab(connected, dtcs, onRead = { readDtcs() })
            }
        }
    }
}

@Composable
fun LiveTab(
    samples: List<LiveSample>,
    liveMetric: LiveMetric,
    onMetricChange: (LiveMetric) -> Unit,
    versionName: String,
    devices: List<UsbDevice>,
    connected: Boolean,
    busy: Boolean,
    status: String,
    onRefresh: () -> Unit,
    onConnectSim: () -> Unit,
    onConnectUsb: (UsbDevice) -> Unit,
    onDisconnect: () -> Unit,
    updateChecking: Boolean,
    updateInfo: Updater.UpdateInfo?,
    updateStatus: String,
    updateProgress: Int,
    updateBusy: Boolean,
    hasApk: Boolean,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
) {
    val last = samples.lastOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // -- connection controls (moved here from the old Connection tab) ------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Status: $status", style = MaterialTheme.typography.titleMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onRefresh, enabled = !busy) { Text("Odśwież") }
                    if (!connected) {
                        Button(onClick = onConnectSim, enabled = !busy) { Text("SYMULATOR") }
                    } else {
                        Button(onClick = onDisconnect) { Text("Rozłącz") }
                    }
                }
                if (devices.isEmpty()) {
                    Text(
                        "Brak adapterów USB (kabel KKL + adapter OTG)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    devices.forEach { dev ->
                        Button(onClick = { onConnectUsb(dev) }, enabled = !busy) {
                            Text("Połącz USB: ${dev.deviceName}")
                        }
                    }
                }
                Text(
                    "SYMULATOR działa bez kabla i bez ECU — pełny podgląd live (wirtualne ECU).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // -- live tiles --------------------------------------------------------
        val tiles = listOf(
            "RPM" to "${last?.rpm ?: "—"}",
            "ECT" to (last?.let { "%.1f".format(it.ect) } ?: "—") + " °C",
            "TPS" to (last?.let { "%.1f".format(it.tps) } ?: "—") + " %",
            "MAP" to "${last?.map ?: "—"} mBar",
            "Akumulator" to (last?.let { "%.1f".format(it.bat) } ?: "—") + " V",
            "Prędkość" to "${last?.speed ?: "—"} km/h",
            "Wtrysk" to (last?.let { "%.1f".format(it.inj) } ?: "—") + " ms",
            "Próbki" to "${samples.size}",
        )
        tiles.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, value) ->
                    Card(Modifier.weight(1f)) {
                        Column(Modifier.padding(6.dp)) {
                            Text(name, style = MaterialTheme.typography.labelSmall)
                            Text(value, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        // -- chart 1: RPM ------------------------------------------------------
        LiveChart(
            title = "RPM",
            unit = "obr/min",
            values = samples.map { it.rpm.toFloat() },
            yMin = 0f,
            yMax = 12000f,
            decimals = 0,
            color = Color(0xFF1C6DD0),
        )

        // -- chart 2: selectable metric ---------------------------------------
        var menuOpen by remember { mutableStateOf(false) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Drugi wykres:", style = MaterialTheme.typography.labelLarge)
            Box {
                OutlinedButton(onClick = { menuOpen = true }) {
                    Text("${liveMetric.label} ▾")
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
        LiveChart(
            title = liveMetric.label,
            unit = liveMetric.unit,
            values = samples.map { liveMetric.pick(it) },
            yMin = liveMetric.yMin,
            yMax = liveMetric.yMax,
            decimals = liveMetric.decimals,
            color = Color(0xFFD0581C),
        )

        // -- self-update card ------------------------------------------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Aktualizacje — zainstalowana wersja $versionName",
                    style = MaterialTheme.typography.titleSmall,
                )
                if (updateStatus.isNotEmpty()) {
                    Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                }
                if (updateProgress in 0..100) {
                    LinearProgressIndicator(
                        progress = { updateProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onCheckUpdate, enabled = !updateChecking) {
                        Text(if (updateChecking) "Sprawdzam..." else "Sprawdź aktualizacje")
                    }
                    if (updateInfo != null) {
                        Button(
                            onClick = if (hasApk) onInstallUpdate else onDownloadUpdate,
                            enabled = !updateBusy,
                        ) {
                            Text(
                                when {
                                    hasApk -> "Zainstaluj ${updateInfo.version}"
                                    updateBusy -> "Pobieram..."
                                    else -> "Pobierz ${updateInfo.version}"
                                }
                            )
                        }
                    }
                }
                if (updateInfo != null) {
                    val notes = updateInfo.notesPl.ifBlank { updateInfo.notesEn }
                    if (notes.isNotBlank()) {
                        Text(notes, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "Aktualizacje pochodzą z http://88.156.223.110/android/ (weryfikacja SHA-256). " +
                        "Android poprosi o zgodę na instalację nieznanej aplikacji.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * Line chart with visible axes, grid and tick labels (min/mid/max values on the
 * Y axis, "oldest -> now" on X). Shows the last 150 samples.
 */
@Composable
fun LiveChart(
    title: String,
    unit: String,
    values: List<Float>,
    yMin: Float,
    yMax: Float,
    decimals: Int,
    color: Color,
) {
    val shown = values.takeLast(150)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Text("$title [$unit]", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().height(170.dp)) {
                // Y axis labels: yMax at top, yMin at bottom (5 ticks)
                Column(
                    Modifier.fillMaxHeight().width(46.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    for (i in 4 downTo 0) {
                        val v = yMin + (yMax - yMin) * (i / 4f)
                        Text(
                            "%.${decimals}f".format(v),
                            fontSize = 10.sp,
                            color = Color(0xFF666666),
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                    val axisColor = Color(0xFF444444)
                    val gridColor = Color(0x22666666)
                    val w = size.width
                    val h = size.height
                    // horizontal grid + Y ticks (4 intervals)
                    for (i in 0..4) {
                        val y = h * i / 4f
                        if (i in 1..3) drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                        drawLine(axisColor, Offset(0f, y), Offset(7f, y), strokeWidth = 2f)
                    }
                    // vertical grid + X ticks
                    for (i in 0..4) {
                        val x = w * i / 4f
                        if (i in 1..3) drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                        drawLine(axisColor, Offset(x, h), Offset(x, h - 7f), strokeWidth = 2f)
                    }
                    // axes: Y (left) and X (bottom)
                    drawLine(axisColor, Offset(0f, 0f), Offset(0f, h), strokeWidth = 2.5f)
                    drawLine(axisColor, Offset(0f, h), Offset(w, h), strokeWidth = 2.5f)

                    if (shown.size >= 2) {
                        val n = shown.size
                        val span = (yMax - yMin).coerceAtLeast(1f)
                        fun px(i: Int) = w * i / (n - 1).toFloat()
                        fun py(v: Float) = h - ((v - yMin) / span).coerceIn(0f, 1f) * h
                        for (i in 1 until n) {
                            drawLine(
                                color,
                                Offset(px(i - 1), py(shown[i - 1])),
                                Offset(px(i), py(shown[i])),
                                strokeWidth = 2.5f,
                            )
                        }
                        drawCircle(color, radius = 4f, center = Offset(px(n - 1), py(shown[n - 1])))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 50.dp, top = 2.dp)) {
                Text(
                    if (shown.size > 1) "−${shown.size} próbek" else "brak danych",
                    fontSize = 10.sp,
                    color = Color(0xFF666666),
                )
                Spacer(Modifier.weight(1f))
                Text("teraz", fontSize = 10.sp, color = Color(0xFF666666))
            }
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
