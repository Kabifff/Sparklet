// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class EspPartitionEntry(
    val label: String,
    val typeCode: Int,
    val subtypeCode: Int,
    val typeName: String,
    val subtypeName: String,
    val offset: Int,
    val size: Int,
    val encrypted: Boolean,
) {
    val offsetHex: String get() = "0x${(offset.toLong() and 0xFFFFFFFFL).toString(16).uppercase()}"
    val sizeLabel: String
        get() = if (size >= 1024 * 1024) {
            "${"%.2f".format(size / (1024f * 1024f))} MB"
        } else {
            "${(size / 1024).coerceAtLeast(1)} KB"
        }
}

data class EspPartitionTable(
    val entries: List<EspPartitionEntry>,
    val highestEndOffset: Int,
    val unallocatedBytes: Int,
)

/**
 * Parses Espressif's binary partition table located at flash address `0x8000`
 * (32-byte entries starting with magic `0xAA 0x50`).
 */
object PartitionTableParser {
    const val PARTITION_TABLE_OFFSET: Int = 0x8000
    const val PARTITION_TABLE_READ_SIZE: Int = 0x1000 // 4 KB covers all 95 possible entries + MD5
    private const val ENTRY_SIZE = 32
    private const val MAGIC_0: Byte = 0xAA.toByte()
    private const val MAGIC_1: Byte = 0x50.toByte()
    private const val MD5_MAGIC_0: Byte = 0xEB.toByte()
    private const val MD5_MAGIC_1: Byte = 0xEB.toByte()

    fun parse(tableBytes: ByteArray, assumedFlashSizeBytes: Int = 4 * 1024 * 1024): EspPartitionTable {
        val entries = mutableListOf<EspPartitionEntry>()
        var pos = 0
        while (pos + ENTRY_SIZE <= tableBytes.size) {
            val b0 = tableBytes[pos]
            val b1 = tableBytes[pos + 1]
            if (b0 == MD5_MAGIC_0 && b1 == MD5_MAGIC_1) break
            if (b0 != MAGIC_0 || b1 != MAGIC_1) break

            val type = tableBytes[pos + 2].toInt() and 0xFF
            val subtype = tableBytes[pos + 3].toInt() and 0xFF
            val buf = ByteBuffer.wrap(tableBytes, pos + 4, 8).order(ByteOrder.LITTLE_ENDIAN)
            val offset = buf.int
            val size = buf.int

            var labelEnd = pos + 12
            val labelLimit = pos + 28
            while (labelEnd < labelLimit && tableBytes[labelEnd] != 0.toByte()) labelEnd++
            val label = String(tableBytes, pos + 12, labelEnd - (pos + 12), Charsets.US_ASCII)
                .trim()
                .ifEmpty { "part_${entries.size}" }

            val flags = ByteBuffer.wrap(tableBytes, pos + 28, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val encrypted = (flags and 0x01) != 0

            entries.add(
                EspPartitionEntry(
                    label = label,
                    typeCode = type,
                    subtypeCode = subtype,
                    typeName = typeName(type),
                    subtypeName = subtypeName(type, subtype),
                    offset = offset,
                    size = size,
                    encrypted = encrypted,
                ),
            )
            pos += ENTRY_SIZE
        }

        val highestEnd = entries.maxOfOrNull { it.offset + it.size } ?: 0
        val effectiveFlash = maxOf(assumedFlashSizeBytes, highestEnd)
        val usedBytes = entries.sumOf { it.size } + 0x9000 // include bootloader + partition table area
        val unallocated = (effectiveFlash - usedBytes).coerceAtLeast(0)

        return EspPartitionTable(
            entries = entries,
            highestEndOffset = highestEnd,
            unallocatedBytes = unallocated,
        )
    }

    /**
     * Builds a binary partition table byte array (helpful for unit tests and table export).
     */
    fun encodeEntry(
        type: Int,
        subtype: Int,
        offset: Int,
        size: Int,
        label: String,
        encrypted: Boolean = false,
    ): ByteArray {
        val out = ByteArray(ENTRY_SIZE)
        out[0] = MAGIC_0
        out[1] = MAGIC_1
        out[2] = type.toByte()
        out[3] = subtype.toByte()
        ByteBuffer.wrap(out, 4, 8).order(ByteOrder.LITTLE_ENDIAN).putInt(offset).putInt(size)
        val labelBytes = label.toByteArray(Charsets.US_ASCII)
        System.arraycopy(labelBytes, 0, out, 12, minOf(15, labelBytes.size))
        ByteBuffer.wrap(out, 28, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(if (encrypted) 1 else 0)
        return out
    }

    private fun typeName(type: Int): String = when (type) {
        0x00 -> "app"
        0x01 -> "data"
        else -> "0x${type.toString(16).uppercase()}"
    }

    private fun subtypeName(type: Int, subtype: Int): String = when (type) {
        0x00 -> when (subtype) {
            0x00 -> "factory"
            in 0x10..0x1F -> "ota_${subtype - 0x10}"
            0x20 -> "test"
            else -> "app_$subtype"
        }
        0x01 -> when (subtype) {
            0x00 -> "ota"
            0x01 -> "phy"
            0x02 -> "nvs"
            0x03 -> "coredump"
            0x04 -> "nvs_keys"
            0x05 -> "efuse"
            0x80 -> "esphttpd"
            0x81 -> "fat"
            0x82 -> "spiffs"
            0x83 -> "littlefs"
            else -> "data_0x${subtype.toString(16)}"
        }
        else -> "0x${subtype.toString(16)}"
    }
}
