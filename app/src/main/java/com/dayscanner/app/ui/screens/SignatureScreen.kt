package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Path as AndroidPath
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.SignatureAsset
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private data class StrokeSegment(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@Composable
fun SignatureScreen(
    signatures: List<SignatureAsset>,
    attachMode: Boolean,
    targetPagePath: String? = null,
    onBack: () -> Unit,
    onSaveNew: (String, Bitmap, ((SignatureAsset) -> Unit)?) -> Unit,
    onApplyPlaced: (sigPath: String, centerX: Float, centerY: Float, widthFrac: Float, rotationDeg: Float) -> Unit,
    onDeleteExisting: (String) -> Unit
) {
    // Interactive placement state (when attachMode + a signature is chosen/drawn)
    var placingSigPath by remember { mutableStateOf<String?>(null) }

    val activePlacementPath = placingSigPath
    if (attachMode && activePlacementPath != null && targetPagePath != null) {
        SignaturePlacerView(
            pagePath = targetPagePath,
            sigPath = activePlacementPath,
            onBack = { placingSigPath = null },
            onApply = { cx, cy, wf, rot ->
                onApplyPlaced(activePlacementPath, cx, cy, wf, rot)
            }
        )
        return
    }

    val strokes = remember { mutableStateListOf<StrokeSegment>() }
    val activePoints = remember { mutableStateListOf<Offset>() }
    var inkColor by remember { mutableStateOf(Color(0xFF0F2C3D)) }
    var strokeWidth by remember { mutableFloatStateOf(9f) }
    var sigName by remember { mutableStateOf("") }
    var canvasSize by remember { mutableStateOf(IntSize(800, 400)) }

    val colors = listOf(
        Color(0xFF0F2C3D),
        Color(0xFF000000),
        Color(0xFF1D4ED8),
        Color(0xFF00899D)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (attachMode) "Sign Document" else "Signature Studio",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    if (attachMode) "Tap a saved signature or draw one, then drag it onto your page"
                    else "Draw & save reusable transparent e-signatures",
                    style = MaterialTheme.typography.labelMedium
                )
            }
            GlassIconButton(Icons.Rounded.Refresh, "Clear pad") {
                strokes.clear()
                activePoints.clear()
            }
        }

        if (signatures.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("Saved Signatures (tap to place)", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(signatures, key = { it.id }) { sig ->
                    val bmp = remember(sig.path) {
                        if (File(sig.path).exists()) BitmapFactory.decodeFile(sig.path) else null
                    }
                    GlassCard(
                        shape = RoundedCornerShape(16.dp),
                        strong = true,
                        contentPadding = PaddingValues(10.dp),
                        onClick = if (attachMode) ({ placingSigPath = sig.path }) else null,
                        modifier = Modifier.width(150.dp)
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = sig.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    sig.name,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete",
                                    tint = DayColors.InkMuted,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onDeleteExisting(sig.id) }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Ink picker
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Ink:", style = MaterialTheme.typography.labelLarge)
            colors.forEach { c ->
                val sel = c == inkColor
                Box(
                    modifier = Modifier
                        .size(if (sel) 30.dp else 24.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(if (sel) 3.dp else 1.dp, if (sel) DayColors.CyanBright else Color.White, CircleShape)
                        .clickable { inkColor = c }
                )
            }
            Spacer(Modifier.weight(1f))
            listOf(6f to "Thin", 10f to "Med", 15f to "Bold").forEach { (w, lbl) ->
                Text(
                    lbl,
                    fontSize = 12.sp,
                    fontWeight = if (strokeWidth == w) FontWeight.Bold else FontWeight.Normal,
                    color = if (strokeWidth == w) DayColors.CyanPrimary else DayColors.InkMuted,
                    modifier = Modifier.clickable { strokeWidth = w }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Drawing canvas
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
                    .background(Color.White)
                    .border(1.dp, Color(0xFFD5E9EE), RoundedCornerShape(16.dp))
                    .onSizeChanged { canvasSize = it }
            ) {
                if (strokes.isEmpty() && activePoints.isEmpty()) {
                    Text(
                        "Sign smoothly here…",
                        color = Color(0xFFB5CBD3),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(inkColor, strokeWidth) {
                            detectDragGestures(
                                onDragStart = { p ->
                                    activePoints.clear()
                                    activePoints.add(p)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    activePoints.add(change.position)
                                },
                                onDragEnd = {
                                    if (activePoints.isNotEmpty()) {
                                        strokes.add(
                                            StrokeSegment(activePoints.toList(), inkColor, strokeWidth)
                                        )
                                        activePoints.clear()
                                    }
                                },
                                onDragCancel = { activePoints.clear() }
                            )
                        }
                ) {
                    fun drawSeg(pts: List<Offset>, color: Color, width: Float) {
                        if (pts.size < 2) {
                            pts.firstOrNull()?.let { drawCircle(color, width / 2f, it) }
                            return
                        }
                        val p = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) {
                                lineTo(pts[i].x, pts[i].y)
                            }
                        }
                        drawPath(
                            p,
                            color = color,
                            style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    strokes.forEach { drawSeg(it.points, it.color, it.width) }
                    if (activePoints.isNotEmpty()) {
                        drawSeg(activePoints, inkColor, strokeWidth)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = sigName,
            onValueChange = { sigName = it },
            label = { Text("Signature label (optional)") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))

        CyanGradientButton(
            text = if (attachMode) "Next: Position on Page" else "Save Signature",
            icon = Icons.Rounded.Check,
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val bmp = renderSignatureBitmap(
                    strokes,
                    canvasSize.width.coerceAtLeast(300),
                    canvasSize.height.coerceAtLeast(200)
                )
                onSaveNew(
                    sigName.trim(),
                    bmp,
                    if (attachMode) ({ saved -> placingSigPath = saved.path }) else null
                )
                strokes.clear()
            }
        )
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * Interactive WYSIWYG signature placer directly on top of the actual document page:
 *  - Drag signature anywhere with your finger
 *  - Drag bottom-right cyan handle to resize (12%–85% width)
 *  - Rotate slider (-45°..+45°) + Reset 0°
 */
@Composable
private fun SignaturePlacerView(
    pagePath: String,
    sigPath: String,
    onBack: () -> Unit,
    onApply: (centerX: Float, centerY: Float, widthFrac: Float, rotationDeg: Float) -> Unit
) {
    val pageBmp = remember(pagePath) { ImageProcessor.decodeSampled(pagePath, 1600) }
    val sigBmp = remember(sigPath) { ImageProcessor.decodeSampled(sigPath, 900) }

    var centerX by remember { mutableFloatStateOf(0.70f) }
    var centerY by remember { mutableFloatStateOf(0.82f) }
    var widthFrac by remember { mutableFloatStateOf(0.32f) }
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    var sheetPx by remember { mutableStateOf(IntSize.Zero) }

    val pageAspect = if (pageBmp != null && pageBmp.height > 0) {
        pageBmp.width.toFloat() / pageBmp.height.toFloat()
    } else 0.707f

    val sigAspect = if (sigBmp != null && sigBmp.width > 0) {
        sigBmp.height.toFloat() / max(1, sigBmp.width)
    } else 0.38f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Pick different signature", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Place Signature", style = MaterialTheme.typography.titleLarge)
                Text("Drag to move · corner handle to resize", style = MaterialTheme.typography.labelMedium, color = DayColors.InkMuted)
            }
            CyanGradientButton(
                text = "Apply",
                icon = Icons.Rounded.Check,
                modifier = Modifier.height(42.dp),
                onClick = { onApply(centerX, centerY, widthFrac, rotationDeg) }
            )
        }

        Spacer(Modifier.height(10.dp))

        // Live WYSIWYG page canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (pageBmp != null && sigBmp != null) {
                val density = LocalDensity.current
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.98f)
                        .aspectRatio(pageAspect)
                        .shadow(14.dp, RoundedCornerShape(8.dp), ambientColor = Color(0x33083344))
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White)
                        .onSizeChanged { sheetPx = it }
                ) {
                    Image(
                        bitmap = pageBmp.asImageBitmap(),
                        contentDescription = "Document page",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (sheetPx.width > 0 && sheetPx.height > 0) {
                        val sw = sheetPx.width.toFloat()
                        val sh = sheetPx.height.toFloat()
                        val sigWpx = (widthFrac * sw).coerceIn(48f, sw * 0.92f)
                        val sigHpx = (sigWpx * sigAspect).coerceAtLeast(24f)
                        val leftPx = centerX * sw - sigWpx / 2f
                        val topPx = centerY * sh - sigHpx / 2f
                        val sigWdp = with(density) { sigWpx.toDp() }
                        val sigHdp = with(density) { sigHpx.toDp() }

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                                .size(width = sigWdp, height = sigHdp)
                                .graphicsLayer { rotationZ = rotationDeg }
                                .border(2.dp, DayColors.CyanPrimary, RoundedCornerShape(6.dp))
                                .background(DayColors.CyanPrimary.copy(alpha = 0.06f), RoundedCornerShape(6.dp))
                                .pointerInput(sw, sh) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        centerX = (centerX + drag.x / sw).coerceIn(0.05f, 0.95f)
                                        centerY = (centerY + drag.y / sh).coerceIn(0.04f, 0.96f)
                                    }
                                }
                        ) {
                            Image(
                                bitmap = sigBmp.asImageBitmap(),
                                contentDescription = "Signature preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Bottom-right cyan drag handle to resize freely
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .offset(x = 12.dp, y = 12.dp)
                                    .size(26.dp)
                                    .shadow(4.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(DayColors.CyanPrimary)
                                    .border(1.5.dp, Color.White, CircleShape)
                                    .pointerInput(sw) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            widthFrac = (widthFrac + drag.x / sw).coerceIn(0.12f, 0.85f)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.OpenInFull, "Resize signature", tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Fine controls for size & tilt
        GlassCard(
            shape = RoundedCornerShape(20.dp),
            strong = true,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Size ${(widthFrac * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(82.dp))
                    Slider(
                        value = widthFrac,
                        onValueChange = { widthFrac = it },
                        valueRange = 0.12f..0.85f,
                        colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tilt ${rotationDeg.roundToInt()}°", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(82.dp))
                    Slider(
                        value = rotationDeg,
                        onValueChange = { rotationDeg = it },
                        valueRange = -45f..45f,
                        colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary, activeTrackColor = DayColors.CyanBright),
                        modifier = Modifier.weight(1f)
                    )
                    GlassChip("0°", selected = rotationDeg == 0f, icon = Icons.Rounded.RotateRight) {
                        rotationDeg = 0f
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

private fun renderSignatureBitmap(strokes: List<StrokeSegment>, w: Int, h: Int): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    strokes.forEach { seg ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = seg.color.toArgb()
            strokeWidth = seg.width * 1.15f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = AndroidPath()
        seg.points.forEachIndexed { i, pt ->
            if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        canvas.drawPath(path, paint)
    }
    var minX = w; var minY = h; var maxX = 0; var maxY = 0
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 10) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
    }
    return if (maxX > minX && maxY > minY) {
        val pad = 16
        val x0 = (minX - pad).coerceAtLeast(0)
        val y0 = (minY - pad).coerceAtLeast(0)
        val x1 = (maxX + pad).coerceAtMost(w - 1)
        val y1 = (maxY + pad).coerceAtMost(h - 1)
        Bitmap.createBitmap(bmp, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    } else bmp
}
