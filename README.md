# Sparklet ✨

**Sparklet** is a free, open-source (**GPL-3.0-or-later**) 1950s retro-futuristic Android app for connecting to **ESP32 & ESP8266** boards over **USB-C (OTG)** or **local Wi-Fi OTA** and flashing firmware from a constantly auto-updated database — or from custom single-image and multi-part profiles you add or share by hand.

---

## Core Capabilities

### 1. Pro USB-C (OTG) ESP32 Flasher & Hardware Power Tools
- Built on `usb-serial-for-android` (`3.8.1`, MIT) + a pure-Kotlin Espressif SLIP bootloader engine (`app/src/main/java/com/sparklet/app/flasher/`):
  - **Expanded Espressif Silicon**: Detects and flashes **ESP32**, **ESP32-S2**, **ESP32-S3**, **ESP32-C2**, **ESP32-C3**, **ESP32-C5**, **ESP32-C6**, **ESP32-C61**, **ESP32-H2**, **ESP32-P4**, and **ESP8266** across Espressif native USB-JTAG/CDC (`0x303A`), Silicon Labs `CP2102`/`CP2104`/`CP2102N` (`0x10C4`), WCH `CH340`/`CH341`/`CH9102` (`0x1A86`), and FTDI (`0x0403`).
  - **Single-Image & Multi-Part Flashing + Overlap Guard**: Flash merged factory images (`0x0`) OR multi-part profiles (**Bootloader** + **Partitions** + **`boot_app0`** + **Application**) in one ROM bootloader session with zlib compression (`FLASH_DEFL_BEGIN` / `DATA` / `END`), SHA-256 verification, `.zip` extraction, and a pre-flash **address overlap guard** (`EspBinaryAnalyzer.detectSegmentOverlaps`) that prevents corrupting adjacent partitions.
  - **Visual Partition Table Inspector & Flash Memory Map**: Reads the live `0x8000` binary partition table directly from the connected ESP32, renders a proportional dusty-color memory bar map, and lets you **Dump `.bin`** or **Wipe** any individual partition (e.g. `nvs`, `spiffs`, `littlefs`, `ota_0`).
  - **Firmware `.bin` Binary Analyzer**: Parses Espressif `0xE9` image headers (SPI mode, flash size, frequency, entry point, target chip) and ESP-IDF `esp_app_desc_t` (`0xABCD5432`) metadata (project name, app version, compile date/time, IDF version).
  - **RAM Flasher Stub Loader & Manual Boot Mode**: Load an `esp-flasher-stub` JSON directly into chip RAM (`MEM_BEGIN`/`MEM_DATA`/`MEM_END` + `"OHAI"` handshake), toggle **Manual Boot Mode** (skip DTR/RTS auto-reset with extended SYNC retries for stubborn OTG cables), and keep the screen awake automatically (`FLAG_KEEP_SCREEN_ON`) during long sessions.
  - **Chip Telemetry, Hardware MD5, Custom Backup & Improv Wi-Fi**: Reads silicon family + eFuse MAC (`READ_REG`), verifies written flash via hardware `SPI_FLASH_MD5`, supports custom offset/size flash backups (`READ_FLASH_SLOW`), one-tap NVS/Full Flash Erase, and **Improv Wi-Fi Serial v1** provisioning.

### 2. Wireless Wi-Fi OTA & Workshop Profile Sharing
- **Wireless Wi-Fi OTA Updates**: Flash ESP32 devices on your local network with **ArduinoOTA** (UDP invitation + MD5 challenge-response + TCP stream) or **HTTP Multipart OTA** for **WLED** (`/update`) and **Tasmota** (`/u2`), paired with automatic Android `NsdManager` **mDNS discovery** (`_arduino._tcp.`, `_wled._tcp.`, `_esphomelib._tcp.`).
- **Offline QR Codes & `sparklet://profile` Sharing**: Share any single-image or multi-part profile as a pure-Kotlin scannable QR code, `sparklet://profile?data=...` deep link, or `sparklet-profile.json` file for workshops and clubs.

### 3. Constantly Auto-Updating Firmware Database & Field Kit Mode
- Tracked open-source ESP32 projects in [`catalog/sources.json`](catalog/sources.json) (26+ builds): **WLED** (4-part full installs), **MicroPython**, **Meshtastic** (official release zips), **ESPHome Web Ready**, **Tasmota32**, **Bruce**, and **ESP32 Marauder**.
- [`.github/workflows/update-catalog.yml`](.github/workflows/update-catalog.yml) refreshes [`catalog/firmware-catalog.json`](catalog/firmware-catalog.json) every 6 hours automatically.
- **Field Kit Offline Cache**, **ESP Web Tools `manifest.json` Importer**, **Auto-Match Connected Board** filter, and persistent **Mission Log** flash history.

### 4. Interactive Serial Console, 1950s CRT Oscilloscope & Retro Theme
- **Interactive UART Monitor & Retro CRT Plotter**: Selectable baud (`9600` / `74880` / `115200` / `460800`), live command input, one-tap quick macros (`Status 0`, `Restart 1`, `help()`, `AT+GMR`, `Ctrl+C`, `Ctrl+D`), ANSI/ESP-IDF color highlighting, `.txt` export, and a **6-channel 1950s CRT Serial Oscilloscope Plotter** with **Text**, **CRT Scope**, and **Split** views.
- **1950s Dusty Retro-Futuristic Theme**: **Daylight Diner** (light) and **Control Room** (dark) dusty palettes, **Atomic Ray-Rocket Crest** emblem, four offline-bundled display fonts (**Righteous**, **Space Grotesk**, **Syne**, **Classic Sans**), and optional synthesized space-age chimes & tactile haptics.

### 5. Automated APK Builds, Releases & F-Droid Metadata
- [`.github/workflows/build-apks.yml`](.github/workflows/build-apks.yml) tests, builds, checksums (`SHA256SUMS.txt`), and publishes Debug & Release APKs on every push to `main` (rolling `latest` pre-release) and on `v*` tags.
- Includes complete **F-Droid / IzzyOnDroid** metadata under [`fastlane/metadata/android/en-US/`](fastlane/metadata/android/en-US/).
- For automatic signed Release APKs, configure repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.

---

## Building & Testing Locally

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
python3 scripts/update_catalog.py
```

---

## License

Sparklet is free software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
