// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.flasher

/**
 * Tracks a multi-board "assembly line" batch flashing session (inspired by ESP Terminator's
 * Batch flashing mode) including per-board MAC address manifests for workshops & IoT rollouts.
 */
data class BatchBoardRecord(
    val unitIndex: Int,
    val timestampLabel: String,
    val chipLabel: String,
    val macAddress: String,
    val firmwareName: String,
    val success: Boolean,
    val detail: String = "",
)

data class BatchFlashState(
    val enabled: Boolean = false,
    val targetQuantity: Int = 5,
    val autoFlashOnAttach: Boolean = false,
    val records: List<BatchBoardRecord> = emptyList(),
) {
    val completedCount: Int get() = records.count { it.success }
    val failedCount: Int get() = records.count { !it.success }
    val isComplete: Boolean get() = enabled && completedCount >= targetQuantity

    fun statusSummary(): String = "$completedCount/$targetQuantity completed • $failedCount failed"

    fun toCsvManifest(): String {
        val sb = StringBuilder()
        sb.appendLine("unit_index,timestamp,chip,mac_address,firmware,status,detail")
        records.forEach { rec ->
            val safeFw = rec.firmwareName.replace("\"", "'")
            val safeDetail = rec.detail.replace("\"", "'")
            val status = if (rec.success) "OK" else "FAILED"
            sb.appendLine("${rec.unitIndex},\"${rec.timestampLabel}\",\"${rec.chipLabel}\",\"${rec.macAddress}\",\"$safeFw\",$status,\"$safeDetail\"")
        }
        return sb.toString()
    }
}
