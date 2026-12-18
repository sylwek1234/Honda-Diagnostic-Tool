package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Settings dialog for auto-saving sessions, text logs and adapter echo mode. */
@Composable
fun SettingsDialog(
    saveSessions: Boolean,
    onSaveSessionsChange: (Boolean) -> Unit,
    saveLogs: Boolean,
    onSaveLogsChange: (Boolean) -> Unit,
    echoMode: Boolean,
    onEchoModeChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val btnShape = RoundedCornerShape(8.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ustawienia") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Zapisuj sesje (.hvfr)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Automatycznie zapisuje próbki i DTC do historii z możliwością odtworzenia i udostępnienia.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = saveSessions,
                        onCheckedChange = onSaveSessionsChange,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Zapisuj pełny log tekstowy", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Tworzy czytelny plik .txt z każdą próbką i zdarzeniem DTC gotowy do wysłania.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = saveLogs,
                        onCheckedChange = onSaveLogsChange,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Echo adaptera KKL (odbicie TX)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Domyślnie włączone (aplikacja najpierw odrzuca echo nadanej ramki, jak w kablach VAG KKL). Wyłącz, jeśli używasz adaptera z separacją linii.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = echoMode,
                        onCheckedChange = onEchoModeChange,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = btnShape) { Text("Zamknij") }
        },
    )
}
