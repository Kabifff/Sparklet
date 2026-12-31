// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ota

import com.sparklet.app.flasher.EspProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.UUID

enum class OtaProtocolType(val label: String, val defaultPort: Int, val defaultPath: String) {
    ARDUINO_OTA("ArduinoOTA (UDP/TCP)", 3232, ""),
    WLED_HTTP("WLED HTTP (/update)", 80, "/update"),
    TASMOTA_HTTP("Tasmota HTTP (/u2)", 80, "/u2"),
}

data class OtaProgress(
    val fraction: Float,
    val message: String,
    val bytesSent: Int = 0,
    val totalBytes: Int = 0,
)

/**
 * Implements wireless Wi-Fi OTA updates for ESP32 devices over local Wi-Fi:
 * - **ArduinoOTA**: UDP invitation + optional MD5 challenge-response + TCP firmware stream
 * - **HTTP Multipart OTA**: WLED `/update` and Tasmota `/u2` firmware uploads
 */
object WiFiOtaClient {
    private const val FLASH_CMD = 0
    private const val AUTH_CMD = 200

    fun computeArduinoOtaAuthHash(password: String, nonce: String, cnonce: String): String {
        val passMd5 = EspProtocol.md5Hex(password.toByteArray(Charsets.UTF_8))
        return EspProtocol.md5Hex("$passMd5:$nonce:$cnonce".toByteArray(Charsets.UTF_8))
    }

    suspend fun uploadArduinoOta(
        hostIp: String,
        port: Int = 3232,
        firmwareBytes: ByteArray,
        password: String = "",
        onLog: (String) -> Unit = {},
        onProgress: (OtaProgress) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        if (firmwareBytes.isEmpty()) throw IOException("Firmware image is empty.")
        val md5 = EspProtocol.md5Hex(firmwareBytes)
        val targetAddr = InetAddress.getByName(hostIp.trim())

        ServerSocket(0).use { serverSocket ->
            serverSocket.soTimeout = 15_000
            val localPort = serverSocket.localPort
            onProgress(OtaProgress(0.05f, "Inviting $hostIp:$port via ArduinoOTA..."))
            onLog("ArduinoOTA: inviting $hostIp:$port (local TCP $localPort, ${firmwareBytes.size} B, MD5 ${md5.take(10)}...)")

            DatagramSocket().use { udp ->
                udp.soTimeout = 8_000
                val invite = "$FLASH_CMD $localPort ${firmwareBytes.size} $md5\n".toByteArray(Charsets.US_ASCII)
                udp.send(DatagramPacket(invite, invite.size, targetAddr, port))

                val replyBuf = ByteArray(256)
                val replyPkt = DatagramPacket(replyBuf, replyBuf.size)
                udp.receive(replyPkt)
                var reply = String(replyPkt.data, 0, replyPkt.length, Charsets.US_ASCII).trim()

                if (reply.startsWith("AUTH ")) {
                    if (password.isBlank()) {
                        throw IOException("Device requires an ArduinoOTA password.")
                    }
                    val nonce = reply.removePrefix("AUTH ").trim()
                    val cnonce = EspProtocol.md5Hex(UUID.randomUUID().toString().toByteArray())
                    val responseHash = computeArduinoOtaAuthHash(password, nonce, cnonce)
                    val authPacket = "$AUTH_CMD $cnonce $responseHash\n".toByteArray(Charsets.US_ASCII)
                    udp.send(DatagramPacket(authPacket, authPacket.size, targetAddr, port))

                    val authReplyPkt = DatagramPacket(replyBuf, replyBuf.size)
                    udp.receive(authReplyPkt)
                    reply = String(authReplyPkt.data, 0, authReplyPkt.length, Charsets.US_ASCII).trim()
                }

                if (reply != "OK") {
                    throw IOException("ArduinoOTA invitation rejected: $reply")
                }
            }

            onProgress(OtaProgress(0.12f, "ESP32 accepted OTA — streaming firmware..."))
            onLog("ArduinoOTA: ESP32 connected; streaming ${firmwareBytes.size} bytes...")

            serverSocket.accept().use { client ->
                client.soTimeout = 15_000
                val output = client.getOutputStream()
                val input = client.getInputStream()
                val chunkSize = 1460
                var sent = 0
                val ackBuf = ByteArray(64)

                while (sent < firmwareBytes.size) {
                    currentCoroutineContext().ensureActive()
                    val len = minOf(chunkSize, firmwareBytes.size - sent)
                    output.write(firmwareBytes, sent, len)
                    output.flush()
                    sent += len

                    // Read non-blocking / short ack if device reports chunk progress
                    if (input.available() > 0) {
                        input.read(ackBuf)
                    }
                    val frac = 0.12f + (sent.toFloat() / firmwareBytes.size.toFloat()) * 0.84f
                    onProgress(
                        OtaProgress(
                            fraction = frac.coerceIn(0f, 0.96f),
                            message = "Wi-Fi OTA streaming (${sent / 1024}/${firmwareBytes.size / 1024} KB)...",
                            bytesSent = sent,
                            totalBytes = firmwareBytes.size,
                        ),
                    )
                }

                onProgress(OtaProgress(0.97f, "Waiting for ESP32 OTA verification..."))
                val finalBuf = ByteArray(128)
                val n = runCatching { input.read(finalBuf) }.getOrDefault(0)
                val finalMsg = if (n > 0) String(finalBuf, 0, n, Charsets.US_ASCII).trim() else "OK"
                if (finalMsg.contains("ERR", ignoreCase = true) || finalMsg.contains("FAIL", ignoreCase = true)) {
                    throw IOException("ArduinoOTA device error: $finalMsg")
                }
                onLog("ArduinoOTA complete ($finalMsg) ★")
                onProgress(
                    OtaProgress(
                        fraction = 1f,
                        message = "Wireless OTA complete & rebooting ★",
                        bytesSent = firmwareBytes.size,
                        totalBytes = firmwareBytes.size,
                    ),
                )
            }
        }
    }

    suspend fun uploadHttpMultipartOta(
        hostIp: String,
        port: Int = 80,
        path: String = "/update",
        firmwareBytes: ByteArray,
        fileName: String = "firmware.bin",
        onLog: (String) -> Unit = {},
        onProgress: (OtaProgress) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        if (firmwareBytes.isEmpty()) throw IOException("Firmware image is empty.")
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        val endpoint = "http://${hostIp.trim()}:$port$normalizedPath"
        val boundary = "----SparkletOta${System.currentTimeMillis()}"
        val head = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"update\"; filename=\"$fileName\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val totalLen = head.size.toLong() + firmwareBytes.size.toLong() + tail.size.toLong()

        onLog("HTTP OTA: POST $endpoint (${firmwareBytes.size} B)...")
        onProgress(OtaProgress(0.08f, "Uploading OTA image to $hostIp$normalizedPath..."))

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 45_000
            setFixedLengthStreamingMode(totalLen)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", "Sparklet-OTA/0.5")
        }

        try {
            conn.outputStream.use { os ->
                os.write(head)
                var sent = 0
                val chunkSize = 8192
                while (sent < firmwareBytes.size) {
                    currentCoroutineContext().ensureActive()
                    val len = minOf(chunkSize, firmwareBytes.size - sent)
                    os.write(firmwareBytes, sent, len)
                    sent += len
                    val frac = 0.10f + (sent.toFloat() / firmwareBytes.size.toFloat()) * 0.85f
                    onProgress(
                        OtaProgress(
                            fraction = frac.coerceIn(0f, 0.95f),
                            message = "Uploading HTTP OTA (${sent / 1024}/${firmwareBytes.size / 1024} KB)...",
                            bytesSent = sent,
                            totalBytes = firmwareBytes.size,
                        ),
                    )
                }
                os.write(tail)
                os.flush()
            }

            val code = conn.responseCode
            if (code !in 200..399) {
                throw IOException("HTTP OTA failed on $endpoint (HTTP $code)")
            }
            onLog("HTTP OTA upload succeeded (HTTP $code) ★")
            onProgress(
                OtaProgress(
                    fraction = 1f,
                    message = "HTTP OTA complete (HTTP $code) & rebooting ★",
                    bytesSent = firmwareBytes.size,
                    totalBytes = firmwareBytes.size,
                ),
            )
        } finally {
            conn.disconnect()
        }
    }
}
