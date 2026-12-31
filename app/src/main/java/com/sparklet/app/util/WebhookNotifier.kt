// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class WebhookFormat(val label: String) {
    DISCORD("Discord"),
    SLACK("Slack"),
    NTFY("ntfy.sh"),
    GENERIC_JSON("Generic JSON / Home Assistant"),
}

/**
 * Full-edition optional Webhook notifier that pings Discord, Slack, ntfy.sh, or Home Assistant
 * when a flash, OTA upload, or multi-board Batch Flashing session finishes.
 */
object WebhookNotifier {
    fun detectFormat(url: String): WebhookFormat {
        val lower = url.trim().lowercase()
        return when {
            lower.contains("discord.com/api/webhooks") || lower.contains("discordapp.com/api/webhooks") -> WebhookFormat.DISCORD
            lower.contains("hooks.slack.com") -> WebhookFormat.SLACK
            lower.contains("ntfy.sh/") || lower.contains("/ntfy/") -> WebhookFormat.NTFY
            else -> WebhookFormat.GENERIC_JSON
        }
    }

    fun buildPayload(
        url: String,
        title: String,
        message: String,
        chipLabel: String,
        success: Boolean,
    ): Pair<String, String> {
        val format = detectFormat(url)
        val icon = if (success) "✅" else "⚠️"
        return when (format) {
            WebhookFormat.DISCORD -> {
                val json = JSONObject().put("content", "$icon **$title** ($chipLabel)\n$message")
                "application/json; charset=utf-8" to json.toString()
            }
            WebhookFormat.SLACK -> {
                val json = JSONObject().put("text", "$icon *$title* ($chipLabel) — $message")
                "application/json; charset=utf-8" to json.toString()
            }
            WebhookFormat.NTFY -> {
                "text/plain; charset=utf-8" to "$title ($chipLabel): $message"
            }
            WebhookFormat.GENERIC_JSON -> {
                val json = JSONObject().apply {
                    put("event", "sparklet_flash_complete")
                    put("title", title)
                    put("message", message)
                    put("chip", chipLabel)
                    put("success", success)
                }
                "application/json; charset=utf-8" to json.toString()
            }
        }
    }

    suspend fun send(
        webhookUrl: String,
        title: String,
        message: String,
        chipLabel: String,
        success: Boolean,
    ): Int = withContext(Dispatchers.IO) {
        val trimmed = webhookUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) {
            throw IOException("Webhook URL must start with https:// or http://")
        }
        val format = detectFormat(trimmed)
        val (contentType, body) = buildPayload(trimmed, title, message, chipLabel, success)
        val conn = (URL(trimmed).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("User-Agent", "Sparklet-Webhook/0.6")
            if (format == WebhookFormat.NTFY) {
                setRequestProperty("Title", title)
            }
        }
        try {
            conn.outputStream.use { os ->
                os.write(body.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("Webhook endpoint returned HTTP $code")
            }
            code
        } finally {
            conn.disconnect()
        }
    }
}
