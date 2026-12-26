package com.dayscanner.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dayscanner.app.BuildConfig
import com.dayscanner.app.data.AppSettings
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.ExportQuality
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.formatBytes
import com.dayscanner.app.ui.theme.DayColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    storageBytes: Long,
    docCount: Int,
    onUpdate: (AppSettings) -> Unit,
    onClearCache: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Text("Tune Dayscanner defaults & privacy", style = MaterialTheme.typography.bodyMedium)

        Spacer(Modifier.height(16.dp))

        // Appearance (Dark Mode toggle!)
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = DayColors.CyanPrimary)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dark Mode", style = MaterialTheme.typography.titleMedium)
                    Text("Obsidian frosted glass with cyan glow", style = MaterialTheme.typography.labelMedium)
                }
                Switch(
                    checked = settings.darkMode,
                    onCheckedChange = { onUpdate(settings.copy(darkMode = it)) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Scanning defaults
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Scanning Defaults", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-enhance new scans", style = MaterialTheme.typography.bodyLarge)
                        Text("Automatically apply your default filter on capture", style = MaterialTheme.typography.labelMedium)
                    }
                    Switch(
                        checked = settings.autoApplyFilter,
                        onCheckedChange = { onUpdate(settings.copy(autoApplyFilter = it)) }
                    )
                }
                Text("Default Filter", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DocFilter.entries.forEach { flt ->
                        GlassChip(flt.label, settings.defaultFilter == flt) {
                            onUpdate(settings.copy(defaultFilter = flt))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // PDF defaults
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("PDF Export Defaults", style = MaterialTheme.typography.titleMedium)
                Text("Page Size", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PageSizePreset.entries.forEach { p ->
                        GlassChip(p.label, settings.defaultPageSize == p) {
                            onUpdate(settings.copy(defaultPageSize = p))
                        }
                    }
                }
                Text("Compression Quality", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportQuality.entries.forEach { q ->
                        GlassChip(q.label, settings.defaultQuality == q) {
                            onUpdate(settings.copy(defaultQuality = q))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Include page numbers by default", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.includePageNumbers,
                        onCheckedChange = { onUpdate(settings.copy(includePageNumbers = it)) }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Storage
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Storage", style = MaterialTheme.typography.titleMedium)
                Text("$docCount document(s) using ${formatBytes(storageBytes)} on device", style = MaterialTheme.typography.bodyMedium)
                GlassChip("Clear Temporary Cache", false, Icons.Rounded.CleaningServices) { onClearCache() }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Privacy card
        GlassCard(shape = RoundedCornerShape(22.dp), contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = DayColors.CyanPrimary)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("100% Offline & Private", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Dayscanner v${BuildConfig.VERSION_NAME} requests NO internet permission. All scanning, cropping, filters, OCR, PDF merging, signing, and AES-128 encryption happen locally on your device — zero ads, zero watermarks, zero cloud uploads.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        Spacer(Modifier.height(110.dp))
    }
}
