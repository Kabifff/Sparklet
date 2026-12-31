// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Sparklet 1950s Retro-Futuristic Palette ("Atomic Diner & Control Room").
 *
 * Inspired by mid-century Space Age industrial design, Googie architecture,
 * vintage Formica countertops, and faded 1950s sci-fi lithographs —
 * colorful yet intentionally dusty and warm rather than harsh neon.
 */
object SparkletPalette {
    // --- Daylight Diner Surfaces (Light) ---
    val VintageCream = Color(0xFFF4EDE0)
    val WarmAlabaster = Color(0xFFFAF6EC)
    val FadedFormica = Color(0xFFEAE0CC)
    val RecessedParchment = Color(0xFFE1D5BC)
    val EspressoInk = Color(0xFF2B2520)
    val DustyWalnut = Color(0xFF5E544B)
    val WarmOutline = Color(0xFFB5A894)
    val PrintBorderLight = Color(0xFF2E2824)
    val OffsetShadowLight = Color(0xFFCBBFA9)

    // --- Control Room Surfaces (Dark) ---
    val BakeliteSlate = Color(0xFF1C2228)
    val ConsoleCharcoal = Color(0xFF242C34)
    val ElevatedPanel = Color(0xFF2D3640)
    val DialWell = Color(0xFF37424E)
    val PhosphorCream = Color(0xFFEFE7D8)
    val MutedPewter = Color(0xFFAFA79A)
    val SlateOutline = Color(0xFF505A66)
    val PrintBorderDark = Color(0xFF5C6672)
    val OffsetShadowDark = Color(0xFF101419)

    // --- Dusty Signature Pigments (Light) ---
    val DustySeafoam = Color(0xFF4E8C87)       // Primary: '50s Bel Air turquoise, muted
    val DustySeafoamSoft = Color(0xFFCFE1DC)
    val DeepSeafoamInk = Color(0xFF1B3C3A)

    val DustyCoral = Color(0xFFC96853)         // Secondary: retro vermilion push-button
    val DustyCoralSoft = Color(0xFFF0D2C7)
    val DeepCoralInk = Color(0xFF4E2017)

    val DustyMarigold = Color(0xFFC4923B)      // Tertiary: starburst ochre & amber
    val DustyMarigoldSoft = Color(0xFFEFE0B9)
    val DeepMarigoldInk = Color(0xFF463210)

    val DustyPeriwinkle = Color(0xFF6980A6)    // USB-C & telemetry accent
    val DustyRose = Color(0xFFB87886)          // Community & audio/creative firmware tags
    val DustySage = Color(0xFF6D8E6B)          // Verified / Connected pilot lamp
    val DustyTerracotta = Color(0xFFB45946)    // Error / Bootloader warning
    val DustyPlum = Color(0xFF836B8A)          // Partition / Advanced hardware accent
    val BrushedChromeLight = Color(0xFF9E988C)

    // --- Dusty Signature Pigments (Dark) ---
    val DustySeafoamDark = Color(0xFF80BAB4)
    val DustySeafoamContainerDark = Color(0xFF2C5653)
    val DustySeafoamOnDark = Color(0xFF132A28)

    val DustyCoralDark = Color(0xFFDF8A76)
    val DustyCoralContainerDark = Color(0xFF6A3225)
    val DustyCoralOnDark = Color(0xFF3D160D)

    val DustyMarigoldDark = Color(0xFFDFB463)
    val DustyMarigoldContainerDark = Color(0xFF5C451A)
    val DustyMarigoldOnDark = Color(0xFF2D210B)

    val DustyPeriwinkleDark = Color(0xFF8FA8CF)
    val DustyRoseDark = Color(0xFFD498A5)
    val DustySageDark = Color(0xFF93B591)
    val DustyTerracottaDark = Color(0xFFD87A67)
    val DustyPlumDark = Color(0xFFA992B0)
    val BrushedChromeDark = Color(0xFF68727E)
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
    seafoam = SparkletPalette.DustySeafoam,
    coral = SparkletPalette.DustyCoral,
    marigold = SparkletPalette.DustyMarigold,
    periwinkle = SparkletPalette.DustyPeriwinkle,
    rose = SparkletPalette.DustyRose,
    sage = SparkletPalette.DustySage,
    terracotta = SparkletPalette.DustyTerracotta,
    plum = SparkletPalette.DustyPlum,
    chromeRim = SparkletPalette.BrushedChromeLight,
    panelBorder = SparkletPalette.PrintBorderLight,
    panelShadow = SparkletPalette.OffsetShadowLight,
    isDark = false,
)

val DarkSparkletExtendedColors = SparkletExtendedColors(
    seafoam = SparkletPalette.DustySeafoamDark,
    coral = SparkletPalette.DustyCoralDark,
    marigold = SparkletPalette.DustyMarigoldDark,
    periwinkle = SparkletPalette.DustyPeriwinkleDark,
    rose = SparkletPalette.DustyRoseDark,
    sage = SparkletPalette.DustySageDark,
    terracotta = SparkletPalette.DustyTerracottaDark,
    plum = SparkletPalette.DustyPlumDark,
    chromeRim = SparkletPalette.BrushedChromeDark,
    panelBorder = SparkletPalette.PrintBorderDark,
    panelShadow = SparkletPalette.OffsetShadowDark,
    isDark = true,
)

val LocalSparkletColors = staticCompositionLocalOf { LightSparkletExtendedColors }

val SparkletLightColorScheme = lightColorScheme(
    primary = SparkletPalette.DustySeafoam,
    onPrimary = SparkletPalette.WarmAlabaster,
    primaryContainer = SparkletPalette.DustySeafoamSoft,
    onPrimaryContainer = SparkletPalette.DeepSeafoamInk,
    secondary = SparkletPalette.DustyCoral,
    onSecondary = SparkletPalette.WarmAlabaster,
    secondaryContainer = SparkletPalette.DustyCoralSoft,
    onSecondaryContainer = SparkletPalette.DeepCoralInk,
    tertiary = SparkletPalette.DustyMarigold,
    onTertiary = SparkletPalette.EspressoInk,
    tertiaryContainer = SparkletPalette.DustyMarigoldSoft,
    onTertiaryContainer = SparkletPalette.DeepMarigoldInk,
    background = SparkletPalette.VintageCream,
    onBackground = SparkletPalette.EspressoInk,
    surface = SparkletPalette.VintageCream,
    onSurface = SparkletPalette.EspressoInk,
    surfaceVariant = SparkletPalette.FadedFormica,
    onSurfaceVariant = SparkletPalette.DustyWalnut,
    surfaceContainerLowest = SparkletPalette.WarmAlabaster,
    surfaceContainerLow = SparkletPalette.WarmAlabaster,
    surfaceContainer = SparkletPalette.FadedFormica,
    surfaceContainerHigh = SparkletPalette.RecessedParchment,
    surfaceContainerHighest = SparkletPalette.RecessedParchment,
    outline = SparkletPalette.WarmOutline,
    outlineVariant = SparkletPalette.OffsetShadowLight,
    error = SparkletPalette.DustyTerracotta,
    onError = SparkletPalette.WarmAlabaster,
)

val SparkletDarkColorScheme = darkColorScheme(
    primary = SparkletPalette.DustySeafoamDark,
    onPrimary = SparkletPalette.DustySeafoamOnDark,
    primaryContainer = SparkletPalette.DustySeafoamContainerDark,
    onPrimaryContainer = SparkletPalette.DustySeafoamSoft,
    secondary = SparkletPalette.DustyCoralDark,
    onSecondary = SparkletPalette.DustyCoralOnDark,
    secondaryContainer = SparkletPalette.DustyCoralContainerDark,
    onSecondaryContainer = SparkletPalette.DustyCoralSoft,
    tertiary = SparkletPalette.DustyMarigoldDark,
    onTertiary = SparkletPalette.DustyMarigoldOnDark,
    tertiaryContainer = SparkletPalette.DustyMarigoldContainerDark,
    onTertiaryContainer = SparkletPalette.DustyMarigoldSoft,
    background = SparkletPalette.BakeliteSlate,
    onBackground = SparkletPalette.PhosphorCream,
    surface = SparkletPalette.BakeliteSlate,
    onSurface = SparkletPalette.PhosphorCream,
    surfaceVariant = SparkletPalette.ElevatedPanel,
    onSurfaceVariant = SparkletPalette.MutedPewter,
    surfaceContainerLowest = SparkletPalette.BakeliteSlate,
    surfaceContainerLow = SparkletPalette.ConsoleCharcoal,
    surfaceContainer = SparkletPalette.ElevatedPanel,
    surfaceContainerHigh = SparkletPalette.DialWell,
    surfaceContainerHighest = SparkletPalette.DialWell,
    outline = SparkletPalette.SlateOutline,
    outlineVariant = SparkletPalette.PrintBorderDark,
    error = SparkletPalette.DustyTerracottaDark,
    onError = SparkletPalette.BakeliteSlate,
)
