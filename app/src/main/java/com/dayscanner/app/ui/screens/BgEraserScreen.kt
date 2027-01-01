package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenWith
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private enum class EraserMode(val label: String) {
    ERASE("Erase"),
    RESTORE("Restore"),
    MOVE("Zoom / Pan")
}

private val ERASER_BG_SWATCHES = listOf(
    AndroidColor.TRANSPARENT to "Clear",
    AndroidColor.WHITE to "White",
    AndroidColor.parseColor("#BAE6FD") to "Ice",
    AndroidColor.parseColor("#1D4ED8") to "Blue",
    AndroidColor.parseColor("#DC2626") to "Red",
    AndroidColor.parseColor("#CBD5E1") to "Gray",
    AndroidColor.BLACK to "Black"
)

/**
 * Bg Eraser–Style Manual Cutout Touch-Up Screen (100% offline):
 *  - Crisp transparent checkerboard canvas (test edges live against White/Blue/Red/Gray/Black)
 *  - Erase & Restore brushes with soft feathering & adjustable radius
 *  - Pinch-to-zoom & pan to polish ears, hairline & shoulders cleanly
 *  - Full Undo / Redo snapshot stack
 */
@Composable
fun BgEraserTouchUpScreen(
    originalPath: String,
    cutoutPath: String,
    initialBgColor: Int,
    onBack: () -> Unit,
    onSave: (Bitmap, Int) -> Unit
) {
    val originalBmp = remember(originalPath) { ImageProcessor.decodeSampled(originalPath, 2400) }
    var workingBmp by remember(cutoutPath) {
        val loaded = ImageProcessor.decodeSampled(cutoutPath, 2400)
        mutableStateOf(loaded?.copy(Bitmap.Config.ARGB_8888, true))
    }
    var origPixels by remember(originalBmp, workingBmp) {
        val w = workingBmp?.width ?: 1
        val h = workingBmp?.height ?: 1
        val src = if (originalBmp != null && (originalBmp.width != w || originalBmp.height != h)) {
            Bitmap.createScaledBitmap(originalBmp, w, h, true)
        } else originalBmp
        val arr = IntArray(w * h)
        src?.getPixels(arr, 0, w, 0, 0, w, h)
        if (src != null && src !== originalBmp) src.recycle()
        mutableStateOf(arr)
    }

    val undoStack = remember { mutableStateListOf<Bitmap>() }
    val redoStack = remember { mutableStateListOf<Bitmap>() }

    var mode by remember { mutableStateOf(EraserMode.ERASE) }
    var previewBg by remember { mutableIntStateOf(initialBgColor) }
    var brushRadiusFrac by remember { mutableFloatStateOf(0.032f) }
    var feather by remember { mutableFloatStateOf(0.45f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var version by remember { mutableIntStateOf(0) }

    fun pushUndo() {
        val cur = workingBmp ?: return
        if (undoStack.size >= 12) undoStack.removeAt(0)
        undoStack.add(cur.copy(Bitmap.Config.ARGB_8888, true))
        redoStack.clear()
    }

    fun applyBrush(pos: Offset, isErase: Boolean) {
        val bmp = workingBmp ?: return
        if (boxSize.width <= 0 || boxSize.height <= 0) return
        val scale = min(boxSize.width.toFloat() / bmp.width, boxSize.height.toFloat() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val ox = (boxSize.width - dw) / 2f
        val oy = (boxSize.height - dh) / 2f
        // Account for zoom/pan transform
        val lx = (pos.x - boxSize.width / 2f - pan.x) / zoom + boxSize.width / 2f
        val ly = (pos.y - boxSize.height / 2f - pan.y) / zoom + boxSize.height / 2f
        val nx = ((lx - ox) / dw).coerceIn(0f, 1f)
        val ny = ((ly - oy) / dh).coerceIn(0f, 1f)

        val w = bmp.width; val h = bmp.height
        val rPx = max(6, (brushRadiusFrac * w).roundToInt()).coerceAtMost(180)
        val cx = (nx * w).roundToInt().coerceIn(0, w - 1)
        val cy = (ny * h).roundToInt().coerceIn(0, h - 1)
        val x0 = max(0, cx - rPx); val y0 = max(0, cy - rPx)
        val x1 = min(w - 1, cx + rPx); val y1 = min(h - 1, cy + rPx)
        val rw = x1 - x0 + 1; val rh = y1 - y0 + 1
        if (rw <= 0 || rh <= 0) return

        val patch = IntArray(rw * rh)
        bmp.getPixels(patch, 0, rw, x0, y0, rw, rh)
        val innerR = rPx * (1f - feather.coerceIn(0.05f, 0.9f))

        for (py in 0 until rh) {
            val gy = y0 + py
            val dy = (gy - cy).toFloat()
            val rowOff = gy * w
            for (px in 0 until rw) {
                val gx = x0 + px
                val dx = (gx - cx).toFloat()
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > rPx) continue
                val strength = if (dist <= innerR) 1f
                else (1f - (dist - innerR) / max(1f, rPx - innerR)).coerceIn(0f, 1f)
                val pIdx = py * rw + px
                val cur = patch[pIdx]
                val curA = (cur ushr 24) and 0xFF
                if (isErase) {
                    val nextA = (curA * (1f - strength)).roundToInt().coerceIn(0, 255)
                    patch[pIdx] = if (nextA < 3) 0 else (nextA shl 24) or (cur and 0x00FFFFFF)
                } else {
                    val origPx = origPixels[rowOff + gx]
                    val nextA = max(curA, (255f * strength).roundToInt().coerceIn(0, 255))
                    patch[pIdx] = (nextA shl 24) or (origPx and 0x00FFFFFF)
                }
            }
        }
        bmp.setPixels(patch, 0, rw, x0, y0, rw, rh)
        version++
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("Cutout Touch-Up", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (undoStack.isNotEmpty()) DayColors.CyanPrimary else DayColors.InkMuted) {
                val snap = undoStack.removeLastOrNull() ?: return@GlassIconButton
                workingBmp?.let { redoStack.add(it.copy(Bitmap.Config.ARGB_8888, true)) }
                workingBmp = snap
                version++
            }
            GlassIconButton(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (redoStack.isNotEmpty()) DayColors.CyanPrimary else DayColors.InkMuted) {
                val snap = redoStack.removeLastOrNull() ?: return@GlassIconButton
                workingBmp?.let { undoStack.add(it.copy(Bitmap.Config.ARGB_8888, true)) }
                workingBmp = snap
                version++
            }
            Spacer(Modifier.width(4.dp))
            CyanGradientButton(
                text = "Apply",
                icon = Icons.Rounded.Check,
                modifier = Modifier.height(42.dp),
                onClick = {
                    val out = workingBmp ?: return@CyanGradientButton
                    onSave(out, previewBg)
                }
            )
        }

        Spacer(Modifier.height(8.dp))

        // Checkerboard Cutout Canvas (reveals every halo & stuck ear/hair pocket clearly!)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, DayColors.GlassHairline, RoundedCornerShape(20.dp))
                .onSizeChanged { boxSize = it }
                .then(
                    if (mode == EraserMode.MOVE) {
                        Modifier.pointerInput(Unit) {
                            detectTransformGestures { _, panDelta, gestureZoom, _ ->
                                zoom = (zoom * gestureZoom).coerceIn(1f, 4.5f)
                                pan = if (zoom <= 1.02f) Offset.Zero else pan + panDelta
                            }
                        }
                    } else {
                        Modifier.pointerInput(mode, brushRadiusFrac, feather, zoom, pan) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    pushUndo()
                                    applyBrush(start, mode == EraserMode.ERASE)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    applyBrush(change.position, mode == EraserMode.ERASE)
                                }
                            )
                        }
                    }
                )
        ) {
            if (previewBg == AndroidColor.TRANSPARENT) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tile = 24f
                    val cols = (size.width / tile).toInt() + 1
                    val rows = (size.height / tile).toInt() + 1
                    for (r in 0..rows) {
                        for (c in 0..cols) {
                            drawRect(
                                color = if ((r + c) % 2 == 0) Color(0xFFF1F5F9) else Color(0xFFCBD5E1),
                                topLeft = Offset(c * tile, r * tile),
                                size = Size(tile, tile)
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().background(Color(previewBg)))
            }

            workingBmp?.let { bmp ->
                val img = remember(bmp, version) { bmp.asImageBitmap() }
                Image(
                    bitmap = img,
                    contentDescription = "Cutout",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Controls card
        GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Erase", mode == EraserMode.ERASE, Icons.Rounded.CleaningServices) { mode = EraserMode.ERASE }
                    GlassChip("Restore", mode == EraserMode.RESTORE, Icons.Rounded.Brush) { mode = EraserMode.RESTORE }
                    GlassChip("Zoom / Pan", mode == EraserMode.MOVE, Icons.Rounded.OpenWith) { mode = EraserMode.MOVE }
                    if (zoom > 1.05f) {
                        GlassChip("Reset Zoom", false) { zoom = 1f; pan = Offset.Zero }
                    }
                }
                if (mode != EraserMode.MOVE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Size", fontSize = 11.sp, modifier = Modifier.width(44.dp))
                        Slider(value = brushRadiusFrac, onValueChange = { brushRadiusFrac = it }, valueRange = 0.01f..0.09f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                        Text("Feather", fontSize = 11.sp, modifier = Modifier.width(50.dp))
                        Slider(value = feather, onValueChange = { feather = it }, valueRange = 0.1f..0.9f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    ERASER_BG_SWATCHES.forEach { (col, lbl) ->
                        val sel = previewBg == col
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { previewBg = col }) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (col == AndroidColor.TRANSPARENT) Color(0xFFE2E8F0) else Color(col))
                                    .border(if (sel) 3.dp else 1.dp, if (sel) DayColors.CyanPrimary else Color(0xFF94A3B8), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (col == AndroidColor.TRANSPARENT) Icon(Icons.Rounded.Close, null, tint = DayColors.InkMuted, modifier = Modifier.size(15.dp))
                            }
                            Text(lbl, fontSize = 10.sp, color = if (sel) DayColors.CyanPrimary else DayColors.InkMuted)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
