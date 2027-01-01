// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.main

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sparklet.app.SparkletUiState
import com.sparklet.app.data.AppUpdateInterval
import com.sparklet.app.data.AppUpdateMode
import com.sparklet.app.data.DefaultBoardModels
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.FlashHistoryEntry
import com.sparklet.app.data.ResourceOrigin
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.flasher.BoardFlashSettings
import com.sparklet.app.flasher.EspChipInfo
import com.sparklet.app.flasher.EspPartitionEntry
import com.sparklet.app.flasher.FlashStage
import com.sparklet.app.ota.OtaProtocolType
import com.sparklet.app.ui.components.AddEsp32ResourceDialog
import com.sparklet.app.ui.components.AppUpdateDialog
import com.sparklet.app.ui.components.AtomicSectionHeader
import com.sparklet.app.ui.components.AtomicStarburst
import com.sparklet.app.ui.components.BatchFlashDialog
import com.sparklet.app.ui.components.BinaryInfoDialog
import com.sparklet.app.ui.components.BoardFlashSettingsDialog
import com.sparklet.app.ui.components.DustyTagPill
import com.sparklet.app.ui.components.FilesystemExtractorDialog
import com.sparklet.app.ui.components.FlashBackupDialog
import com.sparklet.app.ui.components.ImportManifestDialog
import com.sparklet.app.ui.components.ImprovWifiDialog
import com.sparklet.app.ui.components.OscilloscopeFlashMeter
import com.sparklet.app.ui.components.PartitionMapPanel
import com.sparklet.app.ui.components.ProfileShareDialog
import com.sparklet.app.ui.components.RetroPanelCard
import com.sparklet.app.ui.components.RetroPushButton
import com.sparklet.app.ui.components.SparkletHelpDialog
import com.sparklet.app.ui.components.SparkletRocketEmblem
import com.sparklet.app.ui.components.StatusJewelLamp
import com.sparklet.app.ui.components.TelemetryMapDialog
import com.sparklet.app.ui.components.UsbSupportDiagnosticsDialog
import com.sparklet.app.ui.components.WebhookSettingsDialog
import com.sparklet.app.ui.components.WifiOtaDialog
import com.sparklet.app.ui.theme.SparkletFontPreset
import com.sparklet.app.ui.theme.SparkletTheme
import com.sparklet.app.usb.ConnectedUsbBoard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SparkletTab(val label: String) {
    DECK("Flash Deck"),
    CATALOG("Catalog"),
    CONSOLE("Serial & Lab"),
}

private enum class SerialViewMode(val label: String) {
    TEXT("Text"),
    PLOTTER("CRT Scope"),
    SPLIT("Split"),
}

private val SupportedFlashBaudRates = listOf(115200, 230400, 460800, 921600)
private val SupportedMonitorBaudRates = listOf(9600, 74880, 115200, 460800)

private data class SerialMacro(
    val label: String,
    val command: String,
    val appendNewline: Boolean = true,
)

private val DefaultSerialMacros = listOf(
    SerialMacro("Status 0", "Status 0"),
    SerialMacro("Restart 1", "Restart 1"),
    SerialMacro("help()", "help()"),
    SerialMacro("AT+GMR", "AT+GMR"),
    SerialMacro("Ctrl+C", "\u0003", appendNewline = false),
    SerialMacro("Ctrl+D", "\u0004", appendNewline = false),
)

private data class PendingBackupSpec(
    val startOffset: Int,
    val sizeBytes: Int,
    val label: String,
)

@Composable
fun SparkletMainScreen(
    state: SparkletUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSelectFontPreset: (SparkletFontPreset) -> Unit,
    onSetSoundEnabled: (Boolean) -> Unit,
    onSetHapticsEnabled: (Boolean) -> Unit,
    onSetAppUpdateMode: (AppUpdateMode) -> Unit,
    onSetAppUpdateCheckOnStartup: (Boolean) -> Unit,
    onSetAppUpdateInterval: (AppUpdateInterval) -> Unit,
    onCheckForAppUpdates: () -> Unit,
    onDownloadAndInstallAppUpdate: () -> Unit,
    onSkipAppUpdate: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onSetManualBootMode: (Boolean) -> Unit,
    onScanUsb: () -> Unit,
    onSelectBoard: (Int) -> Unit,
    onRequestUsbPermission: (ConnectedUsbBoard) -> Unit,
    onSelectBaudRate: (Int) -> Unit,
    onUpdateBoardFlashSettings: (BoardFlashSettings) -> Unit,
    onUpdateBatchConfig: (enabled: Boolean, targetQuantity: Int, autoFlashOnAttach: Boolean) -> Unit,
    onResetBatchSession: () -> Unit,
    onExportBatchCsvToUri: (Uri) -> Unit,
    onExportSelectedForSdToUri: (Uri) -> Unit,
    onRefreshUsbDiagnostics: () -> Unit,
    onBuildSupportBundle: (redactSensitiveIds: Boolean, includeFullLogs: Boolean) -> String,
    onExportSupportBundleToUri: (Uri, redactSensitiveIds: Boolean, includeFullLogs: Boolean) -> Unit,
    onAnalyzeSerialTelemetry: () -> Unit,
    onImportTelemetryLogFromUri: (Uri) -> Unit,
    onExportTelemetryKmlToUri: (Uri) -> Unit,
    onExportTelemetryGeoJsonToUri: (Uri) -> Unit,
    onInspectFilesystemFromUri: (Uri) -> Unit,
    onInspectLivePartitionFs: (EspPartitionEntry) -> Unit,
    onDismissFilesystemReport: () -> Unit,
    onSaveWebhookSettings: (url: String, enabled: Boolean) -> Unit,
    onSendTestWebhook: () -> Unit,
    onSelectMonitorBaudRate: (Int) -> Unit,
    onSetEraseNvsBeforeFlash: (Boolean) -> Unit,
    onSetVerifyMd5AfterFlash: (Boolean) -> Unit,
    onProbeBoard: () -> Unit,
    onReadPartitionTable: () -> Unit,
    onErasePartition: (EspPartitionEntry) -> Unit,
    onEraseNvs: () -> Unit,
    onEraseFullFlash: () -> Unit,
    onBackupFlashToUri: (Uri, Int, Int, String) -> Unit,
    onLoadRamStubFromUri: (Uri) -> Unit,
    onClearRamStub: () -> Unit,
    onInspectSelectedBinary: () -> Unit,
    onDismissBinaryInfo: () -> Unit,
    onProvisionImprovWifi: (ssid: String, password: String) -> Unit,
    onStartMdnsScan: () -> Unit,
    onStopMdnsScan: () -> Unit,
    onStartWifiOta: (hostIp: String, port: Int, protocol: OtaProtocolType, password: String) -> Unit,
    onExportProfileJsonToUri: (Esp32Resource, Uri) -> Unit,
    onImportProfileFromUri: (Uri) -> Unit,
    onSystemShareText: (String) -> Unit,
    onFlashSelected: () -> Unit,
    onCancelFlash: () -> Unit,
    onSyncCatalog: () -> Unit,
    onImportManifestUrl: (String) -> Unit,
    onToggleFieldKitPin: (Esp32Resource) -> Unit,
    onClearFieldKitCache: () -> Unit,
    onSelectResource: (String) -> Unit,
    onAddManualResource: (Esp32Resource) -> Unit,
    onDeleteManualResource: (String) -> Unit,
    onToggleSerialMonitor: () -> Unit,
    onSendSerialCommand: (command: String, appendNewline: Boolean) -> Unit,
    onExportSerialLogToUri: (Uri) -> Unit,
    onResetBoard: () -> Unit,
    onClearSerialLog: () -> Unit,
    onClearPlotter: () -> Unit,
    onClearFlashHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember { mutableStateOf(SparkletTab.DECK) }
    var serialViewMode by remember { mutableStateOf(SerialViewMode.SPLIT) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showImprovDialog by remember { mutableStateOf(false) }
    var showImportManifestDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showWifiOtaDialog by remember { mutableStateOf(false) }
    var showBoardSettingsDialog by remember { mutableStateOf(false) }
    var showBatchDialog by remember { mutableStateOf(false) }
    var showSupportDiagnosticsDialog by remember { mutableStateOf(false) }
    var showTelemetryDialog by remember { mutableStateOf(false) }
    var showFsExtractorDialog by remember { mutableStateOf(false) }
    var showWebhookDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var pendingBundleRedact by remember { mutableStateOf(true) }
    var pendingBundleFullLogs by remember { mutableStateOf(true) }
    var shareTargetResource by remember { mutableStateOf<Esp32Resource?>(null) }
    var pendingBackupSpec by remember { mutableStateOf(PendingBackupSpec(0, 256 * 1024, "Flash Dump")) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("ALL") }
    var activeBoardModel by remember { mutableStateOf("All Boards") }

    val backupDocumentCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        if (uri != null) {
            onBackupFlashToUri(uri, pendingBackupSpec.startOffset, pendingBackupSpec.sizeBytes, pendingBackupSpec.label)
        }
    }

    val sdExportCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        if (uri != null) onExportSelectedForSdToUri(uri)
    }

    val batchCsvCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri: Uri? ->
        if (uri != null) onExportBatchCsvToUri(uri)
    }

    val supportBundleCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri: Uri? ->
        if (uri != null) onExportSupportBundleToUri(uri, pendingBundleRedact, pendingBundleFullLogs)
    }

    val telemetryCsvPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onImportTelemetryLogFromUri(uri)
    }

    val kmlExportCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.google-earth.kml+xml"),
    ) { uri: Uri? ->
        if (uri != null) onExportTelemetryKmlToUri(uri)
    }

    val geoJsonExportCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/geo+json"),
    ) { uri: Uri? ->
        if (uri != null) onExportTelemetryGeoJsonToUri(uri)
    }

    val fsDumpPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onInspectFilesystemFromUri(uri)
    }

    val logExportCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri: Uri? ->
        if (uri != null) onExportSerialLogToUri(uri)
    }

    val profileExportCreator = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val res = shareTargetResource
        if (uri != null && res != null) onExportProfileJsonToUri(res, uri)
    }

    val profileImportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onImportProfileFromUri(uri)
    }

    val stubPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) onLoadRamStubFromUri(uri)
    }

    val colors = SparkletTheme.colors

    if (showAddDialog) {
        AddEsp32ResourceDialog(
            onDismiss = { showAddDialog = false },
            onAddResource = { resource ->
                onAddManualResource(resource)
                showAddDialog = false
            },
        )
    }

    if (showImprovDialog) {
        ImprovWifiDialog(
            onDismiss = { showImprovDialog = false },
            onProvision = { ssid, pass ->
                showImprovDialog = false
                onProvisionImprovWifi(ssid, pass)
            },
        )
    }

    if (showImportManifestDialog) {
        ImportManifestDialog(
            onDismiss = { showImportManifestDialog = false },
            onImport = { url ->
                showImportManifestDialog = false
                onImportManifestUrl(url)
            },
        )
    }

    if (showBackupDialog) {
        FlashBackupDialog(
            onDismiss = { showBackupDialog = false },
            onConfirmBackup = { startOffset, sizeBytes, fileName ->
                showBackupDialog = false
                pendingBackupSpec = PendingBackupSpec(startOffset, sizeBytes, "Custom Dump")
                backupDocumentCreator.launch(fileName)
            },
        )
    }

    if (showWifiOtaDialog) {
        WifiOtaDialog(
            selectedFirmwareName = state.selectedResource?.name ?: "No firmware selected",
            discoveredDevices = state.discoveredOtaDevices,
            isScanningMdns = state.isScanningMdns,
            onStartMdnsScan = onStartMdnsScan,
            onDismiss = {
                showWifiOtaDialog = false
                onStopMdnsScan()
            },
            onStartOta = { ip, port, proto, pass ->
                showWifiOtaDialog = false
                onStopMdnsScan()
                onStartWifiOta(ip, port, proto, pass)
            },
        )
    }

    if (showBoardSettingsDialog) {
        BoardFlashSettingsDialog(
            current = state.boardFlashSettings,
            onDismiss = { showBoardSettingsDialog = false },
            onApply = onUpdateBoardFlashSettings,
        )
    }

    if (showBatchDialog) {
        BatchFlashDialog(
            batchState = state.batchState,
            onDismiss = { showBatchDialog = false },
            onSaveConfig = onUpdateBatchConfig,
            onResetCounter = onResetBatchSession,
            onExportCsv = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                batchCsvCreator.launch("sparklet-batch-$stamp.csv")
            },
        )
    }

    if (showSupportDiagnosticsDialog) {
        UsbSupportDiagnosticsDialog(
            devices = state.usbDiagnostics,
            onRefresh = onRefreshUsbDiagnostics,
            onBuildBundle = onBuildSupportBundle,
            onShareBundle = onSystemShareText,
            onSaveBundleFile = { redact, fullLogs ->
                pendingBundleRedact = redact
                pendingBundleFullLogs = fullLogs
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                supportBundleCreator.launch("sparklet-support-$stamp.txt")
            },
            onDismiss = { showSupportDiagnosticsDialog = false },
        )
    }

    if (showTelemetryDialog) {
        TelemetryMapDialog(
            summary = state.telemetrySummary,
            onAnalyzeUartBuffer = onAnalyzeSerialTelemetry,
            onPickCsvFile = { telemetryCsvPicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
            onExportKml = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                kmlExportCreator.launch("sparklet-map-$stamp.kml")
            },
            onExportGeoJson = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                geoJsonExportCreator.launch("sparklet-map-$stamp.geojson")
            },
            onDismiss = { showTelemetryDialog = false },
        )
    }

    if (showFsExtractorDialog || state.filesystemReport != null) {
        FilesystemExtractorDialog(
            report = state.filesystemReport,
            isBusy = state.isInspectingFs,
            onPickPartitionDump = { fsDumpPicker.launch(arrayOf("application/octet-stream", "*/*")) },
            onDismiss = {
                showFsExtractorDialog = false
                onDismissFilesystemReport()
            },
        )
    }

    if (showWebhookDialog && state.webhooksSupported) {
        WebhookSettingsDialog(
            currentUrl = state.webhookUrl,
            currentEnabled = state.webhookEnabled,
            onSave = onSaveWebhookSettings,
            onSendTest = onSendTestWebhook,
            onDismiss = { showWebhookDialog = false },
        )
    }

    val sharing = shareTargetResource
    if (sharing != null) {
        ProfileShareDialog(
            resource = sharing,
            onExportJson = {
                val safeName = sharing.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                profileExportCreator.launch("sparklet-$safeName.json")
            },
            onSystemShare = onSystemShareText,
            onDismiss = { shareTargetResource = null },
        )
    }

    val binInfo = state.inspectedBinaryInfo
    if (binInfo != null) {
        BinaryInfoDialog(
            title = state.inspectedBinaryTitle ?: "Firmware Binary",
            info = binInfo,
            onDismiss = onDismissBinaryInfo,
        )
    }

    if (showHelpDialog) {
        val initialTopic = when (selectedTab) {
            SparkletTab.DECK -> "flash_deck"
            SparkletTab.CATALOG -> "catalog"
            SparkletTab.CONSOLE -> "partitions_and_serial"
        }
        SparkletHelpDialog(
            initialTopicId = initialTopic,
            onDismiss = { showHelpDialog = false },
        )
    }

    if (showUpdateDialog) {
        AppUpdateDialog(
            updateMode = state.appUpdateMode,
            checkOnStartup = state.appUpdateCheckOnStartup,
            updateInterval = state.appUpdateInterval,
            selfUpdateInstallSupported = state.selfUpdateInstallSupported,
            isChecking = state.isCheckingAppUpdate,
            isDownloading = state.isDownloadingAppUpdate,
            downloadFraction = state.appUpdateDownloadFraction,
            statusText = state.appUpdateStatus,
            updateAvailable = state.appUpdateAvailable,
            latestRelease = state.latestAppRelease,
            onSelectMode = onSetAppUpdateMode,
            onSetCheckOnStartup = onSetAppUpdateCheckOnStartup,
            onSelectInterval = onSetAppUpdateInterval,
            onCheckNow = onCheckForAppUpdates,
            onDownloadAndInstall = onDownloadAndInstallAppUpdate,
            onOpenReleaseUrl = onOpenExternalUrl,
            onSkipBuild = onSkipAppUpdate,
            onDismiss = { showUpdateDialog = false },
        )
    }

    val filteredResources = remember(
        state.catalogResources,
        state.manualResources,
        state.pinnedFieldKitIds,
        state.detectedChip,
        searchQuery,
        activeFilter,
        activeBoardModel,
    ) {
        state.allResources.filter { res ->
            val matchesFilter = when (activeFilter) {
                "ALL" -> true
                "MATCH_BOARD" -> state.detectedChip == null || res.chip == state.detectedChip
                "FIELD_KIT" -> res.id in state.pinnedFieldKitIds
                "MANUAL" -> res.origin == ResourceOrigin.MANUAL
                else -> res.chip.label.equals(activeFilter, ignoreCase = true)
            }
            val matchesBoard = activeBoardModel == "All Boards" ||
                res.boardModel.equals(activeBoardModel, ignoreCase = true)
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                res.name.contains(q, ignoreCase = true) ||
                res.summary.contains(q, ignoreCase = true) ||
                res.category.contains(q, ignoreCase = true) ||
                res.chip.label.contains(q, ignoreCase = true) ||
                res.boardModel.contains(q, ignoreCase = true) ||
                res.license.contains(q, ignoreCase = true)
            matchesFilter && matchesBoard && matchesQuery
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.F1) {
                    showHelpDialog = true
                    true
                } else {
                    false
                }
            },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            SparkletTopHeader(
                editionBadge = state.editionBadge,
                isFullEdition = state.isFullEdition,
                isDarkTheme = isDarkTheme,
                updateAvailable = state.appUpdateAvailable,
                onToggleTheme = onToggleTheme,
                onOpenUpdates = { showUpdateDialog = true },
                onOpenHelp = { showHelpDialog = true },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                RetroTabStrip(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                )
            }

            when (selectedTab) {
                SparkletTab.DECK -> {
                    item {
                        AtomicSectionHeader(
                            title = "USB-C OTG & Wireless OTA Link",
                            starColor = colors.seafoam,
                        )
                    }
                    item {
                        UsbHardwarePanel(
                            boards = state.connectedBoards,
                            selectedBoard = state.selectedBoard,
                            chipInfo = state.chipInfo,
                            detectedChip = state.detectedChip,
                            baudRate = state.targetBaudRate,
                            manualBootMode = state.manualBootMode,
                            loadedRamStubLabel = state.loadedRamStubLabel,
                            boardSettingsSummary = state.boardFlashSettings.summaryLine(),
                            batchSummary = if (state.batchState.enabled) state.batchState.statusSummary() else null,
                            isFlashing = state.isFlashing,
                            onScanUsb = onScanUsb,
                            onSelectBoard = onSelectBoard,
                            onRequestPermission = onRequestUsbPermission,
                            onSelectBaudRate = onSelectBaudRate,
                            onSetManualBootMode = onSetManualBootMode,
                            onProbeBoard = onProbeBoard,
                            onForceReset = onResetBoard,
                            onOpenBoardSettings = { showBoardSettingsDialog = true },
                            onOpenBatchDialog = { showBatchDialog = true },
                            onEraseNvs = onEraseNvs,
                            onEraseFullFlash = onEraseFullFlash,
                            onOpenBackupDialog = { showBackupDialog = true },
                            onOpenImprovWifi = { showImprovDialog = true },
                            onOpenWifiOta = {
                                onStartMdnsScan()
                                showWifiOtaDialog = true
                            },
                            onPickRamStub = { stubPicker.launch(arrayOf("application/json", "*/*")) },
                            onClearRamStub = onClearRamStub,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Firmware Launch Deck",
                            starColor = colors.coral,
                        )
                    }
                    item {
                        FlashDeckPanel(
                            selectedBoard = state.selectedBoard,
                            selectedResource = state.selectedResource,
                            state = state,
                            onSetEraseNvsBeforeFlash = onSetEraseNvsBeforeFlash,
                            onSetVerifyMd5AfterFlash = onSetVerifyMd5AfterFlash,
                            onInspectBinary = onInspectSelectedBinary,
                            onExportForSd = { res ->
                                val safe = res.id.lowercase().replace(Regex("[^a-z0-9_-]+"), "-")
                                sdExportCreator.launch("$safe-sd.bin")
                            },
                            onShareProfile = { res -> shareTargetResource = res },
                            onFlash = onFlashSelected,
                            onCancel = onCancelFlash,
                            onOpenCatalog = { selectedTab = SparkletTab.CATALOG },
                            onOpenAddManual = { showAddDialog = true },
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Visual Partition Table Inspector",
                            starColor = colors.plum,
                        )
                    }
                    item {
                        PartitionMapPanel(
                            partitionTable = state.partitionTable,
                            canInteract = state.selectedBoard != null && state.selectedBoard!!.hasPermission && !state.isFlashing,
                            onReadPartitions = onReadPartitionTable,
                            onDumpPartition = { part ->
                                pendingBackupSpec = PendingBackupSpec(part.offset, part.size, "Partition ${part.label}")
                                backupDocumentCreator.launch("sparklet-${part.label}-${part.offsetHex.lowercase()}.bin")
                            },
                            onErasePartition = onErasePartition,
                            onInspectPartitionFs = { part ->
                                showFsExtractorDialog = true
                                onInspectLivePartitionFs(part)
                            },
                        )
                    }
                    if (state.serialLines.isNotEmpty()) {
                        item {
                            AtomicSectionHeader(
                                title = "Recent Telemetry",
                                starColor = colors.periwinkle,
                            )
                        }
                        item {
                            RecentTelemetryStrip(
                                lines = state.serialLines.takeLast(5),
                                onOpenConsole = { selectedTab = SparkletTab.CONSOLE },
                            )
                        }
                    }
                }

                SparkletTab.CATALOG -> {
                    item {
                        CatalogHeaderBar(
                            status = state.catalogStatus,
                            generatedAt = state.catalogGeneratedAt,
                            isSyncing = state.isSyncingCatalog || state.isImportingManifest,
                            fieldKitCount = state.pinnedFieldKitIds.size,
                            fieldKitBytes = state.fieldKitBytes,
                            onSync = onSyncCatalog,
                            onAddByHand = { showAddDialog = true },
                            onImportManifest = { showImportManifestDialog = true },
                            onImportProfileJson = { profileImportPicker.launch(arrayOf("application/json", "*/*")) },
                            onClearFieldKit = onClearFieldKitCache,
                        )
                    }
                    item {
                        CatalogSearchAndFilters(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            activeFilter = activeFilter,
                            onFilterChange = { activeFilter = it },
                            activeBoardModel = activeBoardModel,
                            onBoardModelChange = { activeBoardModel = it },
                            detectedChip = state.detectedChip,
                        )
                    }
                    if (filteredResources.isEmpty()) {
                        item {
                            RetroPanelCard(accentColor = colors.marigold) {
                                Text(
                                    text = "No matching ESP32 firmware found.",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Clear your filter, import an ESP Web Tools manifest.json, or add a custom build by hand.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(filteredResources.size, key = { filteredResources[it].id }) { idx ->
                            val resource = filteredResources[idx]
                            val accent = when {
                                resource.origin == ResourceOrigin.MANUAL -> colors.coral
                                idx % 3 == 0 -> colors.seafoam
                                idx % 3 == 1 -> colors.marigold
                                else -> colors.periwinkle
                            }
                            FirmwareCatalogCard(
                                resource = resource,
                                accentColor = accent,
                                selected = resource.id == state.selectedResource?.id,
                                matchesConnectedBoard = state.detectedChip != null && resource.chip == state.detectedChip,
                                isPinnedOffline = resource.id in state.pinnedFieldKitIds,
                                isPinning = state.pinningResourceId == resource.id,
                                onTogglePin = { onToggleFieldKitPin(resource) },
                                onShare = { shareTargetResource = resource },
                                onClick = {
                                    onSelectResource(resource.id)
                                    selectedTab = SparkletTab.DECK
                                },
                                onDelete = if (resource.origin == ResourceOrigin.MANUAL) {
                                    { onDeleteManualResource(resource.id) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }

                SparkletTab.CONSOLE -> {
                    item {
                        AtomicSectionHeader(
                            title = "Interactive Serial Console & 1950s CRT Scope",
                            starColor = colors.periwinkle,
                        )
                    }
                    item {
                        SerialMonitorPanel(
                            selectedBoard = state.selectedBoard,
                            monitorBaudRate = state.monitorBaudRate,
                            viewMode = serialViewMode,
                            onSelectViewMode = { serialViewMode = it },
                            isMonitoring = state.isMonitoringSerial,
                            isFlashing = state.isFlashing,
                            lines = state.serialLines,
                            plotterChannels = state.plotterChannels,
                            onSelectMonitorBaud = onSelectMonitorBaudRate,
                            onToggleMonitor = onToggleSerialMonitor,
                            onSendCommand = onSendSerialCommand,
                            onExportLog = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                logExportCreator.launch("sparklet-serial-$stamp.txt")
                            },
                            onResetBoard = onResetBoard,
                            onClear = onClearSerialLog,
                            onClearPlotter = onClearPlotter,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Support Tools, Diagnostics & Lab Utilities",
                            starColor = colors.seafoam,
                        )
                    }
                    item {
                        SupportToolsAndLabPanel(
                            editionBadge = state.editionBadge,
                            webhooksSupported = state.webhooksSupported,
                            webhookActive = state.webhookEnabled && state.webhookUrl.isNotBlank(),
                            onOpenUsbDiagnostics = {
                                onRefreshUsbDiagnostics()
                                showSupportDiagnosticsDialog = true
                            },
                            onOpenTelemetryMap = { showTelemetryDialog = true },
                            onOpenFsExtractor = { showFsExtractorDialog = true },
                            onOpenWebhooks = { showWebhookDialog = true },
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Mission Log (Flash History)",
                            starColor = colors.sage,
                        )
                    }
                    item {
                        MissionLogPanel(
                            entries = state.flashHistory,
                            onClear = onClearFlashHistory,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Sparklet App Updates",
                            starColor = colors.coral,
                        )
                    }
                    item {
                        AppUpdatesPanel(
                            updateMode = state.appUpdateMode,
                            checkOnStartup = state.appUpdateCheckOnStartup,
                            updateInterval = state.appUpdateInterval,
                            selfUpdateInstallSupported = state.selfUpdateInstallSupported,
                            isChecking = state.isCheckingAppUpdate,
                            isDownloading = state.isDownloadingAppUpdate,
                            updateAvailable = state.appUpdateAvailable,
                            statusText = state.appUpdateStatus,
                            onSelectMode = onSetAppUpdateMode,
                            onSetCheckOnStartup = onSetAppUpdateCheckOnStartup,
                            onSelectInterval = onSetAppUpdateInterval,
                            onCheckNow = onCheckForAppUpdates,
                            onOpenUpdateDialog = { showUpdateDialog = true },
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "Retro Feedback & Display Fonts",
                            starColor = colors.coral,
                        )
                    }
                    item {
                        RetroPreferencesPanel(
                            soundEnabled = state.soundEnabled,
                            hapticsEnabled = state.hapticsEnabled,
                            onSetSoundEnabled = onSetSoundEnabled,
                            onSetHapticsEnabled = onSetHapticsEnabled,
                        )
                    }
                    item {
                        FontSelectorPanel(
                            selectedPreset = state.fontPreset,
                            onSelectPreset = onSelectFontPreset,
                        )
                    }
                    item {
                        AtomicSectionHeader(
                            title = "1950s Dusty Pigment Swatches",
                            starColor = colors.marigold,
                        )
                    }
                    item {
                        ColorSwatchesPanel()
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SupportToolsAndLabPanel(
    editionBadge: String,
    webhooksSupported: Boolean,
    webhookActive: Boolean,
    onOpenUsbDiagnostics: () -> Unit,
    onOpenTelemetryMap: () -> Unit,
    onOpenFsExtractor: () -> Unit,
    onOpenWebhooks: () -> Unit,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.seafoam) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Workshop Diagnostics & Converters",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            DustyTagPill(
                text = editionBadge,
                accentColor = if (webhooksSupported) colors.coral else colors.sage,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Diagnose USB-C OTG drivers & cables, export redacted support bundles, convert WiGLE/NMEA telemetry to KML/GeoJSON, and inspect SPIFFS/LittleFS/NVS dumps.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = "USB & Support",
                onClick = onOpenUsbDiagnostics,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "KML / GeoJSON",
                onClick = onOpenTelemetryMap,
                containerColor = colors.periwinkle,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = "FS / NVS Inspect",
                onClick = onOpenFsExtractor,
                containerColor = colors.plum,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            if (webhooksSupported) {
                RetroPushButton(
                    label = if (webhookActive) "Webhooks ★ ON" else "Webhooks",
                    onClick = onOpenWebhooks,
                    containerColor = if (webhookActive) colors.coral else colors.marigold,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.3.dp, colors.sage, RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "F-DROID FOSS • NO WEBHOOKS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.sage,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppUpdatesPanel(
    updateMode: AppUpdateMode,
    checkOnStartup: Boolean,
    updateInterval: AppUpdateInterval,
    selfUpdateInstallSupported: Boolean,
    isChecking: Boolean,
    isDownloading: Boolean,
    updateAvailable: Boolean,
    statusText: String,
    onSelectMode: (AppUpdateMode) -> Unit,
    onSetCheckOnStartup: (Boolean) -> Unit,
    onSelectInterval: (AppUpdateInterval) -> Unit,
    onCheckNow: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val availableModes = if (selfUpdateInstallSupported) {
        AppUpdateMode.entries
    } else {
        listOf(AppUpdateMode.MANUAL, AppUpdateMode.AUTO_CHECK)
    }
    val autoEnabled = updateMode != AppUpdateMode.MANUAL

    RetroPanelCard(accentColor = if (updateAvailable) colors.coral else colors.periwinkle) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "App Update Policy",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            DustyTagPill(
                text = if (updateAvailable) "UPDATE READY" else updateMode.shortLabel.uppercase(Locale.US),
                accentColor = if (updateAvailable) colors.coral else colors.periwinkle,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = statusText.ifBlank {
                if (selfUpdateInstallSupported) {
                    "Manual by default. Opt in to automatic checks or automatic download & install on startup and every 6h, 12h, 24h, or weekly."
                } else {
                    "Manual by default. F-Droid edition supports opt-in automatic checks and opens GitHub Releases for installation."
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            availableModes.forEach { mode ->
                val selected = updateMode == mode
                val chipShape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(chipShape)
                        .background(
                            if (selected) colors.periwinkle.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(
                            width = if (selected) 1.8.dp else 1.2.dp,
                            color = if (selected) colors.periwinkle else colors.panelBorder,
                            shape = chipShape,
                        )
                        .clickable { onSelectMode(mode) }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (autoEnabled) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Schedule (${updateInterval.label})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val pillShape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(
                            if (checkOnStartup) colors.seafoam.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(
                            width = 1.2.dp,
                            color = if (checkOnStartup) colors.seafoam else colors.panelBorder,
                            shape = pillShape,
                        )
                        .clickable { onSetCheckOnStartup(!checkOnStartup) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (checkOnStartup) "On Startup: ON" else "On Startup: OFF",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (checkOnStartup) colors.seafoam else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                AppUpdateInterval.entries.forEach { interval ->
                    val sel = interval == updateInterval
                    val chipShape = RoundedCornerShape(8.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(chipShape)
                            .background(
                                if (sel) colors.seafoam.copy(alpha = 0.22f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                            )
                            .border(
                                width = if (sel) 1.5.dp else 1.dp,
                                color = if (sel) colors.seafoam else colors.panelBorder,
                                shape = chipShape,
                            )
                            .clickable { onSelectInterval(interval) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = interval.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = when {
                    isDownloading -> "Downloading..."
                    isChecking -> "Checking..."
                    else -> "Check Now"
                },
                onClick = onCheckNow,
                enabled = !isChecking && !isDownloading,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = if (updateAvailable) "Review Update" else "Update Manager",
                onClick = onOpenUpdateDialog,
                containerColor = if (updateAvailable) colors.coral else colors.marigold,
                contentColor = if (updateAvailable) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SparkletTopHeader(
    editionBadge: String,
    isFullEdition: Boolean,
    isDarkTheme: Boolean,
    updateAvailable: Boolean,
    onToggleTheme: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val gridColor = colors.seafoam.copy(alpha = if (isDarkTheme) 0.16f else 0.13f)
    val arcColor = colors.marigold.copy(alpha = if (isDarkTheme) 0.24f else 0.28f)
    val accentRailColor = colors.coral

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    // Subtle 1950s observatory blueprint coordinate grid
                    val spacing = 18.dp.toPx()
                    var x = spacing
                    while (x < size.width) {
                        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8.dp.toPx())
                        x += spacing
                    }
                    var y = spacing
                    while (y < size.height) {
                        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8.dp.toPx())
                        y += spacing
                    }
                    // Sweeping orbital radar range arcs anchored off top-right
                    val radarOrigin = Offset(size.width * 0.92f, size.height * 0.22f)
                    drawCircle(arcColor, radius = 58.dp.toPx(), center = radarOrigin, style = Stroke(width = 1.2.dp.toPx()))
                    drawCircle(gridColor.copy(alpha = 0.30f), radius = 94.dp.toPx(), center = radarOrigin, style = Stroke(width = 1.dp.toPx()))
                    // Crisp machined bottom bezel twin-rail
                    drawLine(colors.panelBorder, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), strokeWidth = 1.6.dp.toPx())
                    drawLine(accentRailColor.copy(alpha = 0.85f), Offset(0f, size.height - 4.dp.toPx()), Offset(size.width * 0.36f, size.height - 4.dp.toPx()), strokeWidth = 2.dp.toPx())
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    SparkletRocketEmblem(size = 46.dp)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "SPARKLET",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            DustyTagPill(
                                text = editionBadge,
                                accentColor = if (isFullEdition) colors.coral else colors.sage,
                            )
                        }
                        Text(
                            text = if (isDarkTheme) "SPUTNIK NIGHT CONSOLE" else "OBSERVATORY BLUEPRINT LAB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val toggleShape = RoundedCornerShape(8.dp)
                    Row(
                        modifier = Modifier
                            .clip(toggleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.4.dp, colors.panelBorder, toggleShape)
                            .clickable(onClick = onToggleTheme)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle Observatory light or dark theme",
                            tint = colors.marigold,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (isDarkTheme) "LAB DAY" else "ORBIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    if (updateAvailable) {
                        Box(
                            modifier = Modifier
                                .clip(toggleShape)
                                .background(colors.coral)
                                .border(1.4.dp, colors.coral, toggleShape)
                                .clickable(onClick = onOpenUpdates)
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "★ UPD",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(1.6.dp, colors.marigold, CircleShape)
                                .clickable(onClick = onOpenUpdates),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "↑",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.marigold,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.8.dp, colors.seafoam, CircleShape)
                            .clickable(onClick = onOpenHelp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "?",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.seafoam,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RetroTabStrip(
    selectedTab: SparkletTab,
    onSelectTab: (SparkletTab) -> Unit,
) {
    val colors = SparkletTheme.colors
    val containerShape = RoundedCornerShape(10.dp)
    val tabShape = RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.4.dp, colors.panelBorder, containerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SparkletTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(tabShape)
                    .background(if (selected) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.3.dp, colors.panelBorder, tabShape)
                        else Modifier,
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(top = 9.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tab.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (selected) colors.coral else Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun UsbHardwarePanel(
    boards: List<ConnectedUsbBoard>,
    selectedBoard: ConnectedUsbBoard?,
    chipInfo: EspChipInfo?,
    detectedChip: Esp32ChipFamily?,
    baudRate: Int,
    manualBootMode: Boolean,
    loadedRamStubLabel: String?,
    boardSettingsSummary: String,
    batchSummary: String?,
    isFlashing: Boolean,
    onScanUsb: () -> Unit,
    onSelectBoard: (Int) -> Unit,
    onRequestPermission: (ConnectedUsbBoard) -> Unit,
    onSelectBaudRate: (Int) -> Unit,
    onSetManualBootMode: (Boolean) -> Unit,
    onProbeBoard: () -> Unit,
    onForceReset: () -> Unit,
    onOpenBoardSettings: () -> Unit,
    onOpenBatchDialog: () -> Unit,
    onEraseNvs: () -> Unit,
    onEraseFullFlash: () -> Unit,
    onOpenBackupDialog: () -> Unit,
    onOpenImprovWifi: () -> Unit,
    onOpenWifiOta: () -> Unit,
    onPickRamStub: () -> Unit,
    onClearRamStub: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry

    RetroPanelCard(accentColor = colors.seafoam) {
        val lampColor = when {
            selectedBoard == null -> colors.terracotta
            !selectedBoard.hasPermission -> colors.marigold
            isFlashing -> colors.marigold
            else -> colors.sage
        }
        val lampLabel = when {
            selectedBoard == null -> "No USB-C Board Attached"
            !selectedBoard.hasPermission -> "USB Permission Required"
            isFlashing -> "USB-C Link Busy"
            else -> "USB-C OTG Ready"
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusJewelLamp(
                color = lampColor,
                label = lampLabel,
                pulsing = selectedBoard != null,
            )
            if (detectedChip != null) {
                DustyTagPill(text = detectedChip.label, accentColor = colors.periwinkle)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MiniPowerToolChip(
                label = "Board Settings",
                accent = colors.periwinkle,
                enabled = !isFlashing,
                onClick = onOpenBoardSettings,
            )
            MiniPowerToolChip(
                label = if (batchSummary != null) "Batch: $batchSummary" else "Batch Mode",
                accent = if (batchSummary != null) colors.coral else colors.marigold,
                enabled = !isFlashing,
                onClick = onOpenBatchDialog,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "PROFILE: $boardSettingsSummary",
            style = telemetry.hexCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))

        if (selectedBoard == null) {
            Text(
                text = "Plug an ESP32/ESP8266 board via USB-C OTG, or push updates wirelessly over Wi-Fi OTA.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Supports ESP32, S2, S3, C2, C3, C5, C6, C61, H2, P4 & ESP8266 over native USB, CP210x, CH340, and FTDI.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RetroPushButton(
                    label = "Scan USB-C",
                    onClick = onScanUsb,
                    containerColor = colors.seafoam,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.weight(1f),
                )
                RetroPushButton(
                    label = "Wi-Fi OTA",
                    onClick = onOpenWifiOta,
                    enabled = !isFlashing,
                    containerColor = colors.periwinkle,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            if (boards.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    boards.forEach { board ->
                        val active = board.deviceId == selectedBoard.deviceId
                        val shape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) colors.periwinkle else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .border(1.3.dp, colors.panelBorder, shape)
                                .clickable { onSelectBoard(board.deviceId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = board.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Text(
                text = selectedBoard.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${selectedBoard.bridgeLabel} • ${selectedBoard.vidPidHex}",
                style = telemetry.hexCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (chipInfo != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.2.dp, colors.panelBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = chipInfo.summaryLine(),
                        style = telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "FLASH BAUD",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SupportedFlashBaudRates.forEach { rate ->
                        val active = rate == baudRate
                        val shape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) colors.marigold else MaterialTheme.colorScheme.surfaceContainer,
                                )
                                .border(1.2.dp, colors.panelBorder, shape)
                                .clickable(enabled = !isFlashing) { onSelectBaudRate(rate) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "$rate",
                                style = telemetry.hexCaption,
                                color = if (active) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Manual Boot Mode & RAM Stub status row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RetroToggleChip(
                    label = if (manualBootMode) "Manual BOOT ON" else "Auto-Reset DTR",
                    checked = manualBootMode,
                    accentColor = colors.marigold,
                    enabled = !isFlashing,
                    onToggle = { onSetManualBootMode(!manualBootMode) },
                    modifier = Modifier.weight(1f),
                )
                RetroToggleChip(
                    label = if (loadedRamStubLabel != null) "RAM Stub ★" else "Load RAM Stub",
                    checked = loadedRamStubLabel != null,
                    accentColor = colors.plum,
                    enabled = !isFlashing,
                    onToggle = { if (loadedRamStubLabel != null) onClearRamStub() else onPickRamStub() },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!selectedBoard.hasPermission) {
                RetroPushButton(
                    label = "Grant USB-C Permission",
                    onClick = { onRequestPermission(selectedBoard) },
                    containerColor = colors.marigold,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RetroPushButton(
                        label = "Probe Chip",
                        onClick = onProbeBoard,
                        enabled = !isFlashing,
                        containerColor = colors.periwinkle,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    RetroPushButton(
                        label = "Improv Wi-Fi",
                        onClick = onOpenImprovWifi,
                        enabled = !isFlashing,
                        containerColor = colors.seafoam,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MiniPowerToolChip(
                        label = "Force Reset",
                        accent = colors.coral,
                        enabled = !isFlashing,
                        onClick = onForceReset,
                    )
                    MiniPowerToolChip(
                        label = "Wi-Fi OTA",
                        accent = colors.seafoam,
                        enabled = !isFlashing,
                        onClick = onOpenWifiOta,
                    )
                    MiniPowerToolChip(
                        label = "Wipe NVS",
                        accent = colors.marigold,
                        enabled = !isFlashing,
                        onClick = onEraseNvs,
                    )
                    MiniPowerToolChip(
                        label = "Erase All",
                        accent = colors.terracotta,
                        enabled = !isFlashing,
                        onClick = onEraseFullFlash,
                    )
                    MiniPowerToolChip(
                        label = "Backup .bin",
                        accent = colors.plum,
                        enabled = !isFlashing,
                        onClick = onOpenBackupDialog,
                    )
                    MiniPowerToolChip(
                        label = "Rescan USB",
                        accent = colors.chromeRim,
                        enabled = !isFlashing,
                        onClick = onScanUsb,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPowerToolChip(
    label: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(accent.copy(alpha = if (colors.isDark) 0.24f else 0.16f))
            .border(1.3.dp, if (enabled) accent else colors.chromeRim, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun FlashDeckPanel(
    selectedBoard: ConnectedUsbBoard?,
    selectedResource: Esp32Resource?,
    state: SparkletUiState,
    onSetEraseNvsBeforeFlash: (Boolean) -> Unit,
    onSetVerifyMd5AfterFlash: (Boolean) -> Unit,
    onInspectBinary: () -> Unit,
    onExportForSd: (Esp32Resource) -> Unit,
    onShareProfile: (Esp32Resource) -> Unit,
    onFlash: () -> Unit,
    onCancel: () -> Unit,
    onOpenCatalog: () -> Unit,
    onOpenAddManual: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val progress = state.flashProgress
    val pct = (progress.fraction * 100).toInt()

    RetroPanelCard(accentColor = colors.coral) {
        if (selectedResource == null) {
            Text(
                text = "No firmware selected yet.",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RetroPushButton(
                    label = "Browse DB",
                    onClick = onOpenCatalog,
                    containerColor = colors.seafoam,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.weight(1f),
                )
                RetroPushButton(
                    label = "+ Add File",
                    onClick = onOpenAddManual,
                    containerColor = colors.coral,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
            return@RetroPanelCard
        }

        val isOfflineCached = selectedResource.id in state.pinnedFieldKitIds

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = selectedResource.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            DustyTagPill(text = selectedResource.chip.label, accentColor = colors.periwinkle)
        }

        Spacer(modifier = Modifier.height(4.dp))
        val sizePart = selectedResource.formattedSize().let { if (it.isNotEmpty()) " • $it" else "" }
        val srcLabel = when {
            isOfflineCached -> "FIELD KIT OFFLINE ★"
            selectedResource.sourceType == ResourceSourceType.LOCAL_BINARY -> "LOCAL .BIN"
            else -> "HTTPS"
        }
        val licensePart = selectedResource.license.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
        val boardPart = selectedResource.boardModel.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
        Text(
            text = "${selectedResource.version}$sizePart$boardPart • $srcLabel$licensePart",
            style = telemetry.hexCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (selectedResource.isMultiPart) {
                "MULTI-PART (${selectedResource.resolvedSegments().size}): ${selectedResource.offsetSummary()}"
            } else {
                "OFFSET: ${selectedResource.flashOffset}"
            },
            style = telemetry.hexCaption,
            color = if (selectedResource.isMultiPart) colors.plum else colors.seafoam,
        )

        if (state.detectedChip != null && state.detectedChip != selectedResource.chip) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Note: Connected board probed as ${state.detectedChip.label}, while selected firmware targets ${selectedResource.chip.label}.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.terracotta,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroToggleChip(
                label = "Wipe NVS First",
                checked = state.eraseNvsBeforeFlash,
                accentColor = colors.marigold,
                enabled = !state.isFlashing,
                onToggle = { onSetEraseNvsBeforeFlash(!state.eraseNvsBeforeFlash) },
                modifier = Modifier.weight(1f),
            )
            RetroToggleChip(
                label = "Verify Flash MD5",
                checked = state.verifyMd5AfterFlash,
                accentColor = colors.sage,
                enabled = !state.isFlashing,
                onToggle = { onSetVerifyMd5AfterFlash(!state.verifyMd5AfterFlash) },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = progress.message.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (progress.stage == FlashStage.ERROR) {
                    colors.terracotta
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = "$pct%",
                style = telemetry.readoutMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        OscilloscopeFlashMeter(progress = progress.fraction)

        Spacer(modifier = Modifier.height(14.dp))
        if (state.isFlashing) {
            RetroPushButton(
                label = "Cancel Operation",
                onClick = onCancel,
                containerColor = colors.terracotta,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val canFlash = selectedBoard != null && selectedBoard.hasPermission
            RetroPushButton(
                label = if (canFlash) "Flash ESP32 via USB-C" else "Connect USB-C Board to Flash",
                onClick = onFlash,
                enabled = canFlash,
                containerColor = colors.coral,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = if (state.isInspectingBinary) "Inspecting..." else "Inspect .bin",
                onClick = onInspectBinary,
                enabled = !state.isFlashing && !state.isInspectingBinary,
                containerColor = colors.periwinkle,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = if (state.isExportingSd) "Saving SD..." else "Save for SD",
                onClick = { onExportForSd(selectedResource) },
                enabled = !state.isFlashing && !state.isExportingSd,
                containerColor = colors.sage,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "Share QR",
                onClick = { onShareProfile(selectedResource) },
                enabled = !state.isFlashing,
                containerColor = colors.marigold,
                contentColor = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = "Switch Firmware",
                onClick = onOpenCatalog,
                enabled = !state.isFlashing,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "+ Manual Build",
                onClick = onOpenAddManual,
                enabled = !state.isFlashing,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RetroToggleChip(
    label: String,
    checked: Boolean,
    accentColor: Color,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                if (checked) accentColor.copy(alpha = if (colors.isDark) 0.28f else 0.22f)
                else MaterialTheme.colorScheme.surfaceContainer,
            )
            .border(
                width = 1.3.dp,
                color = if (checked) accentColor else colors.panelBorder.copy(alpha = 0.5f),
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (checked) "★" else "○",
            style = MaterialTheme.typography.labelSmall,
            color = if (checked) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecentTelemetryStrip(
    lines: List<String>,
    onOpenConsole: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    RetroPanelCard(
        modifier = Modifier.clickable(onClick = onOpenConsole),
        contentPadding = PaddingValues(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            lines.forEach { line ->
                Text(
                    text = line,
                    style = telemetry.hexCaption,
                    color = severityColor(line),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "TAP FOR SERIAL CONSOLE, CRT SCOPE & MISSION LOG →",
                style = MaterialTheme.typography.labelSmall,
                color = colors.seafoam,
            )
        }
    }
}

@Composable
private fun CatalogHeaderBar(
    status: String,
    generatedAt: String,
    isSyncing: Boolean,
    fieldKitCount: Int,
    fieldKitBytes: Long,
    onSync: () -> Unit,
    onAddByHand: () -> Unit,
    onImportManifest: () -> Unit,
    onImportProfileJson: () -> Unit,
    onClearFieldKit: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val fieldKitLabel = if (fieldKitBytes > 0L) {
        val mb = fieldKitBytes / (1024f * 1024f)
        "Field Kit: $fieldKitCount pinned (${"%.1f".format(mb)} MB)"
    } else {
        "Field Kit: Tap bookmark on any build for offline flashing"
    }

    RetroPanelCard(accentColor = colors.marigold, contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (generatedAt.isNotBlank()) {
                    Text(
                        text = "DB SNAPSHOT: ${generatedAt.replace("T", " ").removeSuffix("Z")} UTC",
                        style = SparkletTheme.telemetry.hexCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onSync, enabled = !isSyncing) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Sync live firmware catalog",
                    tint = colors.seafoam,
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = fieldKitLabel,
                style = MaterialTheme.typography.labelSmall,
                color = colors.plum,
                modifier = Modifier.weight(1f),
            )
            if (fieldKitCount > 0) {
                Text(
                    text = "CLEAR",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.terracotta,
                    modifier = Modifier.clickable(onClick = onClearFieldKit),
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = if (isSyncing) "Syncing..." else "Sync DB",
                onClick = onSync,
                enabled = !isSyncing,
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "+ By Hand",
                onClick = onAddByHand,
                containerColor = colors.coral,
                contentColor = MaterialTheme.colorScheme.onSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = "Manifest URL",
                onClick = onImportManifest,
                enabled = !isSyncing,
                containerColor = colors.plum,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "Import .json",
                onClick = onImportProfileJson,
                containerColor = colors.periwinkle,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CatalogSearchAndFilters(
    query: String,
    onQueryChange: (String) -> Unit,
    activeFilter: String,
    onFilterChange: (String) -> Unit,
    activeBoardModel: String,
    onBoardModelChange: (String) -> Unit,
    detectedChip: Esp32ChipFamily?,
) {
    val colors = SparkletTheme.colors
    val filters = buildList {
        add("ALL" to "ALL")
        if (detectedChip != null) {
            add("MATCH_BOARD" to "★ MATCH ${detectedChip.label}")
        }
        add("FIELD_KIT" to "FIELD KIT")
        add("MANUAL" to "MANUAL")
        add("ESP32" to "ESP32")
        add("ESP32-S3" to "ESP32-S3")
        add("ESP32-C3" to "ESP32-C3")
        add("ESP32-C5" to "ESP32-C5")
        add("ESP32-C6" to "ESP32-C6")
        add("ESP32-S2" to "ESP32-S2")
        add("ESP32-P4" to "ESP32-P4")
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            placeholder = { Text("Search WLED, M5Launcher, CYD, Meshtastic, ESPHome...") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.seafoam,
                unfocusedBorderColor = colors.panelBorder,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            filters.forEach { (key, label) ->
                val selected = key == activeFilter
                val shape = RoundedCornerShape(50)
                val pillBg = when {
                    selected -> colors.seafoam
                    key == "MATCH_BOARD" -> colors.sage.copy(alpha = 0.25f)
                    else -> MaterialTheme.colorScheme.surfaceContainer
                }
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(pillBg)
                        .border(1.3.dp, colors.panelBorder, shape)
                        .clickable { onFilterChange(key) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Hardware Board Model filter strip (inspired by ESP Terminator board picker)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DefaultBoardModels.forEach { board ->
                val selected = board == activeBoardModel
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) colors.periwinkle else MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.2.dp, colors.panelBorder, shape)
                        .clickable { onBoardModelChange(board) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = board.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FirmwareCatalogCard(
    resource: Esp32Resource,
    accentColor: Color,
    selected: Boolean,
    matchesConnectedBoard: Boolean,
    isPinnedOffline: Boolean,
    isPinning: Boolean,
    onTogglePin: () -> Unit,
    onShare: () -> Unit,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(
        modifier = Modifier.clickable(onClick = onClick),
        accentColor = if (selected) accentColor else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = resource.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = onShare, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = "Share profile QR",
                        tint = colors.marigold,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onTogglePin,
                    enabled = !isPinning,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = if (isPinnedOffline) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isPinnedOffline) "Remove from Field Kit cache" else "Pin to Field Kit offline cache",
                        tint = if (isPinnedOffline) colors.plum else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove custom ESP32 resource",
                            tint = colors.terracotta,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        val boardSuffix = resource.boardModel.takeIf { it.isNotBlank() && it != "Generic DevKit" }?.let { " • $it" } ?: ""
        Text(
            text = if (resource.isMultiPart) {
                "${resource.version}$boardSuffix • ${resource.resolvedSegments().size} parts (${resource.offsetSummary()})"
            } else {
                "${resource.version}$boardSuffix • ${resource.flashOffset}"
            },
            style = SparkletTheme.telemetry.hexCaption,
            color = if (resource.isMultiPart) colors.plum else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = resource.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DustyTagPill(text = resource.chip.label, accentColor = accentColor)
                if (matchesConnectedBoard) {
                    DustyTagPill(text = "Matches Board", accentColor = colors.sage)
                }
                if (isPinnedOffline) {
                    DustyTagPill(text = "Field Kit ★", accentColor = colors.plum)
                } else if (isPinning) {
                    DustyTagPill(text = "Caching...", accentColor = colors.marigold)
                }
                if (resource.isMultiPart) {
                    DustyTagPill(text = "${resource.resolvedSegments().size} Parts", accentColor = colors.plum)
                }
                DustyTagPill(text = resource.category, accentColor = colors.rose)
                if (resource.origin == ResourceOrigin.MANUAL) {
                    DustyTagPill(text = "Manual", accentColor = colors.marigold)
                } else if (resource.license.isNotBlank()) {
                    DustyTagPill(text = resource.license, accentColor = colors.sage)
                }
            }
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = resource.formattedSize().ifEmpty { resource.updatedLabel },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SerialMonitorPanel(
    selectedBoard: ConnectedUsbBoard?,
    monitorBaudRate: Int,
    viewMode: SerialViewMode,
    onSelectViewMode: (SerialViewMode) -> Unit,
    isMonitoring: Boolean,
    isFlashing: Boolean,
    lines: List<String>,
    plotterChannels: Map<String, List<Float>>,
    onSelectMonitorBaud: (Int) -> Unit,
    onToggleMonitor: () -> Unit,
    onSendCommand: (String, Boolean) -> Unit,
    onExportLog: () -> Unit,
    onResetBoard: () -> Unit,
    onClear: () -> Unit,
    onClearPlotter: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    var commandInput by remember { mutableStateOf("") }

    RetroPanelCard(accentColor = colors.periwinkle) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusJewelLamp(
                color = if (isMonitoring) colors.sage else colors.chromeRim,
                label = if (isMonitoring) "UART Live @ $monitorBaudRate" else "Monitor Standby",
                pulsing = isMonitoring,
            )
            Text(
                text = "${lines.size} lines",
                style = telemetry.hexCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Text / CRT Oscilloscope / Split selector
        val modeShape = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(modeShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.3.dp, colors.panelBorder, modeShape)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SerialViewMode.entries.forEach { mode ->
                val active = mode == viewMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(modeShape)
                        .background(if (active) colors.periwinkle else Color.Transparent)
                        .clickable { onSelectViewMode(mode) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BAUD:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SupportedMonitorBaudRates.forEach { rate ->
                val active = rate == monitorBaudRate
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (active) colors.periwinkle else MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.2.dp, colors.panelBorder, shape)
                        .clickable { onSelectMonitorBaud(rate) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "$rate",
                        style = telemetry.hexCaption,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (viewMode == SerialViewMode.PLOTTER || viewMode == SerialViewMode.SPLIT) {
            Spacer(modifier = Modifier.height(10.dp))
            RetroOscilloscopePlotter(channels = plotterChannels)
            if (plotterChannels.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        text = "CLEAR SCOPE",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.terracotta,
                        modifier = Modifier.clickable(onClick = onClearPlotter),
                    )
                }
            }
        }

        if (viewMode == SerialViewMode.TEXT || viewMode == SerialViewMode.SPLIT) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (viewMode == SerialViewMode.SPLIT) 155.dp else 220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.4.dp, colors.panelBorder, RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val visible = lines.takeLast(if (viewMode == SerialViewMode.SPLIT) 9 else 13)
                    if (visible.isEmpty()) {
                        Text(
                            text = "Serial console idle. Connect an ESP32 over USB-C and tap Start UART.",
                            style = telemetry.hexCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        visible.forEach { line ->
                            Text(
                                text = line,
                                style = telemetry.hexCaption,
                                color = severityColor(line),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                placeholder = { Text("Send UART command (AT, REPL, Tasmota...)") },
                singleLine = true,
                textStyle = telemetry.hexCaption,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.seafoam,
                    unfocusedBorderColor = colors.panelBorder,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                modifier = Modifier.weight(1f),
            )
            RetroPushButton(
                label = "Send",
                onClick = {
                    if (commandInput.isNotEmpty()) {
                        onSendCommand(commandInput, true)
                        commandInput = ""
                    }
                },
                enabled = isMonitoring && commandInput.isNotEmpty(),
                containerColor = colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DefaultSerialMacros.forEach { macro ->
                MiniPowerToolChip(
                    label = macro.label,
                    accent = colors.periwinkle,
                    enabled = isMonitoring,
                    onClick = { onSendCommand(macro.command, macro.appendNewline) },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroPushButton(
                label = if (isMonitoring) "Stop UART" else "Start UART",
                onClick = onToggleMonitor,
                enabled = selectedBoard != null && selectedBoard.hasPermission && !isFlashing,
                containerColor = if (isMonitoring) colors.coral else colors.seafoam,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(1.2f),
            )
            RetroPushButton(
                label = "Reset",
                onClick = onResetBoard,
                enabled = selectedBoard != null && selectedBoard.hasPermission && !isFlashing,
                containerColor = colors.marigold,
                contentColor = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.weight(0.75f),
            )
            RetroPushButton(
                label = "Export",
                onClick = onExportLog,
                enabled = lines.isNotEmpty(),
                containerColor = colors.plum,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.weight(0.75f),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        RetroPushButton(
            label = "Clear Console & Scope",
            onClick = onClear,
            enabled = lines.isNotEmpty() || plotterChannels.isNotEmpty(),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MissionLogPanel(
    entries: List<FlashHistoryEntry>,
    onClear: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val fmt = remember { SimpleDateFormat("MMM d HH:mm", Locale.US) }

    RetroPanelCard(accentColor = colors.sage) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${entries.size} Logged Mission${if (entries.size == 1) "" else "s"}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (entries.isNotEmpty()) {
                Text(
                    text = "CLEAR LOG",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.terracotta,
                    modifier = Modifier.clickable(onClick = onClear),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (entries.isEmpty()) {
            Text(
                text = "Your past USB-C flashes, Wi-Fi OTAs, erases, backups, and Improv sessions will be logged here with board MAC & MD5 verification status.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.take(8).forEach { entry ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.2.dp, colors.panelBorder, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (entry.success) "★" else "✕"} ${entry.action}: ${entry.firmwareName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (entry.success) MaterialTheme.colorScheme.onSurface else colors.terracotta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = fmt.format(Date(entry.timestampMs)),
                                style = telemetry.hexCaption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${entry.chipLabel} • ${entry.macAddress}" +
                                (if (entry.md5Verified) " • MD5 OK" else ""),
                            style = telemetry.hexCaption,
                            color = colors.seafoam,
                        )
                        if (entry.detail.isNotBlank()) {
                            Text(
                                text = entry.detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RetroPreferencesPanel(
    soundEnabled: Boolean,
    hapticsEnabled: Boolean,
    onSetSoundEnabled: (Boolean) -> Unit,
    onSetHapticsEnabled: (Boolean) -> Unit,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.marigold) {
        Text(
            text = "1950s Console Feedback",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Synthesized bakelite clicks, space-age completion chime, and tactile button haptics.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RetroToggleChip(
                label = if (soundEnabled) "Space Chimes ON" else "Sound Muted",
                checked = soundEnabled,
                accentColor = colors.seafoam,
                enabled = true,
                onToggle = { onSetSoundEnabled(!soundEnabled) },
                modifier = Modifier.weight(1f),
            )
            RetroToggleChip(
                label = if (hapticsEnabled) "Tactile Haptics ON" else "Haptics OFF",
                checked = hapticsEnabled,
                accentColor = colors.coral,
                enabled = true,
                onToggle = { onSetHapticsEnabled(!hapticsEnabled) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun severityColor(line: String): Color {
    val colors = SparkletTheme.colors
    return when (SerialLogFormatter.classify(line)) {
        SerialLogSeverity.ERROR -> colors.terracotta
        SerialLogSeverity.WARN -> colors.marigold
        SerialLogSeverity.INFO -> colors.sage
        SerialLogSeverity.DEBUG -> colors.periwinkle
        SerialLogSeverity.DEFAULT -> MaterialTheme.colorScheme.onSurface
    }
}

@Composable
private fun FontSelectorPanel(
    selectedPreset: SparkletFontPreset,
    onSelectPreset: (SparkletFontPreset) -> Unit,
) {
    val colors = SparkletTheme.colors
    RetroPanelCard(accentColor = colors.coral) {
        Text(
            text = "Retro Display Typeface",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))
        SparkletFontPreset.entries.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { preset ->
                    val selected = preset == selectedPreset
                    val cardShape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cardShape)
                            .background(
                                if (selected) {
                                    colors.seafoam.copy(alpha = if (colors.isDark) 0.28f else 0.18f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                            .border(
                                width = if (selected) 2.dp else 1.2.dp,
                                color = if (selected) colors.seafoam else colors.panelBorder,
                                shape = cardShape,
                            )
                            .clickable { onSelectPreset(preset) }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (selected) {
                                AtomicStarburst(color = colors.coral, size = 14.dp)
                            }
                        }
                        Text(
                            text = preset.tagline,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchesPanel() {
    val colors = SparkletTheme.colors
    val swatches = listOf(
        Triple("Dusty Cobalt", "Blueprint Primary", colors.seafoam),
        Triple("Rocket Tangerine", "Flash Rocker", colors.coral),
        Triple("Oscilloscope Citron", "Radar / Scale", colors.marigold),
        Triple("Ion Violet", "USB-C Telemetry", colors.periwinkle),
        Triple("Transistor Berry", "Status Tags", colors.rose),
        Triple("CRT Jade", "Verified Lamp", colors.sage),
        Triple("Signal Crimson", "Fault Alert", colors.terracotta),
        Triple("Indigo Slate", "Partition Map", colors.plum),
    )

    RetroPanelCard(accentColor = colors.marigold) {
        swatches.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { (name, role, swatchColor) ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.2.dp, colors.panelBorder, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(swatchColor)
                                .border(1.2.dp, colors.panelBorder, RoundedCornerShape(6.dp)),
                        )
                        Column {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = role,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
