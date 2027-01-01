package com.dayscanner.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PassportPaper(val id: String, val label: String, val widthMm: Float, val heightMm: Float) {
    A4("a4", "A4", 210f, 297f),
    PHOTO_4X6("4x6", "4×6 in", 101.6f, 152.4f),
    LETTER("letter", "Letter", 215.9f, 279.4f),
    LEGAL("legal", "Legal", 215.9f, 355.6f)
}

enum class PassportPreset(val id: String, val label: String, val widthMm: Float, val heightMm: Float) {
    INDIA_PASSPORT("in_pp", "India (35×45)", 35f, 45f),
    US_VISA("us_visa", "US / Visa (51×51)", 50.8f, 50.8f),
    PAN_CARD("pan", "PAN (25×35)", 25f, 35f),
    STAMP("stamp", "Stamp (20×25)", 20f, 25f),
    CHINA("cn_pp", "China (33×48)", 33f, 48f),
    CUSTOM("custom", "Custom", 35f, 45f)
}

enum class CutGuideStyle(val label: String) {
    CROP_MARKS("Crop marks"),
    LINES("Cutting lines"),
    OUTLINES("Outlines"),
    NONE("None")
}

enum class SheetAlignH(val label: String) { LEFT("Left"), CENTER("Centre"), RIGHT("Right") }
enum class SheetAlignV(val label: String) { TOP("Top"), MIDDLE("Middle"), BOTTOM("Bottom") }

data class PassportPhotoItem(
    val id: String,
    val originalPath: String,
    val cutoutPath: String? = null,
    val useCutout: Boolean = false,
    val cutoutMode: String = "auto", // "soft", "auto", "tight"
    val bgColor: Int = Color.WHITE,
    val autoEnhance: Boolean = false,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val sharpness: Float = 0f,
    val zoom: Float = 1.0f,
    val panX: Float = 0f,       // normalized -0.5..0.5
    val panY: Float = 0f,       // normalized -0.5..0.5
    val rotationDeg: Int = 0,
    val straightenDeg: Float = 0f,
    val presetId: String = PassportPreset.INDIA_PASSPORT.id,
    val widthMm: Float = 35f,
    val heightMm: Float = 45f,
    val copies: Int = 6
)

data class PassportSheetOptions(
    val paper: PassportPaper = PassportPaper.A4,
    val pageBorder: Boolean = false,
    val photoBorder: Boolean = true,
    val photoBorderColor: Int = Color.parseColor("#334155"),
    val photoBorderMm: Float = 0.25f,
    val cutGuide: CutGuideStyle = CutGuideStyle.CROP_MARKS,
    val cutGuideColor: Int = Color.parseColor("#475569"),
    val calibrationRuler: Boolean = true,
    val allowRotate: Boolean = false,
    val spreadEvenly: Boolean = false,
    val alignH: SheetAlignH = SheetAlignH.CENTER,
    val alignV: SheetAlignV = SheetAlignV.TOP,
    val marginMm: Float = 8f,
    val gapMm: Float = 4f
)

data class PlacedPhoto(
    val item: PassportPhotoItem,
    val xMm: Float,
    val yMm: Float,
    val wMm: Float,
    val hMm: Float,
    val rotated90: Boolean
)

/**
 * Exact-millimeter 300 DPI Passport & ID Photo Sheet Renderer.
 * At 300 DPI (1 mm = 11.811 px), printing at "Actual Size (100%)" yields
 * true physical dimensions (e.g. exact 35×45 mm passport photos) with sharp
 * cutting marks and an optional 50 mm verification ruler.
 */
object PassportSheetRenderer {

    private const val PX_PER_MM_300DPI = 300f / 25.4f // 11.811 px/mm

    fun computeFillCount(paper: PassportPaper, widthMm: Float, heightMm: Float, marginMm: Float, gapMm: Float): Int {
        val availW = (paper.widthMm - marginMm * 2f).coerceAtLeast(10f)
        val availH = (paper.heightMm - marginMm * 2f - 10f).coerceAtLeast(10f)
        val cols = max(1, floor((availW + gapMm) / (widthMm + gapMm)).toInt())
        val rows = max(1, floor((availH + gapMm) / (heightMm + gapMm)).toInt())
        return (cols * rows).coerceAtLeast(1)
    }

    /**
     * Lays out all requested copies onto exact millimeter positions for each page.
     */
    fun layoutPages(
        items: List<PassportPhotoItem>,
        opts: PassportSheetOptions
    ): List<List<PlacedPhoto>> {
        if (items.isEmpty()) return emptyList()
        val expanded = mutableListOf<PassportPhotoItem>()
        items.forEach { item ->
            repeat(item.copies.coerceIn(1, 60)) { expanded.add(item) }
        }
        val pw = opts.paper.widthMm
        val ph = opts.paper.heightMm
        val margin = opts.marginMm.coerceIn(2f, 25f)
        val rulerReserve = if (opts.calibrationRuler) 11f else 0f
        val availW = (pw - margin * 2f).coerceAtLeast(20f)
        val availH = (ph - margin * 2f - rulerReserve).coerceAtLeast(20f)
        val gap = opts.gapMm.coerceIn(0f, 15f)

        val pages = mutableListOf<List<PlacedPhoto>>()
        var cursor = 0
        while (cursor < expanded.size) {
            val remaining = expanded.size - cursor
            // Only rotate photos 90° when allowRotate is ON AND rotating strictly fits
            // more photos when we actually need extra capacity (never rotate just 3 upright photos!).
            val first = expanded[cursor]
            val fW = first.widthMm.coerceIn(10f, availW)
            val fH = first.heightMm.coerceIn(10f, availH)
            val upCap = max(1, floor((availW + gap) / (fW + gap)).toInt()) *
                max(1, floor((availH + gap) / (fH + gap)).toInt())
            val rotCap = max(1, floor((availW + gap) / (fH + gap)).toInt()) *
                max(1, floor((availH + gap) / (fW + gap)).toInt())
            val shouldRotateBatch = opts.allowRotate && fW < fH && rotCap > upCap && remaining > upCap

            val placed = mutableListOf<PlacedPhoto>()
            var rowY = 0f
            var rowH = 0f
            var curX = 0f
            val rowStartIndices = mutableListOf<Int>()
            var rowItems = mutableListOf<PlacedPhoto>()
            val allRows = mutableListOf<MutableList<PlacedPhoto>>()

            while (cursor < expanded.size) {
                val it = expanded[cursor]
                var iw = it.widthMm.coerceIn(10f, availW)
                var ih = it.heightMm.coerceIn(10f, availH)
                var rotated = false
                if (shouldRotateBatch && iw < ih) {
                    val tmp = iw; iw = ih; ih = tmp
                    rotated = true
                }
                if (curX > 0f && curX + iw > availW + 0.01f) {
                    // Commit current row
                    if (rowItems.isNotEmpty()) {
                        allRows.add(rowItems)
                        rowY += rowH + gap
                        rowItems = mutableListOf()
                        curX = 0f
                        rowH = 0f
                    }
                }
                if (rowY + ih > availH + 0.01f && allRows.isNotEmpty()) {
                    // New page needed
                    break
                }
                rowItems.add(PlacedPhoto(it, curX, rowY, iw, ih, rotated))
                curX += iw + gap
                rowH = max(rowH, ih)
                cursor++
                rowStartIndices.add(cursor)
            }
            if (rowItems.isNotEmpty()) allRows.add(rowItems)

            // Apply horizontal & vertical alignment (or spread evenly!)
            val totalRowsH = allRows.sumOf { row -> (row.maxOfOrNull { it.hMm } ?: 0f).toDouble() }.toFloat()
            val extraY = (availH - totalRowsH - gap * (allRows.size - 1)).coerceAtLeast(0f)
            val yGap = if (opts.spreadEvenly && allRows.size > 1) extraY / (allRows.size - 1) + gap else gap
            val startY = when {
                opts.spreadEvenly -> margin
                opts.alignV == SheetAlignV.MIDDLE -> margin + extraY / 2f
                opts.alignV == SheetAlignV.BOTTOM -> margin + extraY
                else -> margin
            }

            var yPos = startY
            allRows.forEach { row ->
                val maxRh = row.maxOfOrNull { it.hMm } ?: 0f
                val rowContentW = row.sumOf { it.wMm.toDouble() }.toFloat()
                val extraX = (availW - rowContentW - gap * (row.size - 1)).coerceAtLeast(0f)
                val xGap = if (opts.spreadEvenly && row.size > 1) extraX / (row.size - 1) + gap else gap
                var xPos = when {
                    opts.spreadEvenly -> margin
                    opts.alignH == SheetAlignH.CENTER -> margin + extraX / 2f
                    opts.alignH == SheetAlignH.RIGHT -> margin + extraX
                    else -> margin
                }
                row.forEach { p ->
                    placed.add(p.copy(xMm = xPos, yMm = yPos))
                    xPos += p.wMm + xGap
                }
                yPos += maxRh + yGap
            }
            pages.add(placed)
        }
        return pages
    }

    /**
     * Renders a single processed passport photo bitmap cropped precisely to (targetW x targetH)
     * with exact aspect ratio preserved — ZERO stretching ever!
     */
    fun renderCroppedPortrait(
        item: PassportPhotoItem,
        targetW: Int,
        targetH: Int,
        showOriginalOnly: Boolean = false,
        maxDecodeDim: Int = 3600
    ): Bitmap? {
        val safeW = targetW.coerceAtLeast(16)
        val safeH = targetH.coerceAtLeast(16)
        val srcPath = if (!showOriginalOnly && item.useCutout && item.cutoutPath != null) item.cutoutPath else item.originalPath
        // CRITICAL: Never prematurely downscale to preview/passport box size (e.g. 460–531px) BEFORE
        // cropping, zooming & compositing! Keep full native resolution throughout the pipeline.
        val decodeMax = if (maxDecodeDim < 1000) maxDecodeDim else max(2400, max(safeW, safeH)).coerceAtMost(maxDecodeDim)
        val raw = ImageProcessor.decodeSampled(srcPath, decodeMax) ?: return null
        val toned = if (showOriginalOnly) {
            raw
        } else {
            BgRemover.composeEnhanced(
                src = raw,
                bgColor = item.bgColor,
                autoEnhance = item.autoEnhance,
                brightness = item.brightness,
                contrast = item.contrast,
                saturation = item.saturation,
                warmth = item.warmth,
                sharpness = item.sharpness
            )
        }
        if (toned != raw) raw.recycle()

        val out = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgFill = if (showOriginalOnly) Color.WHITE else if (item.bgColor == Color.TRANSPARENT) Color.WHITE else item.bgColor
        canvas.drawColor(bgFill)

        val totalRot = item.rotationDeg + item.straightenDeg
        val effectiveW = if (item.rotationDeg % 180 != 0) toned.height else toned.width
        val effectiveH = if (item.rotationDeg % 180 != 0) toned.width else toned.height
        val baseScale = max(safeW.toFloat() / effectiveW, safeH.toFloat() / effectiveH)
        val finalScale = baseScale * item.zoom.coerceIn(0.6f, 3.0f)

        val matrix = Matrix().apply {
            postTranslate(-toned.width / 2f, -toned.height / 2f)
            postRotate(totalRot)
            postScale(finalScale, finalScale)
            postTranslate(
                safeW / 2f + item.panX * safeW,
                safeH / 2f + item.panY * safeH
            )
        }
        canvas.drawBitmap(toned, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        toned.recycle()
        return out
    }

    /**
     * Renders all sheet pages at true 300 DPI (or lower [dpiScale] for fast UI preview).
     * Fixes the square-clamping bug: cached portrait dimensions ALWAYS preserve exact
     * widthMm : heightMm aspect ratio so photos never stretch or get cut off!
     */
    fun renderSheetPages(
        items: List<PassportPhotoItem>,
        opts: PassportSheetOptions,
        dpiScale: Float = 1.0f
    ): List<Bitmap> {
        val pxPerMm = PX_PER_MM_300DPI * dpiScale
        val pw = (opts.paper.widthMm * pxPerMm).roundToInt().coerceAtLeast(240)
        val ph = (opts.paper.heightMm * pxPerMm).roundToInt().coerceAtLeast(240)
        val laidOut = layoutPages(items, opts)
        if (laidOut.isEmpty()) return emptyList()

        // Cache portrait matching EXACT widthMm:heightMm ratio (never coerce independently!)
        val portraitCache = mutableMapOf<String, Bitmap>()
        items.forEach { it ->
            val rawW = (it.widthMm * pxPerMm).roundToInt().coerceAtLeast(1)
            val rawH = (it.heightMm * pxPerMm).roundToInt().coerceAtLeast(1)
            val minSide = min(rawW, rawH)
            val targetMin = if (dpiScale >= 0.9f) 360f else 180f
            val mult = if (minSide < targetMin) targetMin / minSide else 1f
            val tw = (rawW * mult).roundToInt().coerceAtLeast(40)
            val th = (rawH * mult).roundToInt().coerceAtLeast(40)
            renderCroppedPortrait(it, tw, th)?.let { bmp -> portraitCache[it.id] = bmp }
        }

        val pageBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = (0.4f * pxPerMm).coerceAtLeast(1f)
        }
        val photoBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = opts.photoBorderColor
            style = Paint.Style.STROKE
            strokeWidth = (opts.photoBorderMm * pxPerMm).coerceAtLeast(1f)
        }
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = opts.cutGuideColor
            style = Paint.Style.STROKE
            strokeWidth = (0.25f * pxPerMm).coerceAtLeast(1f)
            if (opts.cutGuide == CutGuideStyle.LINES) {
                pathEffect = DashPathEffect(floatArrayOf(3f * pxPerMm, 2f * pxPerMm), 0f)
            }
        }
        val rulerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            strokeWidth = (0.3f * pxPerMm).coerceAtLeast(1f)
        }
        val rulerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = (2.6f * pxPerMm).coerceAtLeast(10f)
            textAlign = Paint.Align.CENTER
        }

        val results = laidOut.map { pagePlaced ->
            val out = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)

            if (opts.pageBorder) {
                val inset = (2f * pxPerMm)
                canvas.drawRect(inset, inset, pw - inset, ph - inset, pageBorderPaint)
            }

            pagePlaced.forEach { p ->
                val src = portraitCache[p.item.id] ?: return@forEach
                val x = p.xMm * pxPerMm
                val y = p.yMm * pxPerMm
                val w = p.wMm * pxPerMm
                val h = p.hMm * pxPerMm
                val dst = RectF(x, y, x + w, y + h)

                if (p.rotated90) {
                    canvas.save()
                    canvas.translate(dst.centerX(), dst.centerY())
                    canvas.rotate(90f)
                    val rDst = RectF(-h / 2f, -w / 2f, h / 2f, w / 2f)
                    canvas.drawBitmap(src, null, rDst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    canvas.restore()
                } else {
                    canvas.drawBitmap(src, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                }

                if (opts.photoBorder) {
                    canvas.drawRect(dst, photoBorderPaint)
                }

                when (opts.cutGuide) {
                    CutGuideStyle.CROP_MARKS -> {
                        val m = 2.4f * pxPerMm
                        val off = 0.8f * pxPerMm
                        // TL
                        canvas.drawLine(x - off - m, y, x - off, y, guidePaint)
                        canvas.drawLine(x, y - off - m, x, y - off, guidePaint)
                        // TR
                        canvas.drawLine(x + w + off, y, x + w + off + m, y, guidePaint)
                        canvas.drawLine(x + w, y - off - m, x + w, y - off, guidePaint)
                        // BL
                        canvas.drawLine(x - off - m, y + h, x - off, y + h, guidePaint)
                        canvas.drawLine(x, y + h + off, x, y + h + off + m, guidePaint)
                        // BR
                        canvas.drawLine(x + w + off, y + h, x + w + off + m, y + h, guidePaint)
                        canvas.drawLine(x + w, y + h + off, x + w, y + h + off + m, guidePaint)
                    }
                    CutGuideStyle.LINES -> {
                        canvas.drawLine(0f, y, pw.toFloat(), y, guidePaint)
                        canvas.drawLine(0f, y + h, pw.toFloat(), y + h, guidePaint)
                        canvas.drawLine(x, 0f, x, ph.toFloat(), guidePaint)
                        canvas.drawLine(x + w, 0f, x + w, ph.toFloat(), guidePaint)
                    }
                    CutGuideStyle.OUTLINES -> {
                        val pad = 0.9f * pxPerMm
                        canvas.drawRect(x - pad, y - pad, x + w + pad, y + h + pad, guidePaint)
                    }
                    CutGuideStyle.NONE -> {}
                }
            }

            // 50 mm Calibration Ruler at bottom margin for verifying 1:1 true-size prints!
            if (opts.calibrationRuler) {
                val rLen = 50f * pxPerMm
                val rx0 = (pw - rLen) / 2f
                val ry = ph - 4.5f * pxPerMm
                canvas.drawLine(rx0, ry, rx0 + rLen, ry, rulerPaint)
                for (mm in 0..50 step 5) {
                    val tx = rx0 + mm * pxPerMm
                    val tickH = if (mm % 10 == 0) 2.2f * pxPerMm else 1.2f * pxPerMm
                    canvas.drawLine(tx, ry - tickH, tx, ry, rulerPaint)
                }
                canvas.drawText("50 mm calibration ruler (print at 100% Actual Size)", pw / 2f, ry - 3f * pxPerMm, rulerTextPaint)
            }
            out
        }

        portraitCache.values.forEach { it.recycle() }
        return results
    }
}
