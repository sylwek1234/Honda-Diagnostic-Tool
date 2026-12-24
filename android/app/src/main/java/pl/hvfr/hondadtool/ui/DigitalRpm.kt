package pl.hvfr.hondadtool.ui

/**
 * Anchors of the RPM colour scale (0..12000 obr/min, 960×440 SVG layout).
 *
 * The coloured bar/indicator changes smoothly (see [GaugeColors.rpmArgb]):
 * cyan at idle, green in between, **yellow around 5000 obr/min** ([YELLOW_RPM]),
 * orange in between, **red around 10000 obr/min** ([RED_RPM]) and dark red at
 * the 12000 redline. [stopFractions] are the same anchors as 0..1 positions
 * for the horizontal gradient brush of the "Cyfrowy" RPM bar.
 */
object DigitalRpm {
    const val MAX_RPM = 12000
    const val YELLOW_RPM = 5000
    const val RED_RPM = 10000

    fun fraction(rpm: Int): Float = (rpm.toFloat() / MAX_RPM).coerceIn(0f, 1f)

    /** Gradient stop fractions: 0 → cyan, 5000 → yellow, 10000 → red, 12000 → dark red. */
    val stopFractions: FloatArray = floatArrayOf(
        0f,
        fraction(YELLOW_RPM),
        fraction(RED_RPM),
        1f,
    )
}
