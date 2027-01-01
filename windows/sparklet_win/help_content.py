# SPDX-License-Identifier: GPL-3.0-or-later
"""Complete, structured built-in Help Manual for Sparklet (accessible via ? button or F1)."""

from __future__ import annotations

from dataclasses import dataclass
from html import escape
from pathlib import Path


@dataclass(frozen=True)
class HelpSection:
    id: str
    title: str
    summary: str
    markdown: str


HELP_SECTIONS: tuple[HelpSection, ...] = (
    HelpSection(
        id="quick_start",
        title="1. Quick Start & Overview",
        summary="Flash your first ESP32 in under 60 seconds, install USB drivers, and learn the Observatory layout.",
        markdown="""# Sparklet Complete User Guide

Welcome to **Sparklet** — a free, open-source (GPL-3.0-or-later) ESP32 & ESP8266 firmware flasher, live project catalog, serial monitor, and hardware field lab for **Windows 11** and **Android**.

## Quick Start: Flash an ESP32 in 60 Seconds
1. **Connect your board** to your PC using a *data-capable* USB-C or Micro-USB cable (not a charge-only cable).
2. On **Tab 01 · Flash Deck**, click **Scan COM** and pick your board's COM port (e.g. `COM4 — Silicon Labs CP210x`, `WCH CH340`, `FTDI`, or `Espressif USB-JTAG/CDC`).
3. Click **Probe Chip & MAC** to confirm communication, chip model (ESP32, ESP32-S3, ESP32-C3, ESP32-C6, etc.), and factory MAC address.
4. Open **Tab 02 · Firmware Catalog**, filter by chip, board model, or category, and double-click a project (or click **Load into Flash Deck →**).
5. Back on **Tab 01 · Flash Deck**, click **LAUNCH FLASH TO ESP32**. Sparklet downloads (or loads from your offline Field Kit), checks SHA-256 hashes, verifies segment boundaries, flashes with zlib compression, validates via hardware `SPI_FLASH_MD5`, and resets the board.

## Top Control Bar (Always Available)
- **DATA DIR: `<path>`** — Click to open the **Data Directory Manager** where you can switch to another folder containing your Sparklet data or `.bin` files, open the folder in Explorer, scan local binaries, or reset to the default location.
- **CATALOG: `<status>`** — Click to open the **Catalog Source & Manager** dialog to jump to the catalog tab, sync the latest online database, load a local `firmware-catalog.json` or `manifest.json`, or reset to the bundled 90+ build database.
- **Sync Live DB** — Fetches the newest `catalog/firmware-catalog.json` from GitHub.
- **Lab Day / Orbit Night** — Toggles between *Observatory Blueprint Lab* (light) and *Sputnik Night Console* (dark).
- **Circled `?` Button (or press `F1`)** — Opens this complete Help Manual from any screen or dialog.

## Portable Edition vs. Windows 11 Installed Edition
- **Installed Edition (`Sparklet-Windows-Setup.exe`)**: Stores settings, cached catalog, mission history, and offline Field Kit files in `%LOCALAPPDATA%\\Sparklet\\` by default and registers the `sparklet://` URI protocol.
- **Portable Edition (`Sparklet-Windows-Portable.exe` or `--portable`)**: Stores everything inside a `SparkletData\\` folder right next to the executable so you can carry your entire firmware kit on a USB drive.
- Both editions let you override the active **Data Directory** at any time by clicking **DATA DIR** in the top bar.

## USB Serial Drivers on Windows 11
Windows 11 includes drivers for native Espressif USB-JTAG/CDC (`0x303A`) and many FTDI/CP210x boards, but if your board does not appear as a COM port:
- **Silicon Labs CP2102 / CP2104 (`0x10C4`)**: Install the official *CP210x Universal Windows Driver* from Silicon Labs.
- **WCH CH340 / CH341 / CH9102 (`0x1A86`)**: Install the *CH341SER* Windows driver from WCH.
- **Espressif Native USB (`0x303A` — ESP32-S2/S3/C3/C6/H2/P4)**: Uses built-in Windows `usbser.sys`; hold **BOOT**, tap **RST**, and release **BOOT** if the board is running firmware that disabled USB-CDC.
""",
    ),
    HelpSection(
        id="data_dir",
        title="2. Data Directory & Storage",
        summary="Change where Sparklet reads and saves catalogs, manual profiles, offline binaries, and logs.",
        markdown="""# Data Directory & Storage Management

Clicking the **DATA DIR** pill in the top bar opens the **Data Directory Manager**.

## Why Change Your Data Directory?
- Point Sparklet to an existing folder on another drive, NAS, synced folder, or USB thumb drive where your Sparklet data (`cached_catalog.json`, `manual_resources.json`, `mission_log.json`, `field_kit_cache/`) already lives.
- Point Sparklet to a folder that contains a custom `firmware-catalog.json` or local `.bin` firmware files so they become immediately accessible.
- Share one portable firmware workspace between multiple machines.

## How Switching Directories Works
1. Click **DATA DIR: `<current path>`** in the top bar.
2. Review the live inspection summary showing what files exist in the active folder.
3. Click **Choose Data Folder...** and select the folder that holds (or will hold) your data.
4. Sparklet inspects the chosen folder before switching and tells you what it found (existing catalog, manual profiles, mission history, Field Kit cache, and loose `.bin` binaries).
5. If your current directory has data that is missing in the new folder, you can choose whether to **Use Existing Folder Data As-Is** or **Copy Missing Files From Current Folder** (existing files in the target folder are never overwritten unless you choose to).
6. Your chosen path is saved in `data_dir_override.json` so Sparklet remembers it automatically the next time you launch.

## Scanning a Data Folder for Local `.bin` Files
Inside the **Data Directory Manager**, click **Scan Folder for .bin Files** to inspect every `.bin` image in the active Data Directory (and its `firmware/` or `bins/` subfolders). Sparklet parses each binary's `0xE9` header and `esp_app_desc_t` metadata automatically, detects whether it is a merged factory image (`0x0`) or application image (`0x10000`), and adds any new `.bin` files straight to your Manual Firmware list!

## Files Stored in the Data Directory
| File / Folder | Purpose |
| :--- | :--- |
| `config.json` | Theme preference (Day/Night), webhook URL, and workspace settings. |
| `cached_catalog.json` | Cached live or custom-loaded firmware catalog JSON. |
| `firmware-catalog.json` | Optional drop-in local catalog automatically detected if present. |
| `manual_resources.json` | Your manually added firmware profiles and imported manifests. |
| `mission_log.json` | Recent flash history (timestamp, firmware, chip, MD5 result). |
| `field_kit_cache/` | Pinned offline `.bin` segments for flashing with zero internet. |

## Advanced Overrides (CLI & Environment)
- **Command-line flag**: `Sparklet.exe --data-dir "D:\\MyESP32Data"`
- **Environment variable**: Set `SPARKLET_DATA_DIR=D:\\MyESP32Data`
- **Reset to Default**: Click **Reset to Default Directory** inside the Data Directory Manager at any time.
""",
    ),
    HelpSection(
        id="catalog",
        title="3. Firmware Catalog & ESP32 Projects",
        summary="Browse 90+ curated ESP32 builds across 12 categories, sync updates, load local catalogs, and pin offline.",
        markdown="""# Firmware Catalog & Curated ESP32 Projects

Sparklet ships with an offline bundled database of **90+ verified ESP32 firmware builds** curated from official project websites and open-source GitHub releases, refreshed automatically every 6 hours.

## Using the Catalog Pill & Tab 02
- Click **CATALOG: `<status>`** in the top bar to open the **Catalog Source & Manager** dialog where you can:
  - Jump directly to **Tab 02 · Firmware Catalog**
  - **Sync Live Catalog from GitHub** for the newest releases
  - **Load Local Catalog JSON...** (supports both Sparklet `firmware-catalog.json` and ESP Web Tools `manifest.json` files on disk)
  - **Reset to Bundled Catalog** to restore Sparklet's built-in 90+ build database
- On **Tab 02 · Firmware Catalog**, combine four filters:
  - **Search box**: Matches project name, description, version, category, chip, or board model.
  - **Chip filter**: `All Chips`, `ESP32`, `ESP32-S3`, `ESP32-C3`, `ESP32-C6`, `ESP32-C5`, `ESP32-S2`, `ESP8266`.
  - **Board Model filter**: `Generic DevKit`, `CYD 2.8"`, `M5Cardputer`, `M5StickC Plus 2`, `M5Stack Core2`, `Heltec V3`, `LILYGO T-Deck`, `LILYGO T-Embed`, `LILYGO T-Beam`, `Flipper Wi-Fi Devboard`, `Xteink X3/X4`.
  - **Category filter**: Filter by *Lighting*, *Home IoT*, *Mesh Radio*, *REPL & Dev*, *Displays & Clocks*, *Audio & Voice AI*, *Retro Gaming*, *Robotics & CNC*, *Solar & Energy*, *Bootloader*, *Utility*, or *Wireless Lab*.
- **Double-click** any row (or click **Load into Flash Deck →**) to queue it for flashing.
- Click **Open Project Website** to visit the selected firmware's official documentation or homepage.

## Curated ESP32 Projects in the Database
### Lighting
- **WLED** (`kno.wled.ge`) — Complete 4-part installs for ESP32, ESP32-S3, ESP32-C3, and ESP32-S2 addressable LED strips.
- **WLED MoonModules (WLED-MM)** (`mm.kno.wled.ge`) — Audio-reactive & 2D/3D matrix WLED fork (4-part installs).

### Home IoT & Smart Home
- **ESPHome Web Ready** (`esphome.io`) — Factory builds for ESP32, S2, S3, C3, and C6 ready for Home Assistant adoption.
- **Tasmota32** (`tasmota.github.io/docs`) — Merged factory builds with local Web UI, MQTT, and Matter for ESP32, S3, C3, C6.
- **ESPresense** (`espresense.com`) — Room-level BLE indoor presence & positioning nodes for Home Assistant.
- **OpenMQTTGateway** (`docs.openmqttgateway.com`) — 3-part Bluetooth-to-MQTT sensor bridges for ESP32 DevKit, M5Stack, and M5StickC.
- **openHASP** (`openhasp.haswitchplate.com`) — LVGL touchscreen wall/desk panels for M5Stack Core2 and Cheap Yellow Display (CYD 2.8").

### Mesh Radio & Off-Grid Comms
- **Meshtastic** (`meshtastic.org`) — Off-grid LoRa mesh firmware for Heltec V3, Heltec Wireless Tracker, LILYGO T-Deck, and LILYGO T-Beam.
- **MeshCore** (`meshcore.io`) — Multi-hop LoRa mesh companion BLE firmware for Heltec V3, LILYGO T-Deck, T-Beam (SX1262/SX1276), and T3S3.

### REPL & Development
- **MicroPython** (`micropython.org`) — Official Python 3 runtime & interactive REPL for ESP32, S3, C3, and C6.
- **CircuitPython** (`circuitpython.org`) — Adafruit's official merged builds for ESP32, S3, S2, C3, C6, and M5Cardputer.

### Displays & Clocks
- **PixelIt** (`pixelit-project.github.io`) — Smart WS2812B LED matrix firmware for ESP32, ESP32-C3, and Ulanzi TC001.
- **AWTRIX 3** (`blueforcer.github.io/awtrix3`) — Smart pixel clock & notification dashboard for Ulanzi TC001.
- **Tronbyt** (`github.com/tronbyt/firmware-esp32`) — Self-hosted open-source Tidbyt firmware for MatrixPortal S3 (64x32 and 64x64).

### Audio & Voice AI
- **ESPHome Wake-Word Voice Assistants** (`esphome.io/projects/?type=voice`) — Local Home Assistant voice satellites for ESP32-S3-BOX-3, ESP32-S3-BOX, and M5Stack Atom Echo.
- **XiaoZhi AI Voice Bot** (`xiaozhi.me`) — Real-time conversational AI voice assistant for ESP32-S3 breadboards, ESP-BOX-3, and M5Cardputer.
- **Squeezelite-ESP32** (`github.com/sle118/squeezelite-esp32`) — Hi-Fi multi-room audio receiver (AirPlay, Bluetooth, Spotify Connect, LMS).

### Robotics, CNC, Solar & Retro Gaming
- **FluidNC** (`wiki.fluidnc.com`) — Next-gen Grbl CNC & laser motion controller (4-part installs for ESP32 & ESP32-S3).
- **BlueRetro** (`blueretro.io`) — Universal Bluetooth game controller adapter for retro consoles (4-part install).
- **OpenDTU** (`github.com/tbnobody/OpenDTU`) — Local solar telemetry gateway for Hoymiles micro-inverters (ESP32 & ESP32-S3).

### Bootloaders, E-Readers & Utilities
- **M5Launcher** (`bmorcelli.github.io/Launcher`) — Multi-boot SD card firmware launcher for CYD 2.8", M5Cardputer, M5StickC Plus 2, LILYGO T-Deck, and T-Embed.
- **CrossPoint Reader** (`github.com/crosspoint-reader/crosspoint-reader`) — Open-source EPUB e-paper reader for Xteink X3/X4.
- **NerdMiner v2** & **Bitaxe ESP-Miner** (`bitaxe.org`) — Educational SHA-256 solo lottery display miners & AxeOS factory images.

### Wireless Lab (Authorized Testing)
- **GhostESP: Revival** (`ghostesp.net`), **Bruce** (`bruce.computer`), **ESP32 Marauder**, **M5Stick NEMO**, **nRFBox**, and **Radio Ink** — Always use wireless testing firmware only on networks and hardware you own or have explicit permission to test.

## Offline Field Kit Cache
Select any build and click **Pin Selected to Offline Field Kit**. Sparklet downloads and verifies all segments into `<DATA DIR>/field_kit_cache/`. Pinned builds display `Pinned ★` and can be flashed anywhere with zero internet access. Click the **Field Kit Cache** badge to open or clear the cache folder.

## Adding Custom Profiles & ESP Web Tools Manifests
- **+ Add Manual Firmware**: Define single-file or multi-part profiles (Bootloader + Partitions + `boot_app0` + App) using local `.bin` paths or HTTPS URLs.
- **Import ESP Web Tools manifest.json**: Paste any ESP Web Tools `manifest.json` URL (or load a local one from the Catalog Manager) to import all board builds and segment offsets automatically.
""",
    ),
    HelpSection(
        id="flash_deck",
        title="4. Flash Deck & Board Settings",
        summary="COM port probing, SPI header patching, MD5 verification, NVS/full erase, batch mode, and backups.",
        markdown="""# Flash Deck & Hardware Operations

**Tab 01 · Flash Deck** is your main control station for USB-C / COM flashing, hardware inspection, and firmware backup.

## USB-C / COM Target Station
- **Scan COM**: Refreshes all connected USB serial bridges and native Espressif USB-CDC/JTAG ports.
- **Probe Chip & MAC**: Synchronizes with the Espressif ROM bootloader, identifies the exact chip family from its hardware magic register (`0x40001000`), and reads the factory-burned eFuse MAC address.

## Board Flash Parameters & Safety
- **SPI Mode (`AUTO`, `DIO`, `QIO`, `DOUT`, `QOUT`)**: Leave on `AUTO` unless a board requires a specific flash mode (e.g. `DIO` on octal-PSRAM or stubborn 4MB modules). When overridden, Sparklet patches the `0xE9` image header on the fly and automatically recalculates the appended ESP-IDF SHA-256 digest!
- **SPI Freq (`AUTO`, `80 MHz`, `40 MHz`, `26 MHz`, `20 MHz`)**: Lowering to `40 MHz` can stabilize flaky or clone SPI flash chips.
- **Flash Size (`AUTO`, `1 MB` – `32 MB`)**: Patches the header flash size nibble when needed.
- **Baud Rate (`115200` – `921600`)**: `460800` is the fast, reliable default. Drop to `115200` if using long cables or noisy USB hubs.
- **Verify SPI_FLASH_MD5**: After flashing each segment, asks the chip's ROM bootloader to compute the hardware MD5 over flash memory and confirms an exact byte-for-byte match.
- **Auto-Reset After Flash**: Pulses RTS after flashing so your new firmware boots immediately.
- **Wipe NVS First (`0x9000`)**: Erases Non-Volatile Storage (saved Wi-Fi credentials/settings) before flashing without touching other partitions.
- **Full Chip Erase**: Performs a complete chip erase before writing. Recommended when switching between unrelated firmwares (e.g. Tasmota → WLED) if the board experiences bootloops.
- **Manual Boot Mode (Hold BOOT)**: Skips automatic DTR/RTS reset pulsing. Enable this on boards without auto-reset circuits: hold **BOOT (GPIO0)**, press and release **RST/EN**, then launch the operation.
- **Batch Queue Counter**: Counts successful flashes across a session so you can flash multiple boards back-to-back.

## Launch Operations
- **LAUNCH FLASH TO ESP32**: Downloads/reads every segment, verifies SHA-256 hashes, checks for overlapping offsets, uploads with zlib compression, and verifies MD5.
- **Cancel**: Safely aborts an in-progress download or flash operation.
- **Export Merged SD `.bin`**: Merges a single- or multi-part profile into one `0xFF`-padded factory `.bin` starting at `0x0`, ready to copy to a microSD card for M5Launcher or CYD multi-booters.
- **Wi-Fi OTA Upload**: Flash over local Wi-Fi without a USB cable (see Section 5).
- **Backup Flash**: Dumps `4 KB` – `4096 KB` starting at `0x0` from a connected ESP32 to a local `.bin` file.
- **Wipe NVS**: Erases only the `0x9000` NVS region (`20 KB`) to factory-reset stored settings.

## Quick Local `.bin` & Binary Header Analyzer
- **Quick Local `.bin`...**: Pick any `.bin` file on disk. Sparklet inspects its `0xE9` header and `0x8000` partition table magic (`0xAA50`) to automatically pick `0x0` (merged factory) or `0x10000` (application) and load it into the Flash Deck.
- **Inspect `.bin` Header**: Displays SPI mode, frequency, flash size, entry point, detected chip, ESP-IDF `esp_app_desc_t` project name, version, IDF version, and compile date/time.
""",
    ),
    HelpSection(
        id="wifi_ota_and_sharing",
        title="5. Wi-Fi OTA & Profile Sharing",
        summary="Update ESP32 boards wirelessly with ArduinoOTA or HTTP OTA and share sparklet:// deep links.",
        markdown="""# Wi-Fi OTA & Profile Sharing

## Wireless Firmware Updates (Wi-Fi OTA)
Click **Wi-Fi OTA Upload** on **Tab 01 · Flash Deck** after selecting a firmware build.

### Supported Protocols
1. **ArduinoOTA (UDP/TCP `:3232`)**:
   - Works with Arduino-ESP32, ESPHome, and custom sketches implementing `ArduinoOTA`.
   - Enter the ESP32's local IP address (e.g. `192.168.1.45`), port (`3232`), and optional OTA password (MD5 challenge-response auth is handled automatically).
2. **HTTP Multipart OTA (`/update`)**:
   - Works with **WLED**, **Tasmota**, **ESPAsyncWebServer**, and standard `/update` web endpoints.
   - Enter the device IP, port (`80`), and path (`/update`).

*Tip:* For multi-part profiles, Sparklet automatically uploads the **Application** segment (`0x10000`) over OTA so you never overwrite your bootloader wirelessly.

## Sharing Firmware Profiles (`sparklet://` Deep Links)
- **Copy `sparklet://` Link**: Encodes the active firmware profile (name, chip, board, version, and all segment URLs & offsets) into a compact `sparklet://profile?data=...` URI on your clipboard.
- **Import `sparklet://` Link**: Paste any `sparklet://profile?data=...` link or raw JSON profile to add it immediately to your catalog and load it on the Flash Deck.
- On Windows 11 Installed Edition, clicking a `sparklet://` link in a browser or chat app automatically launches Sparklet and imports the profile.
""",
    ),
    HelpSection(
        id="partitions_and_fs",
        title="6. Partition Table & Filesystem Inspector",
        summary="Read live 0x8000 partition tables and inspect SPIFFS, LittleFS, and NVS dumps.",
        markdown="""# Partition Table & Filesystem Inspector

## Visual Partition Table Inspector (`0x8000`)
Located on **Tab 01 · Flash Deck**:
- **Read Board Partition Table**: Connects to the ROM bootloader and reads `4 KB` at `0x8000`, decoding every `0xAA50` partition entry (label, type, subtype, hex offset, and human-readable size).
- **Inspect Partition `.bin`**: Open either a raw `partitions.bin` file or a full merged factory image (Sparklet automatically slices `0x8000..0x9000` when given a merged dump).

## SPIFFS / LittleFS / NVS Dump Inspector
Located on **Tab 03 · Serial & Lab**:
- Click **Open Partition Dump (`.bin`)...** and choose a dumped partition binary.
- Sparklet automatically detects the filesystem format:
  - **ESP-IDF NVS**: Lists namespaces (`[NS]`) and stored key/value pairs.
  - **SPIFFS**: Lists stored file paths, offsets, and preview snippets.
  - **LittleFS**: Scans superblock/metadata blocks for stored filenames and config files.
""",
    ),
    HelpSection(
        id="serial_and_oscilloscope",
        title="7. Serial Console & CRT Oscilloscope",
        summary="Live UART console, reset pulsing, quick macros, and real-time 6-channel CRT waveform plotting.",
        markdown="""# Serial Console & 6-Channel CRT Oscilloscope

**Tab 03 · Serial & Lab** combines an interactive serial terminal with a live phosphor CRT oscilloscope.

## Connecting & Sending Commands
1. Select the COM port on **Tab 01 · Flash Deck**.
2. On **Tab 03 · Serial & Lab**, pick your firmware's serial baud rate (typically `115200`, or `74880` for ESP8266 boot logs) and click **Open Serial Console**.
3. Sparklet automatically strips raw ANSI color escape codes so output remains clean and readable.
4. Type commands into the bottom input box and press **Enter** (or click **Send**).
5. Use the one-click macro buttons for common tasks:
   - `AT+GMR` — Query ESP-AT firmware version
   - `help` — Print CLI command list
   - `Ctrl+C` (`0x03`) — Interrupt running MicroPython/CircuitPython script
   - `Ctrl+D` (`0x04`) — Soft-reboot MicroPython/CircuitPython REPL
6. Click **Reset Board** to pulse hardware RTS and watch boot logs from line 1.

*Note:* Sparklet automatically closes the Serial Console before starting any Flash/Probe/Backup job so the COM port is never locked.

## 6-Channel CRT Oscilloscope (Serial Plotter)
Any numeric telemetry printed over serial is automatically graphed in real time across up to **6 auto-scaled channels**!
Supported line formats:
- **Labeled pairs**: `temp:24.5 rssi:-58 battery:3.92` or `ax=0.12, ay=-0.04, az=9.81`
- **Plain CSV numbers**: `12.4, 48.2, 1013.2` (plotted as `CH1`, `CH2`, `CH3`, ...)
Click **Clear** to reset both the console buffer and oscilloscope traces.
""",
    ),
    HelpSection(
        id="lab_tools",
        title="8. Telemetry Maps, Webhooks & Support Bundles",
        summary="Export WiGLE/NMEA logs to KML/GeoJSON, configure flash alerts, and create redacted bug reports.",
        markdown="""# Wardrive Maps, Webhooks & Support Bundles

## Wardrive / Telemetry Map Converter
Located on **Tab 03 · Serial & Lab**:
- Accepts **WiGLE CSV** (`WigleWifi-1.4`) logs, generic latitude/longitude CSV files, and raw **NMEA `$GPGGA` / `$GNGGA`** GPS logs.
- Click **WiGLE / NMEA → KML** to export a Google Earth / Organic Maps `.kml` file.
- Click **WiGLE / NMEA → GeoJSON** to export a standard `.geojson` FeatureCollection for QGIS, geojson.io, or web maps.

## Flash Completion Webhooks
Automatically send a notification whenever a flash finishes:
- Paste a **Discord** webhook URL, **Slack** incoming webhook URL, **`ntfy.sh`** topic URL (`https://ntfy.sh/your-topic`), or generic JSON endpoint into the Webhook field and click **Save Webhook**.
- Click **Test Webhook** to send a verification alert right away.

## Redacted Support Bundles
Need to troubleshoot a tricky board or file an issue?
- Keep **Redact MACs, IPs, passwords & webhook tokens** checked to automatically mask sensitive values (`AA:BB:CC:**:**:**`, `192.168.***.***`, `[REDACTED]`).
- Click **Copy Support Bundle** or **Save Bundle `.txt`** to generate a clean report containing Sparklet version, edition mode, detected COM ports, last probed chip info, flash settings, and recent log lines.
""",
    ),
    HelpSection(
        id="chip_reference",
        title="9. Supported Chips & Flash Offset Reference",
        summary="Complete reference table for all 11 Espressif chips, bootloader offsets, and USB bridge VID/PIDs.",
        markdown="""# Supported Chips & Flash Offset Reference

## Supported Espressif Chip Families
| Chip Family | Architecture | Default Bootloader Offset | Typical App Offset | Merged Factory Offset |
| :--- | :--- | :--- | :--- | :--- |
| **ESP32** | Xtensa LX6 | `0x1000` | `0x10000` | `0x0` |
| **ESP32-S2** | Xtensa LX7 | `0x1000` | `0x10000` | `0x0` |
| **ESP32-S3** | Xtensa LX7 | `0x0` | `0x10000` | `0x0` |
| **ESP32-C2** | RISC-V | `0x0` | `0x10000` | `0x0` |
| **ESP32-C3** | RISC-V | `0x0` | `0x10000` | `0x0` |
| **ESP32-C5** | RISC-V (2.4/5 GHz) | `0x2000` | `0x10000` | `0x0` |
| **ESP32-C6** | RISC-V (Wi-Fi 6/Zigbee) | `0x0` | `0x10000` | `0x0` |
| **ESP32-C61** | RISC-V | `0x0` | `0x10000` | `0x0` |
| **ESP32-H2** | RISC-V (BLE/Zigbee) | `0x0` | `0x10000` | `0x0` |
| **ESP32-P4** | RISC-V High-Perf | `0x2000` | `0x10000` | `0x0` |
| **ESP8266** | Xtensa L106 | `0x0` | `0x0` | `0x0` |

## Standard ESP-IDF Flash Memory Map
- `0x0` — Merged factory image (includes bootloader + partition table + app)
- `0x1000` (ESP32/S2) or `0x0` (S3/C3/C6) — Second-stage Bootloader
- `0x8000` — Partition Table (`0xAA50` entries, 4 KB)
- `0x9000` — NVS (Non-Volatile Storage for Wi-Fi/app settings, typically 20 KB)
- `0xD000` or `0xE000` — `otadata` / `boot_app0.bin` (8 KB)
- `0x10000` — Primary Application (`factory` or `ota_0`)

## Supported USB-UART Bridges
- **Espressif Native USB-JTAG / CDC**: VID `0x303A`
- **Silicon Labs CP2102 / CP2104 / CP2108**: VID `0x10C4`
- **WCH CH340 / CH341 / CH9102**: VID `0x1A86`
- **FTDI FT232R / FT2232 / FT231X**: VID `0x0403`
""",
    ),
    HelpSection(
        id="troubleshooting",
        title="10. Troubleshooting & Keyboard Shortcuts",
        summary="Fix sync errors, bootloops, missing COM ports, and learn every keyboard shortcut.",
        markdown="""# Troubleshooting & Keyboard Shortcuts

## Common Issues & Fixes

### 1. "No COM ports detected"
- Confirm your USB cable carries **data**, not power only (try another cable that works with a phone/keyboard).
- Check Windows **Device Manager → Ports (COM & LPT)**. If a yellow warning icon appears, install the CP210x or CH340 driver.
- On native-USB boards (ESP32-S2/S3/C3/C6), hold **BOOT**, plug in USB (or tap **RST**), release **BOOT**, and click **Scan COM**.

### 2. "Failed to sync with ROM bootloader"
- Close any other program using the COM port (Arduino IDE, PlatformIO, PuTTY, Cura, WebSerial browser tabs).
- Enable **Manual Boot Mode (Hold BOOT)** on Tab 01, hold the board's **BOOT** button, tap **RST/EN**, keep holding **BOOT** for 1 second, release it, and click **Probe Chip & MAC** or **LAUNCH FLASH**.
- Lower the baud rate to `115200`.

### 3. Board Reboots Repeatedly (Bootloop) After Flashing
- Check **Full Chip Erase** and flash a **Merged Factory** or **4-Part** build (not an app-only `0x10000` update onto a blank chip).
- Try setting **SPI Mode** to `DIO` and **SPI Freq** to `40 MHz`.
- Open **Tab 03 · Serial & Lab** at `115200` baud and click **Reset Board** to read the exact boot error message.

### 4. SHA-256 Mismatch or Download Timeout
- Click **Sync Live DB** (or click **CATALOG** → **Sync Live Catalog**) to refresh upstream release URLs and digests.
- For offline work, pin your frequently used firmwares to the **Field Kit** while online.

### 5. Resetting Data Directory or Catalog
- Click **DATA DIR** → **Reset to Default Directory** to return to the standard Installed or Portable folder.
- Click **CATALOG** → **Reset to Bundled Catalog** to restore the built-in 90+ build catalog.

## Keyboard Shortcuts
| Shortcut | Action |
| :--- | :--- |
| **`F1`** | Open this Complete Help Manual (works from any tab or dialog) |
| **`Ctrl + 1`** | Switch to **01 · Flash Deck** |
| **`Ctrl + 2`** | Switch to **02 · Firmware Catalog** |
| **`Ctrl + 3`** | Switch to **03 · Serial & Lab** |
| **`Ctrl + F`** | Jump to Catalog search bar |
| **`Ctrl + R`** | Scan COM ports |
| **`Ctrl + U`** | Open **Sparklet App Updates** manager |
| **`Ctrl + Shift + S`** | Sync live firmware catalog from GitHub |
| **`Ctrl + D`** | Toggle Lab Day / Orbit Night theme |
| **`Esc`** | Close active dialog or Help window |
""",
    ),
    HelpSection(
        id="app_updates",
        title="11. Application Updates & Auto-Update Modes",
        summary="Check for updates on demand, enable automatic update checks, or automatically download and install verified Sparklet updates.",
        markdown="""# Application Updates & Auto-Update Modes

Sparklet includes a built-in update manager that checks official **GitHub Releases** (`Kabifff/Sparklet`) and verifies every downloaded binary with **SHA-256** before installation.

## Opening the Update Manager
- **Windows 11**: Click **`⬆ Updates`** (or **`★ Update Ready`** when a new build is detected) in the top header bar, press **`Ctrl+U`**, or scroll to **Sparklet App Updates** on **Tab 03 · Serial & Lab**.
- **Android**: Tap the circular **`↑`** button (or **`★ UPD`** badge) in the top header bar, or open **Sparklet App Updates** on **Tab 03 · Serial & Lab**.

## Three Update Modes (Automatic Checking Is Opt-In)
Choose the behavior that fits your lab workflow:

1. **Manual only (check on demand)** *(default)*
   - Sparklet never checks for app updates in the background unless you opt in.
   - Click **Check Now** anytime to check GitHub Releases and decide whether to download and install.
2. **Opt-in: Check for updates automatically**
   - Checks GitHub Releases on your chosen schedule without downloading or installing automatically.
   - When a newer build is found, the top header button highlights as **`★ Update Ready`** (Windows) or **`★ UPD`** (Android).
3. **Opt-in: Check for, download & install updates automatically**
   - Checks on your chosen schedule, downloads the matching release binary, verifies its **SHA-256** digest, and installs/relaunches automatically once idle.
   - **Never interrupts active ESP32 flashing**: if a flash, probe, or backup job is running, installation waits until the job finishes cleanly.

## Automatic Check Schedule Options
When either automatic mode is opted in, configure when Sparklet checks:
- **Check on startup** (toggle ON/OFF)
- **Check interval**: **Every 6 hours**, **Every 12 hours**, **Every 24 hours**, **Once a week**, or **Startup only (no periodic check)**

## Platform & Edition Behavior
- **Windows 11 — Installed Edition (`Sparklet-Windows-Setup.exe`)**: Downloads the verified Inno Setup installer, closes Sparklet cleanly, runs the silent upgrade, and relaunches the updated app.
- **Windows 11 — Portable Edition (`Sparklet-Windows-Portable.exe`)**: Downloads the verified portable `.exe`, safely swaps it in place (keeping a `.bak` backup during replacement), and relaunches directly from your portable folder.
- **Android — Full Edition (`Sparklet-Full-Android.apk`)**: Supports all 3 modes; verifies the APK SHA-256 and launches the Android system package installer via `FileProvider`.
- **Android — F-Droid FOSS Edition**: Supports **Manual** and **Automatic Check** modes and opens the GitHub Releases page (no `REQUEST_INSTALL_PACKAGES` self-install permission is requested, keeping the build 100% F-Droid compliant).

## Skipping a Build
Click **Skip Build** inside the Update Manager to silence notifications for the current release until a newer build is published. You can still install it anytime by clicking **Check Now**.
""",
    ),
)


def full_help_markdown() -> str:
    """Combines all help sections into one complete standalone Markdown document."""
    header = (
        "<!-- SPDX-License-Identifier: GPL-3.0-or-later -->\n"
        "<!-- Generated from windows/sparklet_win/help_content.py — Sparklet Complete Help Manual -->\n\n"
    )
    toc_lines = ["## Table of Contents\n"]
    for sec in HELP_SECTIONS:
        toc_lines.append(f"- **{sec.title}** — {sec.summary}")
    body = "\n\n---\n\n".join(sec.markdown.strip() for sec in HELP_SECTIONS)
    return header + "\n".join(toc_lines) + "\n\n---\n\n" + body + "\n"


def render_help_html(markdown_text: str, *, is_dark: bool, accent: str, border: str, recessed: str, ink: str, ink_muted: str) -> str:
    """Converts our structured Markdown help text into clean, readable HTML for QTextBrowser."""
    import re

    def inline_fmt(text: str) -> str:
        s = escape(text)
        s = re.sub(r"`([^`]+)`", rf"<code style='background:{recessed};padding:1px 5px;border-radius:3px;font-family:\"Cascadia Mono\",Consolas,monospace;font-size:9pt;'>\1</code>", s)
        s = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", s)
        s = re.sub(r"\*([^*]+)\*", r"<em>\1</em>", s)
        return s

    lines = markdown_text.strip().splitlines()
    html_parts: list[str] = []
    in_ul = False
    in_ol = False
    in_table = False
    table_header_done = False

    def close_lists() -> None:
        nonlocal in_ul, in_ol
        if in_ul:
            html_parts.append("</ul>")
            in_ul = False
        if in_ol:
            html_parts.append("</ol>")
            in_ol = False

    def close_table() -> None:
        nonlocal in_table, table_header_done
        if in_table:
            html_parts.append("</table>")
            in_table = False
            table_header_done = False

    for raw in lines:
        line = raw.rstrip()
        stripped = line.strip()
        if not stripped:
            close_lists()
            close_table()
            continue

        if stripped.startswith("|") and stripped.endswith("|"):
            close_lists()
            cells = [c.strip() for c in stripped.strip("|").split("|")]
            if all(set(c) <= set("-: ") for c in cells):
                continue
            if not in_table:
                html_parts.append(
                    f"<table cellspacing='0' cellpadding='6' width='100%' "
                    f"style='border-collapse:collapse;margin:8px 0 12px 0;border:1px solid {border};'>"
                )
                in_table = True
                table_header_done = False
            if not table_header_done:
                row_html = "".join(
                    f"<th align='left' style='background:{recessed};color:{accent};border:1px solid {border};font-weight:600;'>{inline_fmt(c)}</th>"
                    for c in cells
                )
                html_parts.append(f"<tr>{row_html}</tr>")
                table_header_done = True
            else:
                row_html = "".join(
                    f"<td style='border:1px solid {border};'>{inline_fmt(c)}</td>"
                    for c in cells
                )
                html_parts.append(f"<tr>{row_html}</tr>")
            continue

        close_table()

        if stripped.startswith("### "):
            close_lists()
            html_parts.append(f"<h3 style='color:{accent};margin:14px 0 4px 0;font-size:11pt;'>{inline_fmt(stripped[4:])}</h3>")
        elif stripped.startswith("## "):
            close_lists()
            html_parts.append(
                f"<h2 style='color:{accent};border-bottom:1px solid {border};padding-bottom:4px;margin:16px 0 8px 0;font-size:12.5pt;'>"
                f"{inline_fmt(stripped[3:])}</h2>"
            )
        elif stripped.startswith("# "):
            close_lists()
            html_parts.append(f"<h1 style='color:{ink};margin:4px 0 10px 0;font-size:15pt;'>{inline_fmt(stripped[2:])}</h1>")
        elif stripped.startswith("- "):
            if in_ol:
                html_parts.append("</ol>")
                in_ol = False
            if not in_ul:
                html_parts.append("<ul style='margin:4px 0 10px 0;padding-left:20px;'>")
                in_ul = True
            html_parts.append(f"<li style='margin:3px 0;'>{inline_fmt(stripped[2:])}</li>")
        elif re.match(r"^\d+\.\s+", stripped):
            if in_ul:
                html_parts.append("</ul>")
                in_ul = False
            if not in_ol:
                html_parts.append("<ol style='margin:4px 0 10px 0;padding-left:22px;'>")
                in_ol = True
            content = re.sub(r"^\d+\.\s+", "", stripped)
            html_parts.append(f"<li style='margin:3px 0;'>{inline_fmt(content)}</li>")
        else:
            close_lists()
            html_parts.append(f"<p style='margin:6px 0;line-height:1.48;color:{ink};'>{inline_fmt(stripped)}</p>")

    close_lists()
    close_table()
    return (
        f"<html><body style='color:{ink};font-family:\"Segoe UI\",sans-serif;font-size:10pt;line-height:1.48;'>"
        + "\n".join(html_parts)
        + "</body></html>"
    )


def write_help_markdown_file(output_path: Path) -> Path:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(full_help_markdown(), encoding="utf-8")
    return output_path
