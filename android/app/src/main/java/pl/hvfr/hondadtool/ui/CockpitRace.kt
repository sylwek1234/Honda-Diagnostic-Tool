package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pl.hvfr.hondadtool.L10n
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Tachometr" cockpit — motorcycle-dash style (BMW-inspired):
 *  - segmented 240° arc tachometer, 0..12 (×1000 rpm), amber fill up to the
 *    current rpm, red segments for the 10-12k redline,
 *  - thousand-scale numbers around the arc (current one highlighted),
 *  - huge speed readout in the arc centre,
 *  - bottom strip: coolant temp, AVERAGE fuel consumption of the current
 *    buffer (L/100 while moving, L/h at standstill) and the clock.
 *
 * NO gear indicator (the real gear byte is not decoded yet — deliberately
 * left out until the K-Line table research delivers it).
 */

private val RACE_AMBER = Color(0xFFFFB300)
private val RACE_RED = Color(0xFFE5322D)
private val RACE_RED_TRACK = Color(0xFF8E1F17)
private val RACE_TRACK = Color(0xFF3A3B42)
private val RACE_TICKS = 12          // 12 segments = 12 × 1000 rpm
private val RACE_SWEEP = 240f        // degrees
private val RACE_START = 150f        // degrees (Compose: 0 = east, clockwise)

@Composable
fun RaceScreen(sample: LiveSample?, samples: List<LiveSample>, landscape: Boolean,
               modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.TopCenter,
        ) {
            val d = (if (maxWidth < maxHeight * 1.25f) maxWidth else maxHeight * 1.25f)
                .coerceAtMost(420.dp)
            RaceGauge(
                rpm = sample?.rpm ?: 0,
                speedText = sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                engineOn = (sample?.rpm ?: 0) > 0,
                sizeDp = d,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        RaceBottomStrip(sample, samples, landscape)
    }
}

@Composable
private fun RaceGauge(rpm: Int, speedText: String, engineOn: Boolean,
                      sizeDp: Dp, modifier: Modifier = Modifier) {
    val stroke = sizeDp * 0.085f
    val canvasH = sizeDp * 0.78f
    val r = sizeDp / 2                       // arc radius (px-ish in dp space)
    val cy = r                               // circle centre y from box top
    val labelR = r - stroke * 2.1f
    val curThousand = (rpm / 1000).coerceIn(0, RACE_TICKS)
    val redFrom = 10                         // redline: 10-12 ×1000

    Box(modifier.size(sizeDp, canvasH)) {
        Canvas(Modifier.size(sizeDp, canvasH)) {
            val dia = 2 * r.toPx()
            val topLeft = Offset(0f, 0f)
            val arcSize = Size(dia, dia)
            val strokePx = stroke.toPx()
            val gap = 2.5f
            val seg = RACE_SWEEP / RACE_TICKS
            for (i in 0 until RACE_TICKS) {
                val segStart = RACE_START + i * seg + gap / 2
                val segSweep = seg - gap
                val isRed = i >= redFrom
                // track segment
                drawArc(
                    if (isRed) RACE_RED_TRACK else RACE_TRACK,
                    segStart, segSweep, false, topLeft, arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                )
                // amber fill up to the current rpm (bright red inside redline)
                val fillFrac = ((rpm - i * 1000f) / 1000f).coerceIn(0f, 1f)
                if (fillFrac > 0f) {
                    drawArc(
                        if (isRed) RACE_RED else RACE_AMBER,
                        segStart, segSweep * fillFrac, false, topLeft, arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                    )
                }
            }
        }
        // thousand-scale numbers around the arc (y-down trig matches Compose)
        for (i in 0..RACE_TICKS) {
            val a = Math.toRadians((RACE_START + i * RACE_SWEEP / RACE_TICKS).toDouble())
            val x = sizeDp / 2 + labelR * cos(a).toFloat()
            val y = cy + labelR * sin(a).toFloat()
            val isNow = i == curThousand && engineOn
            val isRed = i >= redFrom
            Text(
                "$i",
                fontSize = if (isNow) 15.sp else 11.sp,
                fontWeight = if (isNow) FontWeight.Bold else FontWeight.SemiBold,
                color = when {
                    isNow -> Color.White
                    isRed -> RACE_RED
                    else -> Color(0xFF9AA3AE)
                },
                modifier = Modifier
                    .offset(x = x - sizeDp * 0.05f, y = y - sizeDp * 0.035f),
            )
        }
        // small "RPM x1000" hint near the 0 tick
        Text(
            "RPM\n×1000",
            fontSize = 9.sp,
            lineHeight = 10.sp,
            color = Color(0xFF9AA3AE),
            modifier = Modifier
                .offset(x = sizeDp * 0.13f, y = canvasH - sizeDp * 0.16f),
        )
        // huge speed readout in the arc centre
        Column(
            Modifier.align(Alignment.Center).offset(y = -sizeDp * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    speedText,
                    fontSize = if (speedText.length >= 3) 64.sp else 76.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                )
                Text(
                    " km/h",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
    }
}

/** Bottom strip: ECT, average fuel consumption (L/100 or L/h) and the clock. */
@Composable
private fun RaceBottomStrip(sample: LiveSample?, samples: List<LiveSample>,
                            landscape: Boolean) {
    // average fuel over the current sample buffer (uniform-dt approximation):
    // litres ∝ Σ fuel_lh, distance ∝ Σ speed_kmh → L/100 = 100 × Σfuel / Σspeed
    val avgFuel = remember(samples) {
        if (samples.isEmpty()) "" else {
            val litres = samples.sumOf { it.fuel }
            val distance = samples.sumOf { it.speed.toDouble() }
            if (distance > 30.0) {
                "%.1f L/100".format(100 * litres / distance)
            } else {
                "%.1f L/h".format(samples.map { it.fuel }.average())
            }
        }
    }
    val clock = remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val c = java.util.Calendar.getInstance()
            clock.value = "%02d:%02d".format(
                c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE),
            )
            delay(1000)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF0B0F14))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                sample?.let { "%+.0f".format(it.ect) + " °C" } ?: "—",
                fontSize = if (landscape) 14.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                color = if ((sample?.ect ?: 0.0) >= 100.0) RACE_AMBER else Color.White,
            )
            Text("ECT", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                avgFuel.ifEmpty { "—" },
                fontSize = if (landscape) 14.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                color = RACE_AMBER,
            )
            Text(
                L10n.tr("Średnie spalanie"),
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                clock.value.ifEmpty { "--:--" },
                fontSize = if (landscape) 14.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                L10n.tr("zegar"),
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
