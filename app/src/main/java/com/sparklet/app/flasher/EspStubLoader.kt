// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import org.json.JSONObject
import java.util.Base64

/**
 * Represents an Espressif `esp-flasher-stub` JSON image ready to be loaded into chip RAM
 * via `CMD_MEM_BEGIN`, `CMD_MEM_DATA`, and `CMD_MEM_END` for accelerated flashing & reads.
 */
data class EspRamStub(
    val entryAddress: Int,
    val textStart: Int,
    val textBytes: ByteArray,
    val dataStart: Int,
    val dataBytes: ByteArray,
)

object EspStubParser {
    fun parseJson(json: String): EspRamStub {
        val obj = JSONObject(json)
        val entry = obj.getInt("entry")
        val textStart = obj.getInt("text_start")
        val textB64 = obj.getString("text")
        val dataStart = obj.optInt("data_start", 0)
        val dataB64 = obj.optString("data", "")

        val decoder = Base64.getDecoder()
        val textBytes = decoder.decode(textB64)
        val dataBytes = if (dataB64.isNotBlank()) decoder.decode(dataB64) else ByteArray(0)

        return EspRamStub(
            entryAddress = entry,
            textStart = textStart,
            textBytes = textBytes,
            dataStart = dataStart,
            dataBytes = dataBytes,
        )
    }
}
