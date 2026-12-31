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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sparklet.app.ui.theme.SparkletTheme

/**
 * 1950s Observatory radar diamond reticle with precision crosshair ticks
 * (distinct from starburst motifs).
 */
@Composable
fun AtomicStarburst(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    showOrbit: Boolean = false,
    orbitColor: Color = color.copy(alpha = 0.45f),
) {
    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.42f
        val stroke = (this.size.minDimension * 0.09f).coerceAtLeast(1.2.dp.toPx())

        if (showOrbit) {
            drawCircle(
                color = orbitColor,
                radius = r * 1.05f,
                center = Offset(cx, cy),
                style = Stroke(width = stroke * 0.8f),
            )
        }

        // Precision rotated telemetry diamond + crosshairs
        val diamond = Path().apply {
            moveTo(cx, cy - r * 0.68f)
            lineTo(cx + r * 0.68f, cy)
            lineTo(cx, cy + r * 0.68f)
            lineTo(cx - r * 0.68f, cy)
            close()
        }
        drawPath(diamond, color = color.copy(alpha = 0.28f))
        drawPath(diamond, color = color, style = Stroke(width = stroke))

        // Cardinal crosshair ticks
        drawLine(color, Offset(cx - r, cy), Offset(cx - r * 0.42f, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(cx + r * 0.42f, cy), Offset(cx + r, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(cx, cy - r), Offset(cx, cy - r * 0.42f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(cx, cy + r * 0.42f), Offset(cx, cy + r), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(color = color, radius = r * 0.18f, center = Offset(cx, cy))
    }
}

/**
 * 1950s Space-Age Observatory Avionics crest: chamfered dusty-cobalt blueprint
 * badge with concentric radar range rings, silver-porcelain rocket, dusty tangerine
 * delta fins, ion-violet porthole, and oscilloscope citron trajectory arc.
 */
@Composable
fun SparkletRocketEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
) {
    val colors = SparkletTheme.colors
    val porcelain = MaterialTheme.colorScheme.surfaceContainerLow

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val strokeW = (w * 0.036f).coerceAtLeast(1.4.dp.toPx())
        val pad = w * 0.06f
        val radius = CornerRadius(w * 0.22f, w * 0.22f)

        // Dusty cobalt avionics rounded-square badge
        drawRoundRect(
            color = colors.seafoam,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = radius,
        )

        // Blueprint range rings & subtle crosshair inside badge
        val gridTint = porcelain.copy(alpha = 0.22f)
        drawCircle(gridTint, radius = w * 0.34f, center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
        drawCircle(gridTint, radius = w * 0.20f, center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
        drawLine(gridTint, Offset(pad + w * 0.08f, cy), Offset(w - pad - w * 0.08f, cy), strokeWidth = 0.8.dp.toPx())
        drawLine(gridTint, Offset(cx, pad + h * 0.08f), Offset(cx, h - pad - h * 0.08f), strokeWidth = 0.8.dp.toPx())

        // Crisp anodized chassis border
        drawRoundRect(
            color = colors.panelBorder,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = radius,
            style = Stroke(width = strokeW),
        )

        // Oscilloscope citron orbital trajectory ellipse
        rotate(degrees = -28f, pivot = Offset(cx, cy)) {
            drawOval(
                color = colors.marigold,
                topLeft = Offset(cx - w * 0.37f, cy - h * 0.13f),
                size = Size(w * 0.74f, h * 0.26f),
                style = Stroke(width = (w * 0.032f).coerceAtLeast(1.3.dp.toPx())),
            )
        }

        // Ascending 1957 space-age rocket rotated 38 degrees
        rotate(degrees = 38f, pivot = Offset(cx, cy)) {
            // Thruster plume (tangerine + citron core)
            val flameOuter = Path().apply {
                moveTo(cx - w * 0.072f, cy + h * 0.17f)
                lineTo(cx, cy + h * 0.33f)
                lineTo(cx + w * 0.072f, cy + h * 0.17f)
                close()
            }
            drawPath(flameOuter, color = colors.coral)
            drawPath(flameOuter, color = colors.panelBorder, style = Stroke(width = strokeW * 0.75f))

            val flameCore = Path().apply {
                moveTo(cx - w * 0.036f, cy + h * 0.17f)
                lineTo(cx, cy + h * 0.26f)
                lineTo(cx + w * 0.036f, cy + h * 0.17f)
                close()
            }
            drawPath(flameCore, color = colors.marigold)

            // Delta fins (dusty tangerine)
            val leftFin = Path().apply {
                moveTo(cx - w * 0.095f, cy + h * 0.02f)
                lineTo(cx - w * 0.21f, cy + h * 0.16f)
                lineTo(cx - w * 0.085f, cy + h * 0.16f)
                close()
            }
            val rightFin = Path().apply {
                moveTo(cx + w * 0.095f, cy + h * 0.02f)
                lineTo(cx + w * 0.21f, cy + h * 0.16f)
                lineTo(cx + w * 0.085f, cy + h * 0.16f)
                close()
            }
            drawPath(leftFin, color = colors.coral)
            drawPath(leftFin, color = colors.panelBorder, style = Stroke(width = strokeW * 0.8f))
            drawPath(rightFin, color = colors.coral)
            drawPath(rightFin, color = colors.panelBorder, style = Stroke(width = strokeW * 0.8f))

            // Porcelain silver rocket fuselage
            val body = Path().apply {
                moveTo(cx, cy - h * 0.29f)
                cubicTo(
                    cx + w * 0.105f, cy - h * 0.18f,
                    cx + w * 0.125f, cy - h * 0.03f,
                    cx + w * 0.095f, cy + h * 0.17f,
                )
                lineTo(cx - w * 0.095f, cy + h * 0.17f)
                cubicTo(
                    cx - w * 0.125f, cy - h * 0.03f,
                    cx - w * 0.105f, cy - h * 0.18f,
                    cx, cy - h * 0.29f,
                )
                close()
            }
            drawPath(body, color = porcelain)
            drawPath(body, color = colors.panelBorder, style = Stroke(width = strokeW))

            // Nosecone telemetry stripe (citron)
            drawLine(
                color = colors.marigold,
                start = Offset(cx - w * 0.068f, cy - h * 0.15f),
                end = Offset(cx + w * 0.068f, cy - h * 0.15f),
                strokeWidth = strokeW * 1.4f,
                cap = StrokeCap.Round,
            )

            // Ion-violet cockpit porthole + glint
            val portY = cy - h * 0.015f
            drawCircle(color = colors.periwinkle, radius = w * 0.065f, center = Offset(cx, portY))
            drawCircle(
                color = colors.panelBorder,
                radius = w * 0.065f,
                center = Offset(cx, portY),
                style = Stroke(width = strokeW * 0.8f),
            )
            drawCircle(
                color = porcelain,
                radius = w * 0.02f,
                center = Offset(cx - w * 0.02f, portY - h * 0.02f),
            )
        }

        // Orbiting telemetry node blips (instead of starbursts)
        drawCircle(color = porcelain, radius = w * 0.042f, center = Offset(w * 0.24f, h * 0.26f))
        drawCircle(color = colors.marigold, radius = w * 0.036f, center = Offset(w * 0.77f, h * 0.74f))
    }
}

/**
 * 1950s Bell Labs / Collins Avionics precision instrument module card:
 * chamfered corners, subtle corner mounting rivets, anodized hairline trim,
 * and a vertical left-edge color calibration rail (distinct from top-stripe cards).
 */
@Composable
fun RetroPanelCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SparkletTheme.colors
    val shape = CutCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomEnd = 4.dp, bottomStart = 14.dp)
    val rivetColor = colors.chromeRim.copy(alpha = if (colors.isDark) 0.45f else 0.55f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.4.dp, colors.panelBorder.copy(alpha = if (colors.isDark) 0.85f else 0.78f)),
        shadowElevation = if (colors.isDark) 4.dp else 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .drawBehind {
                    // Subtle precision chassis corner mounting rivets
                    val inset = 7.dp.toPx()
                    val r = 1.6.dp.toPx()
                    drawCircle(rivetColor, radius = r, center = Offset(inset + if (accentColor != null) 5.dp.toPx() else 0f, inset))
                    drawCircle(rivetColor, radius = r, center = Offset(size.width - inset, size.height - inset))
                },
        ) {
            if (accentColor != null) {
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .fillMaxHeight()
                        .background(accentColor),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * 1950s rectangular machined Bakelite instrument key with subtle top chrome
 * specular rail and tactile vertical depression on press.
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
        targetValue = if (isPressed || !enabled) 2.5.dp else 0.dp,
        animationSpec = tween(durationMillis = 75),
        label = "instrumentKeyOffset",
    )
    val shape = RoundedCornerShape(9.dp)

    Box(modifier = modifier.height(46.dp)) {
        // Recessed aluminum key-well base
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = 2.5.dp)
                .clip(shape)
                .background(colors.panelBorder.copy(alpha = 0.85f)),
        )

        // Machined Bakelite key cap
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(y = pressOffset)
                .clip(shape)
                .background(if (enabled) containerColor else containerColor.copy(alpha = 0.48f))
                .border(1.4.dp, colors.panelBorder, shape)
                .drawBehind {
                    // Subtle top specular anodized highlight strip
                    drawLine(
                        color = Color.White.copy(alpha = if (colors.isDark) 0.18f else 0.28f),
                        start = Offset(4.dp.toPx(), 2.dp.toPx()),
                        end = Offset(size.width - 4.dp.toPx(), 2.dp.toPx()),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = {
                        feedback?.onButtonPress()
                        onClick()
                    },
                )
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Vintage hooded avionics pilot jewel indicator lamp with machined octagonal bezel.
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
        initialValue = 0.22f,
        targetValue = if (pulsing) 0.70f else 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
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
                drawCircle(color = color.copy(alpha = glowAlpha), radius = size.minDimension * 0.50f)
                drawCircle(color = extended.panelBorder, radius = size.minDimension * 0.36f)
                drawCircle(color = color, radius = size.minDimension * 0.27f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.72f),
                    radius = size.minDimension * 0.085f,
                    center = Offset(size.width * 0.42f, size.height * 0.38f),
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
 * Vintage vacuum-tube / Tektronix graduated bar-graph flash meter with
 * calibrated 0%..100% scale ticks and glowing cobalt -> citron -> tangerine cells.
 */
@Composable
fun OscilloscopeFlashMeter(
    progress: Float,
    modifier: Modifier = Modifier,
    segments: Int = 16,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val colors = SparkletTheme.colors
    val telemetry = SparkletTheme.telemetry
    val activeSegments = (clamped * segments).toInt()
    val shape = RoundedCornerShape(8.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.4.dp, colors.panelBorder, shape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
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
                        .height(14.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (isLit) litColor else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(
                            width = 0.9.dp,
                            color = if (isLit) colors.panelBorder else colors.panelBorder.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("0", "25", "50", "75", "100%").forEach { tick ->
                Text(
                    text = tick,
                    style = telemetry.hexCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }
    }
}

/**
 * Machined rectangular technical status badge with a square LED pip.
 */
@Composable
fun DustyTagPill(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(5.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(accentColor.copy(alpha = if (colors.isDark) 0.22f else 0.14f))
            .border(1.1.dp, accentColor.copy(alpha = 0.80f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(1.5.dp))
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
 * Calibrated 1950s schematic section header with radar diamond reticle
 * and a graduated ruler tick rail.
 */
@Composable
fun AtomicSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    starColor: Color = SparkletTheme.colors.marigold,
) {
    val ruleColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AtomicStarburst(color = starColor, size = 16.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(8.dp),
        ) {
            val midY = size.height / 2f
            drawLine(ruleColor, Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.1.dp.toPx())
            val step = 12.dp.toPx()
            var x = step
            while (x < size.width - 2.dp.toPx()) {
                drawLine(
                    ruleColor.copy(alpha = 0.7f),
                    Offset(x, midY - 2.5.dp.toPx()),
                    Offset(x, midY + 2.5.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
                x += step
            }
        }
    }
}
