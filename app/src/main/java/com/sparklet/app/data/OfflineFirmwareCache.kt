// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.data

import android.content.Context
import java.io.File

/**
 * Local "Field Kit" offline binary cache storing pinned single-image and
 * multi-part ESP32 firmware binaries so boards can be flashed with zero network access.
 */
class OfflineFirmwareCache(context: Context) {
    private val cacheRoot = File(context.filesDir, "field_kit_cache").apply { mkdirs() }

    private fun dirFor(resourceId: String): File {
        val safe = resourceId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(cacheRoot, safe)
    }

    private fun partFile(resourceId: String, partIndex: Int): File =
        File(dirFor(resourceId), "part_$partIndex.bin")

    fun saveSegment(resourceId: String, partIndex: Int, bytes: ByteArray) {
        val dir = dirFor(resourceId)
        if (!dir.exists()) dir.mkdirs()
        partFile(resourceId, partIndex).writeBytes(bytes)
    }

    fun readSegment(resourceId: String, partIndex: Int): ByteArray? {
        val file = partFile(resourceId, partIndex)
        return if (file.exists() && file.length() > 0L) file.readBytes() else null
    }

    fun isResourcePinned(resource: Esp32Resource): Boolean {
        val count = resource.resolvedSegments().size
        val dir = dirFor(resource.id)
        if (!dir.exists()) return false
        for (i in 0 until count) {
            val f = partFile(resource.id, i)
            if (!f.exists() || f.length() <= 0L) return false
        }
        return true
    }

    fun pinnedIdsFor(resources: List<Esp32Resource>): Set<String> =
        resources.filter { isResourcePinned(it) }.map { it.id }.toSet()

    fun removeResource(resourceId: String) {
        dirFor(resourceId).deleteRecursively()
    }

    fun clearAll() {
        cacheRoot.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun totalBytes(): Long {
        var total = 0L
        cacheRoot.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }
}
