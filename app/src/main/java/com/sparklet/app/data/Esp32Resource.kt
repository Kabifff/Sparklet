package com.sparklet.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class Esp32ChipFamily(val label: String) {
    ESP32("ESP32"),
    ESP32_S2("ESP32-S2"),
    ESP32_S3("ESP32-S3"),
    ESP32_C3("ESP32-C3"),
    ESP32_C6("ESP32-C6"),
    ESP32_H2("ESP32-H2"),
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
    val origin: ResourceOrigin = ResourceOrigin.MANUAL,
    val updatedLabel: String = "Added manually",
) {
    fun flashOffsetInt(): Int {
        val normalized = Esp32ResourceValidator.normalizeFlashOffset(flashOffset)
        return normalized.removePrefix("0x").toLongOrNull(16)?.toInt() ?: 0x10000
    }

    fun formattedSize(): String {
        if (sizeBytes <= 0L) return ""
        return if (sizeBytes >= 1024L * 1024L) {
            "${"%.2f".format(sizeBytes / (1024f * 1024f))} MB"
        } else {
            "${(sizeBytes / 1024L).coerceAtLeast(1L)} KB"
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
                    put("origin", res.origin.name)
                    put("updatedLabel", res.updatedLabel)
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
                            origin = ResourceOrigin.fromName(obj.optString("origin")),
                            updatedLabel = obj.optString("updatedLabel", "Added manually"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Decodes the auto-updated `catalog/firmware-catalog.json` document hosted on GitHub.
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
                add(
                    Esp32Resource(
                        id = obj.optString("id", "catalog-$i"),
                        name = obj.optString("name", "ESP32 Firmware"),
                        version = obj.optString("version", "latest"),
                        chip = Esp32ChipFamily.fromLabel(obj.optString("chip", "ESP32")),
                        category = obj.optString("category", "Utility"),
                        summary = obj.optString("summary", ""),
                        sourceType = ResourceSourceType.REMOTE_URL,
                        sourceLocation = obj.optString("downloadUrl", ""),
                        flashOffset = Esp32ResourceValidator.normalizeFlashOffset(
                            obj.optString("flashOffset", "0x10000"),
                        ),
                        sha256 = obj.optString("sha256", ""),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        projectUrl = obj.optString("projectUrl", ""),
                        origin = ResourceOrigin.LIVE_CATALOG,
                        updatedLabel = shortDate,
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
        id = "wled-esp32",
        name = "WLED Addressable LEDs (ESP32)",
        version = "v16.1.0",
        chip = Esp32ChipFamily.ESP32,
        category = "Lighting",
        summary = "Fast Wi-Fi & MQTT controller for addressable LED strips with retro palettes.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://github.com/wled/WLED/releases/download/v16.1.0/WLED_16.1.0_ESP32.bin",
        flashOffset = "0x10000",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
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
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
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
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Starter DB",
    ),
)

val DefaultResourceCategories = listOf(
    "Custom",
    "Mesh Radio",
    "Home IoT",
    "Lighting",
    "Audio",
    "Utility",
)
