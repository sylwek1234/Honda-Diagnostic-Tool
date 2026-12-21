package pl.hvfr.hondadtool.ui

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.ChartAxis
import pl.hvfr.hondadtool.session.ChartCurve
import pl.hvfr.hondadtool.session.MetricSpread
import pl.hvfr.hondadtool.session.RideCurves
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SessionMeta
import pl.hvfr.hondadtool.session.formatMetricValue
import pl.hvfr.hondadtool.session.formatRideDuration

/** Data shown in [SummaryDialog]: session metadata, computed statistics and raw samples for curves. */
data class SummaryUi(
    val meta: SessionMeta,
    val summary: RideSummary,
    val samples: List<SampleRecord> = emptyList(),
)

/**
 * Session summary in a custom full-height-capable dialog: the close button sits
 * top-right in the header, so the whole bottom area belongs to the content.
 * The window uses up to ~94% of screen height in landscape (90% in portrait)
 * and shrinks to fit when the content is short.
 */
@Composable
fun SummaryDialog(
    ui: SummaryUi,
    onDismiss: () -> Unit,
) {
    val s = ui.summary
    val m = ui.meta
    val samples = ui.samples
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val rpmUnit = L10n.tr("obr/min")
    val fuelUnit = if (s.medianFuelL100 != null) "L/100 km" else "L/h"
    // one expanded curve chart at a time; clicking a value name toggles it
    var openChart by remember { mutableStateOf<String?>(null) }
    fun toggle(key: String) {
        openChart = if (openChart == key) null else key
    }
    val durationSec = remember(samples, s.durationSec) {
        val first = samples.firstOrNull()?.ts
        val last = samples.lastOrNull()?.ts
        if (samples.size >= 2 && first != null && last != null && last > first) last - first
        else s.durationSec
    }
    val speedColor = Color(0xFF0A84FF)
    val rpmColor = Color(0xFFFF453A)
    val fuelColor = Color(0xFF30D158)
    val tpsColor = Color(0xFFFF9F0A)
    val accelColor = Color(0xFFBF5AF2)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val maxH = (LocalConfiguration.current.screenHeightDp * if (landscape) 0.94f else 0.90f).dp
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = maxH),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                // header: title left, close button top-right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 14.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        L10n.tr("Podsumowanie sesji") + " #${m.id}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                    )
                    Button(onClick = onDismiss, shape = BUTTON_SHAPE) {
                        Text(L10n.tr("Zamknij"))
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 14.dp),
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
                            L10n.tr("Kliknij nazwę wartości, aby zobaczyć wykres (krzywa w czasie i rozkład)."),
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
                            val values = remember(samples) { RideCurves.speed(samples) }
                            MetricChart(
                                label = L10n.tr("Prędkość"),
                                spread = s.charts.speedKmh,
                                unit = "km/h",
                                decimals = 1,
                                color = speedColor,
                                values = values,
                                durationSec = durationSec,
                            )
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
                            val values = remember(samples) { RideCurves.rpm(samples) }
                            MetricChart("RPM", s.charts.rpm, rpmUnit, 0, rpmColor, values, durationSec)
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
                            val useL100 = s.medianFuelL100 != null
                            val values = remember(samples, useL100) { RideCurves.fuel(samples, useL100) }
                            MetricChart(L10n.tr("Spalanie"), s.charts.fuel, fuelUnit, 1, fuelColor, values, durationSec)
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
                            val values = remember(samples) { RideCurves.tps(samples) }
                            MetricChart("TPS", s.charts.tps, "%", 1, tpsColor, values, durationSec)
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
                            val values = remember(samples) { RideCurves.accel(samples) }
                            MetricChart(L10n.tr("Przyspieszenie"), s.charts.accelMs2, "m/s²", 2, accelColor, values, durationSec)
                        }
                    }
                }
            }
        }
    }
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
 * Expanded time-curve chart with value and time axes:
 * - vertical value axis on the left (horizontal grid + rounded tick labels),
 * - before/after time labels on the bottom time axis (m:ss ticks),
 * - the metric samples drawn as a coloured curve with a subtle area fill,
 *   gaps (null samples, e.g. fuel while stopped) break the curve,
 * - median with unit in the header, distribution numbers under the chart.
 */
@Composable
private fun MetricChart(
    label: String,
    spread: MetricSpread,
    unit: String,
    decimals: Int,
    color: Color,
    values: List<Double?>,
    durationSec: Double,
) {
    val axis = remember(spread) { ChartAxis.nice(spread.min, spread.max) }
    val curve = remember(values) { ChartCurve.decimate(values) }
    val timeTicks = remember(durationSec) { ChartAxis.timeTicks(durationSec) }
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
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
        Canvas(Modifier.fillMaxWidth().height(136.dp)) {
            val left = 36.dp.toPx()
            val right = size.width - 10.dp.toPx()
            val top = 8.dp.toPx()
            val axisY = size.height - 20.dp.toPx()
            val plotW = (right - left).coerceAtLeast(1f)
            val plotH = (axisY - top).coerceAtLeast(1f)
            val span = axis.max - axis.min
            fun yOf(v: Double): Float =
                if (span <= 0.0) top + plotH / 2f
                else axisY - plotH * (((v - axis.min) / span).coerceIn(0.0, 1.0)).toFloat()
            fun xOfIndex(idx: Int): Float {
                val n = values.size
                return if (n <= 1) left else left + plotW * (idx.toFloat() / (n - 1).toFloat())
            }

            val yPaint = android.graphics.Paint().apply {
                this.color = labelColor.toArgb()
                textSize = 9.sp.toPx()
                textAlign = android.graphics.Paint.Align.RIGHT
                isAntiAlias = true
            }
            val xPaint = android.graphics.Paint().apply {
                this.color = labelColor.toArgb()
                textSize = 9.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }

            // horizontal value grid + tick labels on the left
            val fm = yPaint.fontMetrics
            for (t in axis.ticks) {
                val ty = yOf(t)
                drawLine(grid, Offset(left, ty), Offset(right, ty), strokeWidth = 1f)
                drawLine(axisColor, Offset(left - 3.dp.toPx(), ty), Offset(left, ty), strokeWidth = 1.5f)
                val baseline = ty - (fm.ascent + fm.descent) / 2f
                drawContext.canvas.nativeCanvas.drawText(
                    ChartAxis.formatTick(t, axis.decimals),
                    left - 5.dp.toPx(),
                    baseline,
                    yPaint,
                )
            }
            // time grid + labels on the bottom axis
            val dur = if (durationSec.isFinite() && durationSec > 0.0) durationSec else 0.0
            if (dur > 0.0) {
                for (t in timeTicks) {
                    val tx = left + plotW * (t / dur).coerceIn(0.0, 1.0).toFloat()
                    if (t > 0.0) drawLine(grid, Offset(tx, top), Offset(tx, axisY), strokeWidth = 1f)
                    drawLine(axisColor, Offset(tx, axisY), Offset(tx, axisY + 3.dp.toPx()), strokeWidth = 1.5f)
                    val lx = tx.coerceIn(16.dp.toPx(), size.width - 16.dp.toPx())
                    drawContext.canvas.nativeCanvas.drawText(
                        formatRideDuration(t),
                        lx,
                        axisY + 15.dp.toPx(),
                        xPaint,
                    )
                }
            }

            // axes
            drawLine(axisColor, Offset(left, top), Offset(left, axisY), strokeWidth = 1.5f)
            drawLine(axisColor, Offset(left, axisY), Offset(right, axisY), strokeWidth = 1.5f)

            // curve segments (gaps from null samples start a new segment)
            val segments = ArrayList<MutableList<Offset>>()
            var cur = ArrayList<Offset>()
            for (p in curve) {
                if (p.breakBefore && cur.isNotEmpty()) {
                    segments.add(cur)
                    cur = ArrayList()
                }
                cur.add(Offset(xOfIndex(p.index), yOf(p.value)))
            }
            if (cur.isNotEmpty()) segments.add(cur)

            val strokeW = 2.dp.toPx()
            for (seg in segments) {
                if (seg.size == 1) {
                    drawCircle(color, radius = 2.dp.toPx(), center = seg[0])
                    continue
                }
                val line = Path().apply {
                    moveTo(seg[0].x, seg[0].y)
                    for (i in 1 until seg.size) lineTo(seg[i].x, seg[i].y)
                }
                val area = Path().apply {
                    moveTo(seg[0].x, axisY)
                    for (pt in seg) lineTo(pt.x, pt.y)
                    lineTo(seg.last().x, axisY)
                    close()
                }
                drawPath(area, color.copy(alpha = 0.14f))
                drawPath(
                    line,
                    color,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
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
