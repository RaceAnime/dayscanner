package com.dayscanner.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dayscanner.app.data.AppSettings
import com.dayscanner.app.data.ExportOptions
import com.dayscanner.app.data.ExportQuality
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportPdfDialog(
    docTitle: String,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onExport: (ExportOptions, share: Boolean, print: Boolean) -> Unit
) {
    var pageSize by remember { mutableStateOf(settings.defaultPageSize) }
    var quality by remember { mutableStateOf(settings.defaultQuality) }
    var addMargin by remember { mutableStateOf(true) }
    var addPageNumbers by remember { mutableStateOf(settings.includePageNumbers) }
    var watermark by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    val options = ExportOptions(
        pageSize = pageSize,
        quality = quality,
        addMargin = addMargin,
        addPageNumbers = addPageNumbers,
        watermarkText = watermark.trim(),
        password = password
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        title = { Text("Export PDF · $docTitle", maxLines = 1) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Page Size", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PageSizePreset.entries.forEach { preset ->
                        GlassChip(preset.label, preset == pageSize) { pageSize = preset }
                    }
                }

                Text("Quality", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportQuality.entries.forEach { q ->
                        GlassChip(q.label, q == quality) { quality = q }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("White Margins", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = addMargin, onCheckedChange = { addMargin = it })
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Page Numbers", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = addPageNumbers, onCheckedChange = { addPageNumbers = it })
                }

                OutlinedTextField(
                    value = watermark,
                    onValueChange = { watermark = it },
                    label = { Text("Watermark text (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("AES-128 password (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CyanGradientButton(
                        text = "Save PDF",
                        icon = Icons.Rounded.Download,
                        modifier = Modifier.weight(1f),
                        onClick = { onDismiss(); onExport(options, false, false) }
                    )
                    GlassIconButton(Icons.Rounded.Share, "Share") {
                        onDismiss(); onExport(options, true, false)
                    }
                    GlassIconButton(Icons.Rounded.Print, "Print") {
                        onDismiss(); onExport(options, false, true)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
