package com.dayscanner.app.engine

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% offline on-device Image Upscaler (Catmull-Rom 4x4 bicubic resampling + optional
 * adaptive unsharp mask / detail restore) using bounded horizontal strip processing so
 * 2x and 4x upscales never trigger OOM on mobile devices.
 */
object ImageUpscaler {

    private const val MAX_OUTPUT_SIDE = 4096

    /**
     * Upscales [source] by [scale] (2 or 4) cleanly on-device.
     * Caps output longest side at [MAX_OUTPUT_SIDE] to keep memory strictly bounded.
     */
    fun upscale(
        source: Bitmap,
        scale: Int = 2,
        restoreAndSharpen: Boolean = true,
        onProgress: ((Float) -> Unit)? = null
    ): Bitmap {
        val sw = source.width
        val sh = source.height
        val factor = scale.coerceIn(2, 4).toFloat()
        val rawW = (sw * factor).roundToInt()
        val rawH = (sh * factor).roundToInt()
        val clampScale = min(1f, MAX_OUTPUT_SIDE.toFloat() / max(1, max(rawW, rawH)))
        val dw = (rawW * clampScale).roundToInt().coerceAtLeast(sw)
        val dh = (rawH * clampScale).roundToInt().coerceAtLeast(sh)

        val srcPx = IntArray(sw * sh)
        source.getPixels(srcPx, 0, sw, 0, 0, sw, sh)

        val dst = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
        val stripH = 128
        val stripBuf = IntArray(dw * stripH)

        // Precompute horizontal Catmull-Rom sample indices & weights once
        val xIdx = IntArray(dw * 4)
        val xWt = FloatArray(dw * 4)
        val rx = if (dw > 1) (sw - 1).toFloat() / (dw - 1) else 0f
        for (x in 0 until dw) {
            val fx = x * rx
            val ix = floor(fx).toInt()
            val t = fx - ix
            val base = x * 4
            for (k in -1..2) {
                xIdx[base + k + 1] = (ix + k).coerceIn(0, sw - 1)
                xWt[base + k + 1] = catmullRomWeight(t - k)
            }
        }

        val ry = if (dh > 1) (sh - 1).toFloat() / (dh - 1) else 0f
        val totalStrips = ceil(dh.toFloat() / stripH).toInt().coerceAtLeast(1)

        var yStart = 0
        var stripIdx = 0
        while (yStart < dh) {
            val rows = min(stripH, dh - yStart)
            for (dy in 0 until rows) {
                val y = yStart + dy
                val fy = y * ry
                val iy = floor(fy).toInt()
                val ty = fy - iy
                val y0 = (iy - 1).coerceIn(0, sh - 1) * sw
                val y1 = iy.coerceIn(0, sh - 1) * sw
                val y2 = (iy + 1).coerceIn(0, sh - 1) * sw
                val y3 = (iy + 2).coerceIn(0, sh - 1) * sw
                val wy0 = catmullRomWeight(ty + 1f)
                val wy1 = catmullRomWeight(ty)
                val wy2 = catmullRomWeight(ty - 1f)
                val wy3 = catmullRomWeight(ty - 2f)
                val outRow = dy * dw

                for (x in 0 until dw) {
                    val b = x * 4
                    val i0 = xIdx[b]; val i1 = xIdx[b + 1]; val i2 = xIdx[b + 2]; val i3 = xIdx[b + 3]
                    val wx0 = xWt[b]; val wx1 = xWt[b + 1]; val wx2 = xWt[b + 2]; val wx3 = xWt[b + 3]

                    var a = 0f; var r = 0f; var g = 0f; var bl = 0f
                    // Row 0
                    val p00 = srcPx[y0 + i0]; val p01 = srcPx[y0 + i1]; val p02 = srcPx[y0 + i2]; val p03 = srcPx[y0 + i3]
                    val w0a = wx0 * wy0; val w0b = wx1 * wy0; val w0c = wx2 * wy0; val w0d = wx3 * wy0
                    a += ((p00 ushr 24) and 0xFF) * w0a + ((p01 ushr 24) and 0xFF) * w0b + ((p02 ushr 24) and 0xFF) * w0c + ((p03 ushr 24) and 0xFF) * w0d
                    r += ((p00 shr 16) and 0xFF) * w0a + ((p01 shr 16) and 0xFF) * w0b + ((p02 shr 16) and 0xFF) * w0c + ((p03 shr 16) and 0xFF) * w0d
                    g += ((p00 shr 8) and 0xFF) * w0a + ((p01 shr 8) and 0xFF) * w0b + ((p02 shr 8) and 0xFF) * w0c + ((p03 shr 8) and 0xFF) * w0d
                    bl += (p00 and 0xFF) * w0a + (p01 and 0xFF) * w0b + (p02 and 0xFF) * w0c + (p03 and 0xFF) * w0d

                    // Row 1
                    val p10 = srcPx[y1 + i0]; val p11 = srcPx[y1 + i1]; val p12 = srcPx[y1 + i2]; val p13 = srcPx[y1 + i3]
                    val w1a = wx0 * wy1; val w1b = wx1 * wy1; val w1c = wx2 * wy1; val w1d = wx3 * wy1
                    a += ((p10 ushr 24) and 0xFF) * w1a + ((p11 ushr 24) and 0xFF) * w1b + ((p12 ushr 24) and 0xFF) * w1c + ((p13 ushr 24) and 0xFF) * w1d
                    r += ((p10 shr 16) and 0xFF) * w1a + ((p11 shr 16) and 0xFF) * w1b + ((p12 shr 16) and 0xFF) * w1c + ((p13 shr 16) and 0xFF) * w1d
                    g += ((p10 shr 8) and 0xFF) * w1a + ((p11 shr 8) and 0xFF) * w1b + ((p12 shr 8) and 0xFF) * w1c + ((p13 shr 8) and 0xFF) * w1d
                    bl += (p10 and 0xFF) * w1a + (p11 and 0xFF) * w1b + (p12 and 0xFF) * w1c + (p13 and 0xFF) * w1d

                    // Row 2
                    val p20 = srcPx[y2 + i0]; val p21 = srcPx[y2 + i1]; val p22 = srcPx[y2 + i2]; val p23 = srcPx[y2 + i3]
                    val w2a = wx0 * wy2; val w2b = wx1 * wy2; val w2c = wx2 * wy2; val w2d = wx3 * wy2
                    a += ((p20 ushr 24) and 0xFF) * w2a + ((p21 ushr 24) and 0xFF) * w2b + ((p22 ushr 24) and 0xFF) * w2c + ((p23 ushr 24) and 0xFF) * w2d
                    r += ((p20 shr 16) and 0xFF) * w2a + ((p21 shr 16) and 0xFF) * w2b + ((p22 shr 16) and 0xFF) * w2c + ((p23 shr 16) and 0xFF) * w2d
                    g += ((p20 shr 8) and 0xFF) * w2a + ((p21 shr 8) and 0xFF) * w2b + ((p22 shr 8) and 0xFF) * w2c + ((p23 shr 8) and 0xFF) * w2d
                    bl += (p20 and 0xFF) * w2a + (p21 and 0xFF) * w2b + (p22 and 0xFF) * w2c + (p23 and 0xFF) * w2d

                    // Row 3
                    val p30 = srcPx[y3 + i0]; val p31 = srcPx[y3 + i1]; val p32 = srcPx[y3 + i2]; val p33 = srcPx[y3 + i3]
                    val w3a = wx0 * wy3; val w3b = wx1 * wy3; val w3c = wx2 * wy3; val w3d = wx3 * wy3
                    a += ((p30 ushr 24) and 0xFF) * w3a + ((p31 ushr 24) and 0xFF) * w3b + ((p32 ushr 24) and 0xFF) * w3c + ((p33 ushr 24) and 0xFF) * w3d
                    r += ((p30 shr 16) and 0xFF) * w3a + ((p31 shr 16) and 0xFF) * w3b + ((p32 shr 16) and 0xFF) * w3c + ((p33 shr 16) and 0xFF) * w3d
                    g += ((p30 shr 8) and 0xFF) * w3a + ((p31 shr 8) and 0xFF) * w3b + ((p32 shr 8) and 0xFF) * w3c + ((p33 shr 8) and 0xFF) * w3d
                    bl += (p30 and 0xFF) * w3a + (p31 and 0xFF) * w3b + (p32 and 0xFF) * w3c + (p33 and 0xFF) * w3d

                    stripBuf[outRow + x] = (a.roundToInt().coerceIn(0, 255) shl 24) or
                        (r.roundToInt().coerceIn(0, 255) shl 16) or
                        (g.roundToInt().coerceIn(0, 255) shl 8) or
                        bl.roundToInt().coerceIn(0, 255)
                }
            }
            dst.setPixels(stripBuf, 0, dw, 0, yStart, dw, rows)
            yStart += rows
            stripIdx++
            onProgress?.invoke((stripIdx.toFloat() / totalStrips).coerceIn(0f, 1f) * if (restoreAndSharpen) 0.85f else 1f)
        }

        if (!restoreAndSharpen) {
            onProgress?.invoke(1f)
            return dst
        }

        // Pure adaptive unsharp mask restores crisp detail after bicubic resampling without blurring interior RGB
        val sharpened = ImageProcessor.deblurAndClean(dst, strength = if (scale >= 4) 0.52f else 0.40f, denoise = false)
        dst.recycle()
        onProgress?.invoke(1f)
        return sharpened
    }

    /** Catmull-Rom cubic interpolation kernel (a = -0.5). */
    private fun catmullRomWeight(x: Float): Float {
        val ax = if (x < 0f) -x else x
        return when {
            ax <= 1f -> (1.5f * ax - 2.5f) * ax * ax + 1f
            ax < 2f -> ((-0.5f * ax + 2.5f) * ax - 4f) * ax + 2f
            else -> 0f
        }
    }
}
