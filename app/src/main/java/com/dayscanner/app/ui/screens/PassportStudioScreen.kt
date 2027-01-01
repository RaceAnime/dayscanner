package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.engine.CutGuideStyle
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.engine.PassportPaper
import com.dayscanner.app.engine.PassportPhotoItem
import com.dayscanner.app.engine.PassportPreset
import com.dayscanner.app.engine.PassportSheetOptions
import com.dayscanner.app.engine.PassportSheetRenderer
import com.dayscanner.app.engine.SheetAlignH
import com.dayscanner.app.engine.SheetAlignV
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import java.util.UUID
import kotlin.math.roundToInt

private enum class PassportTab(val label: String) { PHOTOS("Photos"), PAPER("Paper"), LAYOUT("Layout") }

private val BG_SWATCHES = listOf(
    AndroidColor.WHITE to "White",
    AndroidColor.parseColor("#60A5FA") to "Sky",
    AndroidColor.parseColor("#1D4ED8") to "Blue",
    AndroidColor.parseColor("#BAE6FD") to "Ice",
    AndroidColor.parseColor("#DC2626") to "Red",
    AndroidColor.parseColor("#E2E8F0") to "Gray",
    AndroidColor.BLACK to "Black",
    AndroidColor.TRANSPARENT to "Clear"
)

private val BORDER_SWATCHES = listOf(
    AndroidColor.parseColor("#334155"),
    AndroidColor.BLACK,
    AndroidColor.parseColor("#00899D"),
    AndroidColor.parseColor("#2563EB"),
    AndroidColor.parseColor("#DC2626"),
    AndroidColor.parseColor("#94A3B8")
)

/**
 * All-in-one Offline Passport Photo & Background Removal Studio:
 *  - On-device ML Kit Selfie Segmentation (1-tap background removal, zero internet)
 *  - Background color swap + Brightness & Saturation + face-alignment oval crop
 *  - Exact mm presets (India 35×45, US 2×2, PAN 25×35, Stamp 20×25, Custom)
 *  - 3-tab Sheet Builder (Photos · Paper · Layout) with crop marks & 50 mm ruler
 *  - Exports exact true-mm 300 DPI PDF, Print, or Gallery JPEG
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PassportStudioScreen(
    onBack: () -> Unit,
    onImportPhotos: (List<Uri>, (List<String>) -> Unit) -> Unit,
    onRemoveBackground: (PassportPhotoItem, (String) -> Unit) -> Unit,
    onUpscalePhoto: (PassportPhotoItem, Int, Boolean, (String, String?) -> Unit) -> Unit = { _, _, _, _ -> },
    onSaveCutoutBitmap: (String, Bitmap, (String) -> Unit) -> Unit = { _, _, _ -> },
    onSavePortraitToGallery: (PassportPhotoItem) -> Unit,
    onSaveTransparentPng: (PassportPhotoItem) -> Unit = {},
    onExportSheet: (List<PassportPhotoItem>, PassportSheetOptions, String) -> Unit
) {
    var tab by remember { mutableStateOf(PassportTab.PHOTOS) }
    val items = remember { mutableStateListOf<PassportPhotoItem>() }
    var options by remember { mutableStateOf(PassportSheetOptions()) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var previewPageIdx by remember { mutableIntStateOf(0) }

    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportPhotos(uris) { paths ->
                paths.forEach { p ->
                    items.add(PassportPhotoItem(id = UUID.randomUUID().toString(), originalPath = p))
                }
            }
        }
    }

    fun updateItem(id: String, fn: (PassportPhotoItem) -> PassportPhotoItem) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx >= 0) items[idx] = fn(items[idx])
    }

    val editingItem = items.firstOrNull { it.id == editingId }
    var touchUpId by remember { mutableStateOf<String?>(null) }
    val touchUpItem = items.firstOrNull { it.id == touchUpId }
    if (touchUpItem != null && touchUpItem.cutoutPath != null) {
        BgEraserTouchUpScreen(
            originalPath = touchUpItem.originalPath,
            cutoutPath = touchUpItem.cutoutPath,
            initialBgColor = touchUpItem.bgColor,
            onBack = { touchUpId = null },
            onSave = { bmp, chosenBg ->
                onSaveCutoutBitmap(touchUpItem.id, bmp) { savedPath ->
                    updateItem(touchUpItem.id) { it.copy(cutoutPath = savedPath, useCutout = true, bgColor = chosenBg) }
                    touchUpId = null
                }
            }
        )
        return
    }
    if (editingItem != null) {
        PassportPhotoEditorView(
            item = editingItem,
            onBack = { editingId = null },
            onUpdate = { transform -> updateItem(editingItem.id, transform) },
            onRemoveBg = {
                val latest = items.firstOrNull { it.id == editingItem.id } ?: editingItem
                onRemoveBackground(latest) { cutoutPath ->
                    updateItem(editingItem.id) { it.copy(cutoutPath = cutoutPath, useCutout = true) }
                }
            },
            onOpenTouchUp = { touchUpId = editingItem.id },
            onUpscale = { scale, sharpen, onDone ->
                val latest = items.firstOrNull { it.id == editingItem.id } ?: editingItem
                onUpscalePhoto(latest, scale, sharpen) { newOrig, newCut ->
                    updateItem(editingItem.id) { it.copy(originalPath = newOrig, cutoutPath = newCut) }
                    onDone()
                }
            },
            onSavePortrait = {
                val latest = items.firstOrNull { it.id == editingItem.id } ?: editingItem
                onSavePortraitToGallery(latest)
            },
            onSaveNoBgPng = {
                val latest = items.firstOrNull { it.id == editingItem.id } ?: editingItem
                onSaveTransparentPng(latest)
            }
        )
        return
    }

    val totalCopies = items.sumOf { it.copies }
    val layoutPages = remember(items.toList(), options) {
        PassportSheetRenderer.layoutPages(items.toList(), options)
    }
    val pageCount = layoutPages.size.coerceAtLeast(1)
    if (previewPageIdx >= pageCount) previewPageIdx = pageCount - 1

    val usedAreaPct = remember(layoutPages, previewPageIdx, options) {
        val p = layoutPages.getOrNull(previewPageIdx).orEmpty()
        val used = p.sumOf { (it.wMm * it.hMm).toDouble() }.toFloat()
        val printable = ((options.paper.widthMm - options.marginMm * 2) *
            (options.paper.heightMm - options.marginMm * 2)).coerceAtLeast(1f)
        ((used / printable) * 100f).roundToInt().coerceIn(0, 100)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        // Header
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Passport & BG Studio", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${items.size} photo(s) · $totalCopies copies · ${options.paper.label} ($pageCount p)",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            GlassIconButton(Icons.Rounded.AddPhotoAlternate, "Add photos", tint = DayColors.CyanPrimary) {
                pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }

        Spacer(Modifier.height(10.dp))

        // 3-tab selector (Photos · Paper · Layout)
        GlassCard(shape = RoundedCornerShape(18.dp), strong = true, contentPadding = PaddingValues(4.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                PassportTab.entries.forEach { t ->
                    val sel = t == tab
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) DayColors.CyanPrimary else Color.Transparent)
                            .clickable { tab = t }
                            .padding(vertical = 9.dp)
                    ) {
                        val icon = when (t) {
                            PassportTab.PHOTOS -> Icons.Rounded.Person
                            PassportTab.PAPER -> Icons.Rounded.Description
                            PassportTab.LAYOUT -> Icons.Rounded.GridView
                        }
                        Icon(icon, null, tint = if (sel) Color.White else DayColors.DeepTeal, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(t.label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) Color.White else DayColors.DeepTeal)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Tab content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (tab) {
                PassportTab.PHOTOS -> {
                    if (items.isEmpty()) {
                        GlassCard(shape = RoundedCornerShape(24.dp), strong = true, contentPadding = PaddingValues(26.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Rounded.Person, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(10.dp))
                                Text("Add portrait photo(s)", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Remove background offline in 1 tap, swap BG color (white/blue/red), crop with face guide, and print exact-mm passport sheets.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DayColors.InkMuted
                                )
                                Spacer(Modifier.height(14.dp))
                                CyanGradientButton(text = "Choose Photos", icon = Icons.Rounded.AddPhotoAlternate) {
                                    pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            }
                        }
                    } else {
                        // Summary banner + batch remove BG
                        GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${items.size} photo(s) · $totalCopies copies", style = MaterialTheme.typography.titleMedium)
                                    Text("${options.paper.label} · $pageCount page(s) · 300 DPI exact mm", style = MaterialTheme.typography.labelMedium, color = DayColors.CyanPrimary)
                                }
                                GlassChip("Fill Page", false, Icons.Rounded.GridView) {
                                    val first = items.first()
                                    val fill = PassportSheetRenderer.computeFillCount(
                                        options.paper, first.widthMm, first.heightMm, options.marginMm, options.gapMm
                                    )
                                    updateItem(first.id) { it.copy(copies = fill.coerceIn(1, 60)) }
                                }
                            }
                        }

                        items.forEachIndexed { idx, item ->
                            val thumb = remember(
                                item.originalPath, item.cutoutPath, item.useCutout, item.bgColor,
                                item.autoEnhance, item.brightness, item.contrast, item.saturation,
                                item.warmth, item.sharpness, item.zoom, item.panX, item.panY,
                                item.rotationDeg, item.straightenDeg, item.widthMm, item.heightMm
                            ) {
                                PassportSheetRenderer.renderCroppedPortrait(
                                    item,
                                    220,
                                    ((item.heightMm / item.widthMm) * 220).roundToInt().coerceIn(100, 420),
                                    maxDecodeDim = 640
                                )
                            }
                            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 62.dp, height = 78.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White)
                                                .border(1.dp, DayColors.GlassHairline, RoundedCornerShape(10.dp))
                                                .clickable { editingId = item.id }
                                        ) {
                                            if (thumb != null) {
                                                Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Photo ${idx + 1}", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "${item.widthMm.roundToInt()}×${item.heightMm.roundToInt()} mm" +
                                                    if (item.useCutout) " · BG removed" else "",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (item.useCutout) DayColors.Success else DayColors.InkMuted
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                GlassChip("Edit", false, Icons.Rounded.Edit) { editingId = item.id }
                                                GlassChip(if (item.useCutout) "BG Off ✓" else "Remove BG", item.useCutout, Icons.Rounded.AutoFixHigh) {
                                                    if (item.cutoutPath != null) {
                                                        updateItem(item.id) { it.copy(useCutout = !it.useCutout) }
                                                    } else {
                                                        onRemoveBackground(item) { cutoutPath ->
                                                            updateItem(item.id) { it.copy(cutoutPath = cutoutPath, useCutout = true) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        GlassIconButton(Icons.Rounded.Delete, "Delete photo", tint = DayColors.Danger, modifier = Modifier.size(34.dp)) {
                                            items.removeAll { it.id == item.id }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            GlassIconButton(Icons.Rounded.Remove, "Fewer copies", modifier = Modifier.size(32.dp)) {
                                                if (item.copies > 1) updateItem(item.id) { it.copy(copies = it.copies - 1) }
                                            }
                                            Text("${item.copies} copies", style = MaterialTheme.typography.titleMedium, color = DayColors.CyanPrimary)
                                            GlassIconButton(Icons.Rounded.Add, "More copies", modifier = Modifier.size(32.dp)) {
                                                if (item.copies < 60) updateItem(item.id) { it.copy(copies = it.copies + 1) }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (item.cutoutPath != null) {
                                                GlassChip("No-BG PNG", false, Icons.Rounded.Download) {
                                                    onSaveTransparentPng(item)
                                                }
                                            }
                                            GlassChip("Save HD", false, Icons.Rounded.SaveAlt) {
                                                onSavePortraitToGallery(item)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                PassportTab.PAPER -> {
                    GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Paper Size", style = MaterialTheme.typography.titleMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PassportPaper.entries.forEach { p ->
                                    GlassChip(p.label, options.paper == p) { options = options.copy(paper = p) }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Page border", modifier = Modifier.weight(1f))
                                Switch(checked = options.pageBorder, onCheckedChange = { options = options.copy(pageBorder = it) })
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Photo borders", modifier = Modifier.weight(1f))
                                Switch(checked = options.photoBorder, onCheckedChange = { options = options.copy(photoBorder = it) })
                            }
                            if (options.photoBorder) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Thickness ${String.format("%.2f", options.photoBorderMm)} mm", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(126.dp))
                                    Slider(
                                        value = options.photoBorderMm,
                                        onValueChange = { options = options.copy(photoBorderMm = it) },
                                        valueRange = 0.1f..1.0f,
                                        colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    BORDER_SWATCHES.forEach { c ->
                                        Box(
                                            modifier = Modifier
                                                .size(if (options.photoBorderColor == c) 30.dp else 24.dp)
                                                .clip(CircleShape)
                                                .background(Color(c))
                                                .border(2.dp, if (options.photoBorderColor == c) DayColors.CyanBright else Color.White, CircleShape)
                                                .clickable { options = options.copy(photoBorderColor = c) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Cutting Guides", style = MaterialTheme.typography.titleMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CutGuideStyle.entries.forEach { style ->
                                    GlassChip(style.label, options.cutGuide == style) { options = options.copy(cutGuide = style) }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                BORDER_SWATCHES.forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(if (options.cutGuideColor == c) 30.dp else 24.dp)
                                            .clip(CircleShape)
                                            .background(Color(c))
                                            .border(2.dp, if (options.cutGuideColor == c) DayColors.CyanBright else Color.White, CircleShape)
                                            .clickable { options = options.copy(cutGuideColor = c) }
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("50 mm calibration ruler", style = MaterialTheme.typography.bodyLarge)
                                    Text("Verify true 1:1 print scale with a physical ruler", style = MaterialTheme.typography.labelMedium, color = DayColors.InkMuted)
                                }
                                Switch(checked = options.calibrationRuler, onCheckedChange = { options = options.copy(calibrationRuler = it) })
                            }
                        }
                    }
                }

                PassportTab.LAYOUT -> {
                    // Live sheet preview
                    val previewBmp = remember(items.toList(), options, previewPageIdx) {
                        if (items.isEmpty()) null
                        else PassportSheetRenderer.renderSheetPages(items.toList(), options, dpiScale = 0.45f).getOrNull(previewPageIdx)
                    }
                    if (previewBmp != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Page ${previewPageIdx + 1} of $pageCount · $totalCopies copies · $usedAreaPct% used",
                                style = MaterialTheme.typography.labelMedium,
                                color = DayColors.CyanPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.76f)
                                    .aspectRatio(options.paper.widthMm / options.paper.heightMm)
                                    .shadow(10.dp, RoundedCornerShape(8.dp))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White)
                            ) {
                                Image(bitmap = previewBmp.asImageBitmap(), contentDescription = "Sheet preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            }
                            if (pageCount > 1) {
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    repeat(pageCount) { p ->
                                        GlassChip("P${p + 1}", p == previewPageIdx) { previewPageIdx = p }
                                    }
                                }
                            }
                        }
                    }

                    GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Auto-rotate to fit more (90°)")
                                    Text(
                                        "Stays upright unless sideways strictly fits more copies on the page",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = DayColors.InkMuted
                                    )
                                }
                                Switch(checked = options.allowRotate, onCheckedChange = { options = options.copy(allowRotate = it) })
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("Spread evenly across page", modifier = Modifier.weight(1f))
                                Switch(checked = options.spreadEvenly, onCheckedChange = { options = options.copy(spreadEvenly = it) })
                            }
                            Text("Horizontal Alignment", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetAlignH.entries.forEach { a ->
                                    GlassChip(a.label, options.alignH == a) { options = options.copy(alignH = a) }
                                }
                            }
                            Text("Vertical Alignment", style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetAlignV.entries.forEach { a ->
                                    GlassChip(a.label, options.alignV == a) { options = options.copy(alignV = a) }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Margin ${options.marginMm.roundToInt()} mm", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
                                Slider(
                                    value = options.marginMm,
                                    onValueChange = { options = options.copy(marginMm = it) },
                                    valueRange = 2f..20f,
                                    colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Gap ${options.gapMm.roundToInt()} mm", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
                                Slider(
                                    value = options.gapMm,
                                    onValueChange = { options = options.copy(gapMm = it) },
                                    valueRange = 0f..12f,
                                    colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Sticky export action bar with direct Share (PDF or Image)
        var showShareMenu by remember { mutableStateOf(false) }
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, elevation = 10.dp, contentPadding = PaddingValues(8.dp), modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CyanGradientButton(
                    text = "Export PDF (300 DPI)",
                    icon = Icons.Rounded.PictureAsPdf,
                    enabled = items.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = { onExportSheet(items.toList(), options, "pdf") }
                )
                Box {
                    GlassIconButton(Icons.Rounded.Share, "Share sheet", tint = DayColors.CyanPrimary) {
                        if (items.isNotEmpty()) showShareMenu = true
                    }
                    DropdownMenu(expanded = showShareMenu, onDismissRequest = { showShareMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Share as 300 DPI PDF") },
                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null, tint = DayColors.CyanPrimary) },
                            onClick = {
                                showShareMenu = false
                                onExportSheet(items.toList(), options, "share_pdf")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share as HD Image(s)") },
                            leadingIcon = { Icon(Icons.Rounded.Share, null, tint = DayColors.DeepTeal) },
                            onClick = {
                                showShareMenu = false
                                onExportSheet(items.toList(), options, "share_jpg")
                            }
                        )
                    }
                }
                GlassIconButton(Icons.Rounded.Print, "Print sheet", tint = DayColors.CyanPrimary) {
                    if (items.isNotEmpty()) onExportSheet(items.toList(), options, "print")
                }
                GlassIconButton(Icons.Rounded.Download, "Save JPG", tint = DayColors.DeepTeal) {
                    if (items.isNotEmpty()) onExportSheet(items.toList(), options, "jpg")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/**
 * Interactive single-photo editor with dashed face-alignment oval, drag-to-pan,
 * zoom, straighten, rotate 90°, offline background removal + color swap,
 * brightness/saturation tone sliders, and exact mm/preset size controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PassportPhotoEditorView(
    item: PassportPhotoItem,
    onBack: () -> Unit,
    onUpdate: ((PassportPhotoItem) -> PassportPhotoItem) -> Unit,
    onRemoveBg: () -> Unit,
    onOpenTouchUp: () -> Unit = {},
    onUpscale: (Int, Boolean, () -> Unit) -> Unit = { _, _, _ -> },
    onSavePortrait: () -> Unit,
    onSaveNoBgPng: () -> Unit = {}
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var showOriginal by remember { mutableStateOf(false) }
    var splitFrac by remember { mutableFloatStateOf(0.5f) }
    var upscaleScale by remember { mutableIntStateOf(2) }
    var upscaleSharpen by remember { mutableStateOf(true) }
    var prevOrigPath by remember { mutableStateOf<String?>(null) }
    var prevCutPath by remember { mutableStateOf<String?>(null) }
    var wText by remember(item.widthMm) { mutableStateOf(item.widthMm.roundToInt().toString()) }
    var hText by remember(item.heightMm) { mutableStateOf(item.heightMm.roundToInt().toString()) }
    val latestOnUpdate by rememberUpdatedState(onUpdate)
    val aspect = (item.widthMm / item.heightMm).coerceIn(0.45f, 2.2f)

    val blurScore = remember(item.originalPath, item.sharpness) {
        val base = ImageProcessor.decodeSampled(item.originalPath, 420)
        val sc = if (base != null) {
            val s = if (item.sharpness > 0.02f) {
                val cleaned = ImageProcessor.deblurAndClean(base, item.sharpness, denoise = true)
                val v = ImageProcessor.blurScore(cleaned)
                if (cleaned !== base) cleaned.recycle()
                v
            } else ImageProcessor.blurScore(base)
            base.recycle()
            s
        } else 50f
        sc
    }

    val originalPreview = remember(
        showOriginal, item.originalPath, item.zoom, item.panX, item.panY,
        item.rotationDeg, item.straightenDeg, item.widthMm, item.heightMm
    ) {
        if (!showOriginal) null
        else PassportSheetRenderer.renderCroppedPortrait(
            item = item,
            targetW = 720,
            targetH = (720 / aspect).roundToInt().coerceIn(360, 1200),
            showOriginalOnly = true
        )
    }
    val preview = remember(
        item.originalPath, item.cutoutPath, item.useCutout, item.bgColor,
        item.autoEnhance, item.brightness, item.contrast, item.saturation,
        item.warmth, item.sharpness, item.zoom, item.panX, item.panY,
        item.rotationDeg, item.straightenDeg, item.widthMm, item.heightMm
    ) {
        PassportSheetRenderer.renderCroppedPortrait(
            item = item,
            targetW = 720,
            targetH = (720 / aspect).roundToInt().coerceIn(360, 1200),
            showOriginalOnly = false
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Text("Edit Photo", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Rounded.SaveAlt, "Save HD portrait") { onSavePortrait() }
            Spacer(Modifier.width(6.dp))
            CyanGradientButton(text = "Done", icon = Icons.Rounded.Check, modifier = Modifier.height(42.dp), onClick = onBack)
        }

        Spacer(Modifier.height(10.dp))

        // Live preview with dashed face-alignment oval + atomic drag-to-pan & pinch-to-zoom (zero state resets!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(288.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .height(276.dp)
                    .aspectRatio(aspect)
                    .shadow(10.dp, RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .onSizeChanged { boxSize = it }
                    .pointerInput(item.id) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val bw = boxSize.width.coerceAtLeast(1).toFloat()
                            val bh = boxSize.height.coerceAtLeast(1).toFloat()
                            latestOnUpdate { cur ->
                                cur.copy(
                                    zoom = (cur.zoom * gestureZoom).coerceIn(0.7f, 2.8f),
                                    panX = (cur.panX + pan.x / bw).coerceIn(-0.65f, 0.65f),
                                    panY = (cur.panY + pan.y / bh).coerceIn(-0.65f, 0.65f)
                                )
                            }
                        }
                    }
            ) {
                if (preview != null) {
                    Image(bitmap = preview.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                }
                // Draggable vertical Before / After split curtain when Compare is active!
                if (showOriginal && originalPreview != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                clipRect(right = size.width * splitFrac) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                    ) {
                        Image(bitmap = originalPreview.asImageBitmap(), contentDescription = "Before", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val bw = size.width.coerceAtLeast(1).toFloat()
                                    splitFrac = (change.position.x / bw).coerceIn(0.05f, 0.95f)
                                }
                            }
                    ) {
                        val sx = size.width * splitFrac
                        drawLine(Color.White, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 4f)
                        drawLine(DayColors.CyanPrimary, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 2f)
                        drawCircle(Color.White, radius = 16f, center = Offset(sx, size.height / 2f))
                        drawCircle(DayColors.CyanPrimary, radius = 13f, center = Offset(sx, size.height / 2f), style = Stroke(width = 3f))
                    }
                }
                // Dashed face alignment oval + crosshair (preview-only UI guide, never exported!)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    val guideColor = DayColors.CyanPrimary.copy(alpha = 0.72f)
                    val ow = size.width * 0.56f
                    val oh = size.height * 0.62f
                    drawOval(
                        color = guideColor,
                        topLeft = Offset((size.width - ow) / 2f, size.height * 0.14f),
                        size = Size(ow, oh),
                        style = Stroke(width = 2.5f, pathEffect = dash)
                    )
                    drawLine(guideColor.copy(alpha = 0.5f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 1.5f, pathEffect = dash)
                    drawLine(guideColor.copy(alpha = 0.5f), Offset(0f, size.height * 0.42f), Offset(size.width, size.height * 0.42f), strokeWidth = 1.5f, pathEffect = dash)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Background removal & edge tightness mode + color swap
            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Background", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        CyanGradientButton(
                            text = if (item.cutoutPath != null) "Re-run Cutout" else "Remove BG",
                            icon = Icons.Rounded.AutoFixHigh,
                            modifier = Modifier.height(38.dp),
                            onClick = onRemoveBg
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Edge:", style = MaterialTheme.typography.labelLarge, color = DayColors.InkMuted)
                        listOf("soft" to "Soft", "auto" to "Auto", "tight" to "Tight").forEach { (id, label) ->
                            GlassChip(label, selected = item.cutoutMode == id) {
                                onUpdate { it.copy(cutoutMode = id) }
                            }
                        }
                    }
                    if (item.cutoutPath != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Use removed background", modifier = Modifier.weight(1f))
                            Switch(checked = item.useCutout, onCheckedChange = { v -> onUpdate { it.copy(useCutout = v) } })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GlassChip("Manual Touch-Up", false, Icons.Rounded.Edit) { onOpenTouchUp() }
                            CyanGradientButton(
                                text = "Save No-BG PNG",
                                icon = Icons.Rounded.Download,
                                modifier = Modifier.weight(1f).height(40.dp),
                                onClick = onSaveNoBgPng
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        BG_SWATCHES.forEach { (colorInt, lbl) ->
                            val sel = item.bgColor == colorInt
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onUpdate { it.copy(bgColor = colorInt) } }) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (colorInt == AndroidColor.TRANSPARENT) Color(0xFFE2E8F0) else Color(colorInt))
                                        .border(if (sel) 3.dp else 1.dp, if (sel) DayColors.CyanPrimary else Color(0xFF94A3B8), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (colorInt == AndroidColor.TRANSPARENT) {
                                        Icon(Icons.Rounded.Close, null, tint = DayColors.InkMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Text(lbl, fontSize = 10.sp, color = if (sel) DayColors.CyanPrimary else DayColors.InkMuted)
                            }
                        }
                    }
                }
            }

            // Image Enhancement & Blurry Photo Cleaner
            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Enhancement", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("$sharpLabel (${blurScore.roundToInt()})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = sharpColor)
                        GlassChip(if (showOriginal) "Original" else "Compare", selected = showOriginal) {
                            showOriginal = !showOriginal
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        GlassChip("Clean Blur", selected = item.sharpness >= 0.5f, icon = Icons.Rounded.AutoFixHigh) {
                            onUpdate { it.copy(sharpness = if (it.sharpness >= 0.5f) 0f else 0.72f) }
                        }
                        GlassChip("Auto Enhance", selected = item.autoEnhance, icon = Icons.Rounded.AutoFixHigh) {
                            onUpdate { it.copy(autoEnhance = !it.autoEnhance) }
                        }
                        GlassChip("Reset Tone", selected = false) {
                            onUpdate {
                                it.copy(
                                    autoEnhance = false,
                                    brightness = 0f,
                                    contrast = 1f,
                                    saturation = 1f,
                                    warmth = 0f,
                                    sharpness = 0f
                                )
                            }
                        }
                    }
                    SliderRow("Clarity ${(item.sharpness * 100).roundToInt()}%", item.sharpness, 0f..1f) { v ->
                        onUpdate { it.copy(sharpness = v) }
                    }
                    SliderRow("Contrast ${String.format("%.1f", item.contrast)}", item.contrast, 0.7f..1.5f) { v ->
                        onUpdate { it.copy(contrast = v) }
                    }
                    SliderRow("Bright ${item.brightness.roundToInt()}", item.brightness, -60f..60f) { v ->
                        onUpdate { it.copy(brightness = v) }
                    }
                    SliderRow("Color ${(item.saturation * 100).roundToInt()}%", item.saturation, 0f..1.8f) { v ->
                        onUpdate { it.copy(saturation = v) }
                    }
                    SliderRow("Warmth ${item.warmth.roundToInt()}", item.warmth, -30f..30f) { v ->
                        onUpdate { it.copy(warmth = v) }
                    }
                }
            }

            // Offline Image Upscaler (2x / 4x bicubic + optional Restore/Sharpen + Undo)
            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Offline Upscale", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (prevOrigPath != null) {
                            GlassChip("Undo", false) {
                                val po = prevOrigPath; val pc = prevCutPath
                                if (po != null) onUpdate { it.copy(originalPath = po, cutoutPath = pc) }
                                prevOrigPath = null; prevCutPath = null
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassChip("2×", upscaleScale == 2) { upscaleScale = 2 }
                        GlassChip("4×", upscaleScale == 4) { upscaleScale = 4 }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Text("Sharpen", fontSize = 11.sp)
                            Spacer(Modifier.width(4.dp))
                            Switch(checked = upscaleSharpen, onCheckedChange = { upscaleSharpen = it })
                        }
                        CyanGradientButton(
                            text = "Upscale ${upscaleScale}×",
                            icon = Icons.Rounded.AutoFixHigh,
                            modifier = Modifier.height(38.dp),
                            onClick = {
                                prevOrigPath = item.originalPath
                                prevCutPath = item.cutoutPath
                                onUpscale(upscaleScale, upscaleSharpen) {}
                            }
                        )
                    }
                }
            }

            // Position, zoom, precision X/Y sliders, straighten & rotate
            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Position", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        GlassChip("Center", false) {
                            onUpdate { it.copy(panX = 0f, panY = 0f, zoom = 1f, straightenDeg = 0f) }
                        }
                        GlassChip("Rotate 90°", false, Icons.Rounded.RotateRight) {
                            onUpdate { it.copy(rotationDeg = (it.rotationDeg + 90) % 360) }
                        }
                    }
                    SliderRow("Zoom ${(item.zoom * 100).roundToInt()}%", item.zoom, 0.7f..2.8f) { v ->
                        onUpdate { it.copy(zoom = v) }
                    }
                    SliderRow("Move X ${(item.panX * 100).roundToInt()}%", item.panX, -0.65f..0.65f) { v ->
                        onUpdate { it.copy(panX = v) }
                    }
                    SliderRow("Move Y ${(item.panY * 100).roundToInt()}%", item.panY, -0.65f..0.65f) { v ->
                        onUpdate { it.copy(panY = v) }
                    }
                    SliderRow("Tilt ${item.straightenDeg.roundToInt()}°", item.straightenDeg, -15f..15f) { v ->
                        onUpdate { it.copy(straightenDeg = v) }
                    }
                }
            }

            // Photo size presets (mm) + Swap W↔H (uses explicit presetId — no duplicate highlight!)
            GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Photo Size (mm)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        GlassChip("Swap W↔H", false, Icons.Rounded.SwapHoriz) {
                            onUpdate { it.copy(widthMm = it.heightMm, heightMm = it.widthMm, presetId = PassportPreset.CUSTOM.id) }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PassportPreset.entries.filter { it != PassportPreset.CUSTOM }.forEach { preset ->
                            val sel = item.presetId == preset.id
                            GlassChip(preset.label, sel) {
                                onUpdate { it.copy(widthMm = preset.widthMm, heightMm = preset.heightMm, presetId = preset.id) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = wText,
                            onValueChange = { s ->
                                wText = s
                                s.toFloatOrNull()?.takeIf { v -> v in 10f..180f }?.let { v ->
                                    onUpdate { it.copy(widthMm = v, presetId = PassportPreset.CUSTOM.id) }
                                }
                            },
                            label = { Text("Width (mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = hText,
                            onValueChange = { s ->
                                hText = s
                                s.toFloatOrNull()?.takeIf { v -> v in 10f..250f }?.let { v ->
                                    onUpdate { it.copy(heightMm = v, presetId = PassportPreset.CUSTOM.id) }
                                }
                            },
                            label = { Text("Height (mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(88.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
            modifier = Modifier.weight(1f)
        )
    }
}
