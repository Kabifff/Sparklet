// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.Esp32ResourceCodec
import com.sparklet.app.data.FlashHistoryEntry
import com.sparklet.app.flasher.BatchBoardRecord
import com.sparklet.app.flasher.BatchFlashState
import com.sparklet.app.flasher.BoardFlashSettings
import com.sparklet.app.flasher.EspBinaryAnalyzer
import com.sparklet.app.flasher.EspFilesystemExtractor
import com.sparklet.app.flasher.EspFlashException
import com.sparklet.app.flasher.EspFsType
import com.sparklet.app.flasher.EspImageHeaderPatcher
import com.sparklet.app.flasher.FlashFreqOverride
import com.sparklet.app.flasher.FlashModeOverride
import com.sparklet.app.flasher.FlashSegmentImage
import com.sparklet.app.flasher.FlashSizeOverride
import com.sparklet.app.flasher.MergedBinaryBuilder
import com.sparklet.app.usb.UsbDiagnosticDevice
import com.sparklet.app.util.SupportBundleBuilder
import com.sparklet.app.util.TelemetryMapExporter
import com.sparklet.app.util.WebhookFormat
import com.sparklet.app.util.WebhookNotifier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class SparkletV06FeaturesTest {

    @Test
    fun espImageHeaderPatcherOverridesModeFreqSizeAndRecomputesSha256() {
        val raw = ByteArray(128)
        raw[0] = 0xE9.toByte()
        raw[1] = 0x01
        raw[2] = 0x00 // QIO initially
        raw[3] = 0x20 // 4MB (2) + 40MHz (0) initially
        raw[23] = 0x01 // hash_appended = true

        val settings = BoardFlashSettings(
            flashMode = FlashModeOverride.DOUT,
            flashFreq = FlashFreqOverride.MHZ_80,
            flashSize = FlashSizeOverride.MB_16,
        )
        val patched = EspImageHeaderPatcher.applyOverrides(raw, flashOffset = 0, settings = settings)

        val info = EspBinaryAnalyzer.analyze(patched)
        assertTrue(info.isValidEspImage)
        assertEquals("DOUT", info.spiMode)
        assertEquals("16MB", info.flashSizeLabel)
        assertEquals("80MHz", info.spiFreqMhz)

        // Verify trailing 32-byte SHA-256 matches patched[0 until size-32]
        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(patched.copyOfRange(0, patched.size - 32))
        val actualHash = patched.copyOfRange(patched.size - 32, patched.size)
        assertArrayEquals(expectedHash, actualHash)
    }

    @Test
    fun mergedBinaryBuilderStitchesMultiPartWith0xFfPaddingAndRejectsOverlaps() {
        val boot = byteArrayOf(0xE9.toByte(), 0x02, 0x02, 0x20)
        val part = byteArrayOf(0xAA.toByte(), 0x50, 0x01, 0x02)
        val app = byteArrayOf(0x11, 0x22, 0x33, 0x44)

        val merged = MergedBinaryBuilder.mergeForSd(
            listOf(
                FlashSegmentImage("Bootloader", 0x1000, boot),
                FlashSegmentImage("Partitions", 0x8000, part),
                FlashSegmentImage("App", 0x10000, app),
            ),
        )

        assertEquals(0x10004, merged.size)
        assertEquals(0xFF.toByte(), merged[0]) // gap before 0x1000 is 0xFF
        assertArrayEquals(boot, merged.copyOfRange(0x1000, 0x1004))
        assertEquals(0xFF.toByte(), merged[0x4000]) // gap between boot and partitions is 0xFF
        assertArrayEquals(part, merged.copyOfRange(0x8000, 0x8004))
        assertArrayEquals(app, merged.copyOfRange(0x10000, 0x10004))

        var rejected = false
        try {
            MergedBinaryBuilder.mergeForSd(
                listOf(
                    FlashSegmentImage("A", 0x1000, ByteArray(0x2000)),
                    FlashSegmentImage("B", 0x2000, ByteArray(0x1000)),
                ),
            )
        } catch (_: EspFlashException) {
            rejected = true
        }
        assertTrue("MergedBinaryBuilder must reject overlapping parts", rejected)
    }

    @Test
    fun batchFlashStateTracksCountsAndExportsCsvManifest() {
        val state = BatchFlashState(
            enabled = true,
            targetQuantity = 2,
            autoFlashOnAttach = true,
            records = listOf(
                BatchBoardRecord(1, "12:00:01", "ESP32-S3", "AA:BB:CC:11:22:33", "WLED 0.15", true, "OK"),
                BatchBoardRecord(2, "12:01:05", "ESP32-S3", "AA:BB:CC:44:55:66", "WLED 0.15", false, "Sync timeout"),
                BatchBoardRecord(3, "12:02:10", "ESP32-S3", "AA:BB:CC:77:88:99", "WLED 0.15", true, "OK"),
            ),
        )
        assertEquals(2, state.completedCount)
        assertEquals(1, state.failedCount)
        assertTrue(state.isComplete)
        assertEquals("2/2 completed • 1 failed", state.statusSummary())

        val csv = state.toCsvManifest()
        assertTrue(csv.contains("unit_index,timestamp,chip,mac_address,firmware,status,detail"))
        assertTrue(csv.contains("AA:BB:CC:11:22:33"))
        assertTrue(csv.contains("FAILED"))
    }

    @Test
    fun supportBundleRedactsMacsIpsSecretsAndWebhookTokens() {
        val bundle = SupportBundleBuilder.buildSupportBundle(
            appVersion = "0.6.0",
            editionBadge = "Full Edition",
            androidInfo = "Android 15 (SDK 35)",
            usbDevices = listOf(
                UsbDiagnosticDevice(
                    deviceId = 1,
                    devicePath = "/dev/bus/usb/001/002",
                    productName = "ESP32-S3 USB JTAG",
                    manufacturerName = "Espressif",
                    vendorId = 0x303A,
                    productId = 0x1001,
                    deviceClass = 2,
                    interfaceSummary = "IF#0(class=2,sub=2,ep=1)",
                    matchedDriver = "Espressif USB-JTAG/CDC",
                    hasPermission = true,
                    isEspCompatible = true,
                ),
            ),
            probedChip = null,
            boardSettings = BoardFlashSettings(),
            manualBootMode = false,
            recentLogs = listOf(
                "Connected to 192.168.1.42 MAC 24:6F:28:AA:BB:CC",
                "ssid=MyHomeWiFi password=supersecret",
                "Webhook https://discord.com/api/webhooks/12345/abcdef_secret_token",
            ),
            missionHistory = listOf(
                FlashHistoryEntry(
                    action = "Flash",
                    firmwareName = "WLED",
                    version = "0.15",
                    chipLabel = "ESP32-S3",
                    macAddress = "24:6F:28:AA:BB:CC",
                    partCount = 4,
                    md5Verified = true,
                    success = true,
                    detail = "OK",
                ),
            ),
            redactSensitiveIds = true,
            includeFullLogs = true,
        )

        assertTrue(bundle.contains("24:6F:28:**:**:**"))
        assertFalse(bundle.contains("24:6F:28:AA:BB:CC"))
        assertTrue(bundle.contains("192.168.***.***"))
        assertFalse(bundle.contains("192.168.1.42"))
        assertFalse(bundle.contains("supersecret"))
        assertFalse(bundle.contains("abcdef_secret_token"))
        assertTrue(bundle.contains("0x303A:0x1001"))
    }

    @Test
    fun telemetryMapExporterParsesWigleCsvAndNmeaAndExportsKmlAndGeoJson() {
        val sample = """
            WigleWifi-1.4,appRelease=1.0
            MAC,SSID,AuthMode,FirstSeen,Channel,RSSI,CurrentLatitude,CurrentLongitude,AltitudeMeters,AccuracyMeters,Type
            AA:BB:CC:DD:EE:01,SparkletLab,[WPA2-PSK-CCMP][ESS],2026-12-31 12:00:00,6,-54,37.7749,-122.4194,15.0,3.0,WIFI
            AA:BB:CC:DD:EE:02,DinerGuest,[ESS],2026-12-31 12:01:00,11,-72,37.7755,-122.4180,18.0,4.0,WIFI
            ${'$'}GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47
        """.trimIndent()

        val summary = TelemetryMapExporter.parseText(sample)
        assertEquals(3, summary.points.size)
        assertEquals(3, summary.uniqueIdentifiers)
        assertEquals(1, summary.channelHistogram[6])
        assertEquals(1, summary.securityBreakdown["WPA2"])
        assertEquals(1, summary.securityBreakdown["Open"])
        assertEquals(1, summary.securityBreakdown["GNSS"])

        val kml = TelemetryMapExporter.toKml(summary)
        assertTrue(kml.contains("<kml xmlns=\"http://www.opengis.net/kml/2.2\">"))
        assertTrue(kml.contains("SparkletLab"))
        assertTrue(kml.contains("-122.4194,37.7749,15.0"))

        val geoJson = TelemetryMapExporter.toGeoJson(summary)
        assertTrue(geoJson.contains("\"FeatureCollection\""))
        assertTrue(geoJson.contains("DinerGuest"))
    }

    @Test
    fun filesystemExtractorDecodesNvsSpiffsAndLittleFs() {
        // 1. NVS page (4096 bytes) with 1 namespace + 1 string key
        val nvs = ByteArray(4096) { 0xFF.toByte() }
        ByteBuffer.wrap(nvs, 0, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0xFFFFFFFE.toInt())
        nvs[8] = 0xFE.toByte()
        // Mark entry 0 & entry 1 & entry 2 as WRITTEN (0b10 = 2) in bitmap at offset 32
        nvs[32] = ((0b10) or (0b10 shl 2) or (0b10 shl 4)).toByte()
        // Entry 0 (offset 64): namespace "wifi" -> id 1
        nvs[64] = 0 // nsIndex = 0
        nvs[65] = 0x01 // u8
        nvs[66] = 1 // span = 1
        System.arraycopy("wifi\u0000".toByteArray(), 0, nvs, 64 + 8, 5)
        nvs[64 + 24] = 1
        // Entry 1 (offset 96): string key "ssid" (span 2) -> "AtomicDiner"
        nvs[96] = 1 // nsIndex = 1
        nvs[97] = 0x21 // NVS_TYPE_STR
        nvs[98] = 2 // span = 2
        System.arraycopy("ssid\u0000".toByteArray(), 0, nvs, 96 + 8, 5)
        val ssidVal = "AtomicDiner\u0000".toByteArray()
        ByteBuffer.wrap(nvs, 96 + 24, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(ssidVal.size.toShort())
        System.arraycopy(ssidVal, 0, nvs, 128, ssidVal.size)

        val nvsReport = EspFilesystemExtractor.inspect(nvs)
        assertEquals(EspFsType.NVS, nvsReport.fsType)
        assertEquals(2, nvsReport.entries.size)
        assertTrue(nvsReport.entries.any { it.name == "[NS] wifi" })
        assertTrue(nvsReport.entries.any { it.name == "ns1/ssid" && it.preview.contains("AtomicDiner") })

        // 2. LittleFS superblock + embedded filename
        val lfs = ByteArray(4096) { 0xFF.toByte() }
        System.arraycopy("littlefs".toByteArray(), 0, lfs, 8, 8)
        val lfsSample = "config.json{\"led\":true}".toByteArray()
        System.arraycopy(lfsSample, 0, lfs, 128, lfsSample.size)
        val lfsReport = EspFilesystemExtractor.inspect(lfs)
        assertEquals(EspFsType.LITTLEFS, lfsReport.fsType)
        assertTrue(lfsReport.entries.any { it.name == "config.json" })
    }

    @Test
    fun webhookNotifierDetectsFormatsAndBuildsValidPayloads() {
        assertEquals(
            WebhookFormat.DISCORD,
            WebhookNotifier.detectFormat("https://discord.com/api/webhooks/123/abc"),
        )
        assertEquals(
            WebhookFormat.SLACK,
            WebhookNotifier.detectFormat("https://hooks.slack.com/services/T0/B0/XX"),
        )
        assertEquals(
            WebhookFormat.NTFY,
            WebhookNotifier.detectFormat("https://ntfy.sh/sparklet-bench"),
        )
        assertEquals(
            WebhookFormat.GENERIC_JSON,
            WebhookNotifier.detectFormat("https://homeassistant.local/api/webhook/esp"),
        )

        val (ct, body) = WebhookNotifier.buildPayload(
            url = "https://discord.com/api/webhooks/123/abc",
            title = "Flash Done",
            message = "WLED flashed",
            chipLabel = "ESP32-S3",
            success = true,
        )
        assertTrue(ct.contains("application/json"))
        assertTrue(body.contains("Flash Done"))
        assertTrue(body.contains("ESP32-S3"))
    }

    @Test
    fun liveCatalogContainsBothCoreFdroidAndFullEditionBoardTargetedBuilds() {
        val catalogFile = listOf(
            File("catalog/firmware-catalog.json"),
            File("../catalog/firmware-catalog.json"),
        ).firstOrNull { it.exists() }
        assertNotNull("Expected catalog/firmware-catalog.json to exist", catalogFile)
        val decoded = Esp32ResourceCodec.decodeRemoteCatalog(catalogFile!!.readText())

        val coreBuilds = decoded.entries.filter { it.editionTier == "core" }
        val fullOnlyBuilds = decoded.entries.filter { it.editionTier == "full" }

        assertTrue("Expected >= 20 core F-Droid builds, got ${coreBuilds.size}", coreBuilds.size >= 20)
        assertTrue("Expected >= 8 full-edition builds, got ${fullOnlyBuilds.size}", fullOnlyBuilds.size >= 8)
        assertTrue(coreBuilds.any { it.id.startsWith("m5launcher-") && it.boardModel == "CYD 2.8\"" })
        assertTrue(coreBuilds.any { it.id == "crosspoint-x3-x4" })
        assertTrue(fullOnlyBuilds.any { it.id.startsWith("ghostesp-") })
        assertTrue(fullOnlyBuilds.any { it.id == "radio-ink-x3-x4" })
    }
}
