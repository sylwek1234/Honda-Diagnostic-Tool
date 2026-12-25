package pl.hvfr.hondadtool.ui

import android.content.res.Configuration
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.RideSummary
import pl.hvfr.hondadtool.session.formatRideDuration

/**
 * Ride summary of the CURRENT session (live, or the replayed portion during
 * replay), opened from the lines icon in the bottom-right of the "Cyfrowy"
 * dashboard. **Full-screen** dialog in dashboard styling (dark gradient, cyan
 * title, gear-box-like tiles). Layout follows the orientation:
 *
 *  - portrait: 2 columns × 4 rows — SPEED | RPM, TPS | FUEL (average over
 *    maximum, one under the other), acceleration | deceleration (the
 *    deceleration keeps its minus sign), distance | ride time;
 *  - landscape: 4 columns × 2 rows — SPEED | RPM | TPS | FUEL, then
 *    acceleration | deceleration | distance | time.
 *
 * Fuel header uses the abbreviation ("SPAL."), so every tile keeps a
 * single-line header. Tile content is centred, labels bright and legible.
 */
@Composable
fun RideSummaryDialog(summary: RideSummary?, onDismiss: () -> Unit) {
    if (summary == null) return
    val s = summary
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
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
                        val speedHeader = "${L10n.tr("Prędkość")} km/h"
                        val rpmHeader = "RPM ${L10n.tr("obr/min")}"
                        val fuelHeader = "${L10n.tr("SPAL.")} ${if (s.medianFuelL100 != null) "L/100" else "L/h"}"
                        // maximum deceleration — shown WITH its minus sign
                        val maxDecel = minOf(s.charts.accelMs2.min, 0.0)
                        val accelTile: @Composable () -> Unit = {
                            SingleTile(
                                L10n.tr("Przyspieszenie maksymalne"),
                                value = "%.2f".format(s.maxAccelMs2),
                                unit = "m/s²",
                            )
                        }
                        val decelTile: @Composable () -> Unit = {
                            SingleTile(
                                L10n.tr("Opóźnienie maksymalne"),
                                value = "%.2f".format(maxDecel),
                                unit = "m/s²",
                            )
                        }
                        val distanceTile: @Composable () -> Unit = {
                            SingleTile(
                                L10n.tr("Przejechany dystans"),
                                value = "%.2f".format(s.distanceKm),
                                unit = "km",
                            )
                        }
                        val timeTile: @Composable () -> Unit = {
                            SingleTile(
                                L10n.tr("Czas przejazdu"),
                                value = formatRideDuration(s.durationSec),
                                unit = "",
                            )
                        }

                        if (landscape) {
                            // 4 columns × 2 rows
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PairTile(speedHeader, avg = "%.1f".format(s.avgSpeedKmh), max = "${s.maxSpeedKmh}", modifier = Modifier.weight(1f).fillMaxHeight())
                                PairTile(rpmHeader, avg = "%.0f".format(s.avgRpm), max = "${s.maxRpm}", modifier = Modifier.weight(1f).fillMaxHeight())
                                PairTile("TPS %", avg = "%.1f".format(s.avgTps), max = "%.1f".format(s.maxTps), modifier = Modifier.weight(1f).fillMaxHeight())
                                PairTile(fuelHeader, avg = s.avgFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.avgFuelLh), max = s.maxFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.maxFuelLh), modifier = Modifier.weight(1f).fillMaxHeight())
                            }
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f).fillMaxHeight()) { accelTile() }
                                Box(Modifier.weight(1f).fillMaxHeight()) { decelTile() }
                                Box(Modifier.weight(1f).fillMaxHeight()) { distanceTile() }
                                Box(Modifier.weight(1f).fillMaxHeight()) { timeTile() }
                            }
                        } else {
                            // portrait: 2 columns × 4 rows (wider tiles)
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PairTile(speedHeader, avg = "%.1f".format(s.avgSpeedKmh), max = "${s.maxSpeedKmh}", modifier = Modifier.weight(1f).fillMaxHeight())
                                PairTile(rpmHeader, avg = "%.0f".format(s.avgRpm), max = "${s.maxRpm}", modifier = Modifier.weight(1f).fillMaxHeight())
                            }
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PairTile("TPS %", avg = "%.1f".format(s.avgTps), max = "%.1f".format(s.maxTps), modifier = Modifier.weight(1f).fillMaxHeight())
                                PairTile(fuelHeader, avg = s.avgFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.avgFuelLh), max = s.maxFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.maxFuelLh), modifier = Modifier.weight(1f).fillMaxHeight())
                            }
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f).fillMaxHeight()) { accelTile() }
                                Box(Modifier.weight(1f).fillMaxHeight()) { decelTile() }
                            }
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f).fillMaxHeight()) { distanceTile() }
                                Box(Modifier.weight(1f).fillMaxHeight()) { timeTile() }
                            }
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
 * A paired tile: bright single-line header with the unit, then ŚR. (average)
 * over MAKS. (maximum), centred — the gear-box look (dark fill, stroke).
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            // two-line label (metric name over qualifier) reads better in
            // landscape where the tiles get wide
            label.replace(" ", "\n"),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = KMH_GRAY,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = VALUE_LIGHT)) {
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
