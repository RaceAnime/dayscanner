package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.dayscanner.app.data.CollageTemplate
import com.dayscanner.app.data.CollageTile
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CollageDrawer { NONE, TEMPLATES, SIZE }

/**
 * Full freeform + template multi-page Collage & ID Sheet Studio:
 *  - Drag ANY image freely anywhere on the A4 / Letter / Legal sheet
 *  - Drag the cyan bottom-right corner handle to freely resize (aspect-locked)
 *  - Tap floating ⟳ on the image to rotate 90° (auto-updates aspect box, zero clipping)
 *  - Tap floating × on the image to remove, or Trim Bars on the fly
 *  - Move images across pages, add blank pages, tweak margin/spacing/paper size
 *  - 1-tap Auto-Fix All (trim black screenshot bars + landscape rotate + clean re-pack)
 *  - Renders pixel-identically to PDF/JPEG via ImageProcessor.composeSmartCollagePages
 */
@Composable
fun IdCardCollageScreen(
    isIdCard: Boolean,
    initialPaths: List<String> = emptyList(),
    suggestedTitle: String = "",
    onBack: () -> Unit,
    onImportUris: (List<Uri>, (List<String>) -> Unit) -> Unit,
    onSaveCollage: (
        tiles: List<CollageTile>,
        template: CollageTemplate,
        paper: PageSizePreset,
        watermark: String,
        drawFrame: Boolean,
        title: String
    ) -> Unit
) {
    var template by remember {
        mutableStateOf(if (isIdCard) CollageTemplate.ID_CARD else CollageTemplate.GRID_2X2)
    }
    var paperSize by remember { mutableStateOf(PageSizePreset.A4) }
    var marginFrac by remember { mutableFloatStateOf(0.038f) }
    var spacingFrac by remember { mutableFloatStateOf(0.020f) }
    var watermark by remember { mutableStateOf("") }
    var drawFrame by remember { mutableStateOf(true) }
    var drawer by remember { mutableStateOf(CollageDrawer.TEMPLATES) }

    var currentPageIdx by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(1) }
    var selectedTileId by remember { mutableStateOf<String?>(null) }
    var showPageDialog by remember { mutableStateOf(false) }
    var showWatermarkDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveTitle by remember(suggestedTitle) {
        mutableStateOf(
            suggestedTitle.ifBlank { if (isIdCard) "ID Sheet" else "Collage Sheet" }
        )
    }
    var addToCurrentPage by remember { mutableStateOf(false) }
    var zCounter by remember { mutableIntStateOf(1) }

    val paperAspect = when (paperSize) {
        PageSizePreset.LETTER -> 1700f / 2200f
        PageSizePreset.LEGAL -> 1700f / 2800f
        else -> 1654f / 2339f
    }

    fun fitBoxForAspect(
        cellW: Float,
        cellH: Float,
        aspect: Float,
        paperRatio: Float
    ): Pair<Float, Float> {
        // Aspect ratio in normalized paper coords: (bw * paperRatio) / bh = aspect
        val normAspect = aspect / paperRatio
        val bw: Float
        val bh: Float
        if (cellW / cellH > normAspect) {
            bh = cellH
            bw = (cellH * normAspect).coerceAtMost(cellW)
        } else {
            bw = cellW
            bh = (cellW / normAspect).coerceAtMost(cellH)
        }
        return bw.coerceIn(0.08f, 0.96f) to bh.coerceIn(0.06f, 0.96f)
    }

    fun packIntoTemplate(
        source: List<CollageTile>,
        tpl: CollageTemplate,
        ratio: Float,
        margin: Float,
        spacing: Float
    ): Pair<List<CollageTile>, Int> {
        if (source.isEmpty()) return emptyList<CollageTile>() to 1
        if (tpl.isFreeform) {
            val pages = (source.maxOfOrNull { it.pageIndex } ?: 0) + 1
            return source to pages.coerceAtLeast(1)
        }
        val cols = tpl.cols
        val rows = tpl.rows
        val perPage = tpl.perPage
        val availW = (1f - margin * 2f - spacing * (cols - 1)).coerceAtLeast(0.2f)
        val availH = (1f - margin * 2f - spacing * (rows - 1)).coerceAtLeast(0.2f)
        val cellW = availW / cols
        val cellH = availH / rows

        val out = source.mapIndexed { idx, tile ->
            val pIdx = idx / perPage
            val inPage = idx % perPage
            val r = inPage / cols
            val c = inPage % cols
            val cx = margin + c * (cellW + spacing) + cellW / 2f
            val cy = margin + r * (cellH + spacing) + cellH / 2f
            val targetAspect = if (tpl.isIdPreset) 1.586f else tile.aspect
            val maxCellW = if (tpl.isIdPreset) min(cellW, 0.72f) else cellW
            val (bw, bh) = fitBoxForAspect(maxCellW, cellH * (if (tpl.isIdPreset) 0.86f else 1f), targetAspect, ratio)
            tile.copy(
                pageIndex = pIdx,
                centerX = cx,
                centerY = cy,
                boxW = bw,
                boxH = bh,
                scale = 1f,
                zOrder = idx + 1
            )
        }
        val pages = ((source.size - 1) / perPage) + 1
        return out to pages.coerceAtLeast(1)
    }

    val tiles = remember {
        mutableStateListOf<CollageTile>().apply {
            val seeded = initialPaths.mapIndexed { idx, path ->
                val aspect = ImageProcessor.computeAspect(path, isIdCard, 0)
                CollageTile(path = path, autoTrim = isIdCard, aspect = aspect, zOrder = idx + 1)
            }
            val (packed, _) = packIntoTemplate(seeded, template, paperAspect, marginFrac, spacingFrac)
            addAll(packed)
        }
    }
    // Keep totalPages synced initially
    remember(initialPaths.size) {
        totalPages = if (tiles.isEmpty()) 1 else ((tiles.maxOfOrNull { it.pageIndex } ?: 0) + 1)
        zCounter = tiles.size + 1
        true
    }

    fun repack(tpl: CollageTemplate = template, ratio: Float = paperAspect, margin: Float = marginFrac, spacing: Float = spacingFrac) {
        val (packed, pages) = packIntoTemplate(tiles.toList(), tpl, ratio, margin, spacing)
        tiles.clear()
        tiles.addAll(packed)
        totalPages = pages.coerceAtLeast(1)
        if (currentPageIdx >= totalPages) currentPageIdx = totalPages - 1
    }

    fun updateTile(id: String, transform: (CollageTile) -> CollageTile) {
        val idx = tiles.indexOfFirst { it.id == id }
        if (idx >= 0) tiles[idx] = transform(tiles[idx])
    }

    fun rotateTile(id: String) {
        val idx = tiles.indexOfFirst { it.id == id }
        if (idx < 0) return
        val t = tiles[idx]
        val newRot = (t.rotationDeg + 90) % 360
        val newAspect = ImageProcessor.computeAspect(t.path, t.autoTrim, newRot)
        // Swap bounding box to match the new aspect ratio around the same center & area
        val area = (t.boxW * paperAspect) * t.boxH
        var newH = kotlin.math.sqrt((area / newAspect).coerceAtLeast(0.005f))
        var newW = (newH * newAspect) / paperAspect
        if (newW > 0.96f) {
            val s = 0.96f / newW
            newW *= s
            newH *= s
        }
        if (newH > 0.96f) {
            val s = 0.96f / newH
            newW *= s
            newH *= s
        }
        tiles[idx] = t.copy(
            rotationDeg = newRot,
            aspect = newAspect,
            boxW = newW.coerceIn(0.1f, 0.96f),
            boxH = newH.coerceIn(0.08f, 0.96f),
            centerX = t.centerX.coerceIn(newW / 2f, 1f - newW / 2f),
            centerY = t.centerY.coerceIn(newH / 2f, 1f - newH / 2f)
        )
    }

    fun toggleTrimTile(id: String) {
        val idx = tiles.indexOfFirst { it.id == id }
        if (idx < 0) return
        val t = tiles[idx]
        val nextTrim = !t.autoTrim
        val newAspect = ImageProcessor.computeAspect(t.path, nextTrim, t.rotationDeg)
        val (bw, bh) = fitBoxForAspect(t.boxW.coerceAtLeast(0.2f), t.boxH.coerceAtLeast(0.16f), newAspect, paperAspect)
        tiles[idx] = t.copy(autoTrim = nextTrim, aspect = newAspect, boxW = bw, boxH = bh)
    }

    fun autoFixAll() {
        val fixed = tiles.map { t ->
            val bmp = ImageProcessor.decodeSampled(t.path, 520)
            var rot = t.rotationDeg
            if (bmp != null) {
                val trimmed = ImageProcessor.trimSolidBorders(bmp)
                val isPortrait = trimmed.height > trimmed.width * 1.12f
                if (isPortrait && rot % 180 == 0 && (template.isIdPreset || template.cols <= 2)) {
                    rot = (rot + 90) % 360
                }
                if (trimmed != bmp) trimmed.recycle()
                bmp.recycle()
            }
            val newAspect = ImageProcessor.computeAspect(t.path, true, rot)
            t.copy(autoTrim = true, rotationDeg = rot, aspect = newAspect)
        }
        tiles.clear()
        tiles.addAll(fixed)
        val targetTpl = if (template.isFreeform) CollageTemplate.GRID_2X2 else template
        template = targetTpl
        repack(tpl = targetTpl)
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportUris(uris) { savedPaths ->
                if (addToCurrentPage && tiles.isNotEmpty()) {
                    // Drop new images onto current page without disturbing existing layout
                    savedPaths.forEachIndexed { idx, p ->
                        val aspect = ImageProcessor.computeAspect(p, false, 0)
                        val (bw, bh) = fitBoxForAspect(0.46f, 0.34f, aspect, paperAspect)
                        val offset = ((idx % 4) * 0.04f)
                        val nt = CollageTile(
                            path = p,
                            autoTrim = false,
                            pageIndex = currentPageIdx,
                            centerX = (0.5f + offset).coerceIn(bw / 2f, 1f - bw / 2f),
                            centerY = (0.5f + offset).coerceIn(bh / 2f, 1f - bh / 2f),
                            boxW = bw,
                            boxH = bh,
                            aspect = aspect,
                            zOrder = ++zCounter
                        )
                        tiles.add(nt)
                        selectedTileId = nt.id
                    }
                    template = CollageTemplate.FREE
                } else {
                    val added = savedPaths.map { p ->
                        CollageTile(
                            path = p,
                            autoTrim = false,
                            aspect = ImageProcessor.computeAspect(p, false, 0),
                            zOrder = ++zCounter
                        )
                    }
                    tiles.addAll(added)
                    if (template.isFreeform) {
                        val (packed, pages) = packIntoTemplate(tiles.toList(), CollageTemplate.GRID_2X2, paperAspect, marginFrac, spacingFrac)
                        tiles.clear(); tiles.addAll(packed); totalPages = pages
                    } else {
                        repack()
                    }
                    if (selectedTileId == null && tiles.isNotEmpty()) {
                        selectedTileId = tiles.first().id
                    }
                }
                addToCurrentPage = false
            }
        }
    }

    val visibleTiles = tiles.filter { it.pageIndex == currentPageIdx }.sortedBy { it.zOrder }
    val selectedTile = tiles.firstOrNull { it.id == selectedTileId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        // Top bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (isIdCard) "ID Sheet Studio" else "Collage Studio",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "Page ${currentPageIdx + 1}/$totalPages · ${tiles.size} image(s) · ${paperSize.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            GlassIconButton(Icons.Rounded.AutoFixHigh, "Auto-Fix All", tint = DayColors.CyanPrimary) {
                if (tiles.isNotEmpty()) autoFixAll()
            }
            Spacer(Modifier.width(6.dp))
            GlassIconButton(Icons.Rounded.AddPhotoAlternate, "Add images", tint = DayColors.CyanPrimary) {
                addToCurrentPage = false
                pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Spacer(Modifier.width(6.dp))
            CyanGradientButton(
                text = "Save",
                icon = Icons.Rounded.Check,
                enabled = tiles.isNotEmpty(),
                modifier = Modifier.height(42.dp),
                onClick = { showSaveDialog = true }
            )
        }

        // Page switcher pills when multi-page
        if (totalPages > 1) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(totalPages) { p ->
                    GlassChip("Page ${p + 1}", selected = p == currentPageIdx) {
                        currentPageIdx = p
                        selectedTileId = null
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Interactive Freeform Paper Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) { selectedTileId = null },
            contentAlignment = Alignment.Center
        ) {
            if (tiles.isEmpty()) {
                GlassCard(shape = RoundedCornerShape(24.dp), strong = true, contentPadding = PaddingValues(28.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Pick cards or images", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Drag freely, resize from the corner handle, rotate 90°, trim black bars, and add extra pages.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DayColors.InkMuted
                        )
                        Spacer(Modifier.height(14.dp))
                        CyanGradientButton(text = "Add Images", icon = Icons.Rounded.AddPhotoAlternate) {
                            addToCurrentPage = false
                            pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                }
            } else {
                var sheetPx by remember { mutableStateOf(IntSize.Zero) }
                var showSnapV by remember { mutableStateOf(false) }
                var showSnapH by remember { mutableStateOf(false) }
                val density = LocalDensity.current

                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.98f)
                        .aspectRatio(paperAspect)
                        .shadow(14.dp, RoundedCornerShape(8.dp), ambientColor = Color(0x33083344))
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .onSizeChanged { sheetPx = it }
                ) {
                    // Subtle center alignment snap guides when dragging
                    if (showSnapV || showSnapH) {
                        Canvas(modifier = Modifier.fillMaxSize().zIndex(100f)) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                            if (showSnapV) {
                                drawLine(
                                    color = DayColors.CyanPrimary.copy(alpha = 0.7f),
                                    start = Offset(size.width / 2f, 0f),
                                    end = Offset(size.width / 2f, size.height),
                                    strokeWidth = 2f,
                                    pathEffect = dash
                                )
                            }
                            if (showSnapH) {
                                drawLine(
                                    color = DayColors.CyanPrimary.copy(alpha = 0.7f),
                                    start = Offset(0f, size.height / 2f),
                                    end = Offset(size.width, size.height / 2f),
                                    strokeWidth = 2f,
                                    pathEffect = dash
                                )
                            }
                        }
                    }

                    if (sheetPx.width > 0 && sheetPx.height > 0) {
                        val sw = sheetPx.width.toFloat()
                        val sh = sheetPx.height.toFloat()

                        visibleTiles.forEachIndexed { idx, tile ->
                            val isSel = tile.id == selectedTileId
                            val wPx = (tile.boxW * sw).coerceAtLeast(36f)
                            val hPx = (tile.boxH * sh).coerceAtLeast(36f)
                            val leftPx = (tile.centerX * sw - wPx / 2f)
                            val topPx = (tile.centerY * sh - hPx / 2f)
                            val wDp = with(density) { wPx.toDp() }
                            val hDp = with(density) { hPx.toDp() }

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                                    .size(width = wDp, height = hDp)
                                    .zIndex(if (isSel) 50f else idx.toFloat())
                                    .border(
                                        width = if (isSel) 2.2.dp else if (drawFrame) 1.dp else 0.dp,
                                        color = if (isSel) DayColors.CyanPrimary
                                        else if (drawFrame) Color(0xFFCBD5E1)
                                        else Color.Transparent,
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .clickable {
                                        selectedTileId = tile.id
                                        updateTile(tile.id) { it.copy(zOrder = ++zCounter) }
                                    }
                                    .pointerInput(tile.id, sw, sh) {
                                        detectDragGestures(
                                            onDragStart = {
                                                selectedTileId = tile.id
                                                updateTile(tile.id) { it.copy(zOrder = ++zCounter) }
                                            },
                                            onDragEnd = {
                                                showSnapV = false
                                                showSnapH = false
                                            },
                                            onDragCancel = {
                                                showSnapV = false
                                                showSnapH = false
                                            },
                                            onDrag = { change, drag ->
                                                change.consume()
                                                updateTile(tile.id) { cur ->
                                                    var nx = (cur.centerX + drag.x / sw).coerceIn(0.05f, 0.95f)
                                                    var ny = (cur.centerY + drag.y / sh).coerceIn(0.05f, 0.95f)
                                                    showSnapV = abs(nx - 0.5f) < 0.018f
                                                    showSnapH = abs(ny - 0.5f) < 0.018f
                                                    if (showSnapV) nx = 0.5f
                                                    if (showSnapH) ny = 0.5f
                                                    cur.copy(centerX = nx, centerY = ny)
                                                }
                                            }
                                        )
                                    }
                            ) {
                                FreeformTileImage(tile)

                                if (template.isIdPreset && visibleTiles.size <= 2) {
                                    Text(
                                        if (idx == 0) "FRONT" else "BACK",
                                        fontSize = 8.sp,
                                        color = DayColors.InkMuted,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .background(Color.White.copy(alpha = 0.85f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }

                                // On-canvas handles matching CamScanner's exact collage controls!
                                if (isSel) {
                                    // Top-left: × Remove
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .offset(x = (-10).dp, y = (-10).dp)
                                            .size(24.dp)
                                            .shadow(4.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                            .border(1.5.dp, DayColors.Danger, CircleShape)
                                            .clickable {
                                                tiles.removeAll { it.id == tile.id }
                                                selectedTileId = null
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Close, "Remove", tint = DayColors.Danger, modifier = Modifier.size(14.dp))
                                    }

                                    // Top-right: ⟳ Rotate 90° (auto-updates aspect box!)
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 10.dp, y = (-10).dp)
                                            .size(24.dp)
                                            .shadow(4.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                            .border(1.5.dp, DayColors.CyanPrimary, CircleShape)
                                            .clickable { rotateTile(tile.id) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.RotateRight, "Rotate", tint = DayColors.CyanPrimary, modifier = Modifier.size(14.dp))
                                    }

                                    // Bottom-right: ↗↙ Drag handle to freely RESIZE right on the sheet!
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .offset(x = 11.dp, y = 11.dp)
                                            .size(26.dp)
                                            .shadow(5.dp, CircleShape)
                                            .clip(CircleShape)
                                            .background(DayColors.CyanPrimary)
                                            .border(1.5.dp, Color.White, CircleShape)
                                            .pointerInput(tile.id, sw, sh, paperAspect) {
                                                detectDragGestures { change, drag ->
                                                    change.consume()
                                                    updateTile(tile.id) { cur ->
                                                        val deltaPx = (drag.x + drag.y) * 0.55f
                                                        val curDiag = hypot(cur.boxW * sw, cur.boxH * sh).coerceAtLeast(40f)
                                                        val factor = ((curDiag + deltaPx * 1.4f) / curDiag).coerceIn(0.85f, 1.18f)
                                                        val normAspect = cur.aspect / paperAspect
                                                        var newW = (cur.boxW * factor).coerceIn(0.10f, 0.96f)
                                                        var newH = newW / normAspect
                                                        if (newH > 0.96f) {
                                                            newH = 0.96f
                                                            newW = (newH * normAspect).coerceIn(0.10f, 0.96f)
                                                        }
                                                        if (newH < 0.08f) {
                                                            newH = 0.08f
                                                            newW = (newH * normAspect).coerceIn(0.10f, 0.96f)
                                                        }
                                                        cur.copy(boxW = newW, boxH = newH)
                                                    }
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.OpenInFull, "Resize", tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    if (watermark.isNotBlank()) {
                        Text(
                            watermark,
                            color = DayColors.CyanPrimary.copy(alpha = 0.16f),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .graphicsLayer { rotationZ = -28f }
                        )
                    }
                }
            }
        }

        // Compact selected-tile action bar (Trim Bars / Move Page / Fine Size!)
        if (selectedTile != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassChip("Rotate 90°", false, Icons.Rounded.RotateRight) { rotateTile(selectedTile.id) }
                GlassChip("Trim Bars", selectedTile.autoTrim, Icons.Rounded.Crop) { toggleTrimTile(selectedTile.id) }
                if (currentPageIdx > 0) {
                    GlassChip("← Page ${currentPageIdx}", false) {
                        updateTile(selectedTile.id) { it.copy(pageIndex = currentPageIdx - 1) }
                        currentPageIdx--
                    }
                }
                GlassChip("→ Page ${currentPageIdx + 2}", false) {
                    val next = currentPageIdx + 1
                    if (next >= totalPages) totalPages = next + 1
                    updateTile(selectedTile.id) { it.copy(pageIndex = next) }
                    currentPageIdx = next
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Collapsible drawer above the CamScanner-style bottom bar
        if (drawer == CollageDrawer.TEMPLATES) {
            GlassCard(shape = RoundedCornerShape(18.dp), strong = true, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    CollageTemplate.entries.forEach { tpl ->
                        GlassChip(tpl.label, selected = tpl == template) {
                            template = tpl
                            if (!tpl.isFreeform) repack(tpl = tpl)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        } else if (drawer == CollageDrawer.SIZE) {
            GlassCard(shape = RoundedCornerShape(18.dp), strong = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        PageSizePreset.entries.filter { it != PageSizePreset.FIT }.forEach { preset ->
                            GlassChip(preset.label, selected = paperSize == preset) {
                                paperSize = preset
                                val ratio = when (preset) {
                                    PageSizePreset.LETTER -> 1700f / 2200f
                                    PageSizePreset.LEGAL -> 1700f / 2800f
                                    else -> 1654f / 2339f
                                }
                                if (!template.isFreeform) repack(ratio = ratio)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("Borders", style = MaterialTheme.typography.labelLarge)
                        Switch(checked = drawFrame, onCheckedChange = { drawFrame = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Margin", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(62.dp))
                        Slider(
                            value = marginFrac,
                            onValueChange = {
                                marginFrac = it
                                if (!template.isFreeform) repack(margin = it)
                            },
                            valueRange = 0.01f..0.09f,
                            colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                            modifier = Modifier.weight(1f)
                        )
                        Text("Gap", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp).width(34.dp))
                        Slider(
                            value = spacingFrac,
                            onValueChange = {
                                spacingFrac = it
                                if (!template.isFreeform) repack(spacing = it)
                            },
                            valueRange = 0.0f..0.06f,
                            colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Clean 4-item bottom bar (mirrors CamScanner's Page / Watermark / Templates / Size!)
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            elevation = 8.dp,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CollageBarBtn(Icons.Rounded.NoteAdd, "Page", false) { showPageDialog = true }
                CollageBarBtn(Icons.Rounded.BrandingWatermark, "Watermark", watermark.isNotBlank()) { showWatermarkDialog = true }
                CollageBarBtn(Icons.Rounded.Dashboard, "Templates", drawer == CollageDrawer.TEMPLATES) {
                    drawer = if (drawer == CollageDrawer.TEMPLATES) CollageDrawer.NONE else CollageDrawer.TEMPLATES
                }
                CollageBarBtn(Icons.Rounded.AspectRatio, "Size", drawer == CollageDrawer.SIZE) {
                    drawer = if (drawer == CollageDrawer.SIZE) CollageDrawer.NONE else CollageDrawer.SIZE
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (showPageDialog) {
        AlertDialog(
            onDismissRequest = { showPageDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Manage Pages ($totalPages)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Add Images to This Page", false, Icons.Rounded.AddPhotoAlternate) {
                        showPageDialog = false
                        addToCurrentPage = true
                        pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    GlassChip("Add Blank Page", false, Icons.Rounded.Add) {
                        totalPages += 1
                        currentPageIdx = totalPages - 1
                        selectedTileId = null
                        showPageDialog = false
                    }
                    if (totalPages > 1) {
                        GlassChip("Delete Current Page (${currentPageIdx + 1})", false, Icons.Rounded.Close) {
                            tiles.removeAll { it.pageIndex == currentPageIdx }
                            for (i in tiles.indices) {
                                if (tiles[i].pageIndex > currentPageIdx) {
                                    tiles[i] = tiles[i].copy(pageIndex = tiles[i].pageIndex - 1)
                                }
                            }
                            totalPages = (totalPages - 1).coerceAtLeast(1)
                            currentPageIdx = currentPageIdx.coerceAtMost(totalPages - 1)
                            selectedTileId = null
                            showPageDialog = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPageDialog = false }) { Text("Close") } }
        )
    }

    if (showWatermarkDialog) {
        AlertDialog(
            onDismissRequest = { showWatermarkDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Add Watermark") },
            text = {
                OutlinedTextField(
                    value = watermark,
                    onValueChange = { watermark = it },
                    label = { Text("e.g. For KYC Verification Only") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { showWatermarkDialog = false }) {
                    Text("Apply", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { watermark = ""; showWatermarkDialog = false }) { Text("Clear") }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Save Collage ($totalPages page${if (totalPages == 1) "" else "s"})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = saveTitle,
                        onValueChange = { saveTitle = it },
                        label = { Text("Document Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Exact WYSIWYG layout saved onto ${paperSize.label}. For a 1:1 ID copy, print at \"Actual Size\" (100%).",
                        style = MaterialTheme.typography.labelMedium,
                        color = DayColors.CyanPrimary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSaveDialog = false
                    onSaveCollage(tiles.toList(), template, paperSize, watermark.trim(), drawFrame, saveTitle.trim())
                }) {
                    Text("Save Collage", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CollageBarBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val tint = if (active) DayColors.CyanPrimary else DayColors.DeepTeal
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) DayColors.CyanContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        M3Text(label, fontSize = 11.sp, color = tint, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun FreeformTileImage(tile: CollageTile) {
    val bmp: Bitmap? = remember(tile.path, tile.autoTrim, tile.rotationDeg) {
        val raw = ImageProcessor.decodeSampled(tile.path, 720) ?: return@remember null
        val trimmed = if (tile.autoTrim) {
            val t = ImageProcessor.trimSolidBorders(raw)
            if (t != raw) raw.recycle()
            t
        } else raw
        if (tile.rotationDeg % 360 != 0) {
            val m = Matrix().apply { postRotate((tile.rotationDeg % 360).toFloat()) }
            val rot = Bitmap.createBitmap(trimmed, 0, 0, trimmed.width, trimmed.height, m, true)
            if (rot != trimmed) trimmed.recycle()
            rot
        } else trimmed
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
