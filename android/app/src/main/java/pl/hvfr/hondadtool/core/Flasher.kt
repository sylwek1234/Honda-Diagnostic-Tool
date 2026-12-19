package pl.hvfr.hondadtool.core

import pl.hvfr.hondadtool.session.AppLogger
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream

/**
 * ROM-level operations on top of an initialised HondaECU session.
 * Direct Kotlin port of core/flash.py (read_flash, write_flash, validate_rom_checksum).
 */
object Flasher {
    val FLASH_READ_TYPE = byteArrayOf(0x82.toByte(), 0x82.toByte(), 0x00.toByte())

    /** Alternative flash-read command type — the Windows garage capture notes
     *  working reads as "92 92" (0x82 | 0x10) on this ECU family. */
    val FLASH_READ_TYPE_ALT = byteArrayOf(0x92.toByte(), 0x92.toByte(), 0x00.toByte())

    val SECURITY_TYPE = byteArrayOf(0x27.toByte())
    val SECURITY_KEYS = listOf(
        byteArrayOf(0xE0.toByte()) + "HelloHo".toByteArray(Charsets.US_ASCII),
        byteArrayOf(0xE0.toByte()) + "wAreYou".toByteArray(Charsets.US_ASCII),
    )

    val WRITE_INIT_TYPE = byteArrayOf(0x7D.toByte())
    val RECOVER_INIT_TYPE = byteArrayOf(0x7B.toByte())
    val WRITE_TYPE = byteArrayOf(0x7E.toByte())

    val CHECKSUM_ADDRESSES = mapOf(256 to 0x3FFF8, 512 to 0x7FFF8, 1024 to 0xFFFF8)
    const val MIN_FLASH_VOLTAGE = 12.5

    data class ChecksumResult(val stored: Int, val computed: Int, val ok: Boolean)

    data class ReadReport(
        val path: String,
        val bytesRead: Int,
        val totalBytes: Int,
        val seconds: Double,
        val aborted: Boolean,
        val checksum: ChecksumResult?,
    )

    data class WriteReport(
        val blocksWritten: Int,
        val seconds: Double,
        val checksumFixed: Boolean,
    )

    /** Return (stored, computed, stored == computed) for a full ROM image. */
    fun validateRomChecksum(data: ByteArray, checksumAddress: Int): ChecksumResult {
        if (checksumAddress !in data.indices) {
            return ChecksumResult(0, 0, false)
        }
        val stored = data[checksumAddress].toInt() and 0xFF
        val withoutChecksum = ByteArray(data.size - 1)
        System.arraycopy(data, 0, withoutChecksum, 0, checksumAddress)
        System.arraycopy(data, checksumAddress + 1, withoutChecksum, checksumAddress, data.size - checksumAddress - 1)
        val computed = Frames.checksumHonda(withoutChecksum)
        return ChecksumResult(stored, computed, stored == computed)
    }

    /** Discard-into-log: read whatever the ECU/cable still sends for [ms]
     *  and return it — the raw bytes tell us if the ECU answered at all. */
    private fun logRawDrain(ecu: HondaEcu, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val deadline = System.currentTimeMillis() + 900
        while (System.currentTimeMillis() < deadline) {
            val b = ecu.link.transport.read(64, 40)
            if (b.isNotEmpty()) out.write(b)
        }
        val bytes = out.toByteArray()
        if (bytes.isNotEmpty()) {
            AppLogger.log("ROM_RAW", "[$label] surowe bajty: ${Frames.hexdump(bytes)}")
        } else {
            AppLogger.log("ROM_RAW", "[$label] ECU/cable milczy (0 bajtów)")
        }
        return bytes
    }

    /** Unlock flash reading with the well-known Keihin diagnostic key. */
    fun securityAccess(ecu: HondaEcu): Boolean {
        var ok = true
        for (key in SECURITY_KEYS) {
            try {
                val r = ecu.link.sendRequest(SECURITY_TYPE, key, retriesOverride = 1, timeoutOverrideMs = 600)
                val ascii = r.rdata.map { b ->
                    if (b in 0x20..0x7E) b.toInt().toChar() else '·'
                }.joinToString("")
                AppLogger.log("SEC", "Odpowiedź ECU na klucz: ${Frames.hexdump(r.raw)} (ASCII: \"$ascii\")")
            } catch (_: Exception) {
                ok = false
                AppLogger.log("SEC_ERR", "Brak odpowiedzi na klucz security (ECU milczy)")
            }
        }
        return ok
    }

    /**
     * Guided ignition cycle (exact port of Windows worker._security_power_cycle).
     * If security access in the ongoing session fails, this guides the user to
     * turn key OFF, then ON, and catches the ECU boot window to unlock flash read.
     */
    fun securityPowerCycle(
        ecu: HondaEcu,
        onInstruction: (String) -> Unit,
        isCancelled: () -> Boolean,
    ): Boolean {
        onInstruction("[OFF] 🔑 KROK 1 z 3: TERAZ WYŁĄCZ ZAPŁON (kluczyk OFF)")
        var silent = 0
        var sawSilence = false
        var lastNudge = System.currentTimeMillis()
        val offDeadline = System.currentTimeMillis() + 25000
        while (System.currentTimeMillis() < offDeadline) {
            if (isCancelled()) return false
            val woke = try { ecu.wakeAndInit(attempts = 1) } catch (_: Exception) { false }
            if (woke) {
                if (sawSilence) {
                    // ECU just powered back up after going quiet = BOOT WINDOW:
                    // send the security password RIGHT NOW
                    onInstruction("[ON] ⚡ KROK 2 z 3: ECU wykryty po wyłączeniu — wysyłam hasło security!")
                    val ok = securityAccess(ecu)
                    if (ok) {
                        onInstruction("[DONE] 🔓 KROK 3 z 3: ODBLOKOWANO — hasło przyjęte, zaczynam odczyt ROM...")
                        return true
                    }
                    onInstruction("[FAIL] ECU odpowiedziało, ale hasło odrzucone — spróbuj ponownie (kluczyk OFF/ON).")
                    return false
                }
                silent = 0
            } else {
                silent++
                if (silent >= 2) sawSilence = true // ECU went quiet (zapłon OFF)
                if (silent >= 3) {
                    // fully powered down -> switch to the ON phase
                    onInstruction("[ON] ⚡ KROK 2 z 3: TERAZ WŁĄCZ ZAPŁON (kluczyk ON) — nie klikaj niczego!")
                    Thread.sleep(1000)
                    val onDeadline = System.currentTimeMillis() + 30000
                    while (System.currentTimeMillis() < onDeadline) {
                        if (isCancelled()) return false
                        val wokeOn = try { ecu.wakeAndInit(attempts = 1) } catch (_: Exception) { false }
                        if (wokeOn) {
                            val ok = securityAccess(ecu)
                            if (ok) {
                                onInstruction("[DONE] 🔓 KROK 3 z 3: ODBLOKOWANO — hasło przyjęte, zaczynam odczyt ROM...")
                                return true
                            }
                            onInstruction("[FAIL] ECU odpowiedziało, ale hasło odrzucone — spróbuj ponownie (kluczyk OFF/ON).")
                            return false
                        }
                        Thread.sleep(300)
                    }
                    onInstruction("[FAIL] Przekroczono limit czasu na włączenie zapłonu (30 s).")
                    return false
                }
            }
            if (silent == 0 && System.currentTimeMillis() - lastNudge > 8000) {
                lastNudge = System.currentTimeMillis()
                onInstruction("[OFF] Wciąż czekam na wyłączenie zapłonu (kluczyk OFF)...")
            }
            Thread.sleep(300)
        }

        onInstruction("[FAIL] Nie wykryto wyłączenia zapłonu (ECU nadal odpowiada). Spróbuj ponownie.")
        return false
    }

    /**
     * Dump the ECU ROM to `outFile`.
     * [onProgress]: (doneBytes, totalBytes, percent, etaSeconds) -> Boolean (return true to abort).
     */
    fun readFlash(
        ecu: HondaEcu,
        outFile: File,
        romSizeKb: Int = 512,
        chunk: Int = 8,
        retries: Int = 3,
        startOffset: Int = 0,
        withSecurity: Boolean = true,
        onInstruction: ((String) -> Unit)? = null,
        onProgress: ((Int, Int, Int, Int) -> Boolean)? = null,
        isCancelled: () -> Boolean = { false },
    ): ReadReport {
        val romSize = romSizeKb * 1024
        val checksumAddress = CHECKSUM_ADDRESSES[romSizeKb] ?: (romSize - 8)
        ecu.ensureAwake()

        var secOk = false
        if (withSecurity) {
            // show the key-cycle step IMMEDIATELY — the Keihin ECU accepts the
            // password only in the boot window, so the user must start the
            // key cycle right away (the in-session attempts below just fail fast)
            onInstruction?.invoke("[OFF] 🔑 KROK 1 z 3: TERAZ WYŁĄCZ ZAPŁON (kluczyk OFF) i czekaj...")
            secOk = securityAccess(ecu)
            if (!secOk) {
                if (ecu.wakeAndInit()) {
                    secOk = securityAccess(ecu)
                }
            }
            if (!secOk && onInstruction != null) {
                secOk = securityPowerCycle(
                    ecu = ecu,
                    onInstruction = onInstruction,
                    isCancelled = isCancelled,
                )
            }
            if (!secOk) {
                // never read without security — it only wastes ~7 s and confuses
                // the user; the caller retries the whole procedure instead
                throw IllegalStateException(
                    "[FAIL] Nie udało się odblokować Security Access — spróbuj ponownie (kluczyk OFF na 5 s, potem ON)",
                )
            }

            // After the Keihin handshake ("I am" / "Fin.") give the ECU a moment
            // to transition into the secure state, then make sure the normal
            // diagnostic session is still alive before the first flash read.
            onInstruction?.invoke("[INFO] ECU odblokowany — nawiązuję sesję diagnostyczną...")
            Thread.sleep(500)
            runCatching {
                ecu.link.sendRequest(
                    byteArrayOf(Frames.TYPE_DIAG.toByte()),
                    byteArrayOf(Frames.CMD_ENTER_DIAG.toByte(), Frames.DIAG_MODE_NORMAL.toByte()),
                    retriesOverride = 2,
                )
            }
        }

        val started = System.currentTimeMillis()
        var writeStartMs = 0L
        var aborted = false
        var recovered = false
        var addr = startOffset
        var curChunk = chunk

        outFile.parentFile?.mkdirs()
        val raf = RandomAccessFile(outFile, "rw")
        try {
            if (startOffset > 0) {
                raf.seek(startOffset.toLong())
            } else {
                raf.setLength(0)
            }

            var readType = FLASH_READ_TYPE
            while (addr < romSize && !aborted) {
                val chunkNow = minOf(curChunk, romSize - addr)
                val addrBuf = ByteBuffer.allocate(3).order(ByteOrder.LITTLE_ENDIAN)
                addrBuf.put((addr and 0xFF).toByte())
                addrBuf.put(((addr shr 8) and 0xFF).toByte())
                val data = byteArrayOf(((addr shr 16) and 0xFF).toByte()) + addrBuf.array() + byteArrayOf(chunkNow.toByte())

                val result = try {
                    ecu.link.sendRequest(readType, data, retriesOverride = retries, timeoutOverrideMs = 1000)
                } catch (e: Exception) {
                    // this ECU family may answer the flash read on the ALTERNATE
                    // command type (92 92 00) — try it once before recovering
                    if (readType.contentEquals(FLASH_READ_TYPE)) {
                        val alt = try {
                            ecu.link.sendRequest(
                                FLASH_READ_TYPE_ALT, data,
                                retriesOverride = 0, timeoutOverrideMs = 1000,
                            )
                        } catch (_: Exception) {
                            null
                        }
                        if (alt != null) {
                            readType = FLASH_READ_TYPE_ALT
                            AppLogger.log("ROM", "ECU odpowiada na alternatywny typ odczytu 92 92 00 ✓ — kontynuuję z nim")
                            alt
                        } else {
                            logRawDrain(ecu, "po odczycie flash")
                            if (!recovered) {
                                val woke = try { ecu.wakeAndInit() } catch (_: Exception) { false }
                                if (woke) {
                                    recovered = true
                                    runCatching { securityAccess(ecu) }
                                    AppLogger.log("ROM", "Odzyskanie sesji w trakcie odczytu — ponawiam blok @0x%06X".format(addr))
                                    continue
                                }
                            }
                            throw e
                        }
                    } else {
                        logRawDrain(ecu, "po odczycie flash (alt)")
                        if (!recovered) {
                            val woke = try { ecu.wakeAndInit() } catch (_: Exception) { false }
                            if (woke) {
                                recovered = true
                                runCatching { securityAccess(ecu) }
                                AppLogger.log("ROM", "Odzyskanie sesji w trakcie odczytu — ponawiam blok @0x%06X".format(addr))
                                continue
                            }
                        }
                        throw e
                    }
                }

                val raw = result.rdata
                if (raw.size < chunkNow) {
                    if (chunkNow > 1) {
                        curChunk = chunkNow - 1
                        continue
                    }
                    throw IllegalStateException("ECU przesłał za mało bajtów: ${raw.size} < $chunkNow")
                }

                val payload = raw.copyOfRange(raw.size - chunkNow, raw.size)
                raf.write(payload)
                addr += chunkNow

                val elapsedSec = maxOf((System.currentTimeMillis() - started) / 1000.0, 0.001)
                val rate = (addr - startOffset) / elapsedSec
                val etaSec = if (rate > 0) ((romSize - addr) / rate).toInt() else 0
                val pct = (addr * 100L / romSize).toInt().coerceIn(0, 100)

                if (onProgress != null && onProgress(addr, romSize, pct, etaSec)) {
                    aborted = true
                }
            }
        } finally {
            raf.close()
        }

        val seconds = (System.currentTimeMillis() - started) / 1000.0
        var csResult: ChecksumResult? = null
        if (!aborted && addr >= 512 && outFile.isFile) {
            val bytes = outFile.readBytes()
            if (bytes.size >= romSize) {
                csResult = validateRomChecksum(bytes, checksumAddress)
            }
        }

        return ReadReport(
            path = outFile.absolutePath,
            bytesRead = addr - startOffset,
            totalBytes = romSize,
            seconds = seconds,
            aborted = aborted,
            checksum = csResult,
        )
    }

    /** Enter the flash-write session (seed/key handshake 'PGM-FI'). */
    fun doInitWrite(ecu: HondaEcu) {
        val link = ecu.link
        link.sendRequest(WRITE_INIT_TYPE, byteArrayOf(0x01, 0x01, 0x02), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(WRITE_INIT_TYPE, byteArrayOf(0x01, 0x01, 0x03), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(WRITE_INIT_TYPE, byteArrayOf(0x01, 0x02) + "PGM".toByteArray(Charsets.US_ASCII), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(WRITE_INIT_TYPE, byteArrayOf(0x01, 0x03) + "-FI".toByteArray(Charsets.US_ASCII), retriesOverride = 3, timeoutOverrideMs = 2000)
    }

    /** Enter the recovery session (for ECUs stuck after a failed write). */
    fun doInitRecover(ecu: HondaEcu) {
        val link = ecu.link
        link.sendRequest(RECOVER_INIT_TYPE, byteArrayOf(0x00, 0x01, 0x02), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(RECOVER_INIT_TYPE, byteArrayOf(0x00, 0x01, 0x03), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(RECOVER_INIT_TYPE, byteArrayOf(0x00, 0x02, 0x76, 0x03, 0x17), retriesOverride = 3, timeoutOverrideMs = 2000)
        link.sendRequest(RECOVER_INIT_TYPE, byteArrayOf(0x00, 0x03, 0x75, 0x05, 0x13), retriesOverride = 3, timeoutOverrideMs = 2000)
    }

    /** Erase sequence before writing blocks. */
    fun doErase(ecu: HondaEcu, waitSeconds: Double = 12.0, onStatus: ((String) -> Unit)? = null) {
        val link = ecu.link
        fun step(data: ByteArray) {
            link.sendRequest(WRITE_TYPE, data, retriesOverride = 3, timeoutOverrideMs = 2000)
        }

        step(byteArrayOf(0x01, 0x01, 0x00))
        onStatus?.invoke("Kasowanie: czekam ${waitSeconds.toInt()} s...")
        Thread.sleep((waitSeconds * 1000).toLong())
        step(byteArrayOf(0x01, 0x02))
        step(byteArrayOf(0x01, 0x03, 0x00, 0x00))
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x0B, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x0E, 0x01, 0x90.toByte()))
        step(byteArrayOf(0x01, 0x01, 0x01))
        step(byteArrayOf(0x01, 0x04, 0xFF.toByte()))
        step(byteArrayOf(0x01, 0x01, 0x00))
        onStatus?.invoke("Kasowanie: potwierdzenie...")
        while (true) {
            val r = link.sendRequest(WRITE_TYPE, byteArrayOf(0x01, 0x05), retriesOverride = 3, timeoutOverrideMs = 2000)
            if (r.rdata.size > 1 && r.rdata[1] == 0x00.toByte()) {
                break
            }
            Thread.sleep(100)
        }
        step(byteArrayOf(0x01, 0x01, 0x00))
    }

    /** Write ROM in 128-byte blocks. */
    fun writeBlocks(ecu: HondaEcu, image: ByteArray, onProgress: ((Int, Int) -> Unit)? = null) {
        val link = ecu.link
        val nBlocks = image.size / 128
        for (i in 0 until nBlocks) {
            val startWord = ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort((8 * i).toShort()).array()
            val endWord = if (i + 1 < nBlocks) {
                ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort((8 * (i + 1)).toShort()).array()
            } else byteArrayOf(0x00, 0x00)

            val chunk = image.copyOfRange(i * 128, (i + 1) * 128)
            val x = startWord + chunk + endWord
            val carry = Frames.checksumCarry(x).toByte()
            val csum = Frames.checksumHonda(x).toByte()
            val payload = byteArrayOf(0x01, 0x06) + x + byteArrayOf(carry, csum)

            val result = link.sendRequest(WRITE_TYPE, payload, retriesOverride = 3, timeoutOverrideMs = 2000)
            if (result.raw.getOrNull(1)?.toInt() != 5) {
                throw IllegalStateException("Błąd zapisu bloku $i/$nBlocks: ECU odrzucił ramkę")
            }
            if (i % 2 == 0) {
                link.sendRequest(WRITE_TYPE, byteArrayOf(0x01, 0x08), retriesOverride = 2, timeoutOverrideMs = 2000)
            }
            onProgress?.invoke(i + 1, nBlocks)
        }
    }

    fun doPostWrite(ecu: HondaEcu) {
        val link = ecu.link
        fun step(data: ByteArray) {
            link.sendRequest(WRITE_TYPE, data, retriesOverride = 3, timeoutOverrideMs = 2000)
        }
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x09))
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x0A))
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x0C))
        step(byteArrayOf(0x01, 0x01, 0x00))
        step(byteArrayOf(0x01, 0x0D))
        step(byteArrayOf(0x01, 0x01, 0x00))
    }

    /** Full flash process from bin file. */
    fun writeFlash(
        ecu: HondaEcu,
        binBytes: ByteArray,
        romSizeKb: Int = 512,
        fixChecksum: Boolean = false,
        recoverInit: Boolean = false,
        onStatus: ((String, Int, Int) -> Unit)? = null,
    ): WriteReport {
        val romSize = romSizeKb * 1024
        val checksumAddress = CHECKSUM_ADDRESSES[romSizeKb] ?: (romSize - 8)
        if (binBytes.size != romSize) {
            throw IllegalArgumentException("Rozmiar pliku ${binBytes.size} B różni się od wymaganego $romSize B")
        }

        val cs = validateRomChecksum(binBytes, checksumAddress)
        var image = binBytes
        var checksumFixed = false
        if (!cs.ok) {
            if (!fixChecksum) {
                throw IllegalStateException("Błąd sumy kontrolnej: zapisana 0x%02X, wyliczona 0x%02X".format(cs.stored, cs.computed))
            }
            val copy = binBytes.copyOf()
            copy[checksumAddress] = cs.computed.toByte()
            image = copy
            checksumFixed = true
        }

        ecu.ensureAwake()
        if (!recoverInit) {
            securityAccess(ecu)
        }

        val started = System.currentTimeMillis()
        var writeStartMs = 0L
        onStatus?.invoke(if (recoverInit) "Tryb awaryjny (7B)..." else "Inicjalizacja zapisu...", 0, 100)
        if (recoverInit) {
            doInitRecover(ecu)
        } else {
            doInitWrite(ecu)
        }

        doErase(ecu, waitSeconds = 12.0) { msg ->
            onStatus?.invoke(msg, 5, 100)
        }

        writeStartMs = System.currentTimeMillis()
        onStatus?.invoke("Zapisywanie bloków ROM...", 10, 100)
        writeBlocks(ecu, image) { done, total ->
            val elapsed = maxOf((System.currentTimeMillis() - writeStartMs) / 1000.0, 0.001)
            val rate = done / elapsed
            val etaSec = if (rate > 0) ((total - done) / rate).toInt() else 0
            val pct = 10 + (done * 88 / total)
            val etaText = if (etaSec > 60) "%dm %02ds".format(etaSec / 60, etaSec % 60) else "${etaSec}s"
            onStatus?.invoke("Zapis bloku $done z $total ($pct%) • ETA: $etaText", pct, 100)
        }

        onStatus?.invoke("Finalizacja zapisu...", 98, 100)
        doPostWrite(ecu)
        onStatus?.invoke("Zakończono pomyślnie!", 100, 100)

        val seconds = (System.currentTimeMillis() - started) / 1000.0
        return WriteReport(image.size / 128, seconds, checksumFixed)
    }
}
