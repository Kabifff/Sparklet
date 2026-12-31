# Sparklet ✨

**Sparklet** is a 1950s retro-futuristic Android app for connecting to **ESP32** boards over **USB-C (OTG)** and flashing firmware directly from a constantly auto-updated GitHub database — or from custom ESP32 firmware URLs and local `.bin` files you add by hand.

---

## Core Capabilities

### 1. Real USB-C (OTG) ESP32 ROM Bootloader Flasher
- Built on `usb-serial-for-android` (`3.8.1`) + a pure-Kotlin Espressif SLIP bootloader engine (`app/src/main/java/com/sparklet/app/flasher/`):
  - **Supported USB-C Bridges**: Espressif native USB-JTAG/CDC (`0x303A` — ESP32-S2/S3/C3/C6/H2), Silicon Labs `CP2102`/`CP2104`/`CP2102N` (`0x10C4`), WCH `CH340`/`CH341`/`CH9102` (`0x1A86`), and FTDI (`0x0403`).
  - **Auto-Reset & Chip Probing**: Automatic DTR/RTS and native USB-JTAG bootloader entry, SLIP `SYNC`, and silicon detection via `READ_REG(0x40001000)` (`ESP32`, `ESP32-S2`, `ESP32-S3`, `ESP32-C3`, `ESP32-C6`, `ESP32-H2`).
  - **Fast Compressed Flashing**: Uses zlib-compressed `FLASH_DEFL_BEGIN` / `FLASH_DEFL_DATA` / `FLASH_DEFL_END` writes with configurable baud rates (`115200` / `460800` / `921600`), SHA-256 verification before flashing, live progress + KB/s readout, and post-flash RTS hard reset.
  - **Live UART Serial Monitor**: Read live `115200 8N1` boot logs right after flashing and trigger hardware resets from the **Serial & Theme** tab.

### 2. Constantly Auto-Updating Firmware Database
- Tracked sources live in [`catalog/sources.json`](catalog/sources.json) (WLED, Tasmota32 factory images, Bruce, ESP32 Marauder, and easy to extend).
- [`.github/workflows/update-catalog.yml`](.github/workflows/update-catalog.yml) runs [`scripts/update_catalog.py`](scripts/update_catalog.py) **every 6 hours** (and on manual dispatch) to refresh [`catalog/firmware-catalog.json`](catalog/firmware-catalog.json) with the newest release tags, direct `.bin` URLs, file sizes, and SHA-256 digests.
- The Android app syncs `firmware-catalog.json` over HTTPS with `ETag` conditional caching and full offline fallback, plus supports adding custom ESP32 firmware URLs or local `.bin` binaries by hand.

### 3. 1950s Retro-Futuristic Visual Theme (*Atomic Diner & Control Room*)
- Warm dusty pigment palette across **Daylight Diner** (light) and **Control Room** (dark) modes.
- Custom 1950s **Atomic Ray-Rocket Crest** adaptive icon & Compose emblem (`SparkletRocketEmblem`).
- Four live-switchable display fonts bundled offline in `app/src/main/res/font/`: **Righteous**, **Space Grotesk**, **Syne**, and **Classic Sans**.

---

## Building & Testing

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
python3 scripts/update_catalog.py
```
