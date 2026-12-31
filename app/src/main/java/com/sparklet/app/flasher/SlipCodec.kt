// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import java.io.ByteArrayOutputStream

/**
 * RFC 1055 SLIP framing codec used by the Espressif ROM bootloader.
 *
 * Frame boundary: 0xC0
 * Escapes: 0xC0 -> 0xDB 0xDC, 0xDB -> 0xDB 0xDD
 */
object SlipCodec {
    const val END: Byte = 0xC0.toByte()
    const val ESC: Byte = 0xDB.toByte()
    const val ESC_END: Byte = 0xDC.toByte()
    const val ESC_ESC: Byte = 0xDD.toByte()

    fun encode(payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 16)
        out.write(END.toInt() and 0xFF)
        for (b in payload) {
            when (b) {
                END -> {
                    out.write(ESC.toInt() and 0xFF)
                    out.write(ESC_END.toInt() and 0xFF)
                }
                ESC -> {
                    out.write(ESC.toInt() and 0xFF)
                    out.write(ESC_ESC.toInt() and 0xFF)
                }
                else -> out.write(b.toInt() and 0xFF)
            }
        }
        out.write(END.toInt() and 0xFF)
        return out.toByteArray()
    }
}

/**
 * Incremental SLIP stream decoder that reassembles complete frames across
 * arbitrary USB bulk-transfer read chunks.
 */
class SlipFrameReader {
    private val current = ByteArrayOutputStream()
    private var inFrame = false
    private var escaping = false

    fun reset() {
        current.reset()
        inFrame = false
        escaping = false
    }

    /**
     * Feeds [length] bytes from [chunk] and returns all complete SLIP frames decoded.
     */
    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ByteArray> {
        val completed = mutableListOf<ByteArray>()
        for (i in 0 until length) {
            val b = chunk[i]
            if (b == SlipCodec.END) {
                if (inFrame && current.size() > 0) {
                    completed.add(current.toByteArray())
                    current.reset()
                }
                inFrame = true
                escaping = false
            } else if (inFrame) {
                if (escaping) {
                    escaping = false
                    when (b) {
                        SlipCodec.ESC_END -> current.write(SlipCodec.END.toInt() and 0xFF)
                        SlipCodec.ESC_ESC -> current.write(SlipCodec.ESC.toInt() and 0xFF)
                        else -> {
                            // Corrupt escape sequence: drop frame and resync on next END.
                            current.reset()
                            inFrame = false
                        }
                    }
                } else if (b == SlipCodec.ESC) {
                    escaping = true
                } else {
                    current.write(b.toInt() and 0xFF)
                }
            }
        }
        return completed
    }
}
