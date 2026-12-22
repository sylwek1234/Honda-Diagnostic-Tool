package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.core.TableScan

/**
 * Table scanner tab (port of the Windows "Skaner tabel"): requests every
 * table 0x00-0xFF, shows the raw payloads live and shares the report as
 * JSON/TXT. Used to hunt for undocumented fields (gear, fuel level...) by
 * comparing dumps taken in different bike states.
 */
@Composable
fun ScannerTab(
    connected: Boolean,
    scanning: Boolean,
    progress: Int,
    summary: String,
    resultText: String,
    canShare: Boolean,
    landscape: Boolean,
    onStart: () -> Unit,
    onShareJson: () -> Unit,
    onShareTxt: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            L10n.tr("Skaner tabel"),
            fontSize = if (landscape) 14.sp else 16.sp,
            fontWeight = FontWeight.Bold,
        )
        if (!connected) {
            Text(
                L10n.tr("Połącz z ECU, aby skanować tabele."),
                fontSize = if (landscape) 11.sp else 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onStart,
                enabled = connected && !scanning,
                shape = BUTTON_SHAPE,
            ) {
                Text(
                    L10n.tr("Skanuj 0x00-0xFF"),
                    fontSize = if (landscape) 11.sp else 13.sp,
                )
            }
            LinearProgressIndicator(
                progress = { progress / (TableScan.LAST_TID + 1).toFloat() },
                modifier = Modifier.weight(1f),
            )
            Text(
                "$progress/256",
                fontSize = if (landscape) 10.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (summary.isNotEmpty()) {
            Text(
                summary,
                fontSize = if (landscape) 11.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (resultText.isNotEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (landscape) 220.dp else 300.dp)
                    .background(Color(0xFF0B0F14), RoundedCornerShape(8.dp))
                    .padding(8.dp),
            ) {
                SelectionContainer {
                    Text(
                        resultText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = if (landscape) 8.sp else 10.sp,
                        lineHeight = if (landscape) 10.sp else 12.sp,
                        color = Color(0xFFB9C4D1),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onShareJson,
                    enabled = canShare && !scanning,
                    shape = BUTTON_SHAPE,
                ) {
                    Text(L10n.tr("Udostępnij JSON"), fontSize = if (landscape) 11.sp else 13.sp)
                }
                OutlinedButton(
                    onClick = onShareTxt,
                    enabled = canShare && !scanning,
                    shape = BUTTON_SHAPE,
                ) {
                    Text(L10n.tr("Udostępnij TXT"), fontSize = if (landscape) 11.sp else 13.sp)
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}
