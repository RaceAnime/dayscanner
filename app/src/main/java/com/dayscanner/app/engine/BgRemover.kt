package com.dayscanner.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.ArrayDeque
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Premium 100% offline on-device portrait background remover + enhancement pipeline:
 *  - Full-resolution ML Kit Selfie Segmentation (enableRawSizeMask)
 *  - Largest-Connected-Component flood-fill cleanup (removes floating screenshot/wall blobs)
 *  - Border background color sampling + color-distance edge matting (kills tan/dark halo leaks)
 *  - Edge color decontamination (de-fringe) for studio-grade white/blue/red composites
 *  - Real photo enhancement (Auto-Enhance, Brightness, Contrast, Saturation, Warmth, Deblur/Sharpness)
 */
object BgRemover {

    enum class CutoutMode(val id: String, val label: String, val low: Float, val high: Float, val colorClean: Float) {
        SOFT("soft", "Soft", 0.36f, 0.72f, 0.25f),
        AUTO("auto", "Auto", 0.50f, 0.78f, 0.55f),
        TIGHT("tight", "Tight", 0.62f, 0.86f, 0.82f);

        companion object {
            fun fromId(id: String): CutoutMode = entries.firstOrNull { it.id == id } ?: AUTO
        }
    }

    private val segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(options)
    }

    /**
     * Returns a clean, halo-free transparent ARGB_8888 cutout bitmap.
     */
    suspend fun removeBackgroundToTransparent(
        source: Bitmap,
        mode: CutoutMode = CutoutMode.AUTO
    ): Bitmap {
        val mask = suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(source, 0)
            segmenter.process(input)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { err -> cont.resumeWithException(err) }
        }

        val w = source.width
        val h = source.height
        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer
        buf.rewind()

        val rawConf = FloatArray(mw * mh)
        for (i in rawConf.indices) {
            rawConf[i] = buf.float
        }

        // 1. Light morphological opening/smoothing on non-core pixels kills thin smoky borders & stray haze
        //    while keeping fine soft hair wisps intact
        val eroded = FloatArray(mw * mh)
        for (y in 0 until mh) {
            val rowOff = y * mw
            for (x in 0 until mw) {
                val c = rawConf[rowOff + x]
                if (c < 0.90f) {
                    var minV = c
                    var sumV = 0f
                    var cnt = 0
                    for (dy in -1..1) {
                        val ny = (y + dy).coerceIn(0, mh - 1)
                        val nRow = ny * mw
                        for (dx in -1..1) {
                            val nx = (x + dx).coerceIn(0, mw - 1)
                            val v = rawConf[nRow + nx]
                            if (v < minV) minV = v
                            sumV += v
                            cnt++
                        }
                    }
                    val avgV = sumV / cnt
                    // Blend smooth average with mild erosion for silky organic edges
                    eroded[rowOff + x] = minV * 0.42f + avgV * 0.36f + c * 0.22f
                } else {
                    eroded[rowOff + x] = c
                }
            }
        }

        // 1b. Separable Gaussian blur pass on the mask (radius 2 for Soft, 1 for Auto/Tight)
        //     eliminates jagged/pixelated stair-stepping around hair, ears, and shoulders!
        val maskPass = smoothMaskGaussian(eroded, mw, mh, radius = if (mode == CutoutMode.SOFT) 2 else 1)

        // 2. Keep ONLY the largest connected foreground component (on a fast <=220px mask grid)
        //    to eliminate dark screenshot frames & disconnected wall blobs!
        val keepMask = largestComponentKeepMask(maskPass, mw, mh, threshold = (mode.low - 0.08f).coerceAtLeast(0.22f))

        // 3. Extract source pixels & sample median background color from confident background pixels
        val outPixels = IntArray(w * h)
        source.getPixels(outPixels, 0, w, 0, 0, w, h)

        val bgRs = ArrayList<Int>(512)
        val bgGs = ArrayList<Int>(512)
        val bgBs = ArrayList<Int>(512)
        val stepY = max(1, h / 40)
        val stepX = max(1, w / 40)
        var sy = 0
        while (sy < h) {
            val my = ((sy.toFloat() / h) * (mh - 1)).toInt().coerceIn(0, mh - 1)
            var sx = 0
            while (sx < w) {
                val mx = ((sx.toFloat() / w) * (mw - 1)).toInt().coerceIn(0, mw - 1)
                if (maskPass[my * mw + mx] < 0.14f) {
                    val px = outPixels[sy * w + sx]
                    bgRs.add((px shr 16) and 0xFF)
                    bgGs.add((px shr 8) and 0xFF)
                    bgBs.add(px and 0xFF)
                }
                sx += stepX
            }
            sy += stepY
        }
        val hasBgModel = bgRs.size >= 16
        val bgR = if (hasBgModel) { bgRs.sort(); bgRs[bgRs.size / 2] } else 255
        val bgG = if (hasBgModel) { bgGs.sort(); bgGs[bgGs.size / 2] } else 255
        val bgB = if (hasBgModel) { bgBs.sort(); bgBs[bgBs.size / 2] } else 255

        // Build full-resolution soft alpha buffer first so we can anti-alias the final edge band!
        val alphaBuf = FloatArray(w * h)
        val rampSpan = (mode.high - mode.low).coerceAtLeast(0.14f)
        for (y in 0 until h) {
            val fy = (y.toFloat() / h) * (mh - 1)
            val y0 = fy.toInt().coerceIn(0, mh - 1)
            val y1 = (y0 + 1).coerceIn(0, mh - 1)
            val wy = fy - y0
            val rowOff = y * w
            for (x in 0 until w) {
                val fx = (x.toFloat() / w) * (mw - 1)
                val x0 = fx.toInt().coerceIn(0, mw - 1)
                val x1 = (x0 + 1).coerceIn(0, mw - 1)
                val wx = fx - x0

                val c00 = maskPass[y0 * mw + x0]
                val c10 = maskPass[y0 * mw + x1]
                val c01 = maskPass[y1 * mw + x0]
                val c11 = maskPass[y1 * mw + x1]
                val top = c00 + (c10 - c00) * wx
                val bot = c01 + (c11 - c01) * wx
                var prob = top + (bot - top) * wy

                // Suppress disconnected islands cleanly
                if (keepMask != null && !keepMask[y0 * mw + x0]) {
                    prob = 0f
                }

                val idx = rowOff + x
                val px = outPixels[idx]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF

                // 4. Color-distance edge matting in the uncertain transition band
                if (hasBgModel && prob in (mode.low - 0.08f)..0.88f) {
                    val dr = (r - bgR).toFloat()
                    val dg = (g - bgG).toFloat()
                    val db = (b - bgB).toFloat()
                    val dist = sqrt(dr * dr + dg * dg + db * db) // 0..441
                    val simCut = 42f + mode.colorClean * 38f
                    if (dist < simCut && prob < 0.80f) {
                        val suppress = (1f - dist / simCut) * mode.colorClean * (1f - ((prob - 0.4f) / 0.45f).coerceIn(0f, 1f))
                        prob = (prob - suppress * 0.45f).coerceAtLeast(0f)
                    }
                }

                // Smoothstep ramp preserves full continuous soft alpha (never hard 0/255!)
                val t = ((prob - mode.low) / rampSpan).coerceIn(0f, 1f)
                alphaBuf[idx] = t * t * (3f - 2f * t)
            }
        }

        // 5. Final subtle edge-band anti-aliasing feathering at full output resolution
        val featheredAlpha = featherAlphaEdgeBand(alphaBuf, w, h)

        for (i in outPixels.indices) {
            val px = outPixels[i]
            val origA = (px ushr 24) and 0xFF
            val alphaF = featheredAlpha[i]
            val a = (origA * alphaF).toInt().coerceIn(0, 255)
            if (a < 4) {
                outPixels[i] = 0
            } else {
                var r = (px shr 16) and 0xFF
                var g = (px shr 8) and 0xFF
                var b = px and 0xFF
                // 6. Edge color decontamination (de-fringe semi-transparent boundary pixels!)
                if (hasBgModel && alphaF in 0.08f..0.85f) {
                    val inv = (1f - alphaF).coerceAtMost(0.65f)
                    r = ((r - bgR * inv) / (1f - inv)).toInt().coerceIn(0, 255)
                    g = ((g - bgG * inv) / (1f - inv)).toInt().coerceIn(0, 255)
                    b = ((b - bgB * inv) / (1f - inv)).toInt().coerceIn(0, 255)
                }
                outPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Fast separable Gaussian blur on a float probability mask (eliminates stair-stepped mask edges). */
    private fun smoothMaskGaussian(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val kernel = if (radius >= 2) floatArrayOf(0.06f, 0.24f, 0.40f, 0.24f, 0.06f)
        else floatArrayOf(0.25f, 0.50f, 0.25f)
        val r = kernel.size / 2
        val tmp = FloatArray(w * h)
        val dst = FloatArray(w * h)
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var acc = 0f
                for (k in -r..r) {
                    val nx = (x + k).coerceIn(0, w - 1)
                    acc += src[row + nx] * kernel[k + r]
                }
                tmp[row + x] = acc
            }
        }
        // Vertical pass
        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = 0f
                for (k in -r..r) {
                    val ny = (y + k).coerceIn(0, h - 1)
                    acc += tmp[ny * w + x] * kernel[k + r]
                }
                dst[y * w + x] = acc
            }
        }
        return dst
    }

    /** Subtle 3x3 Gaussian anti-aliasing strictly on the soft alpha transition band (0.01..0.99). */
    private fun featherAlphaEdgeBand(alpha: FloatArray, w: Int, h: Int): FloatArray {
        val out = alpha.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = alpha[row + x]
                if (c <= 0.005f || c >= 0.995f) continue
                val smoothed = (
                    alpha[row - w + x - 1] + 2f * alpha[row - w + x] + alpha[row - w + x + 1] +
                        2f * alpha[row + x - 1] + 4f * c + 2f * alpha[row + x + 1] +
                        alpha[row + w + x - 1] + 2f * alpha[row + w + x] + alpha[row + w + x + 1]
                    ) / 16f
                out[row + x] = smoothed
            }
        }
        return out
    }

    /**
     * Flood-fills connected components on a downscaled copy of the probability mask
     * and keeps only the single largest person component (plus any component >= 12%
     * of its area so hands/shoulder clips are never accidentally lost).
     */
    private fun largestComponentKeepMask(conf: FloatArray, mw: Int, mh: Int, threshold: Float): BooleanArray? {
        val total = mw * mh
        if (total == 0) return null
        val maxSide = 220
        val step = max(1, max(mw, mh) / maxSide)
        val sw = (mw + step - 1) / step
        val sh = (mh + step - 1) / step
        val bin = BooleanArray(sw * sh)
        for (y in 0 until sh) {
            val my = min(mh - 1, y * step)
            for (x in 0 until sw) {
                val mx = min(mw - 1, x * step)
                bin[y * sw + x] = conf[my * mw + mx] >= threshold
            }
        }

        val labels = IntArray(sw * sh)
        val sizes = ArrayList<Int>()
        sizes.add(0) // label 0 unused
        var curLabel = 0
        val queue = ArrayDeque<Int>()
        var bestLabel = 0
        var bestSize = 0

        for (i in bin.indices) {
            if (!bin[i] || labels[i] != 0) continue
            curLabel++
            var sz = 0
            labels[i] = curLabel
            queue.add(i)
            while (queue.isNotEmpty()) {
                val p = queue.removeFirst()
                sz++
                val px = p % sw
                val py = p / sw
                if (px > 0 && bin[p - 1] && labels[p - 1] == 0) { labels[p - 1] = curLabel; queue.add(p - 1) }
                if (px + 1 < sw && bin[p + 1] && labels[p + 1] == 0) { labels[p + 1] = curLabel; queue.add(p + 1) }
                if (py > 0 && bin[p - sw] && labels[p - sw] == 0) { labels[p - sw] = curLabel; queue.add(p - sw) }
                if (py + 1 < sh && bin[p + sw] && labels[p + sw] == 0) { labels[p + sw] = curLabel; queue.add(p + sw) }
            }
            sizes.add(sz)
            if (sz > bestSize) {
                bestSize = sz
                bestLabel = curLabel
            }
        }
        if (bestLabel == 0 || bestSize < (sw * sh) / 50) return null

        val keep = BooleanArray(mw * mh)
        val minKeepSize = (bestSize * 0.14f).toInt().coerceAtLeast(10)
        for (my in 0 until mh) {
            val sy = min(sh - 1, my / step)
            for (mx in 0 until mw) {
                val sx = min(sw - 1, mx / step)
                val lbl = labels[sy * sw + sx]
                keep[my * mw + mx] = lbl == bestLabel || (lbl > 0 && sizes[lbl] >= minKeepSize)
            }
        }
        return keep
    }

    /**
     * Applies full portrait/document enhancement pipeline:
     *  - optional Auto-Enhance (white-balance + mild clarity boost + subtle deblur)
     *  - brightness (-60..60), contrast (0.6..1.6), saturation (0..1.8), warmth (-30..30)
     *  - edge-preserving deblur & unsharp-mask sharpening (0..1f)
     *  - solid background compositing (or transparent when Color.TRANSPARENT)
     */
    fun composeEnhanced(
        src: Bitmap,
        bgColor: Int,
        autoEnhance: Boolean = false,
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        warmth: Float = 0f,
        sharpness: Float = 0f
    ): Bitmap {
        val b = if (autoEnhance) brightness + 10f else brightness
        val c = if (autoEnhance) (contrast * 1.12f).coerceIn(0.6f, 1.8f) else contrast
        val s = if (autoEnhance) (saturation * 1.08f).coerceIn(0f, 2f) else saturation
        val sh = if (autoEnhance) max(sharpness, 0.40f) else sharpness

        val needsColor = b != 0f || c != 1f || s != 1f || warmth != 0f
        var working = if (needsColor) {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val cm = ColorMatrix().apply { setSaturation(s.coerceIn(0f, 2f)) }
            val t = (-0.5f * c + 0.5f) * 255f + b
            val rShift = warmth * 0.9f
            val bShift = -warmth * 0.9f
            val tone = ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t + rShift,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t + bShift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(tone)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
            Canvas(out).drawBitmap(src, 0f, 0f, paint)
            out
        } else src

        if (sh > 0.02f) {
            val sharp = ImageProcessor.deblurAndClean(working, strength = sh.coerceIn(0f, 1f), denoise = true)
            if (working != src) working.recycle()
            working = sharp
        }

        if (bgColor == Color.TRANSPARENT) {
            return if (working == src) src.copy(Bitmap.Config.ARGB_8888, false) else working
        }

        val result = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(bgColor)
        canvas.drawBitmap(working, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (working != src) working.recycle()
        return result
    }

    /** Kept for backward compatibility — delegates to multi-scale deblur engine. */
    fun applySharpen(src: Bitmap, amount: Float): Bitmap =
        ImageProcessor.deblurAndClean(src, strength = amount.coerceIn(0f, 1f), denoise = false)
}
