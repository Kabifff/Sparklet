// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.Esp32ResourceValidator
import com.sparklet.app.data.ProfileShareCodec
import com.sparklet.app.flasher.EspBinaryInfo
import com.sparklet.app.flasher.EspPartitionEntry
import com.sparklet.app.flasher.EspPartitionTable
import com.sparklet.app.ota.DiscoveredOtaDevice
import com.sparklet.app.ota.OtaProtocolType
import com.sparklet.app.ui.theme.SparkletTheme

/**
 * Dialog allowing custom hex start offset & size (or quick presets) when backing up ESP32 flash.
 */
@Composable
fun FlashBackupDialog(
    onDismiss: () -> Unit,
    onConfirmBackup: (startOffset: Int, sizeBytes: Int, suggestedFileName: String) -> Unit,
) {
    val colors = SparkletTheme.colors
    var offsetText by remember { mutableStateOf("0x0") }
    var sizeKbText by remember { mutableStateOf("256") }
    var error by remember { mutableStateOf<String?>(null) }

    val presets = listOf(
        Triple("Partitions (4 KB)", "0x8000", "4"),
        Triple("NVS (20 KB)", "0x9000", "20"),
        Triple("Boot+256 KB", "0x0", "256"),
        Triple("App0 (1 MB)", "0x10000", "1024"),
        Triple("Full 4 MB", "0x0", "4096"),
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(8.dp).background(colors.plum))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(colors.panelBorder))
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Backup SPI Flash (.bin)",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "CHOOSE A PRESET OR ENTER ANY HEX OFFSET & SIZE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEach { (label, off, kb) ->
                            val shape = RoundedCornerShape(50)
                            Box(
                                modifier = Modifier
                                    .clip(shape)
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .border(1.3.dp, colors.plum, shape)
                                    .clickable {
                                        offsetText = off
                                        sizeKbText = kb
                                        error = null
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.seafoam,
                        unfocusedBorderColor = colors.panelBorder.copy(alpha = 0.6f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = offsetText,
                            onValueChange = { offsetText = it; error = null },
                            label = { Text("Start Offset") },
                            singleLine = true,
                            textStyle = SparkletTheme.telemetry.readoutMedium,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = sizeKbText,
                            onValueChange = { sizeKbText = it; error = null },
                            label = { Text("Size (KB)") },
                            singleLine = true,
                            textStyle = SparkletTheme.telemetry.readoutMedium,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodyMedium, color = colors.terracotta)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RetroPushButton(
                            label = "Cancel",
                            onClick = onDismiss,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Choose Save File",
                            onClick = {
                                if (!Esp32ResourceValidator.isValidFlashOffset(offsetText)) {
                                    error = "Enter a valid hex address such as 0x0 or 0x8000."
                                    return@RetroPushButton
                                }
                                val kb = sizeKbText.trim().toIntOrNull()
                                if (kb == null || kb < 4 || kb > 16384) {
                                    error = "Size must be between 4 KB and 16384 KB."
                                    return@RetroPushButton
                                }
                                val norm = Esp32ResourceValidator.normalizeFlashOffset(offsetText)
                                val offsetInt = norm.removePrefix("0x").toLong(16).toInt()
                                onConfirmBackup(offsetInt, kb * 1024, "sparklet-dump-${norm.lowercase()}-${kb}kb.bin")
                            },
                            containerColor = colors.plum,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1.3f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Wireless Wi-Fi OTA Dialog with mDNS device discovery (`_arduino`, `_wled`, `_esphomelib`),
 * protocol switcher (`ArduinoOTA`, `WLED HTTP /update`, `Tasmota HTTP /u2`), and IP entry.
 */
@Composable
fun WifiOtaDialog(
    selectedFirmwareName: String,
    discoveredDevices: List<DiscoveredOtaDevice>,
    isScanningMdns: Boolean,
    onStartMdnsScan: () -> Unit,
    onDismiss: () -> Unit,
    onStartOta: (hostIp: String, port: Int, protocol: OtaProtocolType, password: String) -> Unit,
) {
    val colors = SparkletTheme.colors
    var hostIp by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("3232") }
    var protocol by remember { mutableStateOf(OtaProtocolType.ARDUINO_OTA) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(8.dp).background(colors.seafoam))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(colors.panelBorder))
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Wireless Wi-Fi OTA",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "TARGET: $selectedFirmwareName",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.seafoam,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        AtomicStarburst(color = colors.seafoam, size = 20.dp)
                    }

                    // mDNS discovered LAN devices
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isScanningMdns) "SCANNING WI-FI LAN (mDNS)..." else "DISCOVERED DEVICES (${discoveredDevices.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "RESCAN",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.seafoam,
                            modifier = Modifier.clickable(onClick = onStartMdnsScan),
                        )
                    }

                    if (discoveredDevices.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            discoveredDevices.forEach { dev ->
                                val shape = RoundedCornerShape(12.dp)
                                Column(
                                    modifier = Modifier
                                        .clip(shape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .border(1.3.dp, colors.seafoam, shape)
                                        .clickable {
                                            hostIp = dev.hostIp
                                            portText = dev.port.toString()
                                            protocol = dev.suggestedProtocol
                                            error = null
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(dev.serviceName, style = MaterialTheme.typography.labelMedium)
                                    Text("${dev.hostIp}:${dev.port}", style = SparkletTheme.telemetry.hexCaption, color = colors.seafoam)
                                }
                            }
                        }
                    }

                    // Protocol selector
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OtaProtocolType.entries.forEach { opt ->
                            val active = opt == protocol
                            val shape = RoundedCornerShape(50)
                            Box(
                                modifier = Modifier
                                    .clip(shape)
                                    .background(if (active) colors.seafoam else MaterialTheme.colorScheme.surfaceContainer)
                                    .border(1.3.dp, colors.panelBorder, shape)
                                    .clickable {
                                        protocol = opt
                                        portText = opt.defaultPort.toString()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.seafoam,
                        unfocusedBorderColor = colors.panelBorder.copy(alpha = 0.6f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = hostIp,
                            onValueChange = { hostIp = it; error = null },
                            label = { Text("ESP32 IP / Host") },
                            placeholder = { Text("192.168.1.42") },
                            singleLine = true,
                            textStyle = SparkletTheme.telemetry.readoutMedium,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.5f),
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { portText = it; error = null },
                            label = { Text("Port") },
                            singleLine = true,
                            textStyle = SparkletTheme.telemetry.readoutMedium,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(0.75f),
                        )
                    }

                    if (protocol == OtaProtocolType.ARDUINO_OTA) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("ArduinoOTA Password (optional)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodyMedium, color = colors.terracotta)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RetroPushButton(
                            label = "Cancel",
                            onClick = onDismiss,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Send Wi-Fi OTA",
                            onClick = {
                                if (hostIp.trim().isEmpty()) {
                                    error = "Select a discovered device or enter its IP address."
                                    return@RetroPushButton
                                }
                                val p = portText.trim().toIntOrNull() ?: protocol.defaultPort
                                onStartOta(hostIp.trim(), p, protocol, password)
                            },
                            containerColor = colors.coral,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.weight(1.3f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Displays a scannable pure-Kotlin QR code + copyable `sparklet://profile?...` link
 * and JSON export button for workshop/makerspace profile sharing.
 */
@Composable
fun ProfileShareDialog(
    resource: Esp32Resource,
    onExportJson: () -> Unit,
    onSystemShare: (shareText: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val clipboard = LocalClipboardManager.current
    val deepLink = remember(resource) { ProfileShareCodec.toDeepLinkUri(resource) }
    var copiedNote by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(8.dp).background(colors.marigold))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(colors.panelBorder))
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Share ESP32 Profile",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${resource.name} (${resource.chip.label} • ${resource.offsetSummary()})",
                        style = SparkletTheme.telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (deepLink.length <= 360) {
                        SparkletQrCodeCanvas(content = deepLink, size = 196.dp)
                    } else {
                        Text(
                            text = "Profile link is larger than QR Version 12 — use Copy Link or Export .json below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (copiedNote) {
                        Text(
                            text = "Copied sparklet:// link to clipboard ★",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.sage,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RetroPushButton(
                            label = "Copy Link",
                            onClick = {
                                clipboard.setText(AnnotatedString(deepLink))
                                copiedNote = true
                            },
                            containerColor = colors.seafoam,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Export .json",
                            onClick = onExportJson,
                            containerColor = colors.plum,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RetroPushButton(
                            label = "Share Sheet",
                            onClick = { onSystemShare(deepLink) },
                            containerColor = colors.marigold,
                            contentColor = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Close",
                            onClick = onDismiss,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Displays inspected Espressif `.bin` header and `esp_app_desc_t` build metadata.
 */
@Composable
fun BinaryInfoDialog(
    title: String,
    info: EspBinaryInfo,
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().height(8.dp).background(colors.periwinkle))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(colors.panelBorder))
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = ".bin Firmware Inspector",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.seafoam,
                    )

                    val rows = listOf(
                        "Valid 0xE9 Image" to if (info.isValidEspImage) "Yes ★" else "Raw / Unframed",
                        "Binary Size" to "${info.sizeBytes / 1024} KB (${info.sizeBytes} B)",
                        "Merged Factory" to if (info.isMergedFactoryImage) "Yes (includes 0x8000 table)" else "Single image",
                        "Header Chip ID" to (info.chipFromHeader?.label ?: "Not specified"),
                        "SPI Flash Header" to "${info.spiMode} • ${info.flashSizeLabel} • ${info.spiFreqMhz}",
                        "Entry Address" to info.entryPointHex,
                        "App Project" to (info.projectName ?: "—"),
                        "App Version" to (info.appVersion ?: "—"),
                        "ESP-IDF Version" to (info.idfVersion ?: "—"),
                        "Compiled" to listOfNotNull(info.compileDate, info.compileTime).joinToString(" ").ifEmpty { "—" },
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.2.dp, colors.panelBorder, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        rows.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(k, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(v, style = telemetry.hexCaption, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }

                    RetroPushButton(
                        label = "Close Inspector",
                        onClick = onDismiss,
                        containerColor = colors.periwinkle,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * 1950s dusty-colored visual Flash Memory Map showing the live 0x8000 partition table
 * with one-tap per-partition Dump (.bin) and Erase actions.
 */
@Composable
fun PartitionMapPanel(
    partitionTable: EspPartitionTable?,
    canInteract: Boolean,
    onReadPartitions: () -> Unit,
    onDumpPartition: (EspPartitionEntry) -> Unit,
    onErasePartition: (EspPartitionEntry) -> Unit,
    onInspectPartitionFs: ((EspPartitionEntry) -> Unit)? = null,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val barPalette = listOf(
        colors.seafoam,
        colors.coral,
        colors.marigold,
        colors.periwinkle,
        colors.rose,
        colors.plum,
        colors.sage,
    )

    RetroPanelCard(accentColor = colors.plum) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Visual Flash Partition Map (0x8000)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (partitionTable == null) {
                        "Read live partitions from your plugged-in ESP32."
                    } else {
                        "${partitionTable.entries.size} partitions • Free/unallocated: ${partitionTable.unallocatedBytes / 1024} KB"
                    },
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (partitionTable != null && partitionTable.entries.isNotEmpty()) {
            // Proportional 1950s dusty-color memory bar
            val totalSize = (partitionTable.entries.sumOf { it.size.toLong() } + partitionTable.unallocatedBytes.toLong())
                .coerceAtLeast(1L)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.4.dp, colors.panelBorder, RoundedCornerShape(8.dp)),
            ) {
                partitionTable.entries.forEachIndexed { idx, part ->
                    val weight = (part.size.toFloat() / totalSize.toFloat()).coerceAtLeast(0.03f)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .height(22.dp)
                            .background(barPalette[idx % barPalette.size]),
                    )
                }
                if (partitionTable.unallocatedBytes > 0) {
                    val freeWeight = (partitionTable.unallocatedBytes.toFloat() / totalSize.toFloat()).coerceAtLeast(0.04f)
                    Box(
                        modifier = Modifier
                            .weight(freeWeight)
                            .height(22.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                partitionTable.entries.forEachIndexed { idx, part ->
                    val accent = barPalette[idx % barPalette.size]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.2.dp, colors.panelBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                DustyTagPill(text = part.label, accentColor = accent)
                                Text(
                                    text = "${part.typeName}/${part.subtypeName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "${part.offsetHex} • ${part.sizeLabel}" + if (part.encrypted) " • ENC" else "",
                                style = telemetry.hexCaption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (onInspectPartitionFs != null && part.typeName == "data") {
                                Text(
                                    text = "FS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.periwinkle,
                                    modifier = Modifier
                                        .clickable(enabled = canInteract) { onInspectPartitionFs(part) }
                                        .padding(4.dp),
                                )
                            }
                            Text(
                                text = "DUMP",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.seafoam,
                                modifier = Modifier
                                    .clickable(enabled = canInteract) { onDumpPartition(part) }
                                    .padding(4.dp),
                            )
                            Text(
                                text = "WIPE",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.terracotta,
                                modifier = Modifier
                                    .clickable(enabled = canInteract) { onErasePartition(part) }
                                    .padding(4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        RetroPushButton(
            label = if (partitionTable == null) "Read Partition Table (0x8000)" else "Refresh Partition Table",
            onClick = onReadPartitions,
            enabled = canInteract,
            containerColor = colors.plum,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
