package pl.hvfr.hondadtool.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.hvfr.hondadtool.BuildConfig
import pl.hvfr.hondadtool.core.DctGear
import pl.hvfr.hondadtool.core.HttpNet
import pl.hvfr.hondadtool.core.DtcDb
import pl.hvfr.hondadtool.core.EcuProfile
import pl.hvfr.hondadtool.core.EcuProfiles
import pl.hvfr.hondadtool.core.Flasher
import pl.hvfr.hondadtool.core.GearPos
import pl.hvfr.hondadtool.core.HondaEcu
import pl.hvfr.hondadtool.core.KLineLink
import pl.hvfr.hondadtool.core.TableScan
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.R
import pl.hvfr.hondadtool.session.AppLogger
import pl.hvfr.hondadtool.session.DtcEvent
import pl.hvfr.hondadtool.session.DtcReport
import pl.hvfr.hondadtool.session.FullLog
import pl.hvfr.hondadtool.session.LogArchive
import pl.hvfr.hondadtool.session.LiveLinkService
import pl.hvfr.hondadtool.session.RawTableRecord
import pl.hvfr.hondadtool.session.RideSummaryCalc
import pl.hvfr.hondadtool.session.RomDownloads
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SavedSession
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.SessionLog
import pl.hvfr.hondadtool.session.SessionRebuild
import pl.hvfr.hondadtool.session.SessionRecorder
import pl.hvfr.hondadtool.session.SampleSession
import pl.hvfr.hondadtool.session.SessionStore
import pl.hvfr.hondadtool.session.Sharing
import pl.hvfr.hondadtool.session.clampTps
import pl.hvfr.hondadtool.session.nowStamp
import pl.hvfr.hondadtool.session.replayIntervalMs
import pl.hvfr.hondadtool.session.toHexSpaced
import pl.hvfr.hondadtool.sim.SimTransport
import pl.hvfr.hondadtool.transport.TcpTransport
import pl.hvfr.hondadtool.transport.Transport
import pl.hvfr.hondadtool.transport.UsbSerialTransport
import pl.hvfr.hondadtool.update.Installer
import pl.hvfr.hondadtool.update.Updater
import java.io.File
import kotlin.math.roundToInt

private const val ACTION_USB_PERMISSION = "pl.hvfr.hondadtool.USB_PERMISSION"

/** How many samples the live loop keeps in memory (~9 min at 150 ms). */
const val MAX_SAMPLES = 3600
/** How long a dead ECU link is tolerated before the session is saved and auto-reconnect kicks in. */
const val ECU_LOST_GRACE_MS = 180_000L
/** How many samples fit on one chart screen (~22 s at 150 ms). */
const val CHART_WINDOW = 150
const val RPM_MAX = 12000f
val RPM_COLOR = Color(0xFFFF453A)
val METRIC_COLOR = Color(0xFF0A84FF)
/** Neutral dark slate for buttons and controls on the chart (replaces violet/purple). */
val BUTTON_BG = Color(0xFF2C2C2E)
val BUTTON_CONTENT = Color(0xFFFFFFFF)
/** Slightly rounded corners for all buttons (instead of pill-shaped defaults). */
val BUTTON_SHAPE = RoundedCornerShape(8.dp)

/**
 * Grey Material schemes: the default purple of primary/secondary/tertiary
 * (e.g. light-purple close buttons in dark mode) is replaced by grey shades,
 * and the slightly purple-tinted surfaces become neutral greys.
 */
private val LightGreyScheme = lightColorScheme(
    primary = Color(0xFF54575C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E4E8),
    onPrimaryContainer = Color(0xFF1C1C1E),
    secondary = Color(0xFF54575C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E4E8),
    onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFF54575C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE2E4E8),
    onTertiaryContainer = Color(0xFF1C1C1E),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF1C1C1E),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF1C1C1E),
    surfaceVariant = Color(0xFFE8E8EA),
    onSurfaceVariant = Color(0xFF44474B),
    outline = Color(0xFF76797E),
)

private val DarkGreyScheme = darkColorScheme(
    primary = Color(0xFFB7BBC2),
    onPrimary = Color(0xFF1C1C1E),
    primaryContainer = Color(0xFF3A3C40),
    onPrimaryContainer = Color(0xFFE4E6EA),
    secondary = Color(0xFFB7BBC2),
    onSecondary = Color(0xFF1C1C1E),
    secondaryContainer = Color(0xFF3A3C40),
    onSecondaryContainer = Color(0xFFE4E6EA),
    tertiary = Color(0xFFB7BBC2),
    onTertiary = Color(0xFF1C1C1E),
    tertiaryContainer = Color(0xFF3A3C40),
    onTertiaryContainer = Color(0xFFE4E6EA),
    background = Color(0xFF17181A),
    onBackground = Color(0xFFE4E6EA),
    surface = Color(0xFF17181A),
    onSurface = Color(0xFFE4E6EA),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFC2C4C8),
    outline = Color(0xFF8E9094),
)

data class LiveSample(
    val rpm: Int, val ect: Double, val tps: Double,
    val map: Int, val bat: Double, val speed: Int, val inj: Double, val ign: Double,
    val iat: Double = 0.0, val fuel: Double = 0.0,
    val gear: Int? = null,   // raw byte[2] of table 0xD1 (real gear position)
    val ts: Double = 0.0,    // wall-clock seconds (set by the live loop)
)

/** Chart series: both the left (red) and right (blue) value are selectable by the user. */
enum class LiveMetric(
    val label: String,
    val short: String,
    val unit: String,
    val yMin: Float,
    val yMax: Float,
    val decimals: Int,
    val pick: (LiveSample) -> Float,
) {
    // Order matches the live parameters list (RPM, Prędkość, TPS, MAP, Wtrysk, [Zapłon], ECT,
    // IAT, Akumulator, Paliwo/Spalanie) — the axis selectors list them in this order.
    // Paliwo (L/h) and Spalanie (L/100) stay as separate CHART series: a single axis
    // cannot switch units mid-chart, while the parameters list merges them (fuelDisplay).
    RPM("RPM — obroty silnika", "RPM", "obr/min", 0f, RPM_MAX, 0, { it.rpm.toFloat() }),
    SPEED("Prędkość", "Prędkość", "km/h", 0f, 200f, 0, { it.speed.toFloat() }),
    TPS("TPS — przepustnica", "TPS", "%", 0f, 100f, 0, { it.tps.toFloat() }),
    MAP("MAP — ciśnienie", "MAP", "mBar", 0f, 1000f, 0, { it.map.toFloat() }),
    INJ("Wtrysk", "Wtrysk", "ms", 0f, 10f, 1, { it.inj.toFloat() }),
    ECT("ECT — temperatura cieczy", "ECT", "°C", 0f, 120f, 0, { it.ect.toFloat() }),
    IAT("IAT — temperatura dolotu", "IAT", "°C", -40f, 80f, 0, { it.iat.toFloat() }),
    BAT("Akumulator", "Akumulator", "V", 8f, 16f, 1, { it.bat.toFloat() }),
    FUEL("Zużycie paliwa", "Paliwo", "L/h", 0f, 20f, 1, { it.fuel.toFloat() }),
    L100("Spalanie — L/100 km", "Spalanie", "L/100", 0f, 30f, 1, {
        if (it.speed > 1) (it.fuel * 100.0 / it.speed).toFloat() else Float.NaN
    }),
}

/** Active ECU session (transport + protocol object) shared by the live loop and DTC read. */
class LiveSession(val transport: Transport, val ecu: HondaEcu)

/** Active replay of a saved session (samples pre-mapped for the chart). */
data class ReplayState(
    val session: SavedSession,
    val samples: List<LiveSample>,
    val index: Int,          // number of replay samples shown (1..samples.size)
    val playing: Boolean,
    val dtMs: Long,
)

private fun SampleRecord.toLiveSample() =
    LiveSample(rpm, ect, tps, map, bat, speed, inj, ign, iat, fuel, gear, ts)

private fun LiveSample.toRecord(ts: Double) =
    SampleRecord(ts, rpm, ect, tps, map, bat, speed, inj, ign, iat, fuel, gear)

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

/**
 * Merged fuel readout for the parameters list: standing (speed 0) shows the
 * instantaneous flow in L/h, moving shows consumption in L/100 km.
 */
fun fuelDisplay(fuel: Double, speed: Int): String =
    if (speed > 0) "%.1f L/100".format(fuel * 100.0 / speed)
    else "%.1f L/h".format(fuel)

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
    remember { AppLogger.init(ctx.filesDir) }
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // rememberSaveable: the file picker (DocumentsUI) can recreate the activity
    // on return — the user must land back on the ROM tab, not the live chart.
    var tab by rememberSaveable { mutableStateOf(0) }
    var status by remember { mutableStateOf("rozłączono") }
    var connected by remember { mutableStateOf(false) }
    var connectedSim by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<UsbDevice>>(emptyList()) }
    var dtcs by remember { mutableStateOf<List<Int>>(emptyList()) }
    var samples by remember { mutableStateOf(listOf<LiveSample>()) }
    var sampleTotal by remember { mutableStateOf(0) }      // absolute samples since connect

    // chart view state: pause freezes the chart; samples keep being recorded
    var chartPaused by remember { mutableStateOf(false) }
    var chartEndAbs by remember { mutableStateOf(0) }      // absolute index of the window end

    var liveSession by remember { mutableStateOf<LiveSession?>(null) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }
    var sessionToken by remember { mutableStateOf(0L) }
    var lastUsbDevice by remember { mutableStateOf<UsbDevice?>(null) }
    // autoconnect supervisor: armed = keep retrying while the cable stays attached
    var autoConnectArmed by remember { mutableStateOf(false) }
    // live ECU link state: false as soon as a read fails (top bar turns red at once)
    var ecuLinkUp by remember { mutableStateOf(false) }
    val ioLock = remember { Mutex() }

    // persistent session history (filesDir/sessions/*.hvfr) + replay state
    val sessionStore = remember { SessionStore(File(ctx.filesDir, "sessions"), BuildConfig.VERSION_NAME) }
    val logArchive = remember { LogArchive(File(ctx.filesDir, "logs")) }
    val prefs = remember { ctx.getSharedPreferences("hvfr_settings", Context.MODE_PRIVATE) }

    // chart axes: the selection survives leaving the app (stored in prefs, saved on change)
    var liveLeft by remember {
        mutableStateOf(LiveMetric.entries.firstOrNull { it.name == prefs.getString("chart_left_metric", null) } ?: LiveMetric.RPM)
    }    // left (red) chart value
    var liveMetric by remember {
        mutableStateOf(LiveMetric.entries.firstOrNull { it.name == prefs.getString("chart_right_metric", null) } ?: LiveMetric.ECT)
    } // right (blue) chart value

    fun updateLiveLeft(m: LiveMetric) {
        liveLeft = m
        prefs.edit().putString("chart_left_metric", m.name).apply()
    }

    fun updateLiveRight(m: LiveMetric) {
        liveMetric = m
        prefs.edit().putString("chart_right_metric", m.name).apply()
    }

    // unique installation id: shown in "O programie" (tap to copy) and sent
    // in the header of every uploaded diagnostic log (APP-ID)
    val installId = remember {
        val existing = prefs.getString("install_id", null)
        val id = existing ?: java.util.UUID.randomUUID().toString()
        if (existing == null) prefs.edit().putString("install_id", id).apply()
        AppLogger.installId = id
        id
    }
    // saved language choice (live switch, no restart needed)
    remember { L10n.lang = prefs.getString("lang", "pl") ?: "pl"; true }
    // identify this installation to the server-side download logger (User-Agent)
    Updater.clientVersion = if (BuildConfig.UPDATE_CHANNEL == Updater.CHANNEL_DRAFT)
        BuildConfig.VERSION_NAME + "-draft" else BuildConfig.VERSION_NAME
    var saveSessions by remember { mutableStateOf(prefs.getBoolean("save_sessions", true)) }
    var saveLogs by remember { mutableStateOf(prefs.getBoolean("save_logs", true)) }
    var echoMode by remember { mutableStateOf(prefs.getBoolean("echo_mode", true)) }
    var autoconnect by remember { mutableStateOf(prefs.getBoolean("autoconnect", true)) }
    var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", false)) }
    // which live values are shown in the Live tab (max 8, user-configurable in Settings)
    var liveCells by remember {
        mutableStateOf(LiveCells.enabled(prefs.getStringSet("live_cells", null) ?: LiveCells.DEFAULT).toSet())
    }
    // table scanner (0x00-0xFF): progress, live report text, share payloads.
    // The last report is persisted (prefs + filesDir/scans/*.json|.txt), so a
    // restart does not throw it away — restored values keep Share/Upload alive.
    var scanActive by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf(prefs.getInt("last_scan_progress", 0)) }
    var scanText by remember { mutableStateOf(prefs.getString("last_scan_txt", "") ?: "") }
    var scanSummary by remember { mutableStateOf(prefs.getString("last_scan_summary", "") ?: "") }
    var scanJson by remember { mutableStateOf(prefs.getString("last_scan_json", "") ?: "") }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    // scan label (e.g. "N", "1", "paliwo pełny") + server upload state
    var scanLabel by remember { mutableStateOf(prefs.getString("last_scan_label", "") ?: "") }
    var scanUploading by remember { mutableStateOf(false) }
    var scanUploadMsg by remember { mutableStateOf("") }
    // smoothed speed readout for the cockpit dashboard (calms 61/62/61 jitter)
    val speedSmoother = remember { SpeedSmoother() }
    // Kokpit tab: full-screen dashboard (true) or normal view with top/bottom bars;
    // system Back leaves full screen, tapping the Kokpit tab again re-enters it.
    var cockpitFullscreen by remember { mutableStateOf(true) }
    // real gear position: raw byte[2] of table 0xD1 (null = not read yet)
    var liveGear by remember { mutableStateOf<Int?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showAppLog by remember { mutableStateOf(false) }
    var appLogText by remember { mutableStateOf("") }
    var appLogUploadStatus by remember { mutableStateOf("") }
    // communication log target: null = whole app, otherwise the shown session id
    var appLogSessionId by remember { mutableStateOf<Long?>(null) }
    var appLogContext by remember { mutableStateOf("") }
    // true = the viewer shows the COMBINED session log (data + comm frames);
    // false = the classic communication log / whole app log viewer
    var appLogIsSessionFullLog by remember { mutableStateOf(false) }
    // ECU model selection: "auto" (calibration-ID detection) or a forced profile
    var ecuModel by remember { mutableStateOf(prefs.getString("ecu_model", EcuProfiles.AUTO) ?: EcuProfiles.AUTO) }
    var showEcuModel by remember { mutableStateOf(false) }
    var ecuDetectedInfo by remember { mutableStateOf("") }
    var ecuDetectedTable by remember { mutableStateOf<Int?>(null) }
    // brief "ECU identified" popup right after a successful connect
    var showEcuDetected by remember { mutableStateOf(false) }
    // sessions locked against deletion (prefs-backed, device-local)
    var lockedSessions by remember {
        mutableStateOf(
            prefs.getStringSet("locked_sessions", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet(),
        )
    }
    // ECU profile resolved at connect (drives the ROM flash-write guard)
    var activeProfile by remember { mutableStateOf<EcuProfile?>(null) }
    // ROM flash-write blocked for unverified ECU profiles
    var flashBlocked by remember { mutableStateOf(false) }
    // transport of the CURRENT session: true = bridge (BT/Wi-Fi), false = USB
    var connectedViaBt by remember { mutableStateOf(false) }
    var connectedViaWifi by remember { mutableStateOf(false) }
    // Bluetooth K-Line bridge (ESP32 + L9637D): device picker + saved MAC
    var showBtPicker by remember { mutableStateOf(false) }
    var btDeviceMac by remember { mutableStateOf(prefs.getString("bt_device", "") ?: "") }
    // what to do after the BLUETOOTH_CONNECT permission is granted:
    // true = connect to the saved device, false = open the picker
    var btAwaitingPermission by remember { mutableStateOf(false) }
    // set true by the permission callback -> the LaunchedEffect below connects
    var btDoConnect by remember { mutableStateOf(false) }
    // armed = the BT retry supervisor keeps retrying the saved bridge until the
    // ECU answers (ignition ON); disarmed by manual disconnect / USB priority
    var btAutoArmed by remember { mutableStateOf(false) }
    // last bridge transport (false = Bluetooth, true = Wi-Fi): startup
    // auto-connect and the retry supervisor follow it
    var bridgeWifiMode by remember { mutableStateOf(prefs.getBoolean("bridge_wifi", false)) }
    // Wi-Fi bridge: remembered network (SSID) + "already joined" flag
    var wifiBridgeSsid by remember {
        mutableStateOf(prefs.getString("wifi_bridge_ssid", "HONDA-KLINE") ?: "HONDA-KLINE")
    }
    var wifiAwaitingReturn by remember { mutableStateOf(false) }
    val btPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (btAwaitingPermission) btDoConnect = true else showBtPicker = true
        } else status = L10n.tr("Brak uprawnienia Bluetooth")
    }
    // Android 13+: notifications for the live-session foreground service
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    fun startBtPermissionThen(quick: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            btAwaitingPermission = quick
            btPermissionLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
        } else if (quick) {
            btDoConnect = true
        } else {
            showBtPicker = true
        }
    }
    fun updateEcuModel(id: String) {
        ecuModel = id
        prefs.edit().putString("ecu_model", id).apply()
        AppLogger.log("CONN", "Wybór modelu ECU: $id")
    }
    // most recent live session id ("last session" log even before the save finishes)
    var lastLiveSessionId by remember { mutableStateOf<Long?>(null) }
    var recorder by remember { mutableStateOf<SessionRecorder?>(null) }
    var dtcRead by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var historySessions by remember { mutableStateOf<List<SessionMeta>>(emptyList()) }
    var historyMsg by remember { mutableStateOf("") }
    var summaryUi by remember { mutableStateOf<SummaryUi?>(null) }
    // replay state lives in a snapshot holder so the playback effect can observe it
    // without reading it in the whole App scope; [replayRun] is bumped on every
    // start/pause/seek/stop to restart (and thus cancel) the playback effect at once.
    val replayState = remember { mutableStateOf<ReplayState?>(null) }
    var replay: ReplayState? by replayState
    var replayRun by remember { mutableStateOf(0) }

    // ROM / Flash operation state
    var readActive by remember { mutableStateOf(false) }
    var readCancelReq by remember { mutableStateOf(false) }
    var readProgress by remember { mutableStateOf(0) }
    var readStatus by remember { mutableStateOf("") }
    var romProcedure by remember { mutableStateOf<String?>(null) }
    var flashActive by remember { mutableStateOf(false) }
    var flashCancelReq by remember { mutableStateOf(false) }
    var flashProgress by remember { mutableStateOf(0) }
    var flashStatus by remember { mutableStateOf("") }
    var lastReadBackup by remember { mutableStateOf<File?>(null) }
    var romResult by remember { mutableStateOf<RomReadOutcome?>(null) }

    // self-update state (dialog opened from the top-bar menu)
    var menuOpen by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<Updater.UpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    var updateProgress by remember { mutableStateOf(-1) }
    var updateBusy by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var skippedUpdateCode by remember { mutableStateOf(prefs.getInt("skipped_update_code", 0)) }

    fun refreshDevices() {
        // never let USB enumeration break the simulator / UI
        devices = runCatching { UsbSerialTransport.listAdapters(ctx) }.getOrElse { emptyList() }
    }

    suspend fun persistSnapshot(snap: SavedSession, withLog: Boolean) {
        sessionStore.save(snap)
        if (withLog) {
            logArchive.save(snap, BuildConfig.VERSION_NAME)
        }
    }

    /** Snapshot [rec] on the main thread and persist it in the background. */
    fun scheduleSave(rec: SessionRecorder, ended: String?, announce: Boolean) {
        val snap = rec.toSession(ended)
        val withLog = saveLogs
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { persistSnapshot(snap, withLog) }
            }
            if (announce) {
                result.onSuccess {
                    status = L10n.sessionSaved(snap.meta.id, snap.samples.size)
                }.onFailure {
                    status = L10n.tr("Błąd zapisu sesji: ") + (it.message?.take(80) ?: "")
                }
            }
        }
    }

    fun disconnect(endStatus: String? = null) {
        sessionToken = System.nanoTime()   // invalidates the old coroutine's `finally`
        sessionJob?.cancel()
        sessionJob = null
        scanJob?.cancel()
        scanJob = null
        val s = liveSession
        liveSession = null
        runCatching { s?.transport?.close() }
        LiveLinkService.stop(ctx)
        val rec = recorder
        recorder = null
        AppLogger.discardPendingSession()
        AppLogger.endSession()
        if (saveSessions && rec != null && (rec.samples.isNotEmpty() || rec.dtcEvents.isNotEmpty())) {
            scheduleSave(rec, nowStamp(), announce = false)
        }
        connected = false
        connectedSim = false
        connectedViaBt = false
        connectedViaWifi = false
        ecuLinkUp = false
        busy = false
        status = endStatus ?: L10n.tr("rozłączono")
        samples = emptyList()
        sampleTotal = 0
        chartEndAbs = 0
        chartPaused = false
        // clear stale ROM/flash messages so they never linger after a reconnect
        readStatus = ""
        readProgress = 0
        romProcedure = null
        flashStatus = ""
        flashProgress = 0
    }

    /** Menu "Rozłącz": save/stop the session and stop automatic retries. */
    fun manualDisconnect() {
        autoConnectArmed = false
        btAutoArmed = false
        disconnect()
    }

    fun stopReplay() {
        if (replay != null) {
            replay = null
            replayRun += 1
            status = L10n.tr("zatrzymano odtwarzanie")
        }
    }

    /**
     * Pin the app's process default network to a validated non-Wi-Fi network
     * (mobile data) while the bridge AP has no internet — LTE stays active
     * for everything the app does that is not explicitly bound to Wi-Fi
     * (the bridge TCP socket is bound to Wi-Fi, HTTP goes via HttpNet).
     */
    fun preferLteDefault() {
        runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            val net = cm.allNetworks.firstOrNull { n ->
                val caps = cm.getNetworkCapabilities(n)
                caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true &&
                    !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            }
            cm.bindProcessToNetwork(net)   // null = back to the system default
        }
    }

    fun connect(
        useSim: Boolean,
        device: UsbDevice?,
        quiet: Boolean = false,
        btMac: String? = null,
        wifi: Boolean = false,
    ) {
        val isBt = btMac != null
        val isBridge = isBt || wifi
        val sameSession = busy && connected && isBridge &&
            connectedViaBt == isBt && connectedViaWifi == wifi
        if (busy && !sameSession) {
            // USB/sim has priority over a running bridge session; a different
            // transport (or an in-flight attempt) is dropped and replaced
            disconnect()
        }
        if (busy) return
        connectedViaBt = isBt
        connectedViaWifi = wifi
        disconnect()
        // connecting (ECU or simulator) ends any running replay — the live view
        // must not mix with the replayed session
        stopReplay()
        if (isBridge) {
            // keep retrying the bridge until the ECU answers (ignition ON)
            btAutoArmed = true
            if (bridgeWifiMode != wifi) {
                bridgeWifiMode = wifi
                prefs.edit().putBoolean("bridge_wifi", wifi).apply()
            }
        } else {
            // USB/sim priority: stop the bridge retry supervisor
            btAutoArmed = false
        }
        if (useSim) {
            // manual simulator run: do not fire a USB auto-connect in the background
            autoConnectArmed = false
        } else if (device != null) {
            lastUsbDevice = device
            if (autoconnect) autoConnectArmed = true
        }
        // per-session communication log: buffer from the connection attempt and
        // bind it to the session id once the ECU initialises
        if (!useSim) AppLogger.startPendingSession()
        // fresh DTC state for the new session (previous codes belong to the old one)
        dtcs = emptyList()
        dtcRead = false
        val recordSessions = saveSessions
        val token = System.nanoTime()
        sessionToken = token
        busy = true
        status = when {
            quiet -> L10n.tr("Automatyczne ponawianie połączenia z ECU...")
            wifi -> L10n.tr("łączę przez Wi-Fi...")
            btMac != null -> L10n.tr("łączę przez Bluetooth...")
            else -> L10n.connecting(useSim)
        }
        sessionJob = scope.launch {
            var boundSessionId: Long? = null
            var openedTransport: Transport? = null
            try {
                AppLogger.log(
                    "CONN",
                    "Rozpoczynam połączenie (sim=$useSim, dev=${
                        device?.deviceName ?: (if (wifi) "WiFi 192.168.4.1:35000" else btMac ?: "USB")
                    })",
                )
                val transport: Transport = when {
                    useSim -> SimTransport(ctx)
                    btMac != null -> {
                        val btAdapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
                        val btDev = btAdapter.getRemoteDevice(btMac)
                        pl.hvfr.hondadtool.transport.BtSppTransport(btDev)
                    }
                    wifi -> TcpTransport(ctx, TcpTransport.BRIDGE_HOST, TcpTransport.BRIDGE_PORT)
                    else -> {
                        val manager =
                            ctx.getSystemService(Context.USB_SERVICE) as android.hardware.usb.UsbManager
                        UsbSerialTransport(manager, device ?: throw IllegalStateException(L10n.tr("brak urządzenia USB")))
                    }
                }.also { openedTransport = it }
                withContext(Dispatchers.IO) {
                    transport.open()
                    // visible confirmation that the bridge link itself is up
                    // (before the ECU wake attempt)
                    withContext(Dispatchers.Main) {
                        if (wifi) {
                            preferLteDefault()   // keep mobile data active for app traffic
                            status = L10n.tr("Wi-Fi połączony — szukam ECU...")
                        } else if (btMac != null) {
                            status = L10n.tr("Bluetooth połączony — szukam ECU...")
                        }
                    }
                    val link = KLineLink(transport, echo = if (useSim) true else echoMode)
                    val ecu = HondaEcu(link)
                    if (!ecu.wakeAndInit()) {
                        throw IllegalStateException(L10n.tr("ECU nie odpowiedział (czy zapłon jest ON?)"))
                    }
                    // ECU profile: forced from the "Model ECU…" menu, or auto-
                    // detected from the calibration ID (bytes 0-4 of table 0x00).
                    // Unknown ECU (e.g. VFR1200X): none of the probed live tables
                    // matched, but wake/init worked — stay connected in diagnostic
                    // mode so the table scanner (0x00-0xFF) can run.
                    val forcedProfile = EcuProfiles.byIdOrNull(ecuModel)
                    val ecmPayload = runCatching { ecu.ecmId() }.getOrDefault(ByteArray(0))
                    val calId = EcuProfiles.calIdOf(ecmPayload)
                    val autoProfile = EcuProfiles.detectByCalId(calId)
                    val profile = forcedProfile ?: autoProfile
                    val table: Int? = ecu.detectLiveTableOrNull(
                        profile?.liveCandidates ?: HondaEcu.LIVE_TABLE_CANDIDATES,
                    )
                    val resolved = forcedProfile ?: (autoProfile ?: EcuProfiles.refineByTable(table))
                    if (table != null) {
                        AppLogger.log("CONN", "Wykryto tabelę live: 0x%02X".format(table))
                    } else {
                        AppLogger.log(
                            "CONN",
                            "Brak znanej tabeli live — tryb diagnostyczny: " +
                                "połączenie utrzymane, dostępny Skaner tabel 0x00-0xFF",
                        )
                    }
                    AppLogger.log(
                        "CONN",
                        "Profil ECU: ${resolved?.name ?: "nieznany"} (calid ${calId ?: "-"}, " +
                            "wybór: ${forcedProfile?.name ?: "auto"})",
                    )
                    val ecm = ecmPayload.joinToString(" ") { "%02X".format(it) }
                    // simulator sessions are NOT recorded into the history
                    val rec = if (recordSessions && !useSim) {
                        sessionStore.newRecorder("USB", ecm).also {
                            boundSessionId = it.id
                            AppLogger.bindSession(it.id)
                        }
                    } else {
                        AppLogger.discardPendingSession()
                        null
                    }
                    val session = LiveSession(transport, ecu)
                    withContext(Dispatchers.Main) {
                        liveSession = session
                        // foreground service: keep the session alive while the
                        // app is backgrounded (screen off, phone call) — not
                        // for the simulator
                        if (!useSim) {
                            LiveLinkService.start(
                                ctx,
                                L10n.tr("Nagrywanie danych z ECU (K-Line)"),
                            )
                        }
                        recorder = rec
                        if (rec != null) lastLiveSessionId = rec.id
                        connected = true
                        connectedSim = useSim
                        busy = false
                        ecuLinkUp = true
                        ecuDetectedInfo = (if (isBt) "Bluetooth · " else if (wifi) "Wi-Fi · " else "") +
                            (resolved?.name ?: L10n.tr("Nieznany ECU")) +
                            (calId?.let { " · " + L10n.tr("Identyfikator kalibracji: ") + it } ?: "")
                        ecuDetectedTable = table
                        activeProfile = resolved
                        if (!useSim) showEcuDetected = true
                        status = L10n.connectedStatus(useSim, table, isBt, wifi)
                    }
                    var readErrors = 0
                    var lastOkMs = System.currentTimeMillis()
                    var cycle = 0
                    var gearUpdate: Int? = null
                    var gearRaw: Int? = null
                    // rejects transient sensor codes between detents (no 1->3->2 jumps, no dash)
                    val gearFilter = GearPos.GearFilter()
                    var rawLine: String? = null
                    // rotation of not-yet-fully-decoded tables: recorded to the
                    // app log every 30th cycle so new fields (fuel level...)
                    // can be reverse-engineered from ride logs later
                    // rotation of not-yet-fully-decoded tables: recorded to the
                    // app log every 30th cycle so new fields (fuel level...)
                    // can be reverse-engineered from ride logs later; 0x66/0x21/0x71
                    // exist only on 38770-MGH (VFR1200X), empty on VFR800F
                    val rawRotation = listOf(0xD0, 0x60, 0x70, 0x20, 0xD1, 0x66, 0x21, 0x71)
                    while (isActive) {
                        var rawLiveTid = -1
                        var rawLivePayload: ByteArray? = null
                        var rawGearPayload: ByteArray? = null
                        var rawExtraTid = -1
                        var rawExtraPayload: ByteArray? = null
                        try {
                            val d: Map<String, Double?>? = ioLock.withLock {
                                if (table == null) {
                                    // Unknown ECU: no live decoding, just a keep-alive
                                    // diagnostic read (0x00) so the link/session stays
                                    // alive and the table scanner can run on demand.
                                    ecu.ecmId()
                                    null
                                } else {
                                    val liveFrame = ecu.readLiveFrame()
                                    rawLiveTid = liveFrame.tableId
                                    rawLivePayload = liveFrame.payload
                                    val live = liveFrame.decoded
                                    cycle += 1
                                    // real gear position: table 0xD1 every 5th cycle
                                    // (byte[2] = drum position; mapping in GearPos)
                                    if (cycle % 5 == 0) {
                                        val gp = ecu.readGearPayload()
                                        if (gp != null) {
                                            rawGearPayload = gp
                                            val raw = gp[2].toInt() and 0xFF
                                            gearRaw = raw
                                            gearUpdate = gearFilter.offer(
                                                raw,
                                                System.nanoTime() / 1_000_000L,
                                            )
                                        }
                                    }
                                    // 38770-MGH (DCT): 0xD1 carries NO gear — derive
                                    // it from the rpm/speed ratio instead (DctGear).
                                    // Between gears / during clutch slip DctGear
                                    // returns null: HOLD the last shown gear; N only
                                    // when standing (speed < 5).
                                    if (table == 0x16 || table == 0x66) {
                                        val dctRpm = (live["rpm"] ?: 0.0).toInt()
                                        val dctSpeed = (live["speed_kmh"] ?: 0.0).toInt()
                                        gearUpdate = when {
                                            dctSpeed < 5 -> GearPos.NEUTRAL_BYTE
                                            else -> DctGear.gearFor(dctRpm, dctSpeed)
                                                ?.let { GearPos.byteForGear(it) }
                                        }
                                    }
                                    // raw payload of one rotating unknown table
                                    if (cycle % 30 == 0) {
                                        val tid = rawRotation[(cycle / 30) % rawRotation.size]
                                        val payload = runCatching { ecu.readTable(tid) }.getOrNull()
                                        if (payload != null && payload.isNotEmpty()) {
                                            rawExtraTid = tid
                                            rawExtraPayload = payload
                                            rawLine = "0x%02X: %s".format(
                                                tid,
                                                payload.joinToString(" ") { "%02X".format(it) },
                                            )
                                        }
                                    }
                                    live
                                }
                            }
                            if (readErrors > 0) {
                                // link came back (ignition on after a stop) — the same session continues
                                withContext(Dispatchers.Main) {
                                    if (sessionToken == token && connected) {
                                        ecuLinkUp = true
                                        status = L10n.connectedStatus(useSim, table, isBt, wifi)
                                    }
                                }
                            }
                            readErrors = 0
                            lastOkMs = System.currentTimeMillis()
                            if (d != null) {
                                val ts = System.currentTimeMillis() / 1000.0
                                val s = LiveSample(
                                    rpm = (d["rpm"] ?: 0.0).toInt(),
                                    ect = d["ect_c"] ?: 0.0,
                                    tps = clampTps(d["throttle_pct"] ?: 0.0),
                                    map = (d["map_mbar"] ?: 0.0).toInt(),
                                    bat = d["battery_v"] ?: 0.0,
                                    speed = (d["speed_kmh"] ?: 0.0).toInt(),
                                    inj = d["injector_ms"] ?: 0.0,
                                    ign = d["ignition_deg"] ?: 0.0,
                                    iat = d["iat_c"] ?: 0.0,
                                    fuel = d["fuel_lh"] ?: 0.0,
                                    gear = gearUpdate ?: liveGear,
                                    ts = ts,
                                )
                                withContext(Dispatchers.Main) {
                                    gearUpdate?.let { liveGear = it }
                                    gearUpdate = null
                                    rawLine?.let { AppLogger.log("RAW", it) }
                                    rawLine = null
                                    if (cycle % 30 == 0) {
                                        // ride-log validation: gear byte vs rpm/speed
                                        AppLogger.log(
                                            "GEAR",
                                            "rpm=${s.rpm} speed=${s.speed} gearByte=${liveGear ?: "-"} " +
                                                "rawGear=${gearRaw?.let { "%02X".format(it) } ?: "-"}",
                                        )
                                    }
                                    if (saveSessions && rec != null && recorder === rec) {
                                        // data is ALWAYS recorded; the paused view is never touched here
                                        rec.samples.add(s.toRecord(ts))
                                        // full raw ECU payloads of this sample: replay re-decodes them
                                        rawLivePayload?.let { p ->
                                            if (rawLiveTid >= 0) {
                                                rec.rawTables.add(RawTableRecord(ts, rawLiveTid, p.toHexSpaced()))
                                            }
                                        }
                                        rawGearPayload?.let { p ->
                                            rec.rawTables.add(
                                                RawTableRecord(ts, HondaEcu.GEAR_TABLE, p.toHexSpaced()),
                                            )
                                        }
                                        rawExtraPayload?.let { p ->
                                            if (rawExtraTid >= 0 && rawExtraTid != HondaEcu.GEAR_TABLE) {
                                                rec.rawTables.add(RawTableRecord(ts, rawExtraTid, p.toHexSpaced()))
                                            }
                                        }
                                        val next = samples + s
                                        sampleTotal += 1
                                        samples = if (next.size > MAX_SAMPLES) next.takeLast(MAX_SAMPLES) else next
                                        // periodic checkpoint so a killed app keeps most of the session
                                        if (rec.samples.size % 100 == 0) {
                                            val snap = rec.toSession(ended = null)
                                            val withLog = saveLogs
                                            scope.launch(Dispatchers.IO) {
                                                runCatching { persistSnapshot(snap, withLog) }
                                            }
                                        }
                                    } else {
                                        val next = samples + s
                                        sampleTotal += 1
                                        samples = if (next.size > MAX_SAMPLES) next.takeLast(MAX_SAMPLES) else next
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            readErrors += 1
                            if (readErrors == 1) {
                                // flag the missing ECU at once: status + red top bar (the
                                // session itself survives the grace period for self-heal)
                                withContext(Dispatchers.Main) {
                                    if (sessionToken == token && connected) {
                                        ecuLinkUp = false
                                        status = L10n.tr("ECU nie odpowiada (zapłon OFF?)")
                                    }
                                }
                            }
                            // self-heal: re-init once per failed poll (the poll itself already
                            // tried a 2-attempt wake, so skip the second attempt on its failure)
                            if (ecu.initialized) {
                                try {
                                    ecu.wakeAndInit(attempts = HondaEcu.LIVE_WAKE_ATTEMPTS)
                                } catch (_: Exception) {
                                }
                            }
                            // grace period: short ignition-off stops self-heal into the same session;
                            // a long dead link saves the session and hands over to the supervisor
                            if (System.currentTimeMillis() - lastOkMs >= ECU_LOST_GRACE_MS) {
                                withContext(Dispatchers.Main) {
                                    if (sessionToken == token && connected) {
                                        AppLogger.log(
                                            "CONN_ERR",
                                            "Brak danych z ECU ponad ${ECU_LOST_GRACE_MS / 1000} s — auto-rozłączenie",
                                        )
                                        disconnect(L10n.tr("ECU nie odpowiada (zapłon OFF lub kabel) — sesja zapisana"))
                                    }
                                }
                                break
                            }
                        }
                        delay(if (table == null) 1000L else 100L)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (boundSessionId == null) AppLogger.discardPendingSession() else AppLogger.endSession()
                AppLogger.log("CONN_ERR", "Błąd połączenia: ${e.message}")
                withContext(Dispatchers.Main) {
                    val r = recorder
                    recorder = null
                    if (saveSessions && r != null && (r.samples.isNotEmpty() || r.dtcEvents.isNotEmpty())) {
                        scheduleSave(r, nowStamp(), announce = false)
                    }
                    status = if (quiet) L10n.tr("Automatyczne ponawianie połączenia z ECU...")
                             else L10n.err(e.message?.take(120) ?: "")
                    connected = false
                    connectedSim = false
                    ecuLinkUp = false
                    liveSession = null
                    LiveLinkService.stop(ctx)
                }
                // autoconnect: the supervisor loop (independent of this job) will
                // keep retrying while the cable stays attached and autoc. is on
            } finally {
                if (sessionToken == token) busy = false
                // an attempt that never reached the live session must not leak
                // its socket (the ESP32 accepts only one SPP connection)
                if (!connected) runCatching { openedTransport?.close() }
            }
        }
    }
    // Bluetooth: connect to the saved bridge after the permission flow
    // completes (the launcher callback only sets flags)
    LaunchedEffect(btDoConnect) {
        if (!btDoConnect) return@LaunchedEffect
        btDoConnect = false
        if (bridgeWifiMode) {
            connect(false, null, wifi = true)
            return@LaunchedEffect
        }
        val saved = btDeviceMac
        if (saved.isBlank()) {
            showBtPicker = true
            return@LaunchedEffect
        }
        connect(false, null, btMac = saved)
    }

    // BT auto-retry supervisor: like the USB supervisor for the cable, it keeps
    // retrying the saved bridge (every 5 s) until the ECU answers — so turning
    // the ignition ON connects automatically. USB connect disarms it (priority).
    LaunchedEffect(Unit) {
        var lastAttemptMs = 0L
        while (isActive) {
            delay(1000)
            val now = System.currentTimeMillis()
            if (replay != null || !autoConnectDue(
                    true, btAutoArmed, connected, busy, now, lastAttemptMs,
                    retryMs = 5000L,
                )
            ) continue
            if (bridgeWifiMode) {
                lastAttemptMs = now
                connect(false, null, wifi = true, quiet = true)
                continue
            }
            val saved = btDeviceMac
            if (saved.isBlank()) continue
            if (android.os.Build.VERSION.SDK_INT >= 31 &&
                ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) continue
            lastAttemptMs = now
            connect(false, null, btMac = saved, quiet = true)
        }
    }
    /** SSID of the currently joined Wi-Fi network (null when unreadable). */
    fun currentWifiSsid(): String? = runCatching {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE)
            as android.net.wifi.WifiManager
        val s = wm.connectionInfo?.ssid
        when {
            s == null || s == "<unknown ssid>" || s.startsWith("0x") -> null
            else -> s.removeSurrounding("\"")
        }
    }.getOrNull()

    fun openWifiSettings() {
        val intent = if (android.os.Build.VERSION.SDK_INT >= 29)
            Intent(android.provider.Settings.Panel.ACTION_WIFI)
        else Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
        ctx.startActivity(intent)
    }

    /** Menu "Połącz przez Wi-Fi": join the bridge AP once, then connect directly. */
    fun connectWifiFlow() {
        val ssid = currentWifiSsid()
        when {
            ssid != null && ssid == wifiBridgeSsid ->
                connect(false, null, wifi = true)          // already on the bridge AP
            ssid != null && ssid != wifiBridgeSsid -> {
                wifiAwaitingReturn = true
                status = L10n.tr("Wybierz sieć mostka w ustawieniach Wi-Fi...")
                openWifiSettings()
            }
            prefs.getBoolean("wifi_bridge_set", false) ->
                connect(false, null, wifi = true)          // joined before, SSID hidden by OS
            else -> {
                wifiAwaitingReturn = true
                status = L10n.tr("Wybierz sieć mostka w ustawieniach Wi-Fi...")
                openWifiSettings()
            }
        }
    }

    // returning from Wi-Fi settings: remember the joined network and connect
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && wifiAwaitingReturn) {
                wifiAwaitingReturn = false
                prefs.edit().putBoolean("wifi_bridge_set", true).apply()
                currentWifiSsid()?.let {
                    wifiBridgeSsid = it
                    prefs.edit().putString("wifi_bridge_ssid", it).apply()
                }
                connect(false, null, wifi = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun connectDeviceWithPermission(dev: UsbDevice) {
        val manager = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        if (manager.hasPermission(dev)) {
            connect(useSim = false, device = dev)
        } else {
            status = L10n.tr("Prośba o zgodę na dostęp do kabla USB...")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else 0
            val intent = PendingIntent.getBroadcast(
                ctx,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(ctx.packageName),
                flags,
            )
            manager.requestPermission(dev, intent)
        }
    }

    fun connectUsb() {
        if (busy) return
        val found = runCatching { UsbSerialTransport.listAdapters(ctx) }.getOrElse { emptyList() }
        devices = found
        val dev = found.firstOrNull()
        if (dev == null) {
            status = L10n.tr("Nie znaleziono adaptera FTDI — podłącz kabel USB-OTG i spróbuj ponownie")
        } else {
            connectDeviceWithPermission(dev)
        }
    }

    fun updateSaveSessions(value: Boolean) {
        saveSessions = value
        prefs.edit().putBoolean("save_sessions", value).apply()
    }

    fun updateSaveLogs(value: Boolean) {
        saveLogs = value
        prefs.edit().putBoolean("save_logs", value).apply()
    }

    fun updateEchoMode(value: Boolean) {
        echoMode = value
        prefs.edit().putBoolean("echo_mode", value).apply()
    }

    fun updateDarkTheme(value: Boolean) {
        darkTheme = value
        prefs.edit().putBoolean("dark_theme", value).apply()
    }

    fun updateLiveCells(value: Set<String>) {
        liveCells = LiveCells.enabled(value).toSet()
        prefs.edit().putStringSet("live_cells", HashSet(liveCells)).apply()
    }

    /** Full table scan 0x00-0xFF (port of the Windows "Skaner tabel").
     *  Each request is its own keep-alive, so the ECU stays awake; the live
     *  loop waits on ioLock and resumes right after the scan. */
    fun startTableScan() {
        val session = liveSession ?: return
        if (busy || scanActive || readActive || flashActive) return
        val ecu = session.ecu
        val token = sessionToken
        busy = true
        scanActive = true
        scanProgress = 0
        scanText = ""
        scanSummary = ""
        scanJson = ""
        status = L10n.tr("Skanuję tabele 0x00-0xFF...")
        AppLogger.log(
            "SCAN",
            "=== START skanu tabel 0x00-0xFF — etykieta: ${scanLabel.ifBlank { "brak" }} ===",
        )
        scanJob = scope.launch(Dispatchers.IO) {
            val results = LinkedHashMap<Int, String>()
            for (tid in TableScan.FIRST_TID..TableScan.LAST_TID) {
                if (sessionToken != token) break  // disconnected mid-scan
                var hexPayload = ""
                try {
                    ioLock.withLock { hexPayload = TableScan.hex(ecu.readTable(tid)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // session dropped mid-scan: re-init once and retry once
                    try {
                        ioLock.withLock { ecu.wakeAndInit() }
                        ioLock.withLock { hexPayload = TableScan.hex(ecu.readTable(tid)) }
                    } catch (_: Exception) {
                        hexPayload = ""
                    }
                }
                results[tid] = hexPayload
                // every table goes into the app log, so "Wyślij na serwer"
                // carries the complete scan report (nothing else to upload)
                AppLogger.log("SCAN", "0x%02X: %s".format(tid, hexPayload.ifEmpty { "(empty)" }))
                withContext(Dispatchers.Main) {
                    scanProgress = tid + 1
                    scanText = TableScan.txt(results)
                }
            }
            withContext(NonCancellable + Dispatchers.Main) {
                val n = TableScan.responding(results)
                scanActive = false
                busy = false
                scanText = TableScan.txt(results)
                scanJson = TableScan.json(results)
                if (sessionToken == token) {
                    scanSummary = L10n.tr("Odpowiada: ") + "$n/256" + " — " + L10n.tr("puste = tabela nie istnieje w ECU")
                    status = L10n.tr("Skanowanie zakończone")
                } else {
                    scanSummary = L10n.tr("Skan przerwany (rozłączono).")
                }
                AppLogger.log("SCAN", "=== KONIEC skanu: $n/256 tabel odpowiada ===")
                // persist the report so a restart (or a later comparison)
                // cannot throw it away: prefs keep the last report, and
                // filesDir/scans/ keeps timestamped JSON + TXT copies
                runCatching {
                    val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                        .format(java.util.Date())
                    val dir = java.io.File(ctx.filesDir, "scans").apply { mkdirs() }
                    java.io.File(dir, "scan_$stamp.json").writeText(scanJson)
                    java.io.File(dir, "scan_$stamp.txt").writeText(scanText)
                    // keep only the newest 20 scans (40 files)
                    dir.listFiles()
                        ?.sortedByDescending { it.name }
                        ?.drop(40)
                        ?.forEach { it.delete() }
                    prefs.edit()
                        .putString("last_scan_txt", scanText)
                        .putString("last_scan_json", scanJson)
                        .putString("last_scan_summary", scanSummary)
                        .putString("last_scan_label", scanLabel)
                        .putInt("last_scan_progress", TableScan.LAST_TID + 1)
                        .apply()
                    AppLogger.log("SCAN", "Raport zapisany: filesDir/scans/scan_$stamp.{json,txt}")
                }
            }
        }
    }

    fun shareScan(kind: String) {
        val content = if (kind == "json") scanJson else scanText
        if (content.isBlank()) return
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        val name = "hvfr_scan_$stamp.${if (kind == "json") "json" else "txt"}"
        scope.launch(Dispatchers.IO) {
            runCatching { Sharing.writeShareFile(ctx, name, content) }.onSuccess { f ->
                withContext(Dispatchers.Main) {
                    Sharing.shareFile(
                        ctx, f,
                        if (kind == "json") "application/json" else "text/plain",
                        L10n.tr("Skaner tabel"),
                        L10n.tr("Skaner tabel"),
                    )
                }
            }
        }
    }

    /** Upload the scan report to the project server (same channel as the app
     *  log) — for garage use, where the phone has internet but no messenger
     *  session handy. The report is stored as a new timestamped file. */
    fun uploadScanToServer() {
        val report = scanText
        if (report.isBlank() || scanUploading) return
        scanUploading = true
        scanUploadMsg = L10n.tr("Wysyłam raport na serwer...")
        scope.launch {
            val header = buildString {
                append("=== RAPORT SKANERA TABEL (0x00-0xFF) ===")
                if (scanLabel.isNotBlank()) append("\nEtykieta: ${scanLabel}")
                append("\n")
            }
            val msg = AppLogger.uploadToServer(header + report)
            scanUploading = false
            scanUploadMsg = msg
            AppLogger.log("SCAN", "Raport skanera wysłany na serwer: $msg")
        }
    }

    /**
     * Arms the autoconnect supervisor: the supervisor keeps retrying while the
     * cable stays attached until the ignition is on. Requests USB permission
     * once when the adapter has not been granted access yet.
     */
    fun maybeAutoConnect(dev: UsbDevice?) {
        if (!autoconnect) return
        val target = dev
            ?: devices.firstOrNull()
            ?: runCatching { UsbSerialTransport.listAdapters(ctx) }.getOrNull()?.firstOrNull()
        if (target != null) lastUsbDevice = target
        autoConnectArmed = target != null && !connectedSim
        if (target == null || connected || busy) return
        val manager = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        if (!manager.hasPermission(target)) {
            connectDeviceWithPermission(target)
        }
    }

    fun updateAutoconnect(value: Boolean) {
        autoconnect = value
        prefs.edit().putBoolean("autoconnect", value).apply()
        if (value) {
            maybeAutoConnect(null)
        } else {
            autoConnectArmed = false
        }
    }

    fun refreshHistory() {
        scope.launch {
            historySessions = withContext(Dispatchers.IO) {
                runCatching { sessionStore.list() }.getOrElse { emptyList() }
            }
        }
    }

    /**
     * Opens the communication log for:
     *  - an explicitly selected session from history ([sessionId] != null),
     *  - otherwise the session currently being replayed from history,
     *  - otherwise the current live session,
     *  - otherwise the last (most recent) session.
     * When no session exists at all, the whole app log is shown.
     */
    fun openCommLog(sessionId: Long? = null) {
        val replayId = replay?.session?.meta?.id
        val liveId = if (connected && !connectedSim) recorder?.id else null
        val explicit = sessionId ?: replayId ?: liveId
        val simActive = connectedSim
        val liveFallback = lastLiveSessionId
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                val metas = runCatching { sessionStore.list() }.getOrElse { emptyList() }
                var id = explicit
                var meta = id?.let { sid -> metas.firstOrNull { it.id == sid } }
                if (id == null && !simActive) {
                    val live = liveFallback
                    val latest = metas.firstOrNull()
                    if (live != null && (latest == null || live > latest.id)) {
                        id = live
                        meta = metas.firstOrNull { it.id == live }
                    } else {
                        id = latest?.id
                        meta = latest
                    }
                }
                val direct = id?.let { AppLogger.getSessionLog(it) }
                // a 0-byte comm file is an explicitly cleared session (stay empty)
                val hasCommFile = id?.let { AppLogger.sessionLogFile(it)?.isFile == true } == true
                val text = when {
                    !direct.isNullOrBlank() -> direct
                    hasCommFile -> ""
                    id != null && meta != null -> SessionLog.filterByRange(
                        AppLogger.getDiskLog(),
                        meta.started,
                        meta.ended,
                    ).ifBlank { null }
                    else -> null
                }
                Triple(id, meta, text)
            }
            val (id, meta, text) = data
            appLogSessionId = id
            appLogIsSessionFullLog = false
            appLogContext = when {
                id == null -> L10n.tr("cała aplikacja — brak sesji")
                replayId == id -> L10n.tr("sesja z historii #") + id
                liveId == id -> L10n.tr("bieżąca sesja #") + id
                sessionId != null -> L10n.tr("wybrana sesja #") + id
                else -> L10n.tr("ostatnia sesja #") + id
            } + if (meta != null) " · ${meta.started} → ${meta.ended ?: L10n.tr("w toku")}" else ""
            appLogText = when {
                !text.isNullOrBlank() -> text
                id == null -> AppLogger.getRecentLog()
                else -> L10n.tr("(brak wpisu logu komunikacji dla tej sesji)")
            }
            appLogUploadStatus = ""
            showAppLog = true
        }
    }

    /**
     * Opens the COMBINED session log (metadata + DTC + samples + raw TX/RX frames)
     * for the history "Log sesji" button — with upload to the server in the viewer.
     */
    fun openSessionLog(id: Long) {
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                val s = runCatching { sessionStore.load(id) }.getOrNull()
                val comm = runCatching { AppLogger.getSessionLog(id) }.getOrNull()
                if (s == null) null else {
                    val text = FullLog.buildCombined(
                        SessionRebuild.rebuild(s), BuildConfig.VERSION_NAME, nowStamp(), comm,
                    )
                    s to text
                }
            }
            if (data == null) {
                historyMsg = L10n.histLoadFail(id)
                return@launch
            }
            val (s, text) = data
            appLogSessionId = id
            appLogIsSessionFullLog = true
            appLogContext = L10n.fullLogShareTitle(id) +
                " · ${s.meta.started} → ${s.meta.ended ?: L10n.tr("w toku")}"
            appLogText = text
            appLogUploadStatus = ""
            showAppLog = true
        }
    }

    /** Builds and shares the combined session log (data + communication) as a TXT file. */
    fun shareSessionLogLoaded(session: SavedSession) {
        val stamp = System.currentTimeMillis()
        scope.launch {
            val file = runCatching {
                withContext(Dispatchers.IO) {
                    val comm = runCatching { AppLogger.getSessionLog(session.meta.id) }.getOrNull()
                    val content = FullLog.buildCombined(
                        SessionRebuild.rebuild(session), BuildConfig.VERSION_NAME, nowStamp(), comm,
                    )
                    Sharing.writeShareFile(ctx, "hvfr_log_${session.meta.id}_$stamp.txt", content)
                }
            }.getOrNull()
            if (file == null) {
                historyMsg = L10n.tr("Nie udało się utworzyć pełnego logu.")
                return@launch
            }
            runCatching {
                Sharing.shareFile(
                    ctx, file, "text/plain",
                    L10n.fullLogShareTitle(session.meta.id),
                    L10n.fullLogShareText(session.meta.id),
                )
            }.onFailure { status = L10n.tr("Nie udało się udostępnić logu: ") + (it.message?.take(80) ?: "") }
        }
    }

    /** Loads the session, then shares its combined log. */
    fun shareSessionLog(id: Long) {
        scope.launch {
            val s = withContext(Dispatchers.IO) {
                runCatching { sessionStore.load(id) }.getOrNull()
            }
            if (s == null) {
                historyMsg = L10n.histLoadFail(id)
                return@launch
            }
            shareSessionLogLoaded(s)
        }
    }

    /** Imports a shared .hvfr session file picked with the system file picker. */
    fun importSessionFromUri(uri: Uri) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("brak danych")
                    sessionStore.importSession(bytes)
                }
            }
            result.onSuccess { s ->
                historyMsg = L10n.histImported(s.meta.id, s.samples.size)
                AppLogger.log("HIST", "Zaimportowano sesję #${s.meta.id} (${s.samples.size} próbek)")
            }.onFailure {
                historyMsg = L10n.tr("Nie udało się zaimportować sesji: ") + (it.message?.take(80) ?: "")
            }
            refreshHistory()
            showHistory = true
        }
    }

    val importSessionPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSessionFromUri(uri)
    }

    fun importSessionPick() {
        runCatching { importSessionPicker.launch(arrayOf("*/*")) }
            .onFailure { status = L10n.tr("Nie udało się otworzyć wyboru pliku: ") + (it.message?.take(80) ?: "") }
    }

    fun replayStatus(r: ReplayState) {
        // licznik próbek jest na dole (pole „Próbki" + wykres) — w statusie bez licznika
        status = L10n.replayStatus(r.session.meta.id, !r.playing)
    }

    /**
     * Starts/stops the replay clock for the active session (see [ReplayPlayback]).
     * Bumping [replayRun] changes the effect key, so the previous playback coroutine
     * is cancelled synchronously on the next composition.
     */
    fun startReplay(session: SavedSession) {
        // derive display samples from stored raw payloads (falls back to saved samples)
        val rebuilt = SessionRebuild.rebuild(session)
        val mapped = rebuilt.samples.map { it.toLiveSample() }
        if (mapped.size < 2) {
            historyMsg = L10n.tr("Za mało próbek do odtworzenia (") + "${mapped.size})."
            return
        }
        val r = ReplayEngine.open(rebuilt, mapped, replayIntervalMs(rebuilt.samples))
        replay = r
        replayRun += 1
        tab = 0
        showHistory = false
        chartPaused = false
        speedSmoother.reset()   // fresh smoothing for the replay (starts playing automatically)
        AppLogger.log(
            "REPLAY",
            "start #${rebuilt.meta.id}: ${mapped.size} samples, playing=${r.playing}, " +
                "raw=${session.rawTables.size}",
        )
        // surface the DTC read recorded in this session in the DTC tab
        val lastRead = rebuilt.dtcEvents.lastOrNull { it.action == "read" }
        if (lastRead != null) {
            dtcs = lastRead.codes
            dtcRead = true
        }
        replayStatus(r)
        // playback starts automatically right after landing on the main screen
    }

    fun replayToggle() {
        val r = replay ?: return
        val next = ReplayEngine.toggle(r)
        replay = next
        replayRun += 1
        replayStatus(next)
    }

    fun replaySeek(pos: Int) {
        val r = replay ?: return
        val next = ReplayEngine.seek(r, pos)
        replay = next
        replayRun += 1
        replayStatus(next)
    }

    /** Frame-by-frame step while paused in replay (-1 previous sample, +1 next). */
    fun replayStep(delta: Int) {
        val r = replay ?: return
        val next = ReplayEngine.step(r, delta)
        if (next.index == r.index && next.playing == r.playing) return
        replay = next
        replayRun += 1
        replayStatus(next)
    }

    /** Load a saved session and open its ride summary (history "Podsumowanie"). */
    fun openSummary(id: Long) {
        scope.launch {
            val ui = withContext(Dispatchers.IO) {
                val s = runCatching { sessionStore.load(id) }.getOrNull()
                s?.let {
                    val rebuilt = SessionRebuild.rebuild(it)
                    SummaryUi(rebuilt.meta, RideSummaryCalc.compute(rebuilt.samples), rebuilt.samples)
                }
            }
            if (ui == null) {
                historyMsg = L10n.histLoadFail(id)
            } else {
                summaryUi = ui
            }
        }
    }

    /** Renames a session (.hvfr label) and/or updates its delete lock. */
    fun onRenameSession(id: Long, label: String, locked: Boolean) {
        if (label.isNotBlank() && label != historySessions.firstOrNull { it.id == id }?.label) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { sessionStore.rename(id, label) }.getOrDefault(false)
                }
                historyMsg = if (ok) L10n.tr("Nazwa sesji zmieniona.")
                else L10n.tr("Nie udało się zmienić nazwy sesji.")
                AppLogger.log("HIST", "Zmiana nazwy sesji #$id: '$label' ok=$ok")
                refreshHistory()
            }
        }
        val set = lockedSessions.toMutableSet()
        if (locked) set.add(id) else set.remove(id)
        if (set != lockedSessions) {
            lockedSessions = set
            prefs.edit().putStringSet("locked_sessions", set.map { it.toString() }.toSet()).apply()
            AppLogger.log("HIST", "Sesja #$id: blokada przed usunięciem = $locked")
        }
    }

    /** Delete a saved session (.hvfr + text log); stops replay if it was playing. */
    fun deleteSession(id: Long) {
        if (lockedSessions.contains(id)) {
            historyMsg = L10n.tr("Sesja zablokowana przed usunięciem.")
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { sessionStore.delete(id) }.getOrDefault(false)
            }
            if (replay?.session?.meta?.id == id) {
                stopReplay()
            }
            historyMsg = if (ok) L10n.histDeleted(id) else L10n.histDeleteFail(id)
            refreshHistory()
            AppLogger.log("HIST", "Usuwanie sesji #$id: ok=$ok")
        }
    }

    fun shareDtcRead() {
        val text = DtcReport.build(dtcs, BuildConfig.VERSION_NAME, nowStamp())
        runCatching { Sharing.shareText(ctx, L10n.tr("Odczyt DTC"), text) }
            .onFailure { status = L10n.tr("Nie udało się udostępnić DTC: ") + (it.message?.take(80) ?: "") }
    }

    fun shareFullLog(session: SavedSession) {
        shareSessionLogLoaded(session)
    }

    fun shareSavedSession(id: Long) {
        val f = sessionStore.fileFor(id)
        if (!f.isFile) {
            historyMsg = L10n.tr("Brak pliku sesji #") + "$id."
            return
        }
        runCatching {
            Sharing.shareFile(ctx, f, "application/zip", "Sesja Honda #$id (.hvfr)", "Sesja .hvfr (#$id)")
        }.onFailure { historyMsg = L10n.tr("Błąd udostępniania: ") + (it.message?.take(80) ?: "") }
    }

    fun startRomRead(sizeKb: Int) {
        val s = liveSession
        if (!connected || busy || s == null || readActive || flashActive) return
        readActive = true
        readCancelReq = false
        readProgress = 0
        romResult = null
        readStatus = L10n.romStart(sizeKb)
        romProcedure = L10n.tr("Nawiązuję połączenie z ECU...")
        busy = true

        val backupsDir = File(ctx.filesDir, "backups")
        backupsDir.mkdirs()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val outFile = File(backupsDir, "ROM_${sizeKb}k_$stamp.bin")
        // resume: continue the NEWEST partial dump smaller than the selected
        // size (absolute addresses, so a dump from another size selection
        // below the target is still valid — e.g. 512 kB partial for a 256 kB read)
        var startOffset = 0
        val partial = backupsDir.listFiles { f ->
            f.isFile && f.name.startsWith("ROM_") && f.name.endsWith(".bin") &&
                f.length() > 0 && f.length() < sizeKb * 1024L
        }?.maxByOrNull { it.lastModified() }
        if (partial != null) {
            startOffset = partial.length().toInt()
            outFile.delete()
            partial.copyTo(outFile, overwrite = true)
            AppLogger.log(
                "ROM",
                "Wznawiam odczyt z ${partial.name} (startOffset=$startOffset B)",
            )
        }

        scope.launch {
            try {
                var lastError: Exception? = null
                val report: Flasher.ReadReport? = try {
                    ioLock.withLock {
                        withContext(Dispatchers.IO) {
                            Flasher.readFlash(
                                ecu = s.ecu,
                                outFile = outFile,
                                romSizeKb = sizeKb,
                                chunk = 12,
                                retries = 3,
                                startOffset = startOffset,
                                withSecurity = true,
                                onInstruction = { stepMsg ->
                                    scope.launch(Dispatchers.Main) {
                                        if (!readCancelReq) {
                                            romProcedure = stepMsg
                                            readStatus = stepMsg.substringAfter(']').trim()
                                        }
                                    }
                                },
                                onProgress = { done: Int, total: Int, pct: Int, eta: Int ->
                                    scope.launch(Dispatchers.Main) {
                                        if (!readCancelReq) {
                                            romProcedure = null
                                            readProgress = pct
                                            readStatus = L10n.romProgress(done, total, pct, eta)
                                        }
                                    }
                                    readCancelReq
                                },
                                isCancelled = { readCancelReq },
                            )
                        }
                    }
                } catch (e: Exception) {
                    lastError = e
                    AppLogger.log("ROM", "Odczyt nieudany: ${e.message?.take(120)}")
                    null
                }

                val rep = report
                val downloadResult = if (rep != null && outFile.isFile) {
                    runCatching {
                        withContext(Dispatchers.IO) { RomDownloads.publish(ctx, outFile) }
                    }
                } else {
                    null
                }
                val downloadPath = downloadResult?.getOrNull()
                val downloadError = downloadResult?.exceptionOrNull()

                if (rep == null) {
                    val errMsg = lastError?.message?.take(200) ?: L10n.tr("nieznany błąd")
                    readStatus = L10n.tr("BŁĄD odczytu: ") + errMsg
                    romResult = RomReadOutcome(
                        title = L10n.romErrTitle(),
                        message = L10n.romErrMsg(errMsg),
                        ok = false,
                    )
                } else if (rep.aborted) {
                    val extra = when {
                        downloadPath != null -> "\n\n" + L10n.tr("• plik w") + " $downloadPath"
                        downloadError != null -> "\n\n" + L10n.tr("• błąd zapisu w Pobranych:") + " ${downloadError.message?.take(100)}"
                        else -> ""
                    }
                    readStatus = L10n.romAborted(rep.bytesRead) +
                        if (downloadPath != null) " " + L10n.tr("• plik w") + " $downloadPath"
                        else if (downloadError != null) " " + L10n.tr("• błąd zapisu w Pobranych:") + " ${downloadError.message?.take(80)}"
                        else ""
                    romResult = RomReadOutcome(
                        title = L10n.romAbortTitle(),
                        message = L10n.romAbortMsg(rep.bytesRead, rep.totalBytes, rep.seconds, extra),
                        ok = false,
                    )
                } else {
                    val cs = rep.checksum
                    val csOk = cs != null && cs.ok
                    val allOk = csOk && downloadError == null
                    val csText = when {
                        cs == null -> L10n.tr("Nie sprawdzono sumy kontrolnej")
                        cs.ok -> L10n.csOk(cs.stored)
                        else -> L10n.csBad(cs.stored, cs.computed)
                    }
                    readStatus = L10n.romDone(downloadPath ?: outFile.name, rep.seconds, csText) +
                        if (downloadError != null) " " + L10n.tr(" • Nie udało się zapisać w Pobranych:") + " ${downloadError.message?.take(80)}"
                        else ""
                    lastReadBackup = outFile
                    val romSizeKb = rep.totalBytes / 1024
                    val copyErr = downloadError?.message?.take(120)
                    val msg = when {
                        allOk -> L10n.romOkMsg(downloadPath ?: outFile.name, rep.totalBytes, romSizeKb, rep.seconds, csText, copyErr)
                        !csOk -> L10n.romCsFailMsg(downloadPath ?: outFile.name, rep.totalBytes, romSizeKb, rep.seconds, csText, copyErr)
                        else -> L10n.romSaveTitle() + "\n\n" + (copyErr ?: "")
                    }
                    romResult = RomReadOutcome(
                        title = when {
                            allOk -> L10n.romOkTitle()
                            !csOk -> L10n.romCsTitle()
                            else -> L10n.romSaveTitle()
                        },
                        message = msg,
                        ok = allOk,
                    )
                }
                downloadPath?.let { AppLogger.log("ROM", "Plik ROM zapisany w Pobranych: $it") }
                downloadError?.let { AppLogger.log("ROM", "Nie udało się zapisać ROM w Pobranych: ${it.message?.take(140)}") }
                AppLogger.log("ROM", "Wynik: $readStatus")
            } catch (e: Exception) {
                readStatus = L10n.tr("BŁĄD odczytu: ") + (e.message?.take(100) ?: "")
                romResult = RomReadOutcome(
                    title = L10n.romErrTitle(),
                    message = L10n.tr("Błąd procedury odczytu ROM.") + "\n\n" + (e.message?.take(200) ?: L10n.tr("nieznany błąd")),
                    ok = false,
                )
                AppLogger.log("ROM", "Błąd procedury odczytu: ${e.message?.take(120)}")
            } finally {
                readActive = false
                busy = false
                romProcedure = null
            }
        }
    }

    /** Cancel the running ROM read / security wizard from ANY stage (dialog Anuluj). */
    fun cancelRomRead() {
        if (!readActive || readCancelReq) return
        readCancelReq = true
        readStatus = L10n.tr("Anulowanie odczytu...")
        AppLogger.log("ROM", "ANULOWANO przez użytkownika (etap: ${romProcedure ?: "odczyt"})")
    }

    /** Cancel the flash-write security wizard (safe: works only before erase). */
    fun cancelFlashWrite() {
        if (!flashActive || flashCancelReq) return
        flashCancelReq = true
        flashStatus = L10n.tr("Anulowanie zapisu...")
        AppLogger.log("FLASH", "ANULOWANO przez użytkownika (etap: ${romProcedure ?: "zapis"})")
    }

    /** True when ROM FLASH WRITE is allowed for the connected ECU: verified
     *  only for the VFR800F (RC79) family — live table 0x10 (17 B). The
     *  simulator is always allowed. Other profiles/unknown ECUs get a
     *  "function in preparation" warning instead (may brick the ECU). */
    fun flashWriteAllowed(useSimFlag: Boolean, table: Int?, profile: EcuProfile?): Boolean =
        useSimFlag || (profile?.id == EcuProfiles.VFR800F.id && table == 0x10)

    fun startFlashWrite(binBytes: ByteArray, fileName: String, recover: Boolean) {
        val s = liveSession
        if (!connected || busy || s == null || flashActive || readActive) return
        if (!flashWriteAllowed(connectedSim, ecuDetectedTable, activeProfile)) {
            flashBlocked = true
            return
        }
        flashActive = true
        flashCancelReq = false
        flashProgress = 0
        flashStatus = if (recover) L10n.tr("Rozpoczynam Recovery (7B)...") else L10n.tr("Rozpoczynam zapis...")
        // same guided security wizard as for the ROM read (recovery 7B needs no security)
        romProcedure = if (recover) null else "Nawiązuję połączenie z ECU..."
        busy = true

        scope.launch {
            try {
                val report: Flasher.WriteReport = ioLock.withLock {
                    withContext(Dispatchers.IO) {
                        Flasher.writeFlash(
                            ecu = s.ecu,
                            binBytes = binBytes,
                            romSizeKb = binBytes.size / 1024,
                            fixChecksum = false,
                            recoverInit = recover,
                            onInstruction = { stepMsg ->
                                scope.launch(Dispatchers.Main) {
                                    if (!flashCancelReq) {
                                        romProcedure = stepMsg
                                        flashStatus = stepMsg.substringAfter(']').trim()
                                    }
                                }
                            },
                            isCancelled = { flashCancelReq },
                            onStatus = { stage: String, pct: Int, _: Int ->
                                scope.launch(Dispatchers.Main) {
                                    romProcedure = null   // actual writing started — close the wizard
                                    flashProgress = pct
                                    flashStatus = stage
                                }
                            },
                        )
                    }
                }
                flashStatus = L10n.flashOk(report.blocksWritten, report.seconds) +
                    if (report.checksumFixed) L10n.tr(" (Suma kontrolna skorygowana)") else ""
                AppLogger.log("FLASH", "Zapis zakończony: ${report.blocksWritten} bloków w ${report.seconds} s")
            } catch (e: InterruptedException) {
                flashStatus = L10n.tr("Zapis anulowany przez użytkownika.")
                AppLogger.log("FLASH", "Zapis anulowany przez użytkownika (procedura security)")
            } catch (e: Exception) {
                flashStatus = L10n.tr("BŁĄD zapisu: ") + (e.message?.take(100) ?: "")
                AppLogger.log("FLASH", "Błąd zapisu: ${e.message?.take(120)}")
            } finally {
                flashActive = false
                busy = false
                romProcedure = null
            }
        }
    }

    fun shareBackupBin(file: File) {
        runCatching {
            Sharing.shareFile(
                ctx = ctx,
                file = file,
                mime = "application/octet-stream",
                title = L10n.romShareTitle(file.name),
                text = L10n.romShareText(file.name),
            )
        }.onFailure {
            status = L10n.tr("Błąd udostępniania pliku: ") + (it.message?.take(80) ?: "")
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
                dtcRead = true
                status = L10n.dtcReadResult(list.size)
                val rec = recorder
                if (rec != null) {
                    rec.dtcEvents.add(DtcEvent(nowStamp(), "read", list))
                    scheduleSave(rec, if (connected) null else nowStamp(), announce = false)
                }
            } catch (e: Exception) {
                status = L10n.dtcErr(e.message?.take(80) ?: "")
            } finally {
                busy = false
            }
        }
    }

    fun clearDtcsCmd() {
        val session = liveSession
        if (!connected || busy || session == null) return
        busy = true
        scope.launch {
            try {
                val old = dtcs
                ioLock.withLock {
                    withContext(Dispatchers.IO) { session.ecu.clearDtcs() }
                }
                AppLogger.log("DTC", "Kasowanie DTC wykonane (było kodów: ${old.size})")
                val rec = recorder
                if (rec != null) {
                    rec.dtcEvents.add(DtcEvent(nowStamp(), "clear", old))
                    scheduleSave(rec, if (connected) null else nowStamp(), announce = false)
                }
                // re-read right away to confirm the clear
                val list = ioLock.withLock {
                    withContext(Dispatchers.IO) { session.ecu.readDtcs() }
                }
                dtcs = list
                dtcRead = true
                status = L10n.tr("DTC skasowane; odczyt po kasowaniu: ") + "${list.size}"
            } catch (e: Exception) {
                status = L10n.tr("BŁĄD kasowania DTC: ") + (e.message?.take(80) ?: "")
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

    fun checkUpdates(silent: Boolean, startup: Boolean = false) {
        if (updateChecking) return
        updateChecking = true
        if (!silent) updateStatus = L10n.tr("Sprawdzam aktualizacje...")
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    Updater.checkForUpdate(
                        BuildConfig.VERSION_CODE,
                        Updater.manifestUrls(BuildConfig.UPDATE_CHANNEL),
                    )
                }
                if (!silent) AppLogger.log(
                    "UPDATE",
                    "Sprawdzono kanał ${BuildConfig.UPDATE_CHANNEL}: " +
                        (info?.let { "dostępna ${it.version} (${it.versionCode}) z ${it.url}" } ?: "brak nowszej wersji"),
                )
                updateInfo = info
                if (info == null) {
                    updateStatus = if (silent) "" else L10n.updLatest(BuildConfig.VERSION_NAME)
                } else {
                    updateStatus = L10n.updAvailable(info.version, BuildConfig.VERSION_NAME)
                    // Startup auto-update: open the update dialog automatically for a
                    // newer version, unless the user chose "Pomiń tę wersję" earlier.
                    if (startup && Updater.shouldPromptAtStartup(info, BuildConfig.VERSION_CODE, skippedUpdateCode)) {
                        AppLogger.log("UPDATE", "Start: dostępna wersja ${info.version} (${info.versionCode}) — otwieram okno aktualizacji")
                        showUpdates = true
                    }
                }
            } catch (e: Exception) {
                if (!silent) updateStatus = L10n.tr("Błąd sprawdzania: ") + (e.message?.take(100) ?: "")
            } finally {
                updateChecking = false
            }
        }
    }

    /** Remember a skipped versionCode so startup auto-update stops offering it. */
    fun skipUpdateVersion(info: Updater.UpdateInfo) {
        skippedUpdateCode = info.versionCode
        prefs.edit().putInt("skipped_update_code", info.versionCode).apply()
        showUpdates = false
        updateStatus = ""
        AppLogger.log("UPDATE", "Użytkownik pominął wersję ${info.version} (${info.versionCode}) — nie będzie proponowana przy starcie")
    }

    fun installDownloaded() {
        val file = downloadedApk ?: return
        if (!Installer.canInstall(ctx)) {
            updateStatus = L10n.tr("Zezwól na instalację z tej aplikacji, wróć i kliknij \"Zainstaluj\" ponownie.")
            runCatching { Installer.openInstallPermissionSettings(ctx) }
                .onFailure { updateStatus = L10n.tr("Nie udało się otworzyć ustawień: ") + (it.message?.take(80) ?: "") }
            return
        }
        // Close the update dialog first so the system installer takes over cleanly
        showUpdates = false
        runCatching { Installer.installApk(ctx, file) }
            .onFailure {
                updateStatus = L10n.tr("Błąd instalatora: ") + (it.message?.take(80) ?: "")
                showUpdates = true
            }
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
        updateStatus = L10n.updDownloading(info.version)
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
                                updateStatus = L10n.updDownloadingPct(p, (done / 1048576).toInt(), (total / 1048576).toInt())
                            }
                        },
                    )
                }
                downloadedApk = file
                updateProgress = 100
                updateStatus = L10n.updDownloaded(info.version)
                AppLogger.log("UPDATE", "APK pobrany i zweryfikowany: ${file.name} (${file.length()} B), uruchamiam instalator")
                installDownloaded()
            } catch (e: Exception) {
                updateProgress = -1
                updateStatus = L10n.tr("Błąd pobierania: ") + (e.message?.take(100) ?: "")
            } finally {
                updateBusy = false
            }
        }
    }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_USB_PERMISSION) {
                    val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && dev != null) {
                        lastUsbDevice = dev
                        autoConnectArmed = autoconnect
                        status = L10n.tr("Przyznano dostęp do USB — łączę z ECU...")
                        connect(useSim = false, device = dev)
                    } else {
                        autoConnectArmed = false
                        status = L10n.tr("Odmowa dostępu do USB — nie można połączyć z kablem")
                    }
                }
            }
        }
        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.registerReceiver(receiver, filter)
        }
        onDispose {
            ctx.unregisterReceiver(receiver)
        }
    }

    // USB cable attach/detach: refresh the adapter list without recreating the
    // activity (manifest launchMode="singleTop" + this receiver = no app reload
    // when the cable is plugged into the phone).
    DisposableEffect(Unit) {
        val usbReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                        refreshDevices()
                        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                        }
                        // only react to a KKL/FTDI adapter (ignore mice, hubs, phones...)
                        val adapter = if (dev != null) {
                            devices.firstOrNull {
                                it.deviceId == dev.deviceId && it.vendorId == dev.vendorId
                            }
                        } else devices.firstOrNull()
                        if (adapter != null) {
                            if (autoconnect) {
                                maybeAutoConnect(adapter)
                            } else if (!connected && !busy) {
                                status = L10n.tr("Wykryto kabel USB — wybierz ⋮ → Połącz z ECU")
                            }
                        }
                    }
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                        refreshDevices()
                        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                        }
                        val ours = dev == null || lastUsbDevice == null ||
                            (dev.deviceId == lastUsbDevice?.deviceId && dev.vendorId == lastUsbDevice?.vendorId)
                        if (ours) {
                            autoConnectArmed = false
                            if (!connectedSim && (connected || busy)) {
                                // cable physically gone: save the session right away instead of
                                // waiting out the 3 min grace for a dead ECU link
                                disconnect(L10n.tr("Odłączono kabel USB"))
                            } else if (!connected) {
                                status = L10n.tr("Odłączono kabel USB")
                            }
                            if (dev == null || lastUsbDevice?.deviceId == dev.deviceId) {
                                lastUsbDevice = null
                            }
                        }
                    }
                }
            }
        }
        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.registerReceiver(usbReceiver, usbFilter, Context.RECEIVER_EXPORTED)
        } else {
            ctx.registerReceiver(usbReceiver, usbFilter)
        }
        onDispose { ctx.unregisterReceiver(usbReceiver) }
    }

    // Full-screen cockpit: the only dashboard ("Cyfrowy") fills the whole Kokpit
    // tab — the connection/status top bar and the bottom tabs are hidden.
    // System Back leaves full screen: the top menu bar and bottom tabs return,
    // with the dashboard still shown on the Kokpit tab (tap Kokpit to go full screen again).
    val cockpitMode = tab == 1 && cockpitFullscreen

    // Keep the screen ON while a ROM/flash operation is running, during a live
    // ECU session AND in cockpit mode (full-screen dashboard — the screen must
    // never go to sleep while riding). Phones cut USB-OTG power when the screen
    // locks — that killed both garage attempts ("USB get_status request failed"
    // / "Connection closed" mid-procedure) and drops the live connection to the ECU.
    val keepScreenOn = readActive || flashActive || (connected && !connectedSim) || cockpitMode
    DisposableEffect(keepScreenOn) {
        val window = (ctx as? Activity)?.window
        var added = false
        if (window != null && keepScreenOn) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            added = true
        }
        onDispose {
            if (added) window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        HttpNet.init(ctx)
        preferLteDefault()
        AppLogger.log("APP-ID", "ID instalacji: $installId")
        // Android 13+: ask once for notifications so the foreground-service
        // notification (live session) is visible
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!connected) status = L10n.tr("rozłączono")
        refreshDevices()
        // bundled demo session (real VFR800F ride): copy once into the history
        // so Replay can be tried without a bike; deleted stays deleted. Fixed
        // id 1 — coexists with the user's original recording of the same ride.
        if (!prefs.getBoolean("sample_session_v2_added", false)) {
            runCatching {
                SampleSession.ensure(File(ctx.filesDir, "sessions")) {
                    ctx.assets.open(SampleSession.ASSET).use { it.readBytes() }
                }
            }
            if (SampleSession.targetFile(File(ctx.filesDir, "sessions")).isFile) {
                prefs.edit().putBoolean("sample_session_v2_added", true).apply()
                AppLogger.log("HIST", "Sesja przykładowa (PRZYKŁAD) dostępna w historii")
            }
        }
        // startup auto-connect: the last-used bridge wins — connect to it
        // right away (Wi-Fi needs no permissions; BT's was granted at pick);
        // without a saved bridge keep the USB-cable autoconnect behaviour
        val savedBt = btDeviceMac
        if (bridgeWifiMode) {
            autoConnectArmed = false
            delay(1200) // let the Wi-Fi stack settle after app start
            btDoConnect = true   // the handler connects via Wi-Fi
        } else if (savedBt.isNotBlank()) {
            autoConnectArmed = false
            if (android.os.Build.VERSION.SDK_INT >= 31 &&
                ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                // permission revoked since the pick: ask once, the launcher connects
                btAwaitingPermission = true
                btPermissionLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                delay(1200) // let the BT stack settle after app start
                btDoConnect = true
            }
        } else {
            // autoconnect: the cable may already be attached when the app starts —
            // retry the connection until the ignition is turned on
            maybeAutoConnect(null)
        }
        // Startup auto-update check: opens the update dialog when a newer version
        // exists (with "Pomiń tę wersję" to skip it for this versionCode).
        checkUpdates(silent = true, startup = true)
    }

    // Autoconnect supervisor: a single long-lived loop independent of the
    // session job. It keeps retrying on its own while the cable is attached,
    // so it survives failed attempts and the auto-disconnect after a lost link
    // (the old reconnect job was cancelled from inside its own connect call).
    LaunchedEffect(Unit) {
        var lastAttemptMs = 0L
        while (isActive) {
            delay(1000)
            val now = System.currentTimeMillis()
            // while a session from history is being replayed, keep autoconnect
            // armed but do not start a live connect (it would stop the replay);
            // STOP / closing replay resumes the supervisor
            if (replay != null || !autoConnectDue(
                    autoconnect, autoConnectArmed, connected, busy, now, lastAttemptMs,
                )
            ) continue
            val found = runCatching { UsbSerialTransport.listAdapters(ctx) }.getOrElse { emptyList() }
            if (found.isEmpty()) continue
            val preferred = lastUsbDevice
            val target = found.firstOrNull {
                preferred != null && it.deviceId == preferred.deviceId && it.vendorId == preferred.vendorId
            } ?: found.firstOrNull() ?: continue
            lastUsbDevice = target
            val manager = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
            if (!manager.hasPermission(target)) continue
            lastAttemptMs = now
            connect(false, target, quiet = true)
        }
    }

    // replay playback clock: keyed on (session id, playing, run token) so pause/seek/stop
    // cancel the loop immediately; the latest state is re-read on every tick.
    ReplayPlayback(replayState, replayRun) { updated ->
        replay = updated
        replayStatus(updated)
    }

    // Top bar colour reflects the LIVE connection state:
    // green = ECU answering, orange = simulator, red = disconnected / ECU silent
    // (turns red at once when reads fail, not only after the 3 min grace).
    val topBarColor = when (linkIndicator(connected, ecuLinkUp, connectedSim, connectedViaBt)) {
        LinkIndicator.LINKED -> Color(0xFF1B873F)
        LinkIndicator.SIMULATOR -> Color(0xFFC96A00)
        LinkIndicator.BLUETOOTH -> Color(0xFF1B6EF3)
        LinkIndicator.NO_LINK -> Color(0xFFC62828)
    }

    BackHandler(enabled = cockpitMode) { cockpitFullscreen = false }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkGreyScheme else LightGreyScheme,
    ) {
    Scaffold(
        topBar = {
            if (!cockpitMode) Surface(color = topBarColor, contentColor = Color.White, tonalElevation = 0.dp, shadowElevation = 4.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(if (landscape) 42.dp else 46.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Honda Diagnostic Tool",
                        color = Color.White,
                        fontSize = if (landscape) 13.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (landscape) {
                        // Landscape: status line + left/right metric selectors live in the title bar
                        Spacer(Modifier.width(12.dp))
                        Text(
                            L10n.tr("Status: ") + status,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        MetricSelector(liveLeft, { updateLiveLeft(it) }, compact = true, onColoredBar = true, prefix = L10n.tr("Lewa:") + " ")
                        Spacer(Modifier.width(2.dp))
                        MetricSelector(liveMetric, { updateLiveRight(it) }, compact = true, onColoredBar = true, prefix = L10n.tr("Prawa:") + " ")
                        Spacer(Modifier.width(2.dp))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(if (landscape) 34.dp else 40.dp),
                        ) {
                            Text("⋮", color = Color.White, fontSize = if (landscape) 20.sp else 24.sp)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            // 1. Connect / Disconnect
                            if (!connected) {
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Połącz z ECU")) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connectUsb()
                                    },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Rozłącz")) },
                                    onClick = {
                                        menuOpen = false
                                        manualDisconnect()
                                    },
                                )
                            }
                            // 2. Simulator
                            if (!connected) {
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Symulator")) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connect(true, null)
                                    },
                                )
                            }
                            // 2b. Bluetooth K-Line bridge (ESP32 + L9637D)
                            if (!connected) {
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Połącz przez Bluetooth")) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        if (ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
                                            android.content.pm.PackageManager.PERMISSION_GRANTED
                                        ) btDoConnect = true
                                        else {
                                            btAwaitingPermission = true
                                            btPermissionLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                                        }
                                    },
                                )
                                // change the saved bridge (open the picker again)
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Zmień urządzenie Bluetooth…")) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        startBtPermissionThen(quick = false)
                                    },
                                )
                                // 2c. Wi-Fi bridge (ESP32 AP, TCP 192.168.4.1:35000)
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Połącz przez Wi-Fi")) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connectWifiFlow()
                                    },
                                )
                            }
                            // 3. Settings
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Ustawienia…")) },
                                onClick = {
                                    menuOpen = false
                                    showSettings = true
                                },
                            )
                            // 4. Session history
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Historia sesji…")) },
                                onClick = {
                                    menuOpen = false
                                    historyMsg = ""
                                    refreshHistory()
                                    showHistory = true
                                },
                            )
                            // 5. Updates
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Aktualizacje…")) },
                                onClick = {
                                    menuOpen = false
                                    showUpdates = true
                                },
                            )
                            // 6. O programie (wersja + autor + kontakt)
                            DropdownMenuItem(
                                text = { Text(L10n.tr("O programie…")) },
                                onClick = {
                                    menuOpen = false
                                    showAbout = true
                                },
                            )
                            // 7. Język / Language (live switch, persisted)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        L10n.tr("Język / Language") + ": " +
                                            if (L10n.isEn) "English" else "Polski",
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    val next = if (L10n.isEn) "pl" else "en"
                                    L10n.lang = next
                                    prefs.edit().putString("lang", next).apply()
                                    AppLogger.log("LANG", "Język/Language: $next")
                                },
                            )
                            HorizontalDivider()
                            // USB tools
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Log komunikacji")) },
                                onClick = {
                                    menuOpen = false
                                    openCommLog(null)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Skaner tabel…")) },
                                onClick = {
                                    menuOpen = false
                                    showScanner = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(L10n.tr("Model ECU…")) },
                                onClick = {
                                    menuOpen = false
                                    showEcuModel = true
                                },
                            )
                            devices.forEach { dev ->
                                DropdownMenuItem(
                                    text = { Text(L10n.tr("Wybierz port: ") + dev.deviceName) },
                                    enabled = !busy,
                                    onClick = {
                                        menuOpen = false
                                        connectDeviceWithPermission(dev)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (!cockpitMode) Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(if (landscape) 30.dp else 38.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("📈" to "LIVE", "🏍" to "Kokpit", "⚠" to "DTC", "💾" to "ROM").forEachIndexed { i, (icon, label) ->
                        val selected = tab == i
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(
                                    if (selected) Color(0xFF0A84FF)   // niebieski — wyraziste zaznaczenie
                                    else Color.Transparent
                                )
                                .clickable {
                                    // replay keeps running across tab switches
                                    tab = i
                                    // tapping the Kokpit tab (re)enters full-screen dashboard
                                    if (i == 1) cockpitFullscreen = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    icon,
                                    fontSize = if (landscape) 11.sp else 13.sp,
                                    color = if (selected) Color.White else Color.Unspecified,
                                )
                                Text(
                                    label,
                                    fontSize = if (landscape) 11.sp else 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) Color.White else Color.Unspecified,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        val rp = replay
        // one key per live ride / replay session: resets the average-speed
        // throttle and the per-counter zeroing marks on a new session
        val cockpitStatsKey = rp?.session?.meta?.id ?: recorder?.id
            ?: liveSession?.let { System.identityHashCode(it) } ?: 0
        var tripResets by remember(cockpitStatsKey) { mutableStateOf(TripResets.NONE) }
        // smoothed speed for the cockpit dashboards (live and replay alike)
        val rawCockpitSample = rp?.let { it.samples.getOrNull(it.index - 1) } ?: samples.lastOrNull()
        val cockpitSample = remember(rawCockpitSample, rp?.session?.meta?.id) {
            if (rawCockpitSample == null) {
                speedSmoother.reset()
                null
            } else {
                rawCockpitSample.copy(
                    speed = speedSmoother.push(rawCockpitSample.speed, rawCockpitSample.ts),
                )
            }
        }
        val chartSamples = rp?.samples ?: samples
        val chartTotal = rp?.samples?.size ?: sampleTotal
        val chartEnd = rp?.index ?: chartEndAbs
        val chartPausedUi = rp != null || chartPaused
        val togglePauseUi: () -> Unit = { if (replay != null) replayToggle() else toggleChartPause() }
        val seekUi: (Int) -> Unit = { pos -> if (replay != null) replaySeek(pos) else seekChart(pos) }
        val stepUi: (Int) -> Unit = { delta -> replayStep(delta) }
        val onReplayStopUi: (() -> Unit)? = if (rp != null) ({ stopReplay() }) else null

        // ONE composition slot per tab (single call site; orientation passed as a
        // parameter). Previously the landscape and portrait branches each had
        // their own call, so rotating the screen swapped slots and threw away
        // all remembered state inside the tab (staged .bin choice, open
        // confirmation dialogs, DTC confirm dialog).
        Box(
            Modifier
                .then(
                    if (cockpitMode) Modifier.fillMaxSize()
                    else Modifier.padding(pad).fillMaxSize()
                )
                .then(
                    if (cockpitMode) Modifier
                    else if (landscape) Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    else Modifier.padding(12.dp)
                )
        ) {
            when (tab) {
                0 -> LiveTab(
                    samples = chartSamples,
                    sampleTotal = chartTotal,
                    chartEndAbs = chartEnd,
                    chartPaused = chartPausedUi,
                    onTogglePause = togglePauseUi,
                    onSeek = seekUi,
                    onStep = stepUi,
                    liveCells = liveCells,
                    liveLeft = liveLeft,
                    onLiveLeftChange = { updateLiveLeft(it) },
                    liveMetric = liveMetric,
                    onMetricChange = { updateLiveRight(it) },
                    gear = rp?.let { it.samples.getOrNull(it.index - 1)?.gear } ?: liveGear,
                    status = status,
                    landscape = landscape,
                    replayActive = rp != null,
                    replayPlaying = rp?.playing == true,
                    onReplayStop = onReplayStopUi,
                )
                1 -> CockpitTab(
                    sample = cockpitSample,
                    sessionSamples = if (rp != null) rp.session.samples.take(rp.index)
                                     else (recorder?.samples
                                         ?: samples.map { it.toRecord(it.ts) }),
                    landscape = landscape,
                    // new ride / replay session → average-speed throttle starts fresh
                    statsKey = cockpitStatsKey,
                    resets = tripResets,
                    onReset = { counter ->
                        // replay: zero from the sample currently shown; live: from now
                        val atTs = rp?.samples?.getOrNull(rp.index - 1)?.ts
                            ?: (System.currentTimeMillis() / 1000.0)
                        tripResets = tripResets.reset(counter, atTs)
                    },
                )
                2 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    DtcTab(
                        connected, dtcs,
                        canShare = dtcRead,
                        busy = busy,
                        onRead = { readDtcs() },
                        onShare = { shareDtcRead() },
                        onClear = { clearDtcsCmd() },
                    )
                }
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    RomFlashTab(
                        connected = connected,
                        busy = busy,
                        onStartRead = { startRomRead(it) },
                        onCancelRead = { cancelRomRead() },
                        onStartWrite = { bytes, name, recover -> startFlashWrite(bytes, name, recover) },
                        onShareFile = { shareBackupBin(it) },
                        readProgress = readProgress,
                        readStatus = readStatus,
                        flashProgress = flashProgress,
                        flashStatus = flashStatus,
                        readActive = readActive,
                        flashActive = flashActive,
                        lastReadBackup = lastReadBackup,
                        landscape = landscape,
                        batteryV = samples.lastOrNull()?.bat,
                    )
                }
            }
        }
    }

    // -- session history dialog (opened from the top-bar menu) ---------------
    if (showHistory) {
        HistoryDialog(
            sessions = historySessions,
            message = historyMsg,
            onDismiss = { showHistory = false },
            onImport = { importSessionPick() },
            onReplay = { id ->
                if (connected) {
                    historyMsg = L10n.tr("Rozłącz się przed odtworzeniem sesji.")
                } else {
                    scope.launch {
                        val s = withContext(Dispatchers.IO) {
                            runCatching { sessionStore.load(id) }.getOrNull()
                        }
                        if (s == null) {
                            historyMsg = L10n.histLoadFail(id)
                        } else {
                            startReplay(s)
                        }
                    }
                }
            },
            onSummary = { id -> openSummary(id) },
            onShareSession = { id -> shareSavedSession(id) },
            onOpenSessionLog = { id ->
                showHistory = false
                openSessionLog(id)
            },
            lockedSessions = lockedSessions,
            onRenameSession = { id, label, locked -> onRenameSession(id, label, locked) },
            onDelete = { id -> deleteSession(id) },
        )
    }

    // -- ride summary dialog (opened from a session row in history) --------
    summaryUi?.let { ui ->
        SummaryDialog(ui = ui, onDismiss = { summaryUi = null })
    }

    // -- updates dialog (opened from the top-bar menu or startup auto-update) --
    val info = updateInfo
    if (showUpdates) {
        AlertDialog(
            onDismissRequest = { showUpdates = false },
            title = { Text(L10n.tr(if (info != null) "Dostępna aktualizacja" else "Aktualizacje")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        L10n.installedVersion(BuildConfig.VERSION_NAME) +
                            if (BuildConfig.UPDATE_CHANNEL == Updater.CHANNEL_DRAFT)
                                L10n.tr(" (kanał testowy — draft)") else ""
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
                    if (info != null) {
                        val notes = info.notesPl.ifBlank { info.notesEn }
                        if (notes.isNotBlank()) {
                            Text(notes, style = MaterialTheme.typography.bodySmall)
                        }
                        if (skippedUpdateCode == info.versionCode) {
                            Text(
                                L10n.tr("Ta wersja została pominięta — przy starcie nie będzie już proponowana."),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Text(
                        L10n.tr(
                            if (BuildConfig.UPDATE_CHANNEL == Updater.CHANNEL_DRAFT)
                                "Źródło: http://88.156.223.110/android/draft/ (kanał testowy, weryfikacja SHA-256). " +
                                    "Android poprosi o zgodę na instalację nieznanej aplikacji."
                            else
                                "Źródło: http://88.156.223.110/android/ (weryfikacja SHA-256). " +
                                    "Android poprosi o zgodę na instalację nieznanej aplikacji.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                // all buttons stacked vertically inside ONE slot: M3 lays the
                // confirm and dismiss slots out side by side, so the wide
                // "Sprawdź/Pobierz/Pomiń" column made "Zamknij" overlap them
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    OutlinedButton(
                        onClick = { checkUpdates(silent = false) },
                        enabled = !updateChecking,
                        shape = BUTTON_SHAPE,
                    ) {
                        Text(if (updateChecking) L10n.tr("Sprawdzam...") else L10n.tr("Sprawdź aktualizacje"))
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
                                    downloadedApk?.isFile == true -> L10n.tr("Zainstaluj ") + info.version
                                    updateBusy -> L10n.tr("Pobieram...")
                                    else -> L10n.tr("Pobierz ") + info.version
                                }
                            )
                        }
                    }
                    if (info != null && info.versionCode > BuildConfig.VERSION_CODE &&
                        skippedUpdateCode != info.versionCode
                    ) {
                        TextButton(
                            onClick = { skipUpdateVersion(info) },
                            enabled = !updateBusy,
                            shape = BUTTON_SHAPE,
                        ) {
                            Text(L10n.tr("Pomiń tę wersję"))
                        }
                    }
                    TextButton(onClick = { showUpdates = false }, shape = BUTTON_SHAPE) {
                        Text(L10n.tr("Zamknij"))
                    }
                }
            },
        )
    }

    // -- about dialog (menu ⋮ → O programie) ---------------------------------
    if (showAbout) {
        val aboutLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        var aboutIdCopied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAbout = false },
            modifier = Modifier.fillMaxWidth(0.94f),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            icon = {
                Image(
                    painter = painterResource(R.drawable.honda_logo),
                    contentDescription = "Logo Honda",
                    modifier = Modifier.size(if (aboutLandscape) 44.dp else 60.dp),
                )
            },
            title = {
                Text(
                    L10n.tr("O programie"),
                    fontSize = if (aboutLandscape) 16.sp else 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(if (aboutLandscape) 2.dp else 5.dp),
                ) {
                    Text(
                        "Honda Diagnostic Tool",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (aboutLandscape) 13.sp else 15.sp,
                    )
                    Text(
                        L10n.tr("ID instalacji: ") + installId + if (aboutIdCopied) " " + L10n.tr("(skopiowano ✓)") else "",
                        fontSize = if (aboutLandscape) 11.sp else 13.sp,
                        modifier = Modifier.clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("APP-ID", installId))
                            aboutIdCopied = true
                        },
                    )
                    Text(
                        L10n.tr(
                            "Podaj ten identyfikator przy wysyłce logu — dzięki niemu dane na serwerze " +
                                "można dopasować do Twojej aplikacji.",
                        ),
                        fontSize = if (aboutLandscape) 10.sp else 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Wersja: ${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})",
                        fontSize = if (aboutLandscape) 12.sp else 14.sp,
                    )
                    Text(
                        L10n.tr("Diagnostyka Honda VFR800F (RC79) przez Honda K-Line (kabel KKL + USB-OTG)."),
                        fontSize = if (aboutLandscape) 11.sp else 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        L10n.tr("Autor: Sylwester Kajor (Polska)"),
                        fontSize = if (aboutLandscape) 12.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:sylwek.kajor@gmail.com")),
                                )
                            }
                        },
                        shape = BUTTON_SHAPE,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) {
                        Text("✉ sylwek.kajor@gmail.com", fontSize = if (aboutLandscape) 12.sp else 14.sp)
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://88.156.223.110/android/")))
                            }
                        },
                        shape = BUTTON_SHAPE,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) {
                        Text(L10n.tr("🌐 Strona pobierania (Android)"), fontSize = if (aboutLandscape) 12.sp else 14.sp)
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sylwek1234/Honda-Diagnostic-Tool")),
                                )
                            }
                        },
                        shape = BUTTON_SHAPE,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) {
                        Text("GitHub: sylwek1234/Honda-Diagnostic-Tool", fontSize = if (aboutLandscape) 11.sp else 13.sp)
                    }
                    Text(
                        L10n.tr("Licencja: GNU GPL v3 lub nowsza (GPL-3.0-or-later)."),
                        fontSize = if (aboutLandscape) 11.sp else 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "I love my Honda VFR 800F 💙",
                        fontSize = if (aboutLandscape) 11.sp else 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showAbout = false }, shape = BUTTON_SHAPE) { Text(L10n.tr("Zamknij")) }
            },
        )
    }

    // -- settings dialog (opened from the top-bar menu) ---------------------
    if (showSettings) {
        SettingsDialog(
            saveSessions = saveSessions,
            onSaveSessionsChange = { updateSaveSessions(it) },
            saveLogs = saveLogs,
            onSaveLogsChange = { updateSaveLogs(it) },
            echoMode = echoMode,
            onEchoModeChange = { updateEchoMode(it) },
            autoconnect = autoconnect,
            onAutoconnectChange = { updateAutoconnect(it) },
            darkTheme = darkTheme,
            onDarkThemeChange = { updateDarkTheme(it) },
            liveCells = liveCells,
            onLiveCellsChange = { updateLiveCells(it) },
            onDismiss = { showSettings = false },
        )
    }

    // -- table scanner dialog (opened from the ⋮ menu; the scan itself keeps
    //    running in the background when the dialog is closed) ---------------
    if (showScanner) {
        Dialog(
            onDismissRequest = { showScanner = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Surface(
                        tonalElevation = 2.dp,
                        shadowElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                L10n.tr("Skaner tabel"),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(onClick = { showScanner = false }) {
                                Text(L10n.tr("Zamknij"), fontSize = 14.sp)
                            }
                        }
                    }
                    ScannerTab(
                        connected = connected,
                        unknownEcu = connected && liveSession?.ecu?.liveTable == null,
                        scanning = scanActive,
                        progress = scanProgress,
                        summary = scanSummary,
                        resultText = scanText,
                        canShare = scanJson.isNotEmpty(),
                        scanLabel = scanLabel,
                        onScanLabelChange = { scanLabel = it },
                        uploading = scanUploading,
                        uploadMsg = scanUploadMsg,
                        landscape = landscape,
                        onStart = { startTableScan() },
                        onShareJson = { shareScan("json") },
                        onShareTxt = { shareScan("txt") },
                        onUploadServer = { uploadScanToServer() },
                    )
                }
            }
        }
    }

    // -- full-screen ROM security procedure wizard ---------------------------
    val procStep = romProcedure
    if (procStep != null) {
        RomProcedureDialog(
            step = procStep,
            batteryV = samples.lastOrNull()?.bat,
            onCancel = {
                if (readActive) cancelRomRead() else if (flashActive) cancelFlashWrite()
            },
        )
    }

    // -- ROM read result dialog (explicit OK click required) -----------------
    romResult?.let { outcome ->
        RomReadResultDialog(outcome = outcome, onDismiss = { romResult = null })
    }

    // -- ROM flash-write blocked for unverified ECU profiles -----------------
    if (flashBlocked) {
        AlertDialog(
            onDismissRequest = { flashBlocked = false },
            title = { Text(L10n.tr("Wgrywanie ROM — funkcja w przygotowaniu")) },
            text = {
                Text(
                    L10n.tr(
                        "Wgrywanie ROM nie jest jeszcze zweryfikowane dla tego modelu ECU " +
                            "i może go trwale uszkodzić. Funkcja jest zablokowana. " +
                            "Aktualnie wspierane jest tylko VFR800F (RC79).",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { flashBlocked = false }) { Text(L10n.tr("Zamknij")) }
            },
        )
    }

    // -- ECU model selection dialog -----------------------------------------
    if (showEcuModel) {
        AlertDialog(
            onDismissRequest = { showEcuModel = false },
            title = { Text(L10n.tr("Model ECU")) },
            text = {
                Column {
                    if (ecuDetectedInfo.isNotBlank()) {
                        Text(
                            L10n.tr("Wykryto przy ostatnim połączeniu: ") + ecuDetectedInfo,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { updateEcuModel(EcuProfiles.AUTO) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = ecuModel == EcuProfiles.AUTO,
                            onClick = { updateEcuModel(EcuProfiles.AUTO) },
                        )
                        Text(L10n.tr("Auto — rozpoznawanie automatyczne (zalecane)"))
                    }
                    EcuProfiles.KNOWN.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { updateEcuModel(p.id) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = ecuModel == p.id,
                                onClick = { updateEcuModel(p.id) },
                            )
                            Text(p.name)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        L10n.tr("Zmiana zadziała przy następnym połączeniu."),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showEcuModel = false }) { Text(L10n.tr("Zamknij")) }
            },
        )
    }

    // -- brief "ECU identified" popup (auto-dismisses) -----------------------
    if (showEcuDetected) {
        AlertDialog(
            onDismissRequest = { showEcuDetected = false },
            title = { Text(L10n.tr("Rozpoznano sterownik")) },
            text = {
                Column {
                    Text(ecuDetectedInfo)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ecuDetectedTable?.let { L10n.tr("Tabela live: ") + "0x%02X".format(it) }
                            ?: L10n.tr("Tryb diagnostyczny (Skaner tabel)"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showEcuDetected = false }) { Text("OK") }
            },
        )
        LaunchedEffect(showEcuDetected) {
            delay(3000)
            showEcuDetected = false
        }
    }

    // -- Bluetooth device picker (bonded devices) ----------------------------
    if (showBtPicker) {
        val btAdapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
        val bonded = runCatching {
            btAdapter?.bondedDevices?.sortedWith(
                compareBy({ it.name == null }, { it.name ?: it.address }),
            ) ?: emptySet()
        }.getOrDefault(emptySet())
        AlertDialog(
            onDismissRequest = { showBtPicker = false },
            title = { Text(L10n.tr("Wybierz urządzenie Bluetooth")) },
            text = {
                Column {
                    if (bonded.isEmpty()) {
                        Text(L10n.tr("Brak sparowanych urządzeń Bluetooth."))
                    } else {
                        bonded.forEach { dev ->
                            Text(
                                (dev.name ?: L10n.tr("(bez nazwy)")) + " · " + dev.address,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        btDeviceMac = dev.address
                                        prefs.edit().putString("bt_device", dev.address).apply()
                                        showBtPicker = false
                                        connect(false, null, btMac = dev.address)
                                    }
                                    .padding(vertical = 10.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        L10n.tr("Mostek: ESP32 + L9637D (SPP, 10400 bps)"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showBtPicker = false }) { Text(L10n.tr("Anuluj")) }
            },
        )
    }

    // -- app diagnostic log dialog ------------------------------------------
    if (showAppLog) {
        val sid = appLogSessionId
        val fullLogMode = appLogIsSessionFullLog
        val sessionFile = if (!fullLogMode) sid?.let { AppLogger.sessionLogFile(it) } else null
        AppLogDialog(
            logText = appLogText,
            subtitle = appLogContext,
            clearLabel = if (sid != null) L10n.tr("Wyczyść log sesji") else L10n.tr("Wyczyść log"),
            onDismiss = { showAppLog = false },
            onShare = {
                if (fullLogMode) {
                    // the combined log the user is looking at, as a TXT file
                    val id0 = sid ?: 0L
                    scope.launch {
                        val file = runCatching {
                            withContext(Dispatchers.IO) {
                                Sharing.writeShareFile(
                                    ctx,
                                    "hvfr_log_${id0}_${System.currentTimeMillis()}.txt",
                                    appLogText,
                                )
                            }
                        }.getOrNull()
                        if (file == null) {
                            status = L10n.tr("Nie udało się utworzyć pełnego logu.")
                        } else {
                            runCatching {
                                Sharing.shareFile(
                                    ctx, file, "text/plain",
                                    L10n.fullLogShareTitle(id0),
                                    L10n.fullLogShareText(id0),
                                )
                            }
                        }
                    }
                } else {
                    val f = sessionFile ?: AppLogger.getLogFile()
                    if (f != null && f.isFile) {
                        Sharing.shareFile(
                            ctx = ctx,
                            file = f,
                            mime = "text/plain",
                            title = if (sid != null) L10n.tr("Log komunikacji — sesja #") + sid
                                    else L10n.tr("Log komunikacji aplikacji"),
                            text = "Log komunikacji (USB / K-Line) Honda Diagnostic Tool",
                        )
                    } else {
                        Sharing.shareText(
                            ctx,
                            if (sid != null) L10n.tr("Log komunikacji — sesja #") + sid else "Log komunikacji",
                            appLogText,
                        )
                    }
                }
            },
            onUploadServer = {
                appLogUploadStatus = L10n.tr("Wysyłam log na serwer...")
                val toUpload = appLogText
                scope.launch {
                    val res = AppLogger.uploadToServer(if (sid != null) toUpload else null)
                    appLogUploadStatus = res
                    if (sid == null) appLogText = AppLogger.getRecentLog()
                }
            },
            // the combined log view has nothing to clear (the 🗑 deletes the session)
            onClear = if (fullLogMode) null else ({
                if (sid != null) {
                    AppLogger.clearSessionLog(sid)
                    appLogText = L10n.tr("(brak wpisów w logu)")
                } else {
                    AppLogger.clear()
                    appLogText = AppLogger.getRecentLog()
                }
                appLogUploadStatus = ""
            }),
            onShareSessionFile = if (fullLogMode && sid != null) ({ shareSavedSession(sid) }) else null,
            uploadStatus = appLogUploadStatus,
        )
    }
    }
}

/**
 * Owns the replay playback coroutine.
 *
 * The effect is keyed on (replay session id, playing flag, run token): pausing,
 * seeking, stopping or opening another session changes the key, so the running
 * loop is cancelled right away. Every tick re-reads the latest [replayState] and
 * advances only while that exact session is still playing ([ReplayEngine.advance]
 * returns null after Pause), so samples can never keep moving once paused.
 */
@Composable
private fun ReplayPlayback(
    replayState: State<ReplayState?>,
    run: Int,
    onAdvance: (ReplayState) -> Unit,
) {
    val cur = replayState.value
    val sessionId = cur?.session?.meta?.id
    val playing = cur?.playing == true
    LaunchedEffect(sessionId, playing, run) {
        if (!playing) return@LaunchedEffect
        val start = replayState.value ?: return@LaunchedEffect
        val id = start.session.meta.id
        val n = start.samples.size
        var idx = start.index
        while (idx < n && isActive) {
            delay(start.dtMs)
            val next = ReplayEngine.advance(replayState.value, id, idx + 1) ?: break
            idx = next.index
            onAdvance(next)
        }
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
    onStep: (Int) -> Unit = {},
    liveCells: Set<String> = LiveCells.DEFAULT,
    liveLeft: LiveMetric,
    onLiveLeftChange: (LiveMetric) -> Unit,
    liveMetric: LiveMetric,
    onMetricChange: (LiveMetric) -> Unit,
    gear: Int? = null,
    status: String,
    landscape: Boolean,
    replayActive: Boolean = false,
    replayPlaying: Boolean = false,
    onReplayStop: (() -> Unit)? = null,
) {
    val view = chartWindow(samples, sampleTotal, chartEndAbs, chartPaused)
    // When paused (or scrubbing) the values show the sample at the viewed window end,
    // not the live one — the whole view freezes while recording continues in the background.
    val last = view.shown.lastOrNull() ?: samples.lastOrNull()
    // live values chosen in Settings (max 8) in canonical order; the sample
    // counter "Próbki" is always shown last as a connection-liveness indicator
    val valueCells = mapOf(
        "rpm" to { "RPM" to "${last?.rpm ?: "—"}" },
        "speed" to { L10n.tr("Prędkość") to (last?.let { "${it.speed} km/h" } ?: "—") },
        "tps" to { "TPS" to (last?.let { "%.1f %%".format(it.tps) } ?: "—") },
        "map" to { "MAP" to (last?.let { "${it.map} mBar" } ?: "—") },
        "inj" to { L10n.tr("Wtrysk") to (last?.let { "%.1f ms".format(it.inj) } ?: "—") },
        "ign" to { L10n.tr("Zapłon") to (last?.let { "%.1f °".format(it.ign) } ?: "—") },
        "ect" to { "ECT" to (last?.let { "%.1f °C".format(it.ect) } ?: "—") },
        "iat" to { "IAT" to (last?.let { "%.1f °C".format(it.iat) } ?: "—") },
        "bat" to { L10n.tr("Akumulator") to (last?.let { "%.1f V".format(it.bat) } ?: "—") },
        "fuel" to { L10n.tr("Spalanie") to (last?.let { fuelDisplay(it.fuel, it.speed) } ?: "—") },
    )
    val cells = LiveCells.enabled(liveCells).map { valueCells[it]!!() } +
        listOf(
            L10n.tr("Bieg") to (GearPos.label(gear) ?: "—"),
            L10n.tr("Próbki") to if (replayActive) "${view.curEnd}/${samples.size}" else "${samples.size}",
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
                leftMetric = liveLeft,
                rightMetric = liveMetric,
                onTogglePause = onTogglePause,
                onSeek = onSeek,
                onStep = onStep,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                fillHeight = true,
                replayActive = replayActive,
                replayPlaying = replayPlaying,
                onReplayStop = onReplayStop,
            )
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // -- status: up to 3 lines so long error messages stay fully visible --
            Text(
                L10n.tr("Status: ") + status,
                maxLines = 3,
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

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(L10n.tr("Lewa:"), style = MaterialTheme.typography.labelLarge)
                MetricSelector(liveLeft, onLiveLeftChange, compact = true)
                Spacer(Modifier.weight(1f))
                Text(L10n.tr("Prawa:"), style = MaterialTheme.typography.labelLarge)
                MetricSelector(liveMetric, onMetricChange, compact = true)
            }

            DualLiveChart(
                samples = samples,
                totalSamples = sampleTotal,
                endAbs = chartEndAbs,
                paused = chartPaused,
                leftMetric = liveLeft,
                rightMetric = liveMetric,
                onTogglePause = onTogglePause,
                onSeek = onSeek,
                onStep = onStep,
                modifier = Modifier.fillMaxWidth(),
                fillHeight = false,
                replayActive = replayActive,
                replayPlaying = replayPlaying,
                onReplayStop = onReplayStop,
            )
        }
    }
}

@Composable
fun MetricSelector(
    liveMetric: LiveMetric,
    onMetricChange: (LiveMetric) -> Unit,
    compact: Boolean,
    onColoredBar: Boolean = false,
    prefix: String = "",
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!compact) {
            Text(L10n.tr("Druga wartość:"), style = MaterialTheme.typography.labelLarge)
        }
        Box {
            OutlinedButton(
                onClick = { menuOpen = true },
                shape = BUTTON_SHAPE,
                colors = if (onColoredBar) ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                         else ButtonDefaults.outlinedButtonColors(),
                border = if (onColoredBar) androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.75f))
                         else ButtonDefaults.outlinedButtonBorder(enabled = true),
                contentPadding = PaddingValues(
                    horizontal = if (compact) 8.dp else 16.dp,
                    vertical = 0.dp,
                ),
                modifier = if (compact) Modifier.height(28.dp) else Modifier,
            ) {
                Text("$prefix${L10n.tr(liveMetric.short)} ▾", fontSize = if (compact) 10.sp else 13.sp, maxLines = 1)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                LiveMetric.entries.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(L10n.tr(m.label)) },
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
    leftMetric: LiveMetric,
    rightMetric: LiveMetric,
    onTogglePause: () -> Unit,
    onSeek: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    replayActive: Boolean = false,
    replayPlaying: Boolean = false,
    onReplayStop: (() -> Unit)? = null,
    onStep: (Int) -> Unit = {},
) {
    val view = chartWindow(samples, totalSamples, endAbs, paused)
    val curEnd = view.curEnd
    val lo = view.lo
    val hi = view.hi
    val shown = view.shown
    val leftVals = shown.map { leftMetric.pick(it) }
    val rightVals = shown.map { rightMetric.pick(it) }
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
                    "■ ${L10n.tr(leftMetric.short)} [${leftMetric.unit}]",
                    color = RPM_COLOR,
                    fontSize = if (fillHeight) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                if (replayActive || paused) {
                    Text(
                        when {
                            !replayActive -> L10n.tr("PAUZA")
                            replayPlaying -> L10n.tr("ODTWARZANIE")
                            else -> L10n.tr("ODTW. PAUZA")
                        },
                        color = if (replayActive && replayPlaying) Color(0xFF64D2FF) else Color(0xFFFFD60A),
                        fontSize = if (fillHeight) 11.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    "■ ${L10n.tr(rightMetric.short)} [${rightMetric.unit}]",
                    color = METRIC_COLOR,
                    fontSize = if (fillHeight) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }

            Row(
                Modifier.fillMaxWidth().then(
                    if (fillHeight) Modifier.weight(1f) else Modifier.height(236.dp)
                )
            ) {
                // left axis: selected left metric (red)
                Column(
                    Modifier.fillMaxHeight().width(48.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    for (i in 4 downTo 0) {
                        val v = leftMetric.yMin + (leftMetric.yMax - leftMetric.yMin) * (i / 4f)
                        Text(
                            "%.${leftMetric.decimals}f".format(v),
                            color = RPM_COLOR,
                            fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val grid = Color(0x80FFFFFF)
                    val axisColor = Color(0xFFFFFFFF)
                    for (i in 1..3) {
                        val y = h * i / 4f
                        drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 2.5f)
                        val x = w * i / 4f
                        drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 2.5f)
                    }
                    drawRect(axisColor, topLeft = Offset.Zero, size = Size(w, h), style = Stroke(width = 3f))

                    if (leftVals.size >= 2) {
                        val n = leftVals.size
                        val leftSpan = (leftMetric.yMax - leftMetric.yMin).coerceAtLeast(1f)
                        val rightSpan = (rightMetric.yMax - rightMetric.yMin).coerceAtLeast(1f)
                        fun px(i: Int) = w * i / (n - 1).toFloat()
                        fun pyLeft(v: Float) = h - ((v - leftMetric.yMin) / leftSpan).coerceIn(0f, 1f) * h
                        fun pyRight(v: Float) = h - ((v - rightMetric.yMin) / rightSpan).coerceIn(0f, 1f) * h
                        for (i in 1 until n) {
                            val a = leftVals[i - 1]
                            val b = leftVals[i]
                            if (a.isFinite() && b.isFinite()) {
                                drawLine(
                                    RPM_COLOR,
                                    Offset(px(i - 1), pyLeft(a)),
                                    Offset(px(i), pyLeft(b)),
                                    strokeWidth = 3f,
                                )
                            }
                        }
                        for (i in 1 until n) {
                            val a = rightVals[i - 1]
                            val b = rightVals[i]
                            if (a.isFinite() && b.isFinite()) {
                                drawLine(
                                    METRIC_COLOR,
                                    Offset(px(i - 1), pyRight(a)),
                                    Offset(px(i), pyRight(b)),
                                    strokeWidth = 3f,
                                )
                            }
                        }
                        val lastLeft = leftVals[n - 1]
                        if (lastLeft.isFinite()) {
                            drawCircle(RPM_COLOR, radius = 4f, center = Offset(px(n - 1), pyLeft(lastLeft)))
                        }
                        val lastRight = rightVals[n - 1]
                        if (lastRight.isFinite()) {
                            drawCircle(METRIC_COLOR, radius = 4f, center = Offset(px(n - 1), pyRight(lastRight)))
                        }
                    }
                }
                // Paused replay: left/right arrows step one sample (frame) at a time
                if (replayActive && !replayPlaying) {
                    StepArrow(
                        symbol = "◀",
                        enabled = curEnd > 1,
                        onClick = { onStep(-1) },
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 2.dp),
                    )
                    StepArrow(
                        symbol = "▶",
                        enabled = curEnd < totalSamples,
                        onClick = { onStep(1) },
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
                    )
                }
                }
                Spacer(Modifier.width(4.dp))
                // right axis: selected metric (blue)
                Column(
                    Modifier.fillMaxHeight().width(50.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start,
                ) {
                    for (i in 4 downTo 0) {
                        val v = rightMetric.yMin + (rightMetric.yMax - rightMetric.yMin) * (i / 4f)
                        Text(
                            "%.${rightMetric.decimals}f".format(v),
                            color = METRIC_COLOR,
                            fontSize = 12.sp,
                        )
                    }
                }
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BUTTON_BG,
                        contentColor = BUTTON_CONTENT,
                        disabledContainerColor = BUTTON_BG.copy(alpha = 0.4f),
                        disabledContentColor = BUTTON_CONTENT.copy(alpha = 0.4f),
                    ),
                    contentPadding = PaddingValues(
                        horizontal = if (fillHeight) 10.dp else 16.dp,
                        vertical = 0.dp,
                    ),
                    modifier = if (fillHeight) Modifier.height(32.dp) else Modifier,
                ) {
                    Text(
                        when {
                            replayActive && replayPlaying -> L10n.tr("⏸ Pauza")
                            replayActive -> L10n.tr("▶ Wznów")
                            paused -> L10n.tr("▶ Wznów")
                            else -> L10n.tr("⏸ Pauza")
                        },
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
                if (onReplayStop != null) {
                    Button(
                        onClick = onReplayStop,
                        shape = BUTTON_SHAPE,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BUTTON_BG,
                            contentColor = BUTTON_CONTENT,
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = if (fillHeight) Modifier.height(32.dp) else Modifier,
                    ) {
                        Text("■ Stop", fontSize = if (fillHeight) 11.sp else 13.sp)
                    }
                }
            }
        }
    }
}

/** Round overlay arrow used to step a paused replay one sample back/forward. */
@Composable
private fun StepArrow(
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(34.dp)
            .background(Color(0xCC1C1C1E), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol,
            color = if (enabled) Color.White else Color(0x55FFFFFF),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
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
fun DtcTab(
    connected: Boolean,
    dtcs: List<Int>,
    canShare: Boolean = false,
    busy: Boolean = false,
    onRead: () -> Unit,
    onShare: () -> Unit = {},
    onClear: () -> Unit = {},
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // two rows with equal widths: three buttons never overflow the tab,
        // regardless of language label length (PL/EN)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRead,
                    enabled = connected && !busy,
                    shape = BUTTON_SHAPE,
                    modifier = Modifier.weight(1f),
                ) { Text(L10n.tr("Odczytaj DTC"), maxLines = 1) }
                OutlinedButton(
                    onClick = onShare,
                    enabled = canShare,
                    shape = BUTTON_SHAPE,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(L10n.tr("Udostępnij DTC"), maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = { showClearConfirm = true },
                enabled = connected && !busy,
                shape = BUTTON_SHAPE,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(L10n.tr("Kasuj DTC..."))
            }
        }
        if (dtcs.isEmpty()) {
            Text(
                when {
                    connected && canShare -> L10n.tr("Brak kodów błędów — ECU nie zgłasza usterek.")
                    connected -> L10n.tr("Kody błędów nie zostały jeszcze odczytane — kliknij „Odczytaj DTC”.")
                    canShare -> L10n.tr("Brak kodów błędów (ostatni odczyt).")
                    else -> L10n.tr("Brak połączenia — połącz z ECU, aby odczytać kody błędów.")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        dtcs.forEach { code ->
            Text(
                "DTC: 0x%02X — %s".format(code, DtcDb.name(code)),
                style = MaterialTheme.typography.titleMedium,
            )
            val note = DtcDb.note(code)
            if (note.isNotBlank()) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(L10n.tr("Kasowanie DTC")) },
            text = {
                Text(
                    L10n.tr(
                        "Czy na pewno skasować wszystkie zapisane błędy z pamięci ECU?\n\n" +
                            "Tej operacji NIE można cofnąć. Kody znikną z pamięci sterownika " +
                            "(warto wcześniej zapisać raport przyciskiem „Udostępnij DTC”).",
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClear()
                    },
                    shape = BUTTON_SHAPE,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF3B30),
                        contentColor = Color.White,
                    ),
                ) {
                    Text(L10n.tr("Kasuj błędy"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }, shape = BUTTON_SHAPE) { Text("Anuluj") }
            },
        )
    }
}
