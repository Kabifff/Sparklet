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
    val origin: ResourceOrigin = ResourceOrigin.MANUAL,
    val updatedLabel: String = "Added manually",
)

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
                            origin = ResourceOrigin.fromName(obj.optString("origin")),
                            updatedLabel = obj.optString("updatedLabel", "Added manually"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

val DefaultCatalogResources = listOf(
    Esp32Resource(
        id = "catalog-meshtastic",
        name = "Meshtastic Pocket Node",
        version = "v2.6.4",
        chip = Esp32ChipFamily.ESP32_S3,
        category = "Mesh Radio",
        summary = "Off-grid LoRa messaging & telemetry firmware with auto-detected board profiles.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://github.com/meshtastic/firmware/releases/latest",
        flashOffset = "0x10000",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Synced 12m ago",
    ),
    Esp32Resource(
        id = "catalog-wled",
        name = "WLED Atomic Ambience",
        version = "v0.15.0",
        chip = Esp32ChipFamily.ESP32,
        category = "Lighting",
        summary = "Addressable LED controller with warm retro palettes and Wi-Fi presets.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://github.com/Aircoookie/WLED/releases/latest",
        flashOffset = "0x10000",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Synced 1h ago",
    ),
    Esp32Resource(
        id = "catalog-micropython",
        name = "MicroPython Space Lab",
        version = "v1.24.1",
        chip = Esp32ChipFamily.ESP32_C6,
        category = "REPL & IoT",
        summary = "Interactive Python runtime ready for sensors, Thread/Zigbee, and rapid tinkering.",
        sourceType = ResourceSourceType.REMOTE_URL,
        sourceLocation = "https://micropython.org/download/ESP32_GENERIC_C6/",
        flashOffset = "0x0",
        origin = ResourceOrigin.LIVE_CATALOG,
        updatedLabel = "Synced 3h ago",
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
