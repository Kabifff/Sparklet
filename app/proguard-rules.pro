# SPDX-License-Identifier: GPL-3.0-or-later
# Sparklet R8 / ProGuard keep rules

# usb-serial-for-android instantiates driver subclasses via reflection from ProbeTable
-keep class com.hoho.android.usbserial.driver.** { *; }
-dontwarn com.hoho.android.usbserial.**

# Preserve Kotlin metadata & Coroutines essentials
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.sparklet.app.BuildConfig { *; }
