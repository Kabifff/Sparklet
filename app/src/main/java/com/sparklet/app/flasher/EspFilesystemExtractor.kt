// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class EspFsType(val label: String) {
    SPIFFS("SPIFFS"),
    LITTLEFS("LittleFS"),
    NVS("ESP-IDF NVS"),
    UNKNOWN("Raw / Unknown"),
}

data class ExtractedFsEntry(
    val name: String,
    val sizeBytes: Int,
    val offsetHex: String,
    val preview: String,
    val payloadBytes: ByteArray = ByteArray(0),
)

data class FilesystemInspectionReport(
    val fsType: EspFsType,
    val totalBytes: Int,
    val entries: List<ExtractedFsEntry>,
    val summary: String,
)

/**
 * Inspects and extracts entries from dumped ESP32 filesystem partitions:
 * - **ESP-IDF NVS** (`0xFE` active pages, 32-byte entry table with namespaces & string/int keys)
 * - **SPIFFS** (256-byte page object index headers with 32-byte filenames & contiguous data pages)
 * - **LittleFS** (`"littlefs"` superblock detection + embedded readable file/config scanning)
 */
object EspFilesystemExtractor {
    private val LITTLEFS_MAGIC = "littlefs".toByteArray(Charsets.US_ASCII)

    fun inspect(bytes: ByteArray): FilesystemInspectionReport {
        if (bytes.isEmpty()) {
            return FilesystemInspectionReport(EspFsType.UNKNOWN, 0, emptyList(), "Empty partition dump (0 B).")
        }

        // 1. Check for LittleFS superblock ("littlefs" at offset 8 or 0x1008)
        if (hasMagicAt(bytes, 8, LITTLEFS_MAGIC) || hasMagicAt(bytes, 0x1008, LITTLEFS_MAGIC)) {
            return inspectLittleFs(bytes)
        }

        // 2. Check for ESP-IDF NVS page header (state = 0xFFFFFFFE LE at offset 0, version = 0xFE at +8)
        if (isNvsPartition(bytes)) {
            return inspectNvs(bytes)
        }

        // 3. Attempt SPIFFS object-index header scan (standard 256-byte pages, 32-byte obj_name)
        val spiffsEntries = scanSpiffsEntries(bytes)
        if (spiffsEntries.isNotEmpty()) {
            return FilesystemInspectionReport(
                fsType = EspFsType.SPIFFS,
                totalBytes = bytes.size,
                entries = spiffsEntries,
                summary = "SPIFFS partition (${bytes.size / 1024} KB) • ${spiffsEntries.size} file(s) discovered",
            )
        }

        return FilesystemInspectionReport(
            fsType = EspFsType.UNKNOWN,
            totalBytes = bytes.size,
            entries = emptyList(),
            summary = "Raw / erased partition (${bytes.size / 1024} KB) — no SPIFFS, LittleFS, or NVS structures recognized.",
        )
    }

    private fun isNvsPartition(bytes: ByteArray): Boolean {
        if (bytes.size < 4096) return false
        val state = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        val version = bytes[8].toInt() and 0xFF
        val validState = state == 0xFFFFFFFEL || state == 0xFFFFFFFCL
        return validState && (version == 0xFE || version == 0xFF)
    }

    private fun inspectNvs(bytes: ByteArray): FilesystemInspectionReport {
        val entries = mutableListOf<ExtractedFsEntry>()
        val pageSize = 4096
        var pageOffset = 0
        while (pageOffset + pageSize <= bytes.size) {
            val state = ByteBuffer.wrap(bytes, pageOffset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (state == 0xFFFFFFFEL || state == 0xFFFFFFFCL) {
                // Entry bitmap sits at pageOffset + 32 (32 bytes = 126 entries, 2 bits each)
                // Entries start at pageOffset + 64, 32 bytes per entry
                var entryIdx = 0
                while (entryIdx < 126) {
                    val bitmapByte = bytes[pageOffset + 32 + (entryIdx / 4)].toInt() and 0xFF
                    val entryState = (bitmapByte ushr ((entryIdx % 4) * 2)) and 0x03
                    val pos = pageOffset + 64 + entryIdx * 32
                    if (entryState == 0x02 && pos + 32 <= bytes.size) { // WRITTEN (0b10)
                        val nsIndex = bytes[pos].toInt() and 0xFF
                        val type = bytes[pos + 1].toInt() and 0xFF
                        val span = (bytes[pos + 2].toInt() and 0xFF).coerceAtLeast(1)
                        val key = readCString(bytes, pos + 8, 16)
                        if (key.isNotEmpty()) {
                            val (valuePreview, payload) = when {
                                nsIndex == 0 && type == 0x01 -> {
                                    val nsId = bytes[pos + 24].toInt() and 0xFF
                                    "Namespace #$nsId" to ByteArray(0)
                                }
                                type == 0x21 && span > 1 -> { // NVS_TYPE_STR
                                    val strLen = ByteBuffer.wrap(bytes, pos + 24, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                                    val dataStart = pos + 32
                                    val safeLen = strLen.coerceAtMost(bytes.size - dataStart).coerceAtLeast(0)
                                    val raw = bytes.copyOfRange(dataStart, dataStart + safeLen)
                                    val text = String(raw, Charsets.UTF_8).trimEnd('\u0000')
                                    "\"${text.take(64)}\"" to raw
                                }
                                type == 0x01 -> "u8=${bytes[pos + 24].toInt() and 0xFF}" to ByteArray(0)
                                type == 0x04 -> {
                                    val v = ByteBuffer.wrap(bytes, pos + 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                                    "u32=$v" to ByteArray(0)
                                }
                                else -> "type=0x${type.toString(16)} (${span * 32} B)" to ByteArray(0)
                            }
                            entries.add(
                                ExtractedFsEntry(
                                    name = if (nsIndex == 0) "[NS] $key" else "ns$nsIndex/$key",
                                    sizeBytes = span * 32,
                                    offsetHex = "0x${pos.toString(16).uppercase()}",
                                    preview = valuePreview,
                                    payloadBytes = payload,
                                ),
                            )
                        }
                        entryIdx += span
                    } else {
                        entryIdx++
                    }
                }
            }
            pageOffset += pageSize
        }
        return FilesystemInspectionReport(
            fsType = EspFsType.NVS,
            totalBytes = bytes.size,
            entries = entries,
            summary = "ESP-IDF NVS partition (${bytes.size / 1024} KB) • ${entries.size} key/namespace entry(s)",
        )
    }

    private fun scanSpiffsEntries(bytes: ByteArray): List<ExtractedFsEntry> {
        val pageSize = 256
        val entries = mutableListOf<ExtractedFsEntry>()
        val seenNames = HashSet<String>()
        var pageOffset = 0
        while (pageOffset + pageSize <= bytes.size) {
            val objId = ByteBuffer.wrap(bytes, pageOffset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val spanIx = ByteBuffer.wrap(bytes, pageOffset + 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val flags = bytes[pageOffset + 4].toInt() and 0xFF
            // Object index header page: objId has MSB set (0x8000) & not erased (0xFFFF), spanIx == 0, finalized/used
            val isIndexHeader = (objId and 0x8000) != 0 && objId != 0xFFFF && spanIx == 0 && (flags and 0x80) == 0
            if (isIndexHeader) {
                val fileSize = ByteBuffer.wrap(bytes, pageOffset + 5, 4).order(ByteOrder.LITTLE_ENDIAN).int
                val type = bytes[pageOffset + 9].toInt() and 0xFF
                val name = readCString(bytes, pageOffset + 10, 32)
                if (type == 0x01 && name.isNotEmpty() && name.startsWith("/") && fileSize in 0..bytes.size && seenNames.add(name)) {
                    // Attempt to read first data page payload if next page belongs to same file id
                    val dataObjId = objId and 0x7FFF
                    val dataPayload = collectSpiffsDataPages(bytes, dataObjId, fileSize, pageSize)
                    val previewText = buildPreview(dataPayload)
                    entries.add(
                        ExtractedFsEntry(
                            name = name,
                            sizeBytes = fileSize,
                            offsetHex = "0x${pageOffset.toString(16).uppercase()}",
                            preview = previewText,
                            payloadBytes = dataPayload,
                        ),
                    )
                }
            }
            pageOffset += pageSize
        }
        return entries
    }

    private fun collectSpiffsDataPages(bytes: ByteArray, dataObjId: Int, fileSize: Int, pageSize: Int): ByteArray {
        if (fileSize <= 0) return ByteArray(0)
        val headerLen = 5
        val payloadPerPage = pageSize - headerLen
        val pageMap = sortedMapOf<Int, ByteArray>()
        var pageOffset = 0
        while (pageOffset + pageSize <= bytes.size) {
            val objId = ByteBuffer.wrap(bytes, pageOffset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val spanIx = ByteBuffer.wrap(bytes, pageOffset + 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            val flags = bytes[pageOffset + 4].toInt() and 0xFF
            if (objId == dataObjId && (flags and 0x80) == 0) {
                pageMap[spanIx] = bytes.copyOfRange(pageOffset + headerLen, pageOffset + pageSize)
            }
            pageOffset += pageSize
        }
        val out = ByteArray(fileSize)
        var written = 0
        for (chunk in pageMap.values) {
            val copy = minOf(chunk.size, fileSize - written)
            if (copy <= 0) break
            System.arraycopy(chunk, 0, out, written, copy)
            written += copy
        }
        return if (written > 0) out.copyOf(written) else ByteArray(0)
    }

    private fun inspectLittleFs(bytes: ByteArray): FilesystemInspectionReport {
        val entries = mutableListOf<ExtractedFsEntry>()
        val nameRegex = Regex("""([A-Za-z0-9_./-]{2,40}\.(?:json|txt|cfg|ini|html|js|css|csv|py|bin|pem|cert|log))""")
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val seen = HashSet<String>()
        for (match in nameRegex.findAll(ascii)) {
            val fname = match.groupValues[1]
            if (seen.add(fname)) {
                val pos = match.range.first
                val snippetStart = (pos + fname.length).coerceAtMost(bytes.size)
                val snippetEnd = (snippetStart + 96).coerceAtMost(bytes.size)
                val preview = buildPreview(bytes.copyOfRange(snippetStart, snippetEnd))
                entries.add(
                    ExtractedFsEntry(
                        name = fname,
                        sizeBytes = 0,
                        offsetHex = "0x${pos.toString(16).uppercase()}",
                        preview = preview,
                    ),
                )
            }
            if (entries.size >= 64) break
        }
        return FilesystemInspectionReport(
            fsType = EspFsType.LITTLEFS,
            totalBytes = bytes.size,
            entries = entries,
            summary = "LittleFS image (${bytes.size / 1024} KB) • ${entries.size} file reference(s) detected",
        )
    }

    private fun hasMagicAt(bytes: ByteArray, offset: Int, magic: ByteArray): Boolean {
        if (offset + magic.size > bytes.size) return false
        for (i in magic.indices) {
            if (bytes[offset + i] != magic[i]) return false
        }
        return true
    }

    private fun readCString(bytes: ByteArray, offset: Int, maxLen: Int): String {
        var end = offset
        val limit = minOf(bytes.size, offset + maxLen)
        while (end < limit && bytes[end] != 0.toByte()) {
            val ch = bytes[end].toInt() and 0xFF
            if (ch < 0x20 || ch > 0x7E) return ""
            end++
        }
        return if (end > offset) String(bytes, offset, end - offset, Charsets.US_ASCII) else ""
    }

    private fun buildPreview(data: ByteArray): String {
        if (data.isEmpty()) return "(binary / metadata)"
        val printable = data.take(80).map { b ->
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) c.toChar() else '.'
        }.joinToString("").trim('.')
        return printable.ifBlank { "(binary ${data.size} B)" }
    }
}
