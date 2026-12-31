// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import com.sparklet.app.data.Esp32ChipFamily
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Hardware telemetry probed directly from an attached ESP32's ROM & eFuse registers.
 */
data class EspChipInfo(
    val chipFamily: Esp32ChipFamily,
    val magicHex: String,
    val macAddress: String = "Unknown",
    val flashSizeMb: Int? = null,
    val crystalMhz: Int = 40,
) {
    fun summaryLine(): String {
        val flashText = flashSizeMb?.let { "${it}MB Flash" } ?: "Flash size auto"
        return "${chipFamily.label} • MAC $macAddress • $flashText • ${crystalMhz}MHz"
    }
}

/**
 * Wire-level Espressif ROM bootloader command & response definitions.
 */
object EspProtocol {
    const val DIR_REQUEST: Byte = 0x00
    const val DIR_RESPONSE: Byte = 0x01

    const val CMD_FLASH_BEGIN: Byte = 0x02
    const val CMD_FLASH_DATA: Byte = 0x03
    const val CMD_FLASH_END: Byte = 0x04
    const val CMD_MEM_BEGIN: Byte = 0x05
    const val CMD_MEM_END: Byte = 0x06
    const val CMD_MEM_DATA: Byte = 0x07
    const val CMD_SYNC: Byte = 0x08
    const val CMD_WRITE_REG: Byte = 0x09
    const val CMD_READ_REG: Byte = 0x0A
    const val CMD_SPI_ATTACH: Byte = 0x0D
    const val CMD_READ_FLASH_SLOW: Byte = 0x0E
    const val CMD_CHANGE_BAUDRATE: Byte = 0x0F
    const val CMD_FLASH_DEFL_BEGIN: Byte = 0x10
    const val CMD_FLASH_DEFL_DATA: Byte = 0x11
    const val CMD_FLASH_DEFL_END: Byte = 0x12
    const val CMD_SPI_FLASH_MD5: Byte = 0x13
    const val CMD_READ_FLASH_STUB: Byte = 0xD2.toByte()

    /** ROM register holding chip family magic identifier across ESP32 chips. */
    const val CHIP_DETECT_MAGIC_REG_ADDR: Long = 0x40001000L

    /** Standard ROM bootloader flash write block size (16 KB). */
    const val FLASH_WRITE_SIZE: Int = 0x4000

    /** Standard RAM upload block size for flasher stubs (6 KB). */
    const val RAM_BLOCK_SIZE: Int = 0x1800

    /** Standard SPI flash sector size (4 KB). */
    const val FLASH_SECTOR_SIZE: Int = 0x1000

    /** Default ESP-IDF NVS partition start & size (20 KB). */
    const val NVS_DEFAULT_OFFSET: Int = 0x9000
    const val NVS_DEFAULT_SIZE: Int = 0x5000

    /** Initial XOR checksum seed specified by Espressif ROM protocol. */
    const val CHECKSUM_MAGIC: Int = 0xEF

    val SYNC_PAYLOAD: ByteArray = ByteArray(36).apply {
        this[0] = 0x07
        this[1] = 0x07
        this[2] = 0x12
        this[3] = 0x20
        for (i in 4 until 36) this[i] = 0x55
    }

    fun checksum(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var acc = CHECKSUM_MAGIC
        for (i in offset until (offset + length)) {
            acc = acc xor (data[i].toInt() and 0xFF)
        }
        return acc and 0xFF
    }

    fun md5Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun intLe(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    fun intsLe(vararg values: Int): ByteArray {
        val buf = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buf.putInt(it) }
        return buf.array()
    }

    fun buildCommandPacket(command: Byte, payload: ByteArray, checksum: Int = 0): ByteArray {
        val buf = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(DIR_REQUEST)
        buf.put(command)
        buf.putShort(payload.size.toShort())
        buf.putInt(checksum)
        buf.put(payload)
        return buf.array()
    }

    fun parseResponse(frame: ByteArray): EspResponse? {
        if (frame.size < 8) return null
        if (frame[0] != DIR_RESPONSE) return null
        val buf = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        buf.get() // direction
        val command = buf.get()
        val dataSize = buf.short.toInt() and 0xFFFF
        val value = buf.int
        val bodyAvailable = (frame.size - 8).coerceAtMost(dataSize)
        val body = if (bodyAvailable > 0) frame.copyOfRange(8, 8 + bodyAvailable) else ByteArray(0)

        // Espressif ROM appends 4 status bytes [status, error, 0, 0]; stub appends 2 [status, error].
        val statusOffset = when {
            body.size >= 4 -> body.size - 4
            body.size >= 2 -> body.size - 2
            else -> -1
        }
        val statusByte = if (statusOffset >= 0) body[statusOffset].toInt() and 0xFF else 0
        val errorCode = if (statusOffset >= 0) body[statusOffset + 1].toInt() and 0xFF else 0

        return EspResponse(
            command = command,
            value = value,
            isError = statusByte != 0,
            errorCode = errorCode,
            body = body,
        )
    }

    /**
     * Extracts the 32-char lowercase MD5 hex string from a `SPI_FLASH_MD5` response body.
     * ROM returns 32 ASCII hex bytes + 4 status bytes; stub returns 16 raw bytes + 2 status bytes.
     */
    fun parseMd5Response(body: ByteArray): String? {
        if (body.size >= 34) {
            val ascii = String(body, 0, 32, Charsets.US_ASCII).lowercase()
            if (ascii.all { it in '0'..'9' || it in 'a'..'f' }) {
                return ascii
            }
        }
        if (body.size >= 18) {
            return body.copyOfRange(0, 16).joinToString("") { "%02x".format(it) }
        }
        return null
    }

    fun detectChipFromMagic(magic: Int): Esp32ChipFamily? = when (magic.toLong() and 0xFFFFFFFFL) {
        0x00F01D83L -> Esp32ChipFamily.ESP32
        0x000007C6L -> Esp32ChipFamily.ESP32_S2
        0x00000009L -> Esp32ChipFamily.ESP32_S3
        0x6F51306FL, 0x7C41A06FL -> Esp32ChipFamily.ESP32_C2
        0x6921506FL, 0x1B31506FL, 0x4881606FL, 0x4361606FL -> Esp32ChipFamily.ESP32_C3
        0x1101406FL -> Esp32ChipFamily.ESP32_C5
        0x2CE0806FL -> Esp32ChipFamily.ESP32_C6
        0x33F0206FL -> Esp32ChipFamily.ESP32_C61
        0xD7B73E80L -> Esp32ChipFamily.ESP32_H2
        0x0ADDBAD0L -> Esp32ChipFamily.ESP32_P4
        0xFFF0C101L -> Esp32ChipFamily.ESP8266
        else -> null
    }

    /**
     * Returns the (macWord0Addr, macWord1Addr) eFuse register pair holding the base MAC.
     */
    fun efuseMacRegistersFor(chip: Esp32ChipFamily): Pair<Long, Long> = when (chip) {
        Esp32ChipFamily.ESP32 -> 0x3FF5A004L to 0x3FF5A008L
        Esp32ChipFamily.ESP32_S2 -> 0x3F41A044L to 0x3F41A048L
        Esp32ChipFamily.ESP32_S3 -> 0x60007044L to 0x60007048L
        Esp32ChipFamily.ESP32_C2 -> 0x60008840L to 0x60008844L
        Esp32ChipFamily.ESP32_C3 -> 0x60008844L to 0x60008848L
        Esp32ChipFamily.ESP32_C5 -> 0x600B4844L to 0x600B4848L
        Esp32ChipFamily.ESP32_C6 -> 0x600B0844L to 0x600B0848L
        Esp32ChipFamily.ESP32_C61 -> 0x600B4844L to 0x600B4848L
        Esp32ChipFamily.ESP32_H2 -> 0x600B0844L to 0x600B0848L
        Esp32ChipFamily.ESP32_P4 -> 0x5012D044L to 0x5012D048L
        Esp32ChipFamily.ESP8266 -> 0x3FF00050L to 0x3FF00054L
    }

    /**
     * Decodes a 6-byte base MAC address from Espressif eFuse registers `word0` and `word1`.
     */
    fun decodeMacAddress(word0: Int, word1: Int, chip: Esp32ChipFamily): String {
        val bytes = if (chip == Esp32ChipFamily.ESP32) {
            byteArrayOf(
                ((word1 ushr 8) and 0xFF).toByte(),
                (word1 and 0xFF).toByte(),
                ((word0 ushr 24) and 0xFF).toByte(),
                ((word0 ushr 16) and 0xFF).toByte(),
                ((word0 ushr 8) and 0xFF).toByte(),
                (word0 and 0xFF).toByte(),
            )
        } else {
            byteArrayOf(
                ((word1 ushr 8) and 0xFF).toByte(),
                (word1 and 0xFF).toByte(),
                ((word0 ushr 24) and 0xFF).toByte(),
                ((word0 ushr 16) and 0xFF).toByte(),
                ((word0 ushr 8) and 0xFF).toByte(),
                (word0 and 0xFF).toByte(),
            )
        }
        return bytes.joinToString(":") { "%02X".format(it) }
    }

    /**
     * Decodes SPI flash capacity in MB from standard JEDEC RDID density code (byte 2).
     */
    fun decodeJedecFlashSizeMb(jedecId: Int): Int? {
        val sizeCode = (jedecId ushr 16) and 0xFF
        return when (sizeCode) {
            0x14 -> 1
            0x15 -> 2
            0x16 -> 4
            0x17 -> 8
            0x18 -> 16
            0x19 -> 32
            else -> null
        }
    }

    fun errorDescription(code: Int): String = when (code) {
        0x05 -> "Received message is invalid (0x05)"
        0x06 -> "Failed to act on received message (0x06)"
        0x07 -> "Invalid CRC / checksum in message (0x07)"
        0x08 -> "Flash write error (0x08)"
        0x09 -> "Flash read error (0x09)"
        0x0A -> "Flash read length error (0x0A)"
        0x0B -> "Deflate decompression error (0x0B)"
        else -> "ROM bootloader error 0x${code.toString(16).uppercase()}"
    }
}

data class EspResponse(
    val command: Byte,
    val value: Int,
    val isError: Boolean,
    val errorCode: Int,
    val body: ByteArray,
)
