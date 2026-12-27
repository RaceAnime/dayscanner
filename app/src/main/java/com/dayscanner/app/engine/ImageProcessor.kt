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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageProcessor {

    fun decodeSampled(path: String, maxDim: Int = 3200): Bitmap? {
        val f = File(path)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val threshold = (maxDim * 1.35f).toInt()
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > threshold) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        return applyExifOrientation(path, bmp)
    }

    fun copyUriToFile(context: Context, uri: Uri, dest: File, maxDim: Int = 3400): Boolean {
        return runCatching {
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output) }
            } ?: return false
            val bmp = decodeSampled(tmp.absolutePath, maxDim)
            tmp.delete()
            if (bmp != null) {
                saveJpeg(bmp, dest, 95)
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
        contrast: Float = 1f,
        sharpness: Float = 0f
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

        if (sharpness > 0.02f) {
            val clean = deblurAndClean(working, strength = sharpness.coerceIn(0f, 1f), denoise = true)
            if (clean != working) working.recycle()
            working = clean
        }
        return working
    }

    /**
     * Laplacian-variance sharpness estimator (0..100+):
     *   < 14 = Blurry · 14..32 = Soft · > 32 = Sharp
     */
    fun blurScore(src: Bitmap): Float {
        val maxSide = 280
        val scale = min(1f, maxSide.toFloat() / max(1, max(src.width, src.height)))
        val w = max(8, (src.width * scale).roundToInt())
        val h = max(8, (src.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        val gray = IntArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            gray[i] = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val lap = (gray[row - w + x] + gray[row + w + x] + gray[row + x - 1] + gray[row + x + 1] - 4 * gray[row + x]).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return (variance / 14.0).toFloat().coerceIn(0f, 100f)
    }

    /**
     * Blurry Photo Cleaner / Multi-Scale Deblur Engine (100% offline, preserves alpha):
     *  1. Optional light edge-preserving denoise (suppresses JPEG grain/noise so edges sharpen cleanly)
     *  2. Dual-scale unsharp mask (fine 1px + medium 2px detail boost) with soft halo clamping
     */
    fun deblurAndClean(src: Bitmap, strength: Float = 0.65f, denoise: Boolean = true): Bitmap {
        val w = src.width
        val h = src.height
        val s = strength.coerceIn(0f, 1f)
        if (w < 5 || h < 5 || s <= 0.01f) return src.copy(Bitmap.Config.ARGB_8888, false)

        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val work = if (denoise) {
            val sm = IntArray(w * h)
            val thr = 22
            for (y in 0 until h) {
                val r0 = y * w
                val ru = max(0, y - 1) * w
                val rd = min(h - 1, y + 1) * w
                for (x in 0 until w) {
                    val c = px[r0 + x]
                    val a = (c ushr 24) and 0xFF
                    if (a < 4) { sm[r0 + x] = 0; continue }
                    val cr = (c shr 16) and 0xFF
                    val cg = (c shr 8) and 0xFF
                    val cb = c and 0xFF
                    var sr = cr * 2; var sg = cg * 2; var sb = cb * 2; var wt = 2
                    val lx = max(0, x - 1); val rx = min(w - 1, x + 1)
                    val nbs = intArrayOf(px[ru + x], px[rd + x], px[r0 + lx], px[r0 + rx])
                    for (nb in nbs) {
                        val nr = (nb shr 16) and 0xFF
                        val ng = (nb shr 8) and 0xFF
                        val nbB = nb and 0xFF
                        if (abs(nr - cr) + abs(ng - cg) + abs(nbB - cb) < thr * 3) {
                            sr += nr; sg += ng; sb += nbB; wt++
                        }
                    }
                    sm[r0 + x] = (a shl 24) or ((sr / wt) shl 16) or ((sg / wt) shl 8) or (sb / wt)
                }
            }
            sm
        } else px

        val out = IntArray(w * h)
        val fineAmt = s * 1.15f
        val wideAmt = s * 0.55f
        for (y in 0 until h) {
            val r0 = y * w
            val ru1 = max(0, y - 1) * w
            val rd1 = min(h - 1, y + 1) * w
            val ru2 = max(0, y - 2) * w
            val rd2 = min(h - 1, y + 2) * w
            for (x in 0 until w) {
                val c = work[r0 + x]
                val a = (c ushr 24) and 0xFF
                if (a < 4) { out[r0 + x] = 0; continue }
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF

                val lx1 = max(0, x - 1); val rx1 = min(w - 1, x + 1)
                val lx2 = max(0, x - 2); val rx2 = min(w - 1, x + 2)

                val n1a = work[ru1 + x]; val n1b = work[rd1 + x]; val n1c = work[r0 + lx1]; val n1d = work[r0 + rx1]
                val b1r = (((n1a shr 16) and 0xFF) + ((n1b shr 16) and 0xFF) + ((n1c shr 16) and 0xFF) + ((n1d shr 16) and 0xFF)) * 0.25f
                val b1g = (((n1a shr 8) and 0xFF) + ((n1b shr 8) and 0xFF) + ((n1c shr 8) and 0xFF) + ((n1d shr 8) and 0xFF)) * 0.25f
                val b1b = ((n1a and 0xFF) + (n1b and 0xFF) + (n1c and 0xFF) + (n1d and 0xFF)) * 0.25f

                val n2a = work[ru2 + x]; val n2b = work[rd2 + x]; val n2c = work[r0 + lx2]; val n2d = work[r0 + rx2]
                val b2r = (((n2a shr 16) and 0xFF) + ((n2b shr 16) and 0xFF) + ((n2c shr 16) and 0xFF) + ((n2d shr 16) and 0xFF)) * 0.25f
                val b2g = (((n2a shr 8) and 0xFF) + ((n2b shr 8) and 0xFF) + ((n2c shr 8) and 0xFF) + ((n2d shr 8) and 0xFF)) * 0.25f
                val b2b = ((n2a and 0xFF) + (n2b and 0xFF) + (n2c and 0xFF) + (n2d and 0xFF)) * 0.25f

                val dr = ((cr - b1r) * fineAmt + (cr - b2r) * wideAmt).coerceIn(-68f, 68f)
                val dg = ((cg - b1g) * fineAmt + (cg - b2g) * wideAmt).coerceIn(-68f, 68f)
                val db = ((cb - b1b) * fineAmt + (cb - b2b) * wideAmt).coerceIn(-68f, 68f)

                val nr = (cr + dr).roundToInt().coerceIn(0, 255)
                val ng = (cg + dg).roundToInt().coerceIn(0, 255)
                val nb = (cb + db).roundToInt().coerceIn(0, 255)
                out[r0 + x] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        val res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        res.setPixels(out, 0, w, 0, 0, w, h)
        return res
    }

    /**
     * Offline automatic document corner detector (normalized 0..1 TL, TR, BR, BL):
     *  - Samples median border background RGB from all 4 outer strips
     *  - Detects real foreground document/card region on desks, dark frames, or tables
     *  - Safely returns full frame (0.01..0.99) on already-clean white PDF pages so it
     *    NEVER cuts into tables or margin text!
     */
    fun detectDocumentCorners(src: Bitmap): List<PointF> {
        val full = listOf(
            PointF(0.01f, 0.01f),
            PointF(0.99f, 0.01f),
            PointF(0.99f, 0.99f),
            PointF(0.01f, 0.99f)
        )
        val maxSide = 260
        val scale = min(1f, maxSide.toFloat() / max(1, max(src.width, src.height)))
        val w = max(24, (src.width * scale).roundToInt())
        val h = max(24, (src.height * scale).roundToInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(src, w, h, true) else src
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        // 1. Sample outer border strips (median RGB + luminance variance)
        val bRs = ArrayList<Int>(w * 2 + h * 2)
        val bGs = ArrayList<Int>(w * 2 + h * 2)
        val bBs = ArrayList<Int>(w * 2 + h * 2)
        fun sample(x: Int, y: Int) {
            val c = px[y * w + x]
            bRs.add((c shr 16) and 0xFF)
            bGs.add((c shr 8) and 0xFF)
            bBs.add(c and 0xFF)
        }
        val strip = max(2, min(w, h) / 40)
        for (x in 0 until w step 2) { sample(x, strip); sample(x, h - 1 - strip) }
        for (y in 0 until h step 2) { sample(strip, y); sample(w - 1 - strip, y) }
        bRs.sort(); bGs.sort(); bBs.sort()
        val mid = bRs.size / 2
        val bgR = bRs[mid]; val bgG = bGs[mid]; val bgB = bBs[mid]
        val bgLum = (bgR * 77 + bgG * 150 + bgB * 29) shr 8

        // If the outer frame is already bright clean white paper (e.g. imported PDF page!),
        // return full-frame corners so we don't slice through content or tables!
        if (bgLum > 225) {
            val q1 = (bRs.size * 0.15).toInt()
            val q3 = (bRs.size * 0.85).toInt()
            val spread = (bRs[q3] - bRs[q1]) + (bGs[q3] - bGs[q1]) + (bBs[q3] - bBs[q1])
            if (spread < 45) return full
        }

        // 2. Build foreground mask of pixels distinct from outer border color
        val fg = BooleanArray(w * h)
        var fgCount = 0
        val colorDistThr = 38
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val c = px[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val dist = abs(r - bgR) + abs(g - bgG) + abs(b - bgB)
                val lum = (r * 77 + g * 150 + b * 29) shr 8
                val isPaperOverDark = bgLum < 120 && lum > bgLum + 48
                if (dist > colorDistThr * 2 || isPaperOverDark) {
                    fg[row + x] = true
                    fgCount++
                }
            }
        }
        val ratio = fgCount.toFloat() / (w * h)
        if (ratio < 0.16f || ratio > 0.94f) return full

        // 3. Extract largest connected component so desk clutter doesn't skew corners
        val labels = IntArray(w * h)
        val queue = java.util.ArrayDeque<Int>()
        var curLbl = 0; var bestLbl = 0; var bestSz = 0
        for (i in fg.indices) {
            if (!fg[i] || labels[i] != 0) continue
            curLbl++; var sz = 0
            labels[i] = curLbl; queue.add(i)
            while (queue.isNotEmpty()) {
                val p = queue.removeFirst(); sz++
                val pxX = p % w; val pxY = p / w
                if (pxX > 0 && fg[p - 1] && labels[p - 1] == 0) { labels[p - 1] = curLbl; queue.add(p - 1) }
                if (pxX + 1 < w && fg[p + 1] && labels[p + 1] == 0) { labels[p + 1] = curLbl; queue.add(p + 1) }
                if (pxY > 0 && fg[p - w] && labels[p - w] == 0) { labels[p - w] = curLbl; queue.add(p - w) }
                if (pxY + 1 < h && fg[p + w] && labels[p + w] == 0) { labels[p + w] = curLbl; queue.add(p + w) }
            }
            if (sz > bestSz) { bestSz = sz; bestLbl = curLbl }
        }
        if (bestLbl == 0 || bestSz < (w * h) * 0.16f) return full

        // 4. Find extreme quad corners using diagonal sums/diffs (TL, TR, BR, BL)
        var minSum = Int.MAX_VALUE; var tlX = 0; var tlY = 0
        var maxSum = Int.MIN_VALUE; var brX = w - 1; var brY = h - 1
        var maxDiff = Int.MIN_VALUE; var trX = w - 1; var trY = 0
        var minDiff = Int.MAX_VALUE; var blX = 0; var blY = h - 1

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (labels[row + x] != bestLbl) continue
                val s = x + y
                val d = x - y
                if (s < minSum) { minSum = s; tlX = x; tlY = y }
                if (s > maxSum) { maxSum = s; brX = x; brY = y }
                if (d > maxDiff) { maxDiff = d; trX = x; trY = y }
                if (d < minDiff) { minDiff = d; blX = x; blY = y }
            }
        }

        // Reject degenerate / tiny quads
        val widthOk = (trX - tlX) > w * 0.28f && (brX - blX) > w * 0.28f
        val heightOk = (blY - tlY) > h * 0.28f && (brY - trY) > h * 0.28f
        if (!widthOk || !heightOk) return full

        return listOf(
            PointF((tlX.toFloat() / (w - 1)).coerceIn(0f, 0.9f), (tlY.toFloat() / (h - 1)).coerceIn(0f, 0.9f)),
            PointF((trX.toFloat() / (w - 1)).coerceIn(0.1f, 1f), (trY.toFloat() / (h - 1)).coerceIn(0f, 0.9f)),
            PointF((brX.toFloat() / (w - 1)).coerceIn(0.1f, 1f), (brY.toFloat() / (h - 1)).coerceIn(0.1f, 1f)),
            PointF((blX.toFloat() / (w - 1)).coerceIn(0f, 0.9f), (blY.toFloat() / (h - 1)).coerceIn(0.1f, 1f))
        )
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
                if (lum < 32) dark++
                if (lum < minL) minL = lum
                if (lum > maxL) maxL = lum
                total++
                x += step
            }
            return (dark.toFloat() / total > 0.88f) || (maxL - minL < 8 && minL < 180)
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
                if (lum < 32) dark++
                if (lum < minL) minL = lum
                if (lum > maxL) maxL = lum
                total++
                y += step
            }
            return total > 0 && ((dark.toFloat() / total > 0.88f) || (maxL - minL < 8 && minL < 180))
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
     * Stamps a transparent PNG signature onto a page bitmap at normalized coordinates (0..1)
     * with exact width fraction and optional rotation angle.
     */
    fun stampSignature(
        page: Bitmap,
        signature: Bitmap,
        centerXNorm: Float,
        centerYNorm: Float,
        widthFraction: Float,
        rotationDeg: Float = 0f
    ): Bitmap {
        val out = page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val drawW = (page.width * widthFraction).coerceIn(40f, page.width * 0.92f)
        val aspect = signature.height.toFloat() / max(1, signature.width)
        val drawH = drawW * aspect
        val cx = centerXNorm * page.width
        val cy = centerYNorm * page.height
        val dst = RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
        canvas.save()
        canvas.translate(cx, cy)
        if (rotationDeg != 0f) canvas.rotate(rotationDeg)
        canvas.drawBitmap(signature, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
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
     * Computes an image's natural aspect ratio (width / height) after optional
     * border trimming and rotation, so freeform collage tiles fit tightly with
     * zero distortion or wasted whitespace.
     */
    fun computeAspect(path: String, autoTrim: Boolean, rotationDeg: Int): Float {
        val bmp = decodeSampled(path, 512) ?: return 1.4f
        val trimmed = if (autoTrim) {
            val t = trimSolidBorders(bmp)
            if (t != bmp) bmp.recycle()
            t
        } else bmp
        val w = trimmed.width.toFloat().coerceAtLeast(1f)
        val h = trimmed.height.toFloat().coerceAtLeast(1f)
        trimmed.recycle()
        return if (rotationDeg % 180 != 0) (h / w).coerceIn(0.25f, 4f) else (w / h).coerceIn(0.25f, 4f)
    }

    /**
     * Multi-page WYSIWYG Smart Collage composer: renders each tile using its
     * exact normalized (centerX, centerY, boxW, boxH, rotationDeg, autoTrim, zOrder)
     * coordinates on A4 / Letter / Legal paper so output matches the interactive
     * canvas pixel-for-pixel.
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
            PageSizePreset.LETTER -> 2550 to 3300 // 300 DPI Letter
            PageSizePreset.LEGAL -> 2550 to 4200  // 300 DPI Legal
            else -> 2480 to 3508                  // 300 DPI A4
        }
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 36f
            textAlign = Paint.Align.CENTER
        }

        val grouped = tiles.groupBy { it.pageIndex }.toSortedMap()
        val pageEntries = grouped.values.filter { it.isNotEmpty() }
        if (pageEntries.isEmpty()) return emptyList()

        return pageEntries.map { rawPageTiles ->
            val pageTiles = rawPageTiles.sortedBy { it.zOrder }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)

            pageTiles.forEachIndexed { idx, tile ->
                val raw = decodeSampled(tile.path, 2400) ?: return@forEachIndexed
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

                val dw = (tile.boxW * w).coerceAtLeast(24f)
                val dh = (tile.boxH * h).coerceAtLeast(24f)
                val cx = tile.centerX * w
                val cy = tile.centerY * h
                val dst = RectF(cx - dw / 2f, cy - dh / 2f, cx + dw / 2f, cy + dh / 2f)

                drawBitmapFit(canvas, finalBmp, dst)
                if (drawFrame) {
                    canvas.drawRoundRect(dst, 10f, 10f, framePaint)
                }
                if (template.isIdPreset && pageTiles.size <= 2) {
                    canvas.drawText(if (idx == 0) "FRONT" else "BACK", dst.centerX(), dst.bottom + 34f, labelPaint)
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
