package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import pl.hvfr.hondadtool.core.GearPos
import pl.hvfr.hondadtool.session.SampleRecord
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Tachometr" cockpit — a faithful recreation of the user's reference image
 * (BMW-style motorcycle dash):
 *  - wide shallow segmented arc (195°..360°), 12 thick segments = 12 ×1000 rpm,
 *  - amber fill up to the current thousand, the CURRENT segment is WHITE,
 *    the 10-12k redline segments are always red,
 *  - big scale numbers OUTSIDE the arc (current one white, redline red),
 *  - thin white outline around the whole arc,
 *  - huge speed number + km/h in the opening, average-fuel box on the right
 *    (where the reference has its gear box — gear deliberately omitted until
 *    the real ECU byte is decoded),
 *  - bottom strip: ECT (left), amber chevron (centre), clock (right).
 */

private val AMBER = Color(0xFFFFB300)
private val AMBER_HI = Color(0xFFFFD54F)
private val RED = Color(0xFFE5322D)
private val GRAY_TRACK = Color(0xFF3F4248)
private val WHITE_SEG = Color(0xFFF2F2F2)
private val NUM_GRAY = Color(0xFF8A919C)
private const val START = 195f          // degrees (0 = east, clockwise, y-down)
private const val SWEEP = 165f         // 12 segments × 13.75°
private const val TICKS = 12
private const val RED_FROM = 10        // redline: 10-12 ×1000

@Composable
fun RaceScreen(sample: LiveSample?, sessionSamples: List<SampleRecord>,
               landscape: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(Color.Black),
           verticalArrangement = Arrangement.SpaceBetween) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.TopCenter,
        ) {
            // wide-shallow gauge: cap by height so it always fits
            val d = (maxWidth - 8.dp).coerceAtMost((maxHeight - 40.dp) / 0.56f)
            RaceGauge(
                rpm = sample?.rpm ?: 0,
                speedText = sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                engineOn = (sample?.rpm ?: 0) > 0,
                avgFuel = avgFuelText(sessionSamples),
                gearLabel = GearPos.label(sample?.gear),
                sizeDp = d,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        BottomStrip(sample, landscape)
    }
}

/** Average fuel over the recorded samples: L/100 while moving (Σfuel/Σdist), L/h at standstill. */
private fun avgFuelText(sessionSamples: List<SampleRecord>): String {
    if (sessionSamples.isEmpty()) return ""
    val litres = sessionSamples.sumOf { it.fuel }
    val distance = sessionSamples.sumOf { it.speed.toDouble() }
    return if (distance > 30.0) "%.1f L/100".format(100 * litres / distance)
    else "%.1f L/h".format(sessionSamples.map { it.fuel }.average())
}

@Composable
private fun RaceGauge(rpm: Int, speedText: String, engineOn: Boolean,
                      avgFuel: String, gearLabel: String?,
                      sizeDp: Dp, modifier: Modifier = Modifier) {
    val stroke = sizeDp * 0.085f
    val r = sizeDp / 2 - stroke / 2 - sizeDp * 0.045f   // side room for outside numbers
    val cx = sizeDp / 2
    val cy = r + stroke / 2 + sizeDp * 0.075f           // top room for outside numbers
    val boxH = cy - r * 0.259f + stroke / 2 + sizeDp * 0.115f
    val numR = r + stroke / 2 + sizeDp * 0.028f
    val numFont = (sizeDp.value * 0.052f).coerceIn(13f, 26f)
    val curThousand = if (engineOn) (rpm / 1000).coerceIn(0, TICKS) else -1
    val speedCenterY = cy - r * 0.42f

    Box(modifier.size(sizeDp, boxH)) {
        Canvas(Modifier.size(sizeDp, boxH)) {
            val dia = 2 * r.toPx()
            val topLeft = Offset(cx.toPx() - r.toPx(), cy.toPx() - r.toPx())
            val arcSize = Size(dia, dia)
            val strokePx = stroke.toPx()
            val gap = 2.2f
            val seg = SWEEP / TICKS
            // thin white outline around the whole arc (outer edge)
            drawArc(
                Color(0x8CF2F2F2), START, SWEEP, false,
                Offset(topLeft.x - 2.dp.toPx(), topLeft.y - 2.dp.toPx()),
                Size(dia + 4.dp.toPx(), dia + 4.dp.toPx()),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Butt),
            )
            for (i in 0 until TICKS) {
                val segStart = START + i * seg + gap / 2
                val segSweep = seg - gap
                val isRed = i >= RED_FROM
                val isCur = i == curThousand
                val track = when {
                    isRed -> RED
                    isCur -> WHITE_SEG
                    else -> GRAY_TRACK
                }
                drawArc(track, segStart, segSweep, false, topLeft, arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt))
                // amber fill for fully-covered segments + gloss highlight
                if (i < curThousand && !isRed) {
                    drawArc(AMBER, segStart, segSweep, false, topLeft, arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Butt))
                    drawArc(
                        AMBER_HI, segStart, segSweep, false,
                        Offset(topLeft.x, topLeft.y - strokePx * 0.28f),
                        Size(dia, dia),
                        style = Stroke(width = strokePx * 0.34f, cap = StrokeCap.Butt),
                    )
                }
            }
        }
        // scale numbers outside the arc
        for (i in 0..TICKS) {
            val a = Math.toRadians((START + i * SWEEP / TICKS).toDouble())
            val x = cx + numR * cos(a).toFloat()
            val y = cy + numR * sin(a).toFloat()
            val isCur = i == curThousand
            val isRed = i >= RED_FROM
            val box = sizeDp * 0.085f
            Text(
                "$i",
                fontSize = (if (isCur) numFont * 1.25f else numFont).sp,
                fontWeight = if (isCur) FontWeight.Black else FontWeight.Bold,
                color = when {
                    isCur -> Color.White
                    isRed -> RED
                    else -> NUM_GRAY
                },
                modifier = Modifier.offset(x = x - box / 2, y = y - box / 2.4f),
            )
        }
        // "RPM x1000" hint under the 0 tick
        val a0 = Math.toRadians(START.toDouble())
        Text(
            "RPM\n×1000",
            fontSize = 9.sp,
            lineHeight = 10.sp,
            color = NUM_GRAY,
            modifier = Modifier.offset(
                x = cx + numR * cos(a0).toFloat() - sizeDp * 0.03f,
                y = cy + numR * sin(a0).toFloat() + sizeDp * 0.02f,
            ),
        )
        // huge speed + km/h, high in the opening
        Row(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = cx - sizeDp * 0.30f, y = speedCenterY - sizeDp * 0.115f),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                speedText,
                fontSize = (sizeDp.value * 0.27f).coerceAtMost(120f).sp,
                fontWeight = FontWeight.Black,
                color = Color.White,
            )
            Text(
                " km/h",
                fontSize = (sizeDp.value * 0.055f).coerceIn(14f, 24f).sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFC9CFD6),
                modifier = Modifier.padding(bottom = sizeDp * 0.045f),
            )
        }
        // average fuel box on the right (the reference has its gear box here)
        Column(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = cx + r * 0.52f, y = speedCenterY - sizeDp * 0.05f)
                .background(Color(0xFF16181D), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF3A3F47), RoundedCornerShape(10.dp))
                .padding(horizontal = sizeDp * 0.025f, vertical = sizeDp * 0.018f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                avgFuel.ifEmpty { "—" },
                fontSize = (sizeDp.value * 0.075f).coerceIn(16f, 34f).sp,
                fontWeight = FontWeight.Black,
                color = AMBER,
            )
            Text(
                L10n.tr("Średnie spalanie"),
                fontSize = 8.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // real gear position (0xD1) on the left — mirror of the fuel box
        Column(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = cx - r * 0.52f - sizeDp * 0.185f, y = speedCenterY - sizeDp * 0.05f)
                .background(Color(0xFF16181D), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF3A3F47), RoundedCornerShape(10.dp))
                .padding(horizontal = sizeDp * 0.035f, vertical = sizeDp * 0.018f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                gearLabel ?: "—",
                fontSize = (sizeDp.value * 0.075f).coerceIn(16f, 34f).sp,
                fontWeight = FontWeight.Black,
                color = if (gearLabel == "N") Color.White else AMBER,
            )
            Text(
                L10n.tr("Bieg"),
                fontSize = 8.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Bottom strip: ECT (left), amber chevron (centre), clock (right). */
@Composable
private fun BottomStrip(sample: LiveSample?, landscape: Boolean) {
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
            .background(Color(0xFF050505))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            sample?.let { "%+.0f".format(it.ect) + "°C" } ?: "—",
            fontSize = if (landscape) 13.sp else 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Canvas(Modifier.size(40.dp, 14.dp)) {
            val w = this.size.width
            val h = this.size.height
            drawLine(AMBER, Offset(0f, 2.dp.toPx()), Offset(w / 2, h - 2.dp.toPx()),
                     strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(AMBER, Offset(w / 2, h - 2.dp.toPx()), Offset(w, 2.dp.toPx()),
                     strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
        Text(
            clock.value.ifEmpty { "--:--" },
            fontSize = if (landscape) 13.sp else 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}
