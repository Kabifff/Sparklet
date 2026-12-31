# Sparklet ✨

**Sparklet** is a free, open-source (**GPL-3.0-or-later**) 1950s retro-futuristic Android app for connecting to **ESP32** boards over **USB-C (OTG)** and flashing firmware from a constantly auto-updated database — or from custom single-image and multi-part profiles you add by hand.

---

## Core Capabilities

### 1. Real USB-C (OTG) ESP32 Flasher & Multi-Part Profiles
- Built on `usb-serial-for-android` (`3.8.1`, MIT) + a pure-Kotlin Espressif SLIP bootloader engine (`app/src/main/java/com/sparklet/app/flasher/`):
  - **Supported USB-C Bridges**: Espressif native USB-JTAG/CDC (`0x303A` — ESP32-S2/S3/C3/C6/H2), Silicon Labs `CP2102`/`CP2104`/`CP2102N` (`0x10C4`), WCH `CH340`/`CH341`/`CH9102` (`0x1A86`), and FTDI (`0x0403`).
  - **Single-Image & Multi-Part Flashing**: Flash merged factory images (`0x0`) OR multi-part profiles (**Bootloader** + **Partitions** + **`boot_app0`** + **Application**) in a single ROM bootloader session with zlib compression (`FLASH_DEFL_BEGIN` / `DATA` / `END`), SHA-256 verification, and automatic `.zip` release extraction (used for official Meshtastic bundles).
  - **Auto-Reset, Chip Probing & Serial Monitor**: Automatic DTR/RTS and native USB-JTAG bootloader entry, silicon magic detection (`READ_REG 0x40001000`), configurable baud rates (`115200` / `460800` / `921600`), post-flash RTS hard reset, and a live `115200 8N1` UART serial monitor.

### 2. Constantly Auto-Updating Firmware Database (26+ Live Builds)
- Tracked open-source ESP32 projects in [`catalog/sources.json`](catalog/sources.json):
  - **WLED** (`MIT`) — Complete 4-part profiles (bootloader + partitions + `boot_app0` + latest app) for ESP32, ESP32-S3, and ESP32-C3, plus ESP32-S2
  - **MicroPython** (`MIT`) — Official builds for ESP32, ESP32-S3, ESP32-C3, and ESP32-C6
  - **Meshtastic** (`GPL-3.0`) — Official release zip factory images for Heltec V3, LILYGO T-Deck, LILYGO T-Beam, and Heltec Wireless Tracker
  - **ESPHome Web Ready** (`MIT`) — Official factory images for ESP32, ESP32-S3, ESP32-C3, ESP32-C6, and ESP32-S2
  - **Tasmota32** (`GPL-3.0`) — Merged factory images for ESP32, ESP32-S3, ESP32-C3, and ESP32-C6
  - **Bruce** (`AGPL-3.0`) & **ESP32 Marauder** (`MIT`)
- [`.github/workflows/update-catalog.yml`](.github/workflows/update-catalog.yml) runs [`scripts/update_catalog.py`](scripts/update_catalog.py) **every 6 hours** to refresh [`catalog/firmware-catalog.json`](catalog/firmware-catalog.json).
- Sparklet syncs `firmware-catalog.json` over HTTPS with HTTP `ETag` caching and offline fallback, and lets you add custom single-image or multi-part ESP32 profiles by hand (URL or local `.bin` files).

### 3. Automated APK Builds & Releases (GitHub Actions)
- [`.github/workflows/build-apks.yml`](.github/workflows/build-apks.yml) runs unit tests and builds **Debug** and **Release** APKs (plus `SHA256SUMS.txt`) on **every push to `main`** and every `v*` tag:
  - Uploads APKs as workflow artifacts on every push and PR.
  - Updates the rolling **`latest`** GitHub Pre-Release on every push to `main`, and publishes permanent versioned Releases on `v*` tags.
  - To enable signed Release APKs automatically, add four repository secrets in **Settings → Secrets and variables → Actions**: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.

### 4. 1950s Retro-Futuristic Visual Theme (*Atomic Diner & Control Room*)
- Warm dusty pigment palette across **Daylight Diner** (light) and **Control Room** (dark) modes.
- Custom 1950s **Atomic Ray-Rocket Crest** adaptive launcher icon & Compose emblem (`SparkletRocketEmblem`).
- Four live-switchable display fonts bundled offline in `app/src/main/res/font/`: **Righteous**, **Space Grotesk**, **Syne**, and **Classic Sans**.

---

## Building & Testing Locally

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
python3 scripts/update_catalog.py
```

---

## License

Sparklet is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version** (`GPL-3.0-or-later`).

See [`LICENSE`](LICENSE) for the full GPL v3.0 license text and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for compatible MIT, Apache 2.0, and SIL OFL 1.1 notices.
