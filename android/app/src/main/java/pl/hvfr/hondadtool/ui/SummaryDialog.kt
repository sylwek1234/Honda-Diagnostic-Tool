package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.MetricSpread
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.formatMetricValue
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
    val rpmUnit = L10n.tr("obr/min")
    val fuelUnit = if (s.medianFuelL100 != null) "L/100 km" else "L/h"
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
                    SummaryRow(L10n.tr("RPM średnie"), "%.0f %s".format(s.avgRpm, rpmUnit))
                    SummaryRow(L10n.tr("RPM maksymalne"), "${s.maxRpm} $rpmUnit")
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

                    HorizontalDivider(
                        modifier = Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                    Text(
                        L10n.tr("Wykresy mediany (rozkład próbek):"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        L10n.tr("Min–max · Q1–Q3 · mediana (linia) · średnia (kropka)"),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MedianChartRow(
                        label = L10n.tr("Prędkość"),
                        spread = s.charts.speedKmh,
                        unit = "km/h",
                        decimals = 1,
                        color = Color(0xFF0A84FF),
                    )
                    MedianChartRow(
                        label = "RPM",
                        spread = s.charts.rpm,
                        unit = rpmUnit,
                        decimals = 0,
                        color = Color(0xFFFF453A),
                    )
                    MedianChartRow(
                        label = L10n.tr("Spalanie"),
                        spread = s.charts.fuel,
                        unit = fuelUnit,
                        decimals = 1,
                        color = Color(0xFF30D158),
                    )
                    MedianChartRow(
                        label = "TPS",
                        spread = s.charts.tps,
                        unit = "%",
                        decimals = 1,
                        color = Color(0xFFFF9F0A),
                    )
                    MedianChartRow(
                        label = L10n.tr("Przyspieszenie"),
                        spread = s.charts.accelMs2,
                        unit = "m/s²",
                        decimals = 2,
                        color = Color(0xFFBF5AF2),
                    )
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

/**
 * Horizontal box-style median chart: the track spans min..max, the shaded box
 * is Q1..Q3, the thick line marks the median and the dot marks the sample mean.
 * The median value is printed at the right.
 */
@Composable
private fun MedianChartRow(
    label: String,
    spread: MetricSpread,
    unit: String,
    decimals: Int,
    color: Color,
) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val whisker = MaterialTheme.colorScheme.onSurfaceVariant
    val meanDot = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                formatMetricValue(spread.median, decimals, unit),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val span = spread.max - spread.min
            val flat = !span.isFinite() || span <= 1e-9
            fun x(v: Double): Float =
                if (flat) 0.5f * size.width
                else (((v - spread.min) / span).coerceIn(0.0, 1.0)).toFloat() * size.width
            val cy = size.height / 2f
            drawRoundRect(
                color = track,
                topLeft = Offset(0f, cy - 3f),
                size = Size(size.width, 6f),
                cornerRadius = CornerRadius(3f),
            )
            // min..max whisker
            drawLine(
                color = whisker,
                start = Offset(x(spread.min), cy),
                end = Offset(x(spread.max), cy),
                strokeWidth = 2f,
            )
            // Q1..Q3 box
            val x1 = x(spread.q1)
            val x3 = x(spread.q3)
            drawRoundRect(
                color = color.copy(alpha = 0.35f),
                topLeft = Offset(x1, cy - 6f),
                size = Size((x3 - x1).coerceAtLeast(2f), 12f),
                cornerRadius = CornerRadius(3f),
            )
            // median line
            val mx = x(spread.median)
            drawLine(
                color = color,
                start = Offset(mx, 0f),
                end = Offset(mx, size.height),
                strokeWidth = 3f,
            )
            // mean dot
            drawCircle(color = meanDot, radius = 3f, center = Offset(x(spread.avg), cy))
        }
    }
}
