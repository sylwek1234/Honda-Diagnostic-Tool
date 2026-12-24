package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.formatRideDuration

/**
 * Ride summary of the CURRENT session (live, or the replayed portion during
 * replay), opened from the list icon in the bottom-right of the "Cyfrowy"
 * dashboard. Same parameters as the session-history summary — but without
 * charts, and styled like the dashboard itself: dark gradient card, cyan
 * title, gray dashboard-style labels, light values, thin dividers.
 */
@Composable
fun RideSummaryDialog(summary: RideSummary?, onDismiss: () -> Unit) {
    if (summary == null) return
    val s = summary
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f),
            shape = RoundedCornerShape(28.dp),
            color = androidx.compose.ui.graphics.Color.Transparent,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to BG_TOP, 1f to BG_BOTTOM)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    // header: title left, close button right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.tr("Podsumowanie jazdy"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = CYAN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) {
                            Text(L10n.tr("Zamknij"), color = LABEL_GRAY, fontSize = 14.sp)
                        }
                    }
                    Spacer(Modifier.height(4.dp))

                    if (s.sampleCount == 0) {
                        Text(
                            L10n.tr("Brak próbek w tej sesji."),
                            fontSize = 14.sp,
                            color = LABEL_GRAY,
                        )
                    } else {
                        RideRow(L10n.tr("Prędkość średnia"), "%.1f km/h".format(s.avgSpeedKmh))
                        RideRow(L10n.tr("Prędkość maksymalna"), "${s.maxSpeedKmh} km/h")
                        RideRow(
                            L10n.tr("RPM średnie"),
                            "%.0f %s".format(s.avgRpm, L10n.tr("obr/min")),
                        )
                        RideRow(
                            L10n.tr("RPM maksymalne"),
                            "${s.maxRpm} ${L10n.tr("obr/min")}",
                        )
                        RideRow(
                            L10n.tr("Średnie spalanie"),
                            s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                                ?: "%.1f L/h".format(s.avgFuelLh),
                        )
                        RideRow(
                            L10n.tr("Spalanie maksymalne"),
                            s.maxFuelL100?.let { "%.1f L/100 km".format(it) }
                                ?: "%.1f L/h".format(s.maxFuelLh),
                        )
                        RideRow(L10n.tr("TPS średnie"), "%.1f %%".format(s.avgTps))
                        RideRow(L10n.tr("TPS maksymalne"), "%.1f %%".format(s.maxTps))
                        RideRow(L10n.tr("Przejechany dystans"), "%.2f km".format(s.distanceKm))
                        RideRow(L10n.tr("Czas przejazdu"), formatRideDuration(s.durationSec))
                        RideRow(
                            L10n.tr("Przyspieszenie maksymalne"),
                            "%.2f m/s²".format(s.maxAccelMs2),
                        )
                    }
                }
            }
        }
    }
}

/** One parameter row: gray dashboard-style label left, light bold value right. */
@Composable
private fun RideRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = LABEL_GRAY,
        )
        Text(
            value,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            color = VALUE_LIGHT,
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(DIVIDER),
    )
}
