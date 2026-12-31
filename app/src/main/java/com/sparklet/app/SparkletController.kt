// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app

import android.content.Context
import com.sparklet.app.data.CatalogRepository
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.SparkletLocalStore
import com.sparklet.app.flasher.EspToolFlasher
import com.sparklet.app.flasher.FlashProgress
import com.sparklet.app.flasher.FlashStage
import com.sparklet.app.ui.theme.SparkletFontPreset
import com.sparklet.app.usb.ConnectedUsbBoard
import com.sparklet.app.usb.UsbEsp32Manager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SparkletUiState(
    val fontPreset: SparkletFontPreset = SparkletFontPreset.RIGHTEOUS,
    val connectedBoards: List<ConnectedUsbBoard> = emptyList(),
    val selectedBoardId: Int? = null,
    val detectedChip: Esp32ChipFamily? = null,
    val targetBaudRate: Int = 460800,
    val catalogResources: List<Esp32Resource> = emptyList(),
    val manualResources: List<Esp32Resource> = emptyList(),
    val selectedResourceId: String = "",
    val isSyncingCatalog: Boolean = false,
    val catalogStatus: String = "Initializing catalog...",
    val catalogGeneratedAt: String = "",
    val flashProgress: FlashProgress = FlashProgress(
        stage = FlashStage.IDLE,
        fraction = 0f,
        message = "Ready to flash over USB-C",
    ),
    val isFlashing: Boolean = false,
    val isMonitoringSerial: Boolean = false,
    val serialLines: List<String> = emptyList(),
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
 * Coordinates Android USB-C host state, live firmware database syncing,
 * real ESP32 SLIP flashing, and live UART serial monitoring.
 */
class SparkletController(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val store = SparkletLocalStore(appContext)
    private val catalogRepo = CatalogRepository(appContext, store)
    private val usbManager = UsbEsp32Manager(appContext, onLog = ::appendLog)

    private val _uiState = MutableStateFlow(SparkletUiState())
    val uiState: StateFlow<SparkletUiState> = _uiState.asStateFlow()

    private var flashJob: Job? = null
    private var monitorJob: Job? = null

    init {
        val savedPreset = store.loadFontPresetName()
            ?.let { saved -> SparkletFontPreset.entries.firstOrNull { it.name == saved } }
            ?: SparkletFontPreset.RIGHTEOUS
        val manual = store.loadManualResources()
        val initialCatalog = catalogRepo.loadInitialCatalog()
        val firstId = (manual + initialCatalog.entries).firstOrNull()?.id.orEmpty()

        _uiState.value = SparkletUiState(
            fontPreset = savedPreset,
            catalogResources = initialCatalog.entries,
            manualResources = manual,
            selectedResourceId = firstId,
            catalogStatus = initialCatalog.statusNote,
            catalogGeneratedAt = initialCatalog.generatedAt,
        )

        appendLog("Sparklet USB-C Host & Live Firmware Engine ready ★")

        scope.launch {
            usbManager.connectedBoards.collect { boards ->
                _uiState.update { state ->
                    val keptId = boards.firstOrNull { it.deviceId == state.selectedBoardId }?.deviceId
                        ?: boards.firstOrNull()?.deviceId
                    state.copy(
                        connectedBoards = boards,
                        selectedBoardId = keptId,
                        detectedChip = if (boards.isEmpty()) null else state.detectedChip,
                    )
                }
            }
        }
    }

    fun start() {
        usbManager.startListening()
        syncCatalog(forceRefresh = false)
    }

    fun stop() {
        stopSerialMonitor()
        usbManager.stopListening()
    }

    fun destroy() {
        cancelFlash()
        stop()
        scope.cancel()
    }

    fun selectFontPreset(preset: SparkletFontPreset) {
        _uiState.update { it.copy(fontPreset = preset) }
        store.saveFontPresetName(preset.name)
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
        _uiState.update { it.copy(selectedBoardId = deviceId, detectedChip = null) }
    }

    fun requestUsbPermission(board: ConnectedUsbBoard) {
        usbManager.requestPermission(board)
    }

    fun selectBaudRate(baudRate: Int) {
        _uiState.update { it.copy(targetBaudRate = baudRate) }
    }

    fun selectResource(resourceId: String) {
        _uiState.update { it.copy(selectedResourceId = resourceId) }
    }

    fun addManualResource(resource: Esp32Resource) {
        val updated = listOf(resource) + _uiState.value.manualResources
        store.saveManualResources(updated)
        _uiState.update {
            it.copy(
                manualResources = updated,
                selectedResourceId = resource.id,
            )
        }
        appendLog("Added manual resource: ${resource.name} (${resource.chip.label} @ ${resource.flashOffset})")
    }

    fun deleteManualResource(resourceId: String) {
        val updated = _uiState.value.manualResources.filterNot { it.id == resourceId }
        store.saveManualResources(updated)
        _uiState.update { state ->
            val nextSelected = if (state.selectedResourceId == resourceId) {
                (updated + state.catalogResources).firstOrNull()?.id.orEmpty()
            } else {
                state.selectedResourceId
            }
            state.copy(
                manualResources = updated,
                selectedResourceId = nextSelected,
            )
        }
        appendLog("Removed custom ESP32 resource.")
    }

    fun syncCatalog(forceRefresh: Boolean = true) {
        if (_uiState.value.isSyncingCatalog) return
        _uiState.update { it.copy(isSyncingCatalog = true, catalogStatus = "Syncing live catalog...") }
        scope.launch {
            runCatching {
                catalogRepo.syncLiveCatalog(forceRefresh = forceRefresh)
            }.onSuccess { result ->
                _uiState.update { state ->
                    val nextSelected = state.selectedResourceId.ifBlank {
                        (state.manualResources + result.entries).firstOrNull()?.id.orEmpty()
                    }
                    state.copy(
                        catalogResources = result.entries,
                        selectedResourceId = nextSelected,
                        isSyncingCatalog = false,
                        catalogStatus = result.statusNote,
                        catalogGeneratedAt = result.generatedAt,
                    )
                }
                appendLog("Catalog sync: ${result.statusNote}")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSyncingCatalog = false,
                        catalogStatus = "Offline cache (${it.catalogResources.size} builds)",
                    )
                }
                appendLog("Catalog sync warning: ${err.message}")
            }
        }
    }

    fun probeConnectedBoard() {
        val board = _uiState.value.selectedBoard ?: run {
            appendLog("Connect an ESP32 over USB-C before probing.")
            return
        }
        if (!board.hasPermission) {
            usbManager.requestPermission(board)
            return
        }
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()

        flashJob = scope.launch(Dispatchers.IO) {
            _uiState.update {
                it.copy(
                    isFlashing = true,
                    flashProgress = FlashProgress(
                        stage = FlashStage.DETECTING_CHIP,
                        fraction = 0.25f,
                        message = "Probing ${board.displayName}...",
                    ),
                )
            }
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val chip = flasher.probeChip()
                    flasher.hardReset()
                    _uiState.update {
                        it.copy(
                            detectedChip = chip,
                            isFlashing = false,
                            flashProgress = FlashProgress(
                                stage = FlashStage.SUCCESS,
                                fraction = 1f,
                                message = "Detected ${chip?.label ?: "ESP32"} over ${board.bridgeLabel} ★",
                                detectedChip = chip,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                appendLog("Probe failed: ${t.message}")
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

    fun flashSelectedFirmware() {
        val board = _uiState.value.selectedBoard ?: run {
            appendLog("No USB-C ESP32 board attached.")
            return
        }
        if (!board.hasPermission) {
            usbManager.requestPermission(board)
            return
        }
        val resource = _uiState.value.selectedResource ?: run {
            appendLog("Select a firmware image to flash.")
            return
        }
        if (_uiState.value.isFlashing) return
        stopSerialMonitor()

        val baudRate = _uiState.value.targetBaudRate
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
            try {
                appendLog(
                    "Preparing ${resource.name} (${resource.version}) — " +
                        "${segments.size} part(s): ${resource.offsetSummary()}",
                )
                val loadedImages = mutableListOf<com.sparklet.app.flasher.FlashSegmentImage>()
                segments.forEachIndexed { idx, segment ->
                    val partNum = idx + 1
                    val bytes = catalogRepo.loadSegmentBytes(segment) { read, total ->
                        val segFrac = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                        val overallDl = ((idx + segFrac) / segments.size.toFloat()) * 0.14f
                        _uiState.update {
                            it.copy(
                                flashProgress = FlashProgress(
                                    stage = FlashStage.DOWNLOADING,
                                    fraction = overallDl,
                                    message = "Downloading $partNum/${segments.size}: ${segment.label} (${read / 1024} KB)...",
                                    bytesWritten = read.toInt(),
                                    totalBytes = total.toInt().coerceAtLeast(read.toInt()),
                                    currentPartIndex = partNum,
                                    totalParts = segments.size,
                                ),
                            )
                        }
                    }
                    appendLog(
                        "Loaded part $partNum/${segments.size} '${segment.label}' (${bytes.size} B @ ${segment.flashOffset})" +
                            if (segment.sha256.isNotBlank()) " [SHA-256 verified ★]" else "",
                    )
                    loadedImages.add(
                        com.sparklet.app.flasher.FlashSegmentImage(
                            label = segment.label,
                            flashOffset = segment.flashOffsetInt(),
                            bytes = bytes,
                        ),
                    )
                }

                usbManager.openTransport(board, 115200).use { transport ->
                    val flasher = EspToolFlasher(transport, onLog = ::appendLog)
                    val detected = flasher.flashSegments(
                        segments = loadedImages,
                        targetBaudRate = baudRate,
                        useCompression = true,
                        onProgress = { progress ->
                            _uiState.update { state ->
                                state.copy(
                                    detectedChip = progress.detectedChip ?: state.detectedChip,
                                    flashProgress = progress.copy(
                                        fraction = (0.14f + progress.fraction * 0.86f).coerceIn(0f, 1f),
                                    ),
                                )
                            }
                        },
                    )
                    _uiState.update {
                        it.copy(
                            detectedChip = detected ?: it.detectedChip,
                            isFlashing = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                appendLog("Flash operation canceled.")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(
                            stage = FlashStage.IDLE,
                            fraction = 0f,
                            message = "Flash canceled",
                        ),
                    )
                }
            } catch (t: Throwable) {
                appendLog("ERROR: ${t.message}")
                _uiState.update {
                    it.copy(
                        isFlashing = false,
                        flashProgress = FlashProgress(
                            stage = FlashStage.ERROR,
                            fraction = 0f,
                            message = t.message ?: "Flashing failed",
                        ),
                    )
                }
            }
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

    private fun startSerialMonitor() {
        val board = _uiState.value.selectedBoard ?: run {
            appendLog("Attach an ESP32 over USB-C to start the serial monitor.")
            return
        }
        if (!board.hasPermission) {
            usbManager.requestPermission(board)
            return
        }
        if (_uiState.value.isFlashing) return

        stopSerialMonitor()
        monitorJob = scope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isMonitoringSerial = true) }
            appendLog("--- Serial Monitor opened @ 115200 8N1 (${board.displayName}) ---")
            try {
                usbManager.openTransport(board, 115200).use { transport ->
                    val buf = ByteArray(1024)
                    val lineBuilder = StringBuilder()
                    while (isActive) {
                        val n = transport.read(buf, timeoutMs = 250)
                        if (n > 0) {
                            val text = String(buf, 0, n, Charsets.UTF_8)
                            for (ch in text) {
                                if (ch == '\n') {
                                    val line = lineBuilder.toString().trimEnd('\r')
                                    lineBuilder.clear()
                                    if (line.isNotEmpty()) appendRawSerial(line)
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
                _uiState.update { it.copy(isMonitoringSerial = false) }
            }
        }
    }

    fun stopSerialMonitor() {
        monitorJob?.cancel()
        monitorJob = null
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
                appendLog("Reset failed: ${err.message}")
            }
            if (wasMonitoring) startSerialMonitor()
        }
    }

    fun clearSerialLog() {
        _uiState.update { it.copy(serialLines = emptyList()) }
    }

    private fun appendLog(message: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        appendRawSerial("[$ts] $message")
    }

    private fun appendRawSerial(line: String) {
        _uiState.update { state ->
            val updated = (state.serialLines + line).takeLast(200)
            state.copy(serialLines = updated)
        }
    }
}
