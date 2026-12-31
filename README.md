# Sparklet ✨

**Sparklet** is a free, open-source (**GPL-3.0-or-later**) 1950s retro-futuristic Android app for connecting to **ESP32 & ESP8266** boards over **USB-C (OTG)** or **local Wi-Fi OTA** and flashing firmware from a constantly auto-updated database — or from custom single-image and multi-part profiles you add or share by hand.

---

## Two Editions (Both 100% GPL-3.0-or-later, Installable Side-by-Side)

| Edition | Application ID | Included Capabilities |
|---|---|---|
| **Sparklet (F-Droid FOSS Edition)** (`fdroid` flavor) | `com.sparklet.app` | Pure F-Droid-compliant build (no webhooks, no proprietary Play dependency blocks, reproducible recipe in [`fdroid/com.sparklet.app.yml`](fdroid/com.sparklet.app.yml)). Includes all USB-C & Wi-Fi OTA flashing tools, Board Flash Settings, Batch Flashing, Save for SD, Partition Map, SPIFFS/LittleFS/NVS Inspector, CRT Oscilloscope, KML/GeoJSON Exporter, USB Diagnostics & Redacted Support Bundle, QR Sharing, and core open-source catalog (**WLED**, **MicroPython**, **Meshtastic**, **ESPHome**, **Tasmota32**, **M5Launcher**, **openHASP**, **CrossPoint Reader**). |
| **Sparklet Full Edition** (`full` flavor) | `com.sparklet.app.full` | Everything in the F-Droid Edition **plus** the extended community wireless lab catalog (**GhostESP: Revival**, **Bruce**, **ESP32 Marauder**, **Radio Ink**) and optional **Webhook Alerts** (Discord, Slack, `ntfy.sh`, Home Assistant) on flash/batch completion. |

*(Both editions also allow adding any custom `.bin`, URL, or ESP Web Tools `manifest.json` by hand.)*

---

## Core Capabilities

### 1. Pro USB-C (OTG) ESP32 Flasher, Board Settings & Batch Mode
- Built on `usb-serial-for-android` (`3.8.1`, MIT) + a pure-Kotlin Espressif SLIP bootloader engine (`app/src/main/java/com/sparklet/app/flasher/`):
  - **11 Espressif Chips**: **ESP32**, **ESP32-S2**, **ESP32-S3**, **ESP32-C2**, **ESP32-C3**, **ESP32-C5**, **ESP32-C6**, **ESP32-C61**, **ESP32-H2**, **ESP32-P4**, and **ESP8266** across Espressif native USB-JTAG/CDC (`0x303A`), Silicon Labs `CP210x` (`0x10C4`), WCH `CH340`/`CH9102` (`0x1A86`), and FTDI (`0x0403`).
  - **Board Flash Settings (`0xE9` Header Patcher)**: Override **Flash Mode** (`QIO`/`DIO`/`QOUT`/`DOUT`), **Flash Frequency** (`80`/`40`/`26`/`20 MHz`), **Flash Size** (`1`–`32 MB`), **Baud Rate** (`9600`–`921600`), **Request Full Erase**, and **Auto-Reset Delay (ms)** with automatic ESP-IDF SHA-256 hash recalculation + **Force Reset** button.
  - **Batch Flashing Mode**: Assembly-line counter (`completed/target • failed`), optional **Auto-Flash on USB Attach**, and exportable **CSV eFuse MAC manifest**.
  - **Save for SD (Merged `.bin` Builder)**: Stitches single-image or multi-part profiles into a single `0xFF`-padded merged `.bin` ready for **M5Launcher**, **CYD**, and microSD updaters.
  - **Single-Image & Multi-Part Flashing + Overlap Guard**: Bootloader + Partitions + `boot_app0` + App in one session with zlib compression, SHA-256 check, `.zip` extraction, pre-flash overlap guard, **RAM Flasher Stub JSON** loader (`MEM_BEGIN`/`MEM_DATA`/`MEM_END` + `"OHAI"`), **Manual Boot Mode**, hardware `SPI_FLASH_MD5` verification, and **Improv Wi-Fi Serial v1**.

### 2. Visual Partition Map, `.bin` Analyzer & SPIFFS / LittleFS / NVS Inspector
- **Visual Partition Table Inspector**: Reads the live `0x8000` binary partition table, plots a dusty retro bar chart, and offers one-tap **FS Inspect**, **Dump `.bin`**, and **Wipe** per partition.
- **SPIFFS / LittleFS / NVS Inspector**: Inspects live data partitions or local `.bin` dumps to browse NVS namespaces/keys, SPIFFS files, and LittleFS file references.
- **Firmware `.bin` Binary Analyzer**: Parses `0xE9` headers and ESP-IDF `esp_app_desc_t` (`0xABCD5432`) metadata.

### 3. Diagnostics, Telemetry Maps, Wireless Wi-Fi OTA & Workshop Sharing
- **USB / Driver Diagnostics & Redacted Support Bundle**: Enumerates raw Android USB VID/PID/interfaces, diagnoses charge-only cables, and copies/shares/saves Support Bundles with optional **sensitive-ID redaction** (masks MAC addresses, LAN IPs, Wi-Fi secrets, and webhook tokens).
- **Telemetry / Wardrive Map Exporter**: Parses WiGLE CSV, generic GPS CSV, and NMEA `$GPGGA`/`$GNGGA` logs into channel/security stats and exports **KML 2.2** and **GeoJSON** maps.
- **Wireless Wi-Fi OTA & mDNS**: **ArduinoOTA** (UDP/MD5/TCP) and **WLED/Tasmota HTTP Multipart OTA** with Android `NsdManager` mDNS discovery.
- **Offline QR Codes & `sparklet://profile` Sharing**: Pure-Kotlin ISO/IEC 18004 QR generator + deep links + `sparklet-profile.json`.
- **Optional Webhook Alerts *(Full Edition)***: Notify Discord, Slack, `ntfy.sh`, or Home Assistant on flash/batch completion.

### 4. Auto-Updating Board-Targeted Database, CRT Oscilloscope & 1950s Observatory Theme
- **39+ Live Auto-Updating Builds** in [`catalog/sources.json`](catalog/sources.json) with **Board Model Filters** (*Generic DevKit*, *CYD 2.8"*, *M5Cardputer*, *M5StickC Plus 2*, *M5Stack Core2*, *Flipper Wi-Fi Devboard*, *Heltec V3*, *LILYGO T-Deck*, *LILYGO T-Embed*, *Xteink X3/X4*), refreshed every 6 hours via [`.github/workflows/update-catalog.yml`](.github/workflows/update-catalog.yml).
- **1950s Observatory Blueprint & Sputnik Avionics Aesthetic**: Cool **Observatory Blueprint Lab** (light) and **Sputnik Night Console** (dark) themes with dusty cobalt, rocket tangerine, oscilloscope citron, ion violet, transistor berry, and CRT jade pigments, machined chamfered chassis cards with corner rivets, rectangular Bakelite rocker keys, radar-arc blueprint header, 6-channel CRT Oscilloscope, 4 offline display fonts, and optional retro chimes & haptics.
- **Easy Android Updates**: Grab R8-optimized APKs directly from [GitHub Releases](https://github.com/Kabifff/Sparklet/releases) (compatible with **Obtainium**) or build the `fdroid` flavor using [`fdroid/com.sparklet.app.yml`](fdroid/com.sparklet.app.yml).

---

## Building & Testing Locally

```bash
# Run unit tests for both editions
./gradlew testFdroidDebugUnitTest testFullDebugUnitTest

# Build F-Droid FOSS Edition APKs
./gradlew assembleFdroidDebug assembleFdroidRelease

# Build Full Edition APKs
./gradlew assembleFullDebug assembleFullRelease

# Refresh live firmware database
python3 scripts/update_catalog.py
```

---

## License

Sparklet is free software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
