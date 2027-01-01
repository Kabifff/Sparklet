// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import android.content.Context
import android.net.Uri
import android.os.Build
import com.sparklet.app.data.AppReleaseInfo
import com.sparklet.app.data.AppUpdateEvaluator
import com.sparklet.app.data.AppUpdateInterval
import com.sparklet.app.data.AppUpdateManager
import com.sparklet.app.data.AppUpdateMode
import com.sparklet.app.data.CatalogRepository
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.FlashHistoryEntry
import com.sparklet.app.data.ProfileShareCodec
import com.sparklet.app.data.SparkletLocalStore
import com.sparklet.app.flasher.BatchBoardRecord
import com.sparklet.app.flasher.BatchFlashState
import com.sparklet.app.flasher.BoardFlashSettings
import com.sparklet.app.flasher.EspBinaryAnalyzer
import com.sparklet.app.flasher.EspBinaryInfo
import com.sparklet.app.flasher.EspChipInfo
import com.sparklet.app.flasher.EspFilesystemExtractor
import com.sparklet.app.flasher.EspImageHeaderPatcher
import com.sparklet.app.flasher.EspPartitionEntry
import com.sparklet.app.flasher.EspPartitionTable
import com.sparklet.app.flasher.EspProtocol
import com.sparklet.app.flasher.EspRamStub
import com.sparklet.app.flasher.EspStubParser
import com.sparklet.app.flasher.EspToolFlasher
import com.sparklet.app.flasher.FilesystemInspectionReport
import com.sparklet.app.flasher.FlashProgress
import com.sparklet.app.flasher.FlashSegmentImage
import com.sparklet.app.flasher.FlashStage
import com.sparklet.app.flasher.ImprovSerialProvisioner
import com.sparklet.app.flasher.MergedBinaryBuilder
import com.sparklet.app.ota.DiscoveredOtaDevice
import com.sparklet.app.ota.OtaMdnsDiscovery
import com.sparklet.app.ota.OtaProtocolType
import com.sparklet.app.ota.WiFiOtaClient
import com.sparklet.app.ui.feedback.RetroFeedbackEngine
import com.sparklet.app.ui.main.SerialLogFormatter
import com.sparklet.app.ui.main.SerialPlotterParser
import com.sparklet.app.ui.theme.SparkletFontPreset
import com.sparklet.app.usb.AndroidUsbSerialTransport
import com.sparklet.app.usb.ConnectedUsbBoard
import com.sparklet.app.usb.UsbDiagnosticDevice
import com.sparklet.app.usb.UsbEsp32Manager
import com.sparklet.app.util.SupportBundleBuilder
import com.sparklet.app.util.TelemetryLogSummary
import com.sparklet.app.util.TelemetryMapExporter
import com.sparklet.app.util.WebhookNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SparkletUiState(
    val editionBadge: String = BuildConfig.EDITION_BADGE,
    val isFullEdition: Boolean = BuildConfig.IS_FULL_EDITION,
    val webhooksSupported: Boolean = BuildConfig.ENABLE_WEBHOOKS,
    val selfUpdateInstallSupported: Boolean = BuildConfig.ENABLE_SELF_UPDATE_INSTALL,
    val appUpdateMode: AppUpdateMode = AppUpdateMode.MANUAL,
    val appUpdateCheckOnStartup: Boolean = true,
    val appUpdateInterval: AppUpdateInterval = AppUpdateInterval.EVERY_24_HOURS,
    val isCheckingAppUpdate: Boolean = false,
    val isDownloadingAppUpdate: Boolean = false,
    val appUpdateDownloadFraction: Float = 0f,
    val appUpdateStatus: String = "",
    val appUpdateAvailable: Boolean = false,
    val latestAppRelease: AppReleaseInfo? = null,
    val pendingApkInstallPath: String? = null,
    val fontPreset: SparkletFontPreset = SparkletFontPreset.RIGHTEOUS,
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val connectedBoards: List<ConnectedUsbBoard> = emptyList(),
    val selectedBoardId: Int? = null,
    val detectedChip: Esp32ChipFamily? = null,
    val chipInfo: EspChipInfo? = null,
    val partitionTable: EspPartitionTable? = null,
    val boardFlashSettings: BoardFlashSettings = BoardFlashSettings(),
    val batchState: BatchFlashState = BatchFlashState(),
    val usbDiagnostics: List<UsbDiagnosticDevice> = emptyList(),
    val telemetrySummary: TelemetryLogSummary? = null,
    val filesystemReport: FilesystemInspectionReport? = null,
    val isInspectingFs: Boolean = false,
    val isExportingSd: Boolean = false,
    val webhookUrl: String = "",
    val webhookEnabled: Boolean = false,
    val targetBaudRate: Int = 460800,
    val monitorBaudRate: Int = 115200,
    val manualBootMode: Boolean = false,
    val eraseNvsBeforeFlash: Boolean = false,
    val verifyMd5AfterFlash: Boolean = true,
    val loadedRamStubLabel: String? = null,
    val inspectedBinaryTitle: String? = null,
    val inspectedBinaryInfo: EspBinaryInfo? = null,
    val isInspectingBinary: Boolean = false,
    val discoveredOtaDevices: List<DiscoveredOtaDevice> = emptyList(),
    val isScanningMdns: Boolean = false,
    val catalogResources: List<Esp32Resource> = emptyList(),
    val manualResources: List<Esp32Resource> = emptyList(),
    val pinnedFieldKitIds: Set<String> = emptySet(),
    val pinningResourceId: String? = null,
    val fieldKitBytes: Long = 0L,
    val selectedResourceId: String = "",
    val isSyncingCatalog: Boolean = false,
    val isImportingManifest: Boolean = false,
    val catalogStatus: String = "Initializing catalog...",
    val catalogGeneratedAt: String = "",
    val flashProgress: FlashProgress = FlashProgress(
        stage = FlashStage.IDLE,
        fraction = 0f,
        message = "Ready to flash over USB-C or Wi-Fi OTA",
    ),
    val isFlashing: Boolean = false,
    val isMonitoringSerial: Boolean = false,
    val serialLines: List<String> = emptyList(),
    val plotterChannels: Map<String, List<Float>> = emptyMap(),
    val flashHistory: List<FlashHistoryEntry> = emptyList(),
) {
    val allResources: List<Esp32Resource>
        get() = manualResources + catalogResources

    val selectedBoard: ConnectedUsbBoard?
        get() = connectedBoards.firstOrNull { it.deviceId == selectedBoardId }
            ?: connectedBoards.firstOrNull()

    val selectedResource: Esp32Resource?
        get() = allResources.firstOrNull { it.id == selectedResourceId }
            ?: allResources.firstOrNull()
}

/**
 * Coordinates Android USB-C host state, live firmware database syncing, Field Kit cache,
 * ESP Web Tools manifest imports, multi-part ESP32 SLIP flashing with Board Settings overrides,
 * Batch Flashing Mode, Merged SD `.bin` export, USB/Driver Diagnostics & Redacted Support Bundles,
 * Visual Partition Table inspection, SPIFFS/LittleFS/NVS extractor, .bin Binary Analyzer,
 * Telemetry KML/GeoJSON exporter, Wireless Wi-Fi OTA, Improv Wi-Fi, CRT Oscilloscope,
 * QR Profile Sharing, and optional Full-Edition Webhooks.
 */
class SparkletController(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val store = SparkletLocalStore(appContext)
    private val catalogRepo = CatalogRepository(appContext, store)
    private val updateManager = AppUpdateManager(appContext)
    private val usbManager = UsbEsp32Manager(appContext, onLog = ::appendLog)
    private val mdnsDiscovery = OtaMdnsDiscovery(appContext, onLog = ::appendLog)

    val feedbackEngine = RetroFeedbackEngine(
        context = appContext,
        soundEnabled = store.isSoundEnabled(),
        hapticsEnabled = store.isHapticsEnabled(),
    )

    private val _uiState = MutableStateFlow(SparkletUiState())
    val uiState: StateFlow<SparkletUiState> = _uiState.asStateFlow()

    private var flashJob: Job? = null
    private var monitorJob: Job? = null
    private var updateJob: Job? = null
    private var updateHeartbeatJob: Job? = null
    private var loadedRamStub: EspRamStub? = null
    private var lastAutoBatchBoardId: Int? = null
    private var hasRunStartupUpdateCheck: Boolean = false

    @Volatile
    private var activeMonitorTransport: AndroidUsbSerialTransport? = null

    init {
        val savedPreset = store.loadFontPresetName()
            ?.let { saved -> SparkletFontPreset.entries.firstOrNull { it.name == saved } }
            ?: SparkletFontPreset.RIGHTEOUS
        val manual = store.loadManualResources()
        val initialCatalog = catalogRepo.loadInitialCatalog()
        val editionCatalog = filterForCurrentEdition(initialCatalog.entries)
        val all = manual + editionCatalog
        val firstId = all.firstOrNull()?.id.orEmpty()
        val history = store.loadFlashHistory()

        val savedUpdateMode = store.loadAppUpdateMode().let { m ->
            if (!BuildConfig.ENABLE_SELF_UPDATE_INSTALL && m == AppUpdateMode.AUTO_DOWNLOAD_INSTALL) {
                AppUpdateMode.AUTO_CHECK
            } else {
                m
            }
        }
        val savedCheckOnStartup = store.loadAppUpdateCheckOnStartup()
        val savedUpdateInterval = store.loadAppUpdateInterval()

        _uiState.value = SparkletUiState(
            appUpdateMode = savedUpdateMode,
            appUpdateCheckOnStartup = savedCheckOnStartup,
            appUpdateInterval = savedUpdateInterval,
            fontPreset = savedPreset,
            soundEnabled = store.isSoundEnabled(),
            hapticsEnabled = store.isHapticsEnabled(),
            webhookUrl = if (BuildConfig.ENABLE_WEBHOOKS) store.loadWebhookUrl() else "",
            webhookEnabled = BuildConfig.ENABLE_WEBHOOKS && store.isWebhookEnabled(),
            catalogResources = editionCatalog,
            manualResources = manual,
            pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(all),
            fieldKitBytes = catalogRepo.offlineCache.totalBytes(),
            selectedResourceId = firstId,
            catalogStatus = initialCatalog.statusNote,
            catalogGeneratedAt = initialCatalog.generatedAt,
            flashHistory = history,
        )

        appendLog("Sparklet v${BuildConfig.VERSION_NAME} (${BuildConfig.EDITION_BADGE}) Flasher & Lab ready ★")

        scope.launch {
            usbManager.connectedBoards.collect { boards ->
                val previousIds = _uiState.value.connectedBoards.map { it.deviceId }.toSet()
                val newlyReadyBoard = boards.firstOrNull { it.deviceId !in previousIds && it.hasPermission }
                if (boards.isEmpty()) lastAutoBatchBoardId = null

                _uiState.update { state ->
                    val keptId = boards.firstOrNull { it.deviceId == state.selectedBoardId }?.deviceId
                        ?: boards.firstOrNull()?.deviceId
                    val cleared = boards.isEmpty()
                    state.copy(
                        connectedBoards = boards,
                        selectedBoardId = keptId,
                        detectedChip = if (cleared) null else state.detectedChip,
                        chipInfo = if (cleared) null else state.chipInfo,
                        partitionTable = if (cleared) null else state.partitionTable,
                    )
                }

                val batch = _uiState.value.batchState
                if (newlyReadyBoard != null &&
                    batch.enabled &&
                    batch.autoFlashOnAttach &&
                    !batch.isComplete &&
                    !_uiState.value.isFlashing &&
                    lastAutoBatchBoardId != newlyReadyBoard.deviceId
                ) {
                    lastAutoBatchBoardId = newlyReadyBoard.deviceId
                    appendLog("Batch Mode: new board attached (${newlyReadyBoard.displayName}) — auto-starting flash...")
                    flashSelectedFirmware()
                }
            }
        }
        scope.launch {
            mdnsDiscovery.devices.collect { devs ->
                _uiState.update { it.copy(discoveredOtaDevices = devs) }
            }
        }
        scope.launch {
            mdnsDiscovery.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanningMdns = scanning) }
            }
        }
    }

    private fun filterForCurrentEdition(entries: List<Esp32Resource>): List<Esp32Resource> {
        if (BuildConfig.ENABLE_EXTENDED_CATALOG) return entries
        return entries.filter { !it.editionTier.equals("full", ignoreCase = true) }
    }

    fun start() {
        usbManager.startListening()
        syncCatalog(forceRefresh = false)
        val isStartup = !hasRunStartupUpdateCheck
        hasRunStartupUpdateCheck = true
        maybeRunScheduledUpdateCheck(isStartup = isStartup)
        startUpdateHeartbeat()
    }

    fun stop() {
        updateHeartbeatJob?.cancel()
        updateHeartbeatJob = null
        stopSerialMonitor()
        mdnsDiscovery.stopScan()
        usbManager.stopListening()
    }

    fun destroy() {
        updateHeartbeatJob?.cancel()
        updateJob?.cancel()
        cancelFlash()
        stop()
        scope.cancel()
    }

    private fun startUpdateHeartbeat() {
        updateHeartbeatJob?.cancel()
        updateHeartbeatJob = scope.launch {
            while (isActive) {
                delay(15L * 60_000L)
                maybeRunScheduledUpdateCheck(isStartup = false)
            }
        }
    }

    private fun maybeRunScheduledUpdateCheck(isStartup: Boolean) {
        val st = _uiState.value
        val due = AppUpdateEvaluator.shouldRunScheduledCheck(
            mode = st.appUpdateMode,
            checkOnStartup = st.appUpdateCheckOnStartup,
            interval = st.appUpdateInterval,
            lastCheckEpochMs = store.loadLastUpdateCheckEpochMs(),
            nowEpochMs = System.currentTimeMillis(),
            isStartup = isStartup,
        )
        if (due) {
            checkForAppUpdates(interactive = false)
        }
    }

    fun setAppUpdateMode(mode: AppUpdateMode) {
        val effective = if (!BuildConfig.ENABLE_SELF_UPDATE_INSTALL && mode == AppUpdateMode.AUTO_DOWNLOAD_INSTALL) {
            AppUpdateMode.AUTO_CHECK
        } else {
            mode
        }
        store.saveAppUpdateMode(effective)
        _uiState.update { it.copy(appUpdateMode = effective) }
        appendLog("App update preference: ${effective.label}")
        if (effective != AppUpdateMode.MANUAL && _uiState.value.latestAppRelease == null) {
            maybeRunScheduledUpdateCheck(isStartup = true)
        } else if (effective == AppUpdateMode.AUTO_DOWNLOAD_INSTALL &&
            BuildConfig.ENABLE_SELF_UPDATE_INSTALL &&
            _uiState.value.appUpdateAvailable &&
            !_uiState.value.isFlashing
        ) {
            downloadAndInstallAppUpdate()
        }
    }

    fun setAppUpdateCheckOnStartup(enabled: Boolean) {
        store.saveAppUpdateCheckOnStartup(enabled)
        _uiState.update { it.copy(appUpdateCheckOnStartup = enabled) }
        appendLog("App update check on startup: ${if (enabled) "ON" else "OFF"}")
    }

    fun setAppUpdateInterval(interval: AppUpdateInterval) {
        store.saveAppUpdateInterval(interval)
        _uiState.update { it.copy(appUpdateInterval = interval) }
        appendLog("App update check interval: ${interval.label}")
    }

    fun checkForAppUpdates(interactive: Boolean = true) {
        if (updateJob?.isActive == true) return
        updateJob = scope.launch {
            _uiState.update {
                it.copy(
                    isCheckingAppUpdate = true,
                    appUpdateStatus = if (interactive) "Checking GitHub Releases…" else it.appUpdateStatus,
                )
            }
            runCatching {
                updateManager.checkForUpdates(
                    isFullEdition = BuildConfig.IS_FULL_EDITION,
                    currentVersion = BuildConfig.VERSION_NAME,
                    currentCommit = BuildConfig.BUILD_COMMIT,
                    builtAtUtc = BuildConfig.BUILD_TIMESTAMP_UTC,
                    skippedId = store.loadSkippedUpdateId(),
                    lastInstalledSha = store.loadLastInstalledUpdateSha(),
                )
            }.onSuccess { result ->
                store.saveLastUpdateCheckEpochMs(System.currentTimeMillis())
                _uiState.update {
                    it.copy(
                        isCheckingAppUpdate = false,
                        appUpdateAvailable = result.updateAvailable && (interactive || !result.skipped),
                        latestAppRelease = result.release,
                        appUpdateStatus = result.summary,
                    )
                }
                if (result.updateAvailable) {
                    appendLog("App update: ${result.summary}")
                    val rel = result.release
                    if (!interactive &&
                        !result.skipped &&
                        rel != null &&
                        _uiState.value.appUpdateMode == AppUpdateMode.AUTO_DOWNLOAD_INSTALL &&
                        BuildConfig.ENABLE_SELF_UPDATE_INSTALL &&
                        !_uiState.value.isFlashing
                    ) {
                        performApkDownloadAndInstall(rel)
                    }
                } else if (interactive) {
                    appendLog("App update: ${result.summary}")
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCheckingAppUpdate = false,
                        appUpdateStatus = if (interactive) "Update check failed: ${err.message}" else it.appUpdateStatus,
                    )
                }
                if (interactive) {
                    appendLog("App update check failed: ${err.message}")
                }
            }
        }
    }

    fun downloadAndInstallAppUpdate() {
        if (!BuildConfig.ENABLE_SELF_UPDATE_INSTALL) return
        val release = _uiState.value.latestAppRelease ?: return
        if (updateJob?.isActive == true) return
        updateJob = scope.launch {
            performApkDownloadAndInstall(release)
        }
    }

    private suspend fun performApkDownloadAndInstall(release: AppReleaseInfo) {
        _uiState.update {
            it.copy(
                isDownloadingAppUpdate = true,
                appUpdateDownloadFraction = 0f,
                appUpdateStatus = "Downloading ${release.assetName}…",
            )
        }
        runCatching {
            updateManager.downloadAndVerifyApk(release) { frac ->
                _uiState.update { it.copy(appUpdateDownloadFraction = frac) }
            }
        }.onSuccess { apkFile ->
            if (release.sha256.isNotBlank()) {
                store.saveLastInstalledUpdateSha(release.sha256)
            }
            store.saveSkippedUpdateId("")
            _uiState.update {
                it.copy(
                    isDownloadingAppUpdate = false,
                    appUpdateDownloadFraction = 1f,
                    appUpdateStatus = "Verified ${release.assetName} (SHA-256 OK) — launching installer…",
                    pendingApkInstallPath = apkFile.absolutePath,
                )
            }
            appendLog("Verified ${release.assetName} — opening Android package installer ★")
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isDownloadingAppUpdate = false,
                    appUpdateStatus = "Download failed: ${err.message}",
                )
            }
            appendLog("Update download failed: ${err.message}")
        }
    }

    fun skipLatestAppUpdate() {
        val release = _uiState.value.latestAppRelease ?: return
        val id = release.sha256.ifBlank { release.commitSha.ifBlank { release.tagName } }
        store.saveSkippedUpdateId(id)
        _uiState.update {
            it.copy(
                appUpdateAvailable = false,
                appUpdateStatus = "Skipped ${release.releaseName} — tap Check Now anytime to install.",
            )
        }
    }

    fun consumePendingApkInstall() {
        _uiState.update { it.copy(pendingApkInstallPath = null) }
    }

    fun buildInstallApkIntent(path: String) = updateManager.buildInstallApkIntent(File(path))

    fun selectFontPreset(preset: SparkletFontPreset) {
        _uiState.update { it.copy(fontPreset = preset) }
        store.saveFontPresetName(preset.name)
    }

    fun setSoundEnabled(enabled: Boolean) {
        feedbackEngine.soundEnabled = enabled
        store.setSoundEnabled(enabled)
        _uiState.update { it.copy(soundEnabled = enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        feedbackEngine.hapticsEnabled = enabled
        store.setHapticsEnabled(enabled)
        _uiState.update { it.copy(hapticsEnabled = enabled) }
    }

    fun setManualBootMode(enabled: Boolean) {
        _uiState.update { it.copy(manualBootMode = enabled) }
        appendLog(
            if (enabled) "Manual Boot Mode ON (DTR/RTS auto-reset disabled)."
            else "Auto-Reset Boot Mode ON (DTR/RTS automatic).",
        )
    }

    fun setEraseNvsBeforeFlash(enabled: Boolean) {
        _uiState.update { it.copy(eraseNvsBeforeFlash = enabled) }
    }

    fun setVerifyMd5AfterFlash(enabled: Boolean) {
        _uiState.update { it.copy(verifyMd5AfterFlash = enabled) }
    }

    fun scanUsbDevices() {
        val found = usbManager.scanDevices()
        appendLog(
            if (found.isEmpty()) {
                "USB-C scan complete: no ESP32 serial bridges attached."
            } else {
                "USB-C scan found ${found.size} board(s): ${found.joinToString { it.displayName }}"
            },
        )
    }

    fun selectBoard(deviceId: Int) {
        _uiState.update {
            it.copy(selectedBoardId = deviceId, detectedChip = null, chipInfo = null, partitionTable = null)
        }
    }

    fun requestUsbPermission(board: ConnectedUsbBoard) {
        usbManager.requestPermission(board)
    }

    fun selectBaudRate(baudRate: Int) {
        _uiState.update {
            it.copy(
                targetBaudRate = baudRate,
                boardFlashSettings = it.boardFlashSettings.copy(baudRate = baudRate),
            )
        }
    }

    fun updateBoardFlashSettings(settings: BoardFlashSettings) {
        _uiState.update {
            it.copy(
                boardFlashSettings = settings,
                targetBaudRate = settings.baudRate,
            )
        }
        appendLog("Board settings updated: ${settings.summaryLine()}")
    }

    fun updateBatchConfig(enabled: Boolean, targetQuantity: Int, autoFlashOnAttach: Boolean) {
        val safeQty = targetQuantity.coerceIn(1, 500)
        _uiState.update {
            it.copy(
                batchState = it.batchState.copy(
                    enabled = enabled,
                    targetQuantity = safeQty,
                    autoFlashOnAttach = autoFlashOnAttach,
                ),
            )
        }
        appendLog(
            if (enabled) "Batch Flashing Mode ON (target: $safeQty boards, auto-attach: $autoFlashOnAttach)."
            else "Batch Flashing Mode OFF.",
        )
    }

    fun resetBatchSession() {
        _uiState.update { it.copy(batchState = it.batchState.copy(records = emptyList())) }
        appendLog("Reset Batch Flashing counter to 0/${_uiState.value.batchState.targetQuantity}.")
    }

    fun exportBatchCsvToUri(uri: Uri) {
        val csv = _uiState.value.batchState.toCsvManifest()
        scope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(csv) }
                    ?: throw IllegalStateException("Could not open CSV export stream.")
                appendLog("Exported Batch Flashing MAC manifest CSV ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting batch CSV: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    /**
     * Downloads/loads the selected profile (single-image or multi-part), applies optional
     * Board Flash Settings overrides, stitches multi-part segments into one `0xFF`-padded
     * merged `.bin`, and saves it to Android storage / microSD card.
     */
    fun exportSelectedForSdToUri(uri: Uri) {
        val resource = _uiState.value.selectedResource ?: run {
            appendLog("Select a firmware image before exporting for SD card.")
            return
        }
        if (_uiState.value.isExportingSd) return
        val settings = _uiState.value.boardFlashSettings
        _uiState.update { it.copy(isExportingSd = true) }
        appendLog("Preparing '${resource.name}' for SD card export...")

        scope.launch(Dispatchers.IO) {
            runCatching {
                val segments = resource.resolvedSegments()
                val loaded = segments.mapIndexed { idx, seg ->
                    val raw = catalogRepo.loadSegmentBytes(
                        segment = seg,
                        resourceIdForCache = resource.id,
                        partIndexForCache = idx,
                    )
                    val patched = if (settings.hasHeaderOverrides) {
                        EspImageHeaderPatcher.applyOverrides(raw, seg.flashOffsetInt(), settings)
                    } else {
                        raw
                    }
                    FlashSegmentImage(seg.label, seg.flashOffsetInt(), patched)
                }
                val merged = MergedBinaryBuilder.mergeForSd(loaded)
                appContext.contentResolver.openOutputStream(uri)?.use { it.write(merged) }
                    ?: throw IllegalStateException("Could not open destination .bin file.")
                merged.size
            }.onSuccess { sizeBytes ->
                _uiState.update { it.copy(isExportingSd = false) }
                appendLog("Saved SD-ready binary (${sizeBytes / 1024} KB) for '${resource.name}' ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                _uiState.update { it.copy(isExportingSd = false) }
                appendLog("ERROR exporting SD binary: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun refreshUsbDiagnostics() {
        val devices = usbManager.inspectUsbDiagnostics()
        _uiState.update { it.copy(usbDiagnostics = devices) }
        appendLog("USB/Driver Diagnostics: scanned ${devices.size} raw USB device(s).")
    }

    fun buildSupportBundleText(redactSensitiveIds: Boolean, includeFullLogs: Boolean): String {
        val state = _uiState.value
        val devices = usbManager.inspectUsbDiagnostics()
        _uiState.update { it.copy(usbDiagnostics = devices) }
        val androidInfo = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) • ${Build.MANUFACTURER} ${Build.MODEL}"
        return SupportBundleBuilder.buildSupportBundle(
            appVersion = BuildConfig.VERSION_NAME,
            editionBadge = state.editionBadge,
            androidInfo = androidInfo,
            usbDevices = devices,
            probedChip = state.chipInfo,
            boardSettings = state.boardFlashSettings,
            manualBootMode = state.manualBootMode,
            recentLogs = state.serialLines,
            missionHistory = state.flashHistory,
            redactSensitiveIds = redactSensitiveIds,
            includeFullLogs = includeFullLogs,
        )
    }

    fun exportSupportBundleToUri(uri: Uri, redactSensitiveIds: Boolean, includeFullLogs: Boolean) {
        val bundle = buildSupportBundleText(redactSensitiveIds, includeFullLogs)
        scope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(bundle) }
                    ?: throw IllegalStateException("Could not write support bundle.")
                appendLog("Exported Sparklet Support Bundle (redact=$redactSensitiveIds) ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting support bundle: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun analyzeCurrentSerialTelemetry() {
        val raw = _uiState.value.serialLines.joinToString("\n")
        val summary = TelemetryMapExporter.parseText(raw)
        _uiState.update { it.copy(telemetrySummary = summary) }
        appendLog("Telemetry analysis (UART buffer): ${summary.summaryLine()}")
    }

    fun importTelemetryLogFromUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Unable to read telemetry CSV/NMEA file.")
                TelemetryMapExporter.parseText(text)
            }.onSuccess { summary ->
                _uiState.update { it.copy(telemetrySummary = summary) }
                appendLog("Parsed telemetry log: ${summary.summaryLine()} ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR parsing telemetry log: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun exportTelemetryKmlToUri(uri: Uri) {
        val summary = _uiState.value.telemetrySummary ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val kml = TelemetryMapExporter.toKml(summary)
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(kml) }
                    ?: throw IllegalStateException("Unable to write KML file.")
                appendLog("Exported ${summary.points.size} geo point(s) to KML ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting KML: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun exportTelemetryGeoJsonToUri(uri: Uri) {
        val summary = _uiState.value.telemetrySummary ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val geoJson = TelemetryMapExporter.toGeoJson(summary)
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(geoJson) }
                    ?: throw IllegalStateException("Unable to write GeoJSON file.")
                appendLog("Exported ${summary.points.size} geo point(s) to GeoJSON ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting GeoJSON: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun dismissTelemetrySummary() {
        _uiState.update { it.copy(telemetrySummary = null) }
    }

    fun inspectFilesystemFromUri(uri: Uri) {
        if (_uiState.value.isInspectingFs) return
        _uiState.update { it.copy(isInspectingFs = true) }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to read partition dump.")
                EspFilesystemExtractor.inspect(bytes)
            }.onSuccess { report ->
                _uiState.update { it.copy(isInspectingFs = false, filesystemReport = report) }
                appendLog("FS Extractor: ${report.summary} ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingFs = false) }
                appendLog("ERROR inspecting filesystem dump: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun inspectLivePartitionFilesystem(entry: EspPartitionEntry) {
        val board = requireReadyBoard("inspect partition filesystem") ?: return
        if (_uiState.value.isFlashing || _uiState.value.isInspectingFs) return
        stopSerialMonitor()
        val manualBoot = _uiState.value.manualBootMode
        val readCap = entry.size.coerceAtMost(256 * 1024)

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFlashing = true, isInspectingFs = true) }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val (info, bytes) = flasher.readFlashRegion(
                        startOffset = entry.offset,
                        sizeBytes = readCap,
                        manualBootMode = manualBoot,
                        onProgress = { progress ->
                            _uiState.update { it.copy(flashProgress = progress) }
                        },
                    )
                    val report = EspFilesystemExtractor.inspect(bytes)
                    _uiState.update {
                        it.copy(
                            isFlashing = false,
                            isInspectingFs = false,
                            chipInfo = info,
                            detectedChip = info.chipFamily,
                            filesystemReport = report,
                        )
                    }
                    appendLog("Live FS inspect '${entry.label}': ${report.summary} ★")
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isFlashing = false, isInspectingFs = false) }
            } catch (t: Throwable) {
                appendLog("ERROR inspecting live partition '${entry.label}': ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        isInspectingFs = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "FS inspect failed"),
                    )
                }
            }
        }
    }

    fun dismissFilesystemReport() {
        _uiState.update { it.copy(filesystemReport = null) }
    }

    fun saveWebhookSettings(url: String, enabled: Boolean) {
        if (!BuildConfig.ENABLE_WEBHOOKS) return
        val cleanUrl = url.trim()
        store.saveWebhookUrl(cleanUrl)
        store.setWebhookEnabled(enabled)
        _uiState.update { it.copy(webhookUrl = cleanUrl, webhookEnabled = enabled) }
        appendLog(
            if (enabled && cleanUrl.isNotBlank()) "Webhook alerts enabled (${WebhookNotifier.detectFormat(cleanUrl).label})."
            else "Webhook alerts disabled.",
        )
    }

    fun sendTestWebhook() {
        if (!BuildConfig.ENABLE_WEBHOOKS) return
        val url = _uiState.value.webhookUrl
        if (url.isBlank()) {
            appendLog("Enter a webhook URL first before sending a test ping.")
            return
        }
        scope.launch {
            runCatching {
                WebhookNotifier.send(
                    webhookUrl = url,
                    title = "Sparklet Full Test Ping",
                    message = "Connected from Sparklet v${BuildConfig.VERSION_NAME} (${BuildConfig.EDITION_BADGE}) ★",
                    chipLabel = _uiState.value.detectedChip?.label ?: "ESP32",
                    success = true,
                )
            }.onSuccess { code ->
                appendLog("Webhook test ping delivered (HTTP $code) ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR sending test webhook: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    private fun fireWebhookIfEnabled(title: String, message: String, chipLabel: String, success: Boolean) {
        if (!BuildConfig.ENABLE_WEBHOOKS) return
        val state = _uiState.value
        if (!state.webhookEnabled || state.webhookUrl.isBlank()) return
        scope.launch {
            runCatching {
                WebhookNotifier.send(state.webhookUrl, title, message, chipLabel, success)
            }.onSuccess { code ->
                appendLog("Webhook notified (HTTP $code) ★")
            }.onFailure { err ->
                appendLog("WARN webhook delivery failed: ${err.message}")
            }
        }
    }

    fun selectMonitorBaudRate(baudRate: Int) {
        val wasRunning = _uiState.value.isMonitoringSerial
        _uiState.update { it.copy(monitorBaudRate = baudRate) }
        if (wasRunning) {
            stopSerialMonitor()
            startSerialMonitor()
        }
    }

    fun selectResource(resourceId: String) {
        _uiState.update { it.copy(selectedResourceId = resourceId) }
    }

    fun addManualResource(resource: Esp32Resource) {
        val updated = listOf(resource) + _uiState.value.manualResources
        store.saveManualResources(updated)
        _uiState.update { state ->
            val all = updated + state.catalogResources
            state.copy(
                manualResources = updated,
                pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(all),
                selectedResourceId = resource.id,
            )
        }
        appendLog("Added resource: ${resource.name} (${resource.chip.label} • ${resource.offsetSummary()})")
    }

    fun deleteManualResource(resourceId: String) {
        catalogRepo.offlineCache.removeResource(resourceId)
        val updated = _uiState.value.manualResources.filterNot { it.id == resourceId }
        store.saveManualResources(updated)
        _uiState.update { state ->
            val all = updated + state.catalogResources
            val nextSelected = if (state.selectedResourceId == resourceId) {
                all.firstOrNull()?.id.orEmpty()
            } else {
                state.selectedResourceId
            }
            state.copy(
                manualResources = updated,
                pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(all),
                fieldKitBytes = catalogRepo.offlineCache.totalBytes(),
                selectedResourceId = nextSelected,
            )
        }
        appendLog("Removed custom ESP32 resource.")
    }

    /**
     * Imports a shared `sparklet://profile?data=...` deep link or `sparklet-profile.json` string.
     */
    fun importSharedProfile(rawLinkOrJson: String) {
        runCatching {
            ProfileShareCodec.decodeFromDeepLinkOrJson(rawLinkOrJson)
        }.onSuccess { resource ->
            addManualResource(resource)
            feedbackEngine.onMissionSuccess()
            appendLog("Imported shared workshop profile '${resource.name}' ★")
        }.onFailure { err ->
            feedbackEngine.onMissionError()
            appendLog("ERROR importing shared profile: ${err.message}")
        }
    }

    fun importSharedProfileFromUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Could not read profile file.")
                ProfileShareCodec.decodeFromDeepLinkOrJson(text)
            }.onSuccess { resource ->
                scope.launch(Dispatchers.Main.immediate) {
                    addManualResource(resource)
                    feedbackEngine.onMissionSuccess()
                    appendLog("Imported profile JSON '${resource.name}' ★")
                }
            }.onFailure { err ->
                appendLog("ERROR importing profile file: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun exportProfileJsonToUri(resource: Esp32Resource, uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val json = ProfileShareCodec.toShareJson(resource)
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                    ?: throw IllegalStateException("Could not write profile JSON.")
                appendLog("Exported '${resource.name}' as sparklet-profile.json ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting profile: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun loadRamStubFromUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val json = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Unable to read RAM stub JSON.")
                val stub = EspStubParser.parseJson(json)
                loadedRamStub = stub
                val label = "Stub 0x${(stub.entryAddress.toLong() and 0xFFFFFFFFL).toString(16).uppercase()} (${stub.textBytes.size} B)"
                _uiState.update { it.copy(loadedRamStubLabel = label) }
                appendLog("Loaded Espressif RAM flasher stub: $label ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR loading RAM stub JSON: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun clearRamStub() {
        loadedRamStub = null
        _uiState.update { it.copy(loadedRamStubLabel = null) }
        appendLog("Cleared custom RAM flasher stub (using built-in ROM bootloader).")
    }

    fun inspectSelectedBinary() {
        val resource = _uiState.value.selectedResource ?: return
        if (_uiState.value.isInspectingBinary) return
        _uiState.update { it.copy(isInspectingBinary = true) }
        appendLog("Inspecting .bin header for '${resource.name}'...")

        scope.launch(Dispatchers.IO) {
            runCatching {
                val segments = resource.resolvedSegments()
                val appSegmentIndex = segments.lastIndex
                val bytes = catalogRepo.loadSegmentBytes(
                    segment = segments[appSegmentIndex],
                    resourceIdForCache = resource.id,
                    partIndexForCache = appSegmentIndex,
                )
                EspBinaryAnalyzer.analyze(bytes)
            }.onSuccess { info ->
                _uiState.update {
                    it.copy(
                        isInspectingBinary = false,
                        inspectedBinaryTitle = resource.name,
                        inspectedBinaryInfo = info,
                    )
                }
                appendLog("Binary analysis: ${info.summaryLine()} ★")
            }.onFailure { err ->
                _uiState.update { it.copy(isInspectingBinary = false) }
                appendLog("ERROR inspecting .bin: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    fun dismissBinaryInfo() {
        _uiState.update { it.copy(inspectedBinaryInfo = null, inspectedBinaryTitle = null) }
    }

    fun startMdnsOtaScan() {
        mdnsDiscovery.startScan()
    }

    fun stopMdnsOtaScan() {
        mdnsDiscovery.stopScan()
    }

    fun uploadSelectedViaWifiOta(
        hostIp: String,
        port: Int,
        protocol: OtaProtocolType,
        password: String,
    ) {
        val resource = _uiState.value.selectedResource ?: run {
            appendLog("Select a firmware image before starting Wi-Fi OTA.")
            return
        }
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isFlashing = true,
                    flashProgress = FlashProgress(
                        stage = FlashStage.DOWNLOADING,
                        fraction = 0.03f,
                        message = "Loading ${resource.name} for Wi-Fi OTA...",
                    ),
                )
            }
            try {
                // For multi-part profiles, OTA targets the application segment (last segment)
                val segments = resource.resolvedSegments()
                val appIdx = segments.lastIndex
                val bytes = catalogRepo.loadSegmentBytes(
                    segment = segments[appIdx],
                    resourceIdForCache = resource.id,
                    partIndexForCache = appIdx,
                ) { read, total ->
                    val frac = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                    _uiState.update {
                        it.copy(
                            flashProgress = FlashProgress(
                                stage = FlashStage.DOWNLOADING,
                                fraction = frac * 0.14f,
                                message = "Preparing OTA binary (${read / 1024} KB)...",
                            ),
                        )
                    }
                }

                val onOtaProgress: (com.sparklet.app.ota.OtaProgress) -> Unit = { ota ->
                    _uiState.update {
                        it.copy(
                            flashProgress = FlashProgress(
                                stage = if (ota.fraction >= 0.999f) FlashStage.SUCCESS else FlashStage.ERASING_AND_WRITING,
                                fraction = (0.14f + ota.fraction * 0.86f).coerceIn(0f, 1f),
                                message = ota.message,
                                bytesWritten = ota.bytesSent,
                                totalBytes = ota.totalBytes,
                            ),
                        )
                    }
                }

                when (protocol) {
                    OtaProtocolType.ARDUINO_OTA -> WiFiOtaClient.uploadArduinoOta(
                        hostIp = hostIp,
                        port = port,
                        firmwareBytes = bytes,
                        password = password,
                        onLog = ::appendLog,
                        onProgress = onOtaProgress,
                    )
                    OtaProtocolType.WLED_HTTP, OtaProtocolType.TASMOTA_HTTP -> WiFiOtaClient.uploadHttpMultipartOta(
                        hostIp = hostIp,
                        port = port,
                        path = protocol.defaultPath,
                        firmwareBytes = bytes,
                        fileName = "${resource.id}.bin",
                        onLog = ::appendLog,
                        onProgress = onOtaProgress,
                    )
                }

                recordHistory(
                    action = "Wi-Fi OTA",
                    firmwareName = resource.name,
                    version = resource.version,
                    chipLabel = resource.chip.label,
                    macAddress = "$hostIp:$port",
                    partCount = 1,
                    md5Verified = protocol == OtaProtocolType.ARDUINO_OTA,
                    success = true,
                    detail = "${protocol.label} -> $hostIp:$port",
                )
                _uiState.update { it.copy(isFlashing = false) }
                feedbackEngine.onMissionSuccess()
            } catch (e: CancellationException) {
                appendLog("Wi-Fi OTA canceled.")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.IDLE, 0f, "Wi-Fi OTA canceled"),
                    )
                }
            } catch (t: Throwable) {
                appendLog("ERROR Wi-Fi OTA: ${t.message}")
                recordHistory(
                    action = "Wi-Fi OTA",
                    firmwareName = resource.name,
                    version = resource.version,
                    chipLabel = resource.chip.label,
                    macAddress = "$hostIp:$port",
                    partCount = 1,
                    md5Verified = false,
                    success = false,
                    detail = t.message ?: "Wi-Fi OTA failed",
                )
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Wi-Fi OTA failed"),
                    )
                }
            }
        }
    }

    fun readPartitionTable() {
        val board = requireReadyBoard("read partition table") ?: return
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()
        val manualBoot = _uiState.value.manualBootMode

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFlashing = true) }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val (info, table) = flasher.readPartitionTable(
                        manualBootMode = manualBoot,
                        onProgress = { progress ->
                            _uiState.update {
                                it.copy(
                                    detectedChip = progress.detectedChip ?: it.detectedChip,
                                    chipInfo = progress.chipInfo ?: it.chipInfo,
                                    flashProgress = progress,
                                )
                            }
                        },
                    )
                    _uiState.update {
                        it.copy(
                            isFlashing = false,
                            detectedChip = info.chipFamily,
                            chipInfo = info,
                            partitionTable = table,
                            flashProgress = FlashProgress(
                                stage = FlashStage.SUCCESS,
                                fraction = 1f,
                                message = "Read ${table.entries.size} partition(s) @ 0x8000 ★",
                                detectedChip = info.chipFamily,
                                chipInfo = info,
                            ),
                        )
                    }
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(isFlashing = false, flashProgress = FlashProgress(FlashStage.IDLE, 0f, "Canceled"))
                }
            } catch (t: Throwable) {
                appendLog("ERROR reading partition table: ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Partition read failed"),
                    )
                }
            }
        }
    }

    fun erasePartition(entry: EspPartitionEntry) {
        eraseRegionInternal(
            startOffset = entry.offset,
            sizeBytes = entry.size,
            label = "Partition '${entry.label}' (${entry.offsetHex})",
        )
    }

    fun importManifestUrl(url: String) {
        if (_uiState.value.isImportingManifest) return
        _uiState.update { it.copy(isImportingManifest = true) }
        appendLog("Importing manifest/catalog from $url ...")
        scope.launch {
            runCatching {
                catalogRepo.importManifestOrCatalogUrl(url)
            }.onSuccess { imported ->
                val existingIds = _uiState.value.manualResources.map { it.id }.toSet()
                val deduped = imported.filterNot { it.id in existingIds }
                val updatedManual = deduped + _uiState.value.manualResources
                store.saveManualResources(updatedManual)
                val urls = (store.loadCustomCatalogUrls() + url).distinct()
                store.saveCustomCatalogUrls(urls)

                _uiState.update { state ->
                    val all = updatedManual + state.catalogResources
                    state.copy(
                        isImportingManifest = false,
                        manualResources = updatedManual,
                        selectedResourceId = imported.firstOrNull()?.id ?: state.selectedResourceId,
                        pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(all),
                        catalogStatus = "Imported ${imported.size} build(s) ★",
                    )
                }
                feedbackEngine.onMissionSuccess()
                appendLog("Imported ${imported.size} ESP32 build(s) from manifest ★")
            }.onFailure { err ->
                _uiState.update { it.copy(isImportingManifest = false) }
                feedbackEngine.onMissionError()
                appendLog("ERROR importing manifest: ${err.message}")
            }
        }
    }

    fun toggleFieldKitPin(resource: Esp32Resource) {
        val isPinned = resource.id in _uiState.value.pinnedFieldKitIds
        if (isPinned) {
            catalogRepo.offlineCache.removeResource(resource.id)
            refreshFieldKitState()
            appendLog("Removed '${resource.name}' from Field Kit offline cache.")
            return
        }
        if (_uiState.value.pinningResourceId != null) return
        _uiState.update { it.copy(pinningResourceId = resource.id) }
        appendLog("Pinning '${resource.name}' to Field Kit offline cache...")
        scope.launch {
            runCatching {
                catalogRepo.pinResourceToFieldKit(resource)
            }.onSuccess {
                _uiState.update { it.copy(pinningResourceId = null) }
                refreshFieldKitState()
                feedbackEngine.onMissionSuccess()
                appendLog("Pinned '${resource.name}' offline in Field Kit ★")
            }.onFailure { err ->
                _uiState.update { it.copy(pinningResourceId = null) }
                feedbackEngine.onMissionError()
                appendLog("ERROR pinning '${resource.name}': ${err.message}")
            }
        }
    }

    fun clearFieldKitCache() {
        catalogRepo.offlineCache.clearAll()
        refreshFieldKitState()
        appendLog("Cleared Field Kit offline firmware cache.")
    }

    private fun refreshFieldKitState() {
        _uiState.update { state ->
            state.copy(
                pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(state.allResources),
                fieldKitBytes = catalogRepo.offlineCache.totalBytes(),
            )
        }
    }

    fun syncCatalog(forceRefresh: Boolean = true) {
        if (_uiState.value.isSyncingCatalog) return
        _uiState.update { it.copy(isSyncingCatalog = true, catalogStatus = "Syncing live catalog...") }
        scope.launch {
            runCatching {
                catalogRepo.syncLiveCatalog(forceRefresh = forceRefresh)
            }.onSuccess { result ->
                val filteredEntries = filterForCurrentEdition(result.entries)
                _uiState.update { state ->
                    val all = state.manualResources + filteredEntries
                    val nextSelected = state.selectedResourceId.ifBlank {
                        all.firstOrNull()?.id.orEmpty()
                    }
                    state.copy(
                        catalogResources = filteredEntries,
                        pinnedFieldKitIds = catalogRepo.offlineCache.pinnedIdsFor(all),
                        selectedResourceId = nextSelected,
                        isSyncingCatalog = false,
                        catalogStatus = "${filteredEntries.size} builds (${BuildConfig.EDITION_BADGE})",
                        catalogGeneratedAt = result.generatedAt,
                    )
                }
                appendLog("Catalog sync: ${filteredEntries.size} build(s) loaded for ${BuildConfig.EDITION_BADGE}")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncingCatalog = false,
                        catalogStatus = "Offline cache (${it.catalogResources.size} builds)",
                    )
                }
                appendLog("WARN: Catalog sync failed (${err.message})")
            }
        }
    }

    fun probeConnectedBoard() {
        val board = requireReadyBoard("probe chip") ?: return
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()
        val manualBoot = _uiState.value.manualBootMode

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isFlashing = true,
                    flashProgress = FlashProgress(
                        stage = FlashStage.DETECTING_CHIP,
                        fraction = 0.25f,
                        message = if (manualBoot) "Manual Boot: hold BOOT + tap RESET..." else "Probing ${board.displayName}...",
                    ),
                )
            }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val info = flasher.probeChipInfo(manualBootMode = manualBoot)
                    flasher.hardReset()
                    _uiState.update {
                        it.copy(
                            detectedChip = info.chipFamily,
                            chipInfo = info,
                            isFlashing = false,
                            flashProgress = FlashProgress(
                                stage = FlashStage.SUCCESS,
                                fraction = 1f,
                                message = "${info.summaryLine()} ★",
                                detectedChip = info.chipFamily,
                                chipInfo = info,
                            ),
                        )
                    }
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                appendLog("ERROR: Probe failed: ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(
                            stage = FlashStage.ERROR,
                            fraction = 0f,
                            message = t.message ?: "Chip probe failed",
                        ),
                    )
                }
            }
        }
    }

    fun eraseNvsPartition() {
        eraseRegionInternal(
            startOffset = EspProtocol.NVS_DEFAULT_OFFSET,
            sizeBytes = EspProtocol.NVS_DEFAULT_SIZE,
            label = "NVS Settings (0x9000)",
        )
    }

    fun eraseFullFlash(sizeMb: Int = 4) {
        val targetMb = _uiState.value.chipInfo?.flashSizeMb ?: sizeMb
        eraseRegionInternal(
            startOffset = 0,
            sizeBytes = targetMb * 1024 * 1024,
            label = "Full ${targetMb}MB SPI Flash",
        )
    }

    private fun eraseRegionInternal(startOffset: Int, sizeBytes: Int, label: String) {
        val board = requireReadyBoard("erase flash") ?: return
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()
        val manualBoot = _uiState.value.manualBootMode

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFlashing = true) }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val info = flasher.eraseFlashRegion(
                        startOffset = startOffset,
                        sizeBytes = sizeBytes,
                        label = label,
                        manualBootMode = manualBoot,
                        onProgress = { progress ->
                            _uiState.update {
                                it.copy(
                                    detectedChip = progress.detectedChip ?: it.detectedChip,
                                    chipInfo = progress.chipInfo ?: it.chipInfo,
                                    flashProgress = progress,
                                )
                            }
                        },
                    )
                    recordHistory(
                        action = "Erase",
                        firmwareName = label,
                        version = "${sizeBytes / 1024} KB",
                        chipLabel = info.chipFamily.label,
                        macAddress = info.macAddress,
                        partCount = 1,
                        md5Verified = false,
                        success = true,
                        detail = "Erased @ 0x${startOffset.toString(16).uppercase()}",
                    )
                    _uiState.update { it.copy(isFlashing = false, chipInfo = info, detectedChip = info.chipFamily) }
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                appendLog("Erase canceled.")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.IDLE, 0f, "Erase canceled"),
                    )
                }
            } catch (t: Throwable) {
                appendLog("ERROR erasing flash: ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Erase failed"),
                    )
                }
            }
        }
    }

    fun backupFlashToUri(
        targetUri: Uri,
        startOffset: Int = 0,
        sizeBytes: Int = 256 * 1024,
        label: String = "Flash Dump",
    ) {
        val board = requireReadyBoard("back up flash") ?: return
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()
        val manualBoot = _uiState.value.manualBootMode

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isFlashing = true) }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val (info, bytes) = flasher.readFlashRegion(
                        startOffset = startOffset,
                        sizeBytes = sizeBytes,
                        manualBootMode = manualBoot,
                        onProgress = { progress ->
                            _uiState.update {
                                it.copy(
                                    detectedChip = progress.detectedChip ?: it.detectedChip,
                                    chipInfo = progress.chipInfo ?: it.chipInfo,
                                    flashProgress = progress,
                                )
                            }
                        },
                    )
                    appContext.contentResolver.openOutputStream(targetUri)?.use { os ->
                        os.write(bytes)
                    } ?: throw IllegalStateException("Unable to open destination file for backup.")

                    recordHistory(
                        action = "Backup",
                        firmwareName = "$label (${bytes.size / 1024} KB)",
                        version = "0x${startOffset.toString(16).uppercase()}",
                        chipLabel = info.chipFamily.label,
                        macAddress = info.macAddress,
                        partCount = 1,
                        md5Verified = false,
                        success = true,
                        detail = "Saved ${bytes.size / 1024} KB @ 0x${startOffset.toString(16).uppercase()}",
                    )
                    _uiState.update { it.copy(isFlashing = false, chipInfo = info, detectedChip = info.chipFamily) }
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                appendLog("Backup canceled.")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.IDLE, 0f, "Backup canceled"),
                    )
                }
            } catch (t: Throwable) {
                appendLog("ERROR backing up flash: ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Backup failed"),
                    )
                }
            }
        }
    }

    fun provisionImprovWifi(ssid: String, password: String) {
        val board = requireReadyBoard("provision Wi-Fi") ?: return
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isFlashing = true,
                    flashProgress = FlashProgress(
                        stage = FlashStage.PROVISIONING_WIFI,
                        fraction = 0.35f,
                        message = "Sending Improv Wi-Fi credentials...",
                    ),
                )
            }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val provisioner = ImprovSerialProvisioner(transport, onLog = ::appendLog)
                    val res = provisioner.provisionWifi(
                        ssid = ssid,
                        password = password,
                        onStatus = { msg ->
                            _uiState.update {
                                it.copy(
                                    flashProgress = FlashProgress(
                                        stage = FlashStage.PROVISIONING_WIFI,
                                        fraction = 0.65f,
                                        message = msg,
                                    ),
                                )
                            }
                        },
                    )
                    if (res.provisioned) {
                        feedbackEngine.onMissionSuccess()
                        recordHistory(
                            action = "Improv Wi-Fi",
                            firmwareName = ssid,
                            version = "Serial v1",
                            chipLabel = _uiState.value.detectedChip?.label ?: "ESP32",
                            macAddress = _uiState.value.chipInfo?.macAddress ?: "Unknown",
                            partCount = 1,
                            md5Verified = false,
                            success = true,
                            detail = res.deviceUrl ?: res.message,
                        )
                    } else {
                        feedbackEngine.onMissionError()
                    }
                    _uiState.update {
                        it.copy(
                            isFlashing = false,
                            flashProgress = FlashProgress(
                                stage = if (res.provisioned) FlashStage.SUCCESS else FlashStage.ERROR,
                                fraction = if (res.provisioned) 1f else 0f,
                                message = res.message,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                appendLog("ERROR: Improv Wi-Fi failed: ${t.message}")
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Improv failed"),
                    )
                }
            }
        }
    }

    fun flashSelectedFirmware() {
        val board = requireReadyBoard("flash firmware") ?: return
        val resource = _uiState.value.selectedResource ?: run {
            appendLog("Select a firmware image to flash.")
            return
        }
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()

        val boardSettings = _uiState.value.boardFlashSettings
        val baudRate = boardSettings.baudRate
        val eraseNvs = _uiState.value.eraseNvsBeforeFlash
        val verifyMd5 = _uiState.value.verifyMd5AfterFlash
        val manualBoot = _uiState.value.manualBootMode
        val stub = loadedRamStub
        val segments = resource.resolvedSegments()

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isFlashing = true,
                    flashProgress = FlashProgress(
                        stage = FlashStage.DOWNLOADING,
                        fraction = 0.02f,
                        message = "Loading ${resource.name} (${segments.size} part${if (segments.size == 1) "" else "s"})...",
                        totalParts = segments.size,
                    ),
                )
            }
            var finalChipInfo = _uiState.value.chipInfo
            var finalMd5Verified = false
            try {
                appendLog(
                    "Preparing ${resource.name} (${resource.version}) — " +
                        "${segments.size} part(s): ${resource.offsetSummary()}",
                )
                val loadedImages = mutableListOf<FlashSegmentImage>()
                segments.forEachIndexed { idx, segment ->
                    val partNum = idx + 1
                    val wasCached = catalogRepo.offlineCache.readSegment(resource.id, idx) != null
                    val bytes = catalogRepo.loadSegmentBytes(
                        segment = segment,
                        resourceIdForCache = resource.id,
                        partIndexForCache = idx,
                    ) { read, total ->
                        val segFrac = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                        val overallDl = ((idx + segFrac) / segments.size.toFloat()) * 0.14f
                        _uiState.update {
                            it.copy(
                                flashProgress = FlashProgress(
                                    stage = FlashStage.DOWNLOADING,
                                    fraction = overallDl,
                                    message = if (wasCached) {
                                        "Field Kit cache $partNum/${segments.size}: ${segment.label}..."
                                    } else {
                                        "Downloading $partNum/${segments.size}: ${segment.label} (${read / 1024} KB)..."
                                    },
                                    bytesWritten = read.toInt(),
                                    totalBytes = total.toInt().coerceAtLeast(read.toInt()),
                                    currentPartIndex = partNum,
                                    totalParts = segments.size,
                                ),
                            )
                        }
                    }
                    val sourceNote = if (wasCached) " [Field Kit offline ★]" else ""
                    val shaNote = if (segment.sha256.isNotBlank()) " [SHA-256 ★]" else ""
                    appendLog("Loaded part $partNum/${segments.size} '${segment.label}' (${bytes.size} B @ ${segment.flashOffset})$sourceNote$shaNote")
                    loadedImages.add(
                        FlashSegmentImage(
                            label = segment.label,
                            flashOffset = segment.flashOffsetInt(),
                            bytes = bytes,
                        ),
                    )
                }

                // Pre-flash binary inspection log
                val binInfo = EspBinaryAnalyzer.analyze(loadedImages.last().bytes)
                if (binInfo.isValidEspImage) {
                    appendLog("Header check: ${binInfo.summaryLine()}")
                }

                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val detected = flasher.flashSegments(
                        segments = loadedImages,
                        targetBaudRate = baudRate,
                        useCompression = true,
                        eraseNvsFirst = eraseNvs,
                        verifyMd5 = verifyMd5,
                        manualBootMode = manualBoot,
                        ramStub = stub,
                        boardSettings = boardSettings,
                        onProgress = { progress ->
                            if (progress.chipInfo != null) finalChipInfo = progress.chipInfo
                            if (progress.md5Verified) finalMd5Verified = true
                            _uiState.update { state ->
                                state.copy(
                                    detectedChip = progress.detectedChip ?: state.detectedChip,
                                    chipInfo = progress.chipInfo ?: state.chipInfo,
                                    flashProgress = progress.copy(
                                        fraction = (0.14f + progress.fraction * 0.86f).coerceIn(0f, 1f),
                                    ),
                                )
                            }
                        },
                    )
                    val resolvedChip = (detected ?: resource.chip).label
                    val resolvedMac = finalChipInfo?.macAddress ?: "Unknown"
                    recordHistory(
                        action = "Flash",
                        firmwareName = resource.name,
                        version = resource.version,
                        chipLabel = resolvedChip,
                        macAddress = resolvedMac,
                        partCount = segments.size,
                        md5Verified = finalMd5Verified,
                        success = true,
                        detail = "${resource.offsetSummary()} • ${boardSettings.summaryLine()}",
                    )
                    recordBatchUnit(
                        chipLabel = resolvedChip,
                        macAddress = resolvedMac,
                        firmwareName = resource.name,
                        success = true,
                        detail = boardSettings.summaryLine(),
                    )
                    fireWebhookIfEnabled(
                        title = "Sparklet Flash Complete",
                        message = "Flashed ${resource.name} (${resource.version}) to $resolvedChip (MAC $resolvedMac) ★",
                        chipLabel = resolvedChip,
                        success = true,
                    )
                    _uiState.update {
                        it.copy(
                            detectedChip = detected ?: it.detectedChip,
                            isFlashing = false,
                        )
                    }
                    feedbackEngine.onMissionSuccess()
                }
            } catch (e: CancellationException) {
                appendLog("Flash operation canceled.")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.IDLE, 0f, "Flash canceled"),
                    )
                }
            } catch (t: Throwable) {
                appendLog("ERROR: ${t.message}")
                val resolvedChip = (finalChipInfo?.chipFamily ?: resource.chip).label
                val resolvedMac = finalChipInfo?.macAddress ?: "Unknown"
                recordHistory(
                    action = "Flash",
                    firmwareName = resource.name,
                    version = resource.version,
                    chipLabel = resolvedChip,
                    macAddress = resolvedMac,
                    partCount = segments.size,
                    md5Verified = false,
                    success = false,
                    detail = t.message ?: "Flashing failed",
                )
                recordBatchUnit(
                    chipLabel = resolvedChip,
                    macAddress = resolvedMac,
                    firmwareName = resource.name,
                    success = false,
                    detail = t.message ?: "Flashing failed",
                )
                fireWebhookIfEnabled(
                    title = "Sparklet Flash Failed",
                    message = "${resource.name}: ${t.message ?: "Unknown error"}",
                    chipLabel = resolvedChip,
                    success = false,
                )
                feedbackEngine.onMissionError()
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(FlashStage.ERROR, 0f, t.message ?: "Flashing failed"),
                    )
                }
            }
        }
    }

    private fun recordBatchUnit(
        chipLabel: String,
        macAddress: String,
        firmwareName: String,
        success: Boolean,
        detail: String,
    ) {
        val batch = _uiState.value.batchState
        if (!batch.enabled) return
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val nextRec = BatchBoardRecord(
            unitIndex = batch.records.size + 1,
            timestampLabel = ts,
            chipLabel = chipLabel,
            macAddress = macAddress,
            firmwareName = firmwareName,
            success = success,
            detail = detail,
        )
        val updated = batch.copy(records = batch.records + nextRec)
        _uiState.update { it.copy(batchState = updated) }
        appendLog("Batch Mode: ${updated.statusSummary()}")
        if (updated.isComplete) {
            appendLog("Batch Flashing target (${updated.targetQuantity}/${updated.targetQuantity}) REACHED ★")
            fireWebhookIfEnabled(
                title = "Sparklet Batch Run Complete",
                message = "Finished ${updated.statusSummary()} for $firmwareName ★",
                chipLabel = chipLabel,
                success = true,
            )
        }
    }

    fun cancelFlash() {
        flashJob?.cancel()
        flashJob = null
    }

    fun toggleSerialMonitor() {
        if (_uiState.value.isMonitoringSerial) {
            stopSerialMonitor()
        } else {
            startSerialMonitor()
        }
    }

    fun sendSerialCommand(command: String, appendNewline: Boolean = true) {
        val transport = activeMonitorTransport
        if (transport == null || !_uiState.value.isMonitoringSerial) {
            appendLog("WARN: Start UART monitor first before sending commands.")
            return
        }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val payload = if (appendNewline) "$command\r\n" else command
                transport.write(payload.toByteArray(Charsets.UTF_8), timeoutMs = 1500)
                val printable = command
                    .replace("\u0003", "^C")
                    .replace("\u0004", "^D")
                appendRawSerial("> $printable")
            }.onFailure { err ->
                appendLog("ERROR sending UART command: ${err.message}")
            }
        }
    }

    fun exportSerialLogToUri(uri: Uri) {
        val lines = _uiState.value.serialLines
        scope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                    lines.forEach { writer.appendLine(it) }
                } ?: throw IllegalStateException("Cannot open export file.")
                appendLog("Exported ${lines.size} serial log line(s) ★")
                feedbackEngine.onMissionSuccess()
            }.onFailure { err ->
                appendLog("ERROR exporting log: ${err.message}")
                feedbackEngine.onMissionError()
            }
        }
    }

    private fun startSerialMonitor() {
        val board = requireReadyBoard("start UART monitor") ?: return
        if (_uiState.value.isFlashing) return
        val baud = _uiState.value.monitorBaudRate

        stopSerialMonitor()
        monitorJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isMonitoringSerial = true) }
            appendLog("--- Serial Monitor opened @ $baud 8N1 (${board.displayName}) ---")
            try {
                usbManager.openTransport(board, baud).use { transport ->
                    activeMonitorTransport = transport
                    val buf = ByteArray(1024)
                    val lineBuilder = StringBuilder()
                    while (isActive) {
                        val n = transport.read(buf, timeoutMs = 250)
                        if (n > 0) {
                            val text = String(buf, 0, n, Charsets.UTF_8)
                            for (ch in text) {
                                if (ch == '\n') {
                                    val cleaned = SerialLogFormatter.cleanLine(lineBuilder.toString().trimEnd('\r'))
                                    lineBuilder.clear()
                                    if (cleaned.isNotEmpty()) {
                                        appendRawSerial(cleaned)
                                        feedPlotter(cleaned)
                                    }
                                } else if (ch != '\r') {
                                    lineBuilder.append(ch)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                appendLog("Serial monitor closed: ${t.message}")
            } finally {
                activeMonitorTransport = null
                _uiState.update { it.copy(isMonitoringSerial = false) }
            }
        }
    }

    private fun feedPlotter(line: String) {
        val parsed = SerialPlotterParser.parseLine(line)
        if (parsed.isEmpty()) return
        _uiState.update { state ->
            val next = LinkedHashMap<String, List<Float>>(state.plotterChannels)
            for ((k, v) in parsed) {
                val updated = ((next[k] ?: emptyList()) + v).takeLast(80)
                next[k] = updated
            }
            state.copy(plotterChannels = next)
        }
    }

    fun clearPlotter() {
        _uiState.update { it.copy(plotterChannels = emptyMap()) }
    }

    fun stopSerialMonitor() {
        monitorJob?.cancel()
        monitorJob = null
        activeMonitorTransport = null
        _uiState.update { it.copy(isMonitoringSerial = false) }
    }

    fun resetConnectedBoard() {
        val board = _uiState.value.selectedBoard ?: return
        if (!board.hasPermission || _uiState.value.isFlashing) return
        val wasMonitoring = _uiState.value.isMonitoringSerial
        stopSerialMonitor()

        scope.launch(Dispatchers.IO) {
            runCatching {
                usbManager.openTransport(board, 115200).use { transport ->
                    EspToolFlasher(transport, onLog = ::appendLog).hardReset()
                }
                appendLog("Sent RTS hard reset pulse to ${board.displayName} ★")
            }.onFailure { err ->
                appendLog("ERROR: Reset failed: ${err.message}")
            }
            if (wasMonitoring) startSerialMonitor()
        }
    }

    fun clearSerialLog() {
        _uiState.update { it.copy(serialLines = emptyList(), plotterChannels = emptyMap()) }
    }

    fun clearFlashHistory() {
        store.saveFlashHistory(emptyList())
        _uiState.update { it.copy(flashHistory = emptyList()) }
        appendLog("Cleared Mission Log history.")
    }

    private fun requireReadyBoard(actionLabel: String): ConnectedUsbBoard? {
        val board = _uiState.value.selectedBoard
        if (board == null) {
            appendLog("WARN: Attach an ESP32 over USB-C before trying to $actionLabel.")
            return null
        }
        if (!board.hasPermission) {
            usbManager.requestPermission(board)
            return null
        }
        return board
    }

    private fun recordHistory(
        action: String,
        firmwareName: String,
        version: String,
        chipLabel: String,
        macAddress: String,
        partCount: Int,
        md5Verified: Boolean,
        success: Boolean,
        detail: String,
    ) {
        val entry = FlashHistoryEntry(
            action = action,
            firmwareName = firmwareName,
            version = version,
            chipLabel = chipLabel,
            macAddress = macAddress,
            partCount = partCount,
            md5Verified = md5Verified,
            success = success,
            detail = detail,
        )
        val updated = (listOf(entry) + _uiState.value.flashHistory).take(50)
        store.saveFlashHistory(updated)
        _uiState.update { it.copy(flashHistory = updated) }
    }

    private fun appendLog(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        appendRawSerial("[$ts] ${SerialLogFormatter.cleanLine(message)}")
    }

    private fun appendRawSerial(line: String) {
        _uiState.update { state ->
            val updated = (state.serialLines + line).takeLast(300)
            state.copy(serialLines = updated)
        }
    }
}
