// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import android.content.Context

/**
 * Lightweight local persistence for manually added ESP32 firmware resources,
 * cached live catalog snapshots (with HTTP ETag), and user theme preferences.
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

    fun loadCachedCatalogJson(): String? =
        prefs.getString(KEY_CACHED_CATALOG_JSON, null)?.takeIf { it.isNotBlank() }

    fun loadCatalogEtag(): String? = prefs.getString(KEY_CATALOG_ETAG, null)

    fun loadCatalogSyncedAtMs(): Long = prefs.getLong(KEY_CATALOG_SYNCED_MS, 0L)

    fun saveCachedCatalog(json: String, etag: String?, syncedAtMs: Long) {
        prefs.edit()
            .putString(KEY_CACHED_CATALOG_JSON, json)
            .putString(KEY_CATALOG_ETAG, etag)
            .putLong(KEY_CATALOG_SYNCED_MS, syncedAtMs)
            .apply()
    }

    fun saveCatalogSyncTimestamp(syncedAtMs: Long) {
        prefs.edit().putLong(KEY_CATALOG_SYNCED_MS, syncedAtMs).apply()
    }

    fun loadFontPresetName(): String? = prefs.getString(KEY_FONT_PRESET, null)

    fun saveFontPresetName(name: String) {
        prefs.edit().putString(KEY_FONT_PRESET, name).apply()
    }

    companion object {
        private const val PREFS_NAME = "sparklet_preferences"
        private const val KEY_MANUAL_RESOURCES = "manual_esp32_resources_v1"
        private const val KEY_CACHED_CATALOG_JSON = "cached_live_catalog_json_v1"
        private const val KEY_CATALOG_ETAG = "cached_live_catalog_etag_v1"
        private const val KEY_CATALOG_SYNCED_MS = "cached_live_catalog_synced_ms_v1"
        private const val KEY_FONT_PRESET = "selected_font_preset_v1"
    }
}
