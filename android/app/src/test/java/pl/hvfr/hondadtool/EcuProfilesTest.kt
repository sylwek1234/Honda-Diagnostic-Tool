package pl.hvfr.hondadtool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.hvfr.hondadtool.core.EcuProfiles

/** ECU profile selection: calibration-ID detection, menu override, fallbacks. */
class EcuProfilesTest {
    @Test
    fun `calibration id is read from the first five bytes of ecm id`() {
        // real scans: VFR800F 0x00 = 01 01 7A 01 03 ..., VFR1200X = 08 01 7D 01 01 ...
        assertEquals(
            "01017A0103",
            EcuProfiles.calIdOf(byteArrayOf(0x01, 0x01, 0x7A, 0x01, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00)),
        )
        assertEquals(
            "08017D0101",
            EcuProfiles.calIdOf(byteArrayOf(0x08, 0x01, 0x7D, 0x01, 0x01, 0x01, 0x00, 0x00, 0x00, 0x00)),
        )
        assertNull(EcuProfiles.calIdOf(byteArrayOf(0x01, 0x01, 0x7A)))
        assertNull(EcuProfiles.calIdOf(ByteArray(0)))
        assertNull(EcuProfiles.calIdOf(null))
    }

    @Test
    fun `profiles are detected by calibration id`() {
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.detectByCalId("01017A0103"))
        assertEquals(EcuProfiles.VFR1200X, EcuProfiles.detectByCalId("08017D0101"))
        assertEquals(EcuProfiles.VFR1200X, EcuProfiles.detectByCalId("08017D0301"))
        assertNull(EcuProfiles.detectByCalId("0102 320F 01".replace(" ", ""))) // K25 901 calid — not yet a profile
        assertNull(EcuProfiles.detectByCalId(null))
        assertNull(EcuProfiles.detectByCalId(""))
    }

    @Test
    fun `unknown calibration id is refined by the detected live table`() {
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.refineByTable(0x10))
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.refineByTable(0x11))
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.refineByTable(0x13))
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.refineByTable(0x17))
        assertEquals(EcuProfiles.VFR1200X, EcuProfiles.refineByTable(0x16))
        assertEquals(EcuProfiles.VFR1200X, EcuProfiles.refineByTable(0x66))
        assertNull(EcuProfiles.refineByTable(null))
        assertNull(EcuProfiles.refineByTable(0x20))
    }

    @Test
    fun `menu override resolves by id and unknown ids mean auto`() {
        assertEquals(EcuProfiles.VFR800F, EcuProfiles.byIdOrNull("vfr800f"))
        assertEquals(EcuProfiles.VFR1200X, EcuProfiles.byIdOrNull("vfr1200x"))
        assertNull(EcuProfiles.byIdOrNull(EcuProfiles.AUTO))
        assertNull(EcuProfiles.byIdOrNull(null))
        assertEquals(EcuProfiles.VT1300CT, EcuProfiles.detectByCalId("01007B0402"))   // VT1300CT scan 26.12
        assertNull(EcuProfiles.byIdOrNull("cb500x"))
        // every listed profile is user-selectable and has a unique id
        assertEquals(EcuProfiles.KNOWN.size, EcuProfiles.KNOWN.map { it.id }.distinct().size)
        assertTrue(EcuProfiles.KNOWN.isNotEmpty())
    }

    @Test
    fun `profile live candidates end with the generic probe fallback`() {
        // VFR800F candidates keep the original probe order (0x10-family first)
        assertEquals(listOf(0x11, 0x17, 0x13, 0x10), EcuProfiles.VFR800F.liveCandidates)
        // VFR1200X probes only its own tables
        assertEquals(listOf(0x16, 0x66), EcuProfiles.VFR1200X.liveCandidates)
    }
}