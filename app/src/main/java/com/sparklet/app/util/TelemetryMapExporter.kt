// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.util

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class GeoTelemetryPoint(
    val label: String,
    val identifier: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double = 0.0,
    val channel: Int? = null,
    val rssiDbm: Int? = null,
    val securityOrType: String = "",
    val timestamp: String = "",
)

data class TelemetryLogSummary(
    val totalLinesScanned: Int,
    val points: List<GeoTelemetryPoint>,
    val uniqueIdentifiers: Int,
    val channelHistogram: Map<Int, Int>,
    val securityBreakdown: Map<String, Int>,
) {
    fun summaryLine(): String =
        "${points.size} geo points • $uniqueIdentifiers unique nodes • ${channelHistogram.size} channels"
}

/**
 * Parses WiGLE CSV wardrive logs, generic lat/lon CSV telemetry, and NMEA `$GPGGA`/`$GNGGA`
 * GPS sentences into structured points and exports valid KML 2.2 or RFC 7946 GeoJSON files.
 */
object TelemetryMapExporter {

    fun parseText(rawText: String): TelemetryLogSummary {
        val lines = rawText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val points = mutableListOf<GeoTelemetryPoint>()

        var isWigle = false
        var headerIndex = -1
        var latCol = -1
        var lonCol = -1
        var altCol = -1
        var nameCol = -1
        var idCol = -1
        var chanCol = -1
        var rssiCol = -1
        var authCol = -1
        var timeCol = -1

        for ((idx, line) in lines.withIndex()) {
            if (line.startsWith("WigleWifi-", ignoreCase = true)) {
                isWigle = true
                continue
            }
            if (line.startsWith("\$GPGGA", ignoreCase = true) || line.startsWith("\$GNGGA", ignoreCase = true)) {
                parseNmeaGga(line)?.let { points.add(it) }
                continue
            }
            if (headerIndex < 0 && line.contains(",")) {
                val cols = splitCsv(line).map { it.trim().lowercase(Locale.US) }
                val foundLat = cols.indexOfFirst { it == "currentlatitude" || it == "lat" || it == "latitude" }
                val foundLon = cols.indexOfFirst { it == "currentlongitude" || it == "lon" || it == "lng" || it == "longitude" }
                if (foundLat >= 0 && foundLon >= 0) {
                    headerIndex = idx
                    latCol = foundLat
                    lonCol = foundLon
                    altCol = cols.indexOfFirst { it.startsWith("alt") }
                    nameCol = cols.indexOfFirst { it == "ssid" || it == "name" || it == "label" }
                    idCol = cols.indexOfFirst { it == "mac" || it == "bssid" || it == "id" }
                    chanCol = cols.indexOfFirst { it == "channel" || it == "ch" }
                    rssiCol = cols.indexOfFirst { it == "rssi" || it == "signal" }
                    authCol = cols.indexOfFirst { it == "authmode" || it == "security" || it == "type" }
                    timeCol = cols.indexOfFirst { it == "firstseen" || it == "timestamp" || it == "time" }
                    continue
                }
            }

            if (headerIndex >= 0 && idx > headerIndex && line.contains(",")) {
                val cols = splitCsv(line)
                val lat = cols.getOrNull(latCol)?.toDoubleOrNull() ?: continue
                val lon = cols.getOrNull(lonCol)?.toDoubleOrNull() ?: continue
                if (!isValidCoord(lat, lon)) continue
                val alt = cols.getOrNull(altCol)?.toDoubleOrNull() ?: 0.0
                val id = cols.getOrNull(idCol)?.trim().orEmpty()
                val rawName = cols.getOrNull(nameCol)?.trim().orEmpty()
                val label = rawName.ifEmpty { id.ifEmpty { "Point #${points.size + 1}" } }
                val chan = cols.getOrNull(chanCol)?.toIntOrNull()
                val rssi = cols.getOrNull(rssiCol)?.toIntOrNull()
                val auth = cols.getOrNull(authCol)?.trim().orEmpty().ifEmpty { if (isWigle) "WIFI" else "TELEMETRY" }
                val ts = cols.getOrNull(timeCol)?.trim().orEmpty()
                points.add(
                    GeoTelemetryPoint(
                        label = label,
                        identifier = id.ifEmpty { label },
                        latitude = lat,
                        longitude = lon,
                        altitudeMeters = alt,
                        channel = chan,
                        rssiDbm = rssi,
                        securityOrType = auth,
                        timestamp = ts,
                    ),
                )
            }
        }

        val uniqueIds = points.map { it.identifier }.toSet().size
        val channels = points.mapNotNull { it.channel }.groupingBy { it }.eachCount().toSortedMap()
        val security = points.map { simplifyAuth(it.securityOrType) }.groupingBy { it }.eachCount()

        return TelemetryLogSummary(
            totalLinesScanned = lines.size,
            points = points,
            uniqueIdentifiers = uniqueIds,
            channelHistogram = channels,
            securityBreakdown = security,
        )
    }

    fun toKml(summary: TelemetryLogSummary, documentName: String = "Sparklet Telemetry Map"): String {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2">""")
        sb.appendLine("  <Document>")
        sb.appendLine("    <name>${escapeXml(documentName)}</name>")
        sb.appendLine("    <description>${escapeXml(summary.summaryLine())}</description>")
        summary.points.forEach { pt ->
            val descParts = buildList {
                if (pt.identifier.isNotBlank()) add("ID: ${pt.identifier}")
                if (pt.securityOrType.isNotBlank()) add("Type: ${pt.securityOrType}")
                pt.channel?.let { add("Ch: $it") }
                pt.rssiDbm?.let { add("RSSI: $it dBm") }
                if (pt.timestamp.isNotBlank()) add("Time: ${pt.timestamp}")
            }.joinToString(" | ")
            sb.appendLine("    <Placemark>")
            sb.appendLine("      <name>${escapeXml(pt.label)}</name>")
            sb.appendLine("      <description>${escapeXml(descParts)}</description>")
            sb.appendLine("      <Point>")
            sb.appendLine("        <coordinates>${pt.longitude},${pt.latitude},${pt.altitudeMeters}</coordinates>")
            sb.appendLine("      </Point>")
            sb.appendLine("    </Placemark>")
        }
        sb.appendLine("  </Document>")
        sb.appendLine("</kml>")
        return sb.toString()
    }

    fun toGeoJson(summary: TelemetryLogSummary): String {
        val features = JSONArray()
        summary.points.forEach { pt ->
            val coords = JSONArray().put(pt.longitude).put(pt.latitude).put(pt.altitudeMeters)
            val geom = JSONObject().put("type", "Point").put("coordinates", coords)
            val props = JSONObject().apply {
                put("label", pt.label)
                put("identifier", pt.identifier)
                put("securityOrType", pt.securityOrType)
                pt.channel?.let { put("channel", it) }
                pt.rssiDbm?.let { put("rssiDbm", it) }
                if (pt.timestamp.isNotBlank()) put("timestamp", pt.timestamp)
            }
            features.put(
                JSONObject()
                    .put("type", "Feature")
                    .put("geometry", geom)
                    .put("properties", props),
            )
        }
        return JSONObject()
            .put("type", "FeatureCollection")
            .put("features", features)
            .toString(2)
    }

    private fun parseNmeaGga(sentence: String): GeoTelemetryPoint? {
        val parts = sentence.substringBefore("*").split(",")
        if (parts.size < 10) return null
        val fixQuality = parts[6].toIntOrNull() ?: 0
        if (fixQuality <= 0) return null
        val lat = parseNmeaCoord(parts[2], parts[3]) ?: return null
        val lon = parseNmeaCoord(parts[4], parts[5]) ?: return null
        if (!isValidCoord(lat, lon)) return null
        val alt = parts[9].toDoubleOrNull() ?: 0.0
        val utc = parts[1]
        return GeoTelemetryPoint(
            label = "GPS Fix $utc",
            identifier = "NMEA-$utc",
            latitude = lat,
            longitude = lon,
            altitudeMeters = alt,
            securityOrType = "GNSS",
            timestamp = utc,
        )
    }

    private fun parseNmeaCoord(raw: String, hemi: String): Double? {
        val value = raw.toDoubleOrNull() ?: return null
        val degrees = (value / 100.0).toInt()
        val minutes = value - (degrees * 100.0)
        var decimal = degrees + (minutes / 60.0)
        if (hemi.equals("S", ignoreCase = true) || hemi.equals("W", ignoreCase = true)) {
            decimal = -decimal
        }
        return decimal
    }

    private fun isValidCoord(lat: Double, lon: Double): Boolean =
        lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    private fun simplifyAuth(raw: String): String = when {
        raw.contains("WPA3", ignoreCase = true) -> "WPA3"
        raw.contains("WPA2", ignoreCase = true) -> "WPA2"
        raw.contains("WPA", ignoreCase = true) -> "WPA"
        raw.contains("WEP", ignoreCase = true) -> "WEP"
        raw.contains("BLE", ignoreCase = true) || raw.contains("BT", ignoreCase = true) -> "BLE"
        raw.contains("GNSS", ignoreCase = true) -> "GNSS"
        raw.contains("OPEN", ignoreCase = true) || raw == "[ESS]" -> "Open"
        raw.isBlank() -> "Other"
        else -> raw.take(16)
    }

    private fun splitCsv(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(cur.toString())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
        }
        result.add(cur.toString())
        return result
    }

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
