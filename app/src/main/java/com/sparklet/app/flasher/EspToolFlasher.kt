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
    val bytesWritten: Int = 0,
    val totalBytes: Int = 0,
    val speedKbps: Float = 0f,
    val currentPartIndex: Int = 0,
    val totalParts: Int = 1,
)

class EspFlashException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Pure-Kotlin Espressif ROM bootloader flasher operating over any [SerialTransport].
 *
 * Supports both single-image and multi-part flashing (bootloader + partitions +
 * boot_app0 + application in a single ROM bootloader session), auto-reset, SLIP SYNC,
 * chip auto-detection via READ_REG(0x40001000), SPI_ATTACH, optional baud-rate step-up,
 * zlib-compressed flashing (FLASH_DEFL_BEGIN / DATA / END) with uncompressed fallback,
 * and post-flash hardware reset.
 */
class EspToolFlasher(
    private val transport: SerialTransport,
    private val onLog: (String) -> Unit = {},
) {
    private val frameReader = SlipFrameReader()
    private val readBuffer = ByteArray(4096)

    /**
     * Puts the attached ESP32 into ROM download mode and detects its chip family.
     */
    suspend fun probeChip(): Esp32ChipFamily? {
        enterBootloader()
        syncWithRetries()
        val magic = readRegister(EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR)
        val detected = EspProtocol.detectChipFromMagic(magic)
        onLog(
            "Chip magic 0x${(magic.toLong() and 0xFFFFFFFFL).toString(16).uppercase()} -> ${detected?.label ?: "Unknown ESP32"}",
        )
        return detected
    }

    /**
     * Flashes a single firmware image starting at [flashOffset] (e.g. 0x10000 or 0x0).
     */
    suspend fun flashFirmware(
        firmwareBytes: ByteArray,
        flashOffset: Int,
        targetBaudRate: Int = 460800,
        useCompression: Boolean = true,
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
        onProgress = onProgress,
    )

    /**
     * Flashes one or more [FlashSegmentImage] parts in a single ESP32 ROM bootloader session
     * (e.g., Bootloader @ 0x1000, Partitions @ 0x8000, Boot App0 @ 0xE000, App @ 0x10000).
     */
    suspend fun flashSegments(
        segments: List<FlashSegmentImage>,
        targetBaudRate: Int = 460800,
        useCompression: Boolean = true,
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

        val totalBytesAll = segments.sumOf { it.bytes.size }.coerceAtLeast(1)
        val totalParts = segments.size

        onProgress(
            FlashProgress(
                stage = FlashStage.CONNECTING_BOOTLOADER,
                fraction = 0.04f,
                message = "Entering ESP32 ROM bootloader...",
                totalBytes = totalBytesAll,
                totalParts = totalParts,
            ),
        )
        enterBootloader()
        syncWithRetries()

        onProgress(
            FlashProgress(
                stage = FlashStage.DETECTING_CHIP,
                fraction = 0.09f,
                message = "Identifying ESP32 chip family...",
                totalBytes = totalBytesAll,
                totalParts = totalParts,
            ),
        )
        val magic = readRegister(EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR)
        val detectedChip = EspProtocol.detectChipFromMagic(magic)
        onLog(
            "Connected to ${detectedChip?.label ?: "ESP32"} " +
                "(magic 0x${(magic.toLong() and 0xFFFFFFFFL).toString(16).uppercase()})",
        )

        attachSpiFlash()

        if (!transport.isNativeEspUsb && targetBaudRate > 115200) {
            runCatching {
                changeBaudRate(targetBaudRate)
            }.onFailure { err ->
                onLog("Baud step-up to $targetBaudRate skipped (${err.message}); continuing at 115200")
            }
        }

        val startTimeMs = System.currentTimeMillis()
        var completedBytesBeforePart = 0

        segments.forEachIndexed { index, segment ->
            val partNum = index + 1
            val isLastPart = index == segments.lastIndex
            val offsetHex = "0x${segment.flashOffset.toString(16).uppercase()}"
            onLog("[$partNum/$totalParts] Flashing ${segment.label} (${segment.bytes.size} B) -> $offsetHex")

            if (useCompression) {
                flashDeflatedPart(
                    segment = segment,
                    partNum = partNum,
                    totalParts = totalParts,
                    isLastPart = isLastPart,
                    completedBytesBeforePart = completedBytesBeforePart,
                    totalBytesAll = totalBytesAll,
                    detectedChip = detectedChip,
                    startTimeMs = startTimeMs,
                    onProgress = onProgress,
                )
            } else {
                flashUncompressedPart(
                    segment = segment,
                    partNum = partNum,
                    totalParts = totalParts,
                    isLastPart = isLastPart,
                    completedBytesBeforePart = completedBytesBeforePart,
                    totalBytesAll = totalBytesAll,
                    detectedChip = detectedChip,
                    startTimeMs = startTimeMs,
                    onProgress = onProgress,
                )
            }
            completedBytesBeforePart += segment.bytes.size
        }

        onProgress(
            FlashProgress(
                stage = FlashStage.RESETTING_BOARD,
                fraction = 0.98f,
                message = "Hard resetting board via RTS...",
                detectedChip = detectedChip,
                bytesWritten = totalBytesAll,
                totalBytes = totalBytesAll,
                currentPartIndex = totalParts,
                totalParts = totalParts,
            ),
        )
        hardReset()

        val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
        val avgKbps = (totalBytesAll / 1024f) / elapsedSec
        onLog(
            "Flash complete ($totalParts part(s), $totalBytesAll bytes in " +
                "${"%.1f".format(elapsedSec)}s, ${"%.1f".format(avgKbps)} KB/s) ★",
        )
        onProgress(
            FlashProgress(
                stage = FlashStage.SUCCESS,
                fraction = 1f,
                message = "Flashed $totalParts part(s) & rebooted ★",
                detectedChip = detectedChip,
                bytesWritten = totalBytesAll,
                totalBytes = totalBytesAll,
                speedKbps = avgKbps,
                currentPartIndex = totalParts,
                totalParts = totalParts,
            ),
        )
        return detectedChip
    }

    suspend fun enterBootloader() {
        transport.setBaudRate(115200)
        transport.purgeInput()
        frameReader.reset()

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
        detectedChip: Esp32ChipFamily?,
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
                fraction = 0.12f + (completedBytesBeforePart.toFloat() / totalBytesAll.toFloat()) * 0.84f,
                message = "Part $partNum/$totalParts: Erasing ${segment.label} @ $offsetHex...",
                detectedChip = detectedChip,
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
                    fraction = (0.12f + overallRatio * 0.84f).coerceIn(0f, 0.96f),
                    message = "Part $partNum/$totalParts ${segment.label} ($seq/$numBlocks, ${"%.0f".format(speedKbps)} KB/s)",
                    detectedChip = detectedChip,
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
        detectedChip: Esp32ChipFamily?,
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
                    fraction = (0.12f + overallRatio * 0.84f).coerceIn(0f, 0.96f),
                    message = "Part $partNum/$totalParts ${segment.label} ($seq/$numBlocks, ${"%.0f".format(speedKbps)} KB/s)",
                    detectedChip = detectedChip,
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
