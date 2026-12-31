package com.sparklet.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class CatalogSyncResult(
    val entries: List<Esp32Resource>,
    val generatedAt: String,
    val fromCache: Boolean,
    val syncedAtMs: Long,
    val statusNote: String,
)

/**
 * Syncs Sparklet's constantly updated ESP32 firmware database from GitHub with
 * HTTP ETag conditional caching, and loads/verifies `.bin` firmware binaries
 * from remote HTTPS URLs or local Android storage URIs.
 */
class CatalogRepository(
    private val context: Context,
    private val store: SparkletLocalStore,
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
     * Downloads a remote `.bin` image (following HTTP redirects with progress callbacks)
     * or reads a manually added local `.bin` file, verifying SHA-256 when provided.
     */
    suspend fun loadFirmwareBytes(
        resource: Esp32Resource,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ByteArray = withContext(Dispatchers.IO) {
        val bytes = when (resource.sourceType) {
            ResourceSourceType.REMOTE_URL -> downloadBinary(resource.sourceLocation, onProgress)
            ResourceSourceType.LOCAL_BINARY -> readLocalBinary(resource.sourceLocation, onProgress)
        }
        if (bytes.isEmpty()) {
            throw IOException("Loaded firmware binary is empty (0 bytes).")
        }
        val expectedSha = resource.sha256.trim().lowercase()
        if (expectedSha.isNotEmpty()) {
            val actualSha = sha256Hex(bytes)
            if (actualSha != expectedSha) {
                throw IOException(
                    "SHA-256 mismatch! Expected ${expectedSha.take(12)}…, got ${actualSha.take(12)}…",
                )
            }
        }
        bytes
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
                val out = ByteArrayOutputStream(if (total > 0) total.toInt().coerceAtMost(8 * 1024 * 1024) else 262_144)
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
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Sparklet-Android/0.2")
            setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            if (!etag.isNullOrBlank()) {
                setRequestProperty("If-None-Match", etag)
            }
        }
        return conn
    }

    companion object {
        const val DEFAULT_CATALOG_URL =
            "https://raw.githubusercontent.com/Kabifff/Sparklet/main/catalog/firmware-catalog.json"

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
