// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Googie & mid-century molded-chassis shapes: generous corner radii for
 * instrument panels and pill-shaped tactile push-buttons.
 */
val SparkletShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
