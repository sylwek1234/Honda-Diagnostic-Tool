package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.formatRideDuration

/** Data shown in [SummaryDialog]: session metadata + computed statistics. */
data class SummaryUi(val meta: SessionMeta, val summary: RideSummary)

@Composable
fun SummaryDialog(
    ui: SummaryUi,
    onDismiss: () -> Unit,
) {
    val s = ui.summary
    val m = ui.meta
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(0.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = {
            Text(
                L10n.tr("Podsumowanie sesji") + " #${m.id}",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "${m.label.ifBlank { L10n.tr("Sesja") }} · ${m.started} → ${m.ended ?: L10n.tr("w toku")}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.sampleCount == 0) {
                    Text(
                        L10n.tr("Brak próbek w tej sesji."),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    SummaryRow(L10n.tr("Prędkość średnia"), "%.1f km/h".format(s.avgSpeedKmh))
                    SummaryRow(L10n.tr("Prędkość maksymalna"), "${s.maxSpeedKmh} km/h")
                    val avgFuel = s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                        ?: "%.1f L/h".format(s.avgFuelLh)
                    val maxFuel = s.maxFuelL100?.let { "%.1f L/100 km".format(it) }
                        ?: "%.1f L/h".format(s.maxFuelLh)
                    SummaryRow(L10n.tr("Średnie spalanie"), avgFuel)
                    SummaryRow(L10n.tr("Spalanie maksymalne"), maxFuel)
                    SummaryRow(L10n.tr("TPS średnie"), "%.1f %%".format(s.avgTps))
                    SummaryRow(L10n.tr("TPS maksymalne"), "%.1f %%".format(s.maxTps))
                    SummaryRow(L10n.tr("Przejechany dystans"), "%.2f km".format(s.distanceKm))
                    SummaryRow(L10n.tr("Czas przejazdu"), formatRideDuration(s.durationSec))
                    SummaryRow(L10n.tr("Przyspieszenie maksymalne"), "%.2f m/s²".format(s.maxAccelMs2))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, shape = BUTTON_SHAPE) {
                Text(L10n.tr("Zamknij"))
            }
        },
    )
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
