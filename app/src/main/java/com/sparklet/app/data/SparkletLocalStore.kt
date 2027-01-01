// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import android.content.Context
import org.json.JSONArray

/**
 * Local persistence for manually added ESP32 firmware resources, cached live catalog
 * snapshots (with HTTP ETag), Mission Log flash history, custom catalog URLs, and
 * retro theme/sound/haptic preferences.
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

    fun loadFlashHistory(): List<FlashHistoryEntry> =
        FlashHistoryCodec.decode(prefs.getString(KEY_FLASH_HISTORY, "") ?: "")

    fun saveFlashHistory(entries: List<FlashHistoryEntry>) {
        prefs.edit()
            .putString(KEY_FLASH_HISTORY, FlashHistoryCodec.encode(entries))
            .apply()
    }

    fun loadCustomCatalogUrls(): List<String> {
        val raw = prefs.getString(KEY_CUSTOM_CATALOG_URLS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) add(arr.getString(i))
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomCatalogUrls(urls: List<String>) {
        val arr = JSONArray()
        urls.distinct().forEach { arr.put(it) }
        prefs.edit().putString(KEY_CUSTOM_CATALOG_URLS, arr.toString()).apply()
    }

    fun loadFontPresetName(): String? = prefs.getString(KEY_FONT_PRESET, null)

    fun saveFontPresetName(name: String) {
        prefs.edit().putString(KEY_FONT_PRESET, name).apply()
    }

    fun isSoundEnabled(): Boolean = prefs.getBoolean(KEY_SOUND_ENABLED, true)

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun isHapticsEnabled(): Boolean = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
    }

    fun loadWebhookUrl(): String = prefs.getString(KEY_WEBHOOK_URL, "") ?: ""

    fun saveWebhookUrl(url: String) {
        prefs.edit().putString(KEY_WEBHOOK_URL, url.trim()).apply()
    }

    fun isWebhookEnabled(): Boolean = prefs.getBoolean(KEY_WEBHOOK_ENABLED, false)

    fun setWebhookEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEBHOOK_ENABLED, enabled).apply()
    }

    fun loadAppUpdateMode(): AppUpdateMode =
        AppUpdateMode.fromPref(prefs.getString(KEY_APP_UPDATE_MODE, null))

    fun saveAppUpdateMode(mode: AppUpdateMode) {
        prefs.edit().putString(KEY_APP_UPDATE_MODE, mode.prefValue).apply()
    }

    fun loadAppUpdateCheckOnStartup(): Boolean =
        prefs.getBoolean(KEY_APP_UPDATE_CHECK_STARTUP, true)

    fun saveAppUpdateCheckOnStartup(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_UPDATE_CHECK_STARTUP, enabled).apply()
    }

    fun loadAppUpdateInterval(): AppUpdateInterval =
        AppUpdateInterval.fromPref(prefs.getString(KEY_APP_UPDATE_INTERVAL, null))

    fun saveAppUpdateInterval(interval: AppUpdateInterval) {
        prefs.edit().putString(KEY_APP_UPDATE_INTERVAL, interval.prefValue).apply()
    }

    fun loadLastUpdateCheckEpochMs(): Long =
        prefs.getLong(KEY_APP_UPDATE_LAST_CHECK_MS, 0L)

    fun saveLastUpdateCheckEpochMs(epochMs: Long) {
        prefs.edit().putLong(KEY_APP_UPDATE_LAST_CHECK_MS, epochMs).apply()
    }

    fun loadSkippedUpdateId(): String = prefs.getString(KEY_SKIPPED_UPDATE_ID, "") ?: ""

    fun saveSkippedUpdateId(id: String) {
        prefs.edit().putString(KEY_SKIPPED_UPDATE_ID, id.trim()).apply()
    }

    fun loadLastInstalledUpdateSha(): String = prefs.getString(KEY_LAST_INSTALLED_UPDATE_SHA, "") ?: ""

    fun saveLastInstalledUpdateSha(sha: String) {
        prefs.edit().putString(KEY_LAST_INSTALLED_UPDATE_SHA, sha.trim()).apply()
    }

    companion object {
        private const val PREFS_NAME = "sparklet_preferences"
        private const val KEY_MANUAL_RESOURCES = "manual_esp32_resources_v1"
        private const val KEY_CACHED_CATALOG_JSON = "cached_live_catalog_json_v1"
        private const val KEY_CATALOG_ETAG = "cached_live_catalog_etag_v1"
        private const val KEY_CATALOG_SYNCED_MS = "cached_live_catalog_synced_ms_v1"
        private const val KEY_FLASH_HISTORY = "mission_log_history_v1"
        private const val KEY_CUSTOM_CATALOG_URLS = "custom_catalog_urls_v1"
        private const val KEY_FONT_PRESET = "selected_font_preset_v1"
        private const val KEY_SOUND_ENABLED = "retro_sound_enabled_v1"
        private const val KEY_HAPTICS_ENABLED = "retro_haptics_enabled_v1"
        private const val KEY_WEBHOOK_URL = "full_webhook_url_v1"
        private const val KEY_WEBHOOK_ENABLED = "full_webhook_enabled_v1"
        private const val KEY_APP_UPDATE_MODE = "app_update_mode_v1"
        private const val KEY_APP_UPDATE_CHECK_STARTUP = "app_update_check_startup_v1"
        private const val KEY_APP_UPDATE_INTERVAL = "app_update_interval_v1"
        private const val KEY_APP_UPDATE_LAST_CHECK_MS = "app_update_last_check_ms_v1"
        private const val KEY_SKIPPED_UPDATE_ID = "app_update_skipped_id_v1"
        private const val KEY_LAST_INSTALLED_UPDATE_SHA = "app_update_last_installed_sha_v1"
    }
}
