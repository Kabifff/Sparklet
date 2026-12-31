// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

/**
 * Encodes and decodes portable Sparklet ESP32 flash profiles for workshop sharing via
 * `sparklet://profile?data=...` deep links, QR codes, and `sparklet-profile.json` files.
 */
object ProfileShareCodec {
    private const val DEEP_LINK_PREFIX = "sparklet://profile?data="

    fun toShareJson(resource: Esp32Resource): String {
        val obj = JSONObject().apply {
            put("schema", "sparklet-profile/v1")
            put("name", resource.name)
            put("version", resource.version)
            put("chip", resource.chip.label)
            put("category", resource.category)
            put("summary", resource.summary)
            put("license", resource.license)
            val segments = resource.resolvedSegments()
            if (segments.size > 1) {
                val arr = JSONArray()
                segments.forEach { seg ->
                    arr.put(
                        JSONObject().apply {
                            put("label", seg.label)
                            put("offset", seg.flashOffset)
                            put("url", seg.sourceLocation)
                            if (seg.sha256.isNotBlank()) put("sha256", seg.sha256)
                            if (seg.zipEntryRegex.isNotBlank()) put("zipEntryRegex", seg.zipEntryRegex)
                        },
                    )
                }
                put("parts", arr)
            } else {
                val seg = segments.first()
                put("offset", seg.flashOffset)
                put("url", seg.sourceLocation)
                if (seg.sha256.isNotBlank()) put("sha256", seg.sha256)
                if (seg.zipEntryRegex.isNotBlank()) put("zipEntryRegex", seg.zipEntryRegex)
            }
        }
        return obj.toString(2)
    }

    fun toDeepLinkUri(resource: Esp32Resource): String {
        val compact = JSONObject(toShareJson(resource)).toString()
        val encoded = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(compact.toByteArray(Charsets.UTF_8))
        return DEEP_LINK_PREFIX + encoded
    }

    fun decodeFromDeepLinkOrJson(input: String): Esp32Resource {
        val trimmed = input.trim()
        val jsonText = when {
            trimmed.startsWith(DEEP_LINK_PREFIX, ignoreCase = true) -> {
                val b64 = trimmed.substring(DEEP_LINK_PREFIX.length).substringBefore("&")
                String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
            }
            trimmed.startsWith("{") -> trimmed
            else -> String(Base64.getUrlDecoder().decode(trimmed), Charsets.UTF_8)
        }

        val obj = JSONObject(jsonText)
        val name = obj.optString("name", "Shared ESP32 Profile").ifBlank { "Shared ESP32 Profile" }
        val version = obj.optString("version", "shared")
        val chip = Esp32ChipFamily.fromLabel(obj.optString("chip", "ESP32"))
        val category = obj.optString("category", "Custom")
        val summary = obj.optString("summary", "Imported via Sparklet profile link.")
        val license = obj.optString("license", "")

        val partsArr = obj.optJSONArray("parts")
        val segments = if (partsArr != null && partsArr.length() > 0) {
            buildList(partsArr.length()) {
                for (i in 0 until partsArr.length()) {
                    val p = partsArr.getJSONObject(i)
                    val url = p.optString("url", p.optString("downloadUrl", ""))
                    add(
                        FlashSegment(
                            label = p.optString("label", "Part ${i + 1}"),
                            flashOffset = Esp32ResourceValidator.normalizeFlashOffset(p.optString("offset", "0x10000")),
                            sourceType = if (url.startsWith("http", ignoreCase = true)) {
                                ResourceSourceType.REMOTE_URL
                            } else {
                                ResourceSourceType.LOCAL_BINARY
                            },
                            sourceLocation = url,
                            sha256 = p.optString("sha256", ""),
                            zipEntryRegex = p.optString("zipEntryRegex", ""),
                        ),
                    )
                }
            }
        } else {
            emptyList()
        }

        val url = obj.optString("url", segments.lastOrNull()?.sourceLocation.orEmpty())
        val offset = Esp32ResourceValidator.normalizeFlashOffset(
            obj.optString("offset", segments.firstOrNull()?.flashOffset ?: "0x10000"),
        )
        return Esp32Resource(
            id = "shared-${UUID.randomUUID()}",
            name = name,
            version = version,
            chip = chip,
            category = category,
            summary = summary,
            sourceType = if (url.startsWith("http", ignoreCase = true)) {
                ResourceSourceType.REMOTE_URL
            } else {
                ResourceSourceType.LOCAL_BINARY
            },
            sourceLocation = url,
            flashOffset = offset,
            sha256 = obj.optString("sha256", ""),
            license = license,
            zipEntryRegex = obj.optString("zipEntryRegex", ""),
            segments = segments,
            origin = ResourceOrigin.MANUAL,
            updatedLabel = "Shared profile",
        )
    }
}
