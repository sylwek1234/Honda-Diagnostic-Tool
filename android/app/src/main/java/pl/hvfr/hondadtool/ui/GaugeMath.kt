package pl.hvfr.hondadtool.ui

/**
 * Pure math for the gauge renderings (cockpit arcs, bars, numbers).
 * Fractions are always clamped to 0..1 so a bogus sample can never
 * over/under-shoot the drawing; texts are plain integers matching the
 * chart axis precision.
 *
 * Ranges mirror the chart axes (LiveMetric.RPM.yMax = 12 000, SPEED 200).
 */
object GaugeMath {
    const val RPM_MAX = 12000f
    const val SPEED_MAX = 200f

    fun rpmFraction(rpm: Int): Float = (rpm / RPM_MAX).coerceIn(0f, 1f)
    fun speedFraction(speed: Int): Float = (speed / SPEED_MAX).coerceIn(0f, 1f)

    fun rpmText(rpm: Int): String = rpm.coerceAtLeast(0).toString()
    fun speedText(speed: Int): String = speed.coerceAtLeast(0).toString()
    /** Dashboard speed: zero / no sample is shown as "0", never as a dash. */
    fun speedText(speed: Int?): String = speed?.let { speedText(it) } ?: "0"
}
