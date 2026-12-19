package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/**
 * Full-screen, non-dismissable guided wizard for the ROM security procedure.
 *
 * Phases arrive from Flasher as EXPLICIT tags — no substring guessing:
 *   [OFF]  "TERAZ WYŁĄCZ ZAPŁON"   (orange)
 *   [ON]   "TERAZ WŁĄCZ ZAPŁON"    (green)
 *   [DONE] "ODBLOKOWANO"           (green)
 *   [FAIL] "PROCEDURA PRZERWANA"   (red)
 *   [INFO] neutral status          (blue)
 * All steps are shown as a visible sequence (current ▶, done ✓, pending •).
 */
@Composable
fun RomProcedureDialog(step: String) {
    var elapsed by remember(step) { mutableIntStateOf(0) }
    LaunchedEffect(step) {
        elapsed = 0
        while (true) {
            delay(1000)
            elapsed++
        }
    }

    val tag = when {
        step.startsWith("[OFF]") -> "OFF"
        step.startsWith("[ON]") -> "ON"
        step.startsWith("[DONE]") -> "DONE"
        step.startsWith("[FAIL]") -> "FAIL"
        else -> "INFO"
    }
    val message = step.substringAfter(']').trim()

    val isOff = tag == "OFF" && !message.contains("Wciąż czekam", ignoreCase = true)
    val isOn = tag == "ON"
    val isDone = tag == "DONE"
    val isFail = tag == "FAIL"

    data class StepRow(val label: String, val state: Int) // 0=pending, 1=active, 2=done
    val rows = listOf(
        StepRow("1. TERAZ WYŁĄCZ ZAPŁON (kluczyk OFF)", if (isOff) 1 else if (isOn || isDone) 2 else 0),
        StepRow("2. TERAZ WŁĄCZ ZAPŁON (kluczyk ON)", if (isOn) 1 else if (isDone) 2 else 0),
        StepRow("3. Odblokowanie security + odczyt ROM", if (isDone) 1 else 0),
    )

    val accent = when {
        isFail -> Color(0xFFFF3B30)
        isOff -> Color(0xFFFF9500)
        isOn || isDone -> Color(0xFF30D158)
        else -> Color(0xFF0A84FF)
    }
    val icon = when {
        isFail -> "⛔"
        isOff -> "🔑"
        isOn -> "⚡"
        isDone -> "🔓"
        else -> "🔌"
    }
    val bigText = when {
        isFail -> "PROCEDURA PRZERWANA"
        isOff -> "TERAZ WYŁĄCZ ZAPŁON"
        isOn -> "TERAZ WŁĄCZ ZAPŁON"
        isDone -> "ODBLOKOWANO — start odczytu"
        else -> message
    }
    val subText = when {
        isFail -> message
        isOff -> "wyjmij kluczyk ze stacyjki"
        isOn -> "przekręć kluczyk na ON — nie klikaj niczego"
        isDone -> "hasło przyjęte przez ECU"
        else -> ""
    }
    val hint = when {
        isOff -> "Aplikacja sama wykryje uśpienie ECU (do 25 s)\ni natychmiast poprosi o włączenie zapłonu."
        isOn -> "Hasło security zostanie wysłane automatycznie\nw oknie rozruchu ECU (do 30 s)."
        isDone -> "Rozpoczyna się odczyt pamięci ROM."
        isFail -> "Po chwili procedura zostanie powtórzona automatycznie."
        else -> "Trwa komunikacja z ECU. Nie odłączaj kabla."
    }

    Dialog(
        onDismissRequest = { /* non-dismissable — the procedure must finish */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (isFail) Color(0xFF2A0A0A) else MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(icon, fontSize = 48.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (isFail) "Błąd procedury security" else "Procedura wejścia w tryb ROM",
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))

                Text(
                    bigText,
                    fontSize = if (isFail) 24.sp else 30.sp,
                    fontWeight = FontWeight.Black,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
                if (subText.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        subText,
                        fontSize = if (isFail) 15.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!isFail) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Czas kroku: $elapsed s",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (!isFail) {
                    Spacer(Modifier.height(24.dp))
                    rows.forEach { row ->
                        val bg = when (row.state) {
                            1 -> Color(0xFF2C2C2E)
                            2 -> Color(0xFF1B4332)
                            else -> Color(0x11000000)
                        }
                        val fg = when (row.state) {
                            1 -> Color.White
                            2 -> Color(0xFF69F0AE)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val badge = when (row.state) {
                                1 -> "▶"
                                2 -> "✓"
                                else -> "•"
                            }
                            Text(
                                badge,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                color = fg,
                                modifier = Modifier
                                    .background(fg.copy(alpha = 0.15f), CircleShape)
                                    .padding(6.dp),
                            )
                            Text(
                                row.label,
                                fontSize = 15.sp,
                                fontWeight = if (row.state == 1) FontWeight.Bold else FontWeight.Normal,
                                color = fg,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }

                Spacer(Modifier.height(20.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                Text(
                    hint,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Ekran pozostanie włączony do końca procedury.\nNie zamykaj aplikacji i nie odłączaj kabla USB.",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
