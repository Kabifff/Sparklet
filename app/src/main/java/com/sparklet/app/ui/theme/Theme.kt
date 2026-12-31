// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember

@Composable
fun SparkletTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    fontPreset: SparkletFontPreset = SparkletFontPreset.RIGHTEOUS,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) SparkletDarkColorScheme else SparkletLightColorScheme
    val extendedColors = if (darkTheme) DarkSparkletExtendedColors else LightSparkletExtendedColors
    val typography = remember(fontPreset) { sparkletTypographyFor(fontPreset) }
    val telemetry = remember { SparkletTelemetryTypography() }

    CompositionLocalProvider(
        LocalSparkletColors provides extendedColors,
        LocalSparkletTelemetry provides telemetry,
        LocalSparkletFontPreset provides fontPreset,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = SparkletShapes,
            content = content,
        )
    }
}

object SparkletTheme {
    val colors: SparkletExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSparkletColors.current

    val telemetry: SparkletTelemetryTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalSparkletTelemetry.current

    val fontPreset: SparkletFontPreset
        @Composable
        @ReadOnlyComposable
        get() = LocalSparkletFontPreset.current
}
