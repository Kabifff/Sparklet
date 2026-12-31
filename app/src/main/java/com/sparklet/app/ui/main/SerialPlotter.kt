// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.components.DustyTagPill
import com.sparklet.app.ui.theme.SparkletTheme

/**
 * Parses Arduino Serial Plotter / telemetry lines into named numeric channels.
 * Supports:
 * - Labeled pairs: `temp:24.1,hum:52.0` or `rssi=-68 snr=7.5`
 * - Unlabeled numeric rows: `12.5, 48.2, 1024` -> `CH1`, `CH2`, `CH3`
 */
object SerialPlotterParser {
    private val labeledRegex = Regex("""([A-Za-z][A-Za-z0-9_.-]{0,15})\s*[:=]\s*([-+]?\d+(?:\.\d+)?)""")
    private val pureNumberRegex = Regex("""^[-+]?\d+(?:\.\d+)?$""")

    fun parseLine(line: String): Map<String, Float> {
        val cleaned = SerialLogFormatter.cleanLine(line).trim()
        if (cleaned.isEmpty() || cleaned.startsWith("[") || cleaned.startsWith(">")) {
            return emptyMap()
        }

        val labeledMatches = labeledRegex.findAll(cleaned).toList()
        if (labeledMatches.isNotEmpty()) {
            val map = LinkedHashMap<String, Float>()
            for (m in labeledMatches.take(6)) {
                val key = m.groupValues[1]
                val v = m.groupValues[2].toFloatOrNull() ?: continue
                if (v.isFinite()) map[key] = v
            }
            return map
        }

        val tokens = cleaned.split(',', '\t', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > 6) return emptyMap()
        if (!tokens.all { pureNumberRegex.matches(it) }) return emptyMap()

        val map = LinkedHashMap<String, Float>()
        tokens.forEachIndexed { idx, tok ->
            val v = tok.toFloatOrNull() ?: return@forEachIndexed
            if (v.isFinite()) map["CH${idx + 1}"] = v
        }
        return map
    }
}

/**
 * 1950s retro-futuristic CRT oscilloscope plotting up to 6 live UART telemetry channels
 * in Sparklet's dusty pigment palette.
 */
@Composable
fun RetroOscilloscopePlotter(
    channels: Map<String, List<Float>>,
    modifier: Modifier = Modifier,
) {
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val tracePalette = listOf(
        colors.seafoam,
        colors.coral,
        colors.marigold,
        colors.periwinkle,
        colors.rose,
        colors.sage,
    )

    val allValues = channels.values.flatten()
    val minVal = allValues.minOrNull() ?: 0f
    val maxVal = allValues.maxOrNull() ?: 100f
    val span = (maxVal - minVal).let { if (it < 0.0001f) 1f else it }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.6.dp, colors.panelBorder, RoundedCornerShape(14.dp))
                .padding(10.dp),
        ) {
            if (channels.isEmpty()) {
                Text(
                    text = "OSCILLOSCOPE STANDBY\nSend numeric UART data (e.g. temp:24.1,hum:51.5 or 12,45,98) to plot live waveforms.",
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(155.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val gridColor = colors.panelBorder.copy(alpha = if (colors.isDark) 0.25f else 0.16f)

                    // Retro CRT graticule grid (4 horizontal, 6 vertical divisions)
                    for (r in 0..4) {
                        val y = h * (r / 4f)
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                    }
                    for (c in 0..6) {
                        val x = w * (c / 6f)
                        drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                    }

                    // Plot each channel trace
                    channels.entries.forEachIndexed { idx, (_, series) ->
                        if (series.size < 2) return@forEachIndexed
                        val traceColor = tracePalette[idx % tracePalette.size]
                        val path = Path()
                        val padY = h * 0.08f
                        val drawH = h - padY * 2f
                        val maxIdx = (series.size - 1).coerceAtLeast(1)

                        series.forEachIndexed { sIdx, value ->
                            val x = w * (sIdx.toFloat() / maxIdx.toFloat())
                            val norm = ((value - minVal) / span).coerceIn(0f, 1f)
                            val y = h - padY - norm * drawH
                            if (sIdx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }

                        drawPath(
                            path = path,
                            color = traceColor,
                            style = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            ),
                        )
                    }
                }

                // Min / Max CRT readout labels
                Text(
                    text = "MAX ${"%.2f".format(maxVal)}",
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
                Text(
                    text = "MIN ${"%.2f".format(minVal)}",
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }

        if (channels.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                channels.entries.forEachIndexed { idx, (name, series) ->
                    val latest = series.lastOrNull() ?: 0f
                    DustyTagPill(
                        text = "$name: ${"%.2f".format(latest)}",
                        accentColor = tracePalette[idx % tracePalette.size],
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
