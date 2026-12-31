// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sparklet.app.R

/**
 * Selectable retro-futuristic display & UI font presets bundled offline in res/font/.
 */
enum class SparkletFontPreset(
    val displayName: String,
    val tagline: String,
) {
    RIGHTEOUS("Righteous", "1950s Space-Age Rounded Display"),
    SPACE_GROTESK("Space Grotesk", "Technical Mid-Century Geometric"),
    SYNE("Syne", "Wide Avant-Garde Atomic Poster"),
    CLASSIC_SANS("Classic Sans", "Clean System Geometric Baseline"),
}

@OptIn(ExperimentalTextApi::class)
private val RighteousDisplayFamily = FontFamily(
    Font(resId = R.font.righteous_regular, weight = FontWeight.Normal),
    Font(resId = R.font.righteous_regular, weight = FontWeight.Bold),
    Font(resId = R.font.righteous_regular, weight = FontWeight.ExtraBold),
    Font(resId = R.font.righteous_regular, weight = FontWeight.Black),
)

@OptIn(ExperimentalTextApi::class)
private val SpaceGroteskFamily = FontFamily(
    Font(
        resId = R.font.space_grotesk_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.space_grotesk_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.space_grotesk_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.space_grotesk_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
    Font(
        resId = R.font.space_grotesk_variable,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

@OptIn(ExperimentalTextApi::class)
private val SyneDisplayFamily = FontFamily(
    Font(
        resId = R.font.syne_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        resId = R.font.syne_variable,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        resId = R.font.syne_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
    Font(
        resId = R.font.syne_variable,
        weight = FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800)),
    ),
)

/**
 * Builds Material 3 Typography for the selected [SparkletFontPreset].
 * Display & headline tiers showcase the chosen retro typeface, while body copy
 * stays crisp and readable across long firmware notes.
 */
fun sparkletTypographyFor(preset: SparkletFontPreset): Typography {
    val displayFamily = when (preset) {
        SparkletFontPreset.RIGHTEOUS -> RighteousDisplayFamily
        SparkletFontPreset.SPACE_GROTESK -> SpaceGroteskFamily
        SparkletFontPreset.SYNE -> SyneDisplayFamily
        SparkletFontPreset.CLASSIC_SANS -> FontFamily.SansSerif
    }
    val bodyFamily = when (preset) {
        SparkletFontPreset.SPACE_GROTESK -> SpaceGroteskFamily
        SparkletFontPreset.RIGHTEOUS, SparkletFontPreset.SYNE -> SpaceGroteskFamily
        SparkletFontPreset.CLASSIC_SANS -> FontFamily.SansSerif
    }
    val displayWeight = when (preset) {
        SparkletFontPreset.RIGHTEOUS -> FontWeight.Normal
        SparkletFontPreset.SYNE -> FontWeight.ExtraBold
        SparkletFontPreset.SPACE_GROTESK -> FontWeight.Bold
        SparkletFontPreset.CLASSIC_SANS -> FontWeight.ExtraBold
    }

    return Typography(
        displayLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = displayWeight,
            fontSize = 36.sp,
            lineHeight = 42.sp,
            letterSpacing = if (preset == SparkletFontPreset.RIGHTEOUS) 0.8.sp else (-0.4).sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = displayWeight,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = if (preset == SparkletFontPreset.RIGHTEOUS) 0.7.sp else 0.2.sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = displayFamily,
            fontWeight = displayWeight,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = if (preset == SparkletFontPreset.RIGHTEOUS) 0.6.sp else 0.2.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = if (preset == SparkletFontPreset.RIGHTEOUS) FontWeight.Normal else FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.3.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = displayFamily,
            fontWeight = if (preset == SparkletFontPreset.RIGHTEOUS) FontWeight.Normal else FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.3.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            letterSpacing = 0.15.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.15.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = displayFamily,
            fontWeight = if (preset == SparkletFontPreset.RIGHTEOUS) FontWeight.Normal else FontWeight.Bold,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            letterSpacing = 1.1.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            letterSpacing = 1.4.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = bodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 1.5.sp,
        ),
    )
}

@Immutable
data class SparkletTelemetryTypography(
    val readoutLarge: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.5.sp,
    ),
    val readoutMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.4.sp,
    ),
    val hexCaption: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.6.sp,
    ),
)

val LocalSparkletTelemetry = staticCompositionLocalOf { SparkletTelemetryTypography() }
val LocalSparkletFontPreset = staticCompositionLocalOf { SparkletFontPreset.RIGHTEOUS }
