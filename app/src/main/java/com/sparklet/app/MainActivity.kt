// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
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

        setContent {
            val state by controller.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }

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
                        onScanUsb = controller::scanUsbDevices,
                        onSelectBoard = controller::selectBoard,
                        onRequestUsbPermission = controller::requestUsbPermission,
                        onSelectBaudRate = controller::selectBaudRate,
                        onSelectMonitorBaudRate = controller::selectMonitorBaudRate,
                        onSetEraseNvsBeforeFlash = controller::setEraseNvsBeforeFlash,
                        onSetVerifyMd5AfterFlash = controller::setVerifyMd5AfterFlash,
                        onProbeBoard = controller::probeConnectedBoard,
                        onEraseNvs = controller::eraseNvsPartition,
                        onEraseFullFlash = { controller.eraseFullFlash() },
                        onBackupFlashToUri = { uri -> controller.backupFlashToUri(uri) },
                        onProvisionImprovWifi = controller::provisionImprovWifi,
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
}
