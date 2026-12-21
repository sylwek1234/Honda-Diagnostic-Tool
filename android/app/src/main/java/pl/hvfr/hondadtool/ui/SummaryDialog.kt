package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.ChartAxis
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
    // one expanded distribution chart at a time; clicking a value name toggles it
    var openChart by remember { mutableStateOf<String?>(null) }
    fun toggle(key: String) {
        openChart = if (openChart == key) null else key
    }
    val speedColor = Color(0xFF0A84FF)
    val rpmColor = Color(0xFFFF453A)
    val fuelColor = Color(0xFF30D158)
    val tpsColor = Color(0xFFFF9F0A)
    val accelColor = Color(0xFFBF5AF2)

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
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                    Text(
                        L10n.tr("Kliknij nazwę wartości, aby zobaczyć wykres rozkładu."),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))

                    SummaryRow(
                        L10n.tr("Prędkość średnia"),
                        "%.1f km/h".format(s.avgSpeedKmh),
                        onClick = { toggle("speed") },
                        expanded = openChart == "speed",
                    )
                    SummaryRow(
                        L10n.tr("Prędkość maksymalna"),
                        "${s.maxSpeedKmh} km/h",
                        onClick = { toggle("speed") },
                        expanded = openChart == "speed",
                    )
                    if (openChart == "speed") {
                        MetricChart(L10n.tr("Prędkość"), s.charts.speedKmh, "km/h", 1, speedColor)
                    }

                    SummaryRow(
                        L10n.tr("RPM średnie"),
                        "%.0f %s".format(s.avgRpm, rpmUnit),
                        onClick = { toggle("rpm") },
                        expanded = openChart == "rpm",
                    )
                    SummaryRow(
                        L10n.tr("RPM maksymalne"),
                        "${s.maxRpm} $rpmUnit",
                        onClick = { toggle("rpm") },
                        expanded = openChart == "rpm",
                    )
                    if (openChart == "rpm") {
                        MetricChart("RPM", s.charts.rpm, rpmUnit, 0, rpmColor)
                    }

                    val avgFuel = s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                        ?: "%.1f L/h".format(s.avgFuelLh)
                    val maxFuel = s.maxFuelL100?.let { "%.1f L/100 km".format(it) }
                        ?: "%.1f L/h".format(s.maxFuelLh)
                    SummaryRow(
                        L10n.tr("Średnie spalanie"),
                        avgFuel,
                        onClick = { toggle("fuel") },
                        expanded = openChart == "fuel",
                    )
                    SummaryRow(
                        L10n.tr("Spalanie maksymalne"),
                        maxFuel,
                        onClick = { toggle("fuel") },
                        expanded = openChart == "fuel",
                    )
                    if (openChart == "fuel") {
                        MetricChart(L10n.tr("Spalanie"), s.charts.fuel, fuelUnit, 1, fuelColor)
                    }

                    SummaryRow(
                        L10n.tr("TPS średnie"),
                        "%.1f %%".format(s.avgTps),
                        onClick = { toggle("tps") },
                        expanded = openChart == "tps",
                    )
                    SummaryRow(
                        L10n.tr("TPS maksymalne"),
                        "%.1f %%".format(s.maxTps),
                        onClick = { toggle("tps") },
                        expanded = openChart == "tps",
                    )
                    if (openChart == "tps") {
                        MetricChart("TPS", s.charts.tps, "%", 1, tpsColor)
                    }

                    SummaryRow(L10n.tr("Przejechany dystans"), "%.2f km".format(s.distanceKm))
                    SummaryRow(L10n.tr("Czas przejazdu"), formatRideDuration(s.durationSec))

                    SummaryRow(
                        L10n.tr("Przyspieszenie maksymalne"),
                        "%.2f m/s²".format(s.maxAccelMs2),
                        onClick = { toggle("accel") },
                        expanded = openChart == "accel",
                    )
                    if (openChart == "accel") {
                        MetricChart(L10n.tr("Przyspieszenie"), s.charts.accelMs2, "m/s²", 2, accelColor)
                    }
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
private fun SummaryRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
    expanded: Boolean = false,
) {
    val base = Modifier.fillMaxWidth()
    val rowModifier = if (onClick != null) {
        base
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp)
    } else {
        base.padding(vertical = 3.dp)
    }
    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (if (onClick != null) (if (expanded) "▾ " else "▸ ") else "") + label,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            fontSize = 13.sp,
            fontWeight = if (onClick != null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (onClick != null) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Expanded distribution chart with a value axis: grid + tick labels (nice
 * rounded steps), min..max whisker with caps, Q1..Q3 box, median line, mean dot.
 * The right side of the header shows the median with its unit.
 */
@Composable
private fun MetricChart(
    label: String,
    spread: MetricSpread,
    unit: String,
    decimals: Int,
    color: Color,
) {
    val axis = remember(spread) { ChartAxis.nice(spread.min, spread.max) }
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val meanRing = MaterialTheme.colorScheme.onSurface
    val panel = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(panel)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$label ($unit)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                formatMetricValue(spread.median, decimals, unit),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(116.dp)) {
            val padH = 20.dp.toPx()
            val left = padH
            val right = size.width - padH
            val top = 10.dp.toPx()
            val axisY = size.height - 22.dp.toPx()
            val plotW = (right - left).coerceAtLeast(1f)
            val plotH = (axisY - top).coerceAtLeast(1f)
            val span = axis.max - axis.min
            fun x(v: Double): Float =
                if (span <= 0.0) left + plotW / 2f
                else left + plotW * (((v - axis.min) / span).coerceIn(0.0, 1.0)).toFloat()

            val tickPaint = android.graphics.Paint().apply {
                this.color = labelColor.toArgb()
                textSize = 10.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            for (t in axis.ticks) {
                val tx = x(t)
                drawLine(grid, Offset(tx, top), Offset(tx, axisY), strokeWidth = 1f)
                drawLine(axisColor, Offset(tx, axisY), Offset(tx, axisY + 4.dp.toPx()), strokeWidth = 1.5f)
                drawContext.canvas.nativeCanvas.drawText(
                    ChartAxis.formatTick(t, axis.decimals),
                    tx,
                    axisY + 16.dp.toPx(),
                    tickPaint,
                )
            }
            // value axis
            drawLine(axisColor, Offset(left, axisY), Offset(right, axisY), strokeWidth = 1.5f)

            val cy = top + plotH * 0.48f
            val cap = 8.dp.toPx()
            val boxHalf = 17.dp.toPx()

            // min..max whisker with end caps
            drawLine(axisColor, Offset(x(spread.min), cy), Offset(x(spread.max), cy), strokeWidth = 2.dp.toPx())
            drawLine(axisColor, Offset(x(spread.min), cy - cap), Offset(x(spread.min), cy + cap), strokeWidth = 2.dp.toPx())
            drawLine(axisColor, Offset(x(spread.max), cy - cap), Offset(x(spread.max), cy + cap), strokeWidth = 2.dp.toPx())

            // Q1..Q3 box
            val x1 = x(spread.q1)
            val x3 = x(spread.q3)
            val boxW = (x3 - x1).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color = color.copy(alpha = 0.28f),
                topLeft = Offset(x1, cy - boxHalf),
                size = Size(boxW, boxHalf * 2f),
                cornerRadius = CornerRadius(5.dp.toPx()),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(x1, cy - boxHalf),
                size = Size(boxW, boxHalf * 2f),
                cornerRadius = CornerRadius(5.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx()),
            )

            // median line
            val mx = x(spread.median)
            drawLine(
                color = color,
                start = Offset(mx, cy - boxHalf),
                end = Offset(mx, cy + boxHalf),
                strokeWidth = 3.dp.toPx(),
            )

            // mean dot
            val ax = x(spread.avg)
            drawCircle(meanRing, radius = 4.5.dp.toPx(), center = Offset(ax, cy))
            drawCircle(color, radius = 4.5.dp.toPx(), center = Offset(ax, cy), style = Stroke(width = 1.5.dp.toPx()))
        }
        Text(
            "min ${formatMetricValue(spread.min, decimals)} · Q1 ${formatMetricValue(spread.q1, decimals)} · " +
                "${L10n.tr("mediana")} ${formatMetricValue(spread.median, decimals)} · " +
                "Q3 ${formatMetricValue(spread.q3, decimals)} · max ${formatMetricValue(spread.max, decimals)} · " +
                "${L10n.tr("średnia")} ${formatMetricValue(spread.avg, decimals)}",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
