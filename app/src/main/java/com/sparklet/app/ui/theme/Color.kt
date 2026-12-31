// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Sparklet 1950s Retro-Futuristic Palette ("Observatory Blueprint & Sputnik Avionics").
 *
 * Inspired by 1957 Bell Labs instrumentation, Collins ham-radio consoles, vintage
 * Tektronix oscilloscopes, and mid-century orbital observatory blueprints —
 * colorful dusty laboratory enamels on cool porcelain-blueprint and deep space-indigo chassis.
 */
object SparkletPalette {
    // --- Observatory Blueprint Surfaces (Light) ---
    val BlueprintPearl = Color(0xFFECEFF4)       // Cool laboratory enamel canvas
    val PorcelainPanel = Color(0xFFF8FAFD)       // Crisp instrument faceplate
    val BrushedAluminum = Color(0xFFE0E6EE)      // Machined chassis tray
    val RecessedDialWell = Color(0xFFD3DCE6)     // Sunken meter & CRT well
    val MidnightCobaltInk = Color(0xFF1A2233)    // Deep blueprint navy ink
    val SlateDrafting = Color(0xFF4E5B70)        // Secondary schematic ink
    val AluminumOutline = Color(0xFF9AA8BC)      // Hairline gauge border
    val ChassisBorderLight = Color(0xFF27344D)   // Crisp technical chassis line
    val ChassisShadowLight = Color(0xFFBCC7D6)   // Subtle anodized bevel shadow

    // --- Sputnik Night Console Surfaces (Dark) ---
    val SputnikIndigo = Color(0xFF101624)        // Deep observatory night sky
    val AnodizedNavy = Color(0xFF182134)         // Machined dark panel chassis
    val ConsoleBezel = Color(0xFF222E46)         // Raised instrument bay
    val PhosphorWell = Color(0xFF2B3956)         // Sunken oscilloscope well
    val StarlightIvory = Color(0xFFEDF2FA)       // High-legibility starlight text
    val LunarSilver = Color(0xFFA2B0C6)          // Secondary telemetry legend
    val IndigoOutline = Color(0xFF485A7A)        // Muted bezel hairline
    val ChassisBorderDark = Color(0xFF566B91)    // Illuminated console trim
    val ChassisShadowDark = Color(0xFF090D17)    // Deep rack recess shadow

    // --- Dusty Signature Observatory Pigments (Light) ---
    val DustyCobalt = Color(0xFF3A6799)          // Primary: Pan-Am / NASA blueprint cobalt
    val DustyCobaltSoft = Color(0xFFCDE0F2)
    val DeepCobaltInk = Color(0xFF142B47)

    val DustyTangerine = Color(0xFFD1683D)       // Secondary: test-bay persimmon rocker key
    val DustyTangerineSoft = Color(0xFFF5D8C9)
    val DeepTangerineInk = Color(0xFF51210E)

    val DustyCitron = Color(0xFF939B38)          // Tertiary: oscilloscope phosphor-citron
    val DustyCitronSoft = Color(0xFFE9EBC8)
    val DeepCitronInk = Color(0xFF3B4010)

    val DustyViolet = Color(0xFF7B62A1)          // USB-C / ion telemetry violet
    val DustyBerry = Color(0xFFB8597D)           // Transistor ruby / tag magenta
    val DustyJade = Color(0xFF388A6E)            // Tektronix CRT jade / verified lamp
    val DustyCrimson = Color(0xFFB7434D)         // Signal red / bootloader warning
    val DustyIndigoSlate = Color(0xFF4F5C8F)     // Partition / advanced hardware accent
    val BrushedSteelLight = Color(0xFF8C99AD)

    // --- Dusty Signature Observatory Pigments (Dark) ---
    val DustyCobaltDark = Color(0xFF7BA9DE)
    val DustyCobaltContainerDark = Color(0xFF213C5E)
    val DustyCobaltOnDark = Color(0xFF0F2138)

    val DustyTangerineDark = Color(0xFFEB9067)
    val DustyTangerineContainerDark = Color(0xFF5E2F1A)
    val DustyTangerineOnDark = Color(0xFF3B1808)

    val DustyCitronDark = Color(0xFFC6CE67)
    val DustyCitronContainerDark = Color(0xFF464B19)
    val DustyCitronOnDark = Color(0xFF252809)

    val DustyVioletDark = Color(0xFFB097D8)
    val DustyBerryDark = Color(0xFFE089AA)
    val DustyJadeDark = Color(0xFF6BC4A3)
    val DustyCrimsonDark = Color(0xFFE3757F)
    val DustyIndigoSlateDark = Color(0xFF8B97CC)
    val BrushedSteelDark = Color(0xFF647694)
}

@Immutable
data class SparkletExtendedColors(
    val seafoam: Color,
    val coral: Color,
    val marigold: Color,
    val periwinkle: Color,
    val rose: Color,
    val sage: Color,
    val terracotta: Color,
    val plum: Color,
    val chromeRim: Color,
    val panelBorder: Color,
    val panelShadow: Color,
    val isDark: Boolean,
)

val LightSparkletExtendedColors = SparkletExtendedColors(
    seafoam = SparkletPalette.DustyCobalt,
    coral = SparkletPalette.DustyTangerine,
    marigold = SparkletPalette.DustyCitron,
    periwinkle = SparkletPalette.DustyViolet,
    rose = SparkletPalette.DustyBerry,
    sage = SparkletPalette.DustyJade,
    terracotta = SparkletPalette.DustyCrimson,
    plum = SparkletPalette.DustyIndigoSlate,
    chromeRim = SparkletPalette.BrushedSteelLight,
    panelBorder = SparkletPalette.ChassisBorderLight,
    panelShadow = SparkletPalette.ChassisShadowLight,
    isDark = false,
)

val DarkSparkletExtendedColors = SparkletExtendedColors(
    seafoam = SparkletPalette.DustyCobaltDark,
    coral = SparkletPalette.DustyTangerineDark,
    marigold = SparkletPalette.DustyCitronDark,
    periwinkle = SparkletPalette.DustyVioletDark,
    rose = SparkletPalette.DustyBerryDark,
    sage = SparkletPalette.DustyJadeDark,
    terracotta = SparkletPalette.DustyCrimsonDark,
    plum = SparkletPalette.DustyIndigoSlateDark,
    chromeRim = SparkletPalette.BrushedSteelDark,
    panelBorder = SparkletPalette.ChassisBorderDark,
    panelShadow = SparkletPalette.ChassisShadowDark,
    isDark = true,
)

val LocalSparkletColors = staticCompositionLocalOf { LightSparkletExtendedColors }

val SparkletLightColorScheme = lightColorScheme(
    primary = SparkletPalette.DustyCobalt,
    onPrimary = SparkletPalette.PorcelainPanel,
    primaryContainer = SparkletPalette.DustyCobaltSoft,
    onPrimaryContainer = SparkletPalette.DeepCobaltInk,
    secondary = SparkletPalette.DustyTangerine,
    onSecondary = SparkletPalette.PorcelainPanel,
    secondaryContainer = SparkletPalette.DustyTangerineSoft,
    onSecondaryContainer = SparkletPalette.DeepTangerineInk,
    tertiary = SparkletPalette.DustyCitron,
    onTertiary = SparkletPalette.MidnightCobaltInk,
    tertiaryContainer = SparkletPalette.DustyCitronSoft,
    onTertiaryContainer = SparkletPalette.DeepCitronInk,
    background = SparkletPalette.BlueprintPearl,
    onBackground = SparkletPalette.MidnightCobaltInk,
    surface = SparkletPalette.BlueprintPearl,
    onSurface = SparkletPalette.MidnightCobaltInk,
    surfaceVariant = SparkletPalette.BrushedAluminum,
    onSurfaceVariant = SparkletPalette.SlateDrafting,
    surfaceContainerLowest = SparkletPalette.PorcelainPanel,
    surfaceContainerLow = SparkletPalette.PorcelainPanel,
    surfaceContainer = SparkletPalette.BrushedAluminum,
    surfaceContainerHigh = SparkletPalette.RecessedDialWell,
    surfaceContainerHighest = SparkletPalette.RecessedDialWell,
    outline = SparkletPalette.AluminumOutline,
    outlineVariant = SparkletPalette.ChassisShadowLight,
    error = SparkletPalette.DustyCrimson,
    onError = SparkletPalette.PorcelainPanel,
)

val SparkletDarkColorScheme = darkColorScheme(
    primary = SparkletPalette.DustyCobaltDark,
    onPrimary = SparkletPalette.DustyCobaltOnDark,
    primaryContainer = SparkletPalette.DustyCobaltContainerDark,
    onPrimaryContainer = SparkletPalette.DustyCobaltSoft,
    secondary = SparkletPalette.DustyTangerineDark,
    onSecondary = SparkletPalette.DustyTangerineOnDark,
    secondaryContainer = SparkletPalette.DustyTangerineContainerDark,
    onSecondaryContainer = SparkletPalette.DustyTangerineSoft,
    tertiary = SparkletPalette.DustyCitronDark,
    onTertiary = SparkletPalette.DustyCitronOnDark,
    tertiaryContainer = SparkletPalette.DustyCitronContainerDark,
    onTertiaryContainer = SparkletPalette.DustyCitronSoft,
    background = SparkletPalette.SputnikIndigo,
    onBackground = SparkletPalette.StarlightIvory,
    surface = SparkletPalette.SputnikIndigo,
    onSurface = SparkletPalette.StarlightIvory,
    surfaceVariant = SparkletPalette.ConsoleBezel,
    onSurfaceVariant = SparkletPalette.LunarSilver,
    surfaceContainerLowest = SparkletPalette.SputnikIndigo,
    surfaceContainerLow = SparkletPalette.AnodizedNavy,
    surfaceContainer = SparkletPalette.ConsoleBezel,
    surfaceContainerHigh = SparkletPalette.PhosphorWell,
    surfaceContainerHighest = SparkletPalette.PhosphorWell,
    outline = SparkletPalette.IndigoOutline,
    outlineVariant = SparkletPalette.ChassisBorderDark,
    error = SparkletPalette.DustyCrimsonDark,
    onError = SparkletPalette.SputnikIndigo,
)
