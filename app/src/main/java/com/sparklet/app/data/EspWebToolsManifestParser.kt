// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import org.json.JSONObject
import java.net.URL

/**
 * Parses third-party **ESP Web Tools** `manifest.json` files (used by ESPHome, WLED,
 * Improv, Tasmota, and many community ESP32 web flashers) as well as custom Sparklet
 * catalog JSON feeds, automatically resolving relative part URLs and multi-part offsets.
 */
object EspWebToolsManifestParser {
    fun parseManifestOrCatalog(json: String, sourceUrl: String): List<Esp32Resource> {
        val root = JSONObject(json)
        if (root.has("entries")) {
            return Esp32ResourceCodec.decodeRemoteCatalog(json).entries
        }
        if (!root.has("builds")) {
            throw IllegalArgumentException(
                "JSON must be an ESP Web Tools manifest (`builds[]`) or Sparklet catalog (`entries[]`).",
            )
        }

        val manifestName = root.optString("name", "Imported ESP32 Firmware")
        val version = root.optString("version", "manifest")
        val baseUrl = URL(sourceUrl)
        val buildsArray = root.getJSONArray("builds")

        return buildList {
            for (i in 0 until buildsArray.length()) {
                val buildObj = buildsArray.getJSONObject(i)
                val chipRaw = buildObj.optString("chipFamily", "ESP32")
                val chip = mapChipFamily(chipRaw) ?: continue
                val partsArray = buildObj.optJSONArray("parts") ?: continue
                if (partsArray.length() == 0) continue

                val segments = buildList {
                    for (p in 0 until partsArray.length()) {
                        val partObj = partsArray.getJSONObject(p)
                        val rawPath = partObj.optString("path", "").trim()
                        if (rawPath.isEmpty()) continue
                        val resolvedUrl = URL(baseUrl, rawPath).toString()
                        val offsetHex = parseOffsetToHex(partObj.opt("offset"))
                        val label = inferPartLabel(rawPath, offsetHex, p)
                        add(
                            FlashSegment(
                                label = label,
                                flashOffset = offsetHex,
                                sourceType = ResourceSourceType.REMOTE_URL,
                                sourceLocation = resolvedUrl,
                            ),
                        )
                    }
                }
                if (segments.isEmpty()) continue

                val displayName = if (buildsArray.length() > 1) {
                    "$manifestName (${chip.label})"
                } else {
                    manifestName
                }
                add(
                    Esp32Resource(
                        id = "manifest-${sourceUrl.hashCode()}-${chip.name}-$i",
                        name = displayName,
                        version = version,
                        chip = chip,
                        category = "Imported",
                        summary = "Imported from ESP Web Tools manifest (${segments.size} part${if (segments.size == 1) "" else "s"}).",
                        sourceType = ResourceSourceType.REMOTE_URL,
                        sourceLocation = segments.last().sourceLocation,
                        flashOffset = segments.first().flashOffset,
                        segments = if (segments.size > 1) segments else emptyList(),
                        projectUrl = sourceUrl,
                        origin = ResourceOrigin.MANUAL,
                        updatedLabel = "Imported manifest",
                    ),
                )
            }
        }
    }

    private fun mapChipFamily(raw: String): Esp32ChipFamily? {
        val norm = raw.trim().uppercase().replace(" ", "").replace("_", "-")
        return when {
            norm == "ESP32" -> Esp32ChipFamily.ESP32
            norm == "ESP32-S2" || norm == "ESP32S2" -> Esp32ChipFamily.ESP32_S2
            norm == "ESP32-S3" || norm == "ESP32S3" -> Esp32ChipFamily.ESP32_S3
            norm == "ESP32-C3" || norm == "ESP32C3" -> Esp32ChipFamily.ESP32_C3
            norm == "ESP32-C6" || norm == "ESP32C6" -> Esp32ChipFamily.ESP32_C6
            norm == "ESP32-H2" || norm == "ESP32H2" -> Esp32ChipFamily.ESP32_H2
            else -> null // Skip non-ESP32 targets like ESP8266
        }
    }

    private fun parseOffsetToHex(rawOffset: Any?): String = when (rawOffset) {
        is Number -> "0x" + rawOffset.toLong().toString(16).uppercase()
        is String -> {
            val trimmed = rawOffset.trim()
            if (trimmed.startsWith("0x", ignoreCase = true)) {
                Esp32ResourceValidator.normalizeFlashOffset(trimmed)
            } else {
                trimmed.toLongOrNull()?.let { "0x" + it.toString(16).uppercase() } ?: "0x10000"
            }
        }
        else -> "0x10000"
    }

    private fun inferPartLabel(path: String, offsetHex: String, index: Int): String {
        val lower = path.lowercase()
        return when {
            "bootloader" in lower -> "Bootloader"
            "partition" in lower -> "Partitions"
            "boot_app0" in lower || offsetHex.equals("0xE000", ignoreCase = true) -> "boot_app0"
            "factory" in lower || offsetHex.equals("0x0", ignoreCase = true) -> "Factory Image"
            offsetHex.equals("0x10000", ignoreCase = true) -> "Application"
            else -> "Part ${index + 1}"
        }
    }
}
