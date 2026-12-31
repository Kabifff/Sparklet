// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.main

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sparklet.app.SparkletUiState
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.ResourceOrigin
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.flasher.FlashStage
import com.sparklet.app.ui.components.AddEsp32ResourceDialog
import com.sparklet.app.ui.components.AtomicSectionHeader
import com.sparklet.app.ui.components.AtomicStarburst
import com.sparklet.app.ui.components.DustyTagPill
import com.sparklet.app.ui.components.OscilloscopeFlashMeter
import com.sparklet.app.ui.components.RetroPanelCard
import com.sparklet.app.ui.components.RetroPushButton
import com.sparklet.app.ui.components.SparkletRocketEmblem
import com.sparklet.app.ui.components.StatusJewelLamp
import com.sparklet.app.ui.theme.SparkletFontPreset
import com.sparklet.app.ui.theme.SparkletTheme
import com.sparklet.app.usb.ConnectedUsbBoard

private enum class SparkletTab(val label: String) {
    DECK("Flash Deck"),
    CATALOG("Catalog"),
    CONSOLE("Serial & Theme"),
}

private val SupportedBaudRates = listOf(115200, 460800, 921600)

@Composable
fun SparkletMainScreen(
    state: SparkletUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSelectFontPreset: (SparkletFontPreset) -> Unit,
    onScanUsb: () -> Unit,
    onSelectBoard: (Int) -> Unit,
    onRequestUsbPermission: (ConnectedUsbBoard) -> Unit,
    onSelectBaudRate: (Int) -> Unit,
    onProbeBoard: () -> Unit,
    onFlashSelected: () -> Unit,
    onCancelFlash: () -> Unit,
    onSyncCatalog: () -> Unit,
    onSelectResource: (String) -> Unit,
    onAddManualResource: (Esp32Resource) -> Unit,
    onDeleteManualResource: (String) -> Unit,
    onToggleSerialMonitor: () -> Unit,
    onResetBoard: () -> Unit,
    onClearSerialLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(SparkletTab.DECK) }
    var showAddDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("ALL") }

    val colors = SparkletTheme.colors

    if (showAddDialog) {
        AddEsp32ResourceDialog(
            onDismiss = { showAddDialog = false },
            onAddResource = { resource ->
                onAddManualResource(resource)
                showAddDialog = false
            },
        )
    }

    val filteredResources = remember(state.catalogResources, state.manualResources, searchQuery, activeFilter) {
        state.allResources.filter { res ->
            val matchesFilter = when (activeFilter) {
                "ALL" -> true
                "MANUAL" -> res.origin == ResourceOrigin.MANUAL
                else -> res.chip.label.equals(activeFilter, ignoreCase = true)
            }
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                res.name.contains(q, ignoreCase = true) ||
                res.summary.contains(q, ignoreCase = true) ||
                res.category.contains(q, ignoreCase = true) ||
                res.chip.label.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SparkletTopHeader(
                isDarkTheme = isDarkTheme,
                onToggleTheme = onToggleTheme,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                RetroTabStrip(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                )
            }

            when (selectedTab) {
                SparkletTab.DECK -> {
                    item {
                        AtomicSectionHeader(
                            title = "USB-C OTG Hardware Link",
                            starColor = colors.seafoam,
                        )
                    }
                    item {
                        UsbHardwarePanel(
                            boards = state.connectedBoards,
                            selectedBoard = state.selectedBoard,
                            detectedChip = state.detectedChip,
                            baudRate = state.targetBaudRate,
                            isFlashing = state.isFlashing,
                            onScanUsb = onScanUsb,
                            onSelectBoard = onSelectBoard,
                            onRequestPermission = onRequestUsbPermission,
                            onSelectBaudRate = onSelectBaudRate,
                            onProbeBoard = onProbeBoard,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Firmware Launch Deck",
                            starColor = colors.coral,
                        )
                    }
                    item {
                        FlashDeckPanel(
                            selectedBoard = state.selectedBoard,
                            selectedResource = state.selectedResource,
                            state = state,
                            onFlash = onFlashSelected,
                            onCancel = onCancelFlash,
                            onOpenCatalog = { selectedTab = SparkletTab.CATALOG },
                            onOpenAddManual = { showAddDialog = true },
                        )
                    }
                    if (state.serialLines.isNotEmpty()) {
                        item {
                            AtomicSectionHeader(
                                title = "Recent Telemetry",
                                starColor = colors.periwinkle,
                            )
                        }
                        item {
                            RecentTelemetryStrip(
                                lines = state.serialLines.takeLast(5),
                                onOpenConsole = { selectedTab = SparkletTab.CONSOLE },
                            )
                        }
                    }
                }

                SparkletTab.CATALOG -> {
                    item {
                        CatalogHeaderBar(
                            status = state.catalogStatus,
                            generatedAt = state.catalogGeneratedAt,
                            isSyncing = state.isSyncingCatalog,
                            onSync = onSyncCatalog,
                            onAddByHand = { showAddDialog = true },
                        )
                    }
                    item {
                        CatalogSearchAndFilters(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            activeFilter = activeFilter,
                            onFilterChange = { activeFilter = it },
                        )
                    }
                    if (filteredResources.isEmpty()) {
                        item {
                            RetroPanelCard(accentColor = colors.marigold) {
                                Text(
                                    text = "No matching ESP32 firmware found.",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Clear your filter or add a custom firmware URL / local .bin file by hand.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(filteredResources.size, key = { filteredResources[it].id }) { idx ->
                            val resource = filteredResources[idx]
                            val accent = when {
                                resource.origin == ResourceOrigin.MANUAL -> colors.coral
                                idx % 3 == 0 -> colors.seafoam
                                idx % 3 == 1 -> colors.marigold
                                else -> colors.periwinkle
                            }
                            FirmwareCatalogCard(
                                resource = resource,
                                accentColor = accent,
                                selected = resource.id == state.selectedResource?.id,
                                onClick = {
                                    onSelectResource(resource.id)
                                    selectedTab = SparkletTab.DECK
                                },
                                onDelete = if (resource.origin == ResourceOrigin.MANUAL) {
                                    { onDeleteManualResource(resource.id) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }

                SparkletTab.CONSOLE -> {
                    item {
                        AtomicSectionHeader(
                            title = "Live USB-C Serial Monitor",
                            starColor = colors.periwinkle,
                        )
                    }
                    item {
                        SerialMonitorPanel(
                            selectedBoard = state.selectedBoard,
                            isMonitoring = state.isMonitoringSerial,
                            isFlashing = state.isFlashing,
                            lines = state.serialLines,
                            onToggleMonitor = onToggleSerialMonitor,
                            onResetBoard = onResetBoard,
                            onClear = onClearSerialLog,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Retro Display Font Switcher",
                            starColor = colors.coral,
                        )
                    }
                    item {
                        FontSelectorPanel(
                            selectedPreset = state.fontPreset,
                            onSelectPreset = onSelectFontPreset,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "1950s Dusty Pigment Swatches",
                            starColor = colors.marigold,
                        )
                    }
                    item {
                        ColorSwatchesPanel()
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SparkletTopHeader(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
) {
    val colors = SparkletTheme.colors
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.5.dp, colors.panelBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SparkletRocketEmblem(size = 46.dp)
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "SPARKLET",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        AtomicStarburst(color = colors.coral, size = 16.dp)
                    }
                    Text(
                        text = if (isDarkTheme) "ESP32 CONTROL ROOM" else "ESP32 DAYLIGHT DINER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val pillShape = RoundedCornerShape(50)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.5.dp, colors.panelBorder, pillShape)
                    .clickable(onClick = onToggleTheme)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = "Toggle retro light or dark theme",
                    tint = colors.marigold,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (isDarkTheme) "DINER" else "NIGHT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun RetroTabStrip(
    selectedTab: SparkletTab,
    onSelectTab: (SparkletTab) -> Unit,
) {
    val colors = SparkletTheme.colors
    val containerShape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.5.dp, colors.panelBorder, containerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SparkletTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(containerShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.4.dp, colors.panelBorder, containerShape)
                        else Modifier,
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun UsbHardwarePanel(
    boards: List<ConnectedUsbBoard>,
    selectedBoard: ConnectedUsbBoard?,
    detectedChip: Esp32ChipFamily?,
    baudRate: Int,
    isFlashing: Boolean,
    onScanUsb: () -> Unit,
    onSelectBoard: (Int) -> Unit,
    onRequestPermission: (ConnectedUsbBoard) -> Unit,
    onSelectBaudRate: (Int) -> Unit,
    onProbeBoard: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry

    RetroPanelCard(accentColor = colors.seafoam) {
        val lampColor = when {
            selectedBoard == null -> colors.terracotta
            !selectedBoard.hasPermission -> colors.marigold
            isFlashing -> colors.marigold
            else -> colors.sage
        }
        val lampLabel = when {
            selectedBoard == null -> "No USB-C Board Attached"
            !selectedBoard.hasPermission -> "USB Permission Required"
            isFlashing -> "USB-C Link Busy"
            else -> "USB-C OTG Ready"
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusJewelLamp(
                color = lampColor,
                label = lampLabel,
                pulsing = selectedBoard != null,
            )
            if (detectedChip != null) {
                DustyTagPill(text = detectedChip.label, accentColor = colors.periwinkle)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (selectedBoard == null) {
            Text(
                text = "Plug an ESP32 board into your phone via USB-C OTG.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Supports Espressif native USB-JTAG/CDC, Silicon Labs CP210x, WCH CH340/CH9102, and FTDI.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            RetroPushButton(
                label = "Scan USB-C Ports",
                onClick = onScanUsb,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            if (boards.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    boards.forEach { board ->
                        val active = board.deviceId == selectedBoard.deviceId
                        val shape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) colors.periwinkle else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .border(1.3.dp, colors.panelBorder, shape)
                                .clickable { onSelectBoard(board.deviceId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = board.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Text(
                text = selectedBoard.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${selectedBoard.bridgeLabel} • ${selectedBoard.vidPidHex}",
                style = telemetry.hexCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Baud rate selector strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "FLASH BAUD",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SupportedBaudRates.forEach { rate ->
                        val active = rate == baudRate
                        val shape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) colors.marigold else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .border(1.2.dp, colors.panelBorder, shape)
                                .clickable(enabled = !isFlashing) { onSelectBaudRate(rate) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "$rate",
                                style = telemetry.hexCaption,
                                color = if (active) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!selectedBoard.hasPermission) {
                RetroPushButton(
                    label = "Grant USB-C Permission",
                    onClick = { onRequestPermission(selectedBoard) },
                    containerColor = colors.marigold,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RetroPushButton(
                        label = "Probe Chip",
                        onClick = onProbeBoard,
                        enabled = !isFlashing,
                        containerColor = colors.periwinkle,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    RetroPushButton(
                        label = "Rescan",
                        onClick = onScanUsb,
                        enabled = !isFlashing,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(0.8f),
                    )
                }
            }
        }
    }
}

@Composable
private fun FlashDeckPanel(
    selectedBoard: ConnectedUsbBoard?,
    selectedResource: Esp32Resource?,
    state: SparkletUiState,
    onFlash: () -> Unit,
    onCancel: () -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenAddManual: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val progress = state.flashProgress
    val pct = (progress.fraction * 100).toInt()

    RetroPanelCard(accentColor = colors.coral) {
        if (selectedResource == null) {
            Text(
                text = "No firmware selected yet.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RetroPushButton(
                    label = "Browse DB",
                    onClick = onOpenCatalog,
                    containerColor = colors.seafoam,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.weight(1f),
                )
                RetroPushButton(
                    label = "+ Add File",
                    onClick = onOpenAddManual,
                    containerColor = colors.coral,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
            return@RetroPanelCard
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = selectedResource.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            DustyTagPill(text = selectedResource.chip.label, accentColor = colors.periwinkle)
        }

        Spacer(modifier = Modifier.height(4.dp))
        val sizePart = selectedResource.formattedSize().let { if (it.isNotEmpty()) " • $it" else "" }
        val srcLabel = if (selectedResource.sourceType == ResourceSourceType.LOCAL_BINARY) "LOCAL .BIN" else "HTTPS"
        val licensePart = selectedResource.license.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
        Text(
            text = "${selectedResource.version}$sizePart • $srcLabel$licensePart",
            style = telemetry.hexCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (selectedResource.isMultiPart) {
                "MULTI-PART (${selectedResource.resolvedSegments().size}): ${selectedResource.offsetSummary()}"
            } else {
                "OFFSET: ${selectedResource.flashOffset}"
            },
            style = telemetry.hexCaption,
            color = if (selectedResource.isMultiPart) colors.plum else colors.seafoam,
        )

        if (state.detectedChip != null && state.detectedChip != selectedResource.chip) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Note: Connected board probed as ${state.detectedChip.label}, but selected firmware targets ${selectedResource.chip.label}.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.terracotta,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = progress.message.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (progress.stage == FlashStage.ERROR) {
                    colors.terracotta
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = "$pct%",
                style = telemetry.readoutMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        OscilloscopeFlashMeter(progress = progress.fraction)

        Spacer(modifier = Modifier.height(14.dp))
        if (state.isFlashing) {
            RetroPushButton(
                label = "Cancel Flash",
                onClick = onCancel,
                containerColor = colors.terracotta,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val canFlash = selectedBoard != null && selectedBoard.hasPermission
            RetroPushButton(
                label = if (canFlash) "Flash ESP32 via USB-C" else "Connect USB-C Board to Flash",
                onClick = onFlash,
                enabled = canFlash,
                containerColor = colors.coral,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RetroPushButton(
                label = "Switch Firmware",
                onClick = onOpenCatalog,
                enabled = !state.isFlashing,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "+ Manual Build",
                onClick = onOpenAddManual,
                enabled = !state.isFlashing,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RecentTelemetryStrip(
    lines: List<String>,
    onOpenConsole: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    RetroPanelCard(
        modifier = Modifier.clickable(onClick = onOpenConsole),
        contentPadding = PaddingValues(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            lines.forEach { line ->
                Text(
                    text = line,
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "TAP FOR FULL SERIAL MONITOR →",
                style = MaterialTheme.typography.labelSmall,
                color = colors.seafoam,
            )
        }
    }
}

@Composable
private fun CatalogHeaderBar(
    status: String,
    generatedAt: String,
    isSyncing: Boolean,
    onSync: () -> Unit,
    onAddByHand: () -> Unit,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.marigold, contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (generatedAt.isNotBlank()) {
                    Text(
                        text = "DB SNAPSHOT: ${generatedAt.replace("T", " ").removeSuffix("Z")} UTC",
                        style = SparkletTheme.telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onSync, enabled = !isSyncing) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Sync live firmware catalog",
                    tint = colors.seafoam,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RetroPushButton(
                label = if (isSyncing) "Syncing..." else "Sync Live DB",
                onClick = onSync,
                enabled = !isSyncing,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "+ Add by Hand",
                onClick = onAddByHand,
                containerColor = colors.coral,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CatalogSearchAndFilters(
    query: String,
    onQueryChange: (String) -> Unit,
    activeFilter: String,
    onFilterChange: (String) -> Unit,
) {
    val colors = SparkletTheme.colors
    val filters = listOf("ALL", "MANUAL", "ESP32", "ESP32-S3", "ESP32-C3", "ESP32-C6", "ESP32-S2")

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            placeholder = { Text("Search WLED, Tasmota, Bruce, Marauder...") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.seafoam,
                unfocusedBorderColor = colors.panelBorder,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            filters.forEach { filter ->
                val selected = filter == activeFilter
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(
                            if (selected) colors.seafoam else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(1.3.dp, colors.panelBorder, shape)
                        .clickable { onFilterChange(filter) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = filter,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun FirmwareCatalogCard(
    resource: Esp32Resource,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(
        modifier = Modifier.clickable(onClick = onClick),
        accentColor = if (selected) accentColor else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = resource.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (resource.isMultiPart) {
                        "${resource.version} • ${resource.resolvedSegments().size} parts"
                    } else {
                        "${resource.version} • ${resource.flashOffset}"
                    },
                    style = SparkletTheme.telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onDelete != null) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove custom ESP32 resource",
                            tint = colors.terracotta,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = resource.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (resource.isMultiPart) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "PARTS: ${resource.offsetSummary()}",
                style = SparkletTheme.telemetry.hexCaption,
                color = colors.plum,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (resource.origin == ResourceOrigin.MANUAL) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = resource.sourceLocation,
                style = SparkletTheme.telemetry.hexCaption,
                color = colors.seafoam,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DustyTagPill(text = resource.chip.label, accentColor = accentColor)
                if (resource.isMultiPart) {
                    DustyTagPill(text = "${resource.resolvedSegments().size} Parts", accentColor = colors.plum)
                }
                DustyTagPill(text = resource.category, accentColor = colors.rose)
                if (resource.origin == ResourceOrigin.MANUAL) {
                    DustyTagPill(text = "Manual", accentColor = colors.marigold)
                } else if (resource.license.isNotBlank()) {
                    DustyTagPill(text = resource.license, accentColor = colors.sage)
                }
            }
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = resource.formattedSize().ifEmpty { resource.updatedLabel },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SerialMonitorPanel(
    selectedBoard: ConnectedUsbBoard?,
    isMonitoring: Boolean,
    isFlashing: Boolean,
    lines: List<String>,
    onToggleMonitor: () -> Unit,
    onResetBoard: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry

    RetroPanelCard(accentColor = colors.periwinkle) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusJewelLamp(
                color = if (isMonitoring) colors.sage else colors.chromeRim,
                label = if (isMonitoring) "UART Live @ 115200" else "Monitor Standby",
                pulsing = isMonitoring,
            )
            Text(
                text = "${lines.size} lines",
                style = telemetry.hexCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.4.dp, colors.panelBorder, RoundedCornerShape(12.dp))
                .padding(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val visible = lines.takeLast(12)
                if (visible.isEmpty()) {
                    Text(
                        text = "Serial console idle. Connect an ESP32 over USB-C and tap Start Monitor.",
                        style = telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    visible.forEach { line ->
                        Text(
                            text = line,
                            style = telemetry.hexCaption,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = if (isMonitoring) "Stop UART" else "Start UART",
                onClick = onToggleMonitor,
                enabled = selectedBoard != null && selectedBoard.hasPermission && !isFlashing,
                containerColor = if (isMonitoring) colors.coral else colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1.2f),
            )
            RetroPushButton(
                label = "Reset",
                onClick = onResetBoard,
                enabled = selectedBoard != null && selectedBoard.hasPermission && !isFlashing,
                containerColor = colors.marigold,
                contentColor = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.weight(0.8f),
            )
            RetroPushButton(
                label = "Clear",
                onClick = onClear,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(0.7f),
            )
        }
    }
}

@Composable
private fun FontSelectorPanel(
    selectedPreset: SparkletFontPreset,
    onSelectPreset: (SparkletFontPreset) -> Unit,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.coral) {
        Text(
            text = "Retro Display Typeface",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))
        SparkletFontPreset.entries.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { preset ->
                    val selected = preset == selectedPreset
                    val cardShape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cardShape)
                            .background(
                                if (selected) {
                                    colors.seafoam.copy(alpha = if (colors.isDark) 0.28f else 0.18f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                            .border(
                                width = if (selected) 2.dp else 1.2.dp,
                                color = if (selected) colors.seafoam else colors.panelBorder,
                                shape = cardShape,
                            )
                            .clickable { onSelectPreset(preset) }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (selected) {
                                AtomicStarburst(color = colors.coral, size = 14.dp)
                            }
                        }
                        Text(
                            text = preset.tagline,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchesPanel() {
    val colors = SparkletTheme.colors
    val swatches = listOf(
        Triple("Dusty Seafoam", "Primary", colors.seafoam),
        Triple("Dusty Coral", "Flash CTA", colors.coral),
        Triple("Dusty Marigold", "Starburst", colors.marigold),
        Triple("Periwinkle", "USB-C Link", colors.periwinkle),
        Triple("Dusty Rose", "Tags", colors.rose),
        Triple("Dusty Sage", "Verified", colors.sage),
        Triple("Terracotta", "Alert", colors.terracotta),
        Triple("Dusty Plum", "Advanced", colors.plum),
    )

    RetroPanelCard(accentColor = colors.marigold) {
        swatches.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { (name, role, swatchColor) ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.2.dp, colors.panelBorder, RoundedCornerShape(12.dp))
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(swatchColor)
                                .border(1.2.dp, colors.panelBorder, RoundedCornerShape(8.dp)),
                        )
                        Column {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = role,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
