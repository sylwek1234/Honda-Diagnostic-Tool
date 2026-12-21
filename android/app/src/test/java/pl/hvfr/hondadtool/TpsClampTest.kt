package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.hvfr.hondadtool.core.Decode
import pl.hvfr.hondadtool.session.RideSummaryCalc
import pl.hvfr.hondadtool.session.SampleRecord
import pl.hvfr.hondadtool.session.SessionCodec
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** TPS is physically 0..100 %: live decoding, saved sessions and summary all clamp it. */
class TpsClampTest {
    private fun livePayload(throttleRaw: Int): ByteArray {
        // Table 0x10 (17 bytes): RPM u16, 12x u8 (values[1..12]), injector u16, ignition u8.
        val p = ByteArray(17)
        p[0] = 0x23; p[1] = 0x28                 // RPM 9000
        p[2] = 0x9D.toByte()                     // TPS voltage raw
        p[3] = throttleRaw.toByte()              // TPS percentage raw (nominal 0..160)
        p[4] = 0x78; p[5] = 120                  // ECT
        p[6] = 0x40; p[7] = 60                   // IAT
        p[8] = 0x60; p[9] = 90                   // MAP
        p[12] = 138.toByte()                     // battery 13.8 V
        p[13] = 100                              // speed 100 km/h
        return p
    }

    @Test
    fun `live decode clamps TPS above 100 percent`() {
        // Real wide-open raw value from the VFR800F log: 164 / 1.6 = 102.5 %
        assertEquals(100.0, Decode.decodeLive(0x10, livePayload(164))["throttle_pct"]!!, 1e-9)
        assertEquals(100.0, Decode.decodeLive(0x10, livePayload(160))["throttle_pct"]!!, 1e-9)
        assertEquals(50.0, Decode.decodeLive(0x10, livePayload(80))["throttle_pct"]!!, 1e-9)
        assertEquals(0.0, Decode.decodeLive(0x10, livePayload(0))["throttle_pct"]!!, 1e-9)
    }

    @Test
    fun `saved session decode clamps legacy TPS above 100 percent`() {
        // Old .hvfr written by 0.9.96 stores the raw decoded 102.5 in samples.json.
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(
                "meta.json",
                """{"format":"hvfr-session","format_version":1,"source_session_id":1,"started":"2026-12-20 12:55:04","ended":"2026-12-20 13:10:26","label":"USB","ecm_id_hex":"","samples":1,"dtc_events":0}""",
            )
            put(
                "samples.json",
                """[{"ts":1797768285.071,"rpm":10357,"ect_c":80,"throttle_pct":102.5,"map_mbar":900,"battery_v":13.8,"speed_kmh":178,"injector_ms":5,"ignition_deg":10,"iat_c":20,"fuel_lh":8}]""",
            )
            put("dtc_events.json", "[]")
            put("raw_tables.json", "[]")
        }
        val session = SessionCodec.decode(out.toByteArray())
        assertEquals(1, session.samples.size)
        assertEquals(100.0, session.samples[0].tps, 1e-9)

        // Encoding a caller-built sample above 100 also stores the clamped value.
        val encoded = SessionCodec.encode(
            session.copy(samples = listOf(session.samples[0].copy(tps = 102.5))),
            "0.9.106",
            "fixed",
        )
        assertEquals(100.0, SessionCodec.decode(encoded).samples[0].tps, 1e-9)
    }

    @Test
    fun `ride summary never reports TPS above 100 percent`() {
        fun rec(ts: Double, tps: Double) = SampleRecord(
            ts = ts, rpm = 3000, ect = 80.0, tps = tps, map = 400, bat = 13.8,
            speed = 50, inj = 2.5, ign = 20.0, iat = 25.0, fuel = 2.0,
        )
        val s = RideSummaryCalc.compute(listOf(rec(0.0, 102.5), rec(1.0, 50.0)))
        assertEquals(100.0, s.maxTps, 1e-9)
        assertEquals(75.0, s.avgTps, 1e-9)
    }
}
