package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.MetricSpread
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.formatMetricValue
import pl.hvfr.hondadtool.session.formatRideDuration

/**
 * Ride summary of the CURRENT session (live, or the replayed portion during
 * replay), opened from the lines icon in the bottom-right of the "Cyfrowy"
 * dashboard. **Every parameter of the session-history summary** as a compact
 * 3-column grid of narrow tiles on one screen: per metric (speed, RPM, fuel,
 * TPS, acceleration) the average, min, Q1, median, Q3 and max — the same
 * numbers the history dialog shows in its rows and chart headers/distribution
 * lines — plus distance and ride time. Dashboard styling: dark gradient card,
 * cyan title, gray labels, light values, gear-box-like tiles.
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
            modifier = Modifier.fillMaxWidth(0.94f),
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to BG_TOP, 1f to BG_BOTTOM)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // header: title left, close button right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.tr("Podsumowanie jazdy"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = CYAN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) {
                            Text(L10n.tr("Zamknij"), color = LABEL_GRAY, fontSize = 13.sp)
                        }
                    }

                    if (s.sampleCount == 0) {
                        Text(
                            L10n.tr("Brak próbek w tej sesji."),
                            fontSize = 14.sp,
                            color = LABEL_GRAY,
                        )
                    } else {
                        val rpmUnit = L10n.tr("obr/min")
                        val fuelL100 = s.medianFuelL100 != null
                        val fuelUnit = if (fuelL100) "L/100 km" else "L/h"
                        // row 1 — speed | RPM | fuel (each: avg, min, Q1, median, Q3, max)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricTile(
                                L10n.tr("Prędkość"), "km/h", 1, s.charts.speedKmh,
                                avg = "%.1f km/h".format(s.avgSpeedKmh),
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                "RPM", rpmUnit, 0, s.charts.rpm,
                                avg = "%.0f $rpmUnit".format(s.avgRpm),
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                L10n.tr("Spalanie"), fuelUnit, 1, s.charts.fuel,
                                avg = s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                                    ?: "%.1f L/h".format(s.avgFuelLh),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        // row 2 — TPS | acceleration (right below the RPM tile) | distance
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetricTile(
                                "TPS", "%", 1, s.charts.tps,
                                avg = "%.1f %%".format(s.avgTps),
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                L10n.tr("Przyspieszenie"), "m/s²", 2, s.charts.accelMs2,
                                avg = "%.2f m/s²".format(s.charts.accelMs2.avg),
                                modifier = Modifier.weight(1f),
                            )
                            SummaryTile(
                                L10n.tr("DYSTANS"),
                                listOf(L10n.tr("RAZEM") to "%.2f km".format(s.distanceKm)),
                                Modifier.weight(1f),
                            )
                        }
                        // row 3 — ride time
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryTile(
                                L10n.tr("Czas przejazdu"),
                                listOf("" to formatRideDuration(s.durationSec)),
                                Modifier.weight(1f),
                            )
                            Spacer(Modifier.weight(2f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * One summary tile: gray label on top, then sub-label (ŚR./MIN./Q1/MED./Q3/
 * MAKS.) + light bold value per line — the gear-box look (dark fill, subtle
 * stroke). [avg] is the history-dialog row value (for speed the
 * distance-based average, for fuel the ratio-based one); the remaining
 * numbers come from [spread], exactly like the chart distribution line.
 */
@Composable
private fun MetricTile(
    label: String,
    unit: String,
    decimals: Int,
    spread: MetricSpread,
    avg: String,
    modifier: Modifier = Modifier,
) {
    SummaryTile(
        label,
        listOf(
            L10n.tr("ŚR.") to avg,
            "MIN." to formatMetricValue(spread.min, decimals, unit),
            "Q1" to formatMetricValue(spread.q1, decimals, unit),
            L10n.tr("MED.") to formatMetricValue(spread.median, decimals, unit),
            "Q3" to formatMetricValue(spread.q3, decimals, unit),
            L10n.tr("MAKS.") to formatMetricValue(spread.max, decimals, unit),
        ),
        modifier,
    )
}

/**
 * One summary tile: gray label on top, then sub-label + light bold value per
 * line — the gear-box look (dark fill, subtle stroke).
 */
@Composable
private fun SummaryTile(
    label: String,
    values: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = LABEL_GRAY,
        )
        values.forEach { (sub, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sub, fontSize = 9.sp, color = LABEL_GRAY)
                Text(
                    value,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VALUE_LIGHT,
                )
            }
        }
    }
}
