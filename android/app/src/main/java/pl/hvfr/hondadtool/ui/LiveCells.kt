package pl.hvfr.hondadtool.ui

/**
 * Configuration of which live values are shown in the Live tab (max 8).
 * Pure data/logic — no Android or Compose dependencies, so it is unit-testable.
 */
object LiveCells {
    /** Maximum number of selectable live values shown at once. */
    const val MAX = 8

    /** Canonical display order of all selectable values (key = pref key). */
    val ORDER = listOf("rpm", "speed", "tps", "map", "inj", "ign", "ect", "iat", "bat", "fuel")

    /** Default selection shown before the user customises it (8 values). */
    val DEFAULT = setOf("rpm", "speed", "tps", "map", "inj", "ign", "ect", "fuel")

    /** Human-readable label for a value key (Polish keys are translated via L10n at call sites). */
    fun label(key: String): String = when (key) {
        "rpm" -> "RPM"
        "speed" -> "Prędkość"
        "tps" -> "TPS"
        "map" -> "MAP"
        "inj" -> "Wtrysk"
        "ign" -> "Zapłon"
        "ect" -> "ECT"
        "iat" -> "IAT"
        "bat" -> "Akumulator"
        "fuel" -> "Spalanie"
        else -> key
    }

    /**
     * Enabled keys in canonical display order, capped at [MAX]; unknown keys
     * are dropped. Never returns more than [MAX] entries.
     */
    fun enabled(selected: Set<String>?): List<String> {
        val s = selected ?: emptySet()
        return ORDER.filter { it in s }.take(MAX)
    }

    /** Toggles [key]: removes it, adds it if under [MAX], otherwise returns the selection unchanged. */
    fun toggle(selected: Set<String>, key: String): Set<String> {
        if (key !in ORDER) return selected
        return if (key in selected) selected - key
        else if (selected.size >= MAX) selected
        else selected + key
    }
}
