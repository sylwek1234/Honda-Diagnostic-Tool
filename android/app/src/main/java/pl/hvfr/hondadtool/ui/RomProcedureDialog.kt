package pl.hvfr.hondadtool.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import pl.hvfr.hondadtool.L10n

/**
 * Full-screen, non-dismissable guided wizard for the ROM security procedure.
 * Simple and unambiguous: ONE giant imperative instruction per phase:
 *   "TERAZ WYŁĄCZ ZAPŁON" -> "TERAZ WŁĄCZ ZAPŁON" -> "ODBLOKOWANO"
 * Phases arrive from Flasher as explicit tags: [OFF] [ON] [DONE] [FAIL] [INFO].
 */
@Composable
fun RomProcedureDialog(
    step: String,
    batteryV: Double? = null,
    onCancel: (() -> Unit)? = null,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var elapsed by remember(step) { mutableIntStateOf(0) }
    var cancelling by remember { mutableStateOf(false) }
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

    val isOff = tag == "OFF" &&
        !message.contains("Wciąż czekam", ignoreCase = true) &&
        !message.contains("Still waiting", ignoreCase = true)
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
        isFail -> L10n.tr("PROCEDURA PRZERWANA")
        isOff -> L10n.tr("TERAZ WYŁĄCZ ZAPŁON")
        isOn -> L10n.tr("TERAZ WŁĄCZ ZAPŁON")
        isDone -> L10n.tr("ODBLOKOWANO — start operacji")
        else -> message
    }
    val subText = when {
        isFail -> message
        isOff -> L10n.tr("kluczyk w pozycji OFF")
        isOn -> L10n.tr("przekręć kluczyk na ON — nie klikaj niczego")
        isDone -> L10n.tr("hasło przyjęte przez ECU")
        else -> ""
    }
    val hint = when {
        isOff -> L10n.tr("Aplikacja sama wykryje uśpienie ECU (do 25 s)\ni natychmiast poprosi o włączenie zapłonu.")
        isOn -> L10n.tr("Hasło security zostanie wysłane automatycznie\nw oknie rozruchu ECU (do 30 s).")
        isDone -> L10n.tr("Hasło przyjęte — rozpoczynam operację na pamięci ROM.")
        isFail -> L10n.tr("Po chwili procedura zostanie powtórzona automatycznie.")
        else -> L10n.tr("Trwa komunikacja z ECU. Nie odłączaj kabla.")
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
            Box(Modifier.fillMaxSize()) {
            // Compact spacing in landscape so the whole wizard fits one screen
            // in both orientations without scrolling.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (landscape) 10.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(icon, fontSize = if (landscape) 28.sp else 52.sp)
                Spacer(Modifier.height(if (landscape) 2.dp else 12.dp))
                Text(
                    if (isFail) L10n.tr("Błąd procedury security") else L10n.tr("Procedura wejścia w tryb ROM"),
                    fontSize = if (landscape) 11.sp else 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(if (landscape) 4.dp else 24.dp))

                Text(
                    bigText,
                    fontSize = when {
                        landscape -> if (isFail) 19.sp else 24.sp
                        isFail -> 24.sp
                        else -> 32.sp
                    },
                    fontWeight = FontWeight.Black,
                    color = accent,
                    textAlign = TextAlign.Center,
                )
                if (subText.isNotBlank()) {
                    Spacer(Modifier.height(if (landscape) 2.dp else 10.dp))
                    Text(
                        subText,
                        fontSize = if (landscape) 13.sp else 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!isFail) {
                    Spacer(Modifier.height(if (landscape) 2.dp else 12.dp))
                    Text(
                        L10n.tr("Czas kroku: ") + "$elapsed s",
                        fontSize = if (landscape) 11.sp else 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(if (landscape) 8.dp else 28.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(if (landscape) 6.dp else 20.dp))
                Text(
                    hint,
                    fontSize = if (landscape) 11.sp else 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(if (landscape) 4.dp else 12.dp))
                Text(
                    L10n.tr("Ekran pozostanie włączony do końca procedury.\nNie zamykaj aplikacji i nie odłączaj kabla USB."),
                    fontSize = if (landscape) 11.sp else 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                if (onCancel != null) {
                    Spacer(Modifier.height(if (landscape) 6.dp else 14.dp))
                    OutlinedButton(
                        onClick = {
                            if (!cancelling) {
                                cancelling = true
                                onCancel()
                            }
                        },
                        enabled = !cancelling,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF3B30)),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                        modifier = Modifier.height(if (landscape) 32.dp else 42.dp),
                    ) {
                        Text(
                            if (cancelling) L10n.tr("Anulowanie...") else L10n.tr("Anuluj procedurę"),
                            fontSize = if (landscape) 12.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            val v = batteryV
            if (v != null && v > 0.5) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (landscape) 10.dp else 16.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        "Akumulator",
                        fontSize = if (landscape) 9.sp else 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "%.1f V".format(v),
                        fontSize = if (landscape) 22.sp else 28.sp,
                        fontWeight = FontWeight.Black,
                        color = when {
                            v >= 12.5 -> Color(0xFF1E8E3E)
                            v >= 12.0 -> Color(0xFFB25E00)
                            else -> Color(0xFFC62828)
                        },
                    )
                }
            }
            }
        }
    }
}
