// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Single record in Sparklet's retro "Mission Log" flash & hardware operations history.
 */
data class FlashHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val action: String,
    val firmwareName: String,
    val version: String,
    val chipLabel: String,
    val macAddress: String,
    val partCount: Int,
    val md5Verified: Boolean,
    val success: Boolean,
    val detail: String,
)

object FlashHistoryCodec {
    fun encode(entries: List<FlashHistoryEntry>): String {
        val arr = JSONArray()
        entries.take(50).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("action", e.action)
                    put("firmwareName", e.firmwareName)
                    put("version", e.version)
                    put("chipLabel", e.chipLabel)
                    put("macAddress", e.macAddress)
                    put("partCount", e.partCount)
                    put("md5Verified", e.md5Verified)
                    put("success", e.success)
                    put("detail", e.detail)
                },
            )
        }
        return arr.toString()
    }

    fun decode(json: String): List<FlashHistoryEntry> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FlashHistoryEntry(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            timestampMs = o.optLong("timestampMs", 0L),
                            action = o.optString("action", "Flash"),
                            firmwareName = o.optString("firmwareName", "ESP32 Firmware"),
                            version = o.optString("version", ""),
                            chipLabel = o.optString("chipLabel", "ESP32"),
                            macAddress = o.optString("macAddress", "Unknown"),
                            partCount = o.optInt("partCount", 1),
                            md5Verified = o.optBoolean("md5Verified", false),
                            success = o.optBoolean("success", true),
                            detail = o.optString("detail", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
