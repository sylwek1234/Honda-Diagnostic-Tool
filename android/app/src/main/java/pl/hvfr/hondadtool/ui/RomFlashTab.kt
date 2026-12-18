package pl.hvfr.hondadtool.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.core.Flasher
import java.io.File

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
) {
    val ctx = LocalContext.current
    val btnShape = RoundedCornerShape(8.dp)
    val btnDark = Color(0xFF2C2C2E)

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
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // --- 1. KOPIA ZAPASOWA (ODCZYT ROM) ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Kopia zapasowa ROM (odczyt z ECU)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Zrzut pamięci Flash motocykla do pliku binarnego .bin.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Rozmiar:", fontSize = 13.sp)
                    listOf(512 to "512 kB", 256 to "256 kB", 1024 to "1 MB").forEach { (kb, label) ->
                        FilterChip(
                            selected = selectedSizeKb == kb,
                            onClick = { if (!readActive) selectedSizeKb = kb },
                            label = { Text(label, fontSize = 12.sp) },
                            shape = btnShape,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onStartRead(selectedSizeKb) },
                        enabled = connected && !busy && !readActive && !flashActive,
                        shape = btnShape,
                        colors = ButtonDefaults.buttonColors(containerColor = btnDark, contentColor = Color.White),
                        modifier = Modifier.weight(1f).height(36.dp),
                    ) {
                        Text("Zgraj ROM", fontSize = 13.sp)
                    }

                    if (readActive) {
                        OutlinedButton(
                            onClick = onCancelRead,
                            shape = btnShape,
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text("Przerwij", fontSize = 13.sp)
                        }
                    }

                    if (lastReadBackup != null && !readActive) {
                        OutlinedButton(
                            onClick = { onShareFile(lastReadBackup) },
                            shape = btnShape,
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text("Udostępnij .bin", fontSize = 13.sp)
                        }
                    }
                }

                if (readActive || readProgress > 0) {
                    LinearProgressIndicator(
                        progress = { readProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                }

                if (readStatus.isNotBlank()) {
                    val isInstruction = readStatus.startsWith("🔑") || readStatus.startsWith("⚡")
                    val isError = readStatus.contains("BŁĄD", ignoreCase = true) || readStatus.contains("odrzucone", ignoreCase = true)
                    Text(
                        readStatus,
                        fontSize = if (isInstruction) 14.sp else 12.sp,
                        fontWeight = if (isInstruction) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            isError -> MaterialTheme.colorScheme.error
                            isInstruction -> Color(0xFFFF9500)
                            else -> Color(0xFF0A84FF)
                        },
                    )
                }
            }
        }

        // --- 2. ZAPIS FLASH (WGROWANIE ROM) ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Wgrywanie pamięci Flash (Zapis ROM)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFF9500),
                )
                Text(
                    "Wymagany plik .bin o zweryfikowanej sumie kontrolnej i stabilne zasilanie akumulatora (>12.5V).",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { filePicker.launch("*/*") },
                        enabled = !flashActive && !readActive,
                        shape = btnShape,
                        modifier = Modifier.weight(1f).height(36.dp),
                    ) {
                        Text(if (stagedName.isBlank()) "Wybierz plik .bin..." else "Zmień plik", fontSize = 13.sp)
                    }

                    Button(
                        onClick = { showConfirmDialog = true },
                        enabled = connected && stagedOk && !busy && !flashActive && !readActive,
                        shape = btnShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFFF3B30),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f).height(36.dp),
                    ) {
                        Text("Wgraj Flash", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (stagedName.isNotBlank()) {
                    Text("Wybrany: $stagedName", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        stagedChecksumInfo,
                        fontSize = 12.sp,
                        color = if (stagedOk) Color(0xFF30D158) else MaterialTheme.colorScheme.error,
                    )
                }

                if (flashActive || flashProgress > 0) {
                    LinearProgressIndicator(
                        progress = { flashProgress / 100f },
                        color = Color(0xFFFF3B30),
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                }

                if (flashStatus.isNotBlank()) {
                    Text(
                        flashStatus,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (flashStatus.contains("BŁĄD", ignoreCase = true)) MaterialTheme.colorScheme.error
                        else Color(0xFFFF9500),
                    )
                }
            }
        }

        // --- 3. RATUNKOWY ZAPIS RECOVERY (7B) ---
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Tryb awaryjny (Recovery 7B)",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Procedura odzyskiwania ECU zablokowanego po nieudanym zapisie.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { showRecoverConfirmDialog = true },
                    enabled = connected && stagedOk && !busy && !flashActive && !readActive,
                    shape = btnShape,
                    modifier = Modifier.fillMaxWidth().height(36.dp),
                ) {
                    Text("Ratunkowy zapis Recovery (7B)...", fontSize = 12.sp)
                }
            }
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30)),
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
