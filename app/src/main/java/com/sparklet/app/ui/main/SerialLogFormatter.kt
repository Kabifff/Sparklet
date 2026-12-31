// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.main

enum class SerialLogSeverity {
    ERROR,
    WARN,
    INFO,
    DEBUG,
    DEFAULT,
}

/**
 * Strips raw ANSI escape sequences from ESP32 UART logs and classifies ESP-IDF /
 * Sparklet log lines for dusty retro syntax highlighting.
 */
object SerialLogFormatter {
    private val ansiRegex = Regex("\\u001B\\[[;\\d]*[ -/]*[@-~]")
    private val espErrorRegex = Regex("(^|\\s)E \\(\\d+\\)|\\bERROR\\b|\\bGuru Meditation\\b|\\bBacktrace:\\b", RegexOption.IGNORE_CASE)
    private val espWarnRegex = Regex("(^|\\s)W \\(\\d+\\)|\\bWARN(ING)?\\b", RegexOption.IGNORE_CASE)
    private val espInfoRegex = Regex("(^|\\s)I \\(\\d+\\)|★|\\bMD5 OK\\b|\\bProvisioned\\b")
    private val espDebugRegex = Regex("(^|\\s)[DV] \\(\\d+\\)|^ets |^rst:|^boot:|^load:")

    fun cleanLine(raw: String): String =
        ansiRegex.replace(raw, "").replace("\u0000", "")

    fun classify(cleanLine: String): SerialLogSeverity = when {
        espErrorRegex.containsMatchIn(cleanLine) -> SerialLogSeverity.ERROR
        espWarnRegex.containsMatchIn(cleanLine) -> SerialLogSeverity.WARN
        espInfoRegex.containsMatchIn(cleanLine) -> SerialLogSeverity.INFO
        espDebugRegex.containsMatchIn(cleanLine) -> SerialLogSeverity.DEBUG
        else -> SerialLogSeverity.DEFAULT
    }
}
