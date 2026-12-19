package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.layout.*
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
 * Simple and unambiguous: ONE giant imperative instruction per phase:
 *   "TERAZ WYŁĄCZ ZAPŁON" -> "TERAZ WŁĄCZ ZAPŁON" -> "ODBLOKOWANO"
 * Phases arrive from Flasher as explicit tags: [OFF] [ON] [DONE] [FAIL] [INFO].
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
        isOff -> "kluczyk w pozycji OFF"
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
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(icon, fontSize = 52.sp)
                Spacer(Modifier.height(12.dp))
                Text(
                    if (isFail) "Błąd procedury security" else "Procedura wejścia w tryb ROM",
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))

                Text(
                    bigText,
                    fontSize = if (isFail) 24.sp else 32.sp,
                    fontWeight = FontWeight.Black,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
                if (subText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        subText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!isFail) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Czas kroku: $elapsed s",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(28.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(20.dp))
                Text(
                    hint,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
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
