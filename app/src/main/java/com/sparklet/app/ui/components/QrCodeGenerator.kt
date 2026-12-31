// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.theme.SparkletPalette
import com.sparklet.app.ui.theme.SparkletTheme

data class QrMatrix(
    val size: Int,
    val modules: BooleanArray,
) {
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level L,
 * Versions 1..12) for sharing Sparklet profiles offline at workshops & radio clubs.
 */
object QrCodeEncoder {
    // Version 1..12 specs for ECC Level L: [dataCodewords, ecCodewordsPerBlock, numBlocks]
    private val VERSION_L_SPECS = arrayOf(
        intArrayOf(0, 0, 0), // unused index 0
        intArrayOf(19, 7, 1), // V1  21x21
        intArrayOf(34, 10, 1), // V2  25x25
        intArrayOf(55, 15, 1), // V3  29x29
        intArrayOf(80, 20, 1), // V4  33x33
        intArrayOf(108, 26, 1), // V5  37x37
        intArrayOf(136, 18, 2), // V6  41x41
        intArrayOf(156, 20, 2), // V7  45x45
        intArrayOf(194, 24, 2), // V8  49x49
        intArrayOf(232, 30, 2), // V9  53x53
        intArrayOf(274, 18, 4), // V10 57x57
        intArrayOf(324, 20, 4), // V11 61x61
        intArrayOf(370, 24, 4), // V12 65x65
    )

    private val ALIGNMENT_CENTERS = arrayOf(
        intArrayOf(), // 0
        intArrayOf(), // 1
        intArrayOf(6, 18), // 2
        intArrayOf(6, 22), // 3
        intArrayOf(6, 26), // 4
        intArrayOf(6, 30), // 5
        intArrayOf(6, 34), // 6
        intArrayOf(6, 22, 38), // 7
        intArrayOf(6, 24, 42), // 8
        intArrayOf(6, 26, 46), // 9
        intArrayOf(6, 28, 50), // 10
        intArrayOf(6, 30, 54), // 11
        intArrayOf(6, 32, 58), // 12
    )

    // Precomputed 15-bit BCH format string for ECC Level L (01) + Mask 0 (000) -> 0x77C4
    private const val FORMAT_L_MASK0 = 0x77C4

    // Precomputed 18-bit version info strings for Versions 7..12
    private val VERSION_INFO = intArrayOf(
        0, 0, 0, 0, 0, 0, 0,
        0x07C94, 0x085BC, 0x09A99, 0x0A4D3, 0x0BBF6, 0x0C762,
    )

    fun encode(text: String): QrMatrix {
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        var version = -1
        for (v in 1..12) {
            val countBits = if (v < 10) 8 else 16
            val neededBits = 4 + countBits + rawBytes.size * 8
            if (neededBits <= VERSION_L_SPECS[v][0] * 8) {
                version = v
                break
            }
        }
        require(version > 0) { "QR payload (${rawBytes.size} bytes) exceeds Version 12 capacity." }

        val dataCapacity = VERSION_L_SPECS[version][0]
        val ecPerBlock = VERSION_L_SPECS[version][1]
        val numBlocks = VERSION_L_SPECS[version][2]

        // 1. Build bit stream (Byte mode 0100 + length + bytes + terminator + pad bytes)
        val bits = ArrayList<Int>(dataCapacity * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in (count - 1) downTo 0) bits.add((value ushr i) and 1)
        }
        pushBits(0b0100, 4)
        pushBits(rawBytes.size, if (version < 10) 8 else 16)
        for (b in rawBytes) pushBits(b.toInt() and 0xFF, 8)
        val maxBits = dataCapacity * 8
        pushBits(0, minOf(4, maxBits - bits.size))
        while (bits.size % 8 != 0) bits.add(0)
        var padToggle = 0
        while (bits.size < maxBits) {
            pushBits(if (padToggle % 2 == 0) 0xEC else 0x11, 8)
            padToggle++
        }

        val dataCodewords = ByteArray(dataCapacity) { idx ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[idx * 8 + b]
            v.toByte()
        }

        // 2. Split into Reed-Solomon blocks and interleave data + EC codewords
        val shortBlockLen = dataCapacity / numBlocks
        val numLongBlocks = dataCapacity % numBlocks
        val numShortBlocks = numBlocks - numLongBlocks
        val blocks = ArrayList<ByteArray>(numBlocks)
        val ecBlocks = ArrayList<ByteArray>(numBlocks)
        val gen = rsGeneratorPoly(ecPerBlock)
        var cursor = 0
        for (b in 0 until numBlocks) {
            val len = shortBlockLen + if (b >= numShortBlocks) 1 else 0
            val block = dataCodewords.copyOfRange(cursor, cursor + len)
            cursor += len
            blocks.add(block)
            ecBlocks.add(rsComputeRemainder(block, gen))
        }

        val allCodewords = ArrayList<Int>(dataCapacity + ecPerBlock * numBlocks)
        val maxBlockLen = shortBlockLen + if (numLongBlocks > 0) 1 else 0
        for (i in 0 until maxBlockLen) {
            for (b in 0 until numBlocks) {
                if (i < blocks[b].size) allCodewords.add(blocks[b][i].toInt() and 0xFF)
            }
        }
        for (i in 0 until ecPerBlock) {
            for (b in 0 until numBlocks) {
                allCodewords.add(ecBlocks[b][i].toInt() and 0xFF)
            }
        }

        // 3. Draw function patterns onto size x size matrix
        val size = version * 4 + 17
        val modules = BooleanArray(size * size)
        val isFunction = BooleanArray(size * size)

        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                modules[y * size + x] = dark
                isFunction[y * size + x] = true
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Three 7x7 finder patterns + separators
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    setFunc(cx + dx, cy + dy, dist != 2 && dist != 4)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Alignment patterns (Versions >= 2)
        val centers = ALIGNMENT_CENTERS[version]
        for (cy in centers) {
            for (cx in centers) {
                if ((cx == 6 && cy == 6) || (cx == 6 && cy == size - 7) || (cx == size - 7 && cy == 6)) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        setFunc(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
                    }
                }
            }
        }

        // Reserve & write format info (Level L, Mask 0)
        for (i in 0..5) setFunc(8, i, ((FORMAT_L_MASK0 ushr i) and 1) != 0)
        setFunc(8, 7, ((FORMAT_L_MASK0 ushr 6) and 1) != 0)
        setFunc(8, 8, ((FORMAT_L_MASK0 ushr 7) and 1) != 0)
        setFunc(7, 8, ((FORMAT_L_MASK0 ushr 8) and 1) != 0)
        for (i in 9..14) setFunc(14 - i, 8, ((FORMAT_L_MASK0 ushr i) and 1) != 0)
        for (i in 0..7) setFunc(size - 1 - i, 8, ((FORMAT_L_MASK0 ushr i) and 1) != 0)
        for (i in 8..14) setFunc(8, size - 15 + i, ((FORMAT_L_MASK0 ushr i) and 1) != 0)
        setFunc(8, size - 8, true) // Dark module

        // Version info (Versions >= 7)
        if (version >= 7) {
            val vBits = VERSION_INFO[version]
            for (i in 0 until 18) {
                val dark = ((vBits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFunc(a, b, dark)
                setFunc(b, a, dark)
            }
        }

        // 4. Zig-zag data placement with Mask 0 ((x + y) % 2 == 0)
        var bitIdx = 0
        val totalBits = allCodewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            val upward = ((right + 1) and 2) == 0
            for (vert in 0 until size) {
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    if (!isFunction[y * size + x]) {
                        var dark = false
                        if (bitIdx < totalBits) {
                            dark = ((allCodewords[bitIdx ushr 3] ushr (7 - (bitIdx and 7))) and 1) != 0
                            bitIdx++
                        }
                        if ((x + y) % 2 == 0) dark = !dark // Mask 0
                        modules[y * size + x] = dark
                    }
                }
            }
            right -= 2
        }

        return QrMatrix(size = size, modules = modules)
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var z = 0
        for (i in 0 until 8) {
            if ((y and 1) != 0) z = z xor x
            val hi = (x and 0x80) != 0
            x = (x shl 1) and 0xFF
            if (hi) x = x xor 0x1D
            y = y ushr 1
        }
        return z
    }

    private fun rsGeneratorPoly(degree: Int): ByteArray {
        val result = ByteArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMul(result[j].toInt() and 0xFF, root).toByte()
                if (j + 1 < degree) {
                    result[j] = (result[j].toInt() xor (result[j + 1].toInt() and 0xFF)).toByte()
                }
            }
            root = gfMul(root, 0x02)
        }
        return result
    }

    private fun rsComputeRemainder(data: ByteArray, divisor: ByteArray): ByteArray {
        val result = ByteArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() xor result[0].toInt()) and 0xFF
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in divisor.indices) {
                result[i] = (result[i].toInt() xor gfMul(divisor[i].toInt() and 0xFF, factor)).toByte()
            }
        }
        return result
    }
}

@Composable
fun SparkletQrCodeCanvas(
    content: String,
    modifier: Modifier = Modifier,
    size: Dp = 210.dp,
) {
    val colors = SparkletTheme.colors
    val matrix = remember(content) {
        runCatching { QrCodeEncoder.encode(content) }.getOrNull()
    }
    if (matrix == null) return

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SparkletPalette.PorcelainPanel)
            .border(1.6.dp, colors.panelBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val quiet = 2
            val total = matrix.size + quiet * 2
            val cell = this.size.minDimension / total.toFloat()
            for (y in 0 until matrix.size) {
                for (x in 0 until matrix.size) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = SparkletPalette.MidnightCobaltInk,
                            topLeft = Offset((x + quiet) * cell, (y + quiet) * cell),
                            size = Size(cell + 0.5f, cell + 0.5f),
                        )
                    }
                }
            }
        }
    }
}
