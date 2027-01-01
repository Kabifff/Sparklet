// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant

enum class AppUpdateMode(
    val prefValue: String,
    val label: String,
    val shortLabel: String,
) {
    MANUAL("manual", "Manual only (check on demand)", "Manual"),
    AUTO_CHECK("auto_check", "Opt-in: Check for updates automatically", "Auto Check"),
    AUTO_DOWNLOAD_INSTALL(
        "auto_install",
        "Opt-in: Check, download & install automatically",
        "Auto Install",
    ),
    ;

    companion object {
        fun fromPref(raw: String?): AppUpdateMode =
            entries.firstOrNull { it.prefValue.equals(raw?.trim(), ignoreCase = true) }
                ?: MANUAL
    }
}

enum class AppUpdateInterval(
    val prefValue: String,
    val label: String,
    val shortLabel: String,
    val intervalMs: Long,
) {
    STARTUP_ONLY("startup_only", "Startup only (no timer)", "Startup", 0L),
    EVERY_6_HOURS("6h", "Every 6 hours", "6h", 6L * 3_600_000L),
    EVERY_12_HOURS("12h", "Every 12 hours", "12h", 12L * 3_600_000L),
    EVERY_24_HOURS("24h", "Every 24 hours", "24h", 24L * 3_600_000L),
    WEEKLY("weekly", "Once a week", "Weekly", 7L * 24L * 3_600_000L),
    ;

    companion object {
        fun fromPref(raw: String?): AppUpdateInterval =
            entries.firstOrNull { it.prefValue.equals(raw?.trim(), ignoreCase = true) }
                ?: EVERY_24_HOURS
    }
}

data class AppReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val versionLabel: String,
    val commitSha: String,
    val htmlUrl: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val updatedAtUtc: String,
)

data class AppUpdateCheckResult(
    val updateAvailable: Boolean,
    val skipped: Boolean,
    val release: AppReleaseInfo?,
    val summary: String,
)

object AppUpdateEvaluator {
    private val semverRegex = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""")
    private val commitParenRegex = Regex("""\(([0-9a-fA-F]{7,40})\)""")
    private val shaHexRegex = Regex("""^[0-9a-f]{64}$""")

    fun shouldRunScheduledCheck(
        mode: AppUpdateMode,
        checkOnStartup: Boolean,
        interval: AppUpdateInterval,
        lastCheckEpochMs: Long,
        nowEpochMs: Long,
        isStartup: Boolean,
    ): Boolean {
        if (mode == AppUpdateMode.MANUAL) return false
        val period = interval.intervalMs
        if (isStartup) {
            if (checkOnStartup) return true
            return period > 0L && (lastCheckEpochMs <= 0L || (nowEpochMs - lastCheckEpochMs) >= period)
        }
        if (period <= 0L) return false
        return lastCheckEpochMs <= 0L || (nowEpochMs - lastCheckEpochMs) >= period
    }

    fun parseSemver(raw: String): Triple<Int, Int, Int>? {
        val m = semverRegex.find(raw) ?: return null
        return Triple(
            m.groupValues[1].toIntOrNull() ?: return null,
            m.groupValues[2].toIntOrNull() ?: return null,
            m.groupValues[3].toIntOrNull() ?: 0,
        )
    }

    fun compareSemver(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int {
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }

    fun extractCommitSha(releaseName: String, tagName: String = ""): String {
        for (text in listOf(releaseName, tagName)) {
            val m = commitParenRegex.find(text)
            if (m != null) return m.groupValues[1].lowercase().take(7)
        }
        return ""
    }

    fun parseReleaseDocument(jsonText: String, isFullEdition: Boolean): AppReleaseInfo {
        val doc = JSONObject(jsonText)
        val assets = doc.optJSONArray("assets") ?: JSONArray()
        val expectedName = if (isFullEdition) "Sparklet-Full-Android.apk" else "Sparklet-FDroid-Android.apk"
        var matched: JSONObject? = null
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name", "")
            if (name.equals(expectedName, ignoreCase = true)) {
                matched = item
                break
            }
        }
        if (matched == null) {
            val needle = if (isFullEdition) "full" else "fdroid"
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name", "").lowercase()
                if (name.endsWith(".apk") && name.contains(needle)) {
                    matched = item
                    break
                }
            }
        }
        val asset = matched ?: throw IOException("Latest GitHub release has no matching Android APK asset.")
        val downloadUrl = asset.optString("browser_download_url", "")
        if (downloadUrl.isBlank()) throw IOException("Release APK asset is missing a download URL.")

        val tagName = doc.optString("tag_name", "latest")
        val releaseName = doc.optString("name", tagName).ifBlank { tagName }
        val commitSha = extractCommitSha(releaseName, tagName)
        val sem = parseSemver(tagName)
        val versionLabel = when {
            sem != null -> "v${sem.first}.${sem.second}.${sem.third}"
            commitSha.isNotEmpty() -> "latest ($commitSha)"
            else -> tagName
        }

        val rawDigest = asset.optString("digest", "")
        val sha256 = if (rawDigest.startsWith("sha256:", ignoreCase = true)) {
            rawDigest.substringAfter(":").trim().lowercase().takeIf { shaHexRegex.matches(it) }.orEmpty()
        } else {
            ""
        }

        return AppReleaseInfo(
            tagName = tagName,
            releaseName = releaseName,
            versionLabel = versionLabel,
            commitSha = commitSha,
            htmlUrl = doc.optString("html_url", DEFAULT_RELEASES_PAGE_URL),
            notes = doc.optString("body", "").trim(),
            assetName = asset.optString("name", expectedName),
            downloadUrl = downloadUrl,
            sizeBytes = asset.optLong("size", 0L),
            sha256 = sha256,
            updatedAtUtc = asset.optString("updated_at", doc.optString("published_at", "")),
        )
    }

    fun evaluateUpdate(
        remote: AppReleaseInfo,
        currentVersion: String,
        currentCommit: String,
        builtAtUtc: String,
        skippedId: String = "",
        lastInstalledSha: String = "",
    ): AppUpdateCheckResult {
        val remoteId = (remote.sha256.ifBlank { remote.commitSha.ifBlank { remote.tagName } }).lowercase()
        val isSkipped = skippedId.isNotBlank() && remoteId == skippedId.lowercase()

        if (remote.sha256.isNotBlank() && lastInstalledSha.equals(remote.sha256, ignoreCase = true)) {
            return AppUpdateCheckResult(false, false, remote, "Up to date — installed ${remote.versionLabel}.")
        }

        val localSem = parseSemver(currentVersion)
        val remoteSem = parseSemver(remote.tagName)
        if (localSem != null && remoteSem != null) {
            val cmp = compareSemver(remoteSem, localSem)
            if (cmp > 0) {
                return AppUpdateCheckResult(
                    updateAvailable = true,
                    skipped = isSkipped,
                    release = remote,
                    summary = "Update available: ${remote.versionLabel} (current v$currentVersion).",
                )
            }
            if (cmp < 0) {
                return AppUpdateCheckResult(false, false, remote, "Up to date (v$currentVersion).")
            }
        }

        if (remote.commitSha.isNotBlank()) {
            if (currentCommit.isNotBlank() && remote.commitSha.equals(currentCommit, ignoreCase = true)) {
                return AppUpdateCheckResult(false, false, remote, "Up to date — build $currentCommit.")
            }
            val localInst = runCatching { Instant.parse(builtAtUtc) }.getOrNull()
            val remoteInst = runCatching { Instant.parse(remote.updatedAtUtc) }.getOrNull()
            if (localInst != null && remoteInst != null && !remoteInst.isAfter(localInst.plusSeconds(300))) {
                return AppUpdateCheckResult(false, false, remote, "Up to date — local build is current.")
            }
            return AppUpdateCheckResult(
                updateAvailable = true,
                skipped = isSkipped,
                release = remote,
                summary = "Update available: ${remote.releaseName}.",
            )
        }

        val localInst = runCatching { Instant.parse(builtAtUtc) }.getOrNull()
        val remoteInst = runCatching { Instant.parse(remote.updatedAtUtc) }.getOrNull()
        if (localInst != null && remoteInst != null && remoteInst.isAfter(localInst.plusSeconds(300))) {
            return AppUpdateCheckResult(true, isSkipped, remote, "Update available: ${remote.releaseName}.")
        }
        return AppUpdateCheckResult(false, false, remote, "Up to date (v$currentVersion).")
    }

    const val DEFAULT_RELEASES_API_URL = "https://api.github.com/repos/Kabifff/Sparklet/releases/latest"
    const val DEFAULT_RELEASES_PAGE_URL = "https://github.com/Kabifff/Sparklet/releases/latest"
}

class AppUpdateManager(private val context: Context) {
    suspend fun checkForUpdates(
        isFullEdition: Boolean,
        currentVersion: String,
        currentCommit: String,
        builtAtUtc: String,
        skippedId: String,
        lastInstalledSha: String,
        apiUrl: String = AppUpdateEvaluator.DEFAULT_RELEASES_API_URL,
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "Sparklet-Android/$currentVersion")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("GitHub release check failed (HTTP $code)")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val release = AppUpdateEvaluator.parseReleaseDocument(body, isFullEdition = isFullEdition)
            AppUpdateEvaluator.evaluateUpdate(
                remote = release,
                currentVersion = currentVersion,
                currentCommit = currentCommit,
                builtAtUtc = builtAtUtc,
                skippedId = skippedId,
                lastInstalledSha = lastInstalledSha,
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val partFile = File(updatesDir, "${release.assetName}.part")
        val finalFile = File(updatesDir, release.assetName)

        var currentUrl = release.downloadUrl
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Sparklet-Android-Updater")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308) && redirects < 6) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("Redirect without Location header.")
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("APK download failed (HTTP $code)")
            }
            break
        }

        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.sizeBytes
            var readTotal = 0L
            val buf = ByteArray(16_384)
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        readTotal += n
                        if (total > 0L) {
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            partFile.delete()
            throw e
        } finally {
            conn.disconnect()
        }

        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256.isNotBlank() && !actualSha.equals(release.sha256, ignoreCase = true)) {
            partFile.delete()
            throw IOException("APK SHA-256 mismatch! Expected ${release.sha256.take(12)}…, got ${actualSha.take(12)}…")
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        onProgress(1f)
        finalFile
    }

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updateprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
