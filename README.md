# Sparklet ✨

**Sparklet** is a free, open-source (**GPL-3.0-or-later**) 1950s retro-futuristic Android app for connecting to **ESP32** boards over **USB-C (OTG)** and flashing firmware from a constantly auto-updated database — or from custom single-image and multi-part profiles you add by hand.

---

## Core Capabilities

### 1. Pro USB-C (OTG) ESP32 Flasher & Hardware Power Tools
- Built on `usb-serial-for-android` (`3.8.1`, MIT) + a pure-Kotlin Espressif SLIP bootloader engine (`app/src/main/java/com/sparklet/app/flasher/`):
  - **Supported USB-C Bridges**: Espressif native USB-JTAG/CDC (`0x303A` — ESP32-S2/S3/C3/C6/H2), Silicon Labs `CP2102`/`CP2104`/`CP2102N` (`0x10C4`), WCH `CH340`/`CH341`/`CH9102` (`0x1A86`), and FTDI (`0x0403`).
  - **Single-Image & Multi-Part Flashing**: Flash merged factory images (`0x0`) OR multi-part profiles (**Bootloader** + **Partitions** + **`boot_app0`** + **Application**) in one ROM bootloader session with zlib compression (`FLASH_DEFL_BEGIN` / `DATA` / `END`), SHA-256 verification, and `.zip` release extraction.
  - **Post-Flash Hardware MD5 Verification (`SPI_FLASH_MD5`)**: Asks the ESP32 bootloader to hash written flash sectors and verifies end-to-end integrity.
  - **Chip Telemetry Inspector**: Probes silicon family magic and reads the hardware eFuse **MAC address** (`READ_REG`).
  - **Erase Full Flash, Wipe NVS & Backup `.bin`**: One-tap NVS wipe (`0x9000`), full SPI flash erase, optional pre-flash NVS wipe, and flash backup (`READ_FLASH_SLOW`) saved straight to Android storage.
  - **Improv Wi-Fi Serial Provisioning**: Send 2.4 GHz Wi-Fi credentials directly over USB-C UART to freshly flashed ESPHome, WLED, or Improv-compatible firmware using the open **Improv Serial v1** protocol.

### 2. Constantly Auto-Updating Firmware Database & Field Kit Mode
- Tracked open-source ESP32 projects in [`catalog/sources.json`](catalog/sources.json) (26+ builds): **WLED** (4-part full installs), **MicroPython**, **Meshtastic** (official release zips), **ESPHome Web Ready**, **Tasmota32**, **Bruce**, and **ESP32 Marauder**.
- [`.github/workflows/update-catalog.yml`](.github/workflows/update-catalog.yml) refreshes [`catalog/firmware-catalog.json`](catalog/firmware-catalog.json) every 6 hours automatically.
- **Field Kit Offline Cache**: Bookmark/pin any single-image or multi-part build to store its binaries offline on your phone for zero-connectivity flashing.
- **ESP Web Tools `manifest.json` & Custom Feed Importer**: Paste any third-party `manifest.json` URL to automatically resolve chip targets and multi-part offsets.
- **Auto-Match Connected Board & Mission Log**: One-tap filter for the probed board chip + persistent flash/erase/backup/Improv history logbook.

### 3. Interactive Serial Console & 1950s Visual Theme (*Atomic Diner & Control Room*)
- **Interactive UART Monitor**: Selectable monitor baud (`9600` / `74880` / `115200` / `460800`), live command input, one-tap quick macros (`Status 0`, `Restart 1`, `help()`, `AT+GMR`, `Ctrl+C`, `Ctrl+D`), ANSI escape stripping + ESP-IDF severity color highlighting, RTS reset, and `.txt` log export.
- **1950s Dusty Retro-Futuristic Theme**: **Daylight Diner** (light) and **Control Room** (dark) dusty palettes, **Atomic Ray-Rocket Crest** emblem, four offline-bundled display fonts (**Righteous**, **Space Grotesk**, **Syne**, **Classic Sans**), and optional synthesized space-age chimes & tactile haptics.

### 4. Automated APK Builds, Releases & F-Droid Metadata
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
