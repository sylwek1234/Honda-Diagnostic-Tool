package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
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
import pl.hvfr.hondadtool.session.RideSummaryCalc
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.TripStats
import kotlin.math.min

/**
 * "Cyfrowy" cockpit — a 1:1 recreation of the user's SVG dashboard
 * (gemini-svg.svg, 960×440 design space; every coordinate below is the SVG
 * coordinate and is scaled uniformly to the available space):
 *
 *  - y=68  segmented RPM bar x=60..900 (dash 16/gap 6, 34 px thick),
 *          smooth gradient fill cyan→green→yellow (~5000 rpm)→orange→red
 *          (~10000 rpm)→dark red (12000) + glow ([GaugeColors.rpmArgb]);
 *          no numeric RPM readout — only the bar + scale 0..12 ×1000
 *  - x=480 huge speed (180 px black) + "KM/H"
 *  - x=760 gear box 690..830 × 128..292 — the REAL gear from table 0xD1
 *          (30 px left of the temp strip so the two indicators do not touch)
 *  - right strip (x=888): TEMP. coolant — label on top, vertical 11-segment
 *          bar 10..110 °C below it ([TempBar], fills from the bottom with the
 *          RPM palette: cyan cold → yellow 70 °C → red 100 °C → dark red
 *          110 °C), numeric value under the bar (Bold)
 *  - y=340 divider + columns: DYSTANS (x=60) | ŚREDNIA PRĘDKOŚĆ (x=370) |
 *          ŚREDNIE SPALANIE (x=705); fuel is shown in L/100 km whenever the
 *          bike is moving (speed > 0) and in L/h at standstill ([TripStats.fuelReadout])
 *
 * Draw order follows the SVG document order: dividers first, then the gauge,
 * then the texts. Trip stats come from the recorded session samples
 * (the replayed portion during replay).
 */

private const val DESIGN_W = 960f
private const val DESIGN_H = 440f
private const val ASPECT = DESIGN_H / DESIGN_W

internal val BG_TOP = Color(0xFF111317)
internal val BG_BOTTOM = Color(0xFF050608)
internal val CYAN = Color(GaugeColors.ARGB_CYAN)
private val YELLOW = Color(GaugeColors.ARGB_YELLOW)
private val RED = Color(GaugeColors.ARGB_RED)
private val DARK_RED = Color(GaugeColors.ARGB_DARK_RED)
private val GREEN = Color(0xFF30D158)   // neutral "N" (like a Honda dash)
private val BAR_TRACK = Color(0xFF1B1F27)
private val BAR_Y = 68f
private val BAR_X0 = 60f
private val BAR_X1 = 900f
private val SCALE_GRAY = Color(0xFF5E6778)
internal val LABEL_GRAY = Color(0xFF6B7280)
private val UNIT_GRAY = Color(0xFF4B5563)
internal val VALUE_LIGHT = Color(0xFFE2E8F0)
internal val KMH_GRAY = Color(0xFF8B95A5)
internal val GBOX_BG = Color(0xFF14171D)
internal val GBOX_STROKE = Color(0xFF2C3340)
internal val DIVIDER = Color(0xFF1E222B)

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
    statsKey: Any? = null,
    resets: TripResets = TripResets.NONE,
    onReset: (TripCounter) -> Unit = {},
    clockLabel: String = "",
    clockText: String = "",
    onClockCycle: () -> Unit = {},
    preview: Boolean = false,
) {
    val shown = if (preview) PREVIEW_SAMPLE else sample
    // sessionSamples is the recorder's mutable list in live mode → key on size too
    val baseStats = remember(sessionSamples, sessionSamples.size, preview) {
        if (preview) PREVIEW_STATS else TripStats.compute(sessionSamples)
    }
    // each bottom-row counter can be zeroed separately (tapped field → dialog):
    // compute its statistics only from samples at/after the zeroing timestamp
    val distanceStats = if (preview || resets.distanceFromTs == null) baseStats
        else TripStats.compute(sessionSamples.since(resets.distanceFromTs))
    val avgStats = if (preview || resets.avgSpeedFromTs == null) baseStats
        else TripStats.compute(sessionSamples.since(resets.avgSpeedFromTs))
    val fuelStats = if (preview || resets.fuelFromTs == null) baseStats
        else TripStats.compute(sessionSamples.since(resets.fuelFromTs))

    val distanceText = when {
        distanceStats != null -> "%.1f".format(distanceStats.distanceKm)
        resets.active(TripCounter.DISTANCE) -> "0.0"
        else -> "—"
    }
    // average speed refreshes at most once every 3 s (calm trip-computer readout);
    // zeroing the counter resets the throttle so 0.0 appears at once
    val avgSpeedGate = remember { AverageSpeedGate(3_000L) }
    val avgValue = avgStats?.avgSpeedKmh ?: if (resets.active(TripCounter.AVG_SPEED)) 0.0 else null
    val shownAvgSpeed = avgSpeedGate.update(
        nowMs = System.currentTimeMillis(),
        sessionKey = statsKey to resets.avgSpeedFromTs,
        value = avgValue,
    )
    val fuelNow = when {
        fuelStats != null -> TripStats.fuelReadout(fuelStats, shown?.speed ?: 0, shown?.fuel)
        resets.active(TripCounter.FUEL) ->
            TripStats.FuelReadout("0.0", if ((shown?.speed ?: 0) > 0) "L/100" else "L/h")
        else -> TripStats.fuelReadout(null, shown?.speed ?: 0, shown?.fuel)
    }
    // average fuel refreshes at most once every 5 s (calm trip-computer readout);
    // zeroing the counter or a L/100 ↔ L/h mode switch shows the new readout at once
    val moving = (shown?.speed ?: 0) > 0
    val fuelGate = remember { ReadoutGate<TripStats.FuelReadout>(5_000L) }
    val fuelReadout = fuelGate.update(
        nowMs = System.currentTimeMillis(),
        sessionKey = Triple(statsKey, resets.fuelFromTs, moving),
        value = fuelNow,
    )

    // acceleration (m/s²) over a ~2 s window of the session samples — shown
    // above the numeric RPM on the dashboard
    val accelMs2 = remember(sessionSamples, sessionSamples.size) {
        GaugeMath.accelMs2(sessionSamples)
    }
    // tapped bottom-row field → confirmation dialog for zeroing that counter
    var resetDialog by remember(statsKey) { mutableStateOf<TripCounter?>(null) }
    // list icon (bottom-right) → ride summary of the current session (no charts);
    // computed once per open — a snapshot of the ride so far
    var showSummary by remember(statsKey) { mutableStateOf(false) }
    val rideSummary = remember(showSummary) {
        if (showSummary) RideSummaryCalc.compute(sessionSamples.toList()) else null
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
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(preview) {
                        if (!preview) {
                            detectTapGestures { tap ->
                                val sx = size.width / DESIGN_W
                                val sy = size.height / DESIGN_H
                                if (sx > 0f && sy > 0f) {
                                    val dx = tap.x / sx
                                    val dy = tap.y / sy
                                    if (summaryButtonAt(dx, dy)) showSummary = true
                                    else if (cockpitClockAt(dx, dy)) onClockCycle()
                                    else tripCounterAt(dx, dy)?.let { resetDialog = it }
                                }
                            }
                        }
                    },
            ) {
                drawDashboard(
                    measurer, shown, distanceText, shownAvgSpeed, fuelReadout,
                    accelMs2, clockLabel, clockText, thumbnail = preview,
                )
            }
        }
    }

    resetDialog?.let { counter ->
        val title = when (counter) {
            TripCounter.DISTANCE -> "Zerowanie dystansu"
            TripCounter.AVG_SPEED -> "Zerowanie średniej prędkości"
            TripCounter.FUEL -> "Zerowanie średniego spalania"
        }
        AlertDialog(
            onDismissRequest = { resetDialog = null },
            title = { Text(L10n.tr(title)) },
            text = { Text(L10n.tr("Wyzerować od tego momentu i liczyć od nowa?")) },
            confirmButton = {
                TextButton(onClick = {
                    onReset(counter)
                    resetDialog = null
                }) { Text(L10n.tr("Wyzeruj")) }
            },
            dismissButton = {
                TextButton(onClick = { resetDialog = null }) { Text(L10n.tr("Anuluj")) }
            },
        )
    }

    if (showSummary) {
        RideSummaryDialog(summary = rideSummary, onDismiss = { showSummary = false })
    }
}

private fun rpmBrush(x0: Float, x1: Float, alpha: Float): Brush {
    val stops = DigitalRpm.stopFractions
    return Brush.horizontalGradient(
        0f to CYAN.copy(alpha = alpha),                                  // 0 rpm
        stops[1] to YELLOW.copy(alpha = alpha),                          // 5000 rpm — yellow
        stops[2] to RED.copy(alpha = alpha),                             // 10000 rpm — red
        stops[3] to DARK_RED.copy(alpha = alpha),                        // 12000 rpm
        startX = x0,
        endX = x1,
    )
}

private fun DrawScope.drawDashboard(
    measurer: TextMeasurer,
    sample: LiveSample?,
    distanceText: String,
    shownAvgSpeed: Double?,
    fuelReadout: TripStats.FuelReadout?,
    accelMs2: Float?,
    clockLabel: String,
    clockText: String,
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

    /**
     * Fixed digit wheels (like a mechanical odometer): each digit sits in its
     * own equal cell, and the visible digits are centred on [x] left-right
     * (1 digit at x, 2 digits around x, 3 digits around x), so the number is
     * always horizontally centred while its digits keep the same spacing.
     */
    fun drawFixedDigits(text: String, x: Float, baseline: Float, sizePx: Float, slots: Int, st: TextStyle) {
        val visible = DigitCells.cells(text, slots).filterNotNull()
        val dx = DigitCells.offsets(visible.size, sizePx * DigitCells.CELL_EM)
        visible.forEachIndexed { i, cell ->
            drawAt(cell, x + dx[i], baseline, 0.5f, st)
        }
    }

    // ---- divider lines (y=340 + column separators at the 4-column bounds) --
    // DYSTANS 40..248 | ŚREDNIA PRĘDKOŚĆ 248..455 | ŚREDNIE SPALANIE 455..663 |
    // GODZINA/DATA/CZAS 663..870 | summary button 895..958
    val divStroke = 2f * s
    drawLine(DIVIDER, Offset(40f * sx, 340f * sy), Offset(920f * sx, 340f * sy), divStroke)
    for (vx in listOf(248, 455, 663, 870)) {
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
    val frac = DigitalRpm.fraction(rpm)
    if (sample != null && frac > 0f) {
        val x0 = BAR_X0 * sx
        val x1 = BAR_X1 * sx
        val fillEnd = (BAR_X0 + (BAR_X1 - BAR_X0) * frac) * sx
        // fill the same 16/22 dash pattern as the track, so the lit part has
        // the same gaps as its background (no continuous bar over the dashes)
        var fillX = BAR_X0
        while (fillX < BAR_X1) {
            val segEnd = min(min(fillX + 16f, BAR_X1) * sx, fillEnd)
            val segStart = fillX * sx
            if (segEnd > segStart) {
                // feGaussianBlur stdDeviation 5 → wide translucent stroke under the crisp one
                drawLine(
                    rpmBrush(x0, x1, 0.32f),
                    Offset(segStart, barY), Offset(segEnd, barY),
                    strokeWidth = barStroke * 1.7f, cap = StrokeCap.Butt,
                )
                drawLine(
                    rpmBrush(x0, x1, 1f),
                    Offset(segStart, barY), Offset(segEnd, barY),
                    strokeWidth = barStroke, cap = StrokeCap.Butt,
                )
            }
            fillX += 22f
        }
    }

    // ---- scale numbers: x = 60 + i·140, baseline y=34 ----------------------
    for (i in 0..6) {
        val v = i * 2
        val color = when (v) {
            12 -> DARK_RED
            10 -> RED
            else -> SCALE_GRAY
        }
        drawAt(
            "$v", BAR_X0 + i * 140f, 34f, 0.5f,
            style(16f, 8f, FontWeight.ExtraBold, color),
        )
    }

    // ---- speed: x=480, baselines 265 / 308 (fixed digit wheels: no sliding) --
    drawFixedDigits(
        GaugeMath.speedText(sample?.speed),
        480f, 265f, 180f, 3,
        style(180f, 44f, FontWeight.Black, Color.White),
    )
    drawAt("KM/H", 480f, 308f, 0.5f, style(22f, 9f, FontWeight.Bold, KMH_GRAY, letterSpacingPx = 6f))

    // ---- numeric RPM left of the speed: close to the left screen edge,
    //      smaller than the speed, coloured like the RPM bar fill ------------
    drawFixedDigits(
        sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
        140f, 265f, 64f, 5,
        style(
            64f, 18f, FontWeight.ExtraBold,
            sample?.let { Color(GaugeColors.rpmArgb(it.rpm.toFloat())) } ?: VALUE_LIGHT,
        ),
    )
    drawAt("RPM", 140f, 308f, 0.5f, style(20f, 9f, FontWeight.Bold, KMH_GRAY, letterSpacingPx = 4f))

    // ---- acceleration above the RPM number: smaller than the RPM digits,
    //      with a clear gap above them ---------------------------------------
    val accelValue: AnnotatedString = buildAnnotatedString {
        if (accelMs2 == null) {
            withStyle(SpanStyle(fontSize = fs(38f, 12f), fontWeight = FontWeight.ExtraBold, color = LABEL_GRAY)) {
                append("—")
            }
        } else {
            withStyle(SpanStyle(fontSize = fs(38f, 12f), fontWeight = FontWeight.ExtraBold, color = VALUE_LIGHT)) {
                append("%.1f".format(accelMs2))
            }
            withStyle(SpanStyle(fontSize = fs(19f, 9f), fontWeight = FontWeight.Bold, color = LABEL_GRAY)) {
                append(" m/s²")
            }
        }
    }
    drawAt(accelValue, 140f, 184f, 0.5f, TextStyle())

    // ---- gear box: rect 690,128 140×164 rx=22 (30 px left of the TEMP bar) --
    drawRoundRect(
        GBOX_BG, Offset(690f * sx, 128f * sy), Size(140f * sx, 164f * sy),
        CornerRadius(22f * s, 22f * s),
    )
    drawRoundRect(
        GBOX_STROKE, Offset(690f * sx, 128f * sy), Size(140f * sx, 164f * sy),
        CornerRadius(22f * s, 22f * s), style = Stroke(width = 3f * s),
    )
    drawAt(L10n.tr("BIEG"), 760f, 160f, 0.5f, style(15f, 8f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 3f))
    // neutral "N" glows green (like a real Honda dash), gears stay cyan
    val gearLabel = GearPos.label(sample?.gear) ?: "—"
    val gearColor = if (gearLabel == "N") GREEN else CYAN
    drawAt(
        gearLabel,
        760f, 258f, 0.5f,
        style(
            108f, 30f, FontWeight.Black, gearColor,
            shadow = Shadow(gearColor, Offset.Zero, blurRadius = 5f * s),
        ),
    )

    // ---- coolant temperature: right strip — label on top, vertical
    //      11-segment bar (10..110 °C, fills from the bottom), value under it --
    val tempX = 888f
    val segW = 32f
    val segGap = 3f
    val tempTop = 124f
    val tempBottom = 286f
    val segH = ((tempBottom - tempTop) - segGap * (TempBar.SEGMENTS - 1)) / TempBar.SEGMENTS
    drawAt("TEMP.", tempX, 114f, 0.5f, style(12f, 7f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 2f))
    val litSegments = TempBar.litCount(sample?.ect)
    for (i in 0 until TempBar.SEGMENTS) {
        // i = 0 is the bottom 10 °C segment, i = 10 the top 110 °C segment
        val top = tempBottom - (i + 1) * segH - i * segGap
        val color = if (i < litSegments) Color(TempBar.segmentArgb(i)) else Color(0xFF20252E)
        drawRoundRect(
            color,
            Offset((tempX - segW / 2f) * sx, top * sy),
            Size(segW * sx, segH * sy),
            CornerRadius(3f * s, 3f * s),
        )
    }
    // digits under the bar share the colour of the topmost lit segment
    // (10 °C steps like the bar, not the smooth scale); Bold — slightly
    // thinner than the other big values
    val ectColor = sample
        ?.let { Color(TempBar.topSegmentArgb(it.ect) ?: GaugeColors.tempArgb(it.ect)) }
        ?: VALUE_LIGHT
    drawAt(
        sample?.let { "%.0f°C".format(it.ect) } ?: "—",
        tempX, 326f, 0.5f,
        style(28f, 10f, FontWeight.Bold, ectColor, letterSpacingPx = 1f),
    )

    // ---- bottom row: DYSTANS | ŚREDNIA PRĘDKOŚĆ | ŚREDNIE SPALANIE | ZEGAR --
    // four columns since the clock tile in 0.9.170 — evenly spaced across the
    // row (bounds 40/242/445/647/850, separators in TripCounters.kt)
    val labelStyle = style(14f, 7.5f, FontWeight.Bold, LABEL_GRAY, letterSpacingPx = 2f)
    val valueStyle = style(36f, 12f, FontWeight.ExtraBold, VALUE_LIGHT, FontFamily.Monospace)

    fun valueWithUnit(value: String, unit: String): AnnotatedString = buildAnnotatedString {
        append(value)
        withStyle(SpanStyle(fontSize = fs(18f, 8.5f), color = LABEL_GRAY)) {
            append(" ")
            append(unit)
        }
    }

    drawAt(L10n.tr("DYSTANS"), 144f, 374f, 0.5f, labelStyle)
    drawAt(
        valueWithUnit(distanceText, "km"),
        144f, 412f, 0.5f, valueStyle,
    )

    drawAt(L10n.tr("ŚREDNIA PRĘDKOŚĆ"), 351f, 374f, 0.5f, labelStyle)
    drawAt(
        valueWithUnit(shownAvgSpeed?.let { "%.1f".format(it) } ?: "—", "km/h"),
        351f, 412f, 0.5f, valueStyle,
    )

    // average fuel consumption: L/100 km whenever the bike is moving (speed > 0),
    // L/h at standstill — see TripStats.fuelReadout (computed from the zeroing point)
    val fuelValue: AnnotatedString = if (fuelReadout != null) valueWithUnit(fuelReadout.value, fuelReadout.unit)
    else buildAnnotatedString { append("—") }
    drawAt(L10n.tr("ŚREDNIE SPALANIE"), 559f, 374f, 0.5f, labelStyle)
    drawAt(fuelValue, 559f, 412f, 0.5f, valueStyle)

    // clock tile (0.9.170): tap cycles time -> date -> ride duration; the
    // value is monospace like the other readouts, the label names the mode.
    // The date (10 chars) needs a smaller font than the time to fit the column.
    if (!thumbnail) {
        drawAt(clockLabel, 766f, 374f, 0.5f, labelStyle)
        val clockStyle = if (clockText.length > 8)
            style(30f, 10f, FontWeight.ExtraBold, VALUE_LIGHT, FontFamily.Monospace)
        else valueStyle
        drawAt(clockText, 766f, 412f, 0.5f, clockStyle)
    }

    // ---- ride-summary button (bottom-right CORNER, right of the clock) ------
    // just three horizontal gray lines (no frame) — opens the ride summary
    if (!thumbnail) {
        for (i in 0..2) {
            val y = 376f + i * 12f
            val endX = if (i == 2) 936f else 946f
            drawLine(
                KMH_GRAY,
                Offset(914f * sx, y * sy), Offset(endX * sx, y * sy),
                strokeWidth = 5f * s, cap = StrokeCap.Round,
            )
        }
    }
}
