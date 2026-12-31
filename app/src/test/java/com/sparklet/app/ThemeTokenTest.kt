// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import com.sparklet.app.ui.theme.DarkSparkletExtendedColors
import com.sparklet.app.ui.theme.LightSparkletExtendedColors
import com.sparklet.app.ui.theme.SparkletDarkColorScheme
import com.sparklet.app.ui.theme.SparkletLightColorScheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTokenTest {
    @Test
    fun lightAndDarkExtendedPalettesMatchModeFlags() {
        assertFalse(LightSparkletExtendedColors.isDark)
        assertTrue(DarkSparkletExtendedColors.isDark)
    }

    @Test
    fun lightAndDarkColorSchemesHaveDistinctSurfacesAndAccents() {
        assertNotEquals(SparkletLightColorScheme.background, SparkletDarkColorScheme.background)
        assertNotEquals(SparkletLightColorScheme.primary, SparkletDarkColorScheme.primary)
        assertNotEquals(SparkletLightColorScheme.secondary, SparkletDarkColorScheme.secondary)
        assertNotEquals(SparkletLightColorScheme.tertiary, SparkletDarkColorScheme.tertiary)
    }
}
