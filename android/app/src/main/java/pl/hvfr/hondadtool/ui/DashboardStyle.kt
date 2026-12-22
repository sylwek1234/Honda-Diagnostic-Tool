package pl.hvfr.hondadtool.ui

/**
 * Layout / graphic style of the Live tab (user selectable in Settings,
 * persisted as prefs "dashboard_style").
 *
 * Pure data/logic — no Android or Compose dependencies, so it is unit-testable.
 */
enum class DashboardStyle(
    val key: String,        // prefs "dashboard_style" value
    val label: String,      // Polish label (L10n key), English via L10n.tr
    val description: String // Polish one-line description (L10n key)
) {
    CLASSIC("classic", "Klasyczny", "Wiersze wartości + wykres — jak dotychczas."),
    BIG_NUMBERS("big_numbers", "Duże liczby", "Wielkie RPM i prędkość nad resztą wartości."),
    BARS("bars", "Paski", "RPM i prędkość jako poziome paski postępu."),
    ARCS("arcs", "Łuki", "Obrotomierz i prędkościomierz w formie łuków.");

    /** True for the styles that render the big RPM + speed gauges. */
    val isGauge: Boolean get() = this != CLASSIC

    companion object {
        val DEFAULT = CLASSIC

        /** Unknown or missing pref values fall back to [DEFAULT]. */
        fun fromKey(key: String?): DashboardStyle =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * Pure math for the gauge renderings (numbers, bars, arcs). Fractions are
 * always clamped to 0..1 so a bogus sample can never over/under-shoot the
 * drawing; texts are plain integers matching the chart axis precision.
 *
 * Ranges mirror the chart axes (LiveMetric.RPM.yMax = 12 000, SPEED 200 km/h).
 */
object GaugeMath {
    const val RPM_MAX = 12000f
    const val SPEED_MAX = 200f

    fun rpmFraction(rpm: Int): Float = (rpm / RPM_MAX).coerceIn(0f, 1f)
    fun speedFraction(speed: Int): Float = (speed / SPEED_MAX).coerceIn(0f, 1f)

    fun rpmText(rpm: Int): String = rpm.coerceAtLeast(0).toString()
    fun speedText(speed: Int): String = speed.coerceAtLeast(0).toString()
}
