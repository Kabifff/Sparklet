package com.sparklet.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

@Composable
fun SparkletTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) SparkletDarkColorScheme else SparkletLightColorScheme
    val extendedColors = if (darkTheme) DarkSparkletExtendedColors else LightSparkletExtendedColors
    val telemetry = SparkletTelemetryTypography()

    CompositionLocalProvider(
        LocalSparkletColors provides extendedColors,
        LocalSparkletTelemetry provides telemetry,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SparkletTypography,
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
}
