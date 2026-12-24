package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.hvfr.hondadtool.L10n
import pl.hvfr.hondadtool.session.SampleRecord

/**
 * The "Kokpit" (dashboard) tab: only the "Cyfrowy" dashboard remains — the
 * other layouts (Sport, Tachometr, Paski, Kompakt) and the picker were removed
 * in 0.9.128. [CockpitStyle] is kept as pure data/logic for preferences/tests;
 * every saved or missing preference resolves to [CockpitStyle.DIGITAL].
 */
enum class CockpitStyle(
    val key: String,        // prefs "cockpit_style" value
    val label: String,      // Polish label (L10n key)
    val description: String // Polish description (L10n key)
) {
    DIGITAL("digital", "Cyfrowy", "Pasek RPM z gradientem, wielki prędkościomierz, bieg z ECU, dystans i średnie.");

    companion object {
        /** Dashboard shown by default: "Cyfrowy". */
        val DEFAULT = DIGITAL

        /** Known pref key → style; removed/unknown layouts return null. */
        fun fromKey(key: String?): CockpitStyle? =
            entries.firstOrNull { it.key == key }

        /** Saved pref value → style; any old/unknown value falls back to [DEFAULT] ("Cyfrowy"). */
        fun fromPref(key: String?): CockpitStyle = fromKey(key) ?: DEFAULT
    }
}

@Composable
fun CockpitTab(
    sample: LiveSample?,
    sessionSamples: List<SampleRecord>,
    landscape: Boolean,
    modifier: Modifier = Modifier,
    statsKey: Any? = null,
    resets: TripResets = TripResets.NONE,
    onReset: (TripCounter) -> Unit = {},
) {
    Box(modifier.fillMaxSize().background(Color.Black)) {
        DigitalScreen(
            sample = sample,
            sessionSamples = sessionSamples,
            landscape = landscape,
            statsKey = statsKey,
            resets = resets,
            onReset = onReset,
            modifier = Modifier.align(Alignment.Center),
        )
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
