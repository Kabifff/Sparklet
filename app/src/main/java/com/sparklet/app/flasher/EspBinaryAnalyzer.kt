// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import com.sparklet.app.data.Esp32ChipFamily
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class EspBinaryInfo(
    val isValidEspImage: Boolean,
    val sizeBytes: Int,
    val spiMode: String,
    val flashSizeLabel: String,
    val spiFreqMhz: String,
    val entryPointHex: String,
    val chipFromHeader: Esp32ChipFamily?,
    val projectName: String?,
    val appVersion: String?,
    val compileDate: String?,
    val compileTime: String?,
    val idfVersion: String?,
    val isMergedFactoryImage: Boolean,
) {
    fun summaryLine(): String {
        val parts = mutableListOf<String>()
        projectName?.let { parts.add(it) }
        appVersion?.let { parts.add(it) }
        chipFromHeader?.let { parts.add(it.label) }
        if (isValidEspImage) parts.add("$spiMode $flashSizeLabel $spiFreqMhz")
        idfVersion?.let { parts.add("IDF $it") }
        return if (parts.isEmpty()) "Raw binary (${sizeBytes / 1024} KB)" else parts.joinToString(" • ")
    }
}

data class SegmentOverlap(
    val firstLabel: String,
    val firstRangeHex: String,
    val secondLabel: String,
    val secondRangeHex: String,
) {
    fun message(): String =
        "Address overlap: '$firstLabel' ($firstRangeHex) collides with '$secondLabel' ($secondRangeHex)."
}

/**
 * Inspects Espressif `.bin` firmware headers (`0xE9` image header + `esp_app_desc_t`
 * magic `0xABCD5432`) and checks multi-part profiles for flash address overlaps.
 */
object EspBinaryAnalyzer {
    private const val ESP_IMAGE_MAGIC: Byte = 0xE9.toByte()
    private val APP_DESC_MAGIC = byteArrayOf(0x32, 0x54, 0xCD.toByte(), 0xAB.toByte()) // 0xABCD5432 LE

    fun analyze(bytes: ByteArray): EspBinaryInfo {
        if (bytes.size < 24) {
            return EspBinaryInfo(
                isValidEspImage = false,
                sizeBytes = bytes.size,
                spiMode = "Unknown",
                flashSizeLabel = "Unknown",
                spiFreqMhz = "Unknown",
                entryPointHex = "0x0",
                chipFromHeader = null,
                projectName = null,
                appVersion = null,
                compileDate = null,
                compileTime = null,
                idfVersion = null,
                isMergedFactoryImage = false,
            )
        }

        // Check for ESP image header at 0x0 (S3/C3/C6/app) or 0x1000 (classic ESP32 merged factory)
        val headerOffset = when {
            bytes[0] == ESP_IMAGE_MAGIC -> 0
            bytes.size > 0x1018 && bytes[0x1000] == ESP_IMAGE_MAGIC -> 0x1000
            else -> -1
        }
        val hasPartitionTableAt8000 = bytes.size > 0x8002 &&
            bytes[0x8000] == 0xAA.toByte() &&
            bytes[0x8001] == 0x50.toByte()

        var spiMode = "Unknown"
        var flashSize = "Unknown"
        var spiFreq = "Unknown"
        var entryHex = "0x0"
        var chipFromHeader: Esp32ChipFamily? = null

        if (headerOffset >= 0) {
            val modeByte = bytes[headerOffset + 2].toInt() and 0xFF
            val sizeFreqByte = bytes[headerOffset + 3].toInt() and 0xFF
            spiMode = when (modeByte) {
                0 -> "QIO"
                1 -> "QOUT"
                2 -> "DIO"
                3 -> "DOUT"
                else -> "MODE($modeByte)"
            }
            flashSize = when ((sizeFreqByte ushr 4) and 0x0F) {
                0 -> "1MB"
                1 -> "2MB"
                2 -> "4MB"
                3 -> "8MB"
                4 -> "16MB"
                5 -> "32MB"
                else -> "Auto"
            }
            spiFreq = when (sizeFreqByte and 0x0F) {
                0 -> "40MHz"
                1 -> "26MHz"
                2 -> "20MHz"
                0xF -> "80MHz"
                else -> "Auto"
            }
            val entry = ByteBuffer.wrap(bytes, headerOffset + 4, 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .int
            entryHex = "0x${(entry.toLong() and 0xFFFFFFFFL).toString(16).uppercase()}"

            // Extended Espressif header stores 16-bit chip_id at bytes +12..+13
            if (bytes.size >= headerOffset + 14) {
                val chipId = ByteBuffer.wrap(bytes, headerOffset + 12, 2)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .short.toInt() and 0xFFFF
                chipFromHeader = chipFamilyFromImageChipId(chipId)
            }
        }

        // Scan for ESP-IDF esp_app_desc_t structure (magic 0xABCD5432)
        val descOffset = findBytes(bytes, APP_DESC_MAGIC, maxScan = minOf(bytes.size, 256 * 1024))
        var appVersion: String? = null
        var projectName: String? = null
        var compileTime: String? = null
        var compileDate: String? = null
        var idfVersion: String? = null

        if (descOffset >= 0 && descOffset + 144 <= bytes.size) {
            appVersion = readCString(bytes, descOffset + 16, 32)
            projectName = readCString(bytes, descOffset + 48, 32)
            compileTime = readCString(bytes, descOffset + 80, 16)
            compileDate = readCString(bytes, descOffset + 96, 16)
            idfVersion = readCString(bytes, descOffset + 112, 32)
        }

        return EspBinaryInfo(
            isValidEspImage = headerOffset >= 0,
            sizeBytes = bytes.size,
            spiMode = spiMode,
            flashSizeLabel = flashSize,
            spiFreqMhz = spiFreq,
            entryPointHex = entryHex,
            chipFromHeader = chipFromHeader,
            projectName = projectName,
            appVersion = appVersion,
            compileDate = compileDate,
            compileTime = compileTime,
            idfVersion = idfVersion,
            isMergedFactoryImage = hasPartitionTableAt8000,
        )
    }

    /**
     * Checks whether any two [FlashSegmentImage] parts overlap in SPI flash address space.
     */
    fun detectSegmentOverlaps(segments: List<FlashSegmentImage>): List<SegmentOverlap> {
        if (segments.size < 2) return emptyList()
        val sorted = segments.sortedBy { it.flashOffset.toLong() and 0xFFFFFFFFL }
        val overlaps = mutableListOf<SegmentOverlap>()
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            val aStart = a.flashOffset.toLong() and 0xFFFFFFFFL
            val aEnd = aStart + a.bytes.size.toLong()
            val bStart = b.flashOffset.toLong() and 0xFFFFFFFFL
            val bEnd = bStart + b.bytes.size.toLong()
            if (aEnd > bStart) {
                overlaps.add(
                    SegmentOverlap(
                        firstLabel = a.label,
                        firstRangeHex = "0x${aStart.toString(16).uppercase()}..0x${aEnd.toString(16).uppercase()}",
                        secondLabel = b.label,
                        secondRangeHex = "0x${bStart.toString(16).uppercase()}..0x${bEnd.toString(16).uppercase()}",
                    ),
                )
            }
        }
        return overlaps
    }

    private fun chipFamilyFromImageChipId(chipId: Int): Esp32ChipFamily? = when (chipId) {
        0x0000 -> Esp32ChipFamily.ESP32
        0x0002 -> Esp32ChipFamily.ESP32_S2
        0x0005 -> Esp32ChipFamily.ESP32_C3
        0x0009 -> Esp32ChipFamily.ESP32_S3
        0x000C -> Esp32ChipFamily.ESP32_C2
        0x000D -> Esp32ChipFamily.ESP32_C6
        0x0010 -> Esp32ChipFamily.ESP32_H2
        0x0012 -> Esp32ChipFamily.ESP32_P4
        0x0014 -> Esp32ChipFamily.ESP32_C61
        0x0017 -> Esp32ChipFamily.ESP32_C5
        else -> null
    }

    private fun findBytes(haystack: ByteArray, needle: ByteArray, maxScan: Int): Int {
        val limit = (maxScan - needle.size).coerceAtLeast(0)
        outer@ for (i in 0..limit) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readCString(bytes: ByteArray, offset: Int, maxLen: Int): String? {
        var end = offset
        val limit = minOf(bytes.size, offset + maxLen)
        while (end < limit && bytes[end] != 0.toByte()) {
            val ch = bytes[end].toInt() and 0xFF
            if (ch < 0x20 || ch > 0x7E) return null
            end++
        }
        if (end == offset) return null
        return String(bytes, offset, end - offset, Charsets.US_ASCII).trim().takeIf { it.isNotEmpty() }
    }
}
