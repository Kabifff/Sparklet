// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sparklet.app.flasher.BatchFlashState
import com.sparklet.app.flasher.BoardFlashSettings
import com.sparklet.app.flasher.FilesystemInspectionReport
import com.sparklet.app.flasher.FlashFreqOverride
import com.sparklet.app.flasher.FlashModeOverride
import com.sparklet.app.flasher.FlashSizeOverride
import com.sparklet.app.ui.theme.SparkletTheme
import com.sparklet.app.usb.UsbDiagnosticDevice
import com.sparklet.app.util.SupportBundleBuilder
import com.sparklet.app.util.TelemetryLogSummary
import com.sparklet.app.util.WebhookNotifier

@Composable
fun BoardFlashSettingsDialog(
    current: BoardFlashSettings,
    onDismiss: () -> Unit,
    onApply: (BoardFlashSettings) -> Unit,
) {
    val colors = SparkletTheme.colors
    var flashMode by remember { mutableStateOf(current.flashMode) }
    var flashFreq by remember { mutableStateOf(current.flashFreq) }
    var flashSize by remember { mutableStateOf(current.flashSize) }
    var baudRate by remember { mutableStateOf(current.baudRate) }
    var fullErase by remember { mutableStateOf(current.requestFullErase) }
    var autoReset by remember { mutableStateOf(current.autoResetAfterFlash) }
    var resetDelayText by remember { mutableStateOf(current.autoResetDelayMs.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Board Flash Settings", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Override ESP32 0xE9 SPI header parameters (useful for CYD, C3 SuperMini, and DIO/DOUT boards).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text("Flash Mode", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlashModeOverride.entries.forEach { mode ->
                        FilterChip(
                            selected = flashMode == mode,
                            onClick = { flashMode = mode },
                            label = { Text(mode.label) },
                        )
                    }
                }

                Text("Flash Frequency", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlashFreqOverride.entries.forEach { freq ->
                        FilterChip(
                            selected = flashFreq == freq,
                            onClick = { flashFreq = freq },
                            label = { Text(freq.label) },
                        )
                    }
                }

                Text("Flash Size", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlashSizeOverride.entries.forEach { sz ->
                        FilterChip(
                            selected = flashSize == sz,
                            onClick = { flashSize = sz },
                            label = { Text(sz.label) },
                        )
                    }
                }

                Text("Flash Baud Rate", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BoardFlashSettings.SUPPORTED_BAUD_RATES.forEach { baud ->
                        FilterChip(
                            selected = baudRate == baud,
                            onClick = { baudRate = baud },
                            label = { Text("$baud") },
                        )
                    }
                }

                HorizontalDivider(color = colors.panelBorder.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Request Full Flash Erase", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Erases entire SPI flash before writing segments",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = fullErase, onCheckedChange = { fullErase = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Reset After Flash", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Pulse RTS to boot freshly flashed firmware",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = autoReset, onCheckedChange = { autoReset = it })
                }

                if (autoReset) {
                    OutlinedTextField(
                        value = resetDelayText,
                        onValueChange = { resetDelayText = it.filter { c -> c.isDigit() } },
                        label = { Text("Auto-Reset Delay (ms)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val delayMs = (resetDelayText.toIntOrNull() ?: 250).coerceIn(0, 5000)
                    onApply(
                        BoardFlashSettings(
                            flashMode = flashMode,
                            flashFreq = flashFreq,
                            flashSize = flashSize,
                            baudRate = baudRate,
                            requestFullErase = fullErase,
                            autoResetAfterFlash = autoReset,
                            autoResetDelayMs = delayMs,
                        ),
                    )
                    onDismiss()
                },
            ) {
                Text("Save Settings", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        onApply(BoardFlashSettings())
                        onDismiss()
                    },
                ) { Text("Defaults") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
    )
}

@Composable
fun BatchFlashDialog(
    batchState: BatchFlashState,
    onDismiss: () -> Unit,
    onSaveConfig: (enabled: Boolean, targetQuantity: Int, autoFlashOnAttach: Boolean) -> Unit,
    onResetCounter: () -> Unit,
    onExportCsv: () -> Unit,
) {
    val colors = SparkletTheme.colors
    var enabled by remember { mutableStateOf(batchState.enabled) }
    var qtyText by remember { mutableStateOf(batchState.targetQuantity.toString()) }
    var autoAttach by remember { mutableStateOf(batchState.autoFlashOnAttach) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batch Flashing Mode", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DustyTagPill(
                    text = batchState.statusSummary(),
                    accentColor = if (batchState.isComplete) colors.seafoam else colors.marigold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Enable Assembly-Line Counter", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                    label = { Text("Target Board Quantity (1–500)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Flash on USB Attach", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Starts flashing automatically when the next permitted board plugs in",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = autoAttach, onCheckedChange = { autoAttach = it })
                }

                if (batchState.records.isNotEmpty()) {
                    HorizontalDivider(color = colors.panelBorder.copy(alpha = 0.25f))
                    Text("Flashed Units & MAC Manifest", style = MaterialTheme.typography.labelLarge)
                    batchState.records.takeLast(8).forEach { rec ->
                        Text(
                            text = "#${rec.unitIndex} [${if (rec.success) "OK" else "ERR"}] ${rec.chipLabel} • ${rec.macAddress} (${rec.timestampLabel})",
                            style = SparkletTheme.telemetry.hexCaption,
                            color = if (rec.success) colors.seafoam else colors.coral,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onExportCsv) { Text("Export CSV") }
                        OutlinedButton(onClick = onResetCounter) { Text("Reset Counter") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val qty = (qtyText.toIntOrNull() ?: 5).coerceIn(1, 500)
                    onSaveConfig(enabled, qty, autoAttach)
                    onDismiss()
                },
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun UsbSupportDiagnosticsDialog(
    devices: List<UsbDiagnosticDevice>,
    onRefresh: () -> Unit,
    onBuildBundle: (redactSensitiveIds: Boolean, includeFullLogs: Boolean) -> String,
    onShareBundle: (String) -> Unit,
    onSaveBundleFile: (redactSensitiveIds: Boolean, includeFullLogs: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val clipboard = LocalClipboardManager.current
    var redactIds by remember { mutableStateOf(true) }
    var includeLogs by remember { mutableStateOf(true) }
    var copiedBanner by remember { mutableStateOf(false) }

    val summaryText = remember(devices) { SupportBundleBuilder.buildUsbDiagnosticsSummary(devices) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("USB Diagnostics & Support Bundle", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.2.dp, colors.panelBorder.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    Text(
                        text = summaryText,
                        style = SparkletTheme.telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh) { Text("Rescan USB Bus") }
                }

                HorizontalDivider(color = colors.panelBorder.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Redact Sensitive IDs", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Masks MAC addresses, LAN IPs, Wi-Fi secrets & webhook tokens",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = redactIds, onCheckedChange = { redactIds = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Include Full Serial Logs", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = includeLogs, onCheckedChange = { includeLogs = it })
                }

                if (copiedBanner) {
                    Text(
                        text = "Support summary copied to clipboard ★",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.seafoam,
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(onBuildBundle(redactIds, includeLogs)))
                            copiedBanner = true
                        },
                    ) { Text("Copy Summary") }
                    OutlinedButton(
                        onClick = { onShareBundle(onBuildBundle(redactIds, includeLogs)) },
                    ) { Text("Share") }
                    OutlinedButton(
                        onClick = { onSaveBundleFile(redactIds, includeLogs) },
                    ) { Text("Save .txt") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) }
        },
    )
}

@Composable
fun TelemetryMapDialog(
    summary: TelemetryLogSummary?,
    onAnalyzeUartBuffer: () -> Unit,
    onPickCsvFile: () -> Unit,
    onExportKml: () -> Unit,
    onExportGeoJson: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Telemetry & Wardrive Map Exporter", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Parse WiGLE CSV logs, generic GPS CSVs, or NMEA \$GPGGA/\$GNGGA sentences into KML 2.2 or GeoJSON maps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickCsvFile) { Text("Open CSV / Log") }
                    OutlinedButton(onClick = onAnalyzeUartBuffer) { Text("Scan UART Log") }
                }

                if (summary != null) {
                    DustyTagPill(
                        text = summary.summaryLine(),
                        accentColor = if (summary.points.isNotEmpty()) colors.seafoam else colors.coral,
                    )
                    if (summary.securityBreakdown.isNotEmpty()) {
                        Text(
                            text = "Breakdown: " + summary.securityBreakdown.entries.joinToString(" • ") { "${it.key}: ${it.value}" },
                            style = SparkletTheme.telemetry.hexCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (summary.channelHistogram.isNotEmpty()) {
                        Text(
                            text = "Channels: " + summary.channelHistogram.entries.take(10).joinToString(", ") { "Ch${it.key}(${it.value})" },
                            style = SparkletTheme.telemetry.hexCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (summary.points.isNotEmpty()) {
                        HorizontalDivider(color = colors.panelBorder.copy(alpha = 0.25f))
                        summary.points.take(6).forEach { pt ->
                            Text(
                                text = "• ${pt.label} (${"%.5f".format(pt.latitude)}, ${"%.5f".format(pt.longitude)})",
                                style = SparkletTheme.telemetry.hexCaption,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onExportKml) { Text("Export .KML") }
                            OutlinedButton(onClick = onExportGeoJson) { Text("Export GeoJSON") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) }
        },
    )
}

@Composable
fun FilesystemExtractorDialog(
    report: FilesystemInspectionReport?,
    isBusy: Boolean,
    onPickPartitionDump: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SPIFFS / LittleFS / NVS Inspector", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Inspect any dumped ESP32 partition `.bin` (or tap FS on a live partition in the Partition Map) to browse NVS keys, SPIFFS files, or LittleFS references.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedButton(
                    onClick = onPickPartitionDump,
                    enabled = !isBusy,
                ) {
                    Text(if (isBusy) "Scanning..." else "Open Partition .bin Dump")
                }

                if (report != null) {
                    DustyTagPill(text = "${report.fsType.label} • ${report.entries.size} entries", accentColor = colors.periwinkle)
                    Text(report.summary, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = colors.panelBorder.copy(alpha = 0.25f))
                    report.entries.take(40).forEach { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(8.dp),
                        ) {
                            Text(
                                text = "${entry.name}  [${entry.offsetHex}${if (entry.sizeBytes > 0) " • ${entry.sizeBytes} B" else ""}]",
                                style = SparkletTheme.telemetry.hexCaption,
                                fontWeight = FontWeight.Bold,
                            )
                            if (entry.preview.isNotBlank()) {
                                Text(
                                    text = entry.preview,
                                    style = SparkletTheme.telemetry.hexCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", fontWeight = FontWeight.Bold) }
        },
    )
}

@Composable
fun WebhookSettingsDialog(
    currentUrl: String,
    currentEnabled: Boolean,
    onSave: (url: String, enabled: Boolean) -> Unit,
    onSendTest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    var url by remember { mutableStateOf(currentUrl) }
    var enabled by remember { mutableStateOf(currentEnabled) }
    val detectedFormat = remember(url) {
        if (url.isBlank()) null else WebhookNotifier.detectFormat(url)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Webhook Alerts (Full Edition)", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Automatically notify Discord, Slack, ntfy.sh, or Home Assistant when a flash, Wi-Fi OTA, or Batch Flashing run finishes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Enable Flash Webhooks", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Webhook URL (https://...)") },
                    placeholder = { Text("https://ntfy.sh/my-sparklet-bench") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (detectedFormat != null) {
                    DustyTagPill(text = "Detected: ${detectedFormat.label}", accentColor = colors.seafoam)
                }

                OutlinedButton(
                    onClick = {
                        onSave(url, enabled)
                        onSendTest()
                    },
                    enabled = url.isNotBlank(),
                ) {
                    Text("Save & Send Test Ping")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(url, enabled)
                    onDismiss()
                },
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
