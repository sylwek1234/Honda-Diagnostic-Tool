package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.formatRideDuration
import kotlin.math.abs

/**
 * Ride summary of the CURRENT session (live, or the replayed portion during
 * replay), opened from the lines icon in the bottom-right of the "Cyfrowy"
 * dashboard. **Full-screen** dialog in dashboard styling (dark gradient, cyan
 * title, gear-box-like tiles): row 1 — four paired tiles SPEED | RPM | TPS |
 * FUEL with the average over the maximum (unit in the tile header, values
 * big); row 2 — four single-value tiles: maximum acceleration, maximum
 * deceleration (always positive), distance and ride time. Tile content is
 * centred, labels are bright and legible.
 */
@Composable
fun RideSummaryDialog(summary: RideSummary?, onDismiss: () -> Unit) {
    if (summary == null) return
    val s = summary
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Transparent,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(0f to BG_TOP, 1f to BG_BOTTOM)),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // header: title left, close button right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.tr("Podsumowanie jazdy"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = CYAN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) {
                            Text(L10n.tr("Zamknij"), color = KMH_GRAY, fontSize = 14.sp)
                        }
                    }

                    if (s.sampleCount == 0) {
                        Text(
                            L10n.tr("Brak próbek w tej sesji."),
                            fontSize = 15.sp,
                            color = KMH_GRAY,
                        )
                    } else {
                        // row 1 — four paired tiles: average over maximum
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PairTile(
                                "${L10n.tr("Prędkość")} (km/h)",
                                avg = "%.1f".format(s.avgSpeedKmh),
                                max = "${s.maxSpeedKmh}",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            PairTile(
                                "RPM (${L10n.tr("obr/min")})",
                                avg = "%.0f".format(s.avgRpm),
                                max = "${s.maxRpm}",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            PairTile(
                                "TPS (%)",
                                avg = "%.1f".format(s.avgTps),
                                max = "%.1f".format(s.maxTps),
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            PairTile(
                                "${L10n.tr("Spalanie")} (${if (s.medianFuelL100 != null) "L/100" else "L/h"})",
                                avg = s.avgFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.avgFuelLh),
                                max = s.maxFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.maxFuelLh),
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        // row 2 — acceleration, deceleration (always positive),
                        // distance and ride time
                        val maxDecel = if (s.charts.accelMs2.min < 0) -s.charts.accelMs2.min else 0.0
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SingleTile(
                                L10n.tr("Przyspieszenie maksymalne"),
                                value = "%.2f".format(s.maxAccelMs2),
                                unit = "m/s²",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            SingleTile(
                                L10n.tr("Opóźnienie maksymalne"),
                                value = "%.2f".format(abs(maxDecel)),
                                unit = "m/s²",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            SingleTile(
                                L10n.tr("Przejechany dystans"),
                                value = "%.2f".format(s.distanceKm),
                                unit = "km",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            SingleTile(
                                L10n.tr("Czas przejazdu"),
                                value = formatRideDuration(s.durationSec),
                                unit = "",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A value line inside a paired tile: sub-label and number centred together. */
@Composable
private fun PairRow(sub: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(sub, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = LABEL_GRAY)
        Spacer(Modifier.padding(horizontal = 5.dp))
        Text(
            value,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = VALUE_LIGHT,
        )
    }
}

/**
 * A paired tile: bright header with the unit, then ŚR. (average) over
 * MAKS. (maximum), centred — the gear-box look (dark fill, subtle stroke).
 */
@Composable
private fun PairTile(
    header: String,
    avg: String,
    max: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            header,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = KMH_GRAY,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(8.dp))
        PairRow(L10n.tr("ŚR."), avg)
        Spacer(Modifier.height(8.dp))
        PairRow(L10n.tr("MAKS."), max)
    }
}

/**
 * A single-value tile: bright label above a large number with a small unit
 * (maximum acceleration / deceleration, distance, ride time).
 */
@Composable
private fun SingleTile(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = KMH_GRAY,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = VALUE_LIGHT)) {
                    append(value)
                }
                if (unit.isNotEmpty()) {
                    withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LABEL_GRAY)) {
                        append(" $unit")
                    }
                }
            },
            textAlign = TextAlign.Center,
        )
    }
}
