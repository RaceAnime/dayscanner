package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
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
import androidx.compose.runtime.LaunchedEffect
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
import kotlin.math.roundToInt

private enum class EditorTab { FILTERS, CROP, TUNE }

/**
 * Upgraded Multi-Page Editor with:
 *  - Slide-to-next-page Crop & Edit flow (Prev / Next arrows, swipe in Filters/Tune, "Apply & Next →" in Crop)
 *  - Real automatic offline document corner detection (handles dark desks, gray margins & clean white PDFs)
 *  - Blurry Photo Cleaner / Deblur engine + live Laplacian sharpness indicator
 *  - Rule-of-thirds crop overlay & rotation-aware perspective warping
 */
@Composable
fun PageEditorScreen(
    pages: List<ScanPage>,
    initialPageIndex: Int,
    onBack: () -> Unit,
    onSaveEdits: (pageId: String, filter: DocFilter, rotation: Int, brightness: Float, contrast: Float, sharpness: Float, closeAfter: Boolean) -> Unit,
    onApplyCrop: (pageId: String, corners: List<PointF>, rotationDeg: Int, onDone: () -> Unit) -> Unit
) {
    if (pages.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var pageIdx by remember { mutableIntStateOf(initialPageIndex.coerceIn(0, pages.lastIndex)) }
    if (pageIdx >= pages.size) pageIdx = pages.lastIndex
    val page = pages[pageIdx]

    var tab by remember { mutableStateOf(EditorTab.FILTERS) }
    var selectedFilter by remember(page.id) { mutableStateOf(page.filter) }
    var rotation by remember(page.id) { mutableIntStateOf(page.rotation) }
    var brightness by remember(page.id) { mutableFloatStateOf(page.brightness) }
    var contrast by remember(page.id) { mutableFloatStateOf(page.contrast) }
    var sharpness by remember(page.id) { mutableFloatStateOf(page.sharpness) }

    val baseBitmap = remember(page.originalPath) {
        ImageProcessor.decodeSampled(page.originalPath, 1100)
    }

    val blurScore = remember(baseBitmap, sharpness) {
        if (baseBitmap == null) 50f
        else if (sharpness > 0.02f) {
            val cleaned = ImageProcessor.deblurAndClean(baseBitmap, sharpness, denoise = true)
            val v = ImageProcessor.blurScore(cleaned)
            if (cleaned !== baseBitmap) cleaned.recycle()
            v
        } else ImageProcessor.blurScore(baseBitmap)
    }

    val previewBitmap: Bitmap? = remember(baseBitmap, selectedFilter, rotation, brightness, contrast, sharpness, tab) {
        if (baseBitmap == null) return@remember null
        if (tab == EditorTab.CROP) {
            ImageProcessor.applyTransformAndFilter(baseBitmap, DocFilter.ORIGINAL, rotation, 0f, 1f, 0f)
        } else {
            ImageProcessor.applyTransformAndFilter(baseBitmap, selectedFilter, rotation, brightness, contrast, sharpness)
        }
    }

    // Normalized 0..1 corner handles (TL, TR, BR, BL) — auto-detected per page!
    val corners = remember(page.id, page.originalPath, rotation) {
        mutableStateListOf(
            PointF(0.01f, 0.01f),
            PointF(0.99f, 0.01f),
            PointF(0.99f, 0.99f),
            PointF(0.01f, 0.99f)
        )
    }

    fun runAutoDetect() {
        val target = previewBitmap ?: baseBitmap ?: return
        val detected = ImageProcessor.detectDocumentCorners(target)
        for (i in 0..3) corners[i] = detected[i]
    }

    LaunchedEffect(page.id, page.originalPath, tab, rotation) {
        if (tab == EditorTab.CROP && baseBitmap != null) {
            runAutoDetect()
        }
    }

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCorner by remember { mutableIntStateOf(-1) }
    var swipeAccum by remember { mutableFloatStateOf(0f) }

    val sharpLabel = when {
        blurScore < 14f -> "Blurry"
        blurScore < 32f -> "Soft"
        else -> "Sharp"
    }
    val sharpColor = when {
        blurScore < 14f -> DayColors.Danger
        blurScore < 32f -> Color(0xFFD97706)
        else -> DayColors.Success
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Edit Page ${pageIdx + 1}/${pages.size}", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Clarity: $sharpLabel (${blurScore.roundToInt()})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = sharpColor
                )
            }
            GlassIconButton(Icons.Rounded.RotateRight, "Rotate 90°") {
                rotation = (rotation + 90) % 360
            }
            Spacer(Modifier.width(6.dp))
            CyanGradientButton(
                text = when {
                    tab == EditorTab.CROP && pageIdx < pages.lastIndex -> "Apply & Next"
                    tab == EditorTab.CROP -> "Apply Crop"
                    else -> "Save"
                },
                icon = Icons.Rounded.Check,
                modifier = Modifier.height(42.dp),
                onClick = {
                    if (tab == EditorTab.CROP) {
                        val hasNext = pageIdx < pages.lastIndex
                        onApplyCrop(page.id, corners.toList(), rotation) {
                            if (hasNext) {
                                pageIdx++
                            } else {
                                tab = EditorTab.FILTERS
                            }
                        }
                    } else {
                        onSaveEdits(page.id, selectedFilter, rotation, brightness, contrast, sharpness, true)
                    }
                }
            )
        }

        Spacer(Modifier.height(10.dp))

        // Preview canvas (+ interactive 4-corner auto-perspective cropper OR swipe to switch page!)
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
                    .onSizeChanged { boxSize = it }
                    .then(
                        if (tab != EditorTab.CROP && pages.size > 1) {
                            Modifier.pointerInput(page.id, tab) {
                                detectHorizontalDragGestures(
                                    onDragStart = { swipeAccum = 0f },
                                    onDragEnd = {
                                        if (swipeAccum < -120f && pageIdx < pages.lastIndex) {
                                            onSaveEdits(page.id, selectedFilter, rotation, brightness, contrast, sharpness, false)
                                            pageIdx++
                                        } else if (swipeAccum > 120f && pageIdx > 0) {
                                            onSaveEdits(page.id, selectedFilter, rotation, brightness, contrast, sharpness, false)
                                            pageIdx--
                                        }
                                        swipeAccum = 0f
                                    },
                                    onHorizontalDrag = { _, dragAmount -> swipeAccum += dragAmount }
                                )
                            }
                        } else Modifier
                    ),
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
                                            var bestDist = 130f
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
                            drawPath(path, color = Color(0x2200C2D1))

                            // Rule-of-thirds alignment grid inside crop quad
                            val gridColor = Color.White.copy(alpha = 0.52f)
                            for (f in listOf(1f / 3f, 2f / 3f)) {
                                val topP = Offset(pts[0].x + (pts[1].x - pts[0].x) * f, pts[0].y + (pts[1].y - pts[0].y) * f)
                                val botP = Offset(pts[3].x + (pts[2].x - pts[3].x) * f, pts[3].y + (pts[2].y - pts[3].y) * f)
                                drawLine(gridColor, topP, botP, strokeWidth = 2f)
                                val leftP = Offset(pts[0].x + (pts[3].x - pts[0].x) * f, pts[0].y + (pts[3].y - pts[0].y) * f)
                                val rightP = Offset(pts[1].x + (pts[2].x - pts[1].x) * f, pts[1].y + (pts[2].y - pts[1].y) * f)
                                drawLine(gridColor, leftP, rightP, strokeWidth = 2f)
                            }

                            drawPath(
                                path,
                                color = DayColors.CyanBright,
                                style = Stroke(width = 6f, cap = StrokeCap.Round)
                            )
                            pts.forEachIndexed { i, p ->
                                val isActive = i == activeCorner
                                drawCircle(
                                    color = DayColors.CyanBright.copy(alpha = if (isActive) 0.45f else 0.25f),
                                    radius = if (isActive) 44f else 32f,
                                    center = p
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = if (isActive) 26f else 21f,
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

        Spacer(Modifier.height(8.dp))

        // Slide-to-page navigation strip + mode tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassChip("Filters", tab == EditorTab.FILTERS, Icons.Rounded.AutoAwesome) { tab = EditorTab.FILTERS }
                GlassChip("Crop", tab == EditorTab.CROP, Icons.Rounded.Crop) { tab = EditorTab.CROP }
                GlassChip("Tune", tab == EditorTab.TUNE, Icons.Rounded.Tune) { tab = EditorTab.TUNE }
            }
            if (pages.size > 1) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GlassIconButton(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        "Previous page",
                        modifier = Modifier.size(34.dp)
                    ) {
                        if (pageIdx > 0) {
                            if (tab != EditorTab.CROP) {
                                onSaveEdits(page.id, selectedFilter, rotation, brightness, contrast, sharpness, false)
                            }
                            pageIdx--
                        }
                    }
                    Text("${pageIdx + 1}/${pages.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DayColors.CyanPrimary)
                    GlassIconButton(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        "Next page",
                        modifier = Modifier.size(34.dp)
                    ) {
                        if (pageIdx < pages.lastIndex) {
                            if (tab != EditorTab.CROP) {
                                onSaveEdits(page.id, selectedFilter, rotation, brightness, contrast, sharpness, false)
                            }
                            pageIdx++
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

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
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Corners auto-detected. Drag any handle, tap Apply & Next to slide through pages, or tap Auto Detect.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            GlassChip("Auto Detect", true, Icons.Rounded.AutoFixHigh) { runAutoDetect() }
                            GlassChip("Full Page", false) {
                                corners[0] = PointF(0f, 0f)
                                corners[1] = PointF(1f, 0f)
                                corners[2] = PointF(1f, 1f)
                                corners[3] = PointF(0f, 1f)
                            }
                            GlassChip("Inset 4%", false) {
                                corners[0] = PointF(0.04f, 0.04f)
                                corners[1] = PointF(0.96f, 0.04f)
                                corners[2] = PointF(0.96f, 0.96f)
                                corners[3] = PointF(0.04f, 0.96f)
                            }
                            if (pageIdx < pages.lastIndex) {
                                GlassChip("Skip →", false) { pageIdx++ }
                            }
                        }
                    }
                }
                EditorTab.TUNE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            GlassChip("Clean Blur", selected = sharpness >= 0.5f, icon = Icons.Rounded.AutoFixHigh) {
                                sharpness = if (sharpness >= 0.5f) 0f else 0.72f
                            }
                            GlassChip("Auto Enhance", selected = false, icon = Icons.Rounded.AutoAwesome) {
                                selectedFilter = DocFilter.MAGIC
                                brightness = 12f
                                contrast = 1.18f
                                sharpness = 0.45f
                            }
                            GlassChip("No Shadow", selected = selectedFilter == DocFilter.NO_SHADOW) {
                                selectedFilter = DocFilter.NO_SHADOW
                            }
                            GlassChip("Reset", selected = false) {
                                selectedFilter = DocFilter.ORIGINAL
                                brightness = 0f
                                contrast = 1f
                                sharpness = 0f
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Deblur", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(86.dp))
                            Slider(
                                value = sharpness,
                                onValueChange = { sharpness = it },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                modifier = Modifier.weight(1f)
                            )
                            Text("${(sharpness * 100).roundToInt()}%", fontSize = 12.sp, color = DayColors.InkMuted, modifier = Modifier.width(38.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Brightness", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(86.dp))
                            Slider(
                                value = brightness,
                                onValueChange = { brightness = it },
                                valueRange = -80f..80f,
                                colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                modifier = Modifier.weight(1f)
                            )
                            Text("${brightness.toInt()}", fontSize = 12.sp, color = DayColors.InkMuted, modifier = Modifier.width(38.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Contrast", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(86.dp))
                            Slider(
                                value = contrast,
                                onValueChange = { contrast = it },
                                valueRange = 0.6f..1.8f,
                                colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                modifier = Modifier.weight(1f)
                            )
                            Text(String.format("%.1f", contrast), fontSize = 12.sp, color = DayColors.InkMuted, modifier = Modifier.width(38.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
