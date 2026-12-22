package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n

/**
 * Big gauges for the Live tab (RPM red + speed blue) rendered per the
 * [DashboardStyle] selected in Settings. Shown for every non-CLASSIC style;
 * the plain value rows then skip "rpm"/"speed" to avoid duplication.
 *
 * The gauges always read the same sample the value rows do (the viewed window
 * end), so pausing/replay freezes them together with the chart.
 */

/** Shared black gauge card, matching the chart background. */
@Composable
private fun GaugeCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Color.Black, RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
    ) { content() }
}

@Composable
fun DashboardGauges(
    style: DashboardStyle,
    sample: LiveSample?,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    when (style) {
        DashboardStyle.CLASSIC -> {} // classic layout: plain value rows only
        DashboardStyle.BIG_NUMBERS -> BigNumberGauges(sample, landscape, modifier)
        DashboardStyle.BARS -> BarGauges(sample, landscape, modifier)
        DashboardStyle.ARCS -> ArcGauges(sample, landscape, modifier)
    }
}

// -- big numbers -------------------------------------------------------------

@Composable
private fun BigNumber(label: String, value: String, unit: String, color: Color,
                      big: Int, landscape: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            fontSize = if (landscape) 10.sp else 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, fontSize = if (landscape) big.sp else (big + 12).sp,
             fontWeight = FontWeight.Bold, color = color, softWrap = false)
        Text(unit, fontSize = if (landscape) 10.sp else 12.sp,
             color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BigNumberGauges(sample: LiveSample?, landscape: Boolean, modifier: Modifier) {
    GaugeCard(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            BigNumber(
                label = "RPM",
                value = sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
                unit = "obr/min",
                color = RPM_COLOR,
                big = if (landscape) 34 else 56,
                landscape = landscape,
            )
            BigNumber(
                label = L10n.tr("Prędkość"),
                value = sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                unit = "km/h",
                color = Color.White,
                big = if (landscape) 34 else 56,
                landscape = landscape,
            )
        }
    }
}

// -- horizontal bars ---------------------------------------------------------

@Composable
private fun BarGauge(label: String, value: String, fraction: Float, color: Color,
                     landscape: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            fontSize = if (landscape) 10.sp else 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(if (landscape) 44.dp else 64.dp),
            maxLines = 1,
        )
        Box(
            Modifier
                .weight(1f)
                .height(if (landscape) 12.dp else 16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF33343A)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(if (landscape) 12.dp else 16.dp)
                    .background(color),
            )
        }
        Text(
            value,
            fontSize = if (landscape) 14.sp else 18.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            softWrap = false,
        )
    }
}

@Composable
private fun BarGauges(sample: LiveSample?, landscape: Boolean, modifier: Modifier) {
    GaugeCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BarGauge(
                label = "RPM",
                value = sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
                fraction = sample?.let { GaugeMath.rpmFraction(it.rpm) } ?: 0f,
                color = RPM_COLOR,
                landscape = landscape,
            )
            BarGauge(
                label = L10n.tr("Prędkość"),
                value = sample?.let { "${GaugeMath.speedText(it.speed)} km/h" } ?: "—",
                fraction = sample?.let { GaugeMath.speedFraction(it.speed) } ?: 0f,
                color = METRIC_COLOR,
                landscape = landscape,
            )
        }
    }
}

// -- arc gauges --------------------------------------------------------------

@Composable
private fun ArcGauge(label: String, value: String, fraction: Float, color: Color,
                     sizeDp: Int, valueSp: Int) {
    val track = Color(0xFF3A3B42)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(sizeDp.dp, (sizeDp * 0.62f).dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.size(sizeDp.dp, (sizeDp * 0.62f).dp)) {
                val stroke = this.size.height * 0.16f
                val dia = this.size.height - stroke
                val topLeft = Offset((this.size.width - dia) / 2f, stroke / 2f)
                // background track: 180° top semicircle
                drawArc(
                    color = track, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = topLeft, size = androidx.compose.ui.geometry.Size(dia, dia),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                // value sweep
                drawArc(
                    color = color, startAngle = 180f, sweepAngle = 180f * fraction.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = topLeft, size = androidx.compose.ui.geometry.Size(dia, dia),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
            Text(
                value,
                fontSize = valueSp.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                softWrap = false,
            )
        }
        Text(
            label,
            fontSize = if (sizeDp <= 110) 10.sp else 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ArcGauges(sample: LiveSample?, landscape: Boolean, modifier: Modifier) {
    GaugeCard(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ArcGauge(
                label = "RPM",
                value = sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
                fraction = sample?.let { GaugeMath.rpmFraction(it.rpm) } ?: 0f,
                color = RPM_COLOR,
                sizeDp = if (landscape) 110 else 150,
                valueSp = if (landscape) 14 else 18,
            )
            ArcGauge(
                label = L10n.tr("Prędkość"),
                value = sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                fraction = sample?.let { GaugeMath.speedFraction(it.speed) } ?: 0f,
                color = METRIC_COLOR,
                sizeDp = if (landscape) 110 else 150,
                valueSp = if (landscape) 14 else 18,
            )
        }
    }
}
