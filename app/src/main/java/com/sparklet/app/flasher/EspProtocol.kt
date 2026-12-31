// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import com.sparklet.app.data.Esp32ChipFamily
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Wire-level Espressif ROM bootloader command & response definitions.
 */
object EspProtocol {
    const val DIR_REQUEST: Byte = 0x00
    const val DIR_RESPONSE: Byte = 0x01

    const val CMD_FLASH_BEGIN: Byte = 0x02
    const val CMD_FLASH_DATA: Byte = 0x03
    const val CMD_FLASH_END: Byte = 0x04
    const val CMD_SYNC: Byte = 0x08
    const val CMD_READ_REG: Byte = 0x0A
    const val CMD_SPI_ATTACH: Byte = 0x0D
    const val CMD_CHANGE_BAUDRATE: Byte = 0x0F
    const val CMD_FLASH_DEFL_BEGIN: Byte = 0x10
    const val CMD_FLASH_DEFL_DATA: Byte = 0x11
    const val CMD_FLASH_DEFL_END: Byte = 0x12

    /** ROM register holding chip family magic identifier across ESP32 chips. */
    const val CHIP_DETECT_MAGIC_REG_ADDR: Long = 0x40001000L

    /** Standard ROM bootloader flash write block size (16 KB). */
    const val FLASH_WRITE_SIZE: Int = 0x4000

    /** Standard SPI flash sector size (4 KB). */
    const val FLASH_SECTOR_SIZE: Int = 0x1000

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

    fun detectChipFromMagic(magic: Int): Esp32ChipFamily? = when (magic.toLong() and 0xFFFFFFFFL) {
        0x00F01D83L -> Esp32ChipFamily.ESP32
        0x000007C6L -> Esp32ChipFamily.ESP32_S2
        0x00000009L -> Esp32ChipFamily.ESP32_S3
        0x6921506FL, 0x1B31506FL, 0x4881606FL, 0x4361606FL -> Esp32ChipFamily.ESP32_C3
        0x2CE0806FL -> Esp32ChipFamily.ESP32_C6
        0xD7B73E80L -> Esp32ChipFamily.ESP32_H2
        else -> null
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
