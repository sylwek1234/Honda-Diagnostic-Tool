package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n

/**
 * The "Kokpit" (dashboard) tab: the user picks one of the full-screen
 * dashboard layouts; the pick is persisted and shown full-screen (the app
 * never hides the system status bar — only the app content goes edge to
 * edge black).
 *
 * [CockpitStyle] is pure data/logic (unit-testable); the screens reuse
 * [GaugeMath] so every gauge clamps to its axis range like the chart does.
 */
enum class CockpitStyle(
    val key: String,        // prefs "cockpit_style" value
    val label: String,      // Polish label (L10n key)
    val description: String // Polish description (L10n key)
) {
    SPORT("sport", "Sport", "Dwa wielkie łuki: obrotomierz i prędkościomierz."),
    RACE("race", "Tachometr", "Segmentowy łuk 0-12 ×1000 obr/min z czerwoną strefą, wielka prędkość, zegar i średnie spalanie."),
    DIGITAL("digital", "Cyfrowy", "Wielkie liczby RPM i prędkości na środku ekranu."),
    BARS("bars", "Paski", "Duże paski RPM, prędkości, TPS i MAP."),
    COMPACT("compact", "Kompakt", "Łuk RPM + wielka prędkość + paski ECT i paliwa.");

    companion object {
        /** Missing or unknown pref values mean "no dashboard picked yet". */
        fun fromKey(key: String?): CockpitStyle? =
            entries.firstOrNull { it.key == key }
    }
}

/** RPM arc colours: green → amber → red like a real tachometer. */
private fun rpmZoneColor(fraction: Float): Color = when {
    fraction < 0.60f -> Color(0xFF30D158)
    fraction < 0.85f -> Color(0xFFFFD60A)
    else -> RPM_COLOR
}

@Composable
fun CockpitTab(
    style: CockpitStyle?,
    onPick: (CockpitStyle) -> Unit,
    onClear: () -> Unit,
    sample: LiveSample?,
    samples: List<LiveSample>,
    gear: Int? = null,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    if (style == null) {
        CockpitPicker(onPick, sample, landscape, modifier)
    } else {
        CockpitScreen(style, onClear, sample, samples, gear, landscape, modifier)
    }
}

// -- picker ------------------------------------------------------------------

@Composable
private fun CockpitPicker(
    onPick: (CockpitStyle) -> Unit,
    sample: LiveSample?,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            L10n.tr("Wybierz kokpit"),
            fontSize = if (landscape) 15.sp else 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            L10n.tr("Pełnoekranowe wskaźniki; wybór zostaje zapamiętany (można zmienić przyciskiem Zmień)."),
            fontSize = if (landscape) 11.sp else 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (landscape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CockpitCard(CockpitStyle.SPORT, sample, true, Modifier.weight(1f), onPick)
                CockpitCard(CockpitStyle.RACE, sample, true, Modifier.weight(1f), onPick)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CockpitCard(CockpitStyle.DIGITAL, sample, true, Modifier.weight(1f), onPick)
                CockpitCard(CockpitStyle.BARS, sample, true, Modifier.weight(1f), onPick)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CockpitCard(CockpitStyle.COMPACT, sample, true, Modifier.weight(1f), onPick)
                Spacer(Modifier.weight(1f))
            }
        } else {
            CockpitCard(CockpitStyle.SPORT, sample, false, Modifier.fillMaxWidth(), onPick)
            CockpitCard(CockpitStyle.RACE, sample, false, Modifier.fillMaxWidth(), onPick)
            CockpitCard(CockpitStyle.DIGITAL, sample, false, Modifier.fillMaxWidth(), onPick)
            CockpitCard(CockpitStyle.BARS, sample, false, Modifier.fillMaxWidth(), onPick)
            CockpitCard(CockpitStyle.COMPACT, sample, false, Modifier.fillMaxWidth(), onPick)
        }
    }
}

@Composable
private fun CockpitCard(
    style: CockpitStyle,
    sample: LiveSample?,
    landscape: Boolean,
    modifier: Modifier = Modifier,
    onPick: (CockpitStyle) -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF171A21))
            .clickable { onPick(style) }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // mini graphical preview of the layout (live sample, clamped like the real one)
        when (style) {
            CockpitStyle.SPORT -> Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                MiniArc("RPM", GaugeMath.rpmFraction(sample?.rpm ?: 0), 60)
                MiniArc("km/h", GaugeMath.speedFraction(sample?.speed ?: 0), 60)
            }
            CockpitStyle.RACE -> Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                MiniArc("×1000", GaugeMath.rpmFraction(sample?.rpm ?: 0), 60, color = Color(0xFFFFB300))
                MiniArc("km/h", GaugeMath.speedFraction(sample?.speed ?: 0), 60)
            }
            CockpitStyle.DIGITAL -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("12 450", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = RPM_COLOR)
                Text("128", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            CockpitStyle.BARS -> Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                MiniBar(GaugeMath.rpmFraction(sample?.rpm ?: 0), RPM_COLOR)
                MiniBar(GaugeMath.speedFraction(sample?.speed ?: 0), METRIC_COLOR)
            }
            CockpitStyle.COMPACT -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MiniArc("RPM", GaugeMath.rpmFraction(sample?.rpm ?: 0), 46)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                    Text("128", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    MiniBar(0.6f, Color(0xFF30D158))
                    MiniBar(0.3f, Color(0xFFFF9F0A))
                }
            }
        }
        Text(
            L10n.tr(style.label),
            fontSize = if (landscape) 13.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            L10n.tr(style.description),
            fontSize = if (landscape) 10.sp else 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Small decorative arc used only inside the picker cards. */
@Composable
private fun MiniArc(label: String, fraction: Float, sizeDp: Int, color: Color = Color.White) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(sizeDp.dp, (sizeDp * 0.6f).dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.size(sizeDp.dp, (sizeDp * 0.6f).dp)) {
                drawMiniArc(fraction, color)
            }
        }
        Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniArc(
    fraction: Float,
    color: Color,
) {
    val stroke = size.height * 0.18f
    val dia = size.height - stroke
    val topLeft = Offset((size.width - dia) / 2f, stroke / 2f)
    drawArc(
        Color(0xFF3A3B42), 180f, 180f, false, topLeft, Size(dia, dia),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
    drawArc(
        color, 180f, 180f * fraction.coerceIn(0f, 1f), false, topLeft, Size(dia, dia),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
}

@Composable
private fun MiniBar(fraction: Float, color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF33343A)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(8.dp)
                .background(color),
        )
    }
}

// -- full-screen dashboard ---------------------------------------------------

@Composable
private fun CockpitScreen(
    style: CockpitStyle,
    onChange: () -> Unit,
    sample: LiveSample?,
    samples: List<LiveSample>,
    gear: Int?,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(Color.Black)) {
        when (style) {
            CockpitStyle.SPORT -> SportScreen(sample, landscape, Modifier.align(Alignment.Center))
            CockpitStyle.RACE -> RaceScreen(sample, samples, gear, landscape, Modifier.align(Alignment.Center))
            CockpitStyle.DIGITAL -> DigitalScreen(sample, landscape, Modifier.align(Alignment.Center))
            CockpitStyle.BARS -> BarsScreen(sample, landscape, Modifier.align(Alignment.Center))
            CockpitStyle.COMPACT -> CompactScreen(sample, landscape, Modifier.align(Alignment.Center))
        }
        TextButton(
            onClick = onChange,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) {
            Text(L10n.tr("Zmień"), fontSize = if (landscape) 10.sp else 12.sp)
        }
        if (sample == null) {
            Text(
                L10n.tr("Połącz z ECU, aby zobaczyć wskaźniki."),
                fontSize = if (landscape) 12.sp else 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            )
        }
    }
}

/** Big 180° arc gauge; RPM gets the green→amber→red zone colouring. */
@Composable
private fun BigArc(
    label: String,
    value: String,
    unit: String,
    fraction: Float,
    zoneColor: Color,
    sizeDp: Int,
    valueSp: Int,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(sizeDp.dp, (sizeDp * 0.62f).dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.size(sizeDp.dp, (sizeDp * 0.62f).dp)) {
                val stroke = this.size.height * 0.13f
                val dia = this.size.height - stroke * 2
                val topLeft = Offset((this.size.width - dia) / 2f, stroke)
                drawArc(
                    Color(0xFF2A2B31), 180f, 180f, false, topLeft, Size(dia, dia),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                drawArc(
                    zoneColor, 180f, 180f * fraction.coerceIn(0f, 1f), false, topLeft, Size(dia, dia),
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
        Text(label, fontSize = (valueSp / 2).coerceAtLeast(10).sp, fontWeight = FontWeight.SemiBold)
        Text(unit, fontSize = (valueSp / 3).coerceAtLeast(9).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SportScreen(sample: LiveSample?, landscape: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BigArc(
                label = "RPM",
                value = sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
                unit = "obr/min",
                fraction = sample?.let { GaugeMath.rpmFraction(it.rpm) } ?: 0f,
                zoneColor = sample?.let { rpmZoneColor(GaugeMath.rpmFraction(it.rpm)) } ?: Color(0xFF3A3B42),
                sizeDp = if (landscape) 200 else 240,
                valueSp = if (landscape) 30 else 38,
            )
            BigArc(
                label = L10n.tr("Prędkość"),
                value = sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                unit = "km/h",
                fraction = sample?.let { GaugeMath.speedFraction(it.speed) } ?: 0f,
                zoneColor = METRIC_COLOR,
                sizeDp = if (landscape) 200 else 240,
                valueSp = if (landscape) 30 else 38,
            )
        }
        Spacer(Modifier.height(12.dp))
        SecondaryStrip(sample, landscape)
    }
}

@Composable
private fun DigitalScreen(sample: LiveSample?, landscape: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("RPM", fontSize = if (landscape) 13.sp else 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
            fontSize = if (landscape) 72.sp else 96.sp,
            fontWeight = FontWeight.Bold,
            color = if (sample != null) rpmZoneColor(GaugeMath.rpmFraction(sample.rpm)) else Color(0xFF3A3B42),
            softWrap = false,
        )
        Text("obr/min", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(L10n.tr("Prędkość"), fontSize = if (landscape) 13.sp else 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
            fontSize = if (landscape) 72.sp else 96.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            softWrap = false,
        )
        Text("km/h", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        SecondaryStrip(sample, landscape)
    }
}

@Composable
private fun BarsScreen(sample: LiveSample?, landscape: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (landscape) 12.dp else 18.dp),
    ) {
        BigBar("RPM", sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—", "obr/min",
            sample?.let { GaugeMath.rpmFraction(it.rpm) } ?: 0f,
            sample?.let { rpmZoneColor(GaugeMath.rpmFraction(it.rpm)) } ?: Color(0xFF3A3B42), landscape)
        BigBar(L10n.tr("Prędkość"), sample?.let { GaugeMath.speedText(it.speed) } ?: "—", "km/h",
            sample?.let { GaugeMath.speedFraction(it.speed) } ?: 0f, METRIC_COLOR, landscape)
        BigBar("TPS", sample?.let { "%.0f %%".format(it.tps) } ?: "—", "",
            ((sample?.tps ?: 0.0) / 100.0).toFloat(), Color(0xFFFF9F0A), landscape)
        BigBar("MAP", sample?.let { "${it.map}" } ?: "—", "mBar",
            ((sample?.map ?: 0) / 1000f), Color(0xFF30D158), landscape)
        Spacer(Modifier.height(4.dp))
        SecondaryStrip(sample, landscape)
    }
}

@Composable
private fun BigBar(label: String, value: String, unit: String, fraction: Float, color: Color,
                   landscape: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = if (landscape) 12.sp else 14.sp,
             color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp), maxLines = 1)
        Box(
            Modifier
                .weight(1f)
                .height(if (landscape) 20.dp else 26.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF22232A)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(color),
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, fontSize = if (landscape) 16.sp else 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (unit.isNotEmpty()) {
                Text(unit, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CompactScreen(sample: LiveSample?, landscape: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BigArc(
            label = "RPM",
            value = sample?.let { GaugeMath.rpmText(it.rpm) } ?: "—",
            unit = "obr/min",
            fraction = sample?.let { GaugeMath.rpmFraction(it.rpm) } ?: 0f,
            zoneColor = sample?.let { rpmZoneColor(GaugeMath.rpmFraction(it.rpm)) } ?: Color(0xFF3A3B42),
            sizeDp = if (landscape) 150 else 190,
            valueSp = if (landscape) 22 else 28,
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        ) {
            Text(
                sample?.let { GaugeMath.speedText(it.speed) } ?: "—",
                fontSize = if (landscape) 56.sp else 72.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                softWrap = false,
            )
            Text("km/h", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MiniBar((((sample?.ect ?: 0.0) - 20.0) / 100.0).toFloat(), Color(0xFFFF9F0A))
            MiniBar(((sample?.fuel ?: 0.0) / 20.0).toFloat(), Color(0xFF30D158))
        }
    }
}

/** Small always-on strip: ECT, TPS, MAP, battery and fuel consumption. */
@Composable
private fun SecondaryStrip(sample: LiveSample?, landscape: Boolean) {
    val cells = listOf(
        "ECT" to (sample?.let { "%.0f °C".format(it.ect) } ?: "—"),
        "TPS" to (sample?.let { "%.0f %%".format(it.tps) } ?: "—"),
        "MAP" to (sample?.let { "${it.map} mBar" } ?: "—"),
        L10n.tr("Akumulator") to (sample?.let { "%.1f V".format(it.bat) } ?: "—"),
        L10n.tr("Spalanie") to (sample?.let { fuelDisplay(it.fuel, it.speed) } ?: "—"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
        cells.chunked(if (landscape) 5 else 2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (name, value) ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF14161C))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, fontSize = if (landscape) 9.sp else 11.sp,
                             color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text(value, fontSize = if (landscape) 11.sp else 13.sp,
                             fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                    }
                }
                repeat(if (landscape) 0 else 2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
