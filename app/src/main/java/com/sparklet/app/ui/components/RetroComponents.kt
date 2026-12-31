// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.theme.SparkletTheme
import kotlin.math.cos
import kotlin.math.sin

/**
 * Classic 1950s Googie four-point starburst with optional orbital ring.
 */
@Composable
fun AtomicStarburst(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    showOrbit: Boolean = false,
    orbitColor: Color = color.copy(alpha = 0.45f),
) {
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val outerR = this.size.minDimension * 0.48f
        val innerR = outerR * 0.24f

        if (showOrbit) {
            rotate(degrees = -24f, pivot = Offset(cx, cy)) {
                drawOval(
                    color = orbitColor,
                    topLeft = Offset(cx - outerR * 0.96f, cy - outerR * 0.36f),
                    size = Size(outerR * 1.92f, outerR * 0.72f),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }
        }

        val starPath = Path().apply {
            for (i in 0 until 8) {
                val r = if (i % 2 == 0) outerR else innerR
                val angle = Math.toRadians(i * 45.0 - 90.0)
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(starPath, color = color)
    }
}

/**
 * 1950s Space-Age Sparklet logo emblem: a sleek retro finned rocket ascending
 * through a tilted atomic orbital ring with dusty coral fins, periwinkle
 * porthole, marigold thruster flame, and twin Googie 4-point starbursts.
 */
@Composable
fun SparkletRocketEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
) {
    val colors = SparkletTheme.colors
    val surface = MaterialTheme.colorScheme.surfaceContainerLow

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val strokeW = (w * 0.036f).coerceAtLeast(1.4.dp.toPx())

        // Dusty seafoam circular emblem field
        drawCircle(
            color = colors.seafoam,
            radius = w * 0.46f,
            center = Offset(cx, cy),
        )
        drawCircle(
            color = colors.panelBorder,
            radius = w * 0.46f,
            center = Offset(cx, cy),
            style = Stroke(width = strokeW),
        )

        // Tilted 1950s atomic orbital ring
        rotate(degrees = -26f, pivot = Offset(cx, cy)) {
            drawOval(
                color = colors.marigold.copy(alpha = 0.88f),
                topLeft = Offset(cx - w * 0.40f, cy - h * 0.15f),
                size = Size(w * 0.80f, h * 0.30f),
                style = Stroke(width = (w * 0.032f).coerceAtLeast(1.3.dp.toPx())),
            )
        }

        // Ascending 1950s retro rocket rotated 38 degrees northeast
        rotate(degrees = 38f, pivot = Offset(cx, cy)) {
            // Outer thruster flame (dusty coral)
            val flameOuter = Path().apply {
                moveTo(cx - w * 0.075f, cy + h * 0.17f)
                lineTo(cx, cy + h * 0.34f)
                lineTo(cx + w * 0.075f, cy + h * 0.17f)
                close()
            }
            drawPath(flameOuter, color = colors.coral)
            drawPath(flameOuter, color = colors.panelBorder, style = Stroke(width = strokeW * 0.8f))

            // Inner thruster core (dusty marigold)
            val flameCore = Path().apply {
                moveTo(cx - w * 0.04f, cy + h * 0.17f)
                lineTo(cx, cy + h * 0.27f)
                lineTo(cx + w * 0.04f, cy + h * 0.17f)
                close()
            }
            drawPath(flameCore, color = colors.marigold)

            // Swept tail fins (dusty coral)
            val leftFin = Path().apply {
                moveTo(cx - w * 0.10f, cy + h * 0.01f)
                lineTo(cx - w * 0.22f, cy + h * 0.16f)
                lineTo(cx - w * 0.09f, cy + h * 0.16f)
                close()
            }
            val rightFin = Path().apply {
                moveTo(cx + w * 0.10f, cy + h * 0.01f)
                lineTo(cx + w * 0.22f, cy + h * 0.16f)
                lineTo(cx + w * 0.09f, cy + h * 0.16f)
                close()
            }
            drawPath(leftFin, color = colors.coral)
            drawPath(leftFin, color = colors.panelBorder, style = Stroke(width = strokeW * 0.85f))
            drawPath(rightFin, color = colors.coral)
            drawPath(rightFin, color = colors.panelBorder, style = Stroke(width = strokeW * 0.85f))

            // Rocket fuselage (warm cream)
            val body = Path().apply {
                moveTo(cx, cy - h * 0.30f)
                cubicTo(
                    cx + w * 0.11f, cy - h * 0.19f,
                    cx + w * 0.13f, cy - h * 0.04f,
                    cx + w * 0.10f, cy + h * 0.17f,
                )
                lineTo(cx - w * 0.10f, cy + h * 0.17f)
                cubicTo(
                    cx - w * 0.13f, cy - h * 0.04f,
                    cx - w * 0.11f, cy - h * 0.19f,
                    cx, cy - h * 0.30f,
                )
                close()
            }
            drawPath(body, color = surface)
            drawPath(body, color = colors.panelBorder, style = Stroke(width = strokeW))

            // Nosecone stripe (dusty marigold)
            drawLine(
                color = colors.marigold,
                start = Offset(cx - w * 0.07f, cy - h * 0.16f),
                end = Offset(cx + w * 0.07f, cy - h * 0.16f),
                strokeWidth = strokeW * 1.4f,
                cap = StrokeCap.Round,
            )

            // Porthole window (dusty periwinkle + glass glint)
            val portY = cy - h * 0.02f
            drawCircle(
                color = colors.periwinkle,
                radius = w * 0.068f,
                center = Offset(cx, portY),
            )
            drawCircle(
                color = colors.panelBorder,
                radius = w * 0.068f,
                center = Offset(cx, portY),
                style = Stroke(width = strokeW * 0.8f),
            )
            drawCircle(
                color = surface,
                radius = w * 0.02f,
                center = Offset(cx - w * 0.022f, portY - h * 0.022f),
            )
        }

        // Twin Googie 4-point starburst accents
        fun drawMiniStar(starX: Float, starY: Float, outerR: Float, starColor: Color) {
            val innerR = outerR * 0.28f
            val path = Path().apply {
                for (i in 0 until 8) {
                    val r = if (i % 2 == 0) outerR else innerR
                    val angle = Math.toRadians(i * 45.0 - 90.0)
                    val px = starX + (r * cos(angle)).toFloat()
                    val py = starY + (r * sin(angle)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(path, color = starColor)
        }
        drawMiniStar(w * 0.24f, h * 0.25f, w * 0.085f, surface)
        drawMiniStar(w * 0.77f, h * 0.74f, w * 0.065f, colors.marigold)
    }
}

/**
 * Mid-century instrument panel card with crisp print-ink outline, offset tactile
 * shadow, and optional enamel accent stripe along the top edge.
 */
@Composable
fun RetroPanelCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(18.dp)

    Box(modifier = modifier) {
        // Hard-edged 1950s print offset shadow
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 3.dp, y = 4.dp)
                .clip(shape)
                .background(colors.panelShadow),
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.8.dp, colors.panelBorder),
        ) {
            Column {
                if (accentColor != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .background(accentColor),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .background(colors.panelBorder),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(contentPadding),
                    content = content,
                )
            }
        }
    }
}

/**
 * Tactile 1950s control-deck push button with animated 3D press depression.
 */
@Composable
fun RetroPushButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.secondary,
    contentColor: Color = MaterialTheme.colorScheme.onSecondary,
    enabled: Boolean = true,
) {
    val colors = SparkletTheme.colors
    val feedback = com.sparklet.app.ui.feedback.LocalRetroFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressOffset by animateDpAsState(
        targetValue = if (isPressed || !enabled) 3.dp else 0.dp,
        animationSpec = tween(durationMillis = 80),
        label = "pushButtonOffset",
    )
    val shape = RoundedCornerShape(50)

    Box(modifier = modifier.height(48.dp)) {
        // Bottom bezel shadow
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = 3.dp)
                .clip(shape)
                .background(colors.panelBorder),
        )

        // Tactile enamel button cap
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = pressOffset)
                .clip(shape)
                .background(if (enabled) containerColor else containerColor.copy(alpha = 0.5f))
                .border(1.8.dp, colors.panelBorder, shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = {
                        feedback?.onButtonPress()
                        onClick()
                    },
                )
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
        }
    }
}

/**
 * Glowing vintage pilot jewel indicator lamp (e.g. USB-C Connected / Flashing / Standby).
 */
@Composable
fun StatusJewelLamp(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false,
) {
    val extended = SparkletTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "jewelLamp")
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = if (pulsing) 0.72f else 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "jewelGlow",
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(18.dp)) {
                // Soft outer phosphor halo
                drawCircle(
                    color = color.copy(alpha = glowAlpha),
                    radius = size.minDimension * 0.50f,
                )
                // Chrome bezel ring
                drawCircle(
                    color = extended.panelBorder,
                    radius = size.minDimension * 0.36f,
                )
                // Jewel core
                drawCircle(
                    color = color,
                    radius = size.minDimension * 0.28f,
                )
                // Glass highlight glint
                drawCircle(
                    color = Color.White.copy(alpha = 0.65f),
                    radius = size.minDimension * 0.09f,
                    center = Offset(size.width * 0.42f, size.height * 0.40f),
                )
            }
        }
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Retro-futuristic segmented oscilloscope flash meter that shifts smoothly across
 * Sparklet's dusty pigments (seafoam -> marigold -> coral) as firmware writes complete.
 */
@Composable
fun OscilloscopeFlashMeter(
    progress: Float,
    modifier: Modifier = Modifier,
    segments: Int = 16,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val colors = SparkletTheme.colors
    val activeSegments = (clamped * segments).toInt()
    val shape = RoundedCornerShape(10.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.5.dp, colors.panelBorder, shape)
            .padding(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (index in 0 until segments) {
                val fraction = index.toFloat() / (segments - 1).coerceAtLeast(1)
                val litColor = when {
                    fraction < 0.50f -> colors.seafoam
                    fraction < 0.80f -> colors.marigold
                    else -> colors.coral
                }
                val isLit = index < activeSegments || (clamped >= 0.999f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            if (isLit) litColor else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(
                            width = 1.dp,
                            color = if (isLit) colors.panelBorder else colors.panelBorder.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(4.dp),
                        ),
                )
            }
        }
    }
}

/**
 * Dusty colorful retro pill tag for ESP32 chip families, baud rates, or firmware categories.
 */
@Composable
fun DustyTagPill(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(50)

    Row(
        modifier = modifier
            .clip(shape)
            .background(accentColor.copy(alpha = if (colors.isDark) 0.24f else 0.18f))
            .border(1.2.dp, accentColor.copy(alpha = 0.85f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accentColor),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Spaced uppercase 1950s instrument-console section divider with a tiny starburst.
 */
@Composable
fun AtomicSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    starColor: Color = SparkletTheme.colors.marigold,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AtomicStarburst(color = starColor, size = 16.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.2.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        )
    }
}
