// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import com.sparklet.app.data.Esp32ChipFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.Deflater

enum class FlashStage {
    IDLE,
    DOWNLOADING,
    VERIFYING_HASH,
    CONNECTING_BOOTLOADER,
    DETECTING_CHIP,
    ERASING_AND_WRITING,
    VERIFYING_FLASH_MD5,
    BACKING_UP_FLASH,
    PROVISIONING_WIFI,
    RESETTING_BOARD,
    SUCCESS,
    ERROR,
}

data class FlashSegmentImage(
    val label: String,
    val flashOffset: Int,
    val bytes: ByteArray,
)

data class FlashProgress(
    val stage: FlashStage,
    val fraction: Float,
    val message: String,
    val detectedChip: Esp32ChipFamily? = null,
    val chipInfo: EspChipInfo? = null,
    val bytesWritten: Int = 0,
    val totalBytes: Int = 0,
    val speedKbps: Float = 0f,
    val currentPartIndex: Int = 0,
    val totalParts: Int = 1,
    val md5Verified: Boolean = false,
)

class EspFlashException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Pure-Kotlin Espressif ROM bootloader flasher operating over any [SerialTransport].
 *
 * Capabilities:
 * - Auto-reset (UART DTR/RTS and native Espressif USB-JTAG/CDC) & SLIP SYNC
 * - Rich chip telemetry probing (silicon family, eFuse MAC address, SPI flash size)
 * - Single-image and multi-part flashing (bootloader + partitions + boot_app0 + app)
 * - Optional pre-flash full/region erase & standalone NVS wipe / full flash erase
 * - Post-flash hardware MD5 verification (`SPI_FLASH_MD5`, cmd `0x13`)
 * - Flash backup / dump via ROM `READ_FLASH_SLOW` (cmd `0x0E`)
 */
class EspToolFlasher(
    private val transport: SerialTransport,
    private val onLog: (String) -> Unit = {},
) {
    private val frameReader = SlipFrameReader()
    private val readBuffer = ByteArray(4096)

    /**
     * Puts the attached ESP32 into ROM download mode and probes chip family, MAC, and flash size.
     */
    suspend fun probeChipInfo(manualBootMode: Boolean = false): EspChipInfo {
        enterBootloader(manualBootMode)
        syncWithRetries(maxAttempts = if (manualBootMode) 25 else 10)
        return readChipTelemetry()
    }

    suspend fun probeChip(manualBootMode: Boolean = false): Esp32ChipFamily? =
        probeChipInfo(manualBootMode).chipFamily

    /**
     * Reads the binary partition table at `0x8000` (4 KB) directly off the connected ESP32.
     */
    suspend fun readPartitionTable(
        manualBootMode: Boolean = false,
        onProgress: (FlashProgress) -> Unit = {},
    ): Pair<EspChipInfo, EspPartitionTable> {
        val (info, bytes) = readFlashRegion(
            startOffset = PartitionTableParser.PARTITION_TABLE_OFFSET,
            sizeBytes = PartitionTableParser.PARTITION_TABLE_READ_SIZE,
            manualBootMode = manualBootMode,
            onProgress = onProgress,
        )
        val assumedBytes = (info.flashSizeMb ?: 4) * 1024 * 1024
        val table = PartitionTableParser.parse(bytes, assumedFlashSizeBytes = assumedBytes)
        onLog("Parsed ${table.entries.size} partition(s) from 0x8000 ★")
        return info to table
    }

    /**
     * Uploads an Espressif RAM flasher stub (`MEM_BEGIN` -> `MEM_DATA` -> `MEM_END`)
     * and awaits the stub's `"OHAI"` SLIP greeting packet.
     */
    suspend fun uploadRamStub(stub: EspRamStub) {
        onLog(
            "Uploading RAM flasher stub (entry 0x${(stub.entryAddress.toLong() and 0xFFFFFFFFL).toString(16).uppercase()})...",
        )
        uploadRamSection("text", stub.textStart, stub.textBytes)
        if (stub.dataBytes.isNotEmpty()) {
            uploadRamSection("data", stub.dataStart, stub.dataBytes)
        }
        // MEM_END: [execute_flag=0 (0 = execute entry), entry_address]
        sendCommand(
            command = EspProtocol.CMD_MEM_END,
            payload = EspProtocol.intsLe(0, stub.entryAddress),
            timeoutMs = 2000,
        )
        // Await stub's "OHAI" SLIP banner
        val deadline = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val n = transport.read(readBuffer, timeoutMs = 250)
            if (n > 0) {
                for (frame in frameReader.feed(readBuffer, n)) {
                    if (String(frame, Charsets.US_ASCII) == "OHAI") {
                        onLog("RAM flasher stub running (OHAI) ★")
                        return
                    }
                }
            }
        }
        throw EspFlashException("RAM stub did not send OHAI greeting after MEM_END.")
    }

    private suspend fun uploadRamSection(name: String, startAddress: Int, bytes: ByteArray) {
        val blockSize = EspProtocol.RAM_BLOCK_SIZE
        val numBlocks = (bytes.size + blockSize - 1) / blockSize
        sendCommand(
            command = EspProtocol.CMD_MEM_BEGIN,
            payload = EspProtocol.intsLe(bytes.size, numBlocks, blockSize, startAddress),
            timeoutMs = 3000,
        )
        var seq = 0
        var offset = 0
        while (offset < bytes.size) {
            currentCoroutineContext().ensureActive()
            val len = minOf(blockSize, bytes.size - offset)
            val chunk = bytes.copyOfRange(offset, offset + len)
            val header = EspProtocol.intsLe(len, seq, 0, 0)
            val payload = ByteArray(header.size + chunk.size)
            System.arraycopy(header, 0, payload, 0, header.size)
            System.arraycopy(chunk, 0, payload, header.size, chunk.size)
            sendCommand(
                command = EspProtocol.CMD_MEM_DATA,
                payload = payload,
                checksum = EspProtocol.checksum(chunk),
                timeoutMs = 3000,
            )
            offset += len
            seq++
        }
        onLog("Uploaded stub .$name (${bytes.size} B, $numBlocks block(s))")
    }

    /**
     * Erases a region of SPI flash (e.g. NVS partition at 0x9000 or full chip erase)
     * in bounded chunks so the ROM bootloader never times out.
     */
    suspend fun eraseFlashRegion(
        startOffset: Int,
        sizeBytes: Int,
        label: String = "Flash Region",
        manualBootMode: Boolean = false,
        onProgress: (FlashProgress) -> Unit = {},
    ): EspChipInfo {
        val alignedSize = alignUp(sizeBytes.coerceAtLeast(EspProtocol.FLASH_SECTOR_SIZE), EspProtocol.FLASH_SECTOR_SIZE)
        onProgress(
            FlashProgress(
                stage = FlashStage.CONNECTING_BOOTLOADER,
                fraction = 0.05f,
                message = if (manualBootMode) "Hold BOOT + tap RESET to erase $label..." else "Entering bootloader to erase $label...",
            ),
        )
        enterBootloader(manualBootMode)
        syncWithRetries(maxAttempts = if (manualBootMode) 25 else 10)
        val chipInfo = readChipTelemetry()
        attachSpiFlash()

        val chunkSize = 256 * 1024 // 256 KB per erase call keeps ROM responsive
        var erased = 0
        while (erased < alignedSize) {
            currentCoroutineContext().ensureActive()
            val step = minOf(chunkSize, alignedSize - erased)
            val addr = startOffset + erased
            onLog("Erasing ${step / 1024} KB at 0x${addr.toString(16).uppercase()}...")
            sendCommand(
                command = EspProtocol.CMD_FLASH_BEGIN,
                payload = EspProtocol.intsLe(step, 0, EspProtocol.FLASH_WRITE_SIZE, addr),
                timeoutMs = 20_000,
            )
            erased += step
            val frac = 0.12f + (erased.toFloat() / alignedSize.toFloat()) * 0.82f
            onProgress(
                FlashProgress(
                    stage = FlashStage.ERASING_AND_WRITING,
                    fraction = frac.coerceIn(0f, 0.96f),
                    message = "Erasing $label (${erased / 1024}/${alignedSize / 1024} KB)...",
                    detectedChip = chipInfo.chipFamily,
                    chipInfo = chipInfo,
                    bytesWritten = erased,
                    totalBytes = alignedSize,
                ),
            )
        }

        hardReset()
        onLog("Erased $label (${alignedSize / 1024} KB) & reset board ★")
        onProgress(
            FlashProgress(
                stage = FlashStage.SUCCESS,
                fraction = 1f,
                message = "Erased $label (${alignedSize / 1024} KB) ★",
                detectedChip = chipInfo.chipFamily,
                chipInfo = chipInfo,
                bytesWritten = alignedSize,
                totalBytes = alignedSize,
            ),
        )
        return chipInfo
    }

    /**
     * Reads [sizeBytes] from SPI flash starting at [startOffset] using ROM `READ_FLASH_SLOW`
     * (cmd 0x0E) so users can back up their current firmware or inspect partitions.
     */
    suspend fun readFlashRegion(
        startOffset: Int,
        sizeBytes: Int,
        manualBootMode: Boolean = false,
        onProgress: (FlashProgress) -> Unit = {},
    ): Pair<EspChipInfo, ByteArray> {
        val total = alignUp(sizeBytes.coerceAtLeast(EspProtocol.FLASH_SECTOR_SIZE), EspProtocol.FLASH_SECTOR_SIZE)
        onProgress(
            FlashProgress(
                stage = FlashStage.CONNECTING_BOOTLOADER,
                fraction = 0.04f,
                message = if (manualBootMode) "Hold BOOT + tap RESET for flash read..." else "Entering bootloader for flash read...",
                totalBytes = total,
            ),
        )
        enterBootloader(manualBootMode)
        syncWithRetries(maxAttempts = if (manualBootMode) 25 else 10)
        val chipInfo = readChipTelemetry()
        attachSpiFlash()

        val blockReadSize = 64 // ROM READ_FLASH_SLOW returns up to 64 bytes per packet reliably
        val out = ByteArrayOutputStream(total)
        var offset = 0
        val startMs = System.currentTimeMillis()
        onLog("Reading ${total / 1024} KB from 0x${startOffset.toString(16).uppercase()}...")

        while (offset < total) {
            currentCoroutineContext().ensureActive()
            val len = minOf(blockReadSize, total - offset)
            val resp = sendCommand(
                command = EspProtocol.CMD_READ_FLASH_SLOW,
                payload = EspProtocol.intsLe(startOffset + offset, len),
                timeoutMs = 3000,
            )
            val dataLen = (resp.body.size - 4).coerceAtLeast(0).coerceAtMost(len)
            if (dataLen <= 0) {
                throw EspFlashException("ROM READ_FLASH_SLOW returned no data at 0x${(startOffset + offset).toString(16)}")
            }
            out.write(resp.body, 0, dataLen)
            offset += dataLen

            if (offset % 1024 == 0 || offset >= total) {
                val frac = 0.10f + (offset.toFloat() / total.toFloat()) * 0.86f
                val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000f
                val speed = (offset / 1024f) / elapsedSec
                onProgress(
                    FlashProgress(
                        stage = FlashStage.BACKING_UP_FLASH,
                        fraction = frac.coerceIn(0f, 0.97f),
                        message = "Reading flash (${offset / 1024}/${total / 1024} KB, ${"%.1f".format(speed)} KB/s)...",
                        detectedChip = chipInfo.chipFamily,
                        chipInfo = chipInfo,
                        bytesWritten = offset,
                        totalBytes = total,
                        speedKbps = speed,
                    ),
                )
            }
        }

        hardReset()
        val resultBytes = out.toByteArray()
        onLog("Flash read complete: ${resultBytes.size} bytes ★")
        onProgress(
            FlashProgress(
                stage = FlashStage.SUCCESS,
                fraction = 1f,
                message = "Read complete (${resultBytes.size / 1024} KB) ★",
                detectedChip = chipInfo.chipFamily,
                chipInfo = chipInfo,
                bytesWritten = resultBytes.size,
                totalBytes = resultBytes.size,
            ),
        )
        return chipInfo to resultBytes
    }

    /**
     * Performs a clean hardware reset via RTS without entering download mode.
     */
    suspend fun forceReset() {
        onLog("Force resetting ESP32 board via RTS...")
        hardReset()
        onLog("Board reset pulse complete ★")
    }

    /**
     * Flashes a single firmware image starting at [flashOffset] (e.g. 0x10000 or 0x0).
     */
    suspend fun flashFirmware(
        firmwareBytes: ByteArray,
        flashOffset: Int,
        targetBaudRate: Int = 460800,
        useCompression: Boolean = true,
        eraseNvsFirst: Boolean = false,
        verifyMd5: Boolean = true,
        manualBootMode: Boolean = false,
        ramStub: EspRamStub? = null,
        boardSettings: BoardFlashSettings = BoardFlashSettings(baudRate = targetBaudRate),
        onProgress: (FlashProgress) -> Unit = {},
    ): Esp32ChipFamily? = flashSegments(
        segments = listOf(
            FlashSegmentImage(
                label = if (flashOffset == 0) "Factory Image" else "Application",
                flashOffset = flashOffset,
                bytes = firmwareBytes,
            ),
        ),
        targetBaudRate = targetBaudRate,
        useCompression = useCompression,
        eraseNvsFirst = eraseNvsFirst,
        verifyMd5 = verifyMd5,
        manualBootMode = manualBootMode,
        ramStub = ramStub,
        boardSettings = boardSettings,
        onProgress = onProgress,
    )

    /**
     * Flashes one or more [FlashSegmentImage] parts in a single ESP32 ROM bootloader session,
     * checking for address overlaps first, applying optional [BoardFlashSettings] header overrides,
     * optionally uploading a RAM flasher stub, wiping NVS or full flash, and verifying each written
     * region via `SPI_FLASH_MD5`.
     */
    suspend fun flashSegments(
        segments: List<FlashSegmentImage>,
        targetBaudRate: Int = 460800,
        useCompression: Boolean = true,
        eraseNvsFirst: Boolean = false,
        verifyMd5: Boolean = true,
        manualBootMode: Boolean = false,
        ramStub: EspRamStub? = null,
        boardSettings: BoardFlashSettings = BoardFlashSettings(baudRate = targetBaudRate),
        onProgress: (FlashProgress) -> Unit = {},
    ): Esp32ChipFamily? {
        if (segments.isEmpty()) {
            throw EspFlashException("No flash segments supplied.")
        }
        segments.forEach { seg ->
            if (seg.bytes.isEmpty()) {
                throw EspFlashException("Segment '${seg.label}' is empty (0 bytes).")
            }
        }
        val overlaps = EspBinaryAnalyzer.detectSegmentOverlaps(segments)
        if (overlaps.isNotEmpty()) {
            throw EspFlashException(overlaps.first().message())
        }

        val preparedSegments = if (boardSettings.hasHeaderOverrides) {
            onLog("Applying Board Flash Settings overrides (${boardSettings.summaryLine()})...")
            segments.map { seg ->
                seg.copy(
                    bytes = EspImageHeaderPatcher.applyOverrides(
                        bytes = seg.bytes,
                        flashOffset = seg.flashOffset,
                        settings = boardSettings,
                    ),
                )
            }
        } else {
            segments
        }

        val totalBytesAll = preparedSegments.sumOf { it.bytes.size }.coerceAtLeast(1)
        val totalParts = preparedSegments.size

        onProgress(
            FlashProgress(
                stage = FlashStage.CONNECTING_BOOTLOADER,
                fraction = 0.04f,
                message = if (manualBootMode) "Manual Boot Mode: hold BOOT + tap RESET..." else "Entering ESP32 ROM bootloader...",
                totalBytes = totalBytesAll,
                totalParts = totalParts,
            ),
        )
        enterBootloader(manualBootMode)
        syncWithRetries(maxAttempts = if (manualBootMode) 25 else 10)

        onProgress(
            FlashProgress(
                stage = FlashStage.DETECTING_CHIP,
                fraction = 0.09f,
                message = "Probing ESP32 chip & eFuse telemetry...",
                totalBytes = totalBytesAll,
                totalParts = totalParts,
            ),
        )
        val chipInfo = readChipTelemetry()
        val detectedChip = chipInfo.chipFamily

        if (ramStub != null) {
            uploadRamStub(ramStub)
        } else {
            attachSpiFlash()
        }

        if (boardSettings.requestFullErase) {
            val eraseBytes = (chipInfo.flashSizeMb ?: 4) * 1024 * 1024
            onLog("Pre-flash Full SPI Flash Erase (${eraseBytes / (1024 * 1024)} MB)...")
            sendCommand(
                command = EspProtocol.CMD_FLASH_BEGIN,
                payload = EspProtocol.intsLe(
                    eraseBytes,
                    0,
                    EspProtocol.FLASH_WRITE_SIZE,
                    0,
                ),
                timeoutMs = 45_000,
            )
        } else if (eraseNvsFirst) {
            onLog("Pre-flash NVS wipe (0x9000, 20 KB)...")
            sendCommand(
                command = EspProtocol.CMD_FLASH_BEGIN,
                payload = EspProtocol.intsLe(
                    EspProtocol.NVS_DEFAULT_SIZE,
                    0,
                    EspProtocol.FLASH_WRITE_SIZE,
                    EspProtocol.NVS_DEFAULT_OFFSET,
                ),
                timeoutMs = 12_000,
            )
        }

        if (!transport.isNativeEspUsb && targetBaudRate > 115200) {
            runCatching {
                changeBaudRate(targetBaudRate)
            }.onFailure { err ->
                onLog("Baud step-up to $targetBaudRate skipped (${err.message}); continuing at 115200")
            }
        }

        val startTimeMs = System.currentTimeMillis()
        var completedBytesBeforePart = 0

        preparedSegments.forEachIndexed { index, segment ->
            val partNum = index + 1
            val isLastPart = index == preparedSegments.lastIndex
            val offsetHex = "0x${segment.flashOffset.toString(16).uppercase()}"
            onLog("[$partNum/$totalParts] Flashing ${segment.label} (${segment.bytes.size} B) -> $offsetHex")

            if (useCompression) {
                flashDeflatedPart(
                    segment = segment,
                    partNum = partNum,
                    totalParts = totalParts,
                    isLastPart = isLastPart && !verifyMd5,
                    completedBytesBeforePart = completedBytesBeforePart,
                    totalBytesAll = totalBytesAll,
                    chipInfo = chipInfo,
                    startTimeMs = startTimeMs,
                    onProgress = onProgress,
                )
            } else {
                flashUncompressedPart(
                    segment = segment,
                    partNum = partNum,
                    totalParts = totalParts,
                    isLastPart = isLastPart && !verifyMd5,
                    completedBytesBeforePart = completedBytesBeforePart,
                    totalBytesAll = totalBytesAll,
                    chipInfo = chipInfo,
                    startTimeMs = startTimeMs,
                    onProgress = onProgress,
                )
            }
            completedBytesBeforePart += segment.bytes.size
        }

        var md5AllOk = false
        if (verifyMd5) {
            onProgress(
                FlashProgress(
                    stage = FlashStage.VERIFYING_FLASH_MD5,
                    fraction = 0.94f,
                    message = "Verifying written flash via SPI_FLASH_MD5...",
                    detectedChip = detectedChip,
                    chipInfo = chipInfo,
                    bytesWritten = totalBytesAll,
                    totalBytes = totalBytesAll,
                    currentPartIndex = totalParts,
                    totalParts = totalParts,
                ),
            )
            md5AllOk = verifySegmentsMd5(preparedSegments)
            // Now finalize ROM flash session (stay in bootloader; hardReset boots cleanly)
            sendCommand(
                command = if (useCompression) EspProtocol.CMD_FLASH_DEFL_END else EspProtocol.CMD_FLASH_END,
                payload = EspProtocol.intLe(1),
                timeoutMs = 3000,
            )
        }

        if (boardSettings.autoResetAfterFlash) {
            if (boardSettings.autoResetDelayMs > 0) {
                delay(boardSettings.autoResetDelayMs.toLong().coerceAtMost(5000L))
            }
            onProgress(
                FlashProgress(
                    stage = FlashStage.RESETTING_BOARD,
                    fraction = 0.98f,
                    message = "Hard resetting board via RTS...",
                    detectedChip = detectedChip,
                    chipInfo = chipInfo,
                    bytesWritten = totalBytesAll,
                    totalBytes = totalBytesAll,
                    currentPartIndex = totalParts,
                    totalParts = totalParts,
                    md5Verified = md5AllOk,
                ),
            )
            hardReset()
        }

        val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
        val avgKbps = (totalBytesAll / 1024f) / elapsedSec
        val md5Tag = if (md5AllOk) " • MD5 verified" else ""
        val resetTag = if (boardSettings.autoResetAfterFlash) " & rebooted" else " (reset held)"
        onLog(
            "Flash complete ($totalParts part(s), $totalBytesAll bytes in " +
                "${"%.1f".format(elapsedSec)}s, ${"%.1f".format(avgKbps)} KB/s$md5Tag) ★",
        )
        onProgress(
            FlashProgress(
                stage = FlashStage.SUCCESS,
                fraction = 1f,
                message = "Flashed $totalParts part(s)$md5Tag$resetTag ★",
                detectedChip = detectedChip,
                chipInfo = chipInfo,
                bytesWritten = totalBytesAll,
                totalBytes = totalBytesAll,
                speedKbps = avgKbps,
                currentPartIndex = totalParts,
                totalParts = totalParts,
                md5Verified = md5AllOk,
            ),
        )
        return detectedChip
    }

    private suspend fun verifySegmentsMd5(segments: List<FlashSegmentImage>): Boolean {
        var verifiedCount = 0
        for (segment in segments) {
            currentCoroutineContext().ensureActive()
            val expectedMd5 = EspProtocol.md5Hex(segment.bytes)
            val resp = try {
                sendCommand(
                    command = EspProtocol.CMD_SPI_FLASH_MD5,
                    payload = EspProtocol.intsLe(segment.flashOffset, segment.bytes.size, 0, 0),
                    timeoutMs = 10_000,
                )
            } catch (e: EspFlashException) {
                // Some ROMs return invalid-command (0x05) when unstubbed; log & skip gracefully
                if (e.message?.contains("0x05") == true) {
                    onLog("ROM does not support SPI_FLASH_MD5 without stub; skipping hardware MD5 check.")
                    return false
                }
                throw e
            }
            val actualMd5 = EspProtocol.parseMd5Response(resp.body)
            if (actualMd5 == null) {
                onLog("SPI_FLASH_MD5 returned unexpected format for ${segment.label}; skipping.")
                return false
            }
            if (actualMd5 != expectedMd5) {
                throw EspFlashException(
                    "Hardware MD5 mismatch on '${segment.label}' @ 0x${segment.flashOffset.toString(16)}! " +
                        "Expected ${expectedMd5.take(12)}…, flash read ${actualMd5.take(12)}…",
                )
            }
            verifiedCount++
            onLog("Hardware MD5 OK for '${segment.label}' (${actualMd5.take(12)}…) ★")
        }
        return verifiedCount == segments.size
    }

    private suspend fun readChipTelemetry(): EspChipInfo {
        val magic = readRegister(EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR)
        val magicHex = "0x${(magic.toLong() and 0xFFFFFFFFL).toString(16).uppercase()}"
        val family = EspProtocol.detectChipFromMagic(magic) ?: Esp32ChipFamily.ESP32

        val mac = runCatching {
            val (reg0, reg1) = EspProtocol.efuseMacRegistersFor(family)
            val w0 = readRegister(reg0)
            val w1 = readRegister(reg1)
            EspProtocol.decodeMacAddress(w0, w1, family)
        }.getOrDefault("Unknown")

        val info = EspChipInfo(
            chipFamily = family,
            magicHex = magicHex,
            macAddress = mac,
            flashSizeMb = null,
            crystalMhz = 40,
        )
        onLog("Probed ${info.summaryLine()} (magic $magicHex)")
        return info
    }

    suspend fun enterBootloader(manualBootMode: Boolean = false) {
        transport.setBaudRate(115200)
        transport.purgeInput()
        frameReader.reset()

        if (manualBootMode) {
            onLog("Manual Boot Mode active — skipping DTR/RTS auto-reset; waiting for ROM SYNC...")
            return
        }

        if (transport.isNativeEspUsb) {
            onLog("Triggering native USB-JTAG/CDC download mode...")
            transport.setRts(false)
            transport.setDtr(false)
            delay(100)
            transport.setDtr(true)
            transport.setRts(false)
            delay(100)
            transport.setRts(true)
            transport.setDtr(false)
            transport.setRts(true)
            delay(100)
            transport.setDtr(false)
            transport.setRts(false)
        } else {
            onLog("Triggering UART auto-reset (DTR/RTS)...")
            transport.setDtr(false)
            transport.setRts(true)
            delay(100)
            transport.setDtr(true)
            transport.setRts(false)
            delay(50)
            transport.setDtr(false)
        }
        delay(80)
        transport.purgeInput()
        frameReader.reset()
    }

    suspend fun hardReset() {
        transport.setDtr(false)
        transport.setRts(true)
        delay(100)
        transport.setRts(false)
        delay(50)
    }

    private suspend fun syncWithRetries(maxAttempts: Int = 10) {
        onLog("Syncing with ROM bootloader at 115200 baud...")
        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts) {
            currentCoroutineContext().ensureActive()
            try {
                transport.purgeInput()
                frameReader.reset()
                sendCommand(
                    command = EspProtocol.CMD_SYNC,
                    payload = EspProtocol.SYNC_PAYLOAD,
                    timeoutMs = 350,
                )
                drainResponses(windowMs = 150)
                onLog("ROM bootloader synced on attempt $attempt")
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                delay(70)
            }
        }
        throw EspFlashException(
            "Timed out waiting for ESP32 bootloader SYNC. Hold BOOT, tap RESET, and retry.",
            lastError,
        )
    }

    private suspend fun readRegister(address: Long): Int {
        val resp = sendCommand(
            command = EspProtocol.CMD_READ_REG,
            payload = EspProtocol.intLe(address.toInt()),
            timeoutMs = 1000,
        )
        return resp.value
    }

    private suspend fun attachSpiFlash() {
        onLog("Attaching SPI flash...")
        sendCommand(
            command = EspProtocol.CMD_SPI_ATTACH,
            payload = ByteArray(8),
            timeoutMs = 2000,
        )
    }

    private suspend fun changeBaudRate(newBaudRate: Int) {
        onLog("Switching UART baud rate to $newBaudRate...")
        sendCommand(
            command = EspProtocol.CMD_CHANGE_BAUDRATE,
            payload = EspProtocol.intsLe(newBaudRate, 0),
            timeoutMs = 1500,
        )
        transport.setBaudRate(newBaudRate)
        delay(60)
        transport.purgeInput()
        frameReader.reset()
    }

    private suspend fun flashDeflatedPart(
        segment: FlashSegmentImage,
        partNum: Int,
        totalParts: Int,
        isLastPart: Boolean,
        completedBytesBeforePart: Int,
        totalBytesAll: Int,
        chipInfo: EspChipInfo,
        startTimeMs: Long,
        onProgress: (FlashProgress) -> Unit,
    ) {
        val firmwareBytes = segment.bytes
        val compressed = zlibCompress(firmwareBytes)
        val blockSize = EspProtocol.FLASH_WRITE_SIZE
        val numBlocks = (compressed.size + blockSize - 1) / blockSize
        val eraseSize = alignUp(firmwareBytes.size, EspProtocol.FLASH_SECTOR_SIZE)
        val offsetHex = "0x${segment.flashOffset.toString(16).uppercase()}"

        onProgress(
            FlashProgress(
                stage = FlashStage.ERASING_AND_WRITING,
                fraction = 0.12f + (completedBytesBeforePart.toFloat() / totalBytesAll.toFloat()) * 0.80f,
                message = "Part $partNum/$totalParts: Erasing ${segment.label} @ $offsetHex...",
                detectedChip = chipInfo.chipFamily,
                chipInfo = chipInfo,
                bytesWritten = completedBytesBeforePart,
                totalBytes = totalBytesAll,
                currentPartIndex = partNum,
                totalParts = totalParts,
            ),
        )

        sendCommand(
            command = EspProtocol.CMD_FLASH_DEFL_BEGIN,
            payload = EspProtocol.intsLe(eraseSize, numBlocks, blockSize, segment.flashOffset),
            timeoutMs = 15_000,
        )

        var seq = 0
        var compressedOffset = 0
        while (compressedOffset < compressed.size) {
            currentCoroutineContext().ensureActive()
            val chunkLen = minOf(blockSize, compressed.size - compressedOffset)
            val chunk = compressed.copyOfRange(compressedOffset, compressedOffset + chunkLen)
            val header = EspProtocol.intsLe(chunkLen, seq, 0, 0)
            val payload = ByteArray(header.size + chunk.size)
            System.arraycopy(header, 0, payload, 0, header.size)
            System.arraycopy(chunk, 0, payload, header.size, chunk.size)

            sendCommand(
                command = EspProtocol.CMD_FLASH_DEFL_DATA,
                payload = payload,
                checksum = EspProtocol.checksum(chunk),
                timeoutMs = 6000,
            )

            compressedOffset += chunkLen
            seq += 1

            val partRatio = compressedOffset.toFloat() / compressed.size.toFloat()
            val writtenSoFar = completedBytesBeforePart + (firmwareBytes.size * partRatio).toInt()
            val overallRatio = writtenSoFar.toFloat() / totalBytesAll.toFloat()
            val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
            val speedKbps = (writtenSoFar / 1024f) / elapsedSec
            onProgress(
                FlashProgress(
                    stage = FlashStage.ERASING_AND_WRITING,
                    fraction = (0.12f + overallRatio * 0.80f).coerceIn(0f, 0.92f),
                    message = "Part $partNum/$totalParts ${segment.label} ($seq/$numBlocks, ${"%.0f".format(speedKbps)} KB/s)",
                    detectedChip = chipInfo.chipFamily,
                    chipInfo = chipInfo,
                    bytesWritten = writtenSoFar,
                    totalBytes = totalBytesAll,
                    speedKbps = speedKbps,
                    currentPartIndex = partNum,
                    totalParts = totalParts,
                ),
            )
        }

        if (isLastPart) {
            sendCommand(
                command = EspProtocol.CMD_FLASH_DEFL_END,
                payload = EspProtocol.intLe(1),
                timeoutMs = 3000,
            )
        }
    }

    private suspend fun flashUncompressedPart(
        segment: FlashSegmentImage,
        partNum: Int,
        totalParts: Int,
        isLastPart: Boolean,
        completedBytesBeforePart: Int,
        totalBytesAll: Int,
        chipInfo: EspChipInfo,
        startTimeMs: Long,
        onProgress: (FlashProgress) -> Unit,
    ) {
        val firmwareBytes = segment.bytes
        val blockSize = EspProtocol.FLASH_WRITE_SIZE
        val numBlocks = (firmwareBytes.size + blockSize - 1) / blockSize
        val eraseSize = alignUp(firmwareBytes.size, EspProtocol.FLASH_SECTOR_SIZE)

        sendCommand(
            command = EspProtocol.CMD_FLASH_BEGIN,
            payload = EspProtocol.intsLe(eraseSize, numBlocks, blockSize, segment.flashOffset),
            timeoutMs = 15_000,
        )

        var seq = 0
        var offset = 0
        while (offset < firmwareBytes.size) {
            currentCoroutineContext().ensureActive()
            val remaining = firmwareBytes.size - offset
            val block = ByteArray(blockSize) { 0xFF.toByte() }
            System.arraycopy(firmwareBytes, offset, block, 0, minOf(blockSize, remaining))

            val header = EspProtocol.intsLe(blockSize, seq, 0, 0)
            val payload = ByteArray(header.size + block.size)
            System.arraycopy(header, 0, payload, 0, header.size)
            System.arraycopy(block, 0, payload, header.size, block.size)

            sendCommand(
                command = EspProtocol.CMD_FLASH_DATA,
                payload = payload,
                checksum = EspProtocol.checksum(block),
                timeoutMs = 6000,
            )

            offset += minOf(blockSize, remaining)
            seq += 1
            val writtenSoFar = completedBytesBeforePart + offset
            val overallRatio = writtenSoFar.toFloat() / totalBytesAll.toFloat()
            val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
            val speedKbps = (writtenSoFar / 1024f) / elapsedSec
            onProgress(
                FlashProgress(
                    stage = FlashStage.ERASING_AND_WRITING,
                    fraction = (0.12f + overallRatio * 0.80f).coerceIn(0f, 0.92f),
                    message = "Part $partNum/$totalParts ${segment.label} ($seq/$numBlocks, ${"%.0f".format(speedKbps)} KB/s)",
                    detectedChip = chipInfo.chipFamily,
                    chipInfo = chipInfo,
                    bytesWritten = writtenSoFar,
                    totalBytes = totalBytesAll,
                    speedKbps = speedKbps,
                    currentPartIndex = partNum,
                    totalParts = totalParts,
                ),
            )
        }

        if (isLastPart) {
            sendCommand(
                command = EspProtocol.CMD_FLASH_END,
                payload = EspProtocol.intLe(1),
                timeoutMs = 3000,
            )
        }
    }

    private suspend fun sendCommand(
        command: Byte,
        payload: ByteArray,
        checksum: Int = 0,
        timeoutMs: Int = 2000,
    ): EspResponse {
        val rawPacket = EspProtocol.buildCommandPacket(command, payload, checksum)
        val framed = SlipCodec.encode(rawPacket)
        transport.write(framed, timeoutMs = timeoutMs)

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val remaining = (deadline - System.currentTimeMillis()).toInt().coerceIn(20, 300)
            val count = transport.read(readBuffer, timeoutMs = remaining)
            if (count > 0) {
                val frames = frameReader.feed(readBuffer, count)
                for (frame in frames) {
                    val response = EspProtocol.parseResponse(frame) ?: continue
                    if (response.command == command) {
                        if (response.isError) {
                            throw EspFlashException(
                                "Command 0x${(command.toInt() and 0xFF).toString(16).uppercase()} failed: " +
                                    EspProtocol.errorDescription(response.errorCode),
                            )
                        }
                        return response
                    }
                }
            }
        }
        throw EspFlashException(
            "Timeout waiting for response to command 0x${(command.toInt() and 0xFF).toString(16).uppercase()}",
        )
    }

    private suspend fun drainResponses(windowMs: Long) {
        val deadline = System.currentTimeMillis() + windowMs
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val n = transport.read(readBuffer, timeoutMs = 40)
            if (n <= 0) break
            frameReader.feed(readBuffer, n)
        }
        frameReader.reset()
    }

    companion object {
        fun alignUp(size: Int, alignment: Int): Int =
            ((size + alignment - 1) / alignment) * alignment

        fun zlibCompress(input: ByteArray): ByteArray {
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            deflater.setInput(input)
            deflater.finish()
            val output = ByteArrayOutputStream(input.size / 2 + 64)
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) output.write(buf, 0, count)
            }
            deflater.end()
            return output.toByteArray()
        }
    }
}
