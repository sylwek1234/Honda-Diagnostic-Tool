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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.core.GearPos
import pl.hvfr.hondadtool.session.SampleRecord
import kotlin.math.min

/**
 * "Cyfrowy" cockpit — faithful recreation of the user's Gemini SVG reference
 * (960×440 design space, every element scales with the width):
 *  - top: segmented RPM bar, gradient fill (cyan→yellow→red) up to the
 *    current rpm + glow, scale numbers 0/2/4/6/8/10(yellow)/12(red),
 *  - left: digital RPM readout (monospace, cyan, glow),
 *  - centre: huge speed number + KM/H,
 *  - right: GEAR box — the REAL gear position from table 0xD1,
 *  - bottom row: DISTANCE | average speed | ECT temperature
 *    (the reference has TRYB there — the app has no riding modes).
 *
 * Distance / avg speed come from the recorded session samples (replayed
 * portion during replay).
 */

private val CYAN = Color(0xFF00E5FF)
private val YELLOW = Color(0xFFFFD600)
private val ORANGE_RED = Color(0xFFFF3D00)
private val DARK_RED = Color(0xFFD50000)
private val BAR_TRACK = Color(0xFF1B1F27)
private val DIVIDER = Color(0xFF1E222B)
private val LABEL_GRAY = Color(0xFF5E6778)
private val LABEL_GRAY2 = Color(0xFF6B7280)
private val VALUE_GRAY = Color(0xFF8B95A5)
private val VALUE_LIGHT = Color(0xFFE2E8F0)
private val GBOX_BG = Color(0xFF14171D)
private val GBOX_STROKE = Color(0xFF2C3340)

@Composable
fun DigitalScreen(sample: LiveSample?, sessionSamples: List<SampleRecord>,
                  landscape: Boolean, modifier: Modifier = Modifier) {
    // trip stats from the recorded samples (replayed portion during replay):
    // litres ∝ Σ fuel_lh·dt, distance ∝ Σ speed·dt → L/100 = 100·litres/dist
    val stats = remember(sessionSamples) {
        if (sessionSamples.size < 2) null else {
            var dist = 0.0
            var litres = 0.0
            for (i in 1 until sessionSamples.size) {
                val dt = ((sessionSamples[i].ts - sessionSamples[i - 1].ts).coerceIn(0.0, 10.0)) / 3600.0
                dist += sessionSamples[i].speed * dt
                litres += sessionSamples[i].fuel * dt
            }
            val durH = ((sessionSamples.last().ts - sessionSamples.first().ts) / 3600.0)
                .coerceAtLeast(1e-9)
            Triple(dist, dist / durH, if (dist > 1.0) 100.0 * litres / dist else Double.NaN)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // design space 960×440 — scale to width, capped by height (landscape)
        val w = maxWidth.coerceAtMost(maxHeight / (440f / 960f))
        val h = w * 440f / 960f
        val f = w.value / 960f                 // design-px -> dp/sp factor
        fun x(frac: Float) = w * frac
        fun y(frac: Float) = h * frac
        fun sp(frac: Float, min: Float = 8f) = (frac * f).coerceAtLeast(min).sp

        Box(
            Modifier
                .width(w)
                .height(h)
                .background(Brush.verticalGradient(0f to Color(0xFF111317), 1f to Color(0xFF050608)))
                .clip(RoundedCornerShape(28.dp * f))
        ) {
            // -- top: segmented RPM bar with gradient fill --------------------
            val barY = y(68f / 440f)
            val barX0 = x(60f / 960f)
            val barX1 = x(900f / 960f)
            val barW = barX1 - barX0
            val thickness = 34.dp * f * 1.2f
            val rpm = sample?.rpm ?: 0
            val frac = (rpm / 12000f).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(h)) {
                val yPx = barY.toPx()
                val x0 = barX0.toPx()
                val x1 = barX1.toPx()
                val wPx = x1 - x0
                val strokePx = thickness.toPx()
                // segmented track (16 px dash / 6 px gap in design space)
                val dash = 16f * f
                val gapPx = 6f * f
                var cx = x0
                while (cx < x1) {
                    val end = minOf(cx + dash, x1)
                    drawLine(BAR_TRACK, Offset(cx, yPx), Offset(end, yPx),
                             strokeWidth = strokePx, cap = StrokeCap.Butt)
                    cx += dash + gapPx
                }
                // gradient fill up to the current rpm (soft glow + crisp line)
                val fillEnd = x0 + wPx * frac
                if (fillEnd > x0) {
                    val stops = listOf(
                        0f to CYAN, 0.6f to CYAN, 0.78f to YELLOW,
                        0.92f to ORANGE_RED, 1f to DARK_RED,
                    )
                    val crisp = Brush.horizontalGradient(
                        *stops.toTypedArray(), startX = x0, endX = x1,
                    )
                    val glow = Brush.horizontalGradient(
                        *stops.map { it.first to it.second.copy(alpha = 0.30f) }.toTypedArray(),
                        startX = x0, endX = x1,
                    )
                    drawLine(glow, Offset(x0, yPx), Offset(fillEnd, yPx),
                             strokeWidth = strokePx * 1.6f, cap = StrokeCap.Butt)
                    drawLine(crisp, Offset(x0, yPx), Offset(fillEnd, yPx),
                             strokeWidth = strokePx, cap = StrokeCap.Butt)
                }
            }
            // scale numbers 0..12 (every 2000 rpm)
            for (i in 0..6) {
                val v = i * 2
                val color = when (v) {
                    12 -> ORANGE_RED
                    10 -> YELLOW
                    else -> LABEL_GRAY
                }
                Text(
                    "$v",
                    fontSize = sp(16f * 1.5f, 9f),
                    fontWeight = FontWeight.ExtraBold,
                    color = color,
                    modifier = Modifier.offset(
                        x = barX0 + barW * (v / 12f) - 12.dp * f,
                        y = y(34f / 440f) - 8.dp * f,
                    ),
                )
            }

            // -- left: digital RPM readout ------------------------------------
            Column(
                Modifier.offset(x = x(165f / 960f) - w * 0.10f, y = y(150f / 440f)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("RPM", fontSize = sp(16f * 1.5f, 9f), fontWeight = FontWeight.ExtraBold,
                     color = LABEL_GRAY2, letterSpacing = 3.sp)
                Text(
                    "%d".format(rpm),
                    fontFamily = FontFamily.Monospace,
                    fontSize = sp(68f * 1.55f, 20f),
                    fontWeight = FontWeight.ExtraBold,
                    color = CYAN,
                    style = TextStyle(shadow = Shadow(CYAN.copy(alpha = 0.45f), blurRadius = 14f)),
                )
                Text("OBR / MIN", fontSize = sp(14f * 1.5f, 8f), fontWeight = FontWeight.SemiBold,
                     color = Color(0xFF4B5563), letterSpacing = 1.5.sp)
            }

            // -- centre: huge speed -------------------------------------------
            Column(
                Modifier.offset(x = x(480f / 960f) - w * 0.20f, y = y(168f / 440f)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                    fontSize = sp(180f * 1.02f, 44f),
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                )
                Text("KM/H", fontSize = sp(22f * 1.5f, 10f), fontWeight = FontWeight.Bold,
                     color = VALUE_GRAY, letterSpacing = 6.sp)
            }

            // -- right: GEAR box (real 0xD1 position) -------------------------
            Column(
                Modifier
                    .offset(x = x(720f / 960f), y = y(128f / 440f))
                    .size(140.dp * f, 164.dp * f)
                    .background(GBOX_BG, RoundedCornerShape(22f * f))
                    .border(1.5.dp, GBOX_STROKE, RoundedCornerShape(22f * f)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(16.dp * f))
                Text("BIEG", fontSize = sp(15f * 1.5f, 9f), fontWeight = FontWeight.ExtraBold,
                     color = LABEL_GRAY2, letterSpacing = 3.sp)
                Spacer(Modifier.height(4.dp * f))
                Text(
                    GearPos.label(sample?.gear) ?: "—",
                    fontSize = sp(108f * 1.35f, 34f),
                    fontWeight = FontWeight.Black,
                    color = if ((sample?.gear ?: 0) == 7) Color.White else CYAN,
                    style = TextStyle(shadow = Shadow(CYAN.copy(alpha = 0.5f), blurRadius = 16f)),
                )
            }

            // -- bottom divider + three columns --------------------------------
            Canvas(Modifier.fillMaxWidth().height(h)) {
                val yPx = y(340f / 440f).toPx()
                drawLine(DIVIDER, Offset(x(40f / 960f).toPx(), yPx),
                         Offset(x(920f / 960f).toPx(), yPx), strokeWidth = 2f * f)
                for (vx in listOf(320, 640)) {
                    drawLine(DIVIDER, Offset(x(vx / 960f).toPx(), yPx),
                             Offset(x(vx / 960f).toPx(), y(410f / 440f).toPx()),
                             strokeWidth = 2f * f)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // DYSTANS
                Column(Modifier.weight(1f).padding(start = x(60f / 960f))) {
                    Text("DYSTANS", fontSize = sp(14f * 1.5f, 8f), fontWeight = FontWeight.Bold,
                         color = LABEL_GRAY2, letterSpacing = 2.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            stats?.let { "%.1f".format(it.first) } ?: "—",
                            fontFamily = FontFamily.Monospace,
                            fontSize = sp(36f * 1.4f, 16f),
                            fontWeight = FontWeight.ExtraBold,
                            color = VALUE_LIGHT,
                        )
                        Text(" km", fontSize = sp(18f * 1.4f, 9f), color = LABEL_GRAY2,
                             modifier = Modifier.padding(start = 4.dp, bottom = 3.dp))
                    }
                }
                // ŚREDNIA PRĘDKOŚĆ
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(L10n.tr("ŚREDNIA PRĘDKOŚĆ"), fontSize = sp(14f * 1.5f, 8f),
                         fontWeight = FontWeight.Bold, color = LABEL_GRAY2, letterSpacing = 2.sp)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            stats?.let { "%.1f".format(it.second) } ?: "—",
                            fontFamily = FontFamily.Monospace,
                            fontSize = sp(36f * 1.4f, 16f),
                            fontWeight = FontWeight.ExtraBold,
                            color = VALUE_LIGHT,
                        )
                        Text(" km/h", fontSize = sp(18f * 1.4f, 9f), color = LABEL_GRAY2,
                             modifier = Modifier.padding(start = 4.dp, bottom = 3.dp))
                    }
                }
                // TEMP. ECT (the reference has TRYB here — no riding modes in the app)
                Column(
                    Modifier.weight(1f).padding(end = x(40f / 960f)),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text("TEMP.", fontSize = sp(14f * 1.5f, 8f), fontWeight = FontWeight.Bold,
                         color = LABEL_GRAY2, letterSpacing = 2.sp)
                    Text(
                        sample?.let { "%+.0f".format(it.ect) + "°C" } ?: "—",
                        fontSize = sp(32f * 1.4f, 15f),
                        fontWeight = FontWeight.ExtraBold,
                        color = YELLOW,
                    )
                }
            }
        }
    }
}
