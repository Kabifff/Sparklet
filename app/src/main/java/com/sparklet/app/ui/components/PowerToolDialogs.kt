// SPDX-License-Identifier: GPL-3.0-or-later
package com.sparklet.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sparklet.app.ui.theme.SparkletTheme

/**
 * Retro dialog for sending Wi-Fi credentials over USB-C UART via Improv Serial v1.
 */
@Composable
fun ImprovWifiDialog(
    onDismiss: () -> Unit,
    onProvision: (ssid: String, password: String) -> Unit,
) {
    val colors = SparkletTheme.colors
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(colors.periwinkle),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .background(colors.panelBorder),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Improv Wi-Fi Provision",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "SEND WI-FI OVER USB-C SERIAL (ESPHOME / WLED)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AtomicStarburst(color = colors.periwinkle, size = 20.dp)
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.seafoam,
                        unfocusedBorderColor = colors.panelBorder.copy(alpha = 0.6f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )

                    OutlinedTextField(
                        value = ssid,
                        onValueChange = {
                            ssid = it
                            error = null
                        },
                        label = { Text("2.4 GHz Wi-Fi Network (SSID)") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Wi-Fi Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (error != null) {
                        Text(
                            text = error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.terracotta,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RetroPushButton(
                            label = "Cancel",
                            onClick = onDismiss,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Send Wi-Fi",
                            onClick = {
                                if (ssid.trim().isEmpty()) {
                                    error = "Enter your 2.4 GHz Wi-Fi SSID."
                                } else {
                                    onProvision(ssid.trim(), password)
                                }
                            },
                            containerColor = colors.periwinkle,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Retro dialog for importing a third-party ESP Web Tools `manifest.json` URL or custom
 * Sparklet JSON catalog URL directly into Sparklet.
 */
@Composable
fun ImportManifestDialog(
    onDismiss: () -> Unit,
    onImport: (url: String) -> Unit,
) {
    val colors = SparkletTheme.colors
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(colors.plum),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .background(colors.panelBorder),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Import Manifest / Feed",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "ESP WEB TOOLS MANIFEST.JSON OR CUSTOM CATALOG",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AtomicStarburst(color = colors.plum, size = 20.dp)
                    }

                    Text(
                        text = "Paste any ESP Web Tools manifest.json URL (used by ESPHome, WLED, Tasmota, and community web flashers) to automatically import its chip targets and multi-part offsets.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.seafoam,
                        unfocusedBorderColor = colors.panelBorder.copy(alpha = 0.6f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )

                    OutlinedTextField(
                        value = url,
                        onValueChange = {
                            url = it
                            error = null
                        },
                        label = { Text("Manifest or Catalog URL") },
                        placeholder = { Text("https://example.org/manifest.json") },
                        singleLine = true,
                        textStyle = SparkletTheme.telemetry.hexCaption,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (error != null) {
                        Text(
                            text = error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.terracotta,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RetroPushButton(
                            label = "Cancel",
                            onClick = onDismiss,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        RetroPushButton(
                            label = "Import URL",
                            onClick = {
                                val trimmed = url.trim()
                                if (!trimmed.startsWith("https://", ignoreCase = true) &&
                                    !trimmed.startsWith("http://", ignoreCase = true)
                                ) {
                                    error = "Enter a valid http:// or https:// JSON URL."
                                } else {
                                    onImport(trimmed)
                                }
                            },
                            containerColor = colors.plum,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                }
            }
        }
    }
}
