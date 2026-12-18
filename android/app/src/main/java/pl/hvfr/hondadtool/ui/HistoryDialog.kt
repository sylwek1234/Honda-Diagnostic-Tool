package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.session.SessionMeta

/**
 * Saved-session history from the top-bar menu: replay, share .hvfr and
 * generate/share the full session log.
 */
@Composable
fun HistoryDialog(
    sessions: List<SessionMeta>,
    message: String,
    onDismiss: () -> Unit,
    onReplay: (Long) -> Unit,
    onShareSession: (Long) -> Unit,
    onShareFullLog: (Long) -> Unit,
) {
    val btnShape = RoundedCornerShape(8.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Historia sesji") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (message.isNotBlank()) {
                    Text(message, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                if (sessions.isEmpty()) {
                    Text(
                        "Brak zapisanych sesji. Połącz się z ECU (lub symulatorem), " +
                            "a sesja nagra się automatycznie i będzie można ją odtworzyć.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                sessions.forEachIndexed { idx, s ->
                    if (idx > 0) HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "#${s.id} [${s.label.ifBlank { "-" }}]",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                        Text(
                            "${s.started} → ${s.ended ?: "(trwa)"}",
                            fontSize = 12.sp,
                        )
                        Text(
                            "Próbki: ${s.sampleCount} • DTC: ${s.dtcCount}" +
                                if (s.ecmId.isNotBlank()) " • ECM: ${s.ecmId}" else "",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onReplay(s.id) },
                                shape = btnShape,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    horizontal = 8.dp, vertical = 0.dp,
                                ),
                                modifier = Modifier.weight(1f),
                            ) { Text("▶ Odtwórz", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { onShareSession(s.id) },
                                shape = btnShape,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    horizontal = 8.dp, vertical = 0.dp,
                                ),
                                modifier = Modifier.weight(1f),
                            ) { Text("Udostępnij", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { onShareFullLog(s.id) },
                                shape = btnShape,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                    horizontal = 8.dp, vertical = 0.dp,
                                ),
                                modifier = Modifier.weight(1f),
                            ) { Text("Pełny log", fontSize = 12.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = btnShape) { Text("Zamknij") }
        },
    )
}
