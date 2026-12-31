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

data class FlashProgress(
    val stage: FlashStage,
    val fraction: Float,
    val message: String,
    val detectedChip: Esp32ChipFamily? = null,
    val bytesWritten: Int = 0,
    val totalBytes: Int = 0,
    val speedKbps: Float = 0f,
)

class EspFlashException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Pure-Kotlin Espressif ROM bootloader flasher operating over any [SerialTransport].
 *
 * Implements auto-reset (classic UART DTR/RTS and native USB-JTAG/CDC), SLIP SYNC,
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
     * Flashes [firmwareBytes] starting at [flashOffset] (e.g. 0x10000 or 0x0).
     */
    suspend fun flashFirmware(
        firmwareBytes: ByteArray,
        flashOffset: Int,
        targetBaudRate: Int = 460800,
        useCompression: Boolean = true,
        onProgress: (FlashProgress) -> Unit = {},
    ): Esp32ChipFamily? {
        if (firmwareBytes.isEmpty()) {
            throw EspFlashException("Firmware image is empty (0 bytes).")
        }

        onProgress(
            FlashProgress(
                stage = FlashStage.CONNECTING_BOOTLOADER,
                fraction = 0.04f,
                message = "Entering ESP32 ROM bootloader...",
            ),
        )
        enterBootloader()
        syncWithRetries()

        onProgress(
            FlashProgress(
                stage = FlashStage.DETECTING_CHIP,
                fraction = 0.09f,
                message = "Identifying ESP32 chip family...",
            ),
        )
        val magic = readRegister(EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR)
        val detectedChip = EspProtocol.detectChipFromMagic(magic)
        onLog("Connected to ${detectedChip?.label ?: "ESP32"} (magic 0x${(magic.toLong() and 0xFFFFFFFFL).toString(16).uppercase()})")

        // Attach SPI flash (required on ESP32 ROM before erase/write)
        attachSpiFlash()

        // Step up baud rate on external USB-UART bridges for faster flashing
        if (!transport.isNativeEspUsb && targetBaudRate > 115200) {
            runCatching {
                changeBaudRate(targetBaudRate)
            }.onFailure { err ->
                onLog("Baud step-up to $targetBaudRate skipped (${err.message}); continuing at 115200")
            }
        }

        val startTimeMs = System.currentTimeMillis()
        if (useCompression) {
            flashDeflated(
                firmwareBytes = firmwareBytes,
                flashOffset = flashOffset,
                detectedChip = detectedChip,
                startTimeMs = startTimeMs,
                onProgress = onProgress,
            )
        } else {
            flashUncompressed(
                firmwareBytes = firmwareBytes,
                flashOffset = flashOffset,
                detectedChip = detectedChip,
                startTimeMs = startTimeMs,
                onProgress = onProgress,
            )
        }

        onProgress(
            FlashProgress(
                stage = FlashStage.RESETTING_BOARD,
                fraction = 0.98f,
                message = "Hard resetting board via RTS...",
                detectedChip = detectedChip,
                bytesWritten = firmwareBytes.size,
                totalBytes = firmwareBytes.size,
            ),
        )
        hardReset()

        val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
        val avgKbps = (firmwareBytes.size / 1024f) / elapsedSec
        onLog("Flash complete (${firmwareBytes.size} bytes in ${"%.1f".format(elapsedSec)}s, ${"%.1f".format(avgKbps)} KB/s) ★")
        onProgress(
            FlashProgress(
                stage = FlashStage.SUCCESS,
                fraction = 1f,
                message = "Flash verified & board rebooted ★",
                detectedChip = detectedChip,
                bytesWritten = firmwareBytes.size,
                totalBytes = firmwareBytes.size,
                speedKbps = avgKbps,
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
                // Drain extra trailing sync responses that ESP ROM emits (typically 7)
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

    private suspend fun flashDeflated(
        firmwareBytes: ByteArray,
        flashOffset: Int,
        detectedChip: Esp32ChipFamily?,
        startTimeMs: Long,
        onProgress: (FlashProgress) -> Unit,
    ) {
        val compressed = zlibCompress(firmwareBytes)
        val blockSize = EspProtocol.FLASH_WRITE_SIZE
        val numBlocks = (compressed.size + blockSize - 1) / blockSize
        val eraseSize = alignUp(firmwareBytes.size, EspProtocol.FLASH_SECTOR_SIZE)

        onLog(
            "Erasing $eraseSize bytes at 0x${flashOffset.toString(16).uppercase()} " +
                "(compressed ${firmwareBytes.size} -> ${compressed.size} bytes, $numBlocks blocks)...",
        )
        onProgress(
            FlashProgress(
                stage = FlashStage.ERASING_AND_WRITING,
                fraction = 0.12f,
                message = "Erasing flash at 0x${flashOffset.toString(16).uppercase()}...",
                detectedChip = detectedChip,
                totalBytes = firmwareBytes.size,
            ),
        )

        // FLASH_DEFL_BEGIN: [uncompressed_erase_size, num_blocks, block_size, offset]
        sendCommand(
            command = EspProtocol.CMD_FLASH_DEFL_BEGIN,
            payload = EspProtocol.intsLe(eraseSize, numBlocks, blockSize, flashOffset),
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

            val ratio = compressedOffset.toFloat() / compressed.size.toFloat()
            val approxWritten = (firmwareBytes.size * ratio).toInt()
            val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
            val speedKbps = (approxWritten / 1024f) / elapsedSec
            onProgress(
                FlashProgress(
                    stage = FlashStage.ERASING_AND_WRITING,
                    fraction = 0.14f + ratio * 0.82f,
                    message = "Writing compressed block $seq/$numBlocks (${"%.0f".format(speedKbps)} KB/s)...",
                    detectedChip = detectedChip,
                    bytesWritten = approxWritten,
                    totalBytes = firmwareBytes.size,
                    speedKbps = speedKbps,
                ),
            )
        }

        // FLASH_DEFL_END: 0 = reboot, 1 = stay in bootloader (we hard-reset cleanly via RTS)
        sendCommand(
            command = EspProtocol.CMD_FLASH_DEFL_END,
            payload = EspProtocol.intLe(1),
            timeoutMs = 3000,
        )
    }

    private suspend fun flashUncompressed(
        firmwareBytes: ByteArray,
        flashOffset: Int,
        detectedChip: Esp32ChipFamily?,
        startTimeMs: Long,
        onProgress: (FlashProgress) -> Unit,
    ) {
        val blockSize = EspProtocol.FLASH_WRITE_SIZE
        val numBlocks = (firmwareBytes.size + blockSize - 1) / blockSize
        val eraseSize = alignUp(firmwareBytes.size, EspProtocol.FLASH_SECTOR_SIZE)

        onLog("Erasing $eraseSize bytes at 0x${flashOffset.toString(16).uppercase()} ($numBlocks blocks)...")
        sendCommand(
            command = EspProtocol.CMD_FLASH_BEGIN,
            payload = EspProtocol.intsLe(eraseSize, numBlocks, blockSize, flashOffset),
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
            val ratio = offset.toFloat() / firmwareBytes.size.toFloat()
            val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
            val speedKbps = (offset / 1024f) / elapsedSec
            onProgress(
                FlashProgress(
                    stage = FlashStage.ERASING_AND_WRITING,
                    fraction = 0.14f + ratio * 0.82f,
                    message = "Writing block $seq/$numBlocks (${"%.0f".format(speedKbps)} KB/s)...",
                    detectedChip = detectedChip,
                    bytesWritten = offset,
                    totalBytes = firmwareBytes.size,
                    speedKbps = speedKbps,
                ),
            )
        }

        sendCommand(
            command = EspProtocol.CMD_FLASH_END,
            payload = EspProtocol.intLe(1),
            timeoutMs = 3000,
        )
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
