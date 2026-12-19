package pl.hvfr.hondadtool.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.core.Flasher
import java.io.File

/** Outcome shown in the mandatory-click dialog after a ROM dump attempt. */
data class RomReadOutcome(
    val title: String,
    val message: String,
    val ok: Boolean,
)

private val CARD_BG = Color(0xFF2C2C2E).copy(alpha = 0.06f)

@Composable
private fun ActionProgressBar(
    progress: Int,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
) {
    val pct = progress.coerceIn(0, 100)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        if (pct > 0) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(pct / 100f)
                    .align(Alignment.CenterStart)
                    .background(color),
            )
        }
        Text(
            "$pct%",
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Battery voltage, top-right, big font (read/write screen). */
@Composable
private fun BatteryBadge(voltage: Double?, landscape: Boolean) {
    val v = voltage ?: 0.0
    val known = voltage != null && v > 0.5
    val valueColor = when {
        !known -> MaterialTheme.colorScheme.onSurfaceVariant
        v >= 12.5 -> Color(0xFF1E8E3E)
        v >= 12.0 -> Color(0xFFB25E00)
        else -> Color(0xFFC62828)
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(
            "Akumulator",
            fontSize = if (landscape) 9.sp else 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            if (known) "%.1f V".format(v) else "— V",
            fontSize = if (landscape) 22.sp else 26.sp,
            fontWeight = FontWeight.Black,
            color = valueColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Modal result dialog for a finished ROM read — must be acknowledged with OK. */
@Composable
fun RomReadResultDialog(outcome: RomReadOutcome, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { /* wymagane kliknięcie OK */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
        icon = {
            Text(
                if (outcome.ok) "✓" else "⚠",
                fontSize = 38.sp,
                fontWeight = FontWeight.Black,
                color = if (outcome.ok) Color(0xFF30D158) else Color(0xFFFF3B30),
            )
        },
        title = {
            Text(
                outcome.title,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        },
        text = {
            Text(
                outcome.message,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = BUTTON_SHAPE,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (outcome.ok) Color(0xFF1B873F) else Color(0xFFC62828),
                    contentColor = Color.White,
                ),
            ) {
                Text("OK", fontWeight = FontWeight.Bold)
            }
        },
    )
}

/**
 * ROM / Flash tab (direct Android port of Windows ui/main_window.py ROM/Flash panel).
 * Supports reading/backup of ECU ROM (.bin), file inspection with checksum validation,
 * guided flash writing and emergency recovery mode.
 */
@Composable
fun RomFlashTab(
    connected: Boolean,
    busy: Boolean,
    onStartRead: (sizeKb: Int) -> Unit,
    onCancelRead: () -> Unit,
    onStartWrite: (binBytes: ByteArray, fileName: String, recover: Boolean) -> Unit,
    onShareFile: (File) -> Unit,
    readProgress: Int,
    readStatus: String,
    flashProgress: Int,
    flashStatus: String,
    readActive: Boolean,
    flashActive: Boolean,
    lastReadBackup: File?,
    landscape: Boolean = false,
    batteryV: Double? = null,
) {
    val ctx = LocalContext.current
    val btnShape = RoundedCornerShape(8.dp)
    val btnDark = Color(0xFF2C2C2E)
    val blue = Color(0xFF0A84FF)
    val red = Color(0xFFFF3B30)

    var selectedSizeKb by remember { mutableStateOf(512) }
    var stagedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var stagedName by remember { mutableStateOf("") }
    var stagedChecksumInfo by remember { mutableStateOf("") }
    var stagedOk by remember { mutableStateOf(false) }

    var showConfirmDialog by remember { mutableStateOf(false) }
    var showFinalConfirmDialog by remember { mutableStateOf(false) }
    var showRecoverConfirmDialog by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "plik.bin"
                    stagedBytes = bytes
                    stagedName = name
                    if (bytes.size != 512 * 1024 && bytes.size != 256 * 1024 && bytes.size != 1024 * 1024) {
                        stagedChecksumInfo = "Błąd: rozmiar pliku ${bytes.size} B (oczekiwano 512 kB / 524 288 B)"
                        stagedOk = false
                    } else {
                        val kb = bytes.size / 1024
                        val cs = Flasher.validateRomChecksum(bytes, Flasher.CHECKSUM_ADDRESSES[kb] ?: (bytes.size - 8))
                        if (cs.ok) {
                            stagedChecksumInfo = "Plik prawidłowy ($kb kB, suma 0x%02X zgodna)".format(cs.stored)
                            stagedOk = true
                        } else {
                            stagedChecksumInfo = "BŁĄD sumy kontrolnej: zapisana 0x%02X, obliczona 0x%02X".format(cs.stored, cs.computed)
                            stagedOk = false
                        }
                    }
                }
            }.onFailure {
                stagedChecksumInfo = "Błąd odczytu pliku: ${it.message?.take(80)}"
                stagedOk = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (landscape) 0.dp else 2.dp),
        verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 8.dp),
    ) {
        // Header: title left, battery voltage top-right in large font
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "ROM / Flash",
                    fontSize = if (landscape) 15.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (!landscape) {
                    Text(
                        "Kopia ROM, zapis Flash i Recovery",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            BatteryBadge(batteryV, landscape)
        }

        if (landscape) {
            // Landscape: two columns so the whole ROM action fits on one screen
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ReadCard(
                    modifier = Modifier.weight(1f),
                    connected = connected,
                    busy = busy,
                    landscape = true,
                    selectedSizeKb = selectedSizeKb,
                    onSelectSize = { selectedSizeKb = it },
                    onStartRead = onStartRead,
                    onCancelRead = onCancelRead,
                    onShareFile = onShareFile,
                    readActive = readActive,
                    readProgress = readProgress,
                    readStatus = readStatus,
                    lastReadBackup = lastReadBackup,
                    flashActive = flashActive,
                    btnShape = btnShape,
                    btnDark = btnDark,
                    blue = blue,
                    red = red,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WriteCard(
                        modifier = Modifier.fillMaxWidth(),
                        connected = connected,
                        busy = busy,
                        landscape = true,
                        stagedName = stagedName,
                        stagedOk = stagedOk,
                        stagedChecksumInfo = stagedChecksumInfo,
                        flashActive = flashActive,
                        flashProgress = flashProgress,
                        flashStatus = flashStatus,
                        readActive = readActive,
                        onPickFile = { filePicker.launch("*/*") },
                        onRequestWrite = { showConfirmDialog = true },
                        btnShape = btnShape,
                        red = red,
                    )
                    RecoveryCard(
                        modifier = Modifier.fillMaxWidth(),
                        connected = connected,
                        busy = busy,
                        landscape = true,
                        stagedOk = stagedOk,
                        flashActive = flashActive,
                        readActive = readActive,
                        onRequestRecover = { showRecoverConfirmDialog = true },
                        btnShape = btnShape,
                    )
                }
            }
        } else {
            ReadCard(
                modifier = Modifier.fillMaxWidth(),
                connected = connected,
                busy = busy,
                landscape = false,
                selectedSizeKb = selectedSizeKb,
                onSelectSize = { selectedSizeKb = it },
                onStartRead = onStartRead,
                onCancelRead = onCancelRead,
                onShareFile = onShareFile,
                readActive = readActive,
                readProgress = readProgress,
                readStatus = readStatus,
                lastReadBackup = lastReadBackup,
                flashActive = flashActive,
                btnShape = btnShape,
                btnDark = btnDark,
                blue = blue,
                red = red,
            )
            WriteCard(
                modifier = Modifier.fillMaxWidth(),
                connected = connected,
                busy = busy,
                landscape = false,
                stagedName = stagedName,
                stagedOk = stagedOk,
                stagedChecksumInfo = stagedChecksumInfo,
                flashActive = flashActive,
                flashProgress = flashProgress,
                flashStatus = flashStatus,
                readActive = readActive,
                onPickFile = { filePicker.launch("*/*") },
                onRequestWrite = { showConfirmDialog = true },
                btnShape = btnShape,
                red = red,
            )
            RecoveryCard(
                modifier = Modifier.fillMaxWidth(),
                connected = connected,
                busy = busy,
                landscape = false,
                stagedOk = stagedOk,
                flashActive = flashActive,
                readActive = readActive,
                onRequestRecover = { showRecoverConfirmDialog = true },
                btnShape = btnShape,
            )
        }
    }

    // Dialog potwierdzenia #1
    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text("Ostrzeżenie przed zapisem Flash") },
            text = {
                Text(
                    "Zamierzasz zapisać plik \"$stagedName\" do pamięci ECU motocykla.\n\n" +
                        "1. Upewnij się, że motocykl ma sprawny akumulator (min. 12.5V).\n" +
                        "2. NIE rozłączaj kabla i NIE wyłączaj zapłonu w trakcie zapisu.\n\n" +
                        "Czy chcesz przejść do ostatecznego potwierdzenia?",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        showFinalConfirmDialog = true
                    },
                    shape = btnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = red),
                ) {
                    Text("Rozumiem, dalej")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }, shape = btnShape) { Text("Anuluj") }
            },
        )
    }

    // Dialog ostatecznego potwierdzenia #2
    if (showFinalConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showFinalConfirmDialog = false },
            title = { Text("Ostateczne potwierdzenie") },
            text = {
                Text(
                    "ECU zostanie skasowane, a następnie zaprogramowane nową zawartością.\n" +
                        "Kliknij ZAPISZ FLASH, aby rozpocząć proces.",
                    fontWeight = FontWeight.SemiBold,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinalConfirmDialog = false
                        stagedBytes?.let { onStartWrite(it, stagedName, false) }
                    },
                    shape = btnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = red),
                ) {
                    Text("ZAPISZ FLASH")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinalConfirmDialog = false }, shape = btnShape) { Text("Anuluj") }
            },
        )
    }

    // Dialog Recovery
    if (showRecoverConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRecoverConfirmDialog = false },
            title = { Text("Ratunkowe wgrywanie (Recovery 7B)") },
            text = {
                Text(
                    "Ta funkcja łączy się w trybie awaryjnym (brama 7B) i wgrywa wybrany plik $stagedName.\n" +
                        "Używaj tylko wtedy, gdy ECU nie odpowiada normalnie po przerwaniu zapisu.\n\nRozpocząć?",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRecoverConfirmDialog = false
                        stagedBytes?.let { onStartWrite(it, stagedName, true) }
                    },
                    shape = btnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = red),
                ) {
                    Text("Uruchom Recovery")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRecoverConfirmDialog = false }, shape = btnShape) { Text("Anuluj") }
            },
        )
    }
}

@Composable
private fun ReadCard(
    modifier: Modifier,
    connected: Boolean,
    busy: Boolean,
    flashActive: Boolean,
    landscape: Boolean,
    selectedSizeKb: Int,
    onSelectSize: (Int) -> Unit,
    onStartRead: (Int) -> Unit,
    onCancelRead: () -> Unit,
    onShareFile: (File) -> Unit,
    readActive: Boolean,
    readProgress: Int,
    readStatus: String,
    lastReadBackup: File?,
    btnShape: RoundedCornerShape,
    btnDark: Color,
    blue: Color,
    red: Color,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (landscape) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 8.dp),
        ) {
            Text(
                "Kopia zapasowa ROM (odczyt z ECU)",
                fontSize = if (landscape) 13.sp else 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!landscape) {
                Text(
                    "Zrzut pamięci Flash do pliku .bin (zapis w Pobranych).",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Rozmiar:", fontSize = if (landscape) 11.sp else 12.sp)
                listOf(512 to "512 kB", 256 to "256 kB", 1024 to "1 MB").forEach { (kb, label) ->
                    FilterChip(
                        selected = selectedSizeKb == kb,
                        onClick = { if (!readActive) onSelectSize(kb) },
                        label = { Text(label, fontSize = if (landscape) 10.sp else 11.sp, maxLines = 1) },
                        shape = btnShape,
                        modifier = Modifier.height(if (landscape) 30.dp else 32.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (readActive) {
                    // Progress bar takes the place of "Zgraj ROM"; "Przerwij" aligned right.
                    ActionProgressBar(
                        progress = readProgress,
                        color = blue,
                        modifier = Modifier.weight(1f).height(if (landscape) 32.dp else 36.dp),
                        fontSize = if (landscape) 12.sp else 13.sp,
                    )
                    Button(
                        onClick = onCancelRead,
                        shape = btnShape,
                        colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(if (landscape) 32.dp else 36.dp),
                    ) {
                        Text("Przerwij", fontSize = if (landscape) 12.sp else 13.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = { onStartRead(selectedSizeKb) },
                        enabled = connected && !busy && !flashActive,
                        shape = btnShape,
                        colors = ButtonDefaults.buttonColors(containerColor = btnDark, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).height(if (landscape) 32.dp else 36.dp),
                    ) {
                        Text("Zgraj ROM", fontSize = if (landscape) 12.sp else 13.sp, fontWeight = FontWeight.Bold)
                    }
                    if (lastReadBackup != null) {
                        OutlinedButton(
                            onClick = { onShareFile(lastReadBackup) },
                            shape = btnShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(if (landscape) 32.dp else 36.dp),
                        ) {
                            Text("Udostępnij .bin", fontSize = if (landscape) 11.sp else 12.sp, maxLines = 1)
                        }
                    }
                }
            }

            if (readStatus.isNotBlank()) {
                val isInstruction = readStatus.startsWith("🔑") || readStatus.startsWith("⚡")
                val isError = readStatus.contains("BŁĄD", ignoreCase = true) || readStatus.contains("odrzucone", ignoreCase = true)
                Text(
                    readStatus,
                    fontSize = when {
                        isInstruction -> if (landscape) 12.sp else 14.sp
                        landscape -> 11.sp
                        else -> 12.sp
                    },
                    fontWeight = if (isInstruction) FontWeight.Bold else FontWeight.Medium,
                    lineHeight = if (landscape) 14.sp else 16.sp,
                    color = when {
                        isError -> MaterialTheme.colorScheme.error
                        isInstruction -> Color(0xFFFF9500)
                        else -> blue
                    },
                )
            }
        }
    }
}

@Composable
private fun WriteCard(
    modifier: Modifier,
    connected: Boolean,
    busy: Boolean,
    landscape: Boolean,
    stagedName: String,
    stagedOk: Boolean,
    stagedChecksumInfo: String,
    flashActive: Boolean,
    flashProgress: Int,
    flashStatus: String,
    readActive: Boolean,
    onPickFile: () -> Unit,
    onRequestWrite: () -> Unit,
    btnShape: RoundedCornerShape,
    red: Color,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (landscape) 10.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (landscape) 6.dp else 8.dp),
        ) {
            Text(
                "Wgrywanie pamięci Flash (zapis ROM)",
                fontSize = if (landscape) 13.sp else 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFF9500),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!landscape) {
                Text(
                    "Plik .bin z poprawną sumą kontrolną; akumulator > 12.5 V.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !flashActive && !readActive,
                    shape = btnShape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(if (landscape) 32.dp else 36.dp),
                ) {
                    Text(
                        if (stagedName.isBlank()) "Wybierz plik .bin..." else "Zmień plik",
                        fontSize = if (landscape) 11.sp else 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onRequestWrite,
                    enabled = connected && stagedOk && !busy && !flashActive && !readActive,
                    shape = btnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(if (landscape) 32.dp else 36.dp),
                ) {
                    Text("Wgraj Flash", fontSize = if (landscape) 12.sp else 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            if (stagedName.isNotBlank()) {
                Text(
                    "Wybrany: $stagedName",
                    fontSize = if (landscape) 11.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stagedChecksumInfo,
                    fontSize = if (landscape) 10.sp else 11.sp,
                    lineHeight = if (landscape) 12.sp else 14.sp,
                    color = if (stagedOk) Color(0xFF1E8E3E) else MaterialTheme.colorScheme.error,
                )
            }

            if (flashActive || flashProgress > 0) {
                ActionProgressBar(
                    progress = flashProgress,
                    color = red,
                    modifier = Modifier.fillMaxWidth().height(if (landscape) 20.dp else 24.dp),
                    fontSize = if (landscape) 10.sp else 11.sp,
                )
            }

            if (flashStatus.isNotBlank()) {
                Text(
                    flashStatus,
                    fontSize = if (landscape) 11.sp else 12.sp,
                    lineHeight = if (landscape) 13.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (flashStatus.contains("BŁĄD", ignoreCase = true)) MaterialTheme.colorScheme.error
                    else Color(0xFFFF9500),
                )
            }
        }
    }
}

@Composable
private fun RecoveryCard(
    modifier: Modifier,
    connected: Boolean,
    busy: Boolean,
    landscape: Boolean,
    stagedOk: Boolean,
    flashActive: Boolean,
    readActive: Boolean,
    onRequestRecover: () -> Unit,
    btnShape: RoundedCornerShape,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        ),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (landscape) 10.dp else 12.dp, vertical = if (landscape) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Tryb awaryjny (Recovery 7B)",
                    fontSize = if (landscape) 12.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Odzyskiwanie ECU po nieudanym zapisie.",
                    fontSize = if (landscape) 10.sp else 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onRequestRecover,
                enabled = connected && stagedOk && !busy && !flashActive && !readActive,
                shape = btnShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(if (landscape) 30.dp else 34.dp),
            ) {
                Text("Recovery 7B...", fontSize = if (landscape) 11.sp else 12.sp, maxLines = 1)
            }
        }
    }
}
