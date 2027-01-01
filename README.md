<a id="top"></a>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" width="100%" alt="Sparklet — a 1950s space-age USB-C and Wi-Fi firmware flasher for Android and Windows 11">
</p>

<p align="center">
  <strong><a href="#downloads">Downloads</a></strong> &nbsp; · &nbsp;
  <a href="#editions">Editions</a> &nbsp; · &nbsp;
  <a href="#firmware-catalog">Catalog</a> &nbsp; · &nbsp;
  <a href="#flashing">Flashing</a> &nbsp; · &nbsp;
  <a href="#hardware">Hardware</a> &nbsp; · &nbsp;
  <a href="#build-and-test">Build and test</a>
</p>

**Flash ESP32 and ESP8266 boards from your Android phone or Windows 11 PC.** Connect over USB-C / COM or local Wi-Fi (OTA), choose firmware from an automatically updated catalog, or add and share your own single-image and multi-part profiles.

Sparklet is free, open-source software with a 1950s Space-Age Observatory Blueprint interface. Every Android and Windows 11 edition uses the **GPL-3.0-or-later** license.

## Downloads

Direct links to the newest automated build of each platform and edition (or browse [all releases](https://github.com/Kabifff/Sparklet/releases)):

| Platform & Edition | Newest Version | Details |
| :--- | :--- | :--- |
| **Android · Full Edition** | [**Download `Sparklet-Full-Android.apk`**](https://github.com/Kabifff/Sparklet/releases/download/latest/Sparklet-Full-Android.apk) | Signed R8-optimized APK (`com.sparklet.app.full`). Extended wireless lab catalog + optional webhook alerts. |
| **Android · F-Droid FOSS** | [**Download `Sparklet-FDroid-Android.apk`**](https://github.com/Kabifff/Sparklet/releases/download/latest/Sparklet-FDroid-Android.apk) | Signed R8-optimized APK (`com.sparklet.app`). Pure F-Droid-compliant build; installs side by side with Full Edition. |
| **Windows 11 · Setup Installer (x64)** | [**Download `Sparklet-Windows-Setup.exe`**](https://github.com/Kabifff/Sparklet/releases/download/latest/Sparklet-Windows-Setup.exe) | Full Windows 11 installer with Start Menu/Desktop shortcuts, `sparklet://` URI registration, and Apps & Features uninstaller. Stores data in `%LOCALAPPDATA%\Sparklet\`. |
| **Windows 11 · Portable (x64)** | [**Download `Sparklet-Windows-Portable.exe`**](https://github.com/Kabifff/Sparklet/releases/download/latest/Sparklet-Windows-Portable.exe) | Self-contained single executable with zero installation. Stores settings, cached catalog, and offline Field Kit files in `SparkletData\` beside the `.exe`. |
| **Verification Checksums** | [**Download `SHA256SUMS.txt`**](https://github.com/Kabifff/Sparklet/releases/download/latest/SHA256SUMS.txt) | SHA-256 verification hashes for all four Android and Windows 11 builds. |

## Editions

| Edition | Platform & ID | What you get |
| :--- | :--- | :--- |
| **Sparklet · F-Droid FOSS** | Android (`fdroid`)<br>`com.sparklet.app` | All flashing, inspection, diagnostics, mapping and sharing tools, plus the core catalog. No webhooks or proprietary Play dependencies. |
| **Sparklet Full** | Android (`full`)<br>`com.sparklet.app.full` | Everything in F-Droid FOSS, plus the extended wireless lab catalog and optional webhook alerts. |
| **Sparklet · Windows 11 Setup** | Windows 11 x64<br>`Sparklet-Windows-Setup.exe` | Full desktop Observatory console with USB-C / COM port flashing, live 90+ build catalog, custom Data Dir switching, built-in Help Manual (`?` / `F1`), serial monitor + 6-channel CRT oscilloscope, partition & filesystem tools, Wi-Fi OTA, and `sparklet://` deep-link handler. |
| **Sparklet · Windows 11 Portable** | Windows 11 x64<br>`Sparklet-Windows-Portable.exe` | Identical to the installed Windows 11 edition in a single runnable `.exe` that keeps all data portable in a local `SparkletData\` folder (or pass `--portable` / `--data-dir`). |

**Get updates** · Follow Android updates with **Obtainium** via [GitHub Releases](https://github.com/Kabifff/Sparklet/releases), or build the F-Droid edition from source using the [reproducible F-Droid recipe](fdroid/com.sparklet.app.yml). Read the full [Sparklet Complete Help Manual](docs/SPARKLET_HELP.md) (also available inside the app via the circled **`?`** button or **`F1`**).

## Firmware catalog

Browse **90+ verified builds** across **12 categories** by chip, board model, or category. The [catalog workflow](.github/workflows/update-catalog.yml) refreshes the [firmware database](catalog/sources.json) every **6 hours**.

- **All editions** include WLED, WLED MoonModules, MicroPython, CircuitPython, Meshtastic, MeshCore, ESPHome, ESPHome Voice Assistants, Tasmota32, ESPresense, OpenMQTTGateway, OpenDTU, PixelIt, AWTRIX 3, Tronbyt, XiaoZhi AI, Squeezelite-ESP32, BlueRetro, FluidNC, M5Launcher, openHASP, CrossPoint Reader, NerdMiner v2, and Bitaxe ESP-Miner.
- **Android Full & Windows 11** add GhostESP: Revival, Bruce (CYD, M5Cardputer, M5StickC Plus 2, T-Deck, T-Embed), ESP32 Marauder, M5Stick NEMO, nRFBox, and Radio Ink.
- **Custom profiles** in every edition accept a local `.bin`, a URL, a local `firmware-catalog.json`, or an ESP Web Tools `manifest.json`.

<details>
<summary><strong>Board model filters</strong></summary>

| Family | Models |
| :--- | :--- |
| Development boards | Generic DevKit, CYD 2.8", Flipper Wi-Fi Devboard |
| M5Stack | M5Cardputer, M5StickC Plus 2, M5Stack Core2 |
| Heltec and LILYGO | Heltec V3, LILYGO T-Deck, LILYGO T-Embed, LILYGO T-Beam |
| E-readers | Xteink X3/X4 |

</details>

## Flashing

### USB-C / COM and Wi-Fi

**USB-C OTG (Android) & COM Serial (Windows 11)** support single images and multi-part profiles. Write the bootloader, partition table, `boot_app0` and app in one session. Sparklet extracts `.zip` files, checks SHA-256 hashes, guards against overlapping images before flashing, compresses data with zlib and verifies writes with hardware `SPI_FLASH_MD5`.

**Wi-Fi OTA** supports ArduinoOTA (UDP/MD5/TCP) and HTTP multipart OTA for WLED and Tasmota (with mDNS discovery via Android’s `NsdManager`).

### Board flash settings

The `0xE9` header patcher recalculates the ESP-IDF SHA-256 hash automatically when you override image settings.

| Control | Options |
| :--- | :--- |
| Flash mode | `QIO`, `DIO`, `QOUT`, `DOUT` |
| Flash frequency | 80, 40, 26 or 20 MHz |
| Flash size | 1–32 MB |
| Baud rate | 115200–921600 |
| Erase and reset | Full Chip Erase, Wipe NVS (`0x9000`), Auto-Reset, Force Reset |

<details>
<summary><strong>Bootloader and serial engines</strong></summary>

- **Android**: [Pure-Kotlin Espressif SLIP bootloader engine](app/src/main/java/com/sparklet/app/flasher/) using `usb-serial-for-android` 3.8.1 (MIT). Supports Manual Boot Mode, Improv Wi-Fi Serial v1, and RAM Flasher Stub JSON (`MEM_BEGIN`/`MEM_DATA`/`MEM_END` + `"OHAI"`).
- **Windows 11**: [Pure-Python Espressif SLIP bootloader engine](windows/sparklet_win/esp_flasher.py) using `pyserial` (BSD-3) with a PySide6 (LGPL-3.0) Observatory GUI, Manual Boot Mode, and RAM Flasher Stub loader.

</details>

### Batch flashing and SD cards

- **Batch Flashing** tracks fleet flashes in sequence, with optional auto-flash on USB attach and CSV eFuse MAC export on Android.
- **Save for SD** combines a single image or multi-part profile into one `0xFF`-padded `.bin` for M5Launcher, CYD and microSD updaters.
- **Webhook Alerts** can notify Discord, Slack, `ntfy.sh` or Home Assistant when a flash completes (Android Full Edition & Windows 11).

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
| **Visual Partition Map** | Read the live binary partition table at `0x8000` (or a local `.bin`) and inspect, dump or wipe partitions. |
| **SPIFFS / LittleFS / NVS Inspector** | Browse SPIFFS files, LittleFS file references and NVS namespaces and keys in live partitions or local `.bin` dumps. |
| **Firmware analyzer** | Parse `0xE9` image headers and ESP-IDF `esp_app_desc_t` metadata (`0xABCD5432`). |
| **USB / COM diagnostics** | Enumerate USB/COM ports, VID/PID bridges and interfaces, and spot charge-only cables. |

**Support bundles** can be copied, shared or saved. Optional redaction masks MAC addresses, LAN IPs, Wi-Fi secrets and webhook tokens.

## Maps and sharing

**Telemetry and wardrive maps** · Import WiGLE CSV, generic GPS CSV or NMEA `$GPGGA` and `$GNGGA` logs. Review channel and security statistics, then export maps as KML 2.2 or GeoJSON.

**Offline profile sharing** · Share a profile through a `sparklet://profile` deep link (registered automatically by the Windows 11 Setup installer), a `sparklet-profile.json` file, or an offline ISO/IEC 18004 QR code (Android).

## The 1950s observatory

<img align="right" width="104" alt="Sparklet rocket app icon" src="fastlane/metadata/android/en-US/images/icon.png">

Switch between **Observatory Blueprint Lab** (light) and **Sputnik Night Console** (dark). Both pair a radar-arc blueprint header with chamfered instrument cards, corner rivets and rectangular Bakelite rocker keys across Android and Windows 11.

A **six-channel CRT oscilloscope** brings the palette to life in dusty cobalt, rocket tangerine, oscilloscope citron, ion violet, transistor berry and CRT jade.

<br clear="right">

## Build and test

Run these commands from the repository root.

### Android

```bash
# Run unit tests for both Android editions
./gradlew testFdroidReleaseUnitTest testFullReleaseUnitTest

# Build F-Droid FOSS Edition APK
./gradlew assembleFdroidRelease

# Build Full Edition APK
./gradlew assembleFullRelease
```

### Windows 11 (Installed & Portable)

```powershell
# Install dependencies and run Windows unit tests
pip install -r windows/requirements.txt pyinstaller
python -m unittest discover -s windows/tests -v

# Run directly from source (pass --portable to store data in ./SparkletData/)
python windows/main.py

# Build Sparklet-Windows-Portable.exe and the Inno Setup payload
python windows/scripts/build_windows.py

# Compile Sparklet-Windows-Setup.exe with Inno Setup 6
"C:\Program Files (x86)\Inno Setup 6\ISCC.exe" windows\installer\sparklet.iss
```

### Live firmware catalog

```bash
python3 scripts/update_catalog.py
```

## License

Sparklet is free software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See the [license](LICENSE) and [third-party notices](THIRD_PARTY_NOTICES.md).

<p align="center"><a href="#top">↑ Back to top</a></p>
