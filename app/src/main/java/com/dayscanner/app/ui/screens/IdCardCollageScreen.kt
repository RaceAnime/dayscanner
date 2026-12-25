package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.CollageTemplate
import com.dayscanner.app.data.CollageTile
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlin.math.roundToInt

/**
 * Interactive multi-page ID Card & Collage Studio:
 *  - Live A4 / Letter / Legal preview with pagination
 *  - All CamScanner-style templates (ID Card, 2x1, 1x2, 3x1, 2x2, 2x3, 3x2, 3x3, 8x1)
 *  - Tap any tile to Rotate 90°, Resize (50%–150%), Auto-Trim black bars, Swap, or Delete
 *  - 1-tap "Auto-Fix All" (trim screenshot black bars + rotate tall cards to landscape)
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
        mutableStateOf(if (isIdCard) CollageTemplate.ID_CARD else CollageTemplate.GRID_3X2)
    }
    var paperSize by remember { mutableStateOf(PageSizePreset.A4) }
    var watermark by remember { mutableStateOf("") }
    var drawFrame by remember { mutableStateOf(true) }
    var currentPageIdx by remember { mutableIntStateOf(0) }
    var selectedTileId by remember { mutableStateOf<String?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveTitle by remember(suggestedTitle) {
        mutableStateOf(
            suggestedTitle.ifBlank {
                if (isIdCard) "ID Sheet" else "Collage Sheet"
            }
        )
    }

    val tiles = remember(initialPaths) {
        mutableStateListOf<CollageTile>().apply {
            initialPaths.forEach { path ->
                add(CollageTile(path = path, autoTrim = isIdCard))
            }
        }
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportUris(uris) { savedPaths ->
                savedPaths.forEach { p ->
                    tiles.add(CollageTile(path = p, autoTrim = false))
                }
                if (selectedTileId == null && tiles.isNotEmpty()) {
                    selectedTileId = tiles.first().id
                }
            }
        }
    }

    val pages = remember(tiles.toList(), template) {
        tiles.toList().chunked(template.perPage)
    }
    val pageCount = pages.size.coerceAtLeast(1)
    if (currentPageIdx >= pageCount) currentPageIdx = (pageCount - 1).coerceAtLeast(0)
    val visibleTiles = pages.getOrNull(currentPageIdx).orEmpty()
    val selectedTile = tiles.firstOrNull { it.id == selectedTileId }

    fun updateTile(id: String, transform: (CollageTile) -> CollageTile) {
        val idx = tiles.indexOfFirst { it.id == id }
        if (idx >= 0) tiles[idx] = transform(tiles[idx])
    }

    fun swapTile(id: String, delta: Int) {
        val idx = tiles.indexOfFirst { it.id == id }
        val target = idx + delta
        if (idx in tiles.indices && target in tiles.indices) {
            val item = tiles.removeAt(idx)
            tiles.add(target, item)
            currentPageIdx = target / template.perPage
        }
    }

    fun autoFixAll() {
        for (i in tiles.indices) {
            val t = tiles[i]
            val bmp = ImageProcessor.decodeSampled(t.path, 600)
            val rotated = if (bmp != null) {
                val trimmed = ImageProcessor.trimSolidBorders(bmp)
                val shouldRotate = trimmed.height > trimmed.width * 1.12f
                val r = if (shouldRotate && t.rotationDeg % 180 == 0) (t.rotationDeg + 90) % 360 else t.rotationDeg
                if (trimmed != bmp) trimmed.recycle()
                bmp.recycle()
                r
            } else t.rotationDeg
            tiles[i] = t.copy(autoTrim = true, rotationDeg = rotated, scale = 1.0f)
        }
    }

    val paperAspect = when (paperSize) {
        PageSizePreset.LETTER -> 1700f / 2200f
        PageSizePreset.LEGAL -> 1700f / 2800f
        else -> 1654f / 2339f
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
                Text(
                    if (isIdCard) "ID Sheet Studio" else "Collage Studio",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${tiles.size} image(s) · $pageCount page(s) · ${paperSize.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            GlassIconButton(Icons.Rounded.AddPhotoAlternate, "Add images", tint = DayColors.CyanPrimary) {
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

        Spacer(Modifier.height(8.dp))

        // Page tabs (when multi-page) + Auto-Fix All button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip(
                label = "Auto-Fix All",
                selected = false,
                icon = Icons.Rounded.AutoFixHigh
            ) {
                if (tiles.isNotEmpty()) autoFixAll()
            }
            if (pageCount > 1) {
                repeat(pageCount) { p ->
                    GlassChip(
                        label = "Page ${p + 1}/$pageCount",
                        selected = p == currentPageIdx
                    ) { currentPageIdx = p }
                }
            }
            GlassChip(
                label = if (drawFrame) "Borders On" else "Borders Off",
                selected = drawFrame
            ) { drawFrame = !drawFrame }
            PageSizePreset.entries.filter { it != PageSizePreset.FIT }.forEach { preset ->
                GlassChip(preset.label, selected = paperSize == preset) { paperSize = preset }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Live interactive paper preview canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (tiles.isEmpty()) {
                GlassCard(
                    shape = RoundedCornerShape(24.dp),
                    strong = true,
                    contentPadding = PaddingValues(28.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.AddPhotoAlternate,
                            contentDescription = null,
                            tint = DayColors.CyanPrimary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Pick cards or images", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Select up to 30 images to auto-pack onto A4 sheets. Tap any tile to rotate or resize.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DayColors.InkMuted
                        )
                        Spacer(Modifier.height(14.dp))
                        CyanGradientButton(
                            text = "Add Images",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = {
                                pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                    }
                }
            } else {
                // Realistic white paper sheet shadow
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.98f)
                        .aspectRatio(paperAspect)
                        .shadow(14.dp, RoundedCornerShape(10.dp), ambientColor = Color(0x33083344))
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .padding(10.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (r in 0 until template.rows) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                for (c in 0 until template.cols) {
                                    val cellIdx = r * template.cols + c
                                    val tile = visibleTiles.getOrNull(cellIdx)
                                    val isSel = tile != null && tile.id == selectedTileId
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(6.dp))
                                            .clipToBounds()
                                            .background(if (tile == null) Color(0xFFF3F8FA) else Color.White)
                                            .border(
                                                width = if (isSel) 2.5.dp else if (drawFrame) 1.dp else 0.dp,
                                                color = if (isSel) DayColors.CyanPrimary
                                                else if (drawFrame) Color(0xFFCBD5E1)
                                                else Color.Transparent,
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            .clickable(enabled = tile != null) {
                                                selectedTileId = if (isSel) null else tile?.id
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (tile != null) {
                                            TilePreviewImage(tile)
                                            if (isSel) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(3.dp)
                                                        .size(20.dp)
                                                        .clip(CircleShape)
                                                        .background(DayColors.Danger)
                                                        .clickable {
                                                            tiles.removeAll { it.id == tile.id }
                                                            selectedTileId = null
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Close,
                                                        contentDescription = "Remove tile",
                                                        tint = Color.White,
                                                        modifier = Modifier.size(12.dp)
                                                    )
                                                }
                                            }
                                            if (template.isIdPreset) {
                                                Text(
                                                    if (cellIdx == 0) "FRONT" else "BACK",
                                                    fontSize = 8.sp,
                                                    color = DayColors.InkMuted,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .background(Color.White.copy(alpha = 0.8f))
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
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

        Spacer(Modifier.height(8.dp))

        // Inline selected-tile inspector (adjust Size + Rotate 90° + Auto-Trim + Swap + Delete)
        if (selectedTile != null) {
            GlassCard(
                shape = RoundedCornerShape(20.dp),
                strong = true,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Tile Size ${(selectedTile.scale * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = DayColors.CyanPrimary,
                            modifier = Modifier.width(102.dp)
                        )
                        Slider(
                            value = selectedTile.scale,
                            onValueChange = { v -> updateTile(selectedTile.id) { it.copy(scale = v) } },
                            valueRange = 0.5f..1.5f,
                            colors = SliderDefaults.colors(
                                thumbColor = DayColors.CyanPrimary,
                                activeTrackColor = DayColors.CyanBright
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        GlassChip("Rotate 90°", false, Icons.Rounded.RotateRight) {
                            updateTile(selectedTile.id) { it.copy(rotationDeg = (it.rotationDeg + 90) % 360) }
                        }
                        Spacer(Modifier.width(6.dp))
                        GlassChip("Trim Bars", selectedTile.autoTrim, Icons.Rounded.Crop) {
                            updateTile(selectedTile.id) { it.copy(autoTrim = !it.autoTrim) }
                        }
                        Spacer(Modifier.width(6.dp))
                        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Move earlier", modifier = Modifier.size(34.dp)) {
                            swapTile(selectedTile.id, -1)
                        }
                        Spacer(Modifier.width(4.dp))
                        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowForward, "Move later", modifier = Modifier.size(34.dp)) {
                            swapTile(selectedTile.id, 1)
                        }
                        Spacer(Modifier.width(4.dp))
                        GlassIconButton(Icons.Rounded.Delete, "Delete tile", tint = DayColors.Danger, modifier = Modifier.size(34.dp)) {
                            tiles.removeAll { it.id == selectedTile.id }
                            selectedTileId = null
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Template strip (bottom)
        GlassCard(
            shape = RoundedCornerShape(20.dp),
            strong = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CollageTemplate.entries.forEach { tpl ->
                        GlassChip(tpl.label, selected = tpl == template) {
                            template = tpl
                            currentPageIdx = 0
                        }
                    }
                }
                if (tiles.isNotEmpty() && selectedTile == null) {
                    Text(
                        "Tip: Tap any card on the sheet above to resize, rotate 90°, trim black bars, or reorder.",
                        style = MaterialTheme.typography.labelMedium,
                        color = DayColors.InkMuted
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Save Collage ($pageCount page${if (pageCount == 1) "" else "s"})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = saveTitle,
                        onValueChange = { saveTitle = it },
                        label = { Text("Document Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = watermark,
                        onValueChange = { watermark = it },
                        label = { Text("Watermark (optional, e.g. For KYC only)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Draw card borders", modifier = Modifier.weight(1f))
                        Switch(checked = drawFrame, onCheckedChange = { drawFrame = it })
                    }
                    Text(
                        "Print Tip: When printing an ID card 1:1 copy, select \"Actual Size\" (100% scale) in your printer dialog.",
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
private fun TilePreviewImage(tile: CollageTile) {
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
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = tile.scale
                    scaleY = tile.scale
                }
        )
    }
}
