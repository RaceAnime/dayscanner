package com.dayscanner.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.dayscanner.app.data.CollageTemplate
import com.dayscanner.app.data.CollageTile
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.PageSizePreset
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageProcessor {

    fun decodeSampled(path: String, maxDim: Int = 2200): Bitmap? {
        val f = File(path)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        return applyExifOrientation(path, bmp)
    }

    fun copyUriToFile(context: Context, uri: Uri, dest: File, maxDim: Int = 2400): Boolean {
        return runCatching {
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output) }
            } ?: return false
            val bmp = decodeSampled(tmp.absolutePath, maxDim)
            tmp.delete()
            if (bmp != null) {
                saveJpeg(bmp, dest, 92)
                bmp.recycle()
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun saveJpeg(bitmap: Bitmap, dest: File, quality: Int = 90) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 100), out)
        }
    }

    fun savePng(bitmap: Bitmap, dest: File) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun applyExifOrientation(path: String, bitmap: Bitmap): Bitmap {
        val rot = runCatching {
            val exif = ExifInterface(path)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rot == 0f) return bitmap
        val m = Matrix().apply { postRotate(rot) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    fun applyTransformAndFilter(
        source: Bitmap,
        filter: DocFilter,
        rotationDeg: Int = 0,
        brightness: Float = 0f,
        contrast: Float = 1f
    ): Bitmap {
        var working = if (rotationDeg % 360 != 0) {
            val m = Matrix().apply { postRotate((rotationDeg % 360).toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        working = when (filter) {
            DocFilter.ORIGINAL -> working
            DocFilter.LIGHTEN -> applyColorMatrix(working, contrast = 1.12f, saturation = 1.06f, brightness = 28f)
            DocFilter.MAGIC -> applyMagicColor(working)
            DocFilter.NO_SHADOW -> applyShadowRemoval(working)
            DocFilter.VIBRANT -> applyColorMatrix(working, contrast = 1.28f, saturation = 1.25f, brightness = 16f)
            DocFilter.GRAY -> applyColorMatrix(working, contrast = 1.22f, saturation = 0f, brightness = 12f)
            DocFilter.BW -> applyAdaptiveBw(working)
            DocFilter.WHITEBOARD -> applyWhiteboard(working)
            DocFilter.INVERT -> applyInvert(working)
        }

        if (brightness != 0f || contrast != 1f) {
            val next = applyColorMatrix(working, contrast = contrast, saturation = 1f, brightness = brightness)
            if (next != working) working.recycle()
            working = next
        }
        return working
    }

    private fun applyColorMatrix(
        src: Bitmap,
        contrast: Float,
        saturation: Float,
        brightness: Float
    ): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix()
        cm.setSaturation(saturation)
        val t = (-.5f * contrast + 0.5f) * 255f + brightness
        val cMat = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(cMat)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun applyInvert(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /**
     * CamScanner-like Magic Color: removes dull paper cast while keeping ink & stamps crisp.
     */
    private fun applyMagicColor(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Compute rough white-point from upper histogram percentile (sampled for speed)
        val hist = IntArray(256)
        val step = max(1, (w * h) / 40000)
        var samples = 0
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val lum = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
            hist[lum]++
            samples++
            i += step
        }
        var targetCount = (samples * 0.90).toInt()
        var whitePoint = 235
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= targetCount) {
                whitePoint = v.coerceIn(155, 250)
                break
            }
        }
        val gain = 255f / whitePoint
        for (idx in pixels.indices) {
            val c = pixels[idx]
            var r = ((c shr 16 and 0xFF) * gain).toInt().coerceIn(0, 255)
            var g = ((c shr 8 and 0xFF) * gain).toInt().coerceIn(0, 255)
            var b = ((c and 0xFF) * gain).toInt().coerceIn(0, 255)
            val lum = (r * 77 + g * 150 + b * 29) shr 8
            // Gentle white-snap for paper background + contrast push for ink
            if (lum > 205) {
                val lift = ((lum - 205) / 50f).coerceIn(0f, 1f)
                r = (r + (255 - r) * lift * 0.85f).toInt()
                g = (g + (255 - g) * lift * 0.85f).toInt()
                b = (b + (255 - b) * lift * 0.85f).toInt()
            } else {
                r = ((r - 128) * 1.18f + 122).toInt().coerceIn(0, 255)
                g = ((g - 128) * 1.18f + 122).toInt().coerceIn(0, 255)
                b = ((b - 128) * 1.18f + 122).toInt().coerceIn(0, 255)
            }
            pixels[idx] = Color.rgb(r, g, b)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun applyWhiteboard(src: Bitmap): Bitmap {
        val boosted = applyMagicColor(src)
        val out = applyColorMatrix(boosted, contrast = 1.42f, saturation = 1.15f, brightness = 18f)
        boosted.recycle()
        return out
    }

    /**
     * Illumination normalization: divides each pixel by a smooth local background
     * estimate to strip uneven phone/hand shadows while preserving ink & card colors.
     */
    private fun applyShadowRemoval(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val dsW = max(16, w / 20)
        val dsH = max(16, h / 20)
        val small = Bitmap.createScaledBitmap(src, dsW, dsH, true)
        val sPx = IntArray(dsW * dsH)
        small.getPixels(sPx, 0, dsW, 0, 0, dsW, dsH)
        // Simple dilation pass so dark text doesn't pull down local background estimate
        val dilated = IntArray(dsW * dsH)
        for (y in 0 until dsH) {
            for (x in 0 until dsW) {
                var maxR = 0; var maxG = 0; var maxB = 0
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, dsH - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, dsW - 1)
                        val c = sPx[ny * dsW + nx]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        if (r > maxR) maxR = r
                        if (g > maxG) maxG = g
                        if (b > maxB) maxB = b
                    }
                }
                dilated[y * dsW + x] = Color.rgb(maxR.coerceAtLeast(100), maxG.coerceAtLeast(100), maxB.coerceAtLeast(100))
            }
        }
        small.setPixels(dilated, 0, dsW, 0, 0, dsW, dsH)
        val bg = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()

        val px = IntArray(w * h)
        val bgPx = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        bg.getPixels(bgPx, 0, w, 0, 0, w, h)
        bg.recycle()

        for (i in px.indices) {
            val c = px[i]
            val b = bgPx[i]
            val nr = (((c shr 16) and 0xFF) * 246 / max(60, (b shr 16) and 0xFF)).coerceIn(0, 255)
            val ng = (((c shr 8) and 0xFF) * 246 / max(60, (b shr 8) and 0xFF)).coerceIn(0, 255)
            val nb = ((c and 0xFF) * 246 / max(60, b and 0xFF)).coerceIn(0, 255)
            px[i] = Color.rgb(nr, ng, nb)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Automatically trims dark/black (or near-uniform solid) screenshot letterboxing
     * bars from all four edges. Safe fallback: returns original if crop would be tiny.
     */
    fun trimSolidBorders(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 60 || h < 60) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        fun isBorderRow(y: Int): Boolean {
            val step = max(1, w / 48)
            var dark = 0
            var total = 0
            var minL = 255
            var maxL = 0
            var x = 0
            while (x < w) {
                val c = pixels[y * w + x]
                val lum = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                if (lum < 28) dark++
                if (lum < minL) minL = lum
                if (lum > maxL) maxL = lum
                total++
                x += step
            }
            return (dark.toFloat() / total > 0.90f) || (maxL - minL < 10 && minL < 40)
        }

        fun isBorderCol(x: Int, yStart: Int, yEnd: Int): Boolean {
            val step = max(1, (yEnd - yStart) / 48)
            var dark = 0
            var total = 0
            var minL = 255
            var maxL = 0
            var y = yStart
            while (y < yEnd) {
                val c = pixels[y * w + x]
                val lum = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
                if (lum < 28) dark++
                if (lum < minL) minL = lum
                if (lum > maxL) maxL = lum
                total++
                y += step
            }
            return total > 0 && ((dark.toFloat() / total > 0.90f) || (maxL - minL < 10 && minL < 40))
        }

        var top = 0
        while (top < h / 3 && isBorderRow(top)) top++
        var bottom = h - 1
        while (bottom > (h * 2) / 3 && isBorderRow(bottom)) bottom--
        if (bottom <= top + 40) return src

        var left = 0
        while (left < w / 3 && isBorderCol(left, top, bottom)) left++
        var right = w - 1
        while (right > (w * 2) / 3 && isBorderCol(right, top, bottom)) right--

        val cw = right - left + 1
        val ch = bottom - top + 1
        if (cw < w * 0.25f || ch < h * 0.25f) return src
        if (top <= 4 && left <= 4 && right >= w - 5 && bottom >= h - 5) return src
        return Bitmap.createBitmap(src, left, top, cw, ch)
    }

    /**
     * Integral-image adaptive threshold for crisp black-and-white text even under uneven lighting.
     */
    private fun applyAdaptiveBw(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h)
        for (idx in pixels.indices) {
            val c = pixels[idx]
            gray[idx] = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
        val integral = LongArray((w + 1) * (h + 1))
        val stride = w + 1
        for (y in 0 until h) {
            var rowSum = 0L
            for (x in 0 until w) {
                rowSum += gray[y * w + x]
                integral[(y + 1) * stride + (x + 1)] = integral[y * stride + (x + 1)] + rowSum
            }
        }
        val radius = max(12, min(w, h) / 28)
        val bias = 0.86f
        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius)
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                val count = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[(y1 + 1) * stride + (x1 + 1)] -
                    integral[y0 * stride + (x1 + 1)] -
                    integral[(y1 + 1) * stride + x0] +
                    integral[y0 * stride + x0]
                val mean = sum.toFloat() / count
                pixels[y * w + x] = if (gray[y * w + x] < mean * bias) Color.rgb(18, 22, 26) else Color.WHITE
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * True 4-corner perspective warp (TL, TR, BR, BL in normalized 0..1 coordinates).
     */
    fun perspectiveCrop(src: Bitmap, corners: List<PointF>): Bitmap {
        if (corners.size != 4) return src
        val tl = PointF(corners[0].x * src.width, corners[0].y * src.height)
        val tr = PointF(corners[1].x * src.width, corners[1].y * src.height)
        val br = PointF(corners[2].x * src.width, corners[2].y * src.height)
        val bl = PointF(corners[3].x * src.width, corners[3].y * src.height)

        val topW = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble())
        val botW = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble())
        val leftH = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble())
        val rightH = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble())

        val dstW = max(topW, botW).roundToInt().coerceIn(200, 2600)
        val dstH = max(leftH, rightH).roundToInt().coerceIn(200, 3200)

        val srcPts = floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y)
        val dstPts = floatArrayOf(0f, 0f, dstW.toFloat(), 0f, dstW.toFloat(), dstH.toFloat(), 0f, dstH.toFloat())
        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
        if (!ok) return src

        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Stamps a transparent PNG signature onto a page bitmap at normalized coordinates (0..1).
     */
    fun stampSignature(
        page: Bitmap,
        signature: Bitmap,
        centerXNorm: Float,
        centerYNorm: Float,
        widthFraction: Float
    ): Bitmap {
        val out = page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val drawW = (page.width * widthFraction).coerceIn(60f, page.width * 0.9f)
        val aspect = signature.height.toFloat() / max(1, signature.width)
        val drawH = drawW * aspect
        val cx = centerXNorm * page.width
        val cy = centerYNorm * page.height
        val dst = RectF(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
        canvas.drawBitmap(signature, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * Generates a clean printable ID Card A4 sheet (front top, back bottom) with subtle glass frame.
     */
    fun composeIdCardSheet(front: Bitmap?, back: Bitmap?, addWatermark: String = ""): Bitmap {
        val w = 1654
        val h = 2339
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 30f
            textAlign = Paint.Align.CENTER
        }

        val cardW = (w * 0.72f)
        val cardH = cardW / 1.586f // Standard ISO ID-1 aspect ratio
        val left = (w - cardW) / 2f

        val frontTop = h * 0.14f
        val frontRect = RectF(left, frontTop, left + cardW, frontTop + cardH)
        if (front != null) {
            drawBitmapFit(canvas, front, frontRect)
        }
        canvas.drawRoundRect(frontRect, 18f, 18f, borderPaint)
        canvas.drawText("FRONT", w / 2f, frontRect.bottom + 48f, labelPaint)

        val backTop = h * 0.54f
        val backRect = RectF(left, backTop, left + cardW, backTop + cardH)
        if (back != null) {
            drawBitmapFit(canvas, back, backRect)
        }
        canvas.drawRoundRect(backRect, 18f, 18f, borderPaint)
        canvas.drawText("BACK", w / 2f, backRect.bottom + 48f, labelPaint)

        if (addWatermark.isNotBlank()) {
            drawWatermarkOnCanvas(canvas, w.toFloat(), h.toFloat(), addWatermark, 0.14f, -30f)
        }
        return out
    }

    /**
     * Generates a clean 2-in-1 or 4-in-1 collage sheet on an A4 canvas.
     */
    fun composeCollageSheet(bitmaps: List<Bitmap>, cols: Int, rows: Int, spacingPx: Int = 36): Bitmap {
        val w = 1654
        val h = 2339
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val margin = 72f
        val cellW = (w - margin * 2 - spacingPx * (cols - 1)) / cols
        val cellH = (h - margin * 2 - spacingPx * (rows - 1)) / rows
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        bitmaps.take(cols * rows).forEachIndexed { idx, bmp ->
            val r = idx / cols
            val c = idx % cols
            val x = margin + c * (cellW + spacingPx)
            val y = margin + r * (cellH + spacingPx)
            val rect = RectF(x, y, x + cellW, y + cellH)
            drawBitmapFit(canvas, bmp, rect)
            canvas.drawRect(rect, framePaint)
        }
        return out
    }

    /**
     * Multi-page Smart Collage composer with per-tile rotation, scale, auto-trim,
     * paper preset, optional border frame, and optional watermark.
     */
    fun composeSmartCollagePages(
        tiles: List<CollageTile>,
        template: CollageTemplate,
        paperPreset: PageSizePreset = PageSizePreset.A4,
        watermarkText: String = "",
        drawFrame: Boolean = true
    ): List<Bitmap> {
        if (tiles.isEmpty()) return emptyList()
        val (w, h) = when (paperPreset) {
            PageSizePreset.LETTER -> 1700 to 2200
            PageSizePreset.LEGAL -> 1700 to 2800
            else -> 1654 to 2339 // A4 @ 200 DPI
        }
        val cols = template.cols
        val rows = template.rows
        val perPage = template.perPage
        val chunks = tiles.chunked(perPage)
        val margin = 64f
        val spacing = if (cols >= 3 || rows >= 3) 28f else 40f
        val cellW = (w - margin * 2 - spacing * (cols - 1)) / cols
        val cellH = (h - margin * 2 - spacing * (rows - 1)) / rows

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 26f
            textAlign = Paint.Align.CENTER
        }

        return chunks.map { pageTiles ->
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)

            pageTiles.forEachIndexed { idx, tile ->
                val raw = decodeSampled(tile.path, 1400) ?: return@forEachIndexed
                val trimmed = if (tile.autoTrim) {
                    val t = trimSolidBorders(raw)
                    if (t != raw) raw.recycle()
                    t
                } else raw
                val finalBmp = if (tile.rotationDeg % 360 != 0) {
                    val m = Matrix().apply { postRotate((tile.rotationDeg % 360).toFloat()) }
                    val rot = Bitmap.createBitmap(trimmed, 0, 0, trimmed.width, trimmed.height, m, true)
                    if (rot != trimmed) trimmed.recycle()
                    rot
                } else trimmed

                val r = idx / cols
                val c = idx % cols
                val cellX = margin + c * (cellW + spacing)
                val cellY = margin + r * (cellH + spacing)
                val cellRect = RectF(cellX, cellY, cellX + cellW, cellY + cellH)

                val fitRect = if (template.isIdPreset) {
                    val idW = min(cellW * 0.92f, w * 0.72f)
                    val idH = min(cellH * 0.84f, idW / 1.586f)
                    val cx = cellRect.centerX()
                    val cy = cellRect.centerY()
                    RectF(cx - idW / 2f, cy - idH / 2f, cx + idW / 2f, cy + idH / 2f)
                } else {
                    cellRect
                }

                // Apply per-tile user scale (0.5..1.5), clipped safely to the cell
                val scale = tile.scale.coerceIn(0.45f, 1.55f)
                val baseScale = min(fitRect.width() / finalBmp.width, fitRect.height() / finalBmp.height)
                val dw = finalBmp.width * baseScale * scale
                val dh = finalBmp.height * baseScale * scale
                val dst = RectF(
                    fitRect.centerX() - dw / 2f,
                    fitRect.centerY() - dh / 2f,
                    fitRect.centerX() + dw / 2f,
                    fitRect.centerY() + dh / 2f
                )

                canvas.save()
                canvas.clipRect(cellRect)
                canvas.drawBitmap(finalBmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                canvas.restore()
                if (drawFrame) {
                    val frameRect = if (template.isIdPreset) fitRect else cellRect
                    canvas.drawRoundRect(frameRect, 12f, 12f, framePaint)
                }
                if (template.isIdPreset && pageTiles.size <= 2) {
                    canvas.drawText(if (idx == 0) "FRONT" else "BACK", fitRect.centerX(), fitRect.bottom + 36f, labelPaint)
                }
                finalBmp.recycle()
            }

            if (watermarkText.isNotBlank()) {
                drawWatermarkOnCanvas(canvas, w.toFloat(), h.toFloat(), watermarkText, 0.14f, -30f)
            }
            out
        }
    }

    /**
     * Stitches multiple page bitmaps vertically into one crisp long JPEG image.
     */
    fun stitchLongImage(paths: List<String>, targetWidth: Int = 1240, gapPx: Int = 18): Bitmap? {
        if (paths.isEmpty()) return null
        val decoded = paths.mapNotNull { decodeSampled(it, targetWidth) }
        if (decoded.isEmpty()) return null
        val scaledHeights = decoded.map { bmp ->
            ((bmp.height.toFloat() / max(1, bmp.width)) * targetWidth).roundToInt().coerceAtLeast(1)
        }
        val maxTotalHeight = 14000
        var totalH = scaledHeights.sum() + gapPx * (decoded.size - 1)
        val width = if (totalH > maxTotalHeight) {
            val factor = maxTotalHeight.toFloat() / totalH
            (targetWidth * factor).roundToInt().coerceAtLeast(480)
        } else targetWidth
        val heights = decoded.map { bmp ->
            ((bmp.height.toFloat() / max(1, bmp.width)) * width).roundToInt().coerceAtLeast(1)
        }
        totalH = heights.sum() + gapPx * (decoded.size - 1)

        val out = Bitmap.createBitmap(width, totalH.coerceAtMost(maxTotalHeight + 200), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        var y = 0
        decoded.forEachIndexed { idx, bmp ->
            val h = heights[idx]
            if (y + h <= out.height) {
                canvas.drawBitmap(bmp, null, RectF(0f, y.toFloat(), width.toFloat(), (y + h).toFloat()), paint)
            }
            y += h + gapPx
            bmp.recycle()
        }
        return out
    }

    private fun drawBitmapFit(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val scale = min(dst.width() / bmp.width, dst.height() / bmp.height)
        val sw = bmp.width * scale
        val sh = bmp.height * scale
        val left = dst.centerX() - sw / 2f
        val top = dst.centerY() - sh / 2f
        canvas.drawBitmap(
            bmp,
            null,
            RectF(left, top, left + sw, top + sh),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
    }

    fun drawWatermarkOnCanvas(
        canvas: Canvas,
        width: Float,
        height: Float,
        text: String,
        opacity: Float,
        angleDeg: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00899D")
            alpha = (opacity.coerceIn(0.05f, 0.7f) * 255).toInt()
            textSize = min(width, height) * 0.065f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(angleDeg, width / 2f, height / 2f)
        val stepY = height * 0.24f
        var y = -height * 0.2f
        while (y < height * 1.4f) {
            canvas.drawText(text, width / 2f, y, paint)
            y += stepY
        }
        canvas.restore()
    }
}
