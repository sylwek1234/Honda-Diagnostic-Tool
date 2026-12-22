package pl.hvfr.hondadtool.ui

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n

/**
 * Settings dialog for auto-saving sessions, text logs and adapter echo mode.
 * Scrollable body with landscape-compact fonts so every description fits
 * on one screen in both orientations.
 */
@Composable
fun SettingsDialog(
    saveSessions: Boolean,
    onSaveSessionsChange: (Boolean) -> Unit,
    saveLogs: Boolean,
    onSaveLogsChange: (Boolean) -> Unit,
    echoMode: Boolean,
    onEchoModeChange: (Boolean) -> Unit,
    autoconnect: Boolean,
    onAutoconnectChange: (Boolean) -> Unit,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    liveCells: Set<String>,
    onLiveCellsChange: (Set<String>) -> Unit,
    dashboardStyle: DashboardStyle,
    onDashboardStyleChange: (DashboardStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val btnShape = RoundedCornerShape(8.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Text(
                L10n.tr("Ustawienia"),
                fontSize = if (landscape) 16.sp else 20.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (landscape) 8.dp else 14.dp),
            ) {
                SettingRow(
                    label = L10n.tr("Tryb ciemny"),
                    description = L10n.tr("Ciemny motyw całej aplikacji (okna, przyciski, tła). Działa od razu i jest zapamiętywany."),
                    checked = darkTheme,
                    onChange = onDarkThemeChange,
                    landscape = landscape,
                )
                // -- dashboard layout / graphic style ------------------------------
                Text(
                    L10n.tr("Styl ekranu LIVE"),
                    fontSize = if (landscape) 14.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    L10n.tr("Wybierz układ wartości na ekranie LIVE (zapisywany). Wykres zostaje zawsze na dole."),
                    fontSize = if (landscape) 11.sp else 13.sp,
                    lineHeight = if (landscape) 14.sp else 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DashboardStyle.entries.forEach { style ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onDashboardStyleChange(style) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = style == dashboardStyle,
                            onClick = { onDashboardStyleChange(style) },
                        )
                        Column {
                            Text(
                                L10n.tr(style.label),
                                fontSize = if (landscape) 12.sp else 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                L10n.tr(style.description),
                                fontSize = if (landscape) 10.sp else 12.sp,
                                lineHeight = if (landscape) 13.sp else 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                // -- live values selection (max 8) --------------------------------
                Text(
                    L10n.tr("Wartości na żywo") + "  (${liveCells.size}/${LiveCells.MAX})",
                    fontSize = if (landscape) 14.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    L10n.tr("Wybierz, które wartości pokazywać w trybie live (maksymalnie 8). Licznik Próbki jest zawsze widoczny."),
                    fontSize = if (landscape) 11.sp else 13.sp,
                    lineHeight = if (landscape) 14.sp else 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LiveCells.ORDER.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth()) {
                        pair.forEach { key ->
                            val checked = key in liveCells
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clickable(
                                        enabled = checked || liveCells.size < LiveCells.MAX,
                                    ) { onLiveCellsChange(LiveCells.toggle(liveCells, key)) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onLiveCellsChange(LiveCells.toggle(liveCells, key)) },
                                    enabled = checked || liveCells.size < LiveCells.MAX,
                                )
                                Text(
                                    L10n.tr(LiveCells.label(key)),
                                    fontSize = if (landscape) 12.sp else 14.sp,
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Row(Modifier.weight(1f)) {}
                        }
                    }
                }
                SettingRow(
                    label = L10n.tr("Autoconnect (połączenie po podłączeniu kabla)"),
                    description = L10n.tr("Aplikacja sama łączy się z ECU po podłączeniu kabla i ponawia próbę, aż zapłon będzie włączony. Przerwa w zapłonie do 3 min nie kończy sesji; dłuższa zapisuje sesję i wznawia połączenie automatycznie."),
                    checked = autoconnect,
                    onChange = onAutoconnectChange,
                    landscape = landscape,
                )
                SettingRow(
                    label = L10n.tr("Zapisuj sesje (.hvfr)"),
                    description = L10n.tr("Automatycznie zapisuje próbki i DTC do historii z możliwością odtworzenia i udostępnienia."),
                    checked = saveSessions,
                    onChange = onSaveSessionsChange,
                    landscape = landscape,
                )
                SettingRow(
                    label = L10n.tr("Zapisuj pełny log tekstowy"),
                    description = L10n.tr("Tworzy czytelny plik .txt z każdą próbką i zdarzeniem DTC gotowy do wysłania."),
                    checked = saveLogs,
                    onChange = onSaveLogsChange,
                    landscape = landscape,
                )
                SettingRow(
                    label = L10n.tr("Echo adaptera KKL (odbicie TX)"),
                    description = L10n.tr("Domyślnie włączone (aplikacja najpierw odrzuca echo nadanej ramki, jak w kablach VAG KKL). Wyłącz, jeśli używasz adaptera z separacją linii."),
                    checked = echoMode,
                    onChange = onEchoModeChange,
                    landscape = landscape,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shape = btnShape) {
                Text(L10n.tr("Zamknij"), fontSize = if (landscape) 12.sp else 14.sp)
            }
        },
    )
}

@Composable
private fun SettingRow(
    label: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    landscape: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                label,
                fontSize = if (landscape) 13.sp else 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                description,
                fontSize = if (landscape) 11.sp else 13.sp,
                lineHeight = if (landscape) 14.sp else 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
        )
    }
}
