// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class CatalogSyncResult(
    val entries: List<Esp32Resource>,
    val generatedAt: String,
    val fromCache: Boolean,
    val syncedAtMs: Long,
    val statusNote: String,
)

/**
 * Syncs Sparklet's constantly updated ESP32 firmware database from GitHub with
 * HTTP ETag conditional caching, manages Field Kit offline pinned binaries, imports
 * ESP Web Tools `manifest.json` URLs, and loads/verifies `.bin` firmware images.
 */
class CatalogRepository(
    private val context: Context,
    private val store: SparkletLocalStore,
    val offlineCache: OfflineFirmwareCache = OfflineFirmwareCache(context),
    private val catalogUrl: String = DEFAULT_CATALOG_URL,
) {
    fun loadInitialCatalog(): CatalogSyncResult {
        val cachedJson = store.loadCachedCatalogJson()
        if (cachedJson != null) {
            val parsed = runCatching { Esp32ResourceCodec.decodeRemoteCatalog(cachedJson) }.getOrNull()
            if (parsed != null && parsed.entries.isNotEmpty()) {
                return CatalogSyncResult(
                    entries = parsed.entries,
                    generatedAt = parsed.generatedAt,
                    fromCache = true,
                    syncedAtMs = store.loadCatalogSyncedAtMs(),
                    statusNote = "Cached catalog (${parsed.entries.size} builds)",
                )
            }
        }
        return CatalogSyncResult(
            entries = DefaultCatalogResources,
            generatedAt = "",
            fromCache = true,
            syncedAtMs = 0L,
            statusNote = "Offline starter builds (${DefaultCatalogResources.size})",
        )
    }

    suspend fun syncLiveCatalog(forceRefresh: Boolean = false): CatalogSyncResult =
        withContext(Dispatchers.IO) {
            val cachedJson = store.loadCachedCatalogJson()
            val etag = if (forceRefresh) null else store.loadCatalogEtag()
            val conn = openHttpConnection(catalogUrl, etag = etag)
            try {
                val code = conn.responseCode
                val now = System.currentTimeMillis()
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED && cachedJson != null) {
                    store.saveCatalogSyncTimestamp(now)
                    val parsed = Esp32ResourceCodec.decodeRemoteCatalog(cachedJson)
                    return@withContext CatalogSyncResult(
                        entries = parsed.entries,
                        generatedAt = parsed.generatedAt,
                        fromCache = true,
                        syncedAtMs = now,
                        statusNote = "Up to date (${parsed.entries.size} builds)",
                    )
                }
                if (code !in 200..299) {
                    throw IOException("Catalog sync failed (HTTP $code)")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = Esp32ResourceCodec.decodeRemoteCatalog(body)
                if (parsed.entries.isEmpty()) {
                    throw IOException("Remote catalog returned zero firmware entries.")
                }
                val newEtag = conn.getHeaderField("ETag")
                store.saveCachedCatalog(body, newEtag, now)
                CatalogSyncResult(
                    entries = parsed.entries,
                    generatedAt = parsed.generatedAt,
                    fromCache = false,
                    syncedAtMs = now,
                    statusNote = "Synced ${parsed.entries.size} live builds ★",
                )
            } finally {
                conn.disconnect()
            }
        }

    /**
     * Downloads and parses an external ESP Web Tools `manifest.json` URL or custom Sparklet catalog URL.
     */
    suspend fun importManifestOrCatalogUrl(urlStr: String): List<Esp32Resource> =
        withContext(Dispatchers.IO) {
            val text = downloadText(urlStr.trim())
            val imported = EspWebToolsManifestParser.parseManifestOrCatalog(text, urlStr.trim())
            if (imported.isEmpty()) {
                throw IOException("No ESP32 builds found in manifest at $urlStr")
            }
            imported
        }

    /**
     * Downloads and saves all segments of [resource] into the Field Kit offline cache.
     */
    suspend fun pinResourceToFieldKit(
        resource: Esp32Resource,
        onSegmentProgress: (partIndex: Int, totalParts: Int, read: Long, total: Long) -> Unit = { _, _, _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val segments = resource.resolvedSegments()
        segments.forEachIndexed { idx, seg ->
            val bytes = loadSegmentBytes(
                segment = seg,
                resourceIdForCache = null, // always fetch fresh when pinning
                partIndexForCache = idx,
                onProgress = { r, t -> onSegmentProgress(idx, segments.size, r, t) },
            )
            offlineCache.saveSegment(resource.id, idx, bytes)
        }
    }

    /**
     * Loads and verifies a single [FlashSegment] binary. Checks the Field Kit offline cache
     * first when [resourceIdForCache] is provided so pinned builds flash with zero connectivity.
     */
    suspend fun loadSegmentBytes(
        segment: FlashSegment,
        resourceIdForCache: String? = null,
        partIndexForCache: Int = 0,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ByteArray = withContext(Dispatchers.IO) {
        if (resourceIdForCache != null) {
            val cached = offlineCache.readSegment(resourceIdForCache, partIndexForCache)
            if (cached != null) {
                onProgress(cached.size.toLong(), cached.size.toLong())
                return@withContext cached
            }
        }

        val rawBytes = when (segment.sourceType) {
            ResourceSourceType.REMOTE_URL -> downloadBinary(segment.sourceLocation, onProgress)
            ResourceSourceType.LOCAL_BINARY -> readLocalBinary(segment.sourceLocation, onProgress)
        }
        if (rawBytes.isEmpty()) {
            throw IOException("Loaded binary for '${segment.label}' is empty (0 bytes).")
        }

        val expectedSha = segment.sha256.trim().lowercase()
        val zipPattern = segment.zipEntryRegex.trim()

        if (zipPattern.isNotEmpty()) {
            if (expectedSha.isNotEmpty()) {
                val archiveSha = sha256Hex(rawBytes)
                if (archiveSha != expectedSha) {
                    throw IOException(
                        "Archive SHA-256 mismatch for '${segment.label}'! Expected ${expectedSha.take(12)}…, got ${archiveSha.take(12)}…",
                    )
                }
            }
            return@withContext extractZipEntry(rawBytes, zipPattern)
        }

        if (expectedSha.isNotEmpty()) {
            val actualSha = sha256Hex(rawBytes)
            if (actualSha != expectedSha) {
                throw IOException(
                    "SHA-256 mismatch for '${segment.label}'! Expected ${expectedSha.take(12)}…, got ${actualSha.take(12)}…",
                )
            }
        }
        rawBytes
    }

    private fun downloadText(urlStr: String): String {
        val bytes = downloadBinary(urlStr) { _, _ -> }
        return String(bytes, Charsets.UTF_8)
    }

    private fun downloadBinary(
        urlStr: String,
        onProgress: (Long, Long) -> Unit,
    ): ByteArray {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects < 6) {
            val conn = openHttpConnection(currentUrl, etag = null)
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("Redirect without Location header.")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("Failed to download firmware (HTTP $code)")
                }
                val total = conn.contentLengthLong
                val out = ByteArrayOutputStream(
                    if (total > 0) total.toInt().coerceAtMost(16 * 1024 * 1024) else 262_144,
                )
                val buf = ByteArray(16_384)
                var readTotal = 0L
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        onProgress(readTotal, total)
                    }
                }
                return out.toByteArray()
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects while downloading firmware.")
    }

    private fun readLocalBinary(
        location: String,
        onProgress: (Long, Long) -> Unit,
    ): ByteArray {
        val bytes = if (location.startsWith("content://", ignoreCase = true) ||
            location.startsWith("file://", ignoreCase = true)
        ) {
            val uri = Uri.parse(location)
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IOException("Unable to open local file URI: $location")
        } else {
            val file = File(location)
            if (!file.exists()) throw IOException("Local firmware file not found: $location")
            file.readBytes()
        }
        onProgress(bytes.size.toLong(), bytes.size.toLong())
        return bytes
    }

    private fun openHttpConnection(urlStr: String, etag: String?): HttpURLConnection {
        return (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 45_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Sparklet-Android/0.4")
            setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            if (!etag.isNullOrBlank()) {
                setRequestProperty("If-None-Match", etag)
            }
        }
    }

    companion object {
        const val DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/Kabifff/Sparklet/main/catalog/firmware-catalog.json"

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun extractZipEntry(zipBytes: ByteArray, entryRegex: String): ByteArray {
            val regex = Regex(entryRegex)
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory && regex.containsMatchIn(entry.name)) {
                        val extracted = zis.readBytes()
                        if (extracted.isEmpty()) {
                            throw IOException("Matched zip entry '${entry.name}' is empty.")
                        }
                        return extracted
                    }
                }
            }
            throw IOException("No firmware file matching /$entryRegex/ found inside zip archive.")
        }
    }
}
