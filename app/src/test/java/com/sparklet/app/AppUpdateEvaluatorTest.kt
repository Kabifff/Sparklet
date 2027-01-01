// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.data.AppReleaseInfo
import com.sparklet.app.data.AppUpdateEvaluator
import com.sparklet.app.data.AppUpdateInterval
import com.sparklet.app.data.AppUpdateMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateEvaluatorTest {
    @Test
    fun updateModeRoundTripsFromPrefsWithOptInManualDefault() {
        assertEquals(AppUpdateMode.MANUAL, AppUpdateMode.fromPref("manual"))
        assertEquals(AppUpdateMode.AUTO_CHECK, AppUpdateMode.fromPref("auto_check"))
        assertEquals(AppUpdateMode.AUTO_DOWNLOAD_INSTALL, AppUpdateMode.fromPref("auto_install"))
        assertEquals(AppUpdateMode.MANUAL, AppUpdateMode.fromPref("invalid"))
        assertEquals(AppUpdateMode.MANUAL, AppUpdateMode.fromPref(null))
    }

    @Test
    fun scheduleEvaluationCoversStartupAndSixTwelveTwentyFourHourAndWeeklyIntervals() {
        assertEquals(AppUpdateInterval.STARTUP_ONLY, AppUpdateInterval.fromPref("startup_only"))
        assertEquals(AppUpdateInterval.EVERY_6_HOURS, AppUpdateInterval.fromPref("6h"))
        assertEquals(AppUpdateInterval.EVERY_12_HOURS, AppUpdateInterval.fromPref("12h"))
        assertEquals(AppUpdateInterval.EVERY_24_HOURS, AppUpdateInterval.fromPref("24h"))
        assertEquals(AppUpdateInterval.WEEKLY, AppUpdateInterval.fromPref("weekly"))
        assertEquals(AppUpdateInterval.EVERY_24_HOURS, AppUpdateInterval.fromPref(null))

        val now = 1_800_000_000_000L
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.MANUAL, true, AppUpdateInterval.EVERY_6_HOURS, 0L, now, true))
        assertTrue(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, true, AppUpdateInterval.STARTUP_ONLY, now - 1_000L, now, true))
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, true, AppUpdateInterval.STARTUP_ONLY, 0L, now, false))
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_DOWNLOAD_INSTALL, false, AppUpdateInterval.EVERY_6_HOURS, now - 3_600_000L, now, false))
        assertTrue(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_DOWNLOAD_INSTALL, false, AppUpdateInterval.EVERY_6_HOURS, now - 6L * 3_600_000L, now, false))
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.EVERY_12_HOURS, now - 11L * 3_600_000L, now, false))
        assertTrue(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.EVERY_12_HOURS, now - 12L * 3_600_000L, now, false))
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.EVERY_24_HOURS, now - 23L * 3_600_000L, now, false))
        assertTrue(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.EVERY_24_HOURS, now - 24L * 3_600_000L, now, false))
        assertFalse(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.WEEKLY, now - 6L * 86_400_000L, now, false))
        assertTrue(AppUpdateEvaluator.shouldRunScheduledCheck(AppUpdateMode.AUTO_CHECK, false, AppUpdateInterval.WEEKLY, now - 7L * 86_400_000L, now, false))
    }

    @Test
    fun parseReleaseDocumentSelectsFullOrFdroidApkAndExtractsMetadata() {
        val fullSha = "a".repeat(64)
        val fdroidSha = "b".repeat(64)
        val json = """
            {
              "tag_name": "latest",
              "name": "Sparklet Latest Release (9f8e7d6)",
              "html_url": "https://github.com/Kabifff/Sparklet/releases/tag/latest",
              "body": "In-app update engine.",
              "published_at": "2027-01-01T12:00:00Z",
              "assets": [
                {
                  "name": "Sparklet-Full-Android.apk",
                  "browser_download_url": "https://example.com/Sparklet-Full-Android.apk",
                  "size": 12345678,
                  "digest": "sha256:$fullSha",
                  "updated_at": "2027-01-01T12:00:00Z"
                },
                {
                  "name": "Sparklet-FDroid-Android.apk",
                  "browser_download_url": "https://example.com/Sparklet-FDroid-Android.apk",
                  "size": 11223344,
                  "digest": "sha256:$fdroidSha",
                  "updated_at": "2027-01-01T12:00:00Z"
                }
              ]
            }
        """.trimIndent()

        val fullRel = AppUpdateEvaluator.parseReleaseDocument(json, isFullEdition = true)
        assertEquals("Sparklet-Full-Android.apk", fullRel.assetName)
        assertEquals(fullSha, fullRel.sha256)
        assertEquals("9f8e7d6", fullRel.commitSha)

        val fdroidRel = AppUpdateEvaluator.parseReleaseDocument(json, isFullEdition = false)
        assertEquals("Sparklet-FDroid-Android.apk", fdroidRel.assetName)
        assertEquals(fdroidSha, fdroidRel.sha256)
    }

    @Test
    fun evaluateUpdateHandlesCommitsSemverSkipAndInstalledSha() {
        val sha = "c".repeat(64)
        val remoteRolling = AppReleaseInfo(
            tagName = "latest",
            releaseName = "Sparklet Latest Release (9f8e7d6)",
            versionLabel = "latest (9f8e7d6)",
            commitSha = "9f8e7d6",
            htmlUrl = "https://github.com/Kabifff/Sparklet/releases/latest",
            notes = "",
            assetName = "Sparklet-Full-Android.apk",
            downloadUrl = "https://example.com/Sparklet-Full-Android.apk",
            sizeBytes = 10_000_000L,
            sha256 = sha,
            updatedAtUtc = "2027-01-01T12:00:00Z",
        )

        // Matching commit -> up to date
        val sameCommit = AppUpdateEvaluator.evaluateUpdate(
            remote = remoteRolling,
            currentVersion = "0.8.0",
            currentCommit = "9f8e7d6",
            builtAtUtc = "2026-12-31T00:00:00Z",
        )
        assertFalse(sameCommit.updateAvailable)

        // Newer commit + newer timestamp -> update available
        val newerBuild = AppUpdateEvaluator.evaluateUpdate(
            remote = remoteRolling,
            currentVersion = "0.8.0",
            currentCommit = "5c470fb",
            builtAtUtc = "2026-12-31T00:00:00Z",
        )
        assertTrue(newerBuild.updateAvailable)
        assertFalse(newerBuild.skipped)

        // Skipped build -> available but flagged skipped
        val skipped = AppUpdateEvaluator.evaluateUpdate(
            remote = remoteRolling,
            currentVersion = "0.8.0",
            currentCommit = "5c470fb",
            builtAtUtc = "2026-12-31T00:00:00Z",
            skippedId = sha,
        )
        assertTrue(skipped.updateAvailable)
        assertTrue(skipped.skipped)

        // Already installed exact SHA -> up to date
        val alreadyInstalled = AppUpdateEvaluator.evaluateUpdate(
            remote = remoteRolling,
            currentVersion = "0.8.0",
            currentCommit = "5c470fb",
            builtAtUtc = "2026-12-31T00:00:00Z",
            lastInstalledSha = sha,
        )
        assertFalse(alreadyInstalled.updateAvailable)

        // Semver tag bump -> update available
        val semverRemote = remoteRolling.copy(tagName = "v0.9.0", versionLabel = "v0.9.0", commitSha = "")
        val semverCheck = AppUpdateEvaluator.evaluateUpdate(
            remote = semverRemote,
            currentVersion = "0.8.0",
            currentCommit = "5c470fb",
            builtAtUtc = "2027-01-01T12:00:00Z",
        )
        assertTrue(semverCheck.updateAvailable)
    }
}
