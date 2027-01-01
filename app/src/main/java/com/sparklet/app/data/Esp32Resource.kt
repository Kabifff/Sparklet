// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class Esp32ChipFamily(
    val label: String,
    val defaultBootloaderOffset: String,
) {
    ESP32("ESP32", "0x1000"),
    ESP32_S2("ESP32-S2", "0x1000"),
    ESP32_S3("ESP32-S3", "0x0"),
    ESP32_C2("ESP32-C2", "0x0"),
    ESP32_C3("ESP32-C3", "0x0"),
    ESP32_C5("ESP32-C5", "0x2000"),
    ESP32_C6("ESP32-C6", "0x0"),
    ESP32_C61("ESP32-C61", "0x0"),
    ESP32_H2("ESP32-H2", "0x0"),
    ESP32_P4("ESP32-P4", "0x2000"),
    ESP8266("ESP8266", "0x0"),
    ;

    companion object {
        fun fromLabel(label: String): Esp32ChipFamily =
            entries.firstOrNull { it.label.equals(label.trim(), ignoreCase = true) } ?: ESP32
    }
}

enum class ResourceSourceType(val label: String) {
    REMOTE_URL("Firmware URL"),
    LOCAL_BINARY("Local .bin File"),
    ;

    companion object {
        fun fromName(name: String): ResourceSourceType =
            entries.firstOrNull { it.name == name } ?: REMOTE_URL
    }
}

enum class ResourceOrigin(val badgeLabel: String) {
    LIVE_CATALOG("Live DB"),
    MANUAL("Manual"),
    ;

    companion object {
        fun fromName(name: String): ResourceOrigin =
            entries.firstOrNull { it.name == name } ?: MANUAL
    }
}

/**
 * One flashable binary segment inside an ESP32 flashing profile
 * (for example: bootloader @ 0x1000, partitions @ 0x8000, boot_app0 @ 0xE000, app @ 0x10000).
 */
data class FlashSegment(
    val label: String,
    val flashOffset: String,
    val sourceType: ResourceSourceType,
    val sourceLocation: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val zipEntryRegex: String = "",
) {
    fun flashOffsetInt(): Int {
        val normalized = Esp32ResourceValidator.normalizeFlashOffset(flashOffset)
        return normalized.removePrefix("0x").toLongOrNull(16)?.toInt() ?: 0x10000
    }
}

data class Esp32Resource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val version: String,
    val chip: Esp32ChipFamily,
    val category: String,
    val summary: String,
    val sourceType: ResourceSourceType,
    val sourceLocation: String,
    val flashOffset: String = "0x10000",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val projectUrl: String = "",
    val license: String = "",
    val zipEntryRegex: String = "",
    val segments: List<FlashSegment> = emptyList(),
    val origin: ResourceOrigin = ResourceOrigin.MANUAL,
    val updatedLabel: String = "Added manually",
    val boardModel: String = "Generic",
    val editionTier: String = "core",
) {
    /**
     * Returns all segments to flash in order. Single-file images are wrapped as a 1-segment list.
     */
    fun resolvedSegments(): List<FlashSegment> {
        if (segments.isNotEmpty()) return segments
        return listOf(
            FlashSegment(
                label = if (flashOffsetInt() == 0) "Factory Image" else "Application",
                flashOffset = Esp32ResourceValidator.normalizeFlashOffset(flashOffset),
                sourceType = sourceType,
                sourceLocation = sourceLocation,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                zipEntryRegex = zipEntryRegex,
            ),
        )
    }

    val isMultiPart: Boolean
        get() = segments.size > 1

    fun offsetSummary(): String =
        resolvedSegments().joinToString(" → ") { it.flashOffset }

    fun flashOffsetInt(): Int {
        val normalized = Esp32ResourceValidator.normalizeFlashOffset(flashOffset)
        return normalized.removePrefix("0x").toLongOrNull(16)?.toInt() ?: 0x10000
    }

    fun formattedSize(): String {
        val total = if (segments.isNotEmpty()) {
            segments.sumOf { it.sizeBytes }.takeIf { it > 0L } ?: sizeBytes
        } else {
            sizeBytes
        }
        if (total <= 0L) return ""
        return if (total >= 1024L * 1024L) {
            "${"%.2f".format(total / (1024f * 1024f))} MB"
        } else {
            "${(total / 1024L).coerceAtLeast(1L)} KB"
        }
    }
}

object Esp32ResourceValidator {
    private val hexOffsetRegex = Regex("^0[xX][0-9A-Fa-f]{1,8}$")

    fun normalizeFlashOffset(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "0x10000"
        return if (trimmed.startsWith("0x", ignoreCase = true)) {
            "0x" + trimmed.substring(2).uppercase()
        } else {
            "0x" + trimmed.uppercase()
        }
    }

    fun isValidFlashOffset(raw: String): Boolean =
        hexOffsetRegex.matches(normalizeFlashOffset(raw))

    fun isValidSourceLocation(sourceType: ResourceSourceType, location: String): Boolean {
        val trimmed = location.trim()
        if (trimmed.isEmpty()) return false
        return when (sourceType) {
            ResourceSourceType.REMOTE_URL ->
                trimmed.startsWith("https://", ignoreCase = true) ||
                    trimmed.startsWith("http://", ignoreCase = true)
            ResourceSourceType.LOCAL_BINARY ->
                trimmed.isNotBlank()
        }
    }

    fun validate(
        name: String,
        sourceType: ResourceSourceType,
        sourceLocation: String,
        flashOffset: String,
    ): String? {
        if (name.trim().isEmpty()) return "Please enter a name for this ESP32 resource."
        if (!isValidSourceLocation(sourceType, sourceLocation)) {
            return if (sourceType == ResourceSourceType.REMOTE_URL) {
                "Enter a valid http:// or https:// firmware URL."
            } else {
                "Pick a local .bin file or enter its file path."
            }
        }
        if (!isValidFlashOffset(flashOffset)) {
            return "Flash offset must be a hex address such as 0x10000 or 0x0."
        }
        return null
    }

    fun validateMultiPart(
        name: String,
        segments: List<FlashSegment>,
    ): String? {
        if (name.trim().isEmpty()) return "Please enter a name for this multi-part profile."
        if (segments.isEmpty()) return "Add at least one flash segment (e.g. bootloader or app)."
        val seenOffsets = HashSet<String>()
        segments.forEachIndexed { idx, seg ->
            val partNum = idx + 1
            if (seg.label.trim().isEmpty()) {
                return "Part #$partNum needs a label (e.g. Bootloader, Partitions, Application)."
            }
            if (!isValidFlashOffset(seg.flashOffset)) {
                return "Part #$partNum (${seg.label}) has an invalid hex offset '${seg.flashOffset}'."
            }
            val normalized = normalizeFlashOffset(seg.flashOffset)
            if (!seenOffsets.add(normalized)) {
                return "Duplicate flash offset $normalized across segments."
            }
            if (!isValidSourceLocation(seg.sourceType, seg.sourceLocation)) {
                return "Part #$partNum (${seg.label}) needs a valid ${seg.sourceType.label}."
            }
        }
        return null
    }
}

data class ParsedCatalogDocument(
    val catalogName: String,
    val generatedAt: String,
    val entries: List<Esp32Resource>,
)

object Esp32ResourceCodec {
    fun encodeList(resources: List<Esp32Resource>): String {
        val array = JSONArray()
        resources.forEach { res ->
            array.put(
                JSONObject().apply {
                    put("id", res.id)
                    put("name", res.name)
                    put("version", res.version)
                    put("chip", res.chip.label)
                    put("category", res.category)
                    put("summary", res.summary)
                    put("sourceType", res.sourceType.name)
                    put("sourceLocation", res.sourceLocation)
                    put("flashOffset", res.flashOffset)
                    put("sha256", res.sha256)
                    put("sizeBytes", res.sizeBytes)
                    put("projectUrl", res.projectUrl)
                    put("license", res.license)
                    put("zipEntryRegex", res.zipEntryRegex)
                    put("origin", res.origin.name)
                    put("updatedLabel", res.updatedLabel)
                    put("boardModel", res.boardModel)
                    put("editionTier", res.editionTier)
                    if (res.segments.isNotEmpty()) {
                        val segArray = JSONArray()
                        res.segments.forEach { seg ->
                            segArray.put(
                                JSONObject().apply {
                                    put("label", seg.label)
                                    put("flashOffset", seg.flashOffset)
                                    put("sourceType", seg.sourceType.name)
                                    put("sourceLocation", seg.sourceLocation)
                                    put("sha256", seg.sha256)
                                    put("sizeBytes", seg.sizeBytes)
                                    put("zipEntryRegex", seg.zipEntryRegex)
                                },
                            )
                        }
                        put("segments", segArray)
                    }
                },
            )
        }
        return array.toString()
    }

    fun decodeList(json: String): List<Esp32Resource> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val segments = decodeSegmentsArray(obj.optJSONArray("segments"))
                    add(
                        Esp32Resource(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            name = obj.optString("name", "Untitled Resource"),
                            version = obj.optString("version", "custom"),
                            chip = Esp32ChipFamily.fromLabel(obj.optString("chip", "ESP32")),
                            category = obj.optString("category", "Custom"),
                            summary = obj.optString("summary", ""),
                            sourceType = ResourceSourceType.fromName(obj.optString("sourceType")),
                            sourceLocation = obj.optString("sourceLocation", ""),
                            flashOffset = obj.optString("flashOffset", "0x10000"),
                            sha256 = obj.optString("sha256", ""),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            projectUrl = obj.optString("projectUrl", ""),
                            license = obj.optString("license", ""),
                            zipEntryRegex = obj.optString("zipEntryRegex", ""),
                            segments = segments,
                            origin = ResourceOrigin.fromName(obj.optString("origin")),
                            updatedLabel = obj.optString("updatedLabel", "Added manually"),
                            boardModel = obj.optString("boardModel", "Generic DevKit"),
                            editionTier = obj.optString("editionTier", "core"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeSegmentsArray(segArray: JSONArray?): List<FlashSegment> {
        if (segArray == null || segArray.length() == 0) return emptyList()
        return buildList(segArray.length()) {
            for (j in 0 until segArray.length()) {
                val s = segArray.getJSONObject(j)
                add(
                    FlashSegment(
                        label = s.optString("label", "Part ${j + 1}"),
                        flashOffset = Esp32ResourceValidator.normalizeFlashOffset(
                            s.optString("flashOffset", "0x10000"),
                        ),
                        sourceType = ResourceSourceType.fromName(
                            s.optString("sourceType", ResourceSourceType.REMOTE_URL.name),
                        ),
                        sourceLocation = s.optString("sourceLocation", s.optString("downloadUrl", "")),
                        sha256 = s.optString("sha256", ""),
                        sizeBytes = s.optLong("sizeBytes", 0L),
                        zipEntryRegex = s.optString("zipEntryRegex", ""),
                    ),
                )
            }
        }
    }

    /**
     * Decodes the auto-updated `catalog/firmware-catalog.json` document hosted on GitHub.
     * Supports both single-image entries (`downloadUrl`) and multi-part profiles (`parts[]`).
     */
    fun decodeRemoteCatalog(json: String): ParsedCatalogDocument {
        val root = JSONObject(json)
        val catalogName = root.optString("catalogName", "Sparklet Live ESP32 Firmware Database")
        val generatedAt = root.optString("generatedAt", "")
        val entriesArray = root.optJSONArray("entries") ?: JSONArray()
        val parsed = buildList(entriesArray.length()) {
            for (i in 0 until entriesArray.length()) {
                val obj = entriesArray.getJSONObject(i)
                val published = obj.optString("publishedAt", "")
                val shortDate = if (published.length >= 10) published.substring(0, 10) else "Live DB"
                val parts = decodeSegmentsArray(obj.optJSONArray("parts"))
                val primaryLocation = obj.optString("downloadUrl", "").ifBlank {
                    parts.lastOrNull()?.sourceLocation.orEmpty()
                }
                val primaryOffset = obj.optString("flashOffset", "").ifBlank {
                    parts.firstOrNull()?.flashOffset ?: "0x10000"
                }
                add(
                    Esp32Resource(
                        id = obj.optString("id", "catalog-$i"),
                        name = obj.optString("name", "ESP32 Firmware"),
                        version = obj.optString("version", "latest"),
                        chip = Esp32ChipFamily.fromLabel(obj.optString("chip", "ESP32")),
                        category = obj.optString("category", "Utility"),
                        summary = obj.optString("summary", ""),
                        sourceType = ResourceSourceType.REMOTE_URL,
                        sourceLocation = primaryLocation,
                        flashOffset = Esp32ResourceValidator.normalizeFlashOffset(primaryOffset),
                        sha256 = obj.optString("sha256", ""),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        projectUrl = obj.optString("projectUrl", ""),
                        license = obj.optString("license", ""),
                        zipEntryRegex = obj.optString("zipEntryRegex", ""),
                        segments = parts,
                        origin = ResourceOrigin.LIVE_CATALOG,
                        updatedLabel = shortDate,
                        boardModel = obj.optString("boardModel", "Generic DevKit"),
                        editionTier = obj.optString("editionTier", "core"),
                    ),
                )
            }
        }
        return ParsedCatalogDocument(
            catalogName = catalogName,
            generatedAt = generatedAt,
            entries = parsed,
        )
    }
}

/**
 * Offline starter entries shown before the first live sync completes.
 */
val DefaultCatalogResources = listOf(
    Esp32Resource(
        id = "esphome-web-esp32",
        name = "ESPHome Web Ready (ESP32)",
        version = "latest",
        chip = Esp32ChipFamily.ESP32,
        category = "Home IoT",
        summary = "Official ESPHome factory image ready for Home Assistant adoption over Wi-Fi.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://github.com/esphome/firmware/releases/latest/download/esphome-web-esp32.factory.bin",
        flashOffset = "0x0",
        license = "MIT",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
        boardModel = "Generic DevKit",
    ),
    Esp32Resource(
        id = "tasmota-esp32-s3-factory",
        name = "Tasmota32 Factory (ESP32-S3)",
        version = "latest",
        chip = Esp32ChipFamily.ESP32_S3,
        category = "Home IoT",
        summary = "Merged Tasmota factory build for ESP32-S3 smart-home nodes and displays.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://raw.githubusercontent.com/tasmota/install/firmware/firmware/release/tasmota32s3.factory.bin",
        flashOffset = "0x0",
        license = "GPL-3.0",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
        boardModel = "Generic DevKit",
    ),
    Esp32Resource(
        id = "tasmota-esp32-c6-factory",
        name = "Tasmota32 Factory (ESP32-C6)",
        version = "latest",
        chip = Esp32ChipFamily.ESP32_C6,
        category = "Home IoT",
        summary = "Merged Tasmota factory firmware for Wi-Fi 6 & Zigbee/Thread ESP32-C6 boards.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://raw.githubusercontent.com/tasmota/install/firmware/firmware/release/tasmota32c6.factory.bin",
        flashOffset = "0x0",
        license = "GPL-3.0",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
        boardModel = "Generic DevKit",
    ),
)

val DefaultResourceCategories = listOf(
    "Custom",
    "Bootloader",
    "Mesh Radio",
    "Home IoT",
    "Lighting",
    "Displays & Clocks",
    "Audio & Voice AI",
    "Retro Gaming",
    "Robotics & CNC",
    "Solar & Energy",
    "REPL & Dev",
    "Wireless Lab",
    "Utility",
)

val DefaultBoardModels = listOf(
    "All Boards",
    "Generic DevKit",
    "CYD 2.8\"",
    "M5Cardputer",
    "M5StickC Plus 2",
    "M5Stack Core2",
    "Flipper Wi-Fi Devboard",
    "Heltec V3",
    "LILYGO T-Deck",
    "LILYGO T-Embed",
    "LILYGO T-Beam",
    "Xteink X3/X4",
)
