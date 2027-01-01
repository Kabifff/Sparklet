// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sparklet.app.BuildConfig
import com.sparklet.app.data.AppReleaseInfo
import com.sparklet.app.data.AppUpdateEvaluator
import com.sparklet.app.data.AppUpdateInterval
import com.sparklet.app.data.AppUpdateMode
import com.sparklet.app.ui.theme.SparkletTheme

@Composable
fun AppUpdateDialog(
    updateMode: AppUpdateMode,
    checkOnStartup: Boolean,
    updateInterval: AppUpdateInterval,
    selfUpdateInstallSupported: Boolean,
    isChecking: Boolean,
    isDownloading: Boolean,
    downloadFraction: Float,
    statusText: String,
    updateAvailable: Boolean,
    latestRelease: AppReleaseInfo?,
    onSelectMode: (AppUpdateMode) -> Unit,
    onSetCheckOnStartup: (Boolean) -> Unit,
    onSelectInterval: (AppUpdateInterval) -> Unit,
    onCheckNow: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onOpenReleaseUrl: (String) -> Unit,
    onSkipBuild: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val availableModes = if (selfUpdateInstallSupported) {
        AppUpdateMode.entries
    } else {
        listOf(AppUpdateMode.MANUAL, AppUpdateMode.AUTO_CHECK)
    }
    val autoEnabled = updateMode != AppUpdateMode.MANUAL

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SPARKLET APP UPDATES",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val commitSuffix = if (BuildConfig.BUILD_COMMIT.isNotBlank()) " (${BuildConfig.BUILD_COMMIT})" else ""
                Text(
                    text = "Installed: v${BuildConfig.VERSION_NAME}$commitSuffix • ${BuildConfig.EDITION_BADGE}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, colors.panelBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "UPDATE PREFERENCE (AUTO IS OPT-IN)",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.seafoam,
                        )
                        availableModes.forEach { mode ->
                            val selected = mode == updateMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onSelectMode(mode) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectMode(mode) },
                                )
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        if (autoEnabled) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "AUTOMATIC CHECK SCHEDULE",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.periwinkle,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onSetCheckOnStartup(!checkOnStartup) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checkOnStartup,
                                    onCheckedChange = onSetCheckOnStartup,
                                )
                                Text(
                                    text = "Check on startup",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                AppUpdateInterval.entries.forEach { interval ->
                                    val sel = interval == updateInterval
                                    val chipShape = RoundedCornerShape(7.dp)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(chipShape)
                                            .background(
                                                if (sel) colors.periwinkle.copy(alpha = 0.24f)
                                                else MaterialTheme.colorScheme.surfaceContainer,
                                            )
                                            .border(
                                                width = if (sel) 1.5.dp else 1.dp,
                                                color = if (sel) colors.periwinkle else colors.panelBorder,
                                                shape = chipShape,
                                            )
                                            .clickable { onSelectInterval(interval) }
                                            .padding(horizontal = 3.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = interval.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        if (!selfUpdateInstallSupported) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "F-Droid FOSS edition checks for updates and opens GitHub Releases / Obtainium without requesting APK self-install permissions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (statusText.isNotBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (updateAvailable) colors.coral else MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (isChecking) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { downloadFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (latestRelease != null) {
                    val mb = if (latestRelease.sizeBytes > 0L) {
                        "${"%.2f".format(latestRelease.sizeBytes / (1024f * 1024f))} MB"
                    } else {
                        "Unknown size"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.dp, colors.panelBorder, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = latestRelease.releaseName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${latestRelease.assetName} ($mb)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (latestRelease.sha256.isNotBlank()) {
                            Text(
                                text = "SHA-256: ${latestRelease.sha256.take(24)}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.seafoam,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RetroPushButton(
                        label = if (isChecking) "Checking…" else "Check Now",
                        onClick = onCheckNow,
                        enabled = !isChecking && !isDownloading,
                        containerColor = colors.seafoam,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (updateAvailable && latestRelease != null) {
                        if (selfUpdateInstallSupported) {
                            RetroPushButton(
                                label = if (isDownloading) "Downloading…" else "Download & Install",
                                onClick = onDownloadAndInstall,
                                enabled = !isChecking && !isDownloading,
                                containerColor = colors.coral,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            RetroPushButton(
                                label = "Open Release ↗",
                                onClick = { onOpenReleaseUrl(latestRelease.htmlUrl) },
                                containerColor = colors.coral,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        onClick = {
                            onOpenReleaseUrl(latestRelease?.htmlUrl ?: AppUpdateEvaluator.DEFAULT_RELEASES_PAGE_URL)
                        },
                    ) {
                        Text("GitHub Releases ↗")
                    }
                    if (updateAvailable && latestRelease != null) {
                        TextButton(onClick = onSkipBuild) {
                            Text("Skip Build")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CLOSE")
            }
        },
    )
}
