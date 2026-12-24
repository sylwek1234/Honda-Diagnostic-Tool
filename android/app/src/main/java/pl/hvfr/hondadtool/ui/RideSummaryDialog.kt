package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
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
 * dashboard. The same values as the session-history summary — **all of them**
 * as a compact 2-column grid of tiles that fits on one screen (no scrolling):
 * speed avg/max, RPM avg/max with the maximum acceleration right below,
 * then fuel, TPS, distance and ride time. Dashboard styling: dark gradient
 * card, cyan title, gray labels, light values, gear-box-like tiles.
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
            modifier = Modifier.fillMaxWidth(0.92f),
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
                        .padding(horizontal = 16.dp, vertical = 10.dp),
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
                        // row 1 — speed | RPM
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SummaryTile(
                                L10n.tr("Prędkość"),
                                listOf(
                                    L10n.tr("ŚR.") to "%.1f km/h".format(s.avgSpeedKmh),
                                    L10n.tr("MAKS.") to "${s.maxSpeedKmh} km/h",
                                ),
                                Modifier.weight(1f),
                            )
                            SummaryTile(
                                "RPM",
                                listOf(
                                    L10n.tr("ŚR.") to "%.0f $rpmUnit".format(s.avgRpm),
                                    L10n.tr("MAKS.") to "${s.maxRpm} $rpmUnit",
                                ),
                                Modifier.weight(1f),
                            )
                        }
                        // row 2 — fuel | acceleration (right below the RPM tile)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SummaryTile(
                                L10n.tr("Spalanie"),
                                listOf(
                                    L10n.tr("ŚR.") to (s.avgFuelL100?.let { "%.1f L/100 km".format(it) }
                                        ?: "%.1f L/h".format(s.avgFuelLh)),
                                    L10n.tr("MAKS.") to (s.maxFuelL100?.let { "%.1f L/100 km".format(it) }
                                        ?: "%.1f L/h".format(s.maxFuelLh)),
                                ),
                                Modifier.weight(1f),
                            )
                            SummaryTile(
                                L10n.tr("Przyspieszenie"),
                                listOf(
                                    L10n.tr("MAKS.") to "%.2f m/s²".format(s.maxAccelMs2),
                                ),
                                Modifier.weight(1f),
                            )
                        }
                        // row 3 — TPS | distance
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SummaryTile(
                                "TPS",
                                listOf(
                                    L10n.tr("ŚR.") to "%.1f %%".format(s.avgTps),
                                    L10n.tr("MAKS.") to "%.1f %%".format(s.maxTps),
                                ),
                                Modifier.weight(1f),
                            )
                            SummaryTile(
                                L10n.tr("DYSTANS"),
                                listOf(L10n.tr("RAZEM") to "%.2f km".format(s.distanceKm)),
                                Modifier.weight(1f),
                            )
                        }
                        // row 4 — ride time
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SummaryTile(
                                L10n.tr("Czas przejazdu"),
                                listOf("" to formatRideDuration(s.durationSec)),
                                Modifier.weight(1f),
                            )
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * One summary tile: gray label on top, then sub-label (ŚR./MAKS.) + light
 * bold value per line — the gear-box look (dark fill, subtle stroke).
 */
@Composable
private fun SummaryTile(
    label: String,
    values: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GBOX_BG)
            .border(1.dp, GBOX_STROKE, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = LABEL_GRAY,
        )
        values.forEach { (sub, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sub, fontSize = 10.sp, color = LABEL_GRAY)
                Text(
                    value,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = VALUE_LIGHT,
                )
            }
        }
    }
}
