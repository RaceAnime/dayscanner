package com.dayscanner.app.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Canvas
import android.graphics.Paint
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 100% offline on-device portrait background removal powered by ML Kit Selfie
 * Segmentation. Generates a crisp alpha cutout PNG so users can swap solid
 * passport background colors (White, Light Blue, Blue, Red, Gray, Transparent)
 * instantly without re-running segmentation.
 */
object BgRemover {

    private val segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        Segmentation.getClient(options)
    }

    /**
     * Returns a transparent ARGB_8888 cutout bitmap with smooth feathered edges.
     */
    suspend fun removeBackgroundToTransparent(source: Bitmap): Bitmap {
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

        val conf = FloatArray(mw * mh)
        for (i in conf.indices) {
            conf[i] = buf.float
        }

        val outPixels = IntArray(w * h)
        source.getPixels(outPixels, 0, w, 0, 0, w, h)

        for (y in 0 until h) {
            val fy = (y.toFloat() / h) * (mh - 1)
            val y0 = fy.toInt().coerceIn(0, mh - 1)
            val y1 = (y0 + 1).coerceIn(0, mh - 1)
            val wy = fy - y0
            for (x in 0 until w) {
                val fx = (x.toFloat() / w) * (mw - 1)
                val x0 = fx.toInt().coerceIn(0, mw - 1)
                val x1 = (x0 + 1).coerceIn(0, mw - 1)
                val wx = fx - x0

                // Bilinear interpolation for smooth edges (zero jagged aliasing)
                val c00 = conf[y0 * mw + x0]
                val c10 = conf[y0 * mw + x1]
                val c01 = conf[y1 * mw + x0]
                val c11 = conf[y1 * mw + x1]
                val top = c00 + (c10 - c00) * wx
                val bot = c01 + (c11 - c01) * wx
                val prob = top + (bot - top) * wy

                // Soft alpha ramp around threshold for natural hair edges
                val alphaF = ((prob - 0.30f) / 0.42f).coerceIn(0f, 1f)
                val idx = y * w + x
                val px = outPixels[idx]
                val origA = (px ushr 24) and 0xFF
                val a = (origA * alphaF).toInt().coerceIn(0, 255)
                outPixels[idx] = (a shl 24) or (px and 0x00FFFFFF)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Composites a portrait bitmap (transparent cutout or normal) over [bgColor],
     * or leaves transparent when [bgColor] == Color.TRANSPARENT, and applies
     * optional brightness (-80..80) and saturation (0..2f).
     */
    fun composeWithBgAndTone(
        src: Bitmap,
        bgColor: Int,
        brightness: Float = 0f,
        saturation: Float = 1f
    ): Bitmap {
        val toned = if (brightness != 0f || saturation != 1f) {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val cm = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) }
            val bMat = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, brightness,
                    0f, 1f, 0f, 0f, brightness,
                    0f, 0f, 1f, 0f, brightness,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(bMat)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
            Canvas(out).drawBitmap(src, 0f, 0f, paint)
            out
        } else src

        if (bgColor == Color.TRANSPARENT) {
            return if (toned == src) src.copy(Bitmap.Config.ARGB_8888, false) else toned
        }

        val result = Bitmap.createBitmap(toned.width, toned.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(bgColor)
        canvas.drawBitmap(toned, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (toned != src) toned.recycle()
        return result
    }
}
