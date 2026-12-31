# Third-Party Licenses & Notices

Sparklet is free open-source software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [`LICENSE`](LICENSE) for the full text.

All bundled dependencies and fonts are licensed under GPL-3.0-compatible open-source licenses:

---

## Libraries

### usb-serial-for-android
- **Artifact**: `com.github.mik3y:usb-serial-for-android:3.8.1`
- **Source**: https://github.com/mik3y/usb-serial-for-android
- **License**: MIT License (GPL-3.0 compatible)

### AndroidX, Jetpack Compose & Material 3
- **Artifacts**: `androidx.core:core-ktx`, `androidx.lifecycle:lifecycle-runtime-ktx`, `androidx.activity:activity-compose`, `androidx.compose.*`
- **Source**: https://source.android.com/
- **License**: Apache License 2.0 (GPL-3.0 compatible)

### Kotlin Standard Library & Kotlinx Coroutines
- **Artifacts**: `org.jetbrains.kotlin.*`, `org.jetbrains.kotlinx:kotlinx-coroutines-*`
- **Source**: https://github.com/JetBrains/kotlin
- **License**: Apache License 2.0 (GPL-3.0 compatible)

---

## Bundled Fonts (SIL Open Font License 1.1)

The following fonts are bundled in `app/src/main/res/font/` under the **SIL Open Font License, Version 1.1** (`OFL-1.1`). Per the OFL 1.1, these font files are redistributed unmodified alongside Sparklet and may not be sold by themselves:

1. **Righteous** (`app/src/main/res/font/righteous_regular.ttf`)
   - Copyright (c) 2011 by Brian J. Bonislawsky DBA Astigmatic (AOETI) (`astigma@astigmatic.com`)
   - Source: https://github.com/google/fonts/tree/main/ofl/righteous
2. **Space Grotesk** (`app/src/main/res/font/space_grotesk_variable.ttf`)
   - Copyright (c) 2018 The Space Grotesk Project Authors (Florian Karsten)
   - Source: https://github.com/google/fonts/tree/main/ofl/spacegrotesk
3. **Syne** (`app/src/main/res/font/syne_variable.ttf`)
   - Copyright (c) 2017 The Syne Project Authors (Bonjour Monde)
   - Source: https://github.com/google/fonts/tree/main/ofl/syne

---

## External Firmware Catalog Entries

`catalog/firmware-catalog.json` indexes **metadata and upstream download URLs only** for third-party open-source ESP32 firmware projects (such as WLED, Tasmota, MicroPython, Meshtastic, ESPHome, Bruce, and ESP32 Marauder). Sparklet does not bundle or redistribute third-party firmware binaries in this repository; each firmware image is downloaded directly from its official upstream publisher under its own respective open-source license (indicated in the `license` field of each catalog entry).
