// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.Esp32ResourceValidator
import com.sparklet.app.data.ResourceOrigin
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.ui.theme.SparkletFontPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Esp32ResourceTest {
    @Test
    fun flashOffsetNormalizationAndValidationWorkForHexAddresses() {
        assertEquals("0x10000", Esp32ResourceValidator.normalizeFlashOffset("10000"))
        assertEquals("0x0", Esp32ResourceValidator.normalizeFlashOffset("0x0"))
        assertEquals("0x10000", Esp32ResourceValidator.normalizeFlashOffset("   "))

        assertTrue(Esp32ResourceValidator.isValidFlashOffset("0x10000"))
        assertTrue(Esp32ResourceValidator.isValidFlashOffset("0x0"))
        assertTrue(Esp32ResourceValidator.isValidFlashOffset("8000"))
        assertFalse(Esp32ResourceValidator.isValidFlashOffset("0xZZZZ"))
    }

    @Test
    fun resourceValidationAcceptsUrlsAndLocalFilesAndRejectsInvalidInput() {
        assertNull(
            Esp32ResourceValidator.validate(
                name = "Custom LoRa Node",
                sourceType = ResourceSourceType.REMOTE_URL,
                sourceLocation = "https://example.com/firmware.bin",
                flashOffset = "0x10000",
            ),
        )
        assertNull(
            Esp32ResourceValidator.validate(
                name = "Local Synth Image",
                sourceType = ResourceSourceType.LOCAL_BINARY,
                sourceLocation = "content://downloads/synth.bin",
                flashOffset = "0x0",
            ),
        )
        assertNotNull(
            Esp32ResourceValidator.validate(
                name = "",
                sourceType = ResourceSourceType.REMOTE_URL,
                sourceLocation = "https://example.com/firmware.bin",
                flashOffset = "0x10000",
            ),
        )
        assertNotNull(
            Esp32ResourceValidator.validate(
                name = "Bad URL",
                sourceType = ResourceSourceType.REMOTE_URL,
                sourceLocation = "ftp://example.com/fw.bin",
                flashOffset = "0x10000",
            ),
        )
    }

    @Test
    fun chipFamilyAndFontPresetsIncludeAllExpectedOptions() {
        assertEquals(Esp32ChipFamily.ESP32_S3, Esp32ChipFamily.fromLabel("esp32-s3"))
        assertEquals(4, SparkletFontPreset.entries.size)
        val sample = Esp32Resource(
            name = "Bench Test",
            version = "v1.0.0",
            chip = Esp32ChipFamily.ESP32_C6,
            category = "Custom",
            summary = "Manual test entry",
            sourceType = ResourceSourceType.LOCAL_BINARY,
            sourceLocation = "/sdcard/Download/test.bin",
            flashOffset = "0x10000",
            origin = ResourceOrigin.MANUAL,
        )
        assertEquals("Manual", sample.origin.badgeLabel)
    }
}
