package com.dayscanner.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.ScanPage
import com.dayscanner.app.data.SignatureAsset
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.engine.ImageUpscaler
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class AnnotateTool(val label: String, val icon: ImageVector) {
    PEN("Pen", Icons.Rounded.Edit),
    HIGHLIGHT("Highlight", Icons.Rounded.Highlight),
    SMUDGE("Smudge", Icons.Rounded.BlurOn),
    TEXT("Text", Icons.Rounded.TextFields),
    WHITEOUT("Whiteout", Icons.Rounded.CleaningServices),
    ERASER("Eraser", Icons.Rounded.Close),
    SHAPE("Shapes", Icons.Rounded.Category),
    SIGN("Sign", Icons.Rounded.Draw),
    FILTERS("Adjust", Icons.Rounded.Tune),
    UPSCALE("Upscale", Icons.Rounded.HighQuality)
}

private enum class RedactMode(val label: String) {
    BLUR("Blur"),
    PIXELATE("Pixelate"),
    SMUDGE("Smudge")
}

private enum class ShapeKind(val label: String) {
    RECT("Rect"),
    CIRCLE("Circle"),
    ARROW("Arrow"),
    LINE("Line"),
    CHECK("✓"),
    CROSS("✗")
}

private data class AnnotStroke(
    val points: List<Pair<Float, Float>>, // normalized 0..1 relative to image rect
    val colorArgb: Int,
    val widthFrac: Float,                 // fraction of image width
    val opacity: Float,
    val isHighlighter: Boolean = false,
    val isWhiteout: Boolean = false
)

private data class AnnotShape(
    val kind: ShapeKind,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val colorArgb: Int,
    val widthFrac: Float
)

private data class AnnotText(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val x: Float,
    val y: Float,
    val sizeFrac: Float = 0.042f,
    val colorArgb: Int = AndroidColor.BLACK,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: Int = 0, // 0=L, 1=C, 2=R
    val fillBg: Boolean = false
)

private data class AnnotStamp(
    val path: String,
    val cx: Float,
    val cy: Float,
    val widthFrac: Float = 0.30f
)

private data class AnnotSnapshot(
    val strokes: List<AnnotStroke>,
    val shapes: List<AnnotShape>,
    val texts: List<AnnotText>,
    val stamps: List<AnnotStamp>,
    val baseBitmap: Bitmap?
)

private val ANNOT_COLORS = listOf(
    AndroidColor.BLACK,
    AndroidColor.parseColor("#DC2626"),
    AndroidColor.parseColor("#2563EB"),
    AndroidColor.parseColor("#059669"),
    AndroidColor.parseColor("#D97706"),
    AndroidColor.parseColor("#7C3AED"),
    AndroidColor.parseColor("#00899D"),
    AndroidColor.WHITE
)

private val HIGHLIGHT_COLORS = listOf(
    AndroidColor.parseColor("#FDE047"),
    AndroidColor.parseColor("#86EFAC"),
    AndroidColor.parseColor("#7DD3FC"),
    AndroidColor.parseColor("#FDA4AF"),
    AndroidColor.parseColor("#C4B5FD")
)

/**
 * Full-Featured Offline PDF Page Studio & Annotator:
 *  - Smudge / Blur / Pixelate freehand brush (adjustable size & strength)
 *  - Pen / Freehand Draw / Highlighter (color, width, opacity, straight-line snap)
 *  - Editable Text Boxes (tap to place, drag to move, font size, bold/italic, align, fill BG)
 *  - Whiteout cover brush & Stroke Eraser
 *  - Shapes & Stamps (Rect, Circle, Arrow, Line, ✓, ✗, Saved Signatures)
 *  - Page Transform & Filters (Rotate 90°, Flip H/V, Auto-Contrast, Gray, B&W, Bright/Contrast/Sharp)
 *  - Offline 2x / 4x Bicubic Upscaler with Restore/Sharpen & Before/After compare
 *  - Full Undo / Redo stack across ALL operations, baked at FULL native resolution on Save!
 */
@Composable
fun PdfAnnotatorScreen(
    page: ScanPage,
    signatures: List<SignatureAsset>,
    onBack: () -> Unit,
    onCommitBitmap: (Bitmap) -> Unit
) {
    val scope = rememberCoroutineScope()

    var baseBitmap by remember(page.processedPath) {
        mutableStateOf(ImageProcessor.decodeSampled(page.processedPath, 2400))
    }
    var upscaling by remember { mutableStateOf(false) }
    var upscaleProgress by remember { mutableFloatStateOf(0f) }
    var upscaleScale by remember { mutableIntStateOf(2) }
    var upscaleSharpen by remember { mutableStateOf(true) }
    var compareBefore by remember { mutableStateOf(false) }
    var beforeUpscaleBmp by remember { mutableStateOf<Bitmap?>(null) }

    val strokes = remember { mutableStateListOf<AnnotStroke>() }
    val shapes = remember { mutableStateListOf<AnnotShape>() }
    val texts = remember { mutableStateListOf<AnnotText>() }
    val stamps = remember { mutableStateListOf<AnnotStamp>() }

    val undoStack = remember { mutableStateListOf<AnnotSnapshot>() }
    val redoStack = remember { mutableStateListOf<AnnotSnapshot>() }

    var tool by remember { mutableStateOf(AnnotateTool.PEN) }
    var redactMode by remember { mutableStateOf(RedactMode.BLUR) }
    var shapeKind by remember { mutableStateOf(ShapeKind.RECT) }
    var activeColor by remember { mutableIntStateOf(AndroidColor.BLACK) }
    var activeHighlight by remember { mutableIntStateOf(HIGHLIGHT_COLORS.first()) }
    var brushSize by remember { mutableFloatStateOf(0.012f) }   // fraction of image width
    var brushOpacity by remember { mutableFloatStateOf(1f) }
    var redactStrength by remember { mutableFloatStateOf(0.65f) }
    var straightLineSnap by remember { mutableStateOf(false) }

    // Text editor modal state
    var editingText by remember { mutableStateOf<AnnotText?>(null) }
    var showTextDialog by remember { mutableStateOf(false) }
    var draggingTextId by remember { mutableStateOf<String?>(null) }
    var textSizeSlider by remember { mutableFloatStateOf(0.042f) }

    // Active drag gesture state (normalized 0..1)
    var livePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var liveShapeStart by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var liveShapeEnd by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var lastSmudgePt by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    // Image adjustments state (non-destructive preview on button tap)
    var adjBright by remember { mutableFloatStateOf(0f) }
    var adjContrast by remember { mutableFloatStateOf(1f) }
    var adjSharp by remember { mutableFloatStateOf(0f) }

    // Rendered layout box for mapping finger pixels <-> normalized image coordinates
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var renderVersion by remember { mutableIntStateOf(0) }

    fun pushUndo(snapshotBase: Bitmap? = null) {
        if (undoStack.size >= 18) undoStack.removeAt(0)
        undoStack.add(
            AnnotSnapshot(
                strokes = strokes.toList(),
                shapes = shapes.toList(),
                texts = texts.toList(),
                stamps = stamps.toList(),
                baseBitmap = snapshotBase
            )
        )
        redoStack.clear()
    }

    fun doUndo() {
        val snap = undoStack.removeLastOrNull() ?: return
        redoStack.add(
            AnnotSnapshot(
                strokes = strokes.toList(),
                shapes = shapes.toList(),
                texts = texts.toList(),
                stamps = stamps.toList(),
                baseBitmap = if (snap.baseBitmap != null) baseBitmap?.copy(Bitmap.Config.ARGB_8888, true) else null
            )
        )
        strokes.clear(); strokes.addAll(snap.strokes)
        shapes.clear(); shapes.addAll(snap.shapes)
        texts.clear(); texts.addAll(snap.texts)
        stamps.clear(); stamps.addAll(snap.stamps)
        if (snap.baseBitmap != null) {
            baseBitmap = snap.baseBitmap
            renderVersion++
        }
    }

    fun doRedo() {
        val snap = redoStack.removeLastOrNull() ?: return
        undoStack.add(
            AnnotSnapshot(
                strokes = strokes.toList(),
                shapes = shapes.toList(),
                texts = texts.toList(),
                stamps = stamps.toList(),
                baseBitmap = if (snap.baseBitmap != null) baseBitmap?.copy(Bitmap.Config.ARGB_8888, true) else null
            )
        )
        strokes.clear(); strokes.addAll(snap.strokes)
        shapes.clear(); shapes.addAll(snap.shapes)
        texts.clear(); texts.addAll(snap.texts)
        stamps.clear(); stamps.addAll(snap.stamps)
        if (snap.baseBitmap != null) {
            baseBitmap = snap.baseBitmap
            renderVersion++
        }
    }

    fun imageDisplayRect(bmp: Bitmap): RectF {
        if (boxSize.width <= 0 || boxSize.height <= 0) return RectF(0f, 0f, 1f, 1f)
        val scale = min(boxSize.width.toFloat() / bmp.width, boxSize.height.toFloat() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val ox = (boxSize.width - dw) / 2f
        val oy = (boxSize.height - dh) / 2f
        return RectF(ox, oy, ox + dw, oy + dh)
    }

    fun toNorm(off: Offset, rect: RectF): Pair<Float, Float> =
        ((off.x - rect.left) / rect.width()).coerceIn(0f, 1f) to
            ((off.y - rect.top) / rect.height()).coerceIn(0f, 1f)

    fun applyRedactBrush(bmp: Bitmap, nx: Float, ny: Float, prev: Pair<Float, Float>?) {
        val mutable = if (bmp.isMutable) bmp else bmp.copy(Bitmap.Config.ARGB_8888, true)
        val w = mutable.width; val h = mutable.height
        val radius = max(10, (brushSize * 2.2f * w).roundToInt()).coerceAtMost(140)
        val cx = (nx * w).roundToInt().coerceIn(0, w - 1)
        val cy = (ny * h).roundToInt().coerceIn(0, h - 1)
        val x0 = max(0, cx - radius); val y0 = max(0, cy - radius)
        val x1 = min(w - 1, cx + radius); val y1 = min(h - 1, cy + radius)
        val rw = x1 - x0 + 1; val rh = y1 - y0 + 1
        if (rw <= 2 || rh <= 2) return

        val patch = IntArray(rw * rh)
        mutable.getPixels(patch, 0, rw, x0, y0, rw, rh)
        val rSq = (radius * radius).toFloat()

        when (redactMode) {
            RedactMode.PIXELATE -> {
                val block = max(4, (radius * 0.22f + redactStrength * 14f).roundToInt())
                var by = 0
                while (by < rh) {
                    var bx = 0
                    while (bx < rw) {
                        val bEndY = min(rh, by + block)
                        val bEndX = min(rw, bx + block)
                        var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                        for (py in by until bEndY) {
                            for (px in bx until bEndX) {
                                val c = patch[py * rw + px]
                                sr += (c shr 16) and 0xFF
                                sg += (c shr 8) and 0xFF
                                sb += c and 0xFF
                                cnt++
                            }
                        }
                        val avg = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                        for (py in by until bEndY) {
                            for (px in bx until bEndX) {
                                val dx = (x0 + px - cx).toFloat(); val dy = (y0 + py - cy).toFloat()
                                if (dx * dx + dy * dy <= rSq) patch[py * rw + px] = avg
                            }
                        }
                        bx += block
                    }
                    by += block
                }
            }
            RedactMode.BLUR -> {
                val step = max(2, (2 + redactStrength * 5f).roundToInt())
                val copy = patch.copyOf()
                for (py in 0 until rh) {
                    for (px in 0 until rw) {
                        val dx = (x0 + px - cx).toFloat(); val dy = (y0 + py - cy).toFloat()
                        if (dx * dx + dy * dy > rSq) continue
                        var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                        var ky = -step
                        while (ky <= step) {
                            val sy = (py + ky).coerceIn(0, rh - 1)
                            var kx = -step
                            while (kx <= step) {
                                val sx = (px + kx).coerceIn(0, rw - 1)
                                val c = copy[sy * rw + sx]
                                sr += (c shr 16) and 0xFF
                                sg += (c shr 8) and 0xFF
                                sb += c and 0xFF
                                cnt++
                                kx += max(1, step / 2)
                            }
                            ky += max(1, step / 2)
                        }
                        patch[py * rw + px] = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                    }
                }
            }
            RedactMode.SMUDGE -> {
                val ddx = if (prev != null) ((nx - prev.first) * w * 0.7f * redactStrength).roundToInt() else 0
                val ddy = if (prev != null) ((ny - prev.second) * h * 0.7f * redactStrength).roundToInt() else 0
                val copy = patch.copyOf()
                for (py in 0 until rh) {
                    for (px in 0 until rw) {
                        val dx = (x0 + px - cx).toFloat(); val dy = (y0 + py - cy).toFloat()
                        val d2 = dx * dx + dy * dy
                        if (d2 > rSq) continue
                        val falloff = (1f - d2 / rSq) * (0.45f + redactStrength * 0.45f)
                        val sx = (px - ddx).coerceIn(0, rw - 1)
                        val sy = (py - ddy).coerceIn(0, rh - 1)
                        val cur = copy[py * rw + px]
                        val srcC = copy[sy * rw + sx]
                        val r = (((cur shr 16) and 0xFF) * (1f - falloff) + ((srcC shr 16) and 0xFF) * falloff).roundToInt()
                        val g = (((cur shr 8) and 0xFF) * (1f - falloff) + ((srcC shr 8) and 0xFF) * falloff).roundToInt()
                        val b = ((cur and 0xFF) * (1f - falloff) + (srcC and 0xFF) * falloff).roundToInt()
                        patch[py * rw + px] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        mutable.setPixels(patch, 0, rw, x0, y0, rw, rh)
        baseBitmap = mutable
        renderVersion++
    }

    fun transformBase(fn: (Bitmap) -> Bitmap) {
        val cur = baseBitmap ?: return
        pushUndo(cur.copy(Bitmap.Config.ARGB_8888, true))
        val next = fn(cur)
        baseBitmap = next
        renderVersion++
    }

    fun bakeFinalBitmap(): Bitmap? {
        val base = baseBitmap ?: return null
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = AndroidCanvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()

        // 1. Strokes (pen, highlighter, whiteout)
        strokes.forEach { st ->
            if (st.points.isEmpty()) return@forEach
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (st.widthFrac * w).coerceAtLeast(2f)
                color = st.colorArgb
                alpha = (st.opacity * 255).roundToInt().coerceIn(10, 255)
                if (st.isHighlighter) xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
            }
            val path = AndroidPath()
            path.moveTo(st.points.first().first * w, st.points.first().second * h)
            for (i in 1 until st.points.size) {
                val pt = st.points[i]
                path.lineTo(pt.first * w, pt.second * h)
            }
            if (st.points.size == 1) path.lineTo(st.points.first().first * w + 0.5f, st.points.first().second * h + 0.5f)
            canvas.drawPath(path, p)
        }

        // 2. Shapes
        shapes.forEach { sh ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = (sh.widthFrac * w).coerceAtLeast(2f)
                color = sh.colorArgb
            }
            val x1 = sh.x1 * w; val y1 = sh.y1 * h
            val x2 = sh.x2 * w; val y2 = sh.y2 * h
            when (sh.kind) {
                ShapeKind.RECT -> canvas.drawRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), p)
                ShapeKind.CIRCLE -> canvas.drawOval(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2), p)
                ShapeKind.LINE -> canvas.drawLine(x1, y1, x2, y2, p)
                ShapeKind.ARROW -> {
                    canvas.drawLine(x1, y1, x2, y2, p)
                    val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                    val head = max(18f, hypot(x2 - x1, y2 - y1) * 0.2f).coerceAtMost(70f)
                    val a1 = angle + Math.toRadians(150.0)
                    val a2 = angle - Math.toRadians(150.0)
                    canvas.drawLine(x2, y2, x2 + (head * cos(a1)).toFloat(), y2 + (head * sin(a1)).toFloat(), p)
                    canvas.drawLine(x2, y2, x2 + (head * cos(a2)).toFloat(), y2 + (head * sin(a2)).toFloat(), p)
                }
                ShapeKind.CHECK -> {
                    val l = min(x1, x2); val t = min(y1, y2)
                    val bw = max(18f, abs(x2 - x1)); val bh = max(18f, abs(y2 - y1))
                    val path = AndroidPath().apply {
                        moveTo(l + bw * 0.12f, t + bh * 0.55f)
                        lineTo(l + bw * 0.42f, t + bh * 0.85f)
                        lineTo(l + bw * 0.90f, t + bh * 0.18f)
                    }
                    canvas.drawPath(path, p)
                }
                ShapeKind.CROSS -> {
                    canvas.drawLine(x1, y1, x2, y2, p)
                    canvas.drawLine(x2, y1, x1, y2, p)
                }
            }
        }

        // 3. Signature stamps
        stamps.forEach { st ->
            if (!File(st.path).exists()) return@forEach
            val sig = BitmapFactory.decodeFile(st.path) ?: return@forEach
            val sw = (st.widthFrac * w).roundToInt().coerceAtLeast(32)
            val sh = (sw * (sig.height.toFloat() / sig.width.coerceAtLeast(1))).roundToInt().coerceAtLeast(16)
            val left = st.cx * w - sw / 2f
            val top = st.cy * h - sh / 2f
            canvas.drawBitmap(sig, null, RectF(left, top, left + sw, top + sh), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            sig.recycle()
        }

        // 4. Text boxes
        texts.forEach { tx ->
            val styleBits = (if (tx.bold) Typeface.BOLD else 0) or (if (tx.italic) Typeface.ITALIC else 0)
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = tx.colorArgb
                textSize = (tx.sizeFrac * w).coerceAtLeast(14f)
                typeface = Typeface.create(Typeface.DEFAULT, styleBits)
                textAlign = when (tx.align) {
                    1 -> Paint.Align.CENTER
                    2 -> Paint.Align.RIGHT
                    else -> Paint.Align.LEFT
                }
            }
            val lines = tx.text.split("\n")
            val lh = tp.fontSpacing
            val px = tx.x * w
            val py = tx.y * h
            if (tx.fillBg) {
                val maxW = lines.maxOfOrNull { tp.measureText(it) } ?: 0f
                val bgLeft = when (tx.align) {
                    1 -> px - maxW / 2f - 10f
                    2 -> px - maxW - 10f
                    else -> px - 10f
                }
                val bgPaint = Paint().apply { color = if (tx.colorArgb == AndroidColor.WHITE) AndroidColor.BLACK else AndroidColor.WHITE }
                canvas.drawRoundRect(RectF(bgLeft, py - tp.textSize - 6f, bgLeft + maxW + 20f, py + (lines.size - 1) * lh + 10f), 8f, 8f, bgPaint)
            }
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, px, py + idx * lh, tp)
            }
        }
        return out
    }

    val activeBmp = if (compareBefore && beforeUpscaleBmp != null) beforeUpscaleBmp else baseBitmap

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        // Header bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("PDF Studio", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (undoStack.isNotEmpty()) DayColors.CyanPrimary else DayColors.InkMuted) {
                if (undoStack.isNotEmpty()) doUndo()
            }
            GlassIconButton(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (redoStack.isNotEmpty()) DayColors.CyanPrimary else DayColors.InkMuted) {
                if (redoStack.isNotEmpty()) doRedo()
            }
            Spacer(Modifier.width(4.dp))
            CyanGradientButton(
                text = "Save",
                icon = Icons.Rounded.Check,
                modifier = Modifier.height(44.dp),
                onClick = {
                    val baked = bakeFinalBitmap()
                    if (baked != null) onCommitBitmap(baked)
                }
            )
        }

        if (upscaling) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { upscaleProgress }, color = DayColors.CyanPrimary, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)))
        }

        Spacer(Modifier.height(8.dp))

        // Main Interactive Canvas
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            contentPadding = PaddingValues(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0E242C))
                    .onSizeChanged { boxSize = it }
                    .pointerInput(tool, redactMode, shapeKind, activeColor, activeHighlight, brushSize, brushOpacity, redactStrength, straightLineSnap, renderVersion) {
                        detectTapGestures { pos ->
                            val bmp = baseBitmap ?: return@detectTapGestures
                            val rect = imageDisplayRect(bmp)
                            if (!rect.contains(pos.x, pos.y)) return@detectTapGestures
                            val (nx, ny) = toNorm(pos, rect)
                            when (tool) {
                                AnnotateTool.TEXT -> {
                                    val hit = texts.lastOrNull { abs(it.x - nx) < 0.14f && abs(it.y - ny) < 0.08f }
                                    editingText = hit ?: AnnotText(text = "", x = nx, y = ny, sizeFrac = textSizeSlider, colorArgb = activeColor)
                                    showTextDialog = true
                                }
                                AnnotateTool.ERASER -> {
                                    val sIdx = strokes.indexOfLast { st -> st.points.any { hypot(it.first - nx, it.second - ny) < 0.055f } }
                                    val shIdx = shapes.indexOfLast { sh -> nx in (min(sh.x1, sh.x2) - 0.04f)..(max(sh.x1, sh.x2) + 0.04f) && ny in (min(sh.y1, sh.y2) - 0.04f)..(max(sh.y1, sh.y2) + 0.04f) }
                                    val tIdx = texts.indexOfLast { abs(it.x - nx) < 0.12f && abs(it.y - ny) < 0.07f }
                                    when {
                                        sIdx >= 0 -> { pushUndo(); strokes.removeAt(sIdx) }
                                        shIdx >= 0 -> { pushUndo(); shapes.removeAt(shIdx) }
                                        tIdx >= 0 -> { pushUndo(); texts.removeAt(tIdx) }
                                    }
                                }
                                AnnotateTool.SMUDGE -> {
                                    pushUndo(bmp.copy(Bitmap.Config.ARGB_8888, true))
                                    applyRedactBrush(bmp, nx, ny, null)
                                }
                                else -> {}
                            }
                        }
                    }
                    .pointerInput(tool, redactMode, shapeKind, activeColor, activeHighlight, brushSize, brushOpacity, redactStrength, straightLineSnap) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val bmp = baseBitmap ?: return@detectDragGestures
                                val rect = imageDisplayRect(bmp)
                                val pt = toNorm(start, rect)
                                when (tool) {
                                    AnnotateTool.PEN, AnnotateTool.HIGHLIGHT, AnnotateTool.WHITEOUT -> livePoints = listOf(pt)
                                    AnnotateTool.SHAPE -> { liveShapeStart = pt; liveShapeEnd = pt }
                                    AnnotateTool.SMUDGE -> {
                                        pushUndo(bmp.copy(Bitmap.Config.ARGB_8888, true))
                                        lastSmudgePt = pt
                                        applyRedactBrush(bmp, pt.first, pt.second, null)
                                    }
                                    AnnotateTool.TEXT -> {
                                        val hit = texts.lastOrNull { abs(it.x - pt.first) < 0.14f && abs(it.y - pt.second) < 0.08f }
                                        if (hit != null) {
                                            pushUndo()
                                            draggingTextId = hit.id
                                        }
                                    }
                                    else -> {}
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val bmp = baseBitmap ?: return@detectDragGestures
                                val rect = imageDisplayRect(bmp)
                                val pt = toNorm(change.position, rect)
                                when (tool) {
                                    AnnotateTool.PEN, AnnotateTool.HIGHLIGHT, AnnotateTool.WHITEOUT -> {
                                        livePoints = if (straightLineSnap && livePoints.isNotEmpty()) {
                                            listOf(livePoints.first(), pt)
                                        } else {
                                            livePoints + pt
                                        }
                                    }
                                    AnnotateTool.SHAPE -> liveShapeEnd = pt
                                    AnnotateTool.SMUDGE -> {
                                        applyRedactBrush(bmp, pt.first, pt.second, lastSmudgePt)
                                        lastSmudgePt = pt
                                    }
                                    AnnotateTool.TEXT -> {
                                        val id = draggingTextId ?: return@detectDragGestures
                                        val idx = texts.indexOfFirst { it.id == id }
                                        if (idx >= 0) texts[idx] = texts[idx].copy(x = pt.first, y = pt.second)
                                    }
                                    AnnotateTool.ERASER -> {
                                        val sIdx = strokes.indexOfLast { st -> st.points.any { hypot(it.first - pt.first, it.second - pt.second) < 0.055f } }
                                        if (sIdx >= 0) { pushUndo(); strokes.removeAt(sIdx) }
                                    }
                                    else -> {}
                                }
                            },
                            onDragEnd = {
                                when (tool) {
                                    AnnotateTool.PEN -> if (livePoints.isNotEmpty()) {
                                        pushUndo()
                                        strokes.add(AnnotStroke(livePoints, activeColor, brushSize, brushOpacity))
                                    }
                                    AnnotateTool.HIGHLIGHT -> if (livePoints.isNotEmpty()) {
                                        pushUndo()
                                        strokes.add(AnnotStroke(livePoints, activeHighlight, brushSize * 2.8f, 0.42f, isHighlighter = true))
                                    }
                                    AnnotateTool.WHITEOUT -> if (livePoints.isNotEmpty()) {
                                        pushUndo()
                                        strokes.add(AnnotStroke(livePoints, AndroidColor.WHITE, brushSize * 2.6f, 1f, isWhiteout = true))
                                    }
                                    AnnotateTool.SHAPE -> {
                                        val s = liveShapeStart; val e = liveShapeEnd
                                        if (s != null && e != null) {
                                            pushUndo()
                                            shapes.add(AnnotShape(shapeKind, s.first, s.second, e.first, e.second, activeColor, brushSize))
                                        }
                                    }
                                    else -> {}
                                }
                                livePoints = emptyList()
                                liveShapeStart = null
                                liveShapeEnd = null
                                lastSmudgePt = null
                                draggingTextId = null
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (activeBmp != null) {
                    val img = remember(activeBmp, renderVersion) { activeBmp.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = "PDF page",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    val rect = imageDisplayRect(activeBmp)
                    // Live vector overlay preview
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        fun drawStrokeItem(st: AnnotStroke) {
                            if (st.points.isEmpty()) return
                            val path = Path().apply {
                                moveTo(rect.left + st.points.first().first * rect.width(), rect.top + st.points.first().second * rect.height())
                                for (i in 1 until st.points.size) {
                                    lineTo(rect.left + st.points[i].first * rect.width(), rect.top + st.points[i].second * rect.height())
                                }
                            }
                            drawPath(
                                path = path,
                                color = Color(st.colorArgb).copy(alpha = st.opacity),
                                style = Stroke(width = (st.widthFrac * rect.width()).coerceAtLeast(2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                        strokes.forEach(::drawStrokeItem)
                        if (livePoints.isNotEmpty()) {
                            val isHi = tool == AnnotateTool.HIGHLIGHT
                            val isWh = tool == AnnotateTool.WHITEOUT
                            drawStrokeItem(
                                AnnotStroke(
                                    livePoints,
                                    colorArgb = if (isWh) AndroidColor.WHITE else if (isHi) activeHighlight else activeColor,
                                    widthFrac = if (isHi) brushSize * 2.8f else if (isWh) brushSize * 2.6f else brushSize,
                                    opacity = if (isHi) 0.42f else if (isWh) 1f else brushOpacity,
                                    isHighlighter = isHi,
                                    isWhiteout = isWh
                                )
                            )
                        }
                        fun drawShapeItem(sh: AnnotShape) {
                            val x1 = rect.left + sh.x1 * rect.width()
                            val y1 = rect.top + sh.y1 * rect.height()
                            val x2 = rect.left + sh.x2 * rect.width()
                            val y2 = rect.top + sh.y2 * rect.height()
                            val col = Color(sh.colorArgb)
                            val sw = (sh.widthFrac * rect.width()).coerceAtLeast(2f)
                            when (sh.kind) {
                                ShapeKind.RECT -> drawRect(col, Offset(min(x1, x2), min(y1, y2)), Size(abs(x2 - x1), abs(y2 - y1)), style = Stroke(sw))
                                ShapeKind.CIRCLE -> drawOval(col, Offset(min(x1, x2), min(y1, y2)), Size(abs(x2 - x1), abs(y2 - y1)), style = Stroke(sw))
                                ShapeKind.LINE -> drawLine(col, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
                                ShapeKind.ARROW -> {
                                    drawLine(col, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
                                    val ang = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                                    val hd = max(14f, hypot(x2 - x1, y2 - y1) * 0.2f).coerceAtMost(48f)
                                    drawLine(col, Offset(x2, y2), Offset(x2 + (hd * cos(ang + 2.6)).toFloat(), y2 + (hd * sin(ang + 2.6)).toFloat()), strokeWidth = sw, cap = StrokeCap.Round)
                                    drawLine(col, Offset(x2, y2), Offset(x2 + (hd * cos(ang - 2.6)).toFloat(), y2 + (hd * sin(ang - 2.6)).toFloat()), strokeWidth = sw, cap = StrokeCap.Round)
                                }
                                ShapeKind.CHECK -> {
                                    val l = min(x1, x2); val t = min(y1, y2)
                                    val bw = max(16f, abs(x2 - x1)); val bh = max(16f, abs(y2 - y1))
                                    val p = Path().apply {
                                        moveTo(l + bw * 0.12f, t + bh * 0.55f)
                                        lineTo(l + bw * 0.42f, t + bh * 0.85f)
                                        lineTo(l + bw * 0.90f, t + bh * 0.18f)
                                    }
                                    drawPath(p, col, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                ShapeKind.CROSS -> {
                                    drawLine(col, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
                                    drawLine(col, Offset(x2, y1), Offset(x1, y2), strokeWidth = sw, cap = StrokeCap.Round)
                                }
                            }
                        }
                        shapes.forEach(::drawShapeItem)
                        if (liveShapeStart != null && liveShapeEnd != null) {
                            drawShapeItem(AnnotShape(shapeKind, liveShapeStart!!.first, liveShapeStart!!.second, liveShapeEnd!!.first, liveShapeEnd!!.second, activeColor, brushSize))
                        }
                    }

                    // Overlay preview for text boxes & signature stamps
                    stamps.forEach { st ->
                        val sigBmp = remember(st.path) { if (File(st.path).exists()) BitmapFactory.decodeFile(st.path) else null }
                        if (sigBmp != null) {
                            val px = rect.left + st.cx * rect.width()
                            val py = rect.top + st.cy * rect.height()
                            val sw = (st.widthFrac * rect.width()).roundToInt().coerceAtLeast(24)
                            val sh = (sw * (sigBmp.height.toFloat() / sigBmp.width.coerceAtLeast(1))).roundToInt().coerceAtLeast(12)
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Image(
                                    bitmap = sigBmp.asImageBitmap(),
                                    contentDescription = "Signature",
                                    modifier = Modifier
                                        .size(
                                            with(androidx.compose.ui.platform.LocalDensity.current) { sw.toDp() },
                                            with(androidx.compose.ui.platform.LocalDensity.current) { sh.toDp() }
                                        )
                                        .align(Alignment.TopStart)
                                        .padding(0.dp)
                                        .then(
                                            Modifier.padding(
                                                start = with(androidx.compose.ui.platform.LocalDensity.current) { (px - sw / 2f).coerceAtLeast(0f).toDp() },
                                                top = with(androidx.compose.ui.platform.LocalDensity.current) { (py - sh / 2f).coerceAtLeast(0f).toDp() }
                                            )
                                        )
                                )
                            }
                        }
                    }

                    texts.forEach { tx ->
                        val px = rect.left + tx.x * rect.width()
                        val py = rect.top + tx.y * rect.height()
                        val spSize = with(androidx.compose.ui.platform.LocalDensity.current) { (tx.sizeFrac * rect.width()).toSp() }
                        Box(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = tx.text,
                                fontSize = spSize,
                                fontWeight = if (tx.bold) FontWeight.Bold else FontWeight.Normal,
                                color = Color(tx.colorArgb),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(
                                        start = with(androidx.compose.ui.platform.LocalDensity.current) { px.coerceAtLeast(0f).toDp() },
                                        top = with(androidx.compose.ui.platform.LocalDensity.current) { (py - tx.sizeFrac * rect.width()).coerceAtLeast(0f).toDp() }
                                    )
                                    .background(
                                        if (tx.fillBg) (if (tx.colorArgb == AndroidColor.WHITE) Color.Black else Color.White) else Color.Transparent,
                                        RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = if (tx.fillBg) 4.dp else 0.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Tool contextual options card
        GlassCard(shape = RoundedCornerShape(18.dp), strong = true, contentPadding = PaddingValues(10.dp), modifier = Modifier.fillMaxWidth()) {
            when (tool) {
                AnnotateTool.PEN, AnnotateTool.HIGHLIGHT -> {
                    val palette = if (tool == AnnotateTool.HIGHLIGHT) HIGHLIGHT_COLORS else ANNOT_COLORS
                    val selCol = if (tool == AnnotateTool.HIGHLIGHT) activeHighlight else activeColor
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            palette.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .size(if (selCol == c) 28.dp else 22.dp)
                                        .clip(CircleShape)
                                        .background(Color(c))
                                        .border(if (selCol == c) 2.5.dp else 1.dp, if (selCol == c) DayColors.CyanPrimary else Color(0xFF94A3B8), CircleShape)
                                        .clickable { if (tool == AnnotateTool.HIGHLIGHT) activeHighlight = c else activeColor = c }
                                )
                            }
                            if (tool == AnnotateTool.PEN) {
                                GlassChip("Line Snap", straightLineSnap) { straightLineSnap = !straightLineSnap }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Size ${(brushSize * 1000).roundToInt()}", fontSize = 11.sp, modifier = Modifier.width(64.dp))
                            Slider(value = brushSize, onValueChange = { brushSize = it }, valueRange = 0.004f..0.045f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                            if (tool == AnnotateTool.PEN) {
                                Text("${(brushOpacity * 100).roundToInt()}%", fontSize = 11.sp, modifier = Modifier.width(38.dp))
                                Slider(value = brushOpacity, onValueChange = { brushOpacity = it }, valueRange = 0.2f..1f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.width(74.dp))
                            }
                        }
                    }
                }
                AnnotateTool.SMUDGE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RedactMode.entries.forEach { m ->
                                GlassChip(m.label, redactMode == m, if (m == RedactMode.PIXELATE) Icons.Rounded.GridOn else Icons.Rounded.BlurOn) { redactMode = m }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Size", fontSize = 11.sp, modifier = Modifier.width(42.dp))
                            Slider(value = brushSize, onValueChange = { brushSize = it }, valueRange = 0.006f..0.055f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                            Text("Str", fontSize = 11.sp, modifier = Modifier.width(30.dp))
                            Slider(value = redactStrength, onValueChange = { redactStrength = it }, valueRange = 0.2f..1f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                        }
                    }
                }
                AnnotateTool.WHITEOUT -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Whiteout Brush", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(104.dp))
                        Slider(value = brushSize, onValueChange = { brushSize = it }, valueRange = 0.008f..0.05f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                    }
                }
                AnnotateTool.ERASER -> {
                    Text("Tap or drag over any drawn stroke, shape, or text box to remove it. Use Undo to restore.", style = MaterialTheme.typography.bodyMedium)
                }
                AnnotateTool.TEXT -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Tap page to add text · Drag existing text to move · Tap text to edit", fontSize = 11.sp, color = DayColors.InkMuted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Text Size", fontSize = 11.sp, modifier = Modifier.width(66.dp))
                            Slider(value = textSizeSlider, onValueChange = { textSizeSlider = it }, valueRange = 0.02f..0.09f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                        }
                    }
                }
                AnnotateTool.SHAPE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            ShapeKind.entries.forEach { sk ->
                                GlassChip(sk.label, shapeKind == sk) { shapeKind = sk }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            ANNOT_COLORS.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .size(if (activeColor == c) 26.dp else 20.dp)
                                        .clip(CircleShape)
                                        .background(Color(c))
                                        .border(if (activeColor == c) 2.5.dp else 1.dp, if (activeColor == c) DayColors.CyanPrimary else Color(0xFF94A3B8), CircleShape)
                                        .clickable { activeColor = c }
                                )
                            }
                        }
                    }
                }
                AnnotateTool.SIGN -> {
                    if (signatures.isEmpty()) {
                        Text("No saved signatures yet. Create one in Signature Studio first.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            signatures.forEach { sig ->
                                GlassChip(sig.name, false, Icons.Rounded.Draw) {
                                    pushUndo()
                                    stamps.add(AnnotStamp(sig.path, 0.5f, 0.72f, 0.30f))
                                }
                            }
                        }
                    }
                }
                AnnotateTool.FILTERS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            GlassChip("Rotate 90°", false, Icons.Rounded.RotateRight) {
                                transformBase { b ->
                                    val m = Matrix().apply { postRotate(90f) }
                                    Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                                }
                            }
                            GlassChip("Flip H", false, Icons.Rounded.Flip) {
                                transformBase { b ->
                                    val m = Matrix().apply { postScale(-1f, 1f, b.width / 2f, b.height / 2f) }
                                    Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                                }
                            }
                            GlassChip("Flip V", false, Icons.Rounded.Flip) {
                                transformBase { b ->
                                    val m = Matrix().apply { postScale(1f, -1f, b.width / 2f, b.height / 2f) }
                                    Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
                                }
                            }
                            GlassChip("Auto Contrast", false, Icons.Rounded.AutoFixHigh) {
                                transformBase { b -> ImageProcessor.applyTransformAndFilter(b, com.dayscanner.app.data.DocFilter.MAGIC) }
                            }
                            GlassChip("Grayscale", false) {
                                transformBase { b -> ImageProcessor.applyTransformAndFilter(b, com.dayscanner.app.data.DocFilter.GRAY) }
                            }
                            GlassChip("B&W Scan", false) {
                                transformBase { b -> ImageProcessor.applyTransformAndFilter(b, com.dayscanner.app.data.DocFilter.BW) }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("B/C/S", fontSize = 11.sp, modifier = Modifier.width(42.dp))
                            Slider(value = adjBright, onValueChange = { adjBright = it }, valueRange = -50f..50f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                            Slider(value = adjContrast, onValueChange = { adjContrast = it }, valueRange = 0.7f..1.5f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                            Slider(value = adjSharp, onValueChange = { adjSharp = it }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary), modifier = Modifier.weight(1f))
                            GlassChip("Apply", true) {
                                transformBase { b ->
                                    val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
                                    val t = (-0.5f * adjContrast + 0.5f) * 255f + adjBright
                                    val cm = ColorMatrix(floatArrayOf(adjContrast, 0f, 0f, 0f, t, 0f, adjContrast, 0f, 0f, t, 0f, 0f, adjContrast, 0f, t, 0f, 0f, 0f, 1f, 0f))
                                    AndroidCanvas(out).drawBitmap(b, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) })
                                    if (adjSharp > 0.02f) {
                                        val s = ImageProcessor.deblurAndClean(out, adjSharp, denoise = false)
                                        out.recycle(); s
                                    } else out
                                }
                                adjBright = 0f; adjContrast = 1f; adjSharp = 0f
                            }
                        }
                    }
                }
                AnnotateTool.UPSCALE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val dims = baseBitmap?.let { "${it.width}×${it.height} px" } ?: ""
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Offline Upscale ($dims)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            if (beforeUpscaleBmp != null) {
                                GlassChip(if (compareBefore) "Before" else "After", selected = compareBefore) { compareBefore = !compareBefore }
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
                                text = if (upscaling) "${(upscaleProgress * 100).roundToInt()}%" else "Run ${upscaleScale}×",
                                icon = Icons.Rounded.HighQuality,
                                enabled = !upscaling && baseBitmap != null,
                                modifier = Modifier.height(40.dp),
                                onClick = {
                                    val src = baseBitmap ?: return@CyanGradientButton
                                    beforeUpscaleBmp = src.copy(Bitmap.Config.ARGB_8888, true)
                                    pushUndo(beforeUpscaleBmp)
                                    upscaling = true
                                    upscaleProgress = 0f
                                    scope.launch {
                                        val up = withContext(Dispatchers.IO) {
                                            ImageUpscaler.upscale(src, scale = upscaleScale, restoreAndSharpen = upscaleSharpen) { p ->
                                                upscaleProgress = p
                                            }
                                        }
                                        baseBitmap = up
                                        compareBefore = false
                                        renderVersion++
                                        upscaling = false
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Scrollable mobile bottom toolbar
        GlassCard(shape = RoundedCornerShape(20.dp), strong = true, contentPadding = PaddingValues(6.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                AnnotateTool.entries.forEach { t ->
                    val sel = tool == t
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) DayColors.CyanPrimary.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { tool = t }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(t.icon, t.label, tint = if (sel) DayColors.CyanPrimary else DayColors.DeepTeal, modifier = Modifier.size(20.dp))
                        Text(t.label, fontSize = 10.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) DayColors.CyanPrimary else DayColors.InkMuted)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    // Editable Text Box Dialog
    val et = editingText
    if (showTextDialog && et != null) {
        var txt by remember(et) { mutableStateOf(et.text) }
        var bold by remember(et) { mutableStateOf(et.bold) }
        var italic by remember(et) { mutableStateOf(et.italic) }
        var fillBg by remember(et) { mutableStateOf(et.fillBg) }
        var col by remember(et) { mutableIntStateOf(et.colorArgb) }
        var align by remember(et) { mutableIntStateOf(et.align) }
        var sz by remember(et) { mutableFloatStateOf(et.sizeFrac) }

        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            title = { Text("Add / Edit Text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = txt, onValueChange = { txt = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassChip("B", bold, Icons.Rounded.FormatBold) { bold = !bold }
                        GlassChip("I", italic, Icons.Rounded.FormatItalic) { italic = !italic }
                        GlassChip("BG Fill", fillBg) { fillBg = !fillBg }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassIconButton(Icons.Rounded.FormatAlignLeft, "Left", tint = if (align == 0) DayColors.CyanPrimary else DayColors.InkMuted) { align = 0 }
                        GlassIconButton(Icons.Rounded.FormatAlignCenter, "Center", tint = if (align == 1) DayColors.CyanPrimary else DayColors.InkMuted) { align = 1 }
                        GlassIconButton(Icons.Rounded.FormatAlignRight, "Right", tint = if (align == 2) DayColors.CyanPrimary else DayColors.InkMuted) { align = 2 }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        ANNOT_COLORS.forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(if (col == c) 28.dp else 22.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .border(if (col == c) 2.5.dp else 1.dp, if (col == c) DayColors.CyanPrimary else Color(0xFF94A3B8), CircleShape)
                                    .clickable { col = c }
                            )
                        }
                    }
                    Slider(value = sz, onValueChange = { sz = it }, valueRange = 0.02f..0.09f, colors = SliderDefaults.colors(thumbColor = DayColors.CyanPrimary))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (txt.isNotBlank()) {
                        pushUndo()
                        val updated = et.copy(text = txt, bold = bold, italic = italic, fillBg = fillBg, colorArgb = col, align = align, sizeFrac = sz)
                        val existingIdx = texts.indexOfFirst { it.id == et.id }
                        if (existingIdx >= 0) texts[existingIdx] = updated else texts.add(updated)
                    }
                    showTextDialog = false
                }) { Text("Place", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("Cancel") } }
        )
    }
}
