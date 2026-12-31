<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" width="100%" alt="Sparklet — a 1950s space-age USB-C and Wi-Fi firmware flasher for Android">
</p>

<p align="center">
  <strong><a href="https://github.com/Kabifff/Sparklet/releases/tag/latest">Download APKs</a></strong> &nbsp; · &nbsp;
  <a href="#editions">Editions</a> &nbsp; · &nbsp;
  <a href="#firmware-catalog">Catalog</a> &nbsp; · &nbsp;
  <a href="#flashing">Flashing</a> &nbsp; · &nbsp;
  <a href="#hardware">Hardware</a> &nbsp; · &nbsp;
  <a href="#build-and-test">Build and test</a>
</p>

**Flash ESP32 and ESP8266 boards from your Android phone.** Connect over USB-C (OTG) or local Wi-Fi (OTA), choose firmware from an automatically updated catalog, or add and share your own single-image and multi-part profiles.

Sparklet is free, open-source software with a 1950s retro-futuristic interface. Both editions use the **GPL-3.0-or-later** license and can run side by side.

## Editions

| Edition | Flavor and application ID | What you get |
| :--- | :--- | :--- |
| **Sparklet · F-Droid FOSS** | `fdroid`<br>`com.sparklet.app` | All flashing, inspection, diagnostics, mapping and sharing tools, plus the core catalog. No webhooks or proprietary Play dependencies. |
| **Sparklet Full** | `full`<br>`com.sparklet.app.full` | Everything in F-Droid FOSS, plus the extended wireless lab catalog and optional webhook alerts. |

**Get the app** · Find R8-optimized release APKs on [GitHub Releases](https://github.com/Kabifff/Sparklet/releases), follow updates with **Obtainium**, or build the F-Droid edition with the [reproducible F-Droid recipe](fdroid/com.sparklet.app.yml). APKs labeled `unsigned` require signing before installation.

## Firmware catalog

Browse **39+ builds** by board model. The [catalog workflow](.github/workflows/update-catalog.yml) refreshes the [firmware database](catalog/sources.json) every **6 hours**.

- **Both editions** include WLED, MicroPython, Meshtastic, ESPHome, Tasmota32, M5Launcher, openHASP and CrossPoint Reader.
- **Full Edition** adds GhostESP: Revival, Bruce, ESP32 Marauder and Radio Ink.
- **Custom profiles** in either edition accept a local `.bin`, a URL or an ESP Web Tools `manifest.json`.

<details>
<summary><strong>Board model filters</strong></summary>

| Family | Models |
| :--- | :--- |
| Development boards | Generic DevKit, CYD 2.8", Flipper Wi-Fi Devboard |
| M5Stack | M5Cardputer, M5StickC Plus 2, M5Stack Core2 |
| Heltec and LILYGO | Heltec V3, LILYGO T-Deck, LILYGO T-Embed |
| E-readers | Xteink X3/X4 |

</details>

## Flashing

### USB-C and Wi-Fi

**USB-C OTG** supports single images and multi-part profiles. Write the bootloader, partition table, `boot_app0` and app in one session. Sparklet extracts `.zip` files, checks SHA-256 hashes, guards against overlapping images before flashing, compresses data with zlib and verifies writes with hardware `SPI_FLASH_MD5`.

**Wi-Fi OTA** discovers devices over mDNS using Android’s `NsdManager`. Choose ArduinoOTA (UDP/MD5/TCP) or HTTP multipart OTA for WLED and Tasmota.

### Board flash settings

The `0xE9` header patcher recalculates the ESP-IDF SHA-256 hash automatically when you override image settings.

| Control | Options |
| :--- | :--- |
| Flash mode | `QIO`, `DIO`, `QOUT`, `DOUT` |
| Flash frequency | 80, 40, 26 or 20 MHz |
| Flash size | 1–32 MB |
| Baud rate | 9600–921600 |
| Erase and reset | Request Full Erase, Auto-Reset Delay (ms), Force Reset button |

<details>
<summary><strong>Bootloader and serial tools</strong></summary>

The [pure-Kotlin Espressif SLIP bootloader engine](app/src/main/java/com/sparklet/app/flasher/) uses `usb-serial-for-android` 3.8.1 (MIT). It supports Manual Boot Mode, Improv Wi-Fi Serial v1 and a RAM Flasher Stub JSON loader with `MEM_BEGIN`, `MEM_DATA`, `MEM_END` and the `"OHAI"` handshake.

</details>

### Batch flashing and SD cards

- **Batch Flashing** tracks `completed/target • failed`, optionally starts a flash on USB attach and exports a CSV manifest of eFuse MAC addresses.
- **Save for SD** combines a single image or multi-part profile into one `0xFF`-padded `.bin` for M5Launcher, CYD and microSD updaters.
- **Webhook Alerts** can notify Discord, Slack, `ntfy.sh` or Home Assistant when a flash or batch finishes. This option is exclusive to Full Edition.

## Hardware

Sparklet supports **11 Espressif chips** across four USB interface families.

| Chip family | Supported chips |
| :--- | :--- |
| ESP32 and S series | ESP32, ESP32-S2, ESP32-S3 |
| C series | ESP32-C2, ESP32-C3, ESP32-C5, ESP32-C6, ESP32-C61 |
| H and P series | ESP32-H2, ESP32-P4 |
| ESP8266 | ESP8266 |

| USB interface | Vendor ID |
| :--- | :--- |
| Espressif native USB-JTAG/CDC | `0x303A` |
| Silicon Labs CP210x | `0x10C4` |
| WCH CH340 / CH9102 | `0x1A86` |
| FTDI | `0x0403` |

## Inspection and diagnostics

| Tool | What you can do |
| :--- | :--- |
| **Visual Partition Map** | Read the live binary partition table at `0x8000` as a retro bar chart. Tap a partition to inspect its filesystem, dump a `.bin` or wipe it. |
| **SPIFFS / LittleFS / NVS Inspector** | Browse SPIFFS files, LittleFS file references and NVS namespaces and keys in live partitions or local `.bin` dumps. |
| **Firmware analyzer** | Parse `0xE9` image headers and ESP-IDF `esp_app_desc_t` metadata (`0xABCD5432`). |
| **USB and driver diagnostics** | List raw Android USB vendor IDs, product IDs and interfaces. Diagnose charge-only cables. |

**Support bundles** can be copied, shared or saved. Optional redaction masks MAC addresses, LAN IPs, Wi-Fi secrets and webhook tokens.

## Maps and sharing

**Telemetry and wardrive maps** · Import WiGLE CSV, generic GPS CSV or NMEA `$GPGGA` and `$GNGGA` logs. Review channel and security statistics, then export maps as KML 2.2 or GeoJSON.

**Offline profile sharing** · Share a profile through a QR code, a `sparklet://profile` deep link or a `sparklet-profile.json` file. The pure-Kotlin QR generator follows ISO/IEC 18004 and works offline.

## The 1950s observatory

<img align="right" width="104" alt="Sparklet rocket app icon" src="fastlane/metadata/android/en-US/images/icon.png">

Switch between **Observatory Blueprint Lab** (light) and **Sputnik Night Console** (dark). Both pair a radar-arc blueprint header with chamfered chassis cards, corner rivets and rectangular Bakelite rocker keys.

A **six-channel CRT oscilloscope** brings the palette to life in dusty cobalt, rocket tangerine, oscilloscope citron, ion violet, transistor berry and CRT jade. Four offline display fonts, optional retro chimes and haptics complete the console.

<br clear="right">

## Build and test

Run these commands from the repository root.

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

## License

Sparklet is free software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See the [license](LICENSE) and [third-party notices](THIRD_PARTY_NOTICES.md).

<p align="center"><a href="#top">↑ Back to top</a></p>
