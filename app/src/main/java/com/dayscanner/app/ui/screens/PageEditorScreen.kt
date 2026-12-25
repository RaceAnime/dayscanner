package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.ScanPage
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlin.math.hypot
import kotlin.math.min

private enum class EditorTab { FILTERS, CROP, TUNE }

@Composable
fun PageEditorScreen(
    page: ScanPage,
    onBack: () -> Unit,
    onSaveEdits: (DocFilter, Int, Float, Float) -> Unit,
    onApplyCrop: (List<PointF>) -> Unit
) {
    var tab by remember { mutableStateOf(EditorTab.FILTERS) }
    var selectedFilter by remember(page.id) { mutableStateOf(page.filter) }
    var rotation by remember(page.id) { mutableIntStateOf(page.rotation) }
    var brightness by remember(page.id) { mutableFloatStateOf(page.brightness) }
    var contrast by remember(page.id) { mutableFloatStateOf(page.contrast) }

    val baseBitmap = remember(page.originalPath) {
        ImageProcessor.decodeSampled(page.originalPath, 1000)
    }

    val previewBitmap: Bitmap? = remember(baseBitmap, selectedFilter, rotation, brightness, contrast, tab) {
        if (baseBitmap == null) return@remember null
        if (tab == EditorTab.CROP) {
            ImageProcessor.applyTransformAndFilter(baseBitmap, DocFilter.ORIGINAL, rotation, 0f, 1f)
        } else {
            ImageProcessor.applyTransformAndFilter(baseBitmap, selectedFilter, rotation, brightness, contrast)
        }
    }

    // Normalized 0..1 corner handles (TL, TR, BR, BL)
    val corners = remember {
        mutableStateListOf(
            PointF(0.08f, 0.08f),
            PointF(0.92f, 0.08f),
            PointF(0.92f, 0.92f),
            PointF(0.08f, 0.92f)
        )
    }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCorner by remember { mutableIntStateOf(-1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("Edit Page", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Rounded.RotateRight, "Rotate 90°") {
                rotation = (rotation + 90) % 360
            }
            Spacer(Modifier.width(8.dp))
            CyanGradientButton(
                text = if (tab == EditorTab.CROP) "Apply Crop" else "Save",
                icon = Icons.Rounded.Check,
                modifier = Modifier.height(42.dp),
                onClick = {
                    if (tab == EditorTab.CROP) {
                        onApplyCrop(corners.toList())
                        tab = EditorTab.FILTERS
                    } else {
                        onSaveEdits(selectedFilter, rotation, brightness, contrast)
                    }
                }
            )
        }

        Spacer(Modifier.height(12.dp))

        // Preview canvas (+ interactive 4-corner perspective cropper)
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            contentPadding = PaddingValues(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0E242C))
                    .onSizeChanged { boxSize = it },
                contentAlignment = Alignment.Center
            ) {
                if (previewBitmap != null) {
                    val img = previewBitmap.asImageBitmap()
                    Image(
                        bitmap = img,
                        contentDescription = "Preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (tab == EditorTab.CROP && boxSize.width > 0 && boxSize.height > 0) {
                        val scale = min(
                            boxSize.width.toFloat() / previewBitmap.width,
                            boxSize.height.toFloat() / previewBitmap.height
                        )
                        val dw = previewBitmap.width * scale
                        val dh = previewBitmap.height * scale
                        val ox = (boxSize.width - dw) / 2f
                        val oy = (boxSize.height - dh) / 2f

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(previewBitmap, boxSize) {
                                    detectDragGestures(
                                        onDragStart = { pos ->
                                            var best = -1
                                            var bestDist = 110f
                                            corners.forEachIndexed { idx, pt ->
                                                val px = ox + pt.x * dw
                                                val py = oy + pt.y * dh
                                                val d = hypot(pos.x - px, pos.y - py)
                                                if (d < bestDist) {
                                                    bestDist = d
                                                    best = idx
                                                }
                                            }
                                            activeCorner = best
                                        },
                                        onDragEnd = { activeCorner = -1 },
                                        onDragCancel = { activeCorner = -1 },
                                        onDrag = { change, _ ->
                                            if (activeCorner in 0..3) {
                                                change.consume()
                                                val nx = ((change.position.x - ox) / dw).coerceIn(0f, 1f)
                                                val ny = ((change.position.y - oy) / dh).coerceIn(0f, 1f)
                                                corners[activeCorner] = PointF(nx, ny)
                                            }
                                        }
                                    )
                                }
                        ) {
                            val pts = corners.map { Offset(ox + it.x * dw, oy + it.y * dh) }
                            val path = Path().apply {
                                moveTo(pts[0].x, pts[0].y)
                                lineTo(pts[1].x, pts[1].y)
                                lineTo(pts[2].x, pts[2].y)
                                lineTo(pts[3].x, pts[3].y)
                                close()
                            }
                            drawPath(path, color = Color(0x3300C2D1))
                            drawPath(
                                path,
                                color = DayColors.CyanBright,
                                style = Stroke(width = 6f, cap = StrokeCap.Round)
                            )
                            pts.forEachIndexed { i, p ->
                                drawCircle(
                                    color = if (i == activeCorner) Color.White else DayColors.CyanBright,
                                    radius = if (i == activeCorner) 28f else 22f,
                                    center = p
                                )
                                drawCircle(
                                    color = DayColors.CyanPrimary,
                                    radius = 12f,
                                    center = p
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Mode tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip("Filters", tab == EditorTab.FILTERS, Icons.Rounded.AutoAwesome) { tab = EditorTab.FILTERS }
            GlassChip("Crop", tab == EditorTab.CROP, Icons.Rounded.Crop) { tab = EditorTab.CROP }
            GlassChip("Tune", tab == EditorTab.TUNE, Icons.Rounded.Tune) { tab = EditorTab.TUNE }
        }

        Spacer(Modifier.height(10.dp))

        // Controls card
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            when (tab) {
                EditorTab.FILTERS -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(DocFilter.entries) { flt ->
                            val isSel = flt == selectedFilter
                            val thumb = remember(baseBitmap, flt) {
                                baseBitmap?.let {
                                    val small = Bitmap.createScaledBitmap(it, 110, 140, true)
                                    ImageProcessor.applyTransformAndFilter(small, flt)
                                }
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { selectedFilter = flt }
                                    .padding(2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 62.dp, height = 78.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) DayColors.CyanPrimary else Color(0xFFD2E5EB),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = flt.label,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    flt.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSel) DayColors.CyanPrimary else DayColors.DeepTeal
                                )
                            }
                        }
                    }
                }
                EditorTab.CROP -> {
                    Column {
                        Text(
                            "Drag the cyan corners to align the document edges, then tap Apply Crop.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassChip("Reset Full", false) {
                                corners[0] = PointF(0f, 0f)
                                corners[1] = PointF(1f, 0f)
                                corners[2] = PointF(1f, 1f)
                                corners[3] = PointF(0f, 1f)
                            }
                            GlassChip("Inset 8%", false) {
                                corners[0] = PointF(0.08f, 0.08f)
                                corners[1] = PointF(0.92f, 0.08f)
                                corners[2] = PointF(0.92f, 0.92f)
                                corners[3] = PointF(0.08f, 0.92f)
                            }
                        }
                    }
                }
                EditorTab.TUNE -> {
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip("Auto Enhance", selected = false, icon = Icons.Rounded.AutoAwesome) {
                                selectedFilter = DocFilter.MAGIC
                                brightness = 12f
                                contrast = 1.18f
                            }
                            GlassChip("No Shadow", selected = selectedFilter == DocFilter.NO_SHADOW) {
                                selectedFilter = DocFilter.NO_SHADOW
                            }
                            GlassChip("Reset", selected = false) {
                                selectedFilter = DocFilter.ORIGINAL
                                brightness = 0f
                                contrast = 1f
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Brightness", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(86.dp))
                            Slider(
                                value = brightness,
                                onValueChange = { brightness = it },
                                valueRange = -80f..80f,
                                colors = SliderDefaults.colors(
                                    thumbColor = DayColors.CyanPrimary,
                                    activeTrackColor = DayColors.CyanBright
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text("${brightness.toInt()}", fontSize = 12.sp, color = DayColors.InkMuted, modifier = Modifier.width(34.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Contrast", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(86.dp))
                            Slider(
                                value = contrast,
                                onValueChange = { contrast = it },
                                valueRange = 0.6f..1.8f,
                                colors = SliderDefaults.colors(
                                    thumbColor = DayColors.CyanPrimary,
                                    activeTrackColor = DayColors.CyanBright
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(String.format("%.1f", contrast), fontSize = 12.sp, color = DayColors.InkMuted, modifier = Modifier.width(34.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}
