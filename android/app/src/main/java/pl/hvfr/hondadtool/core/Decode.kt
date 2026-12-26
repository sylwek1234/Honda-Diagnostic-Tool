package pl.hvfr.hondadtool.core

/**
 * Decoders for Honda live-data tables (Keihin PEP/SPC family).
 * Port of core/protocol/decode.py (0x10 / 0x11 / O2; layouts mirror the
 * field-proven HondaECU reference, GPL-3.0).
 */
object Decode {
    // Live payload sizes (bytes on the bus)
    val LIVE_PAYLOAD_SIZES = mapOf(
        0x10 to 17, 0x11 to 20, 0x13 to 14, 0x17 to 19,
        // 38770-MGH (VFR1200X Crosstourer) live tables — 26 B, scan 2026-12-26
        0x16 to 26, 0x66 to 26,
    )

    // Fuel-flow calibration constant: L/h = RPM * PW_ms * K
    const val FUEL_K = 2.78e-4

    /** Unpack a live payload per its table layout (big-endian fields). */
    fun unpack(tableId: Int, payload: ByteArray): List<Long> {
        val values = mutableListOf<Long>()
        var i = 0
        fun u16(): Long {
            val v = ((payload[i].toLong() and 0xFF) shl 8) or (payload[i + 1].toLong() and 0xFF)
            i += 2
            return v
        }
        fun u8(): Long {
            val v = payload[i].toLong() and 0xFF
            i += 1
            return v
        }
        values.add(u16())                                   // [0] RPM
        repeat(12) { values.add(u8()) }                     // [1..12]
        when (tableId) {
            0x10 -> { values.add(u16()); values.add(u8()) } // [13] injector, [14] ignition
            0x11 -> { values.add(u16()); values.add(u8()); values.add(u8()); values.add(u16()) }
            0x13 -> { values.add(0xFFL); values.add(0xFFL) } // padded (2x 0xFF at idx 9)
            0x17 -> { values.add(u16()); values.add(u8()); values.add(u8()); values.add(u8()) }
            // 38770-MGH (VFR1200X): 26 B = RPM u16 + 24 raw bytes; full field
            // layout to be decoded from ride logs (raw payloads are recorded)
            0x16, 0x66 -> repeat(12) { values.add(u8()) }
        }
        return values
    }

    /** Convert raw values to a named map (indices match HondaECU). */
    fun conv(values: List<Long>, tableId: Int): Map<String, Double?> {
        if (tableId == 0x16 || tableId == 0x66) {
            // PROVISIONAL decode for 38770-MGH (VFR1200X Crosstourer, scan
            // 2026-12-26): byte[0-1] = RPM (0x0000 engine off), byte[2] =
            // throttle-sensor voltage (0x18 = 0.47 V, same as the VFR800F
            // closed-throttle value), byte[3] = throttle % candidate
            // (0x0B -> ~7 %). The remaining 22 bytes are NOT decoded yet —
            // they are recorded raw every cycle (raw_tables / comm log) and
            // will be mapped from a ride log (ECT/IAT/MAP/battery/speed...).
            return mapOf(
                "rpm" to values[0].toDouble(),
                "tps_v" to round2(values[1] / 0xFF.toDouble() * 5.0),
                "throttle_pct" to round1((values[2] / 1.6).coerceIn(0.0, 100.0)),
                "ect_c" to 0.0,
                "iat_c" to 0.0,
                "map_mbar" to 0.0,
                "battery_v" to 0.0,
                "speed_kmh" to 0.0,
                "injector_ms" to 0.0,
                "ignition_deg" to 0.0,
                "fuel_lh" to 0.0,
                "fuel_l100" to null,
            )
        }
        val out = mutableMapOf<String, Double?>(
            "rpm" to values[0].toDouble(),
            "tps_v" to round2(values[1] / 0xFF.toDouble() * 5.0),
            "throttle_pct" to round1((values[2] / 1.6).coerceIn(0.0, 100.0)),
            "ect_v" to round2(values[3] / 0xFF.toDouble() * 5.0),
            "ect_c" to round1(values[4] - 40.0),
            "iat_v" to round2(values[5] / 0xFF.toDouble() * 5.0),
            "iat_c" to round1(values[6] - 40.0),
            "map_v" to round2(values[7] / 0xFF.toDouble() * 5.0),
            "map_mbar" to (values[8] * 10).toDouble(),
            "battery_v" to round2(values[11] / 10.0),
            "speed_kmh" to values[12].toDouble(),
            "injector_ms" to round2(values[13] / 0xFFFF.toDouble() * 265.5),
            "ignition_deg" to round1(-64 + values[14] / 0xFF.toDouble() * 127.5),
        )
        val pwMs = values[13] / 0xFFFF.toDouble() * 265.5
        val fuelLh = values[0] * pwMs * FUEL_K
        out["fuel_lh"] = round2(fuelLh)
        val speed = values[12]
        out["fuel_l100"] = if (speed > 1) round2(fuelLh / speed * 100.0) else null
        if (tableId == 0x11) {
            out["iacv_pulse"] = values[15].toDouble()
            out["iacv_cmd"] = round3(values[16] / 0xFFFF.toDouble() * 8.0)
        }
        return out
    }

    fun decodeLive(tableId: Int, payload: ByteArray): Map<String, Double?> =
        conv(unpack(tableId, payload), tableId)

    /** O2 tables (3-byte payload): 0x20 = sensor #1, 0x21 = sensor #2. */
    fun decodeO2(tableId: Int, payload: ByteArray): Map<String, Double?> {
        val v0 = payload[0].toLong() and 0xFF
        val v1 = payload[1].toLong() and 0xFF
        val v2 = payload[2].toLong() and 0xFF
        return mapOf(
            "o2_v" to round2(v0 / 0xFF.toDouble() * 5.0),
            "stft" to round3((v1 / 0xFF.toDouble() - 0.5) * 200.0),
            "heater_v" to round2(v2 / 0xFF.toDouble() * 5.0),
        )
    }

    private fun round2(v: Double) = Math.round(v * 100.0) / 100.0
    private fun round1(v: Double) = Math.round(v * 10.0) / 10.0
    private fun round3(v: Double) = Math.round(v * 1000.0) / 1000.0
}
