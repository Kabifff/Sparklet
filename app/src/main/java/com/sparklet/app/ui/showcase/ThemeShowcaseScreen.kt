package com.sparklet.app.ui.showcase

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.components.AtomicSectionHeader
import com.sparklet.app.ui.components.AtomicStarburst
import com.sparklet.app.ui.components.DustyTagPill
import com.sparklet.app.ui.components.OscilloscopeFlashMeter
import com.sparklet.app.ui.components.RetroPanelCard
import com.sparklet.app.ui.components.RetroPushButton
import com.sparklet.app.ui.components.SparkletMascotBadge
import com.sparklet.app.ui.components.StatusJewelLamp
import com.sparklet.app.ui.theme.SparkletTheme
import kotlinx.coroutines.delay

private enum class ShowcaseTab(val label: String) {
    CONSOLE("Flash Deck"),
    THEME_KIT("Theme Kit"),
}

private data class SampleFirmware(
    val name: String,
    val version: String,
    val chip: String,
    val category: String,
    val summary: String,
    val updatedAgo: String,
)

private val sampleCatalog = listOf(
    SampleFirmware(
        name = "Meshtastic Pocket Node",
        version = "v2.6.4",
        chip = "ESP32-S3",
        category = "Mesh Radio",
        summary = "Off-grid LoRa messaging & telemetry firmware with auto-detected board profiles.",
        updatedAgo = "Synced 12m ago",
    ),
    SampleFirmware(
        name = "WLED Atomic Ambience",
        version = "v0.15.0",
        chip = "ESP32",
        category = "Lighting",
        summary = "Addressable LED controller with warm retro palettes and Wi-Fi presets.",
        updatedAgo = "Synced 1h ago",
    ),
    SampleFirmware(
        name = "MicroPython Space Lab",
        version = "v1.24.1",
        chip = "ESP32-C6",
        category = "REPL & IoT",
        summary = "Interactive Python runtime ready for sensors, Thread/Zigbee, and rapid tinkering.",
        updatedAgo = "Synced 3h ago",
    ),
)

@Composable
fun ThemeShowcaseScreen(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(ShowcaseTab.CONSOLE) }
    var selectedFirmwareIndex by remember { mutableIntStateOf(0) }
    var isFlashing by remember { mutableStateOf(false) }
    var flashProgress by remember { mutableFloatStateOf(0.68f) }

    LaunchedEffect(isFlashing) {
        if (isFlashing) {
            flashProgress = 0f
            while (flashProgress < 1f) {
                delay(90L)
                flashProgress = (flashProgress + 0.045f).coerceAtMost(1f)
            }
            isFlashing = false
        }
    }

    val colors = SparkletTheme.colors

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
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                RetroTabStrip(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                )
            }

            if (selectedTab == ShowcaseTab.CONSOLE) {
                item {
                    AtomicSectionHeader(
                        title = "USB-C Telemetry Deck",
                        starColor = colors.seafoam,
                    )
                }
                item {
                    UsbBoardConsoleCard(
                        selectedFirmware = sampleCatalog[selectedFirmwareIndex],
                        isFlashing = isFlashing,
                        flashProgress = flashProgress,
                        onStartFlash = { isFlashing = true },
                    )
                }
                item {
                    AtomicSectionHeader(
                        title = "Live Firmware Database Preview",
                        starColor = colors.coral,
                    )
                }
                items(sampleCatalog.size) { index ->
                    val fw = sampleCatalog[index]
                    val accent = when (index) {
                        0 -> colors.seafoam
                        1 -> colors.marigold
                        else -> colors.periwinkle
                    }
                    FirmwareCatalogCard(
                        firmware = fw,
                        accentColor = accent,
                        selected = index == selectedFirmwareIndex,
                        onClick = { selectedFirmwareIndex = index },
                    )
                }
            } else {
                item {
                    AtomicSectionHeader(
                        title = "1950s Dusty Pigment Swatches",
                        starColor = colors.marigold,
                    )
                }
                item {
                    ColorSwatchesPanel()
                }
                item {
                    AtomicSectionHeader(
                        title = "Typography & Telemetry Specimen",
                        starColor = colors.periwinkle,
                    )
                }
                item {
                    TypographySpecimenPanel()
                }
                item {
                    AtomicSectionHeader(
                        title = "Tactile Controls & Googie Motifs",
                        starColor = colors.rose,
                    )
                }
                item {
                    ControlsAndMotifsPanel()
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
                SparkletMascotBadge(size = 48.dp)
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
                        text = if (isDarkTheme) "CONTROL ROOM THEME" else "DAYLIGHT DINER THEME",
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
                    contentDescription = "Toggle light or dark retro theme",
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
    selectedTab: ShowcaseTab,
    onSelectTab: (ShowcaseTab) -> Unit,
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
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ShowcaseTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(containerShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    )
                    .then(
                        if (selected) {
                            Modifier.border(1.4.dp, colors.panelBorder, containerShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun UsbBoardConsoleCard(
    selectedFirmware: SampleFirmware,
    isFlashing: Boolean,
    flashProgress: Float,
    onStartFlash: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val percent = (flashProgress * 100).toInt()

    RetroPanelCard(accentColor = colors.seafoam) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusJewelLamp(
                color = if (isFlashing) colors.marigold else colors.sage,
                label = if (isFlashing) "Flashing via USB-C" else "USB-C OTG Ready",
                pulsing = true,
            )
            DustyTagPill(text = selectedFirmware.chip, accentColor = colors.periwinkle)
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = selectedFirmware.name,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "CP2102N Bridge • 921600 BAUD • 0x10000 • ${selectedFirmware.version}",
            style = telemetry.hexCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isFlashing) "WRITING SECTORS..." else "LAST FLASH VERIFIED",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$percent%",
                style = telemetry.readoutMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        OscilloscopeFlashMeter(progress = flashProgress)

        Spacer(modifier = Modifier.height(16.dp))
        RetroPushButton(
            label = if (isFlashing) "Transmitting..." else "Test Flash Sequence",
            onClick = onStartFlash,
            enabled = !isFlashing,
            modifier = Modifier.fillMaxWidth(),
            containerColor = colors.coral,
            contentColor = MaterialTheme.colorScheme.onSecondary,
        )
    }
}

@Composable
private fun FirmwareCatalogCard(
    firmware: SampleFirmware,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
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
                text = firmware.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = firmware.version,
                style = SparkletTheme.telemetry.hexCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = firmware.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DustyTagPill(text = firmware.chip, accentColor = accentColor)
                DustyTagPill(text = firmware.category, accentColor = colors.rose)
            }
            Text(
                text = firmware.updatedAgo,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                                .size(30.dp)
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

@Composable
private fun TypographySpecimenPanel() {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    RetroPanelCard(accentColor = colors.periwinkle) {
        Text(
            text = "Space-Age Pocket Flasher",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Warm vintage print legibility paired with crisp instrument-console telemetry.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.2.dp, colors.panelBorder, RoundedCornerShape(10.dp))
                .padding(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "CHIP: ESP32-S3 (REV v0.2) • 8MB QIO",
                    style = telemetry.readoutMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "SHA256: 7A4F…E91B  |  OFFSET: 0x00010000",
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ControlsAndMotifsPanel() {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.rose) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AtomicStarburst(color = colors.seafoam, size = 34.dp, showOrbit = true)
            AtomicStarburst(color = colors.coral, size = 28.dp)
            SparkletMascotBadge(size = 56.dp)
            AtomicStarburst(color = colors.marigold, size = 28.dp)
            AtomicStarburst(color = colors.periwinkle, size = 34.dp, showOrbit = true)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusJewelLamp(color = colors.sage, label = "Linked", pulsing = true)
            StatusJewelLamp(color = colors.marigold, label = "Syncing", pulsing = true)
            StatusJewelLamp(color = colors.terracotta, label = "Boot", pulsing = false)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RetroPushButton(
                label = "Sync DB",
                onClick = {},
                modifier = Modifier.weight(1f),
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            RetroPushButton(
                label = "Flash",
                onClick = {},
                modifier = Modifier.weight(1f),
                containerColor = colors.coral,
                contentColor = MaterialTheme.colorScheme.onSecondary,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ThemeShowcaseLightPreview() {
    SparkletTheme(darkTheme = false) {
        ThemeShowcaseScreen(isDarkTheme = false, onToggleTheme = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun ThemeShowcaseDarkPreview() {
    SparkletTheme(darkTheme = true) {
        ThemeShowcaseScreen(isDarkTheme = true, onToggleTheme = {})
    }
}
