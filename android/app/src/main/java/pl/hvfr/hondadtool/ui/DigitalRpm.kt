package pl.hvfr.hondadtool.ui

/**
 * Thresholds of the "Cyfrowy" RPM bar (0..12000 obr/min, 960×440 SVG layout).
 *
 * The fill is cyan up to [COLOR_FROM_RPM] (5000 obr/min) and starts shifting
 * towards yellow right after it, so the rider already sees the colour change
 * from 5 thousand rpm up (not only close to the red zone).
 */
object DigitalRpm {
    const val MAX_RPM = 12000
    const val COLOR_FROM_RPM = 5000

    fun fraction(rpm: Int): Float = (rpm.toFloat() / MAX_RPM).coerceIn(0f, 1f)

    /**
     * Gradient stop fractions for the bar brush:
     * 0 → CYAN, [COLOR_FROM_RPM] → CYAN, 0.60 (~7200) → YELLOW,
     * 0.85 (~10200) → ORANGE_RED, 1.0 (12000) → DARK_RED.
     */
    val stopFractions: FloatArray = floatArrayOf(
        0f,
        fraction(COLOR_FROM_RPM),
        0.60f,
        0.85f,
        1f,
    )
}
