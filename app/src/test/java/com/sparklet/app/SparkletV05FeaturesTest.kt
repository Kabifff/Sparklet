// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.FlashSegment
import com.sparklet.app.data.ProfileShareCodec
import com.sparklet.app.data.ResourceOrigin
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.flasher.EspBinaryAnalyzer
import com.sparklet.app.flasher.EspFlashException
import com.sparklet.app.flasher.EspProtocol
import com.sparklet.app.flasher.EspStubParser
import com.sparklet.app.flasher.EspToolFlasher
import com.sparklet.app.flasher.FlashSegmentImage
import com.sparklet.app.flasher.PartitionTableParser
import com.sparklet.app.flasher.SerialTransport
import com.sparklet.app.flasher.SlipCodec
import com.sparklet.app.flasher.SlipFrameReader
import com.sparklet.app.ota.WiFiOtaClient
import com.sparklet.app.ui.components.QrCodeEncoder
import com.sparklet.app.ui.main.SerialPlotterParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.Base64

class SparkletV05FeaturesTest {

    @Test
    fun espProtocolDetectsExpandedSiliconFamiliesAndEfuseRegisters() {
        assertEquals(Esp32ChipFamily.ESP32_C2, EspProtocol.detectChipFromMagic(0x6F51306F))
        assertEquals(Esp32ChipFamily.ESP32_C5, EspProtocol.detectChipFromMagic(0x1101406F))
        assertEquals(Esp32ChipFamily.ESP32_C61, EspProtocol.detectChipFromMagic(0x33F0206F))
        assertEquals(Esp32ChipFamily.ESP32_P4, EspProtocol.detectChipFromMagic(0x0ADDBAD0))
        assertEquals(Esp32ChipFamily.ESP8266, EspProtocol.detectChipFromMagic(0xFFF0C101.toInt()))

        for (chip in Esp32ChipFamily.entries) {
            val (w0, w1) = EspProtocol.efuseMacRegistersFor(chip)
            assertTrue("Expected non-zero eFuse registers for $chip", w0 > 0L && w1 > w0)
        }
    }

    @Test
    fun espBinaryAnalyzerParsesImageHeaderAndEspIdfAppDesc() {
        val bin = ByteArray(4096)
        // Standard 0xE9 ESP image header at offset 0
        bin[0] = 0xE9.toByte()
        bin[1] = 0x03 // 3 segments
        bin[2] = 0x02 // DIO
        bin[3] = 0x2F // 4MB (2 << 4) + 80MHz (0xF)
        ByteBuffer.wrap(bin, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0x40378000)
        // Extended header chip_id = 0x0009 (ESP32-S3) at bytes +12..+13
        ByteBuffer.wrap(bin, 12, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(0x0009)

        // Place esp_app_desc_t at offset 32 (magic 0xABCD5432 LE)
        val descOffset = 32
        ByteBuffer.wrap(bin, descOffset, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0xABCD5432.toInt())
        writeAscii(bin, descOffset + 16, "v1.4.2-sparklet")
        writeAscii(bin, descOffset + 48, "sparklet_sensor")
        writeAscii(bin, descOffset + 80, "14:25:00")
        writeAscii(bin, descOffset + 96, "Dec 31 2026")
        writeAscii(bin, descOffset + 112, "v5.3.1")

        val info = EspBinaryAnalyzer.analyze(bin)
        assertTrue(info.isValidEspImage)
        assertEquals("DIO", info.spiMode)
        assertEquals("4MB", info.flashSizeLabel)
        assertEquals("80MHz", info.spiFreqMhz)
        assertEquals("0x40378000", info.entryPointHex)
        assertEquals(Esp32ChipFamily.ESP32_S3, info.chipFromHeader)
        assertEquals("sparklet_sensor", info.projectName)
        assertEquals("v1.4.2-sparklet", info.appVersion)
        assertEquals("Dec 31 2026", info.compileDate)
        assertEquals("14:25:00", info.compileTime)
        assertEquals("v5.3.1", info.idfVersion)
        assertFalse(info.isMergedFactoryImage)
    }

    @Test
    fun segmentOverlapGuardDetectsCollidingPartsAndBlocksFlash() = runTest {
        val clean = listOf(
            FlashSegmentImage("Bootloader", 0x1000, ByteArray(0x4000)),
            FlashSegmentImage("Partitions", 0x8000, ByteArray(0x1000)),
            FlashSegmentImage("App", 0x10000, ByteArray(0x8000)),
        )
        assertTrue(EspBinaryAnalyzer.detectSegmentOverlaps(clean).isEmpty())

        val overlapping = listOf(
            FlashSegmentImage("Bootloader", 0x1000, ByteArray(0x8000)), // ends at 0x9000 > 0x8000!
            FlashSegmentImage("Partitions", 0x8000, ByteArray(0x1000)),
        )
        val detected = EspBinaryAnalyzer.detectSegmentOverlaps(overlapping)
        assertEquals(1, detected.size)
        assertTrue(detected.first().message().contains("Bootloader"))
        assertTrue(detected.first().message().contains("Partitions"))

        // Verify EspToolFlasher refuses to even touch the serial transport on overlap
        val transport = V05MockEspTransport()
        val flasher = EspToolFlasher(transport)
        var threw = false
        try {
            flasher.flashSegments(overlapping)
        } catch (e: EspFlashException) {
            threw = e.message?.contains("Address overlap") == true
        }
        assertTrue("Expected flashSegments to reject overlapping segments", threw)
        assertEquals(0, transport.commandsReceived.size)
    }

    @Test
    fun partitionTableParserAndFlasherReadLivePartitionTable() = runTest {
        val rawTable = ByteArray(PartitionTableParser.PARTITION_TABLE_READ_SIZE) { 0xFF.toByte() }
        val entries = listOf(
            PartitionTableParser.encodeEntry(0x01, 0x02, 0x9000, 0x5000, "nvs"),
            PartitionTableParser.encodeEntry(0x01, 0x00, 0xE000, 0x2000, "otadata"),
            PartitionTableParser.encodeEntry(0x00, 0x10, 0x10000, 0x140000, "app0"),
            PartitionTableParser.encodeEntry(0x01, 0x82, 0x150000, 0xB0000, "spiffs", encrypted = true),
        )
        entries.forEachIndexed { idx, bytes ->
            System.arraycopy(bytes, 0, rawTable, idx * 32, 32)
        }
        // MD5 sentinel 0xEB 0xEB after entries
        rawTable[entries.size * 32] = 0xEB.toByte()
        rawTable[entries.size * 32 + 1] = 0xEB.toByte()

        val parsed = PartitionTableParser.parse(rawTable, assumedFlashSizeBytes = 4 * 1024 * 1024)
        assertEquals(4, parsed.entries.size)
        assertEquals("nvs", parsed.entries[0].label)
        assertEquals("data", parsed.entries[0].typeName)
        assertEquals("nvs", parsed.entries[0].subtypeName)
        assertEquals("0x9000", parsed.entries[0].offsetHex)
        assertEquals("app0", parsed.entries[2].label)
        assertEquals("ota_0", parsed.entries[2].subtypeName)
        assertTrue(parsed.entries[3].encrypted)
        assertEquals("spiffs", parsed.entries[3].subtypeName)
        assertTrue(parsed.unallocatedBytes > 0)

        // End-to-end readPartitionTable over mock ROM transport
        val transport = V05MockEspTransport(partitionTableRegion = rawTable)
        val flasher = EspToolFlasher(transport)
        val (chipInfo, liveTable) = flasher.readPartitionTable(manualBootMode = true)
        assertEquals(Esp32ChipFamily.ESP32_C6, chipInfo.chipFamily)
        assertEquals(4, liveTable.entries.size)
        assertEquals("spiffs", liveTable.entries.last().label)
        // Manual Boot Mode must NOT toggle DTR/RTS during bootloader entry!
        assertEquals(0, transport.dtrRtsToggleCountDuringBoot)
    }

    @Test
    fun ramStubParserAndUploadRamStubSendMemCommandsAndAwaitOhai() = runTest {
        val textBytes = ByteArray(128) { idx -> (idx xor 0x5A).toByte() }
        val dataBytes = ByteArray(32) { idx -> (idx + 1).toByte() }
        val stubJson = """
            {
              "entry": 1074266112,
              "text_start": 1074266112,
              "text": "${Base64.getEncoder().encodeToString(textBytes)}",
              "data_start": 1073741824,
              "data": "${Base64.getEncoder().encodeToString(dataBytes)}"
            }
        """.trimIndent()

        val stub = EspStubParser.parseJson(stubJson)
        assertEquals(0x40080000, stub.entryAddress)
        assertArrayEquals(textBytes, stub.textBytes)
        assertArrayEquals(dataBytes, stub.dataBytes)

        val transport = V05MockEspTransport()
        val flasher = EspToolFlasher(transport)
        flasher.uploadRamStub(stub)

        assertTrue(transport.commandsReceived.contains(EspProtocol.CMD_MEM_BEGIN))
        assertTrue(transport.commandsReceived.contains(EspProtocol.CMD_MEM_DATA))
        assertTrue(transport.commandsReceived.contains(EspProtocol.CMD_MEM_END))
        assertArrayEquals(textBytes, transport.uploadedRamSections[0x40080000])
        assertArrayEquals(dataBytes, transport.uploadedRamSections[0x40000000])
    }

    @Test
    fun serialPlotterParserHandlesLabeledAndCsvTelemetryAndIgnoresBootLogs() {
        val labeled = SerialPlotterParser.parseLine("temp:24.75, hum=51.2 rssi:-68")
        assertEquals(3, labeled.size)
        assertEquals(24.75f, labeled["temp"]!!, 0.001f)
        assertEquals(51.2f, labeled["hum"]!!, 0.001f)
        assertEquals(-68f, labeled["rssi"]!!, 0.001f)

        val csv = SerialPlotterParser.parseLine("12.5, 48.2, 1024")
        assertEquals(3, csv.size)
        assertEquals(12.5f, csv["CH1"]!!, 0.001f)
        assertEquals(48.2f, csv["CH2"]!!, 0.001f)
        assertEquals(1024f, csv["CH3"]!!, 0.001f)

        assertTrue(SerialPlotterParser.parseLine("I (421) boot: ESP-IDF v5.3").isEmpty())
        assertTrue(SerialPlotterParser.parseLine("[TX] Status 0").isEmpty())
    }

    @Test
    fun profileShareCodecRoundTripsMultiPartDeepLinkAndJson() {
        val original = Esp32Resource(
            id = "wled-s3",
            name = "WLED Atomic S3",
            version = "v0.15.0",
            chip = Esp32ChipFamily.ESP32_S3,
            category = "LEDs",
            summary = "4-part workshop LED build",
            sourceType = ResourceSourceType.REMOTE_URL,
            sourceLocation = "https://example.com/wled.bin",
            flashOffset = "0x10000",
            license = "MIT",
            segments = listOf(
                FlashSegment("Bootloader", "0x0", ResourceSourceType.REMOTE_URL, "https://example.com/boot.bin"),
                FlashSegment("Partitions", "0x8000", ResourceSourceType.REMOTE_URL, "https://example.com/part.bin"),
                FlashSegment("App", "0x10000", ResourceSourceType.REMOTE_URL, "https://example.com/wled.bin"),
            ),
            origin = ResourceOrigin.MANUAL,
        )

        val deepLink = ProfileShareCodec.toDeepLinkUri(original)
        assertTrue(deepLink.startsWith("sparklet://profile?data="))

        val fromLink = ProfileShareCodec.decodeFromDeepLinkOrJson(deepLink)
        assertEquals("WLED Atomic S3", fromLink.name)
        assertEquals(Esp32ChipFamily.ESP32_S3, fromLink.chip)
        assertEquals(3, fromLink.segments.size)
        assertEquals("0x8000", fromLink.segments[1].flashOffset)
        assertEquals("https://example.com/wled.bin", fromLink.segments[2].sourceLocation)

        val json = ProfileShareCodec.toShareJson(original)
        val fromJson = ProfileShareCodec.decodeFromDeepLinkOrJson(json)
        assertEquals(original.name, fromJson.name)
        assertEquals(3, fromJson.segments.size)
    }

    @Test
    fun qrCodeEncoderProducesValidMatricesWithFinderPatterns() {
        val shortQr = QrCodeEncoder.encode("sparklet://profile?data=abc123")
        assertTrue("Expected at least Version 2 (25x25)", shortQr.size >= 25)
        assertEquals(shortQr.size * shortQr.size, shortQr.modules.size)
        // Top-left 7x7 finder pattern outer ring must be dark, inner 5x5 ring light, center 3x3 dark
        assertTrue(shortQr.get(0, 0))
        assertTrue(shortQr.get(6, 0))
        assertFalse(shortQr.get(1, 1))
        assertTrue(shortQr.get(3, 3))
        // Top-right and bottom-left finder centers must be dark
        assertTrue(shortQr.get(shortQr.size - 4, 3))
        assertTrue(shortQr.get(3, shortQr.size - 4))

        // Long deep link triggers Version 7+ (45x45+) with multi-block Reed-Solomon & version info
        val longPayload = "sparklet://profile?data=" + "A".repeat(220)
        val largeQr = QrCodeEncoder.encode(longPayload)
        assertTrue("Expected Version 9+ (>=53x53), got ${largeQr.size}", largeQr.size >= 53)
        assertTrue(largeQr.get(3, 3))
    }

    @Test
    fun wifiOtaClientComputesDeterministicArduinoOtaMd5AuthHash() {
        val hash = WiFiOtaClient.computeArduinoOtaAuthHash(
            password = "sparklet-secret",
            nonce = "0123456789abcdef",
            cnonce = "fedcba9876543210",
        )
        assertEquals(32, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        // Must match MD5(MD5(password):nonce:cnonce)
        val expected = EspProtocol.md5Hex(
            "${EspProtocol.md5Hex("sparklet-secret".toByteArray())}:0123456789abcdef:fedcba9876543210".toByteArray(),
        )
        assertEquals(expected, hash)
    }

    private fun writeAscii(target: ByteArray, offset: Int, text: String) {
        val bytes = text.toByteArray(Charsets.US_ASCII)
        System.arraycopy(bytes, 0, target, offset, bytes.size)
        target[offset + bytes.size] = 0
    }

    private class V05MockEspTransport(
        private val partitionTableRegion: ByteArray = ByteArray(PartitionTableParser.PARTITION_TABLE_READ_SIZE),
    ) : SerialTransport {
        override val deviceName: String = "Mock ESP32-C6"
        override val isNativeEspUsb: Boolean = false
        val commandsReceived = mutableListOf<Byte>()
        val uploadedRamSections = mutableMapOf<Int, ByteArray>()
        var dtrRtsToggleCountDuringBoot: Int = 0
            private set

        private val reader = SlipFrameReader()
        private val rxQueue = ArrayDeque<ByteArray>()
        private var hasSynced = false
        private var activeRamStart = 0
        private var activeRamBuf = ByteArrayOutputStream()

        override fun setBaudRate(baudRate: Int) = Unit
        override fun setDtr(enabled: Boolean) {
            if (!hasSynced) dtrRtsToggleCountDuringBoot++
        }
        override fun setRts(enabled: Boolean) {
            if (!hasSynced) dtrRtsToggleCountDuringBoot++
        }
        override fun purgeInput() = Unit

        override fun write(data: ByteArray, timeoutMs: Int) {
            for (frame in reader.feed(data, data.size)) {
                handleCommand(frame)
            }
        }

        override fun read(buffer: ByteArray, timeoutMs: Int): Int {
            val next = rxQueue.pollFirst() ?: return 0
            val count = minOf(buffer.size, next.size)
            System.arraycopy(next, 0, buffer, 0, count)
            if (count < next.size) {
                rxQueue.addFirst(next.copyOfRange(count, next.size))
            }
            return count
        }

        private fun handleCommand(frame: ByteArray) {
            if (frame.size < 8 || frame[0] != EspProtocol.DIR_REQUEST) return
            val cmd = frame[1]
            commandsReceived.add(cmd)
            val payloadSize = ByteBuffer.wrap(frame, 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val payload = frame.copyOfRange(8, (8 + payloadSize).coerceAtMost(frame.size))

            when (cmd) {
                EspProtocol.CMD_SYNC -> {
                    hasSynced = true
                    enqueueOk(cmd, 0)
                }
                EspProtocol.CMD_READ_REG -> {
                    val addr = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val value = when (addr) {
                        EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR -> 0x2CE0806F // ESP32-C6
                        0x600B0844L -> 0x33445566
                        0x600B0848L -> 0x00001122
                        else -> 0
                    }
                    enqueueOk(cmd, value)
                }
                EspProtocol.CMD_SPI_ATTACH -> enqueueOk(cmd, 0)
                EspProtocol.CMD_READ_FLASH_SLOW -> {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val addr = buf.int
                    val len = buf.int
                    val rel = (addr - PartitionTableParser.PARTITION_TABLE_OFFSET).coerceAtLeast(0)
                    val chunk = ByteArray(len) { i ->
                        val idx = rel + i
                        if (idx in partitionTableRegion.indices) partitionTableRegion[idx] else 0xFF.toByte()
                    }
                    val body = chunk + byteArrayOf(0, 0, 0, 0)
                    enqueueResponse(cmd, 0, body)
                }
                EspProtocol.CMD_MEM_BEGIN -> {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    buf.int // size
                    buf.int // blocks
                    buf.int // blockSize
                    activeRamStart = buf.int
                    activeRamBuf = ByteArrayOutputStream()
                    enqueueOk(cmd, 0)
                }
                EspProtocol.CMD_MEM_DATA -> {
                    val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val len = buf.int
                    activeRamBuf.write(payload, 16, len)
                    uploadedRamSections[activeRamStart] = activeRamBuf.toByteArray()
                    enqueueOk(cmd, 0)
                }
                EspProtocol.CMD_MEM_END -> {
                    enqueueOk(cmd, 0)
                    // Stub emits "OHAI" SLIP banner upon execution
                    rxQueue.addLast(SlipCodec.encode("OHAI".toByteArray(Charsets.US_ASCII)))
                }
                else -> enqueueOk(cmd, 0)
            }
        }

        private fun enqueueOk(cmd: Byte, value: Int) {
            enqueueResponse(cmd, value, byteArrayOf(0, 0, 0, 0))
        }

        private fun enqueueResponse(cmd: Byte, value: Int, body: ByteArray) {
            val packet = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            packet.put(EspProtocol.DIR_RESPONSE)
            packet.put(cmd)
            packet.putShort(body.size.toShort())
            packet.putInt(value)
            packet.put(body)
            rxQueue.addLast(SlipCodec.encode(packet.array()))
        }
    }
}
