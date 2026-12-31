# Sparklet ✨

**Sparklet** is a 1950s retro-futuristic Android app for connecting to **ESP32** boards over **USB-C (OTG)** and flashing firmware from a constantly updated database — or from custom ESP32 firmware resources you add by hand.

---

## Visual Theme: *Atomic Diner & Control Room*

Sparklet pairs playful mid-century Space Age & Googie industrial design with a warm, colorful palette of **dusty 1950s pigments** and a **1950s atomic ray-rocket crest emblem**:

| Token | Role | Daylight Diner (Light) | Control Room (Dark) |
| :--- | :--- | :--- | :--- |
| **Dusty Seafoam** | Primary / Navigation | `#4E8C87` | `#80BAB4` |
| **Dusty Coral** | Primary Flash CTA | `#C96853` | `#DF8A76` |
| **Dusty Marigold** | Starbursts & Highlights | `#C4923B` | `#DFB463` |
| **Dusty Periwinkle** | USB-C & Chip Telemetry | `#6980A6` | `#8FA8CF` |
| **Dusty Rose** | Firmware Category Tags | `#B87886` | `#D498A5` |
| **Dusty Sage** | Connected / Verified Lamp | `#6D8E6B` | `#93B591` |
| **Vintage Cream / Bakelite** | Canvas Surface | `#F4EDE0` | `#1C2228` |

### Bundled Retro Display Fonts (`app/src/main/res/font/`)
Switch live inside the app between four typography presets (all bundled offline):
- **Righteous** — 1950s Space-Age rounded-geometric display
- **Space Grotesk** — Technical mid-century geometric sans
- **Syne** — Wide avant-garde atomic poster display
- **Classic Sans** — Clean geometric system baseline

### Signature UI Components (`ui/components/`)
- **`SparkletRocketEmblem`** — Custom Canvas-drawn 1950s atomic ray-rocket crest with orbital ring & Googie starbursts
- **`AddEsp32ResourceDialog`** — Manual ESP32 resource dialog supporting remote `.bin`/manifest URLs or local `.bin` file picking, chip family selection, hex flash offset validation, and local persistence
- **`RetroPanelCard`** — Print-ink bordered instrument cards with offset shadows & enamel stripes
- **`RetroPushButton`** — Tactile 3D control-deck push buttons with animated depression
- **`StatusJewelLamp`** — Glowing vintage bakelite indicator lamps for USB-C link state
- **`OscilloscopeFlashMeter`** — Segmented multi-pigment flash progress meter

---

## USB-C ESP32 Hardware Support (Pre-Configured)

`app/src/main/res/xml/usb_device_filter.xml` declares USB Host vendor filters for:
- **Espressif Systems** (`0x303A`) — ESP32-S2, ESP32-S3, ESP32-C3, ESP32-C6, ESP32-H2 native USB-JTAG/CDC
- **Silicon Labs** (`0x10C4`) — CP2102 / CP2104 / CP2102N bridges
- **QinHeng Electronics** (`0x1A86`) — CH340 / CH341 / CH9102 bridges
- **FTDI** (`0x0403`) — FT232R / FT2232 / FT231X bridges

---

## Building

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```
