// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.util

import com.sparklet.app.data.FlashHistoryEntry
import com.sparklet.app.flasher.BoardFlashSettings
import com.sparklet.app.flasher.EspChipInfo
import com.sparklet.app.usb.UsbDiagnosticDevice
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates ESP Terminator-style USB/Driver Diagnostics summaries and shareable Support Bundles
 * with optional sensitive-ID redaction (MAC addresses, LAN IPv4s, Wi-Fi credentials, webhooks).
 */
object SupportBundleBuilder {
    private val macRegex = Regex("""\b([0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}):[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}\b""")
    private val ipv4Regex = Regex("""\b(\d{1,3}\.\d{1,3})\.\d{1,3}\.\d{1,3}\b""")
    private val webhookTokenRegex = Regex("""(https?://[^\s/]+/(?:api/webhooks|services|hooks)/)[^\s"']+""", RegexOption.IGNORE_CASE)
    private val secretFieldRegex = Regex("""((?:ssid|password|pass|token|secret)\s*[:=]\s*)([^\s,;]+)""", RegexOption.IGNORE_CASE)

    fun redactSensitive(text: String): String {
        var out = macRegex.replace(text) { m -> "${m.groupValues[1]}:**:**:**" }
        out = ipv4Regex.replace(out) { m -> "${m.groupValues[1]}.***.***" }
        out = webhookTokenRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        out = secretFieldRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        return out
    }

    fun buildUsbDiagnosticsSummary(devices: List<UsbDiagnosticDevice>): String {
        val sb = StringBuilder()
        if (devices.isEmpty()) {
            sb.appendLine("No USB devices detected on Android OTG bus.")
            sb.appendLine("Troubleshooting hints:")
            sb.appendLine("• Verify your USB-C cable supports DATA (many charge-only cables omit D+/D-).")
            sb.appendLine("• On some phones (OnePlus/Oppo/Xiaomi), enable 'OTG Connection' in Android Settings.")
            sb.appendLine("• Try toggling Manual Boot Mode and holding the board's BOOT button while plugging in.")
            return sb.toString().trim()
        }
        devices.forEachIndexed { idx, d ->
            val badge = if (d.isEspCompatible) "READY" else "UNMATCHED"
            val perm = if (d.hasPermission) "Granted" else "Needs Permission"
            sb.appendLine("${idx + 1}. ${d.productName} [${d.vidPidHex}] — $badge")
            sb.appendLine("   Vendor: ${d.manufacturerName} • Driver: ${d.matchedDriver} • Permission: $perm")
            sb.appendLine("   Bus: ${d.devicePath} • Class: ${d.deviceClass} • Interfaces: ${d.interfaceSummary}")
        }
        return sb.toString().trim()
    }

    fun buildSupportBundle(
        appVersion: String,
        editionBadge: String,
        androidInfo: String,
        usbDevices: List<UsbDiagnosticDevice>,
        probedChip: EspChipInfo?,
        boardSettings: BoardFlashSettings,
        manualBootMode: Boolean,
        recentLogs: List<String>,
        missionHistory: List<FlashHistoryEntry>,
        redactSensitiveIds: Boolean = true,
        includeFullLogs: Boolean = true,
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("=== SPARKLET SUPPORT BUNDLE ===")
        sb.appendLine("App: Sparklet $appVersion ($editionBadge)")
        sb.appendLine("License: GPL-3.0-or-later")
        sb.appendLine("Host: $androidInfo")
        sb.appendLine("Flash Settings: ${boardSettings.summaryLine()} • Manual Boot: $manualBootMode")
        sb.appendLine("Probed Target: ${probedChip?.summaryLine() ?: "None"}")
        sb.appendLine()
        sb.appendLine("--- USB / DRIVER DIAGNOSTICS ---")
        sb.appendLine(buildUsbDiagnosticsSummary(usbDevices))
        sb.appendLine()
        sb.appendLine("--- RECENT MISSION HISTORY (${missionHistory.size}) ---")
        missionHistory.take(10).forEach { entry ->
            val status = if (entry.success) "OK" else "ERR"
            val ts = fmt.format(Date(entry.timestampMs))
            sb.appendLine("[$ts] $status ${entry.action}: ${entry.firmwareName} (${entry.chipLabel}, MAC ${entry.macAddress}) — ${entry.detail}")
        }
        if (includeFullLogs) {
            sb.appendLine()
            sb.appendLine("--- TERMINAL LOGS (${recentLogs.size} lines) ---")
            recentLogs.takeLast(120).forEach { line -> sb.appendLine(line) }
        }
        val raw = sb.toString()
        return if (redactSensitiveIds) redactSensitive(raw) else raw
    }
}
