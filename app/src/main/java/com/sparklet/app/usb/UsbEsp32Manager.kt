// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.sparklet.app.flasher.EspFlashException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectedUsbBoard(
    val deviceId: Int,
    val displayName: String,
    val bridgeLabel: String,
    val vendorId: Int,
    val productId: Int,
    val hasPermission: Boolean,
    val isNativeEspUsb: Boolean,
    internal val driver: UsbSerialDriver,
) {
    val vidPidHex: String
        get() = "VID:0x${vendorId.toString(16).uppercase().padStart(4, '0')} " +
            "PID:0x${productId.toString(16).uppercase().padStart(4, '0')}"
}

data class UsbDiagnosticDevice(
    val deviceId: Int,
    val devicePath: String,
    val productName: String,
    val manufacturerName: String,
    val vendorId: Int,
    val productId: Int,
    val deviceClass: Int,
    val interfaceSummary: String,
    val matchedDriver: String,
    val hasPermission: Boolean,
    val isEspCompatible: Boolean,
) {
    val vidPidHex: String
        get() = "0x${vendorId.toString(16).uppercase().padStart(4, '0')}:0x${productId.toString(16).uppercase().padStart(4, '0')}"
}

/**
 * Manages Android USB-C / OTG discovery, permission grants, and opening serial
 * transports for ESP32 boards (native Espressif USB-JTAG/CDC, CP210x, CH340/CH9102, FTDI).
 */
class UsbEsp32Manager(
    private val context: Context,
    private val onLog: (String) -> Unit = {},
) {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _connectedBoards = MutableStateFlow<List<ConnectedUsbBoard>>(emptyList())
    val connectedBoards: StateFlow<List<ConnectedUsbBoard>> = _connectedBoards.asStateFlow()

    private val espProber: UsbSerialProber by lazy {
        val customTable = ProbeTable().apply {
            // Espressif Systems native USB-JTAG/Serial & CDC devices (ESP32-S2/S3/C3/C6/H2)
            addProduct(ESPRESSIF_VID, 0x1001, CdcAcmSerialDriver::class.java)
            addProduct(ESPRESSIF_VID, 0x0002, CdcAcmSerialDriver::class.java)
            addProduct(ESPRESSIF_VID, 0x0009, CdcAcmSerialDriver::class.java)
            // WCH CH9102 / CH343 variants used on many modern ESP32-C3/S3 boards
            addProduct(0x1A86, 0x55D4, CdcAcmSerialDriver::class.java)
            addProduct(0x1A86, 0x55D3, CdcAcmSerialDriver::class.java)
        }
        UsbSerialProber(customTable)
    }

    private var registered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                usbPermissionAction -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device = extractUsbDevice(intent)
                    onLog(
                        if (granted) {
                            "USB-C permission granted for ${device?.productName ?: "ESP32 board"} ★"
                        } else {
                            "USB-C permission denied by user."
                        },
                    )
                    scanDevices()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = extractUsbDevice(intent)
                    onLog("USB-C device attached: ${device?.productName ?: device?.deviceName ?: "unknown"}")
                    scanDevices()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = extractUsbDevice(intent)
                    onLog("USB-C device detached: ${device?.productName ?: device?.deviceName ?: "unknown"}")
                    scanDevices()
                }
            }
        }
    }

    fun startListening() {
        if (registered) return
        val systemFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        val permissionFilter = IntentFilter(usbPermissionAction)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(usbReceiver, systemFilter, Context.RECEIVER_EXPORTED)
            context.registerReceiver(usbReceiver, permissionFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(usbReceiver, systemFilter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(usbReceiver, permissionFilter)
        }
        registered = true
        scanDevices()
    }

    fun stopListening() {
        if (!registered) return
        runCatching { context.unregisterReceiver(usbReceiver) }
        registered = false
    }

    fun scanDevices(): List<ConnectedUsbBoard> {
        val defaultDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        val customDrivers = espProber.findAllDrivers(usbManager)

        val seenDeviceIds = HashSet<Int>()
        val allDrivers = buildList {
            for (driver in defaultDrivers + customDrivers) {
                if (seenDeviceIds.add(driver.device.deviceId)) {
                    add(driver)
                }
            }
        }

        val boards = allDrivers.map { driver ->
            val dev = driver.device
            val bridge = bridgeLabelFor(driver, dev.vendorId)
            val display = dev.productName?.takeIf { it.isNotBlank() } ?: bridge
            ConnectedUsbBoard(
                deviceId = dev.deviceId,
                displayName = display,
                bridgeLabel = bridge,
                vendorId = dev.vendorId,
                productId = dev.productId,
                hasPermission = usbManager.hasPermission(dev),
                isNativeEspUsb = dev.vendorId == ESPRESSIF_VID,
                driver = driver,
            )
        }
        _connectedBoards.value = boards
        return boards
    }

    /**
     * Produces a detailed USB/Driver Diagnostics report covering every raw Android USB device
     * attached over OTG, matched serial driver, permission state, and cable troubleshooting hints.
     */
    fun inspectUsbDiagnostics(): List<UsbDiagnosticDevice> {
        val rawDevices = usbManager.deviceList.values.sortedBy { it.deviceId }
        val matchedById = scanDevices().associateBy { it.deviceId }
        return rawDevices.map { dev ->
            val board = matchedById[dev.deviceId]
            val interfaces = (0 until dev.interfaceCount).map { idx ->
                val intf = dev.getInterface(idx)
                "IF#$idx(class=${intf.interfaceClass},sub=${intf.interfaceSubclass},ep=${intf.endpointCount})"
            }
            UsbDiagnosticDevice(
                deviceId = dev.deviceId,
                devicePath = dev.deviceName,
                productName = dev.productName?.takeIf { it.isNotBlank() } ?: "Unknown USB Device",
                manufacturerName = dev.manufacturerName?.takeIf { it.isNotBlank() } ?: "Unknown Vendor",
                vendorId = dev.vendorId,
                productId = dev.productId,
                deviceClass = dev.deviceClass,
                interfaceSummary = interfaces.joinToString(", "),
                matchedDriver = board?.bridgeLabel ?: "No ESP32 serial driver matched",
                hasPermission = usbManager.hasPermission(dev),
                isEspCompatible = board != null,
            )
        }
    }

    fun requestPermission(board: ConnectedUsbBoard) {
        val intent = Intent(usbPermissionAction).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, board.deviceId, intent, flags)
        onLog("Requesting Android USB permission for ${board.displayName} (${board.vidPidHex})...")
        usbManager.requestPermission(board.driver.device, pendingIntent)
    }

    fun openTransport(
        board: ConnectedUsbBoard,
        initialBaudRate: Int = 115200,
    ): AndroidUsbSerialTransport {
        val device = board.driver.device
        if (!usbManager.hasPermission(device)) {
            throw EspFlashException("USB permission not granted yet. Tap Grant USB Permission first.")
        }
        val connection = usbManager.openDevice(device)
            ?: throw EspFlashException("Unable to open USB device ${board.displayName}. Replug USB-C cable and retry.")
        val port = board.driver.ports.firstOrNull()
            ?: run {
                connection.close()
                throw EspFlashException("USB device ${board.displayName} exposes no serial ports.")
            }
        try {
            port.open(connection)
            port.setParameters(
                initialBaudRate,
                8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE,
            )
            return AndroidUsbSerialTransport(
                port = port,
                connection = connection,
                deviceName = board.displayName,
                isNativeEspUsb = board.isNativeEspUsb,
            )
        } catch (t: Throwable) {
            runCatching { port.close() }
            runCatching { connection.close() }
            throw EspFlashException("Failed to initialize serial port: ${t.message}", t)
        }
    }

    private fun bridgeLabelFor(driver: UsbSerialDriver, vendorId: Int): String = when {
        vendorId == ESPRESSIF_VID -> "Espressif USB-JTAG/CDC"
        driver is Cp21xxSerialDriver -> "Silicon Labs CP210x"
        driver is Ch34xSerialDriver -> "WCH CH340/CH341"
        driver is FtdiSerialDriver -> "FTDI USB-UART"
        driver is CdcAcmSerialDriver -> "USB CDC-ACM"
        else -> driver.javaClass.simpleName.removeSuffix("SerialDriver")
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    private val usbPermissionAction: String
        get() = "${context.packageName}.USB_PERMISSION"

    companion object {
        const val ESPRESSIF_VID = 0x303A
    }
}
