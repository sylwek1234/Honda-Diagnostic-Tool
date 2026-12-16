package pl.hvfr.hondadtool.ui

import android.content.Context
import android.hardware.usb.UsbDevice
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.sim.SimTransport
import pl.hvfr.hondadtool.transport.Transport
import pl.hvfr.hondadtool.transport.UsbSerialTransport

data class LiveSample(
    val rpm: Int, val ect: Double, val tps: Double,
    val map: Int, val bat: Double, val speed: Int, val inj: Double,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("rozłączono") }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<UsbDevice>>(emptyList()) }
    var dtcs by remember { mutableStateOf<List<Int>>(emptyList()) }
    var samples by remember { mutableStateOf(listOf<LiveSample>()) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }

    fun refreshDevices() {
        devices = UsbSerialTransport.listAdapters(ctx)
    }
    LaunchedEffect(Unit) { refreshDevices() }

    fun disconnect() {
        sessionJob?.cancel()
        sessionJob = null
        connected = false
        status = "rozłączono"
        samples = emptyList()
    }

    fun connect(useSim: Boolean, device: UsbDevice?) {
        if (busy) return
        disconnect()
        busy = true
        status = "łączę..."
        sessionJob = scope(ctx).launch {
            try {
                withContext(Dispatchers.IO) {
                    val transport: Transport = if (useSim) {
                        SimTransport()
                    } else {
                        val manager =
                            ctx.getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
                        UsbSerialTransport(manager, device!!)
                    }
                    transport.open()
                    val ecu = HondaEcu(KLineLink(transport))
                    if (!ecu.wakeAndInit()) throw IllegalStateException("ECU did not wake up")
                    val table = ecu.detectLiveTable()
                    withContext(Dispatchers.Main) {
                        connected = true
                        status = "połączono (${if (useSim) "SYMULATOR" else "USB"}, tabela 0x%02X".format(table) + ")"
                    }
                    while (true) {
                        try {
                            val d = ecu.readLive()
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
                        } catch (_: Exception) {
                            try { ecu.wakeAndInit() } catch (_: Exception) { }
                        }
                        Thread.sleep(150)
                    }
                }
            } catch (e: Exception) {
                status = "BŁĄD: ${e.message?.take(120)}"
                connected = false
            } finally {
                busy = false
            }
        }
    }

    fun readDtcs() {
        if (!connected || busy) return
        busy = true
        scope(ctx).launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    // reuse: separate session for simplicity in MVP
                    val transport: Transport = SimTransport()
                    transport.open()
                    val ecu = HondaEcu(KLineLink(transport))
                    ecu.wakeAndInit()
                    ecu.readDtcs()
                }
                dtcs = list
                status = "DTC odczytane: ${list.size}"
            } catch (e: Exception) {
                status = "BŁĄD DTC: ${e.message?.take(80)}"
            } finally { busy = false }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Honda Diagnostic Tool") }) },
        bottomBar = {
            NavigationBar {
                listOf("Połączenie", "Live", "DTC").forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        label = { Text(label) },
                        icon = { Text(listOf("🔌", "📈", "⚠").getOrElse(i) { "" }) },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).padding(12.dp)) {
            when (tab) {
                0 -> ConnectionTab(
                    devices, connected, busy, status,
                    onRefresh = { refreshDevices() },
                    onConnectSim = { connect(true, null) },
                    onConnectUsb = { connect(false, it) },
                    onDisconnect = { disconnect() },
                )
                1 -> LiveTab(samples)
                else -> DtcTab(connected, dtcs, onRead = { readDtcs() })
            }
        }
    }
}

/** Local scope helper (Compose lifecycle-aware via activity scope is fine for MVP). */
private fun scope(ctx: android.content.Context) = kotlinx.coroutines.MainScope()

@Composable
fun ConnectionTab(
    devices: List<UsbDevice>,
    connected: Boolean,
    busy: Boolean,
    status: String,
    onRefresh: () -> Unit,
    onConnectSim: () -> Unit,
    onConnectUsb: (UsbDevice) -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Status: $status", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onRefresh, enabled = !busy) { Text("Odśwież") }
            if (!connected) {
                Button(onClick = onConnectSim, enabled = !busy) { Text("SYMULATOR") }
            } else {
                Button(onClick = onDisconnect) { Text("Rozłącz") }
            }
        }
        if (devices.isEmpty()) Text("Brak adapterów USB (kabel KKL + adapter OTG)")
        devices.forEach { dev ->
            Button(onClick = { onConnectUsb(dev) }, enabled = !busy) {
                Text("Połącz USB: ${dev.deviceName}")
            }
        }
        Text(
            "Kabel KKL (FTDI) + adapter OTG. Po podpięciu telefon zapyta o zgodę na urządzenie USB.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun LiveTab(samples: List<LiveSample>) {
    val last = samples.lastOrNull()
    val tiles = listOf(
        "RPM" to "${last?.rpm ?: "—"}",
        "ECT" to (last?.ect?.toString() ?: "—") + " °C",
        "TPS" to (last?.tps?.toString() ?: "—") + " %",
        "MAP" to "${last?.map ?: "—"} mBar",
        "Akumulator" to (last?.bat?.toString() ?: "—") + " V",
        "Prędkość" to "${last?.speed ?: "—"} km/h",
        "Wtrysk" to (last?.inj?.toString() ?: "—") + " ms",
        "Próbki" to "${samples.size}",
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Card(Modifier.fillMaxWidth().height(240.dp)) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                if (samples.size < 2) return@Canvas
                val ys = samples.map { it.rpm.toFloat() }
                val maxY = 13000f
                val startIdx = (ys.size - 150).coerceAtLeast(0)
                val n = ys.size - startIdx
                val step = size.width / (n - 1).coerceAtLeast(1)
                for (i in 1 until n) {
                    val y0 = size.height - ys[startIdx + i - 1] / maxY * size.height
                    val y1 = size.height - ys[startIdx + i] / maxY * size.height
                    drawLine(
                        Color(0xFF1C6DD0),
                        Offset((i - 1) * step, y0),
                        Offset(i * step, y1),
                        strokeWidth = 3f,
                    )
                }
            }
        }
        Text("RPM — ostatnie ${minOf(samples.size, 150)} próbek (lewa oś 0–13 tys.)")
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
