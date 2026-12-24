package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
 * dashboard. Trip-computer design: **one value per tile** (small gray label
 * above a large light number) in a 3-column grid — every parameter of the
 * session-history summary, nothing more (no medians/minimums), and no empty
 * tiles: the wide last row holds distance and ride time side by side.
 * Dashboard styling: dark gradient card, cyan title, gear-box-like tiles.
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
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
                        // row 1 — speed pair + average RPM
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryTile(L10n.tr("Prędkość średnia"), "%.1f km/h".format(s.avgSpeedKmh), Modifier.weight(1f))
                            SummaryTile(L10n.tr("Prędkość maksymalna"), "${s.maxSpeedKmh} km/h", Modifier.weight(1f))
                            SummaryTile(L10n.tr("RPM średnie"), "%.0f $rpmUnit".format(s.avgRpm), Modifier.weight(1f))
                        }
                        // row 2 — max RPM + fuel pair
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryTile(L10n.tr("RPM maksymalne"), "${s.maxRpm} $rpmUnit", Modifier.weight(1f))
                            SummaryTile(
                                L10n.tr("Średnie spalanie"),
                                s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                                    ?: "%.1f L/h".format(s.avgFuelLh),
                                Modifier.weight(1f),
                            )
                            SummaryTile(
                                L10n.tr("Spalanie maksymalne"),
                                s.maxFuelL100?.let { "%.1f L/100 km".format(it) }
                                    ?: "%.1f L/h".format(s.maxFuelLh),
                                Modifier.weight(1f),
                            )
                        }
                        // row 3 — TPS pair + maximum acceleration
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryTile(L10n.tr("TPS średnie"), "%.1f %%".format(s.avgTps), Modifier.weight(1f))
                            SummaryTile(L10n.tr("TPS maksymalne"), "%.1f %%".format(s.maxTps), Modifier.weight(1f))
                            SummaryTile(
                                L10n.tr("Przyspieszenie maksymalne"),
                                "%.2f m/s²".format(s.maxAccelMs2),
                                Modifier.weight(1f),
                            )
                        }
                        // row 4 — distance | ride time (fills the width, no empty cell)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SummaryTile(L10n.tr("Przejechany dystans"), "%.2f km".format(s.distanceKm), Modifier.weight(1f))
                            SummaryTile(L10n.tr("Czas przejazdu"), formatRideDuration(s.durationSec), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * One summary tile: small gray label above a large light value, centred —
 * the gear-box look (dark fill, subtle stroke).
 */
@Composable
private fun SummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(12.dp))
            .padding(horizontal = 4.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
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
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            color = VALUE_LIGHT,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
