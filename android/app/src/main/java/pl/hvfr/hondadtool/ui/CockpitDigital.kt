package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.core.GearPos
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.TripStats
import kotlin.math.min

/**
 * "Cyfrowy" cockpit — a 1:1 recreation of the user's SVG dashboard
 * (gemini-svg.svg, 960×440 design space; every coordinate below is the SVG
 * coordinate and is scaled uniformly to the available space):
 *
 *  - y=68  segmented RPM bar x=60..900 (dash 16/gap 6, 34 px thick),
 *          gradient fill cyan→yellow→red up to the current rpm + glow,
 *          scale numbers 60..900 step 140 (0..12 ×1000 rpm; 10 yellow, 12 red)
 *  - x=165 "RPM" / big monospace rpm (cyan) / "OBR / MIN"
 *  - x=480 huge speed (180 px black) + "KM/H"
 *  - x=790 gear box 720..860 × 128..292 — the REAL gear from table 0xD1
 *  - y=340 divider + columns: DYSTANS (x=60) | ŚREDNIA PRĘDKOŚĆ (x=370) |
 *          ŚREDNIE SPALANIE (x=610) | TEMP. ECT (x=900) — the SVG had
 *          TRYB/SPORT there, the app has no riding modes
 *
 * Draw order follows the SVG document order: dividers first, then the gauge,
 * then the texts. Trip stats come from the recorded session samples
 * (the replayed portion during replay).
 */

private const val DESIGN_W = 960f
private const val DESIGN_H = 440f
private const val ASPECT = DESIGN_H / DESIGN_W

private val BG_TOP = Color(0xFF111317)
private val BG_BOTTOM = Color(0xFF050608)
private val CYAN = Color(0xFF00E5FF)
private val YELLOW = Color(0xFFFFD600)
private val ORANGE_RED = Color(0xFFFF3D00)
private val DARK_RED = Color(0xFFD50000)
private val BAR_TRACK = Color(0xFF1B1F27)
private val BAR_Y = 68f
private val BAR_X0 = 60f
private val BAR_X1 = 900f
private val DIVIDER = Color(0xFF1E222B)
private val SCALE_GRAY = Color(0xFF5E6778)
private val LABEL_GRAY = Color(0xFF6B7280)
private val UNIT_GRAY = Color(0xFF4B5563)
private val VALUE_LIGHT = Color(0xFFE2E8F0)
private val KMH_GRAY = Color(0xFF8B95A5)
private val GBOX_BG = Color(0xFF14171D)
private val GBOX_STROKE = Color(0xFF2C3340)

/** Sample for the picker thumbnail — values from the user's SVG mockup. */
private val PREVIEW_SAMPLE = LiveSample(
    rpm = 6850, ect = 82.0, tps = 0.0, map = 0, bat = 12.0, speed = 128,
    inj = 0.0, ign = 0.0, gear = 5,   // byte[2]=05 → 4th gear on the RC79
)
private val PREVIEW_STATS = TripStats.Result(142.8, 84.2, 5.4, 5.4)

@Composable
fun DigitalScreen(
    sample: LiveSample?,
    sessionSamples: List<SampleRecord>,
    landscape: Boolean,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    val shown = if (preview) PREVIEW_SAMPLE else sample
    // sessionSamples is the recorder's mutable list in live mode → key on size too
    val stats = remember(sessionSamples, sessionSamples.size, preview) {
        if (preview) PREVIEW_STATS else TripStats.compute(sessionSamples)
    }
    val measurer = rememberTextMeasurer(cacheSize = 64)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val w = maxWidth.coerceAtMost(maxHeight / ASPECT)
        val h = w * ASPECT
        val corner = 28.dp * (w.value / DESIGN_W)
        Box(
            Modifier
                .width(w)
                .height(h)
                .clip(RoundedCornerShape(corner))
                .background(Brush.verticalGradient(0f to BG_TOP, 1f to BG_BOTTOM)),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawDashboard(measurer, shown, stats, thumbnail = preview)
            }
        }
    }
}

private fun rpmBrush(x0: Float, x1: Float, alpha: Float): Brush =
    Brush.horizontalGradient(
        0f to CYAN.copy(alpha = alpha),
        0.60f to CYAN.copy(alpha = alpha),
        0.78f to YELLOW.copy(alpha = alpha),
        0.92f to ORANGE_RED.copy(alpha = alpha),
        1f to DARK_RED.copy(alpha = alpha),
        startX = x0,
        endX = x1,
    )

private fun DrawScope.drawDashboard(
    measurer: TextMeasurer,
    sample: LiveSample?,
    stats: TripStats.Result?,
    thumbnail: Boolean,
) {
    val sx = size.width / DESIGN_W
    val sy = size.height / DESIGN_H
    val s = min(sx, sy)

    /** Design-px font size → sp (px-exact, honours the system font scale); clamps tiny text. */
    fun fs(sizePx: Float, minSp: Float): TextUnit {
        val raw = (sizePx * s).toSp().value
        return (if (thumbnail) raw else maxOf(raw, minSp)).sp
    }

    fun style(
        sizePx: Float,
        minSp: Float,
        weight: FontWeight,
        color: Color,
        family: FontFamily = FontFamily.Default,
        letterSpacingPx: Float = 0f,
        shadow: Shadow? = null,
    ) = TextStyle(
        color = color,
        fontSize = fs(sizePx, minSp),
        fontWeight = weight,
        fontFamily = family,
        letterSpacing = (letterSpacingPx * s).toSp(),
        shadow = shadow,
    )

    fun drawAt(text: String, x: Float, baseline: Float, anchor: Float, st: TextStyle) {
        val layout = measurer.measure(text, st)
        drawText(
            layout,
            topLeft = Offset(
                x * sx - layout.size.width * anchor,
                baseline * sy - layout.firstBaseline,
            ),
        )
    }

    fun drawAt(text: AnnotatedString, x: Float, baseline: Float, anchor: Float, st: TextStyle) {
        val layout = measurer.measure(text, st)
        drawText(
            layout,
            topLeft = Offset(
                x * sx - layout.size.width * anchor,
                baseline * sy - layout.firstBaseline,
            ),
        )
    }

    // ---- divider lines (y=340 + column separators at x=320/640) -----------
    val divStroke = 2f * s
    drawLine(DIVIDER, Offset(40f * sx, 340f * sy), Offset(920f * sx, 340f * sy), divStroke)
    for (vx in listOf(250, 490, 730)) {
        drawLine(DIVIDER, Offset(vx * sx, 340f * sy), Offset(vx * sx, 410f * sy), divStroke)
    }

    // ---- segmented RPM bar (track dashes 16 px, gap 6 px) ------------------
    val barY = BAR_Y * sy
    val barStroke = 34f * s
    var dashX = BAR_X0
    while (dashX < BAR_X1) {
        val end = min(dashX + 16f, BAR_X1)
        drawLine(
            BAR_TRACK,
            Offset(dashX * sx, barY), Offset(end * sx, barY),
            strokeWidth = barStroke, cap = StrokeCap.Butt,
        )
        dashX += 22f
    }
    val rpm = sample?.rpm ?: 0
    val frac = (rpm / 12000f).coerceIn(0f, 1f)
    if (sample != null && frac > 0f) {
        val x0 = BAR_X0 * sx
        val x1 = BAR_X1 * sx
        val fillEnd = (BAR_X0 + (BAR_X1 - BAR_X0) * frac) * sx
        // feGaussianBlur stdDeviation 5 → wide translucent stroke under the crisp one
        drawLine(
            rpmBrush(x0, x1, 0.32f),
            Offset(x0, barY), Offset(fillEnd, barY),
            strokeWidth = barStroke * 1.7f, cap = StrokeCap.Butt,
        )
        drawLine(
            rpmBrush(x0, x1, 1f),
            Offset(x0, barY), Offset(fillEnd, barY),
            strokeWidth = barStroke, cap = StrokeCap.Butt,
        )
    }

    // ---- scale numbers: x = 60 + i·140, baseline y=34 ----------------------
    for (i in 0..6) {
        val v = i * 2
        val color = when (v) {
            12 -> ORANGE_RED
            10 -> YELLOW
            else -> SCALE_GRAY
        }
        drawAt(
            "$v", BAR_X0 + i * 140f, 34f, 0.5f,
            style(16f, 8f, FontWeight.ExtraBold, color),
        )
    }

    // ---- RPM readout: x=165, baselines 165 / 238 / 270 ---------------------
    drawAt("RPM", 165f, 165f, 0.5f, style(16f, 8f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 3f))
    drawAt(
        if (sample != null) "%d".format(rpm) else "—",
        165f, 238f, 0.5f,
        style(68f, 20f, FontWeight.ExtraBold, CYAN, FontFamily.Monospace),
    )
    drawAt("OBR / MIN", 165f, 270f, 0.5f, style(14f, 7.5f, FontWeight.SemiBold, UNIT_GRAY, letterSpacingPx = 1.5f))

    // ---- speed: x=480, baselines 265 / 308 ---------------------------------
    drawAt(
        sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
        480f, 265f, 0.5f,
        style(180f, 44f, FontWeight.Black, Color.White, letterSpacingPx = -6f),
    )
    drawAt("KM/H", 480f, 308f, 0.5f, style(22f, 9f, FontWeight.Bold, KMH_GRAY, letterSpacingPx = 6f))

    // ---- gear box: rect 720,128 140×164 rx=22 ------------------------------
    drawRoundRect(
        GBOX_BG, Offset(720f * sx, 128f * sy), Size(140f * sx, 164f * sy),
        CornerRadius(22f * s, 22f * s),
    )
    drawRoundRect(
        GBOX_STROKE, Offset(720f * sx, 128f * sy), Size(140f * sx, 164f * sy),
        CornerRadius(22f * s, 22f * s), style = Stroke(width = 3f * s),
    )
    drawAt("BIEG", 790f, 160f, 0.5f, style(15f, 8f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 3f))
    drawAt(
        GearPos.label(sample?.gear) ?: "—",
        790f, 258f, 0.5f,
        style(
            108f, 30f, FontWeight.Black, CYAN,
            shadow = Shadow(CYAN, Offset.Zero, blurRadius = 5f * s),
        ),
    )

    // ---- bottom row: DYSTANS | ŚREDNIA PRĘDKOŚĆ | TEMP. ECT ----------------
    val labelStyle = style(14f, 7.5f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 2f)
    val valueStyle = style(36f, 12f, FontWeight.ExtraBold, VALUE_LIGHT, FontFamily.Monospace)

    fun valueWithUnit(value: String, unit: String): AnnotatedString = buildAnnotatedString {
        append(value)
        withStyle(SpanStyle(fontSize = fs(18f, 8.5f), color = LABEL_GRAY)) {
            append(" ")
            append(unit)
        }
    }

    drawAt(L10n.tr("DYSTANS"), 60f, 374f, 0f, labelStyle)
    drawAt(
        valueWithUnit(stats?.let { "%.1f".format(it.distanceKm) } ?: "—", "km"),
        60f, 412f, 0f, valueStyle,
    )

    drawAt(L10n.tr("ŚREDNIA PRĘDKOŚĆ"), 370f, 374f, 0.5f, labelStyle)
    drawAt(
        valueWithUnit(stats?.let { "%.1f".format(it.avgSpeedKmh) } ?: "—", "km/h"),
        370f, 412f, 0.5f, valueStyle,
    )

    // average fuel consumption: L/100 km once the trip exceeds 1 km, L/h before that
    val l100 = stats?.fuelL100
    val fuelValue: AnnotatedString = when {
        stats == null -> buildAnnotatedString { append("—") }
        l100 != null -> valueWithUnit("%.1f".format(l100), "L/100")
        else -> valueWithUnit("%.1f".format(stats.avgFuelLh), "L/h")
    }
    drawAt(L10n.tr("ŚREDNIE SPALANIE"), 610f, 374f, 0.5f, labelStyle)
    drawAt(fuelValue, 610f, 412f, 0.5f, valueStyle)

    drawAt(L10n.tr("TEMP. ECT"), 900f, 374f, 1f, labelStyle)
    drawAt(
        sample?.let { "%+.0f°C".format(it.ect) } ?: "—",
        900f, 412f, 1f,
        style(32f, 11f, FontWeight.ExtraBold, YELLOW, letterSpacingPx = 2f),
    )
}
