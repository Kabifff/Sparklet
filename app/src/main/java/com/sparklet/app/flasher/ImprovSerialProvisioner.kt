// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Open Improv Wi-Fi Serial Protocol v1 codec & provisioner.
 *
 * Allows sending Wi-Fi SSID & password directly over USB-C UART to freshly flashed
 * ESPHome, WLED, or other Improv-enabled ESP32 firmware without using a captive portal.
 * Spec: https://www.improv-wifi.com/serial/
 */
object ImprovProtocol {
    val HEADER: ByteArray = "IMPROV".toByteArray(Charsets.US_ASCII)
    const val VERSION: Byte = 0x01

    const val TYPE_CURRENT_STATE: Byte = 0x01
    const val TYPE_ERROR_STATE: Byte = 0x02
    const val TYPE_RPC_COMMAND: Byte = 0x03
    const val TYPE_RPC_RESULT: Byte = 0x04

    const val STATE_READY: Byte = 0x02
    const val STATE_PROVISIONING: Byte = 0x03
    const val STATE_PROVISIONED: Byte = 0x04

    const val RPC_SEND_WIFI: Byte = 0x01
    const val RPC_REQUEST_STATE: Byte = 0x02
    const val RPC_REQUEST_DEVICE_INFO: Byte = 0x03

    fun checksum(bytes: ByteArray, length: Int = bytes.size): Byte {
        var sum = 0
        for (i in 0 until length) {
            sum += (bytes[i].toInt() and 0xFF)
        }
        return (sum and 0xFF).toByte()
    }

    fun buildPacket(type: Byte, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(HEADER.size + 4 + payload.size)
        out.write(HEADER)
        out.write(VERSION.toInt())
        out.write(type.toInt() and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(payload)
        val withoutChecksum = out.toByteArray()
        out.write(checksum(withoutChecksum).toInt() and 0xFF)
        out.write('\n'.code)
        return out.toByteArray()
    }

    fun buildWifiSettingsPacket(ssid: String, password: String): ByteArray {
        val ssidBytes = ssid.toByteArray(Charsets.UTF_8)
        val passBytes = password.toByteArray(Charsets.UTF_8)
        val dataLen = 1 + ssidBytes.size + 1 + passBytes.size
        val rpcPayload = ByteArrayOutputStream(2 + dataLen).apply {
            write(RPC_SEND_WIFI.toInt())
            write(dataLen and 0xFF)
            write(ssidBytes.size and 0xFF)
            write(ssidBytes)
            write(passBytes.size and 0xFF)
            write(passBytes)
        }.toByteArray()
        return buildPacket(TYPE_RPC_COMMAND, rpcPayload)
    }

    fun buildRequestStatePacket(): ByteArray =
        buildPacket(TYPE_RPC_COMMAND, byteArrayOf(RPC_REQUEST_STATE, 0x00))

    fun parseRpcStrings(payload: ByteArray): List<String> {
        if (payload.size < 2) return emptyList()
        val totalLen = payload[1].toInt() and 0xFF
        val limit = minOf(payload.size, 2 + totalLen)
        val strings = mutableListOf<String>()
        var idx = 2
        while (idx < limit) {
            val strLen = payload[idx++].toInt() and 0xFF
            if (idx + strLen > limit) break
            strings.add(String(payload, idx, strLen, Charsets.UTF_8))
            idx += strLen
        }
        return strings
    }

    fun errorMessage(errorCode: Int): String = when (errorCode) {
        0x00 -> "No error"
        0x01 -> "Invalid Improv RPC packet"
        0x02 -> "Unknown Improv RPC command"
        0x03 -> "Unable to connect to Wi-Fi network (check SSID/password)"
        0x04 -> "Device not authorized for provisioning"
        else -> "Improv error 0x${errorCode.toString(16).uppercase()}"
    }
}

data class ImprovPacket(
    val type: Byte,
    val payload: ByteArray,
)

/**
 * Extracts Improv Serial packets from a live UART stream that may also contain text logs.
 */
class ImprovStreamParser {
    private val buffer = ByteArrayOutputStream()

    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ImprovPacket> {
        buffer.write(chunk, 0, length)
        val packets = mutableListOf<ImprovPacket>()
        var data = buffer.toByteArray()
        var pos = 0

        while (pos + 10 <= data.size) {
            val headerIdx = findHeader(data, pos)
            if (headerIdx < 0) {
                pos = (data.size - 6).coerceAtLeast(0)
                break
            }
            if (headerIdx + 9 >= data.size) {
                pos = headerIdx
                break
            }
            val version = data[headerIdx + 6]
            val type = data[headerIdx + 7]
            val payloadLen = data[headerIdx + 8].toInt() and 0xFF
            val packetTotalLen = 9 + payloadLen + 1 // header(6) + ver(1) + type(1) + len(1) + payload + checksum(1)
            if (headerIdx + packetTotalLen > data.size) {
                pos = headerIdx
                break
            }
            val expectedSum = ImprovProtocol.checksum(
                data.copyOfRange(headerIdx, headerIdx + 9 + payloadLen),
            )
            val actualSum = data[headerIdx + 9 + payloadLen]
            if (version == ImprovProtocol.VERSION && expectedSum == actualSum) {
                val payload = data.copyOfRange(headerIdx + 9, headerIdx + 9 + payloadLen)
                packets.add(ImprovPacket(type, payload))
                pos = headerIdx + packetTotalLen
            } else {
                pos = headerIdx + 1
            }
        }

        val remaining = if (pos < data.size) data.copyOfRange(pos, data.size) else ByteArray(0)
        buffer.reset()
        buffer.write(remaining)
        return packets
    }

    private fun findHeader(data: ByteArray, start: Int): Int {
        val h = ImprovProtocol.HEADER
        outer@ for (i in start..(data.size - h.size)) {
            for (j in h.indices) {
                if (data[i + j] != h[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

data class ImprovProvisionResult(
    val provisioned: Boolean,
    val deviceUrl: String?,
    val message: String,
)

class ImprovSerialProvisioner(
    private val transport: SerialTransport,
    private val onLog: (String) -> Unit = {},
) {
    suspend fun provisionWifi(
        ssid: String,
        password: String,
        timeoutMs: Long = 25_000L,
        onStatus: (String) -> Unit = {},
    ): ImprovProvisionResult {
        if (ssid.isBlank()) throw IOException("Wi-Fi SSID cannot be blank.")
        transport.setBaudRate(115200)
        transport.purgeInput()

        onStatus("Sending Wi-Fi credentials via Improv Serial...")
        onLog("Improv Wi-Fi: sending credentials for '$ssid'...")
        transport.write(ImprovProtocol.buildWifiSettingsPacket(ssid, password), timeoutMs = 2000)

        val parser = ImprovStreamParser()
        val buf = ByteArray(1024)
        val deadline = System.currentTimeMillis() + timeoutMs
        var isProvisioned = false
        var redirectUrl: String? = null

        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val n = transport.read(buf, timeoutMs = 300)
            if (n <= 0) continue

            val packets = parser.feed(buf, n)
            for (pkt in packets) {
                when (pkt.type) {
                    ImprovProtocol.TYPE_CURRENT_STATE -> {
                        val state = pkt.payload.firstOrNull()
                        when (state) {
                            ImprovProtocol.STATE_PROVISIONING -> {
                                onStatus("ESP32 connecting to '$ssid'...")
                                onLog("Improv Wi-Fi: device is connecting to '$ssid'...")
                            }
                            ImprovProtocol.STATE_PROVISIONED -> {
                                isProvisioned = true
                                onStatus("Wi-Fi provisioned ★")
                                onLog("Improv Wi-Fi: device connected to '$ssid' ★")
                                if (redirectUrl != null) {
                                    return ImprovProvisionResult(true, redirectUrl, "Connected to $ssid ($redirectUrl)")
                                }
                            }
                        }
                    }
                    ImprovProtocol.TYPE_ERROR_STATE -> {
                        val code = pkt.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                        if (code != 0) {
                            val err = ImprovProtocol.errorMessage(code)
                            onLog("Improv Wi-Fi error: $err")
                            return ImprovProvisionResult(false, null, err)
                        }
                    }
                    ImprovProtocol.TYPE_RPC_RESULT -> {
                        val strings = ImprovProtocol.parseRpcStrings(pkt.payload)
                        redirectUrl = strings.firstOrNull { it.startsWith("http") } ?: strings.firstOrNull()
                        if (isProvisioned || redirectUrl != null) {
                            val msg = if (redirectUrl != null) {
                                "Provisioned '$ssid' -> $redirectUrl ★"
                            } else {
                                "Provisioned '$ssid' ★"
                            }
                            onLog("Improv Wi-Fi: $msg")
                            return ImprovProvisionResult(true, redirectUrl, msg)
                        }
                    }
                }
            }
        }

        return if (isProvisioned) {
            ImprovProvisionResult(true, redirectUrl, "Wi-Fi provisioned for '$ssid' ★")
        } else {
            ImprovProvisionResult(
                false,
                null,
                "Timed out waiting for Improv response. Ensure firmware supports Improv Serial (e.g. ESPHome/WLED).",
            )
        }
    }
}
