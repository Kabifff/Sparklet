// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.EspWebToolsManifestParser
import com.sparklet.app.data.FlashHistoryCodec
import com.sparklet.app.data.FlashHistoryEntry
import com.sparklet.app.flasher.EspProtocol
import com.sparklet.app.flasher.EspToolFlasher
import com.sparklet.app.flasher.FlashSegmentImage
import com.sparklet.app.flasher.ImprovProtocol
import com.sparklet.app.flasher.ImprovSerialProvisioner
import com.sparklet.app.flasher.ImprovStreamParser
import com.sparklet.app.flasher.SerialTransport
import com.sparklet.app.flasher.SlipCodec
import com.sparklet.app.flasher.SlipFrameReader
import com.sparklet.app.ui.feedback.RetroFeedbackEngine
import com.sparklet.app.ui.main.SerialLogFormatter
import com.sparklet.app.ui.main.SerialLogSeverity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.zip.Inflater

class SparkletPowerToolsTest {
    @Test
    fun improvStreamParserExtractsPacketsInterleavedWithUartLogs() = runTest {
        val stateProvisioning = ImprovProtocol.buildPacket(
            ImprovProtocol.TYPE_CURRENT_STATE,
            byteArrayOf(ImprovProtocol.STATE_PROVISIONING),
        )
        val stateProvisioned = ImprovProtocol.buildPacket(
            ImprovProtocol.TYPE_CURRENT_STATE,
            byteArrayOf(ImprovProtocol.STATE_PROVISIONED),
        )
        val urlBytes = "http://192.168.1.42/".toByteArray(Charsets.UTF_8)
        val rpcResultPayload = byteArrayOf(
            ImprovProtocol.RPC_SEND_WIFI,
            (1 + urlBytes.size).toByte(),
            urlBytes.size.toByte(),
        ) + urlBytes
        val rpcResult = ImprovProtocol.buildPacket(ImprovProtocol.TYPE_RPC_RESULT, rpcResultPayload)

        val noisyStream = "I (120) wifi: starting...\r\n".toByteArray() +
            stateProvisioning +
            "I (450) wifi: got ip\r\n".toByteArray() +
            stateProvisioned +
            rpcResult

        val parser = ImprovStreamParser()
        val parsed = parser.feed(noisyStream)
        assertEquals(3, parsed.size)
        assertEquals(ImprovProtocol.TYPE_CURRENT_STATE, parsed[0].type)
        assertEquals(ImprovProtocol.TYPE_RPC_RESULT, parsed[2].type)
        assertEquals(listOf("http://192.168.1.42/"), ImprovProtocol.parseRpcStrings(parsed[2].payload))

        // End-to-end ImprovSerialProvisioner test
        val mockTransport = object : SerialTransport {
            override val deviceName = "Mock Improv ESP32"
            override val isNativeEspUsb = false
            val replyQueue = ArrayDeque<Byte>()
            override fun setBaudRate(baudRate: Int) = Unit
            override fun setDtr(enabled: Boolean) = Unit
            override fun setRts(enabled: Boolean) = Unit
            override fun purgeInput() = replyQueue.clear()
            override fun write(data: ByteArray, timeoutMs: Int) {
                // Verify valid Improv Wi-Fi packet was written
                val reqPackets = ImprovStreamParser().feed(data)
                assertEquals(1, reqPackets.size)
                assertEquals(ImprovProtocol.TYPE_RPC_COMMAND, reqPackets[0].type)
                for (b in noisyStream) replyQueue.addLast(b)
            }
            override fun read(buffer: ByteArray, timeoutMs: Int): Int {
                var c = 0
                while (c < buffer.size && replyQueue.isNotEmpty()) buffer[c++] = replyQueue.removeFirst()
                return c
            }
        }

        val result = ImprovSerialProvisioner(mockTransport).provisionWifi("SpaceNet", "rocket1957")
        assertTrue(result.provisioned)
        assertEquals("http://192.168.1.42/", result.deviceUrl)
    }

    @Test
    fun espWebToolsManifestParserResolvesRelativeMultiPartPathsAndOffsets() {
        val manifestJson = """
            {
              "name": "Atomic Weather Station",
              "version": "2.4.0",
              "builds": [
                {
                  "chipFamily": "ESP32-S3",
                  "parts": [
                    { "path": "bins/bootloader.bin", "offset": 0 },
                    { "path": "bins/partitions.bin", "offset": 32768 },
                    { "path": "bins/firmware.bin", "offset": 65536 }
                  ]
                },
                {
                  "chipFamily": "ESP8266",
                  "parts": [
                    { "path": "bins/esp8266.bin", "offset": 0 }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsed = EspWebToolsManifestParser.parseManifestOrCatalog(
            json = manifestJson,
            sourceUrl = "https://example.org/releases/manifest.json",
        )
        assertEquals(1, parsed.size)
        val build = parsed.first()
        assertEquals(Esp32ChipFamily.ESP32_S3, build.chip)
        assertTrue(build.isMultiPart)
        assertEquals(3, build.resolvedSegments().size)
        assertEquals("0x0 → 0x8000 → 0x10000", build.offsetSummary())
        assertEquals(
            "https://example.org/releases/bins/firmware.bin",
            build.resolvedSegments()[2].sourceLocation,
        )
    }

    @Test
    fun flashHistoryCodecRoundTripsMissionLogEntries() {
        val entries = listOf(
            FlashHistoryEntry(
                action = "Flash",
                firmwareName = "WLED Complete Install (ESP32)",
                version = "v16.1.0",
                chipLabel = "ESP32",
                macAddress = "AA:BB:CC:DD:EE:FF",
                partCount = 4,
                md5Verified = true,
                success = true,
                detail = "0x1000 → 0x8000 → 0xE000 → 0x10000",
            ),
        )
        val decoded = FlashHistoryCodec.decode(FlashHistoryCodec.encode(entries))
        assertEquals(1, decoded.size)
        assertEquals("AA:BB:CC:DD:EE:FF", decoded[0].macAddress)
        assertTrue(decoded[0].md5Verified)
        assertEquals(4, decoded[0].partCount)
    }

    @Test
    fun serialLogFormatterStripsAnsiAndClassifiesEspIdfSeverities() {
        val rawErr = "\u001B[0;31mE (1042) wifi: Auth expired\u001B[0m"
        val cleanErr = SerialLogFormatter.cleanLine(rawErr)
        assertEquals("E (1042) wifi: Auth expired", cleanErr)
        assertEquals(SerialLogSeverity.ERROR, SerialLogFormatter.classify(cleanErr))
        assertEquals(SerialLogSeverity.WARN, SerialLogFormatter.classify("W (55) nvs: partition full"))
        assertEquals(SerialLogSeverity.INFO, SerialLogFormatter.classify("I (12) boot: ESP-IDF v5.3"))
        assertEquals(SerialLogSeverity.DEBUG, SerialLogFormatter.classify("rst:0x1 (POWERON_RESET)"))
    }

    @Test
    fun retroSoundSynthesizerProducesNonEmptyBoundedPcmWaveforms() {
        val click = RetroFeedbackEngine.synthesizeSwitchClick()
        val chime = RetroFeedbackEngine.synthesizeSpaceAgeChime()
        val alert = RetroFeedbackEngine.synthesizeRetroAlert()
        assertTrue(click.isNotEmpty() && click.any { it != 0.toShort() })
        assertTrue(chime.size > 5000 && chime.any { it != 0.toShort() })
        assertTrue(alert.size > 2000 && alert.any { it != 0.toShort() })
    }

    @Test
    fun flasherSupportsEfuseMacProbeEraseBackupAndHardwareMd5Verification() = runTest {
        val simRom = FullFeaturedMockEsp32Rom()
        val flasher = EspToolFlasher(simRom)

        // 1. Probe chip info & eFuse MAC
        val info = flasher.probeChipInfo()
        assertEquals(Esp32ChipFamily.ESP32_S3, info.chipFamily)
        assertEquals("24:6F:28:11:22:33", info.macAddress)

        // 2. Flash with NVS wipe + hardware SPI_FLASH_MD5 verification
        val fw = ByteArray(8192) { idx -> ((idx * 29 + 11) and 0xFF).toByte() }
        var sawMd5Verified = false
        flasher.flashSegments(
            segments = listOf(FlashSegmentImage("Application", 0x10000, fw)),
            eraseNvsFirst = true,
            verifyMd5 = true,
            onProgress = { if (it.md5Verified) sawMd5Verified = true },
        )
        assertTrue(sawMd5Verified)
        assertTrue(simRom.erasedRegions.any { it.first == EspProtocol.NVS_DEFAULT_OFFSET })

        // 3. Backup / dump flash region via READ_FLASH_SLOW
        val (_, backupBytes) = flasher.readFlashRegion(startOffset = 0x10000, sizeBytes = 4096)
        assertEquals(4096, backupBytes.size)
        assertArrayEquals(fw.copyOfRange(0, 4096), backupBytes)

        // 4. Standalone region erase
        flasher.eraseFlashRegion(startOffset = 0x9000, sizeBytes = 0x5000, label = "NVS")
        assertTrue(simRom.erasedRegions.count { it.first == 0x9000 } >= 2)
    }

    /**
     * Full-featured simulated ESP32-S3 ROM bootloader supporting eFuse MAC reads,
     * erase regions, zlib flashing, SPI_FLASH_MD5, and READ_FLASH_SLOW backups.
     */
    private class FullFeaturedMockEsp32Rom : SerialTransport {
        override val deviceName = "Mock Pro ESP32-S3"
        override val isNativeEspUsb = false

        val erasedRegions = mutableListOf<Pair<Int, Int>>()
        private val flashMemory = ByteArray(128 * 1024) { 0xFF.toByte() }
        private var activeDeflOffset = 0
        private val deflStream = ByteArrayOutputStream()
        private val reader = SlipFrameReader()
        private val replyQueue = ArrayDeque<Byte>()

        override fun setBaudRate(baudRate: Int) = Unit
        override fun setDtr(enabled: Boolean) = Unit
        override fun setRts(enabled: Boolean) = Unit
        override fun purgeInput() = replyQueue.clear()

        override fun write(data: ByteArray, timeoutMs: Int) {
            for (frame in reader.feed(data, data.size)) handleFrame(frame)
        }

        override fun read(buffer: ByteArray, timeoutMs: Int): Int {
            var n = 0
            while (n < buffer.size && replyQueue.isNotEmpty()) buffer[n++] = replyQueue.removeFirst()
            return n
        }

        private fun handleFrame(frame: ByteArray) {
            val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
            buf.get()
            val cmd = buf.get()
            val size = buf.short.toInt() and 0xFFFF
            buf.int // checksum
            val payload = ByteArray(size)
            buf.get(payload)

            when (cmd) {
                EspProtocol.CMD_SYNC -> sendOk(cmd, 0)
                EspProtocol.CMD_READ_REG -> {
                    val addr = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val value = when (addr) {
                        EspProtocol.CHIP_DETECT_MAGIC_REG_ADDR -> 0x00000009 // ESP32-S3
                        0x60007044L -> 0x28112233 // word0 for MAC 24:6F:28:11:22:33
                        0x60007048L -> 0x0000246F // word1 for MAC 24:6F:28:11:22:33
                        else -> 0
                    }
                    sendOk(cmd, value)
                }
                EspProtocol.CMD_SPI_ATTACH, EspProtocol.CMD_CHANGE_BAUDRATE -> sendOk(cmd, 0)
                EspProtocol.CMD_FLASH_BEGIN -> {
                    val p = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val eraseSize = p.int
                    p.int // numBlocks
                    p.int // blockSize
                    val offset = p.int
                    erasedRegions.add(offset to eraseSize)
                    sendOk(cmd, 0)
                }
                EspProtocol.CMD_FLASH_DEFL_BEGIN -> {
                    val p = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    p.int
                    p.int
                    p.int
                    activeDeflOffset = p.int
                    deflStream.reset()
                    sendOk(cmd, 0)
                }
                EspProtocol.CMD_FLASH_DEFL_DATA -> {
                    deflStream.write(payload, 16, payload.size - 16)
                    // Inflate incrementally into simulated flash memory once finished
                    runCatching {
                        val inflated = inflate(deflStream.toByteArray())
                        System.arraycopy(inflated, 0, flashMemory, activeDeflOffset, inflated.size)
                    }
                    sendOk(cmd, 0)
                }
                EspProtocol.CMD_SPI_FLASH_MD5 -> {
                    val p = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val offset = p.int
                    val length = p.int
                    val slice = flashMemory.copyOfRange(offset, offset + length)
                    val asciiMd5 = EspProtocol.md5Hex(slice).toByteArray(Charsets.US_ASCII)
                    sendOk(cmd, 0, asciiMd5)
                }
                EspProtocol.CMD_READ_FLASH_SLOW -> {
                    val p = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val offset = p.int
                    val length = p.int
                    val slice = flashMemory.copyOfRange(offset, offset + length)
                    sendOk(cmd, 0, slice)
                }
                EspProtocol.CMD_FLASH_DEFL_END, EspProtocol.CMD_FLASH_END -> sendOk(cmd, 0)
                else -> sendOk(cmd, 0)
            }
        }

        private fun sendOk(cmd: Byte, value: Int, extraBody: ByteArray = ByteArray(0)) {
            val statusTail = byteArrayOf(0x00, 0x00, 0x00, 0x00)
            val body = extraBody + statusTail
            val raw = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(EspProtocol.DIR_RESPONSE)
                .put(cmd)
                .putShort(body.size.toShort())
                .putInt(value)
                .put(body)
                .array()
            for (b in SlipCodec.encode(raw)) replyQueue.addLast(b)
        }

        private fun inflate(compressed: ByteArray): ByteArray {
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
    }
}
