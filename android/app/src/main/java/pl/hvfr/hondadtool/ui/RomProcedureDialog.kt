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
 * Impossible to miss: giant step text + live per-step seconds counter.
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

    val isOff = step.contains("WYŁĄCZ", ignoreCase = true)
    val isOn = !isOff && step.contains("WŁĄCZ", ignoreCase = true)
    val accent = when {
        isOff -> Color(0xFFFF9500)
        isOn -> Color(0xFF30D158)
        else -> Color(0xFF0A84FF)
    }
    val icon = when {
        isOff -> "🔑"
        isOn -> "⚡"
        else -> "🔌"
    }
    val hint = when {
        isOff -> "Wyjmij kluczyk ze stacyjki.\nAplikacja sama wykryje uśpienie ECU i poprosi o włączenie zapłonu (do 25 s)."
        isOn -> "Przekręć kluczyk na ON.\nHasło security zostanie wysłane automatycznie w oknie rozruchu ECU (do 30 s).\nNie klikaj niczego — wszystko dzieje się samo."
        else -> "Trwa komunikacja z ECU. Nie odłączaj kabla i nie wyłączaj zapłonu."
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
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(icon, fontSize = 56.sp)
                Spacer(Modifier.height(16.dp))
                Text(
                    "Procedura dostępu do ROM",
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    step.removePrefix("🔑 ").removePrefix("⚡ "),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Czas kroku: $elapsed s",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(24.dp))
                Text(
                    hint,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "Nie zamykaj aplikacji i nie odłączaj kabla USB.",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
