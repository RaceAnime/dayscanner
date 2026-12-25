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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.SignatureAsset
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import java.io.File

private data class StrokeSegment(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@Composable
fun SignatureScreen(
    signatures: List<SignatureAsset>,
    attachMode: Boolean,
    onBack: () -> Unit,
    onSaveNew: (String, Bitmap) -> Unit,
    onUseExisting: (SignatureAsset) -> Unit,
    onDeleteExisting: (String) -> Unit
) {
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
                Text("Draw & save reusable transparent e-signatures", style = MaterialTheme.typography.labelMedium)
            }
            GlassIconButton(Icons.Rounded.Refresh, "Clear pad") {
                strokes.clear()
                activePoints.clear()
            }
        }

        if (signatures.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("Saved Signatures", style = MaterialTheme.typography.labelLarge)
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
                        onClick = if (attachMode) ({ onUseExisting(sig) }) else null,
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
            text = if (attachMode) "Save & Stamp on Page" else "Save Signature",
            icon = Icons.Rounded.Check,
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val bmp = renderSignatureBitmap(strokes, canvasSize.width.coerceAtLeast(300), canvasSize.height.coerceAtLeast(200))
                onSaveNew(sigName.trim(), bmp)
                strokes.clear()
            }
        )
        Spacer(Modifier.height(16.dp))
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
    // Tightly crop transparent padding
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
