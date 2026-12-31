// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import java.security.MessageDigest

enum class FlashModeOverride(val label: String, val headerCode: Int?) {
    AUTO("Auto (Keep)", null),
    QIO("QIO (Quad I/O)", 0),
    QOUT("QOUT (Quad Out)", 1),
    DIO("DIO (Dual I/O)", 2),
    DOUT("DOUT (Dual Out)", 3),
}

enum class FlashFreqOverride(val label: String, val headerNibble: Int?) {
    AUTO("Auto (Keep)", null),
    MHZ_80("80 MHz", 0x0F),
    MHZ_40("40 MHz", 0x00),
    MHZ_26("26 MHz", 0x01),
    MHZ_20("20 MHz", 0x02),
}

enum class FlashSizeOverride(val label: String, val headerNibble: Int?) {
    AUTO("Auto (Keep)", null),
    MB_1("1 MB", 0x00),
    MB_2("2 MB", 0x01),
    MB_4("4 MB", 0x02),
    MB_8("8 MB", 0x03),
    MB_16("16 MB", 0x04),
    MB_32("32 MB", 0x05),
}

/**
 * ESP Terminator-style Board Flash Settings allowing users to override SPI flash mode,
 * frequency, flash capacity, baud rate, full flash erase preference, and post-flash reset delay.
 */
data class BoardFlashSettings(
    val flashMode: FlashModeOverride = FlashModeOverride.AUTO,
    val flashFreq: FlashFreqOverride = FlashFreqOverride.AUTO,
    val flashSize: FlashSizeOverride = FlashSizeOverride.AUTO,
    val baudRate: Int = 460800,
    val requestFullErase: Boolean = false,
    val autoResetAfterFlash: Boolean = true,
    val autoResetDelayMs: Int = 250,
) {
    val hasHeaderOverrides: Boolean
        get() = flashMode != FlashModeOverride.AUTO ||
            flashFreq != FlashFreqOverride.AUTO ||
            flashSize != FlashSizeOverride.AUTO

    fun summaryLine(): String {
        val parts = mutableListOf<String>()
        if (flashMode != FlashModeOverride.AUTO) parts.add(flashMode.name)
        if (flashFreq != FlashFreqOverride.AUTO) parts.add(flashFreq.label)
        if (flashSize != FlashSizeOverride.AUTO) parts.add(flashSize.label)
        parts.add("${baudRate / 1000}k baud")
        if (requestFullErase) parts.add("Full Erase")
        if (!autoResetAfterFlash) parts.add("Hold Reset")
        return parts.joinToString(" • ")
    }

    companion object {
        val SUPPORTED_BAUD_RATES = listOf(9600, 57600, 115200, 230400, 460800, 921600)
    }
}

/**
 * Patches bytes `+2` (SPI mode) and `+3` (flash size + frequency) inside an Espressif `0xE9`
 * firmware image header when the user selects Board Flash Settings overrides, and updates
 * the trailing ESP-IDF SHA-256 digest when `hash_appended` (`+23 == 0x01`) is active.
 */
object EspImageHeaderPatcher {
    private const val ESP_IMAGE_MAGIC: Byte = 0xE9.toByte()

    fun applyOverrides(
        bytes: ByteArray,
        flashOffset: Int,
        settings: BoardFlashSettings,
    ): ByteArray {
        if (!settings.hasHeaderOverrides || bytes.size < 24) return bytes

        // Bootloader/app starts with 0xE9 at offset 0; classic ESP32 merged image has bootloader at 0x1000.
        val headerPos = when {
            bytes[0] == ESP_IMAGE_MAGIC -> 0
            flashOffset == 0 && bytes.size > 0x1018 && bytes[0x1000] == ESP_IMAGE_MAGIC -> 0x1000
            else -> return bytes
        }

        val patched = bytes.copyOf()
        settings.flashMode.headerCode?.let { modeCode ->
            patched[headerPos + 2] = (modeCode and 0xFF).toByte()
        }

        val existingSizeFreq = patched[headerPos + 3].toInt() and 0xFF
        val sizeNibble = settings.flashSize.headerNibble ?: ((existingSizeFreq ushr 4) and 0x0F)
        val freqNibble = settings.flashFreq.headerNibble ?: (existingSizeFreq and 0x0F)
        patched[headerPos + 3] = (((sizeNibble and 0x0F) shl 4) or (freqNibble and 0x0F)).toByte()

        // If this is a standalone ESP-IDF image (header at 0) with SHA-256 appended (byte 23 == 1),
        // recalculate the trailing 32-byte SHA-256 digest so the ROM bootloader accepts the header change.
        if (headerPos == 0 && patched[23].toInt() == 1 && patched.size > 56) {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(patched, 0, patched.size - 32)
            val hash = digest.digest()
            System.arraycopy(hash, 0, patched, patched.size - 32, 32)
        }
        return patched
    }
}

/**
 * Stitches a single-image or multi-part ESP32 profile into one contiguous `0xFF`-padded
 * merged `.bin` file ready for microSD card updaters (M5Launcher, Bruce, CYD) or `0x0` flashing.
 */
object MergedBinaryBuilder {
    const val MAX_MERGED_IMAGE_BYTES = 16 * 1024 * 1024

    fun mergeForSd(segments: List<FlashSegmentImage>): ByteArray {
        if (segments.isEmpty()) throw EspFlashException("No firmware segments to export.")
        val overlaps = EspBinaryAnalyzer.detectSegmentOverlaps(segments)
        if (overlaps.isNotEmpty()) {
            throw EspFlashException(overlaps.first().message())
        }
        if (segments.size == 1) {
            return segments.first().bytes
        }

        val maxEnd = segments.maxOf { (it.flashOffset.toLong() and 0xFFFFFFFFL) + it.bytes.size.toLong() }
        if (maxEnd <= 0L || maxEnd > MAX_MERGED_IMAGE_BYTES) {
            throw EspFlashException("Merged binary size (${maxEnd / 1024} KB) exceeds 16 MB limit.")
        }

        val merged = ByteArray(maxEnd.toInt()) { 0xFF.toByte() }
        for (seg in segments.sortedBy { it.flashOffset.toLong() and 0xFFFFFFFFL }) {
            val start = (seg.flashOffset.toLong() and 0xFFFFFFFFL).toInt()
            System.arraycopy(seg.bytes, 0, merged, start, seg.bytes.size)
        }
        return merged
    }
}
