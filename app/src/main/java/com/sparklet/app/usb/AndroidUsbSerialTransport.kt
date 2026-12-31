// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.usb

import android.hardware.usb.UsbDeviceConnection
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.sparklet.app.flasher.SerialTransport
import java.io.Closeable

/**
 * [SerialTransport] backed by an open Android [UsbSerialPort] over USB-C / OTG.
 */
class AndroidUsbSerialTransport(
    private val port: UsbSerialPort,
    private val connection: UsbDeviceConnection,
    override val deviceName: String,
    override val isNativeEspUsb: Boolean,
) : SerialTransport, Closeable {

    override fun setBaudRate(baudRate: Int) {
        port.setParameters(
            baudRate,
            8,
            UsbSerialPort.STOPBITS_1,
            UsbSerialPort.PARITY_NONE,
        )
    }

    override fun setDtr(enabled: Boolean) {
        runCatching { port.dtr = enabled }
    }

    override fun setRts(enabled: Boolean) {
        runCatching { port.rts = enabled }
    }

    override fun purgeInput() {
        runCatching { port.purgeHwBuffers(true, false) }
        val drain = ByteArray(1024)
        for (i in 0 until 8) {
            val n = runCatching { port.read(drain, 10) }.getOrDefault(0)
            if (n <= 0) break
        }
    }

    override fun write(data: ByteArray, timeoutMs: Int) {
        port.write(data, timeoutMs)
    }

    override fun read(buffer: ByteArray, timeoutMs: Int): Int {
        return port.read(buffer, timeoutMs)
    }

    override fun close() {
        runCatching { port.close() }
        runCatching { connection.close() }
    }
}
