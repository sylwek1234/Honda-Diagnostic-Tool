package pl.hvfr.hondadtool.ui

/**
 * Fixed digit-wheel layout for speed/RPM readouts (pure JVM — testable).
 *
 * Numbers are right-aligned in a fixed number of equal cells, like the wheels
 * of a mechanical odometer: the ones (and tens) digit stays at the same place
 * on screen whether the bike goes 9, 42 or 142 km/h — only the leading cells
 * of the reserved field stay empty instead of the whole number sliding left
 * and right when the value changes width.
 */
object DigitCells {
    /** Cell pitch as a fraction of the font size (fits a digit plus a small gap). */
    const val CELL_EM = 0.64f

    /**
     * Split [text] into fixed-width cells ([slots] at minimum, right aligned).
     * `null` means an empty leading cell. A non-numeric placeholder ("—") is
     * centred in the field; a number longer than [slots] grows to the left
     * (extra cells) without moving its last digit.
     */
    fun cells(text: String, slots: Int): List<String?> {
        require(slots >= 1) { "slots must be >= 1" }
        val t = text.trim()
        if (t.isEmpty()) return List(slots) { null }
        if (!t.all { it.isDigit() }) {
            val out = MutableList<String?>(slots) { null }
            out[(slots - 1) / 2] = t
            return out
        }
        val digits = t.map { it.toString() }
        if (digits.size >= slots) return digits
        return List(slots - digits.size) { null } + digits
    }
}
