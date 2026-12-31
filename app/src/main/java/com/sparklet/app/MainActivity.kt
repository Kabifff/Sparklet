package com.sparklet.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.sparklet.app.data.DefaultCatalogResources
import com.sparklet.app.data.SparkletLocalStore
import com.sparklet.app.ui.showcase.ThemeShowcaseScreen
import com.sparklet.app.ui.theme.SparkletFontPreset
import com.sparklet.app.ui.theme.SparkletTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = SparkletLocalStore(applicationContext)

        setContent {
            val systemDark = isSystemInDarkTheme()
            var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }

            val initialPreset = remember {
                val savedName = store.loadFontPresetName()
                SparkletFontPreset.entries.firstOrNull { it.name == savedName }
                    ?: SparkletFontPreset.RIGHTEOUS
            }
            var fontPreset by remember { mutableStateOf(initialPreset) }

            var manualResources by remember {
                mutableStateOf(store.loadManualResources())
            }
            val combinedResources = remember(manualResources) {
                manualResources + DefaultCatalogResources
            }

            SparkletTheme(
                darkTheme = isDarkTheme,
                fontPreset = fontPreset,
            ) {
                ThemeShowcaseScreen(
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = { isDarkTheme = !isDarkTheme },
                    fontPreset = fontPreset,
                    onSelectFontPreset = { chosen ->
                        fontPreset = chosen
                        store.saveFontPresetName(chosen.name)
                    },
                    resources = combinedResources,
                    onAddManualResource = { newResource ->
                        val updated = listOf(newResource) + manualResources
                        manualResources = updated
                        store.saveManualResources(updated)
                    },
                    onDeleteManualResource = { id ->
                        val updated = manualResources.filterNot { it.id == id }
                        manualResources = updated
                        store.saveManualResources(updated)
                    },
                )
            }
        }
    }
}
