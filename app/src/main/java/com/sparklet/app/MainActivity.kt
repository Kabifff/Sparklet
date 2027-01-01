// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.sparklet.app.ui.feedback.LocalRetroFeedback
import com.sparklet.app.ui.main.SparkletMainScreen
import com.sparklet.app.ui.theme.SparkletTheme

class MainActivity : ComponentActivity() {
    private lateinit var controller: SparkletController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = SparkletController(applicationContext)
        handleIncomingIntent(intent)

        setContent {
            val state by controller.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }

            // Launch Android system package installer automatically when a verified APK update is ready (Full Edition)
            LaunchedEffect(state.pendingApkInstallPath) {
                val apkPath = state.pendingApkInstallPath
                if (apkPath != null) {
                    controller.consumePendingApkInstall()
                    runCatching {
                        startActivity(controller.buildInstallApkIntent(apkPath))
                    }
                }
            }

            // Keep screen awake during active USB-C flashing, flash backups, Wi-Fi OTA, and UART monitoring
            val keepAwake = state.isFlashing || state.isMonitoringSerial
            DisposableEffect(keepAwake) {
                if (keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CompositionLocalProvider(LocalRetroFeedback provides controller.feedbackEngine) {
                SparkletTheme(
                    darkTheme = isDarkTheme,
                    fontPreset = state.fontPreset,
                ) {
                    SparkletMainScreen(
                        state = state,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { isDarkTheme = !isDarkTheme },
                        onSelectFontPreset = controller::selectFontPreset,
                        onSetSoundEnabled = controller::setSoundEnabled,
                        onSetHapticsEnabled = controller::setHapticsEnabled,
                        onSetAppUpdateMode = controller::setAppUpdateMode,
                        onSetAppUpdateCheckOnStartup = controller::setAppUpdateCheckOnStartup,
                        onSetAppUpdateInterval = controller::setAppUpdateInterval,
                        onCheckForAppUpdates = { controller.checkForAppUpdates(interactive = true) },
                        onDownloadAndInstallAppUpdate = controller::downloadAndInstallAppUpdate,
                        onSkipAppUpdate = controller::skipLatestAppUpdate,
                        onOpenExternalUrl = ::openExternalUrl,
                        onSetManualBootMode = controller::setManualBootMode,
                        onScanUsb = controller::scanUsbDevices,
                        onSelectBoard = controller::selectBoard,
                        onRequestUsbPermission = controller::requestUsbPermission,
                        onSelectBaudRate = controller::selectBaudRate,
                        onUpdateBoardFlashSettings = controller::updateBoardFlashSettings,
                        onUpdateBatchConfig = controller::updateBatchConfig,
                        onResetBatchSession = controller::resetBatchSession,
                        onExportBatchCsvToUri = controller::exportBatchCsvToUri,
                        onExportSelectedForSdToUri = controller::exportSelectedForSdToUri,
                        onRefreshUsbDiagnostics = controller::refreshUsbDiagnostics,
                        onBuildSupportBundle = controller::buildSupportBundleText,
                        onExportSupportBundleToUri = controller::exportSupportBundleToUri,
                        onAnalyzeSerialTelemetry = controller::analyzeCurrentSerialTelemetry,
                        onImportTelemetryLogFromUri = controller::importTelemetryLogFromUri,
                        onExportTelemetryKmlToUri = controller::exportTelemetryKmlToUri,
                        onExportTelemetryGeoJsonToUri = controller::exportTelemetryGeoJsonToUri,
                        onInspectFilesystemFromUri = controller::inspectFilesystemFromUri,
                        onInspectLivePartitionFs = controller::inspectLivePartitionFilesystem,
                        onDismissFilesystemReport = controller::dismissFilesystemReport,
                        onSaveWebhookSettings = controller::saveWebhookSettings,
                        onSendTestWebhook = controller::sendTestWebhook,
                        onSelectMonitorBaudRate = controller::selectMonitorBaudRate,
                        onSetEraseNvsBeforeFlash = controller::setEraseNvsBeforeFlash,
                        onSetVerifyMd5AfterFlash = controller::setVerifyMd5AfterFlash,
                        onProbeBoard = controller::probeConnectedBoard,
                        onReadPartitionTable = controller::readPartitionTable,
                        onErasePartition = controller::erasePartition,
                        onEraseNvs = controller::eraseNvsPartition,
                        onEraseFullFlash = { controller.eraseFullFlash() },
                        onBackupFlashToUri = controller::backupFlashToUri,
                        onLoadRamStubFromUri = controller::loadRamStubFromUri,
                        onClearRamStub = controller::clearRamStub,
                        onInspectSelectedBinary = controller::inspectSelectedBinary,
                        onDismissBinaryInfo = controller::dismissBinaryInfo,
                        onProvisionImprovWifi = controller::provisionImprovWifi,
                        onStartMdnsScan = controller::startMdnsOtaScan,
                        onStopMdnsScan = controller::stopMdnsOtaScan,
                        onStartWifiOta = controller::uploadSelectedViaWifiOta,
                        onExportProfileJsonToUri = controller::exportProfileJsonToUri,
                        onImportProfileFromUri = controller::importSharedProfileFromUri,
                        onSystemShareText = ::launchShareSheet,
                        onFlashSelected = controller::flashSelectedFirmware,
                        onCancelFlash = controller::cancelFlash,
                        onSyncCatalog = { controller.syncCatalog(forceRefresh = true) },
                        onImportManifestUrl = controller::importManifestUrl,
                        onToggleFieldKitPin = controller::toggleFieldKitPin,
                        onClearFieldKitCache = controller::clearFieldKitCache,
                        onSelectResource = controller::selectResource,
                        onAddManualResource = controller::addManualResource,
                        onDeleteManualResource = controller::deleteManualResource,
                        onToggleSerialMonitor = controller::toggleSerialMonitor,
                        onSendSerialCommand = controller::sendSerialCommand,
                        onExportSerialLogToUri = controller::exportSerialLogToUri,
                        onResetBoard = controller::resetConnectedBoard,
                        onClearSerialLog = controller::clearSerialLog,
                        onClearPlotter = controller::clearPlotter,
                        onClearFlashHistory = controller::clearFlashHistory,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
        controller.scanUsbDevices()
    }

    override fun onStop() {
        super.onStop()
        controller.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        controller.destroy()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("sparklet://profile", ignoreCase = true)) {
            controller.importSharedProfile(data)
        }
    }

    private fun launchShareSheet(text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Sparklet ESP32 Flash Profile")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(sendIntent, "Share Sparklet ESP32 Profile"))
    }

    private fun openExternalUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }
}
