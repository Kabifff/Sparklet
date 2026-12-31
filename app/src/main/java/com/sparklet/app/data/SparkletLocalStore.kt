package com.sparklet.app.data

import android.content.Context

/**
 * Lightweight local persistence for manually added ESP32 firmware resources
 * and user theme preferences.
 */
class SparkletLocalStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadManualResources(): List<Esp32Resource> {
        val raw = prefs.getString(KEY_MANUAL_RESOURCES, "") ?: ""
        return Esp32ResourceCodec.decodeList(raw)
    }

    fun saveManualResources(resources: List<Esp32Resource>) {
        prefs.edit()
            .putString(KEY_MANUAL_RESOURCES, Esp32ResourceCodec.encodeList(resources))
            .apply()
    }

    fun loadFontPresetName(): String? = prefs.getString(KEY_FONT_PRESET, null)

    fun saveFontPresetName(name: String) {
        prefs.edit().putString(KEY_FONT_PRESET, name).apply()
    }

    companion object {
        private const val PREFS_NAME = "sparklet_preferences"
        private const val KEY_MANUAL_RESOURCES = "manual_esp32_resources_v1"
        private const val KEY_FONT_PRESET = "selected_font_preset_v1"
    }
}
