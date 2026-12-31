package com.sparklet.app.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sparklet.app.data.DefaultResourceCategories
import com.sparklet.app.data.Esp32ChipFamily
import com.sparklet.app.data.Esp32Resource
import com.sparklet.app.data.Esp32ResourceValidator
import com.sparklet.app.data.ResourceOrigin
import com.sparklet.app.data.ResourceSourceType
import com.sparklet.app.ui.theme.SparkletTheme

/**
 * 1950s retro-futuristic dialog for adding an ESP32 firmware resource by hand
 * (either via a direct firmware/release URL or a local .bin file picked from storage).
 */
@Composable
fun AddEsp32ResourceDialog(
    onDismiss: () -> Unit,
    onAddResource: (Esp32Resource) -> Unit,
) {
    val context = LocalContext.current
    val colors = SparkletTheme.colors

    var sourceType by remember { mutableStateOf(ResourceSourceType.REMOTE_URL) }
    var name by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("v1.0.0") }
    var chip by remember { mutableStateOf(Esp32ChipFamily.ESP32_S3) }
    var category by remember { mutableStateOf(DefaultResourceCategories.first()) }
    var sourceLocation by remember { mutableStateOf("") }
    var flashOffset by remember { mutableStateOf("0x10000") }
    var sha256 by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            sourceLocation = uri.toString()
            errorMessage = null
            if (name.isBlank()) {
                val displayName = resolveDisplayName(context, uri)
                if (!displayName.isNullOrBlank()) {
                    name = displayName.removeSuffix(".bin").removeSuffix(".BIN")
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(2.dp, colors.panelBorder),
        ) {
            Column {
                // Retro enamel stripe
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(colors.coral),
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
                        .verticalScroll(rememberScrollState())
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
                                text = "Add ESP32 Resource",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "MANUAL FIRMWARE URL OR LOCAL .BIN",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AtomicStarburst(color = colors.marigold, size = 22.dp)
                    }

                    // Source Type Switcher
                    val toggleShape = RoundedCornerShape(50)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(toggleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(1.5.dp, colors.panelBorder, toggleShape)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ResourceSourceType.entries.forEach { option ->
                            val selected = option == sourceType
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(toggleShape)
                                    .background(
                                        if (selected) colors.seafoam else Color.Transparent,
                                    )
                                    .then(
                                        if (selected) {
                                            Modifier.border(1.3.dp, colors.panelBorder, toggleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable {
                                        sourceType = option
                                        errorMessage = null
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = option.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.seafoam,
                        unfocusedBorderColor = colors.panelBorder.copy(alpha = 0.6f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    )

                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            errorMessage = null
                        },
                        label = { Text("Resource Name") },
                        placeholder = { Text("e.g. Custom LoRa Beacon") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (sourceType == ResourceSourceType.REMOTE_URL) {
                        OutlinedTextField(
                            value = sourceLocation,
                            onValueChange = {
                                sourceLocation = it
                                errorMessage = null
                            },
                            label = { Text("Firmware URL (.bin or manifest)") },
                            placeholder = { Text("https://example.com/firmware.bin") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            RetroPushButton(
                                label = if (sourceLocation.isBlank()) "Browse Local .bin File" else "Change Selected .bin File",
                                onClick = { filePicker.launch(arrayOf("application/octet-stream", "*/*")) },
                                containerColor = colors.periwinkle,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = sourceLocation,
                                onValueChange = {
                                    sourceLocation = it
                                    errorMessage = null
                                },
                                label = { Text("File URI or Path") },
                                placeholder = { Text("content://... or /sdcard/Download/app.bin") },
                                singleLine = true,
                                colors = fieldColors,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // Target Chip Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "TARGET ESP32 CHIP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Esp32ChipFamily.entries.forEach { family ->
                                SelectableChipPill(
                                    text = family.label,
                                    selected = family == chip,
                                    accentColor = colors.periwinkle,
                                    onClick = { chip = family },
                                )
                            }
                        }
                    }

                    // Category Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "CATEGORY",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DefaultResourceCategories.forEach { cat ->
                                SelectableChipPill(
                                    text = cat,
                                    selected = cat == category,
                                    accentColor = colors.rose,
                                    onClick = { category = cat },
                                )
                            }
                        }
                    }

                    // Version + Flash Offset side-by-side
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = version,
                            onValueChange = { version = it },
                            label = { Text("Version") },
                            placeholder = { Text("v1.0.0") },
                            singleLine = true,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = flashOffset,
                            onValueChange = {
                                flashOffset = it
                                errorMessage = null
                            },
                            label = { Text("Flash Offset") },
                            placeholder = { Text("0x10000") },
                            singleLine = true,
                            textStyle = SparkletTheme.telemetry.readoutMedium,
                            colors = fieldColors,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OutlinedTextField(
                        value = summary,
                        onValueChange = { summary = it },
                        label = { Text("Notes / Description (optional)") },
                        placeholder = { Text("Pinout notes, baud settings, or build flags") },
                        minLines = 2,
                        maxLines = 3,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = sha256,
                        onValueChange = { sha256 = it },
                        label = { Text("SHA-256 Checksum (optional)") },
                        singleLine = true,
                        textStyle = SparkletTheme.telemetry.hexCaption,
                        colors = fieldColors,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.terracotta,
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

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
                            label = "Save Resource",
                            onClick = {
                                val error = Esp32ResourceValidator.validate(
                                    name = name,
                                    sourceType = sourceType,
                                    sourceLocation = sourceLocation,
                                    flashOffset = flashOffset,
                                )
                                if (error != null) {
                                    errorMessage = error
                                } else {
                                    onAddResource(
                                        Esp32Resource(
                                            name = name.trim(),
                                            version = version.trim().ifEmpty { "custom" },
                                            chip = chip,
                                            category = category,
                                            summary = summary.trim().ifEmpty {
                                                if (sourceType == ResourceSourceType.REMOTE_URL) {
                                                    "Custom remote firmware resource added by hand."
                                                } else {
                                                    "Local binary image staged for USB-C flashing."
                                                }
                                            },
                                            sourceType = sourceType,
                                            sourceLocation = sourceLocation.trim(),
                                            flashOffset = Esp32ResourceValidator.normalizeFlashOffset(flashOffset),
                                            sha256 = sha256.trim(),
                                            origin = ResourceOrigin.MANUAL,
                                            updatedLabel = "Added manually",
                                        ),
                                    )
                                }
                            },
                            containerColor = colors.coral,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.weight(1.3f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableChipPill(
    text: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val colors = SparkletTheme.colors
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (selected) accentColor else MaterialTheme.colorScheme.surfaceContainer,
            )
            .border(
                width = 1.4.dp,
                color = if (selected) colors.panelBorder else accentColor.copy(alpha = 0.65f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

private fun resolveDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
