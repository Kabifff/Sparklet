// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.CatalogRepository
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32ResourceCodec
import com.sparklet.app.data.Esp32ResourceValidator
import com.sparklet.app.data.FlashSegment
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.flasher.EspProtocol
import com.sparklet.app.flasher.EspToolFlasher
import com.sparklet.app.flasher.FlashProgress
import com.sparklet.app.flasher.FlashSegmentImage
import com.sparklet.app.flasher.FlashStage
import com.sparklet.app.flasher.SerialTransport
import com.sparklet.app.flasher.SlipCodec
import com.sparklet.app.flasher.SlipFrameReader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EspToolFlasherTest {
    @Test
    fun slipCodecRoundTripsSpecialBytesAcrossFragmentedChunks() {
        val original = byteArrayOf(
            0x01,
            SlipCodec.END,
            0x42,
            SlipCodec.ESC,
            SlipCodec.ESC_END,
            SlipCodec.ESC_ESC,
            0x7F,
        )
        val encoded = SlipCodec.encode(original)
        val reader = SlipFrameReader()
        val frames = mutableListOf<ByteArray>()
        var i = 0
        while (i < encoded.size) {
            val end = minOf(i + 2, encoded.size)
            val chunk = encoded.copyOfRange(i, end)
            frames.addAll(reader.feed(chunk, chunk.size))
            i = end
        }
        assertEquals(1, frames.size)
        assertArrayEquals(original, frames.first())
    }

    @Test
    fun espProtocolDetectsAllSupportedChipMagics() {
        assertEquals(Esp32ChipFamily.ESP32, EspProtocol.detectChipFromMagic(0x00F01D83))
        assertEquals(Esp32ChipFamily.ESP32_S2, EspProtocol.detectChipFromMagic(0x000007C6))
        assertEquals(Esp32ChipFamily.ESP32_S3, EspProtocol.detectChipFromMagic(0x00000009))
        assertEquals(Esp32ChipFamily.ESP32_C3, EspProtocol.detectChipFromMagic(0x6921506F))
        assertEquals(Esp32ChipFamily.ESP32_C6, EspProtocol.detectChipFromMagic(0x2CE0806F))
        assertEquals(Esp32ChipFamily.ESP32_H2, EspProtocol.detectChipFromMagic(0xD7B73E80.toInt()))
    }

    @Test
    fun sha256HexMatchesKnownVector() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            CatalogRepository.sha256Hex(ByteArray(0)),
        )
    }

    @Test
    fun extractZipEntryFindsMatchingFactoryBinaryInsideReleaseZip() {
        val expectedBytes = ByteArray(2048) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("firmware-other-2.7.bin"))
            zos.write(byteArrayOf(1, 2, 3))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("firmware-heltec-v3-2.7.26.factory.bin"))
            zos.write(expectedBytes)
            zos.closeEntry()
        }
        val extracted = CatalogRepository.extractZipEntry(
            zipOut.toByteArray(),
            "(^|/)firmware-heltec-v3-[^/]+\\.factory\\.bin$",
        )
        assertArrayEquals(expectedBytes, extracted)
    }

    @Test
    fun multiPartValidationCatchesDuplicateOffsetsAndAcceptsValidThreePartProfile() {
        val valid = listOf(
            FlashSegment("Bootloader", "0x1000", ResourceSourceType.LOCAL_BINARY, "/tmp/bootloader.bin"),
            FlashSegment("Partitions", "0x8000", ResourceSourceType.LOCAL_BINARY, "/tmp/partitions.bin"),
            FlashSegment("Application", "0x10000", ResourceSourceType.REMOTE_URL, "https://example.com/app.bin"),
        )
        assertNull(Esp32ResourceValidator.validateMultiPart("My 3-Part ESP32 Build", valid))

        val duplicateOffsets = listOf(
            FlashSegment("Bootloader", "0x1000", ResourceSourceType.LOCAL_BINARY, "/tmp/a.bin"),
            FlashSegment("App", "1000", ResourceSourceType.LOCAL_BINARY, "/tmp/b.bin"),
        )
        assertNotNull(Esp32ResourceValidator.validateMultiPart("Bad Offsets", duplicateOffsets))
    }

    @Test
    fun liveCatalogFileDecodesCleanlyIncludingMultiPartProfiles() {
        val catalogFile = listOf(
            File("catalog/firmware-catalog.json"),
            File("../catalog/firmware-catalog.json"),
        ).firstOrNull { it.exists() }
        assertNotNull("Expected catalog/firmware-catalog.json to exist", catalogFile)
        val decoded = Esp32ResourceCodec.decodeRemoteCatalog(catalogFile!!.readText())
        assertTrue("Catalog should contain at least 20 builds", decoded.entries.size >= 20)
        val multiPartEntries = decoded.entries.filter { it.isMultiPart }
        assertTrue("Catalog should contain multi-part WLED profiles", multiPartEntries.isNotEmpty())
        assertTrue(
            "Catalog should include MicroPython, Meshtastic, and ESPHome",
            decoded.entries.any { it.id.startsWith("micropython-") } &&
                decoded.entries.any { it.id.startsWith("meshtastic-") } &&
                decoded.entries.any { it.id.startsWith("esphome-") },
        )
    }

    @Test
    fun flasherExecutesFullCompressedMultiPartRomSessionWithBitExactVerification() = runTest {
        val mockRom = MockEsp32S3RomTransport()
        val bootloader = ByteArray(4096) { idx -> ((idx * 13 + 1) and 0xFF).toByte() }
        val partitions = ByteArray(3072) { idx -> ((idx * 7 + 5) and 0xFF).toByte() }
        val app = ByteArray(24_576) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val progressEvents = mutableListOf<FlashProgress>()

        val flasher = EspToolFlasher(mockRom)
        val detected = flasher.flashSegments(
            segments = listOf(
                FlashSegmentImage("Bootloader", 0x0, bootloader),
                FlashSegmentImage("Partitions", 0x8000, partitions),
                FlashSegmentImage("Application", 0x10000, app),
            ),
            targetBaudRate = 460800,
            useCompression = true,
            onProgress = { progressEvents.add(it) },
        )

        assertEquals(Esp32ChipFamily.ESP32_S3, detected)
        assertEquals(460800, mockRom.currentBaudRate)
        assertEquals(listOf(0x0, 0x8000, 0x10000), mockRom.flashedOffsetsInOrder)
        assertEquals(1, mockRom.seenCommands.count { it == EspProtocol.CMD_SYNC })
        assertEquals(3, mockRom.seenCommands.count { it == EspProtocol.CMD_FLASH_DEFL_BEGIN })
        assertEquals(1, mockRom.seenCommands.count { it == EspProtocol.CMD_FLASH_DEFL_END })

        assertArrayEquals(bootloader, inflateZlib(mockRom.receivedByOffset.getValue(0x0).toByteArray()))
        assertArrayEquals(partitions, inflateZlib(mockRom.receivedByOffset.getValue(0x8000).toByteArray()))
        assertArrayEquals(app, inflateZlib(mockRom.receivedByOffset.getValue(0x10000).toByteArray()))

        assertEquals(FlashStage.SUCCESS, progressEvents.last().stage)
        assertEquals(1f, progressEvents.last().fraction, 0.001f)
        assertEquals(3, progressEvents.last().totalParts)
    }

    private fun inflateZlib(compressed: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(compressed)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    /**
     * In-memory simulated ESP32-S3 ROM bootloader supporting multi-part compressed flashing.
     */
    private class MockEsp32S3RomTransport : SerialTransport {
        override val deviceName: String = "Simulated ESP32-S3 (CP2102N)"
        override val isNativeEspUsb: Boolean = false

        var currentBaudRate: Int = 115200
        val flashedOffsetsInOrder = mutableListOf<Int>()
        val receivedByOffset = LinkedHashMap<Int, ByteArrayOutputStream>()
        val seenCommands = mutableListOf<Byte>()

        private var activeOffset: Int = -1
        private val requestReader = SlipFrameReader()
        private val responseQueue = ArrayDeque<Byte>()

        override fun setBaudRate(baudRate: Int) {
            currentBaudRate = baudRate
        }

        override fun setDtr(enabled: Boolean) = Unit
        override fun setRts(enabled: Boolean) = Unit
        override fun purgeInput() {
            responseQueue.clear()
        }

        override fun write(data: ByteArray, timeoutMs: Int) {
            val frames = requestReader.feed(data, data.size)
            for (frame in frames) {
                handleCommandFrame(frame)
            }
        }

        override fun read(buffer: ByteArray, timeoutMs: Int): Int {
            var count = 0
            while (count < buffer.size && responseQueue.isNotEmpty()) {
                buffer[count++] = responseQueue.removeFirst()
            }
            return count
        }

        private fun handleCommandFrame(frame: ByteArray) {
            val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
            buf.get() // direction 0x00
            val cmd = buf.get()
            val payloadSize = buf.short.toInt() and 0xFFFF
            val checksum = buf.int
            val payload = ByteArray(payloadSize)
            buf.get(payload)
            seenCommands.add(cmd)

            when (cmd) {
                EspProtocol.CMD_SYNC -> enqueueResponse(cmd, value = 0x07071220)
                EspProtocol.CMD_READ_REG -> enqueueResponse(cmd, value = 0x00000009) // ESP32-S3
                EspProtocol.CMD_SPI_ATTACH -> enqueueResponse(cmd, value = 0)
                EspProtocol.CMD_CHANGE_BAUDRATE -> enqueueResponse(cmd, value = 0)
                EspProtocol.CMD_FLASH_DEFL_BEGIN -> {
                    val p = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    p.int // eraseSize
                    p.int // numBlocks
                    p.int // blockSize
                    activeOffset = p.int
                    flashedOffsetsInOrder.add(activeOffset)
                    receivedByOffset[activeOffset] = ByteArrayOutputStream()
                    enqueueResponse(cmd, value = 0)
                }
                EspProtocol.CMD_FLASH_DEFL_DATA -> {
                    val chunk = payload.copyOfRange(16, payload.size)
                    assertEquals(EspProtocol.checksum(chunk), checksum)
                    receivedByOffset.getValue(activeOffset).write(chunk)
                    enqueueResponse(cmd, value = 0)
                }
                EspProtocol.CMD_FLASH_DEFL_END -> enqueueResponse(cmd, value = 0)
                else -> enqueueResponse(cmd, value = 0)
            }
        }

        private fun enqueueResponse(cmd: Byte, value: Int) {
            val body = byteArrayOf(0x00, 0x00, 0x00, 0x00)
            val raw = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(EspProtocol.DIR_RESPONSE)
                .put(cmd)
                .putShort(body.size.toShort())
                .putInt(value)
                .put(body)
                .array()
            val framed = SlipCodec.encode(raw)
            for (b in framed) responseQueue.addLast(b)
        }
    }
}
