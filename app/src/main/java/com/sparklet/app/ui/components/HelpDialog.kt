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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.theme.SparkletTheme

data class SparkletHelpTopic(
    val id: String,
    val title: String,
    val body: String,
)

val SparkletHelpTopics: List<SparkletHelpTopic> = listOf(
    SparkletHelpTopic(
        id = "quick_start",
        title = "1. Quick Start",
        body = """
Welcome to Sparklet — a free, open-source (GPL-3.0-or-later) ESP32 & ESP8266 firmware flasher, live 90+ build catalog, serial monitor, and hardware field lab.

QUICK START (60 SECONDS):
1. Connect your ESP32/ESP8266 with a data-capable USB-C OTG cable (not a charge-only cable).
2. On Tab 01 (Flash Deck), tap Scan USB and grant USB host permission when prompted.
3. Tap Probe Chip to detect the exact chip family (ESP32, S2, S3, C3, C5, C6, H2, P4, ESP8266) and eFuse MAC address.
4. Open Tab 02 (Catalog), filter by chip or board model, and select a build (or tap + Add Manual for your own .bin).
5. Return to Tab 01 and tap LAUNCH FLASH. Sparklet verifies SHA-256 hashes, checks segment overlap, flashes with zlib compression, validates hardware SPI_FLASH_MD5, and resets the board.

TOP BAR CONTROLS:
• Theme Toggle (LAB DAY / ORBIT): Switches between Observatory Blueprint Lab (light) and Sputnik Night Console (dark).
• Circled (?) Button or F1 key: Opens this complete Help Manual from any screen.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "catalog",
        title = "2. Firmware Catalog (90+ Builds)",
        body = """
Sparklet connects to an auto-updating database of 90+ verified ESP32 projects across 12 categories (refreshed every 6 hours):

• Lighting: WLED (4-part full installs) & WLED MoonModules (audio-reactive 2D/3D).
• Home IoT: ESPHome Web Ready, Tasmota32, ESPresense (BLE room presence), OpenMQTTGateway (3-part BLE bridge), openHASP (LVGL touchscreen panels for M5Stack Core2 & CYD 2.8").
• Mesh Radio: Meshtastic & MeshCore (Heltec V3, LILYGO T-Deck, LILYGO T-Beam, T3S3).
• REPL & Dev: Official MicroPython & Adafruit CircuitPython (ESP32, S2, S3, C3, C6, M5Cardputer).
• Displays & Clocks: PixelIt, AWTRIX 3 (Ulanzi TC001), Tronbyt (MatrixPortal S3).
• Audio & Voice AI: ESPHome Wake-Word Voice Assistants (ESP32-S3-BOX-3, Atom Echo), XiaoZhi AI Voice Bot, Squeezelite-ESP32.
• Retro Gaming & Robotics/CNC: BlueRetro (4-part universal console Bluetooth adapter) & FluidNC (4-part Wi-Fi CNC/laser controller).
• Solar & Utility: OpenDTU (Hoymiles solar micro-inverters), M5Launcher SD multi-booter, CrossPoint E-Paper Reader, NerdMiner v2, Bitaxe ESP-Miner.
• Wireless Lab (Full Edition & Windows): GhostESP: Revival, Bruce, ESP32 Marauder, M5Stick NEMO, nRFBox, Radio Ink.

OFFLINE FIELD KIT:
Tap the Bookmark icon on any catalog entry to download & pin its segments locally for zero-internet flashing.

CUSTOM PROFILES & MANIFESTS:
Use + Add Manual for single or multi-part .bin/URL profiles, or Import Manifest to load any ESP Web Tools manifest.json URL.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "flash_deck",
        title = "3. Flash Deck & Board Settings",
        body = """
BOARD FLASH SETTINGS:
Override SPI Mode (QIO, DIO, QOUT, DOUT), SPI Frequency (80/40/26/20 MHz), or Flash Size (1–32 MB). Sparklet patches the 0xE9 binary header on the fly and automatically recalculates the appended ESP-IDF SHA-256 digest.

SAFETY & ERASE CONTROLS:
• Verify SPI_FLASH_MD5: Computes hardware MD5 on the chip after flashing each segment.
• Wipe NVS First (0x9000): Clears saved Wi-Fi/settings without erasing the rest of flash.
• Full Chip Erase: Recommended when switching between unrelated firmwares if a board bootloops.
• Manual Boot Mode: Skips automatic DTR/RTS reset pulsing. Hold BOOT (GPIO0), tap RST/EN, release BOOT, then flash.

BATCH FLASHING & SD EXPORT:
• Batch Mode tracks fleet flashes sequentially with optional auto-flash on USB attach and CSV MAC export.
• Save for SD merges single or multi-part profiles into one 0xFF-padded 0x0 .bin for M5Launcher / CYD microSD loaders.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "ota_and_sharing",
        title = "4. Wi-Fi OTA, Improv & Sharing",
        body = """
WI-FI OTA UPLOAD:
Flash over local Wi-Fi without a USB cable using:
• ArduinoOTA (UDP/TCP port 3232 with optional MD5 password authentication)
• HTTP Multipart OTA (/update for WLED, Tasmota, and ESPAsyncWebServer)
Use built-in mDNS discovery to find ESP32 devices on your local network automatically.

IMPROV WI-FI SERIAL:
Provision Wi-Fi credentials to ESPHome and Improv-compatible firmware directly over USB serial.

PROFILE SHARING:
Share any firmware profile via sparklet://profile?data=... deep links, sparklet-profile.json files, or offline QR codes.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "partitions_and_serial",
        title = "5. Partitions, Serial & CRT Scope",
        body = """
PARTITION TABLE & FILESYSTEM INSPECTOR:
• Read the live binary partition table at 0x8000 (0xAA50 entries) to view, dump, wipe, or inspect partitions.
• Inspect SPIFFS, LittleFS, and ESP-IDF NVS dumps directly on device.

SERIAL CONSOLE & 6-CHANNEL CRT OSCILLOSCOPE:
• Connect at 9600, 74880, 115200, or 460800 baud with clean ANSI stripping and one-tap macros (Status 0, Restart 1, help(), AT+GMR, Ctrl+C, Ctrl+D).
• Stream labeled numbers (e.g. "temp:24.5 rssi:-58") or CSV numbers ("1.5, 2.5, 3.0") to graph up to 6 live channels on the CRT oscilloscope.

WARDRIVE MAPS & SUPPORT BUNDLES:
• Convert WiGLE CSV or NMEA ${'$'}GPGGA/${'$'}GNGGA logs into KML 2.2 or GeoJSON maps.
• Export redacted Support Bundles (masking MACs, IPs, passwords, and webhook tokens) for troubleshooting.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "chips_and_troubleshooting",
        title = "6. Chips, Offsets & Troubleshooting",
        body = """
DEFAULT BOOTLOADER OFFSETS:
• ESP32 & ESP32-S2: Bootloader 0x1000 | Partitions 0x8000 | boot_app0 0xE000 | App 0x10000
• ESP32-S3, C2, C3, C6, C61, H2: Bootloader 0x0 | Partitions 0x8000 | App 0x10000
• ESP32-C5 & ESP32-P4: Bootloader 0x2000 | Partitions 0x8000 | App 0x10000
• Merged Factory Images: Always flash at 0x0.

TROUBLESHOOTING:
1. Board not detected: Verify your USB cable supports data (try another cable) and OTG is enabled in Android settings.
2. Failed to sync with ROM bootloader: Enable Manual Boot Mode, hold BOOT, tap RST, release BOOT, and retry at 115200 baud.
3. Bootloop after flashing: Run Full Chip Erase and flash a Merged Factory or 4-part build, or try SPI Mode = DIO @ 40 MHz.
4. SHA-256 mismatch: Tap Sync Live DB to refresh release metadata from GitHub.
        """.trimIndent(),
    ),
    SparkletHelpTopic(
        id = "app_updates",
        title = "7. App Updates & Auto-Update Modes",
        body = """
OPENING THE UPDATE MANAGER:
• Tap the circular (↑) button — or the highlighted (★ UPD) badge when a new release is ready — in the top header bar from any screen.
• You can also configure update preferences under Sparklet App Updates on Tab 03 (Serial & Lab).

THREE UPDATE MODES (AUTOMATIC CHECKING IS OPT-IN):
1. Manual only (default): Never checks in the background. Tap Check Now whenever you want to check GitHub Releases.
2. Opt-in: Check for updates automatically: Checks GitHub Releases on your chosen schedule and highlights the top-bar badge when a newer release is available.
3. Opt-in: Check, download & install automatically (Full Edition): Downloads the latest APK on your schedule, verifies its SHA-256 checksum, and opens the Android package installer once idle (never interrupting an active ESP32 flash).

AUTOMATIC CHECK SCHEDULE OPTIONS:
• Toggle Check on startup ON or OFF.
• Choose periodic frequency: Every 6 hours, Every 12 hours, Every 24 hours, Once a week, or Startup only.

EDITION NOTES:
• Full Edition supports all 3 modes with SHA-256 verified APK download and FileProvider install.
• F-Droid FOSS Edition supports Manual and Auto Check modes and opens GitHub Releases without requesting APK self-install permissions.
        """.trimIndent(),
    ),
)

@Composable
fun SparkletHelpDialog(
    initialTopicId: String = "quick_start",
    onDismiss: () -> Unit,
) {
    val colors = SparkletTheme.colors
    var query by remember { mutableStateOf("") }
    var selectedTopicId by remember(initialTopicId) { mutableStateOf(initialTopicId) }

    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) SparkletHelpTopics
        else SparkletHelpTopics.filter {
            it.title.lowercase().contains(q) || it.body.lowercase().contains(q)
        }
    }
    val activeTopic = filtered.firstOrNull { it.id == selectedTopicId } ?: filtered.firstOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "SPARKLET HELP MANUAL",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Accessible from any screen via (?) or F1",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search help (USB, OTA, catalog, offsets, bootloop)...") },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    filtered.forEach { topic ->
                        val selected = topic.id == activeTopic?.id
                        val shape = RoundedCornerShape(6.dp)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (selected) colors.seafoam
                                    else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .border(1.dp, if (selected) colors.seafoam else colors.panelBorder, shape)
                                .clickable { selectedTopicId = topic.id }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = topic.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, colors.panelBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        if (activeTopic != null) {
                            Text(
                                text = activeTopic.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.seafoam,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = activeTopic.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            Text(
                                text = "No matching help topics found. Try searching for USB, OTA, catalog, or offsets.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
