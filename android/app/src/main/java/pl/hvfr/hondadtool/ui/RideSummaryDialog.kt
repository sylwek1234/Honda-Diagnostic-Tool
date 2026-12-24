package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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

/**
 * Ride summary of the CURRENT session (live, or the replayed portion during
 * replay), opened from the lines icon in the bottom-right of the "Cyfrowy"
 * dashboard. Four columns of paired tiles — average over maximum, one under
 * the other: SPEED | RPM | TPS | FUEL (the unit lives in the tile header, so
 * the numbers can be big) — then maximum acceleration and maximum
 * deceleration side by side. Dashboard styling: dark gradient card, cyan
 * title, gear-box-like tiles.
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
            modifier = Modifier.fillMaxWidth(0.94f),
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to BG_TOP, 1f to BG_BOTTOM)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // header: title left, close button right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            L10n.tr("Podsumowanie jazdy"),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = CYAN,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismiss) {
                            Text(L10n.tr("Zamknij"), color = LABEL_GRAY, fontSize = 13.sp)
                        }
                    }

                    if (s.sampleCount == 0) {
                        Text(
                            L10n.tr("Brak próbek w tej sesji."),
                            fontSize = 14.sp,
                            color = LABEL_GRAY,
                        )
                    } else {
                        val rpmUnit = L10n.tr("obr/min")
                        val fuelUnit = if (s.medianFuelL100 != null) "L/100" else "L/h"
                        // row 1 — four paired columns: avg over max
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PairTile(
                                "${L10n.tr("Prędkość")} (km/h)",
                                avg = "%.1f".format(s.avgSpeedKmh),
                                max = "${s.maxSpeedKmh}",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            PairTile(
                                "RPM ($rpmUnit)",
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
                                "${L10n.tr("Spalanie")} ($fuelUnit)",
                                avg = s.avgFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.avgFuelLh),
                                max = s.maxFuelL100?.let { "%.1f".format(it) } ?: "%.1f".format(s.maxFuelLh),
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        // row 2 — maximum acceleration | maximum deceleration
                        val maxDecel = maxOf(0.0, -s.charts.accelMs2.min)
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SingleTile(
                                L10n.tr("Przyspieszenie maksymalne"),
                                value = "%.2f".format(s.maxAccelMs2),
                                unit = "m/s²",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            SingleTile(
                                L10n.tr("Opóźnienie maksymalne"),
                                value = "%.2f".format(maxDecel),
                                unit = "m/s²",
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A value line inside a tile: small sub-label left, big light number right. */
@Composable
private fun PairRow(sub: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(sub, fontSize = 9.sp, color = LABEL_GRAY)
        Text(
            value,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            color = VALUE_LIGHT,
        )
    }
}

/**
 * A paired tile: gray header with the unit, then ŚR. (average) over
 * MAKS. (maximum) — the gear-box look (dark fill, subtle stroke).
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
            .clip(RoundedCornerShape(12.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            header,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = LABEL_GRAY,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(4.dp))
        PairRow(L10n.tr("ŚR."), avg)
        Spacer(Modifier.height(3.dp))
        PairRow(L10n.tr("MAKS."), max)
    }
}

/**
 * A single-value tile: gray label above a large number with a small unit
 * (e.g. maximum acceleration / deceleration).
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
            .clip(RoundedCornerShape(12.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = LABEL_GRAY,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = VALUE_LIGHT)) {
                    append(value)
                }
                withStyle(SpanStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = LABEL_GRAY)) {
                    append(" $unit")
                }
            },
            textAlign = TextAlign.Center,
        )
    }
}
