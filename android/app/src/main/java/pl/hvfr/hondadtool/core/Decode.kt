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
            // 38770-MGH (VFR1200X Crosstourer) live table, 26 B — layout
            // decoded 2026-12-26 from an 821-frame idle log (engine off +
            // running). The structure mirrors the VFR800F 0x10 with 7 extra
            // sensor bytes before the FF FF marker (tail shift = +7):
            //   [0-1]   RPM u16 (✅ idle 1400-2300 confirmed)
            //   [2]     throttle-sensor voltage (✅ 0.47 V closed, like VFR800F)
            //   [3]     throttle % (◐ ~7 % at idle — offset differs from VFR800F)
            //   [15]    MAP voltage raw (2.88 V = atmospheric, like VFR800F 0x94)
            //   [16]    MAP mbar / 10 (◐ 1000 mbar engine off = atmospheric,
            //           ~590 mbar cold fast idle)
            //   [17-18] FF FF unused (same as VFR800F [10-11])
            //   [19]    battery V ×10 (✅ 11.7 V engine off, 13.9-14.3 V running)
            //   [20]    SPEED km/h (✅ 2026-12-26 ride: 0 at stops, ramps to
            //           94 km/h in S mode; parked DCT creep reads ~15-19)
            //   [21-22] injector u16, ms = raw/65535*265.5 (✅ 2.4-4 ms idle)
            //   [23]    ignition deg = -64 + raw/255*127.5 (✅ 0° off, 13-30° idle)
            //   [11]    ECT sensor voltage, falls as the engine warms (◐)
            //   [12]    ECT °C + 40 (◐ 28→71 °C across the warm-up ride)
            //   [4]-[10], [13]-[14], [24]-[25] NOT decoded yet (raw recorded).
            val injRaw = (values[20] shl 8) or values[21]
            val injMs = injRaw / 0xFFFF.toDouble() * 265.5
            val rpmV = values[0].toDouble()
            return mapOf(
                "rpm" to rpmV,
                "tps_v" to round2(values[1] / 0xFF.toDouble() * 5.0),
                "throttle_pct" to round1((values[2] / 1.6).coerceIn(0.0, 100.0)),
                "map_mbar" to (values[15] * 10).toDouble(),
                "battery_v" to round2(values[18] / 10.0),
                "speed_kmh" to values[19].toDouble(),
                "injector_ms" to round2(injMs),
                "ignition_deg" to round1(-64 + values[22] / 0xFF.toDouble() * 127.5),
                "ect_c" to round1(values[11] - 40.0),
                "iat_c" to 0.0,
                "fuel_lh" to round2(rpmV * injMs * FUEL_K),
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
