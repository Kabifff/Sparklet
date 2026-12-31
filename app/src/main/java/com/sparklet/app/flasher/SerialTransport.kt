// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

/**
 * Hardware-independent byte-stream transport for talking to an ESP32 UART or
 * native USB-JTAG/CDC port. Implemented by [com.sparklet.app.usb.AndroidUsbSerialTransport]
 * on device and by in-memory mocks in unit tests.
 */
interface SerialTransport {
    val deviceName: String
    val isNativeEspUsb: Boolean

    fun setBaudRate(baudRate: Int)
    fun setDtr(enabled: Boolean)
    fun setRts(enabled: Boolean)
    fun purgeInput()
    fun write(data: ByteArray, timeoutMs: Int = 2000)
    fun read(buffer: ByteArray, timeoutMs: Int = 500): Int
}
