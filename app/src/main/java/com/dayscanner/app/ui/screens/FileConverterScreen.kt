package com.dayscanner.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.engine.ConversionOutput
import com.dayscanner.app.engine.ConvertTarget
import com.dayscanner.app.engine.ConverterSource
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.FormatBadge
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.components.formatBytes
import com.dayscanner.app.ui.theme.DayColors
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileConverterScreen(
    source: ConverterSource?,
    output: ConversionOutput?,
    onBack: () -> Unit,
    onPickFiles: (List<Uri>) -> Unit,
    onConvert: (ConverterSource, ConvertTarget, Int, Boolean) -> Unit,
    onShareOutput: (List<File>, String) -> Unit
) {
    var selectedTarget by remember(source?.primaryName, source?.uris?.size) {
        mutableStateOf(source?.availableTargets?.firstOrNull())
    }
    var quality by remember { mutableIntStateOf(90) }
    var transparentSvg by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onPickFiles(uris)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("File Converter", style = MaterialTheme.typography.titleLarge)
                Text("100% offline · Instant format conversion", style = MaterialTheme.typography.labelMedium, color = DayColors.InkMuted)
            }
            GlassIconButton(
                icon = Icons.Rounded.FolderOpen,
                contentDescription = "Pick files",
                tint = DayColors.CyanPrimary,
                onClick = { picker.launch(arrayOf("*/*")) }
            )
        }

        Spacer(Modifier.height(14.dp))

        // Hero picker card
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            elevation = 8.dp,
            contentPadding = PaddingValues(18.dp),
            onClick = { picker.launch(arrayOf("*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(Brush.linearGradient(listOf(DayColors.CyanBright, Color(0xFF4F46E5)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (source == null) "Select File(s) to Convert"
                        else if (source.uris.size > 1) "${source.uris.size} files selected"
                        else source.primaryName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (source == null) "Images, SVG, PDF, Word, Excel, CSV, PPT, JSON, HTML, MD, EPUB, MOBI"
                        else "${source.primaryExt.uppercase().ifBlank { "FILE" }} · ${formatBytes(source.totalBytes)} · Tap to change",
                        fontSize = 11.sp,
                        color = DayColors.InkMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (source == null) {
            GlassCard(
                shape = RoundedCornerShape(22.dp),
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Supported Offline Conversions", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormatBadge("JPG/PNG/WEBP ↔ PDF", Color(0xFFDC2626))
                        FormatBadge("SVG → PNG/JPG/PDF", Color(0xFF0D9488))
                        FormatBadge("PDF → Images", Color(0xFFEA580C))
                        FormatBadge("DOC/DOCX → PDF/TXT/EPUB", Color(0xFF2563EB))
                        FormatBadge("XLS/XLSX/CSV ↔ JSON", Color(0xFF059669))
                        FormatBadge("PPT/PPTX → PDF/IMG/MD", Color(0xFFD97706))
                        FormatBadge("EPUB/MOBI → TXT/HTML/EPUB", Color(0xFF7C3AED))
                    }
                    Text(
                        "Tip: Pick multiple images at once to combine them into a single crisp PDF!",
                        fontSize = 12.sp,
                        color = DayColors.InkMuted
                    )
                }
            }
        } else {
            GlassCard(
                shape = RoundedCornerShape(22.dp),
                strong = true,
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Convert To", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        source.availableTargets.forEach { tgt ->
                            GlassChip(tgt.label, selected = selectedTarget == tgt) {
                                selectedTarget = tgt
                            }
                        }
                    }

                    val tgt = selectedTarget
                    if (tgt == ConvertTarget.JPG || tgt == ConvertTarget.WEBP) {
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Compression Quality", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("$quality%", fontSize = 12.sp, color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = quality.toFloat(),
                            onValueChange = { quality = it.roundToInt() },
                            valueRange = 45f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = DayColors.CyanPrimary,
                                activeTrackColor = DayColors.CyanPrimary
                            )
                        )
                    }

                    if (source.primaryExt == "svg" && tgt != ConvertTarget.JPG) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Keep transparent background", fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(checked = transparentSvg, onCheckedChange = { transparentSvg = it })
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    CyanGradientButton(
                        text = if (tgt != null) "Convert to ${tgt.label}" else "Select Target Format",
                        icon = Icons.Rounded.SwapHoriz,
                        enabled = tgt != null,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { if (tgt != null) onConvert(source, tgt, quality, transparentSvg) }
                    )
                }
            }
        }

        if (output != null) {
            Spacer(Modifier.height(14.dp))
            val savedPct = if (output.sourceBytes > 0) {
                (((output.sourceBytes - output.outputBytes).toDouble() / output.sourceBytes) * 100.0).roundToInt()
            } else 0
            GlassCard(
                shape = RoundedCornerShape(22.dp),
                strong = true,
                elevation = 8.dp,
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF0D9488), modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Conversion Complete!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "${output.files.size} file(s) saved to " +
                            if (output.target in listOf(ConvertTarget.JPG, ConvertTarget.PNG, ConvertTarget.WEBP)) "Pictures/Dayscanner" else "Downloads/Dayscanner",
                        fontSize = 12.sp,
                        color = DayColors.InkMuted
                    )
                    Text(
                        "${formatBytes(output.sourceBytes)} → ${formatBytes(output.outputBytes)}" +
                            when {
                                savedPct > 0 -> " ($savedPct% smaller)"
                                savedPct < 0 -> " (+${-savedPct}%)"
                                else -> ""
                            },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DayColors.CyanPrimary
                    )
                    if (output.note.isNotBlank()) {
                        Text(output.note, fontSize = 11.sp, color = DayColors.InkMuted)
                    }
                    GlassChip("Share Converted File(s)", selected = true, icon = Icons.Rounded.Share) {
                        onShareOutput(output.files, output.target.mime)
                    }
                }
            }
        }
        Spacer(Modifier.height(100.dp))
    }
}
