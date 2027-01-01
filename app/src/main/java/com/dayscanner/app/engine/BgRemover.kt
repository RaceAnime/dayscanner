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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 100% offline on-device portrait background remover with studio-grade edge refinement.
 *
 * Exact 7-step full-resolution pipeline (never blurs foreground RGB of face/eyes/hair!):
 *  1. Smooth Bilinear Upscale of ML Kit Selfie Segmentation float mask to FULL photo resolution.
 *  2. Edge-Aware Joint Bilateral Filter on the upscaled mask guided by the original RGB photo
 *     (eliminates stair-stepping while keeping ear, jawline, hair & shoulder contours razor-tight).
 *  3. Full-Res Soft Erosion / Choke (1–2 px inward) shaves off leftover pixelated background fringe.
 *  4. Soft Alpha Ramp via smoothstep(low, high, m) — zero hard binary 0/255 cutoff.
 *  5. Anti-Aliased Gaussian Feathering (~1–1.5 px radius scaled to width) strictly on the narrow
 *     alpha transition band (0.005..0.995).
 *  6. Inward Color Decontamination (Despill): replaces semi-transparent boundary RGB with nearby
 *     opaque foreground RGB + suppresses strong background spill (no blue/dark halo on white BG).
 *  7. Clean ARGB_8888 compositing onto solid background color — interior RGB stays 100% untouched!
 */
object BgRemover {

    data class CutoutStats(
        val inputW: Int,
        val inputH: Int,
        val maskW: Int,
        val maskH: Int
    )

    data class CutoutResult(
        val bitmap: Bitmap,
        val stats: CutoutStats
    )

    enum class CutoutMode(
        val id: String,
        val label: String,
        val low: Float,
        val high: Float,
        val erodeRadius: Int,
        val despillStrength: Float
    ) {
        SOFT("soft", "Soft", 0.30f, 0.70f, 1, 0.45f),
        AUTO("auto", "Auto", 0.40f, 0.74f, 1, 0.70f),
        TIGHT("tight", "Tight", 0.50f, 0.80f, 2, 0.90f);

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

    suspend fun removeBackgroundToTransparent(
        source: Bitmap,
        mode: CutoutMode = CutoutMode.AUTO
    ): Bitmap = removeBackgroundWithStats(source, mode).bitmap

    /**
     * Returns a clean, halo-free transparent ARGB_8888 cutout bitmap at FULL source resolution
     * alongside input/mask dimensions for transparency and verification.
     */
    suspend fun removeBackgroundWithStats(
        source: Bitmap,
        mode: CutoutMode = CutoutMode.AUTO
    ): CutoutResult {
        val argbSrc = if (source.config == Bitmap.Config.ARGB_8888) source
        else source.copy(Bitmap.Config.ARGB_8888, false)

        val mask = suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(argbSrc, 0)
            segmenter.process(input)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { err -> cont.resumeWithException(err) }
        }

        val w = argbSrc.width
        val h = argbSrc.height
        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer
        buf.rewind()

        val rawConf = FloatArray(mw * mh)
        for (i in rawConf.indices) {
            rawConf[i] = buf.float.coerceIn(0f, 1f)
        }

        // Largest-connected-component filter on the raw mask removes stray floating wall/frame blobs
        val keepRaw = largestComponentKeepMask(rawConf, mw, mh, threshold = (mode.low - 0.10f).coerceAtLeast(0.18f))
        if (keepRaw != null) {
            for (i in rawConf.indices) {
                if (!keepRaw[i]) rawConf[i] = 0f
            }
        }

        // Extract FULL-resolution original RGB pixels (never blurred or modified in the interior!)
        val srcPixels = IntArray(w * h)
        argbSrc.getPixels(srcPixels, 0, w, 0, 0, w, h)
        if (argbSrc !== source) argbSrc.recycle()

        // Step 1: Smooth bilinear upscale of the raw float probability mask to FULL image resolution (w x h)
        val upscaledMask = upscaleMaskBilinear(rawConf, mw, mh, w, h)

        // Step 2: Edge-aware joint bilateral filter on the upscaled mask guided by the original RGB photo
        //         (stops stair-stepping along shoulder slope, ear & jawline while locking to real edges!)
        val guideRadius = (max(w, h) / 480f).roundToInt().coerceIn(2, 4)
        val guidedMask = jointBilateralRefineMask(upscaledMask, srcPixels, w, h, radius = guideRadius)

        // Step 3: Full-resolution soft erosion / choke (1–2 px inward) shaves off leftover BG fringe pixels
        val chokedMask = softErodeMask(guidedMask, w, h, radius = mode.erodeRadius)

        // Sample median background RGB from confident background pixels (for mild spill detection only)
        val bgRs = ArrayList<Int>(512)
        val bgGs = ArrayList<Int>(512)
        val bgBs = ArrayList<Int>(512)
        val stepY = max(1, h / 40)
        val stepX = max(1, w / 40)
        var sy = 0
        while (sy < h) {
            val rowOff = sy * w
            var sx = 0
            while (sx < w) {
                if (chokedMask[rowOff + sx] < 0.10f) {
                    val px = srcPixels[rowOff + sx]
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

        // Step 3b: Remove stuck/trapped white or gray background pockets near ears, hairline, neck & collar!
        if (hasBgModel) {
            clearTrappedBackgroundPockets(
                mask = chokedMask,
                rgb = srcPixels,
                w = w,
                h = h,
                bgR = bgR,
                bgG = bgG,
                bgB = bgB,
                despillStrength = mode.despillStrength
            )
        }

        // Step 4: Soft alpha ramp via smoothstep(low, high, m) — zero hard binary threshold!
        val alphaBuf = FloatArray(w * h)
        val rampSpan = (mode.high - mode.low).coerceAtLeast(0.14f)
        for (i in alphaBuf.indices) {
            var prob = chokedMask[i]
            if (hasBgModel && prob in (mode.low - 0.06f)..0.82f) {
                val px = srcPixels[i]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val dr = (r - bgR).toFloat()
                val dg = (g - bgG).toFloat()
                val db = (b - bgB).toFloat()
                val dist = sqrt(dr * dr + dg * dg + db * db)
                val simCut = 38f + mode.despillStrength * 28f
                if (dist < simCut) {
                    val suppress = (1f - dist / simCut) * mode.despillStrength *
                        (1f - ((prob - mode.low) / 0.45f).coerceIn(0f, 1f))
                    prob = (prob - suppress * 0.42f).coerceAtLeast(0f)
                }
            }
            val t = ((prob - mode.low) / rampSpan).coerceIn(0f, 1f)
            alphaBuf[i] = t * t * (3f - 2f * t)
        }

        // Step 5: Subtle anti-aliased Gaussian feather strictly on the narrow alpha transition band
        //         (~1–1.5 px radius scaled slightly to width; NEVER touches RGB pixels!)
        val featherPasses = if (w >= 1400) 2 else 1
        var featheredAlpha = alphaBuf
        repeat(featherPasses) {
            featheredAlpha = featherAlphaEdgeBand(featheredAlpha, w, h)
        }

        // Step 6: Inward color decontamination (despill) ONLY on semi-transparent boundary pixels
        //         (0.02 < alpha < 0.96). Interior opaque RGB pixels are copied BIT-FOR-BIT untouched!
        val outPixels = IntArray(w * h)
        val searchR = if (w >= 1400) 5 else 3
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val px = srcPixels[idx]
                val origA = (px ushr 24) and 0xFF
                val aF = featheredAlpha[idx]
                val a = (origA * aF).roundToInt().coerceIn(0, 255)
                if (a < 3) {
                    outPixels[idx] = 0
                } else if (aF >= 0.96f) {
                    // Fully opaque interior pixel — copy RGB 100% untouched (zero blur, zero shift!)
                    outPixels[idx] = (a shl 24) or (px and 0x00FFFFFF)
                } else {
                    var r = ((px shr 16) and 0xFF).toFloat()
                    var g = ((px shr 8) and 0xFF).toFloat()
                    var b = (px and 0xFF).toFloat()

                    // Pull inward color from nearby confident opaque foreground pixels
                    var sumR = 0f
                    var sumG = 0f
                    var sumB = 0f
                    var sumW = 0f
                    val yMin = max(0, y - searchR)
                    val yMax = min(h - 1, y + searchR)
                    val xMin = max(0, x - searchR)
                    val xMax = min(w - 1, x + searchR)
                    var ny = yMin
                    while (ny <= yMax) {
                        val nRow = ny * w
                        var nx = xMin
                        while (nx <= xMax) {
                            val na = featheredAlpha[nRow + nx]
                            if (na >= 0.92f) {
                                val distSq = ((nx - x) * (nx - x) + (ny - y) * (ny - y)).toFloat()
                                val wt = na / (1f + distSq)
                                val npx = srcPixels[nRow + nx]
                                sumR += ((npx shr 16) and 0xFF) * wt
                                sumG += ((npx shr 8) and 0xFF) * wt
                                sumB += (npx and 0xFF) * wt
                                sumW += wt
                            }
                            nx++
                        }
                        ny++
                    }

                    if (sumW > 0f) {
                        val fgR = sumR / sumW
                        val fgG = sumG / sumW
                        val fgB = sumB / sumW
                        // Blend toward clean inward foreground color strongest near outer fringe
                        val pull = ((1f - aF) * mode.despillStrength).coerceIn(0f, 0.85f)
                        r = r * (1f - pull) + fgR * pull
                        g = g * (1f - pull) + fgG * pull
                        b = b * (1f - pull) + fgB * pull
                    } else if (hasBgModel && aF < 0.78f) {
                        val inv = ((1f - aF) * 0.55f).coerceAtMost(0.50f)
                        val denom = (1f - inv).coerceAtLeast(0.50f)
                        r = (r - bgR * inv) / denom
                        g = (g - bgG * inv) / denom
                        b = (b - bgB * inv) / denom
                    }

                    val ri = r.roundToInt().coerceIn(0, 255)
                    val gi = g.roundToInt().coerceIn(0, 255)
                    val bi = b.roundToInt().coerceIn(0, 255)
                    outPixels[idx] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        return CutoutResult(out, CutoutStats(w, h, mw, mh))
    }

    /** Smooth bilinear interpolation upscaling float mask (mw x mh) -> (dstW x dstH). */
    private fun upscaleMaskBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        if (sw == dw && sh == dh) return src.copyOf()
        val dst = FloatArray(dw * dh)
        val scaleX = if (dw > 1) (sw - 1).toFloat() / (dw - 1) else 0f
        val scaleY = if (dh > 1) (sh - 1).toFloat() / (dh - 1) else 0f
        for (y in 0 until dh) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(sh - 1, y0 + 1)
            val wy = fy - y0
            val r0 = y0 * sw
            val r1 = y1 * sw
            val dr = y * dw
            for (x in 0 until dw) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(sw - 1, x0 + 1)
                val wx = fx - x0
                val top = src[r0 + x0] + (src[r0 + x1] - src[r0 + x0]) * wx
                val bot = src[r1 + x0] + (src[r1 + x1] - src[r1 + x0]) * wx
                dst[dr + x] = top + (bot - top) * wy
            }
        }
        return dst
    }

    /**
     * Removes trapped white/gray/wall background pockets clinging around ears, hair wisps,
     * neck & collar using a soft color-distance flood from outer background pixels.
     */
    private fun clearTrappedBackgroundPockets(
        mask: FloatArray,
        rgb: IntArray,
        w: Int,
        h: Int,
        bgR: Int,
        bgG: Int,
        bgB: Int,
        despillStrength: Float
    ) {
        val tol = 34f + despillStrength * 26f
        val queue = ArrayDeque<Int>(w * 2)
        val visited = BooleanArray(w * h)

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                val isBorder = y == 0 || y == h - 1 || x == 0 || x == w - 1
                if (mask[idx] < 0.08f && (isBorder || (x % 6 == 0 && y % 6 == 0))) {
                    val px = rgb[idx]
                    val dr = ((px shr 16) and 0xFF) - bgR
                    val dg = ((px shr 8) and 0xFF) - bgG
                    val db = (px and 0xFF) - bgB
                    if (sqrt((dr * dr + dg * dg + db * db).toFloat()) < tol * 1.15f) {
                        visited[idx] = true
                        queue.add(idx)
                    }
                }
            }
        }

        var ops = 0
        val maxOps = (w * h) / 2
        while (queue.isNotEmpty() && ops < maxOps) {
            val p = queue.removeFirst()
            ops++
            val px = rgb[p]
            val dr = ((px shr 16) and 0xFF) - bgR
            val dg = ((px shr 8) and 0xFF) - bgG
            val db = (px and 0xFF) - bgB
            val dist = sqrt((dr * dr + dg * dg + db * db).toFloat())
            val softFade = (dist / tol).coerceIn(0f, 1f)
            if (mask[p] < 0.84f) mask[p] *= softFade * softFade

            val x = p % w
            val y = p / w
            if (x > 0 && !visited[p - 1] && mask[p - 1] < 0.84f) {
                val n = rgb[p - 1]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p - 1] = true; queue.add(p - 1) }
            }
            if (x + 1 < w && !visited[p + 1] && mask[p + 1] < 0.84f) {
                val n = rgb[p + 1]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p + 1] = true; queue.add(p + 1) }
            }
            if (y > 0 && !visited[p - w] && mask[p - w] < 0.84f) {
                val n = rgb[p - w]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p - w] = true; queue.add(p - w) }
            }
            if (y + 1 < h && !visited[p + w] && mask[p + w] < 0.84f) {
                val n = rgb[p + w]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p + w] = true; queue.add(p + w) }
            }
        }
    }

    /**
     * Fast edge-aware joint bilateral filter on the upscaled float mask, guided strictly by
     * the original RGB photo. Only processes uncertain edge pixels (0.01 < m < 0.99 or neighbors
     * differ) so interior & background stay blazing fast while jagged contours snap cleanly!
     */
    private fun jointBilateralRefineMask(
        mask: FloatArray,
        rgb: IntArray,
        w: Int,
        h: Int,
        radius: Int
    ): FloatArray {
        val out = mask.copyOf()
        val sigmaColorSq2 = 2f * 26f * 26f // tight RGB color affinity locks to clothing/skin/hair edge
        val sigmaSpaceSq2 = 2f * (radius * 0.85f) * (radius * 0.85f)
        val stride = 1
        // Precompute spatial Gaussian weights
        val side = radius * 2 + 1
        val spaceW = FloatArray(side * side)
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                spaceW[(dy + radius) * side + (dx + radius)] =
                    exp(-((dx * dx + dy * dy) / sigmaSpaceSq2)).toFloat()
            }
        }

        for (y in 0 until h) {
            val row = y * w
            val yMin = max(0, y - radius)
            val yMax = min(h - 1, y + radius)
            for (x in 0 until w) {
                val idx = row + x
                val c = mask[idx]
                // Fast skip confident solid interior or pure empty background
                if (c < 0.008f || c > 0.992f) {
                    // Check quick immediate neighbors so thin edge borders still get smoothed
                    val l = if (x > 0) mask[idx - 1] else c
                    val r = if (x + 1 < w) mask[idx + 1] else c
                    val u = if (y > 0) mask[idx - w] else c
                    val d = if (y + 1 < h) mask[idx + w] else c
                    if (abs(l - c) < 0.03f && abs(r - c) < 0.03f && abs(u - c) < 0.03f && abs(d - c) < 0.03f) {
                        continue
                    }
                }
                val cp = rgb[idx]
                val cr = (cp shr 16) and 0xFF
                val cg = (cp shr 8) and 0xFF
                val cb = cp and 0xFF

                var sum = 0f
                var wSum = 0f
                var ny = yMin
                while (ny <= yMax) {
                    val nRow = ny * w
                    val swOff = (ny - y + radius) * side
                    var nx = max(0, x - radius)
                    val xMax = min(w - 1, x + radius)
                    while (nx <= xMax) {
                        val np = rgb[nRow + nx]
                        val dr = ((np shr 16) and 0xFF) - cr
                        val dg = ((np shr 8) and 0xFF) - cg
                        val db = (np and 0xFF) - cb
                        val cDistSq = (dr * dr + dg * dg + db * db).toFloat()
                        val wt = spaceW[swOff + (nx - x + radius)] * exp(-(cDistSq / sigmaColorSq2)).toFloat()
                        sum += mask[nRow + nx] * wt
                        wSum += wt
                        nx += stride
                    }
                    ny += stride
                }
                out[idx] = if (wSum > 0f) (sum / wSum).coerceIn(0f, 1f) else c
            }
        }
        return out
    }

    /** Soft inward erosion/choke strictly on the non-core mask band to shave off leftover fringe pixels. */
    private fun softErodeMask(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        if (radius <= 0) return src
        val out = src.copyOf()
        for (y in 0 until h) {
            val row = y * w
            val yMin = max(0, y - radius)
            val yMax = min(h - 1, y + radius)
            for (x in 0 until w) {
                val idx = row + x
                val c = src[idx]
                if (c <= 0.005f || c >= 0.995f) continue
                var minV = c
                var ny = yMin
                while (ny <= yMax) {
                    val nRow = ny * w
                    var nx = max(0, x - radius)
                    val xMax = min(w - 1, x + radius)
                    while (nx <= xMax) {
                        val v = src[nRow + nx]
                        if (v < minV) minV = v
                        nx++
                    }
                    ny++
                }
                // Soft blend preserves smooth anti-aliasing while pulling fringe inward by ~1–2 px
                out[idx] = minV * 0.58f + c * 0.42f
            }
        }
        return out
    }

    /** Subtle 3x3 Gaussian anti-aliasing strictly on the narrow alpha transition band (0.005..0.995). */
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
        sizes.add(0)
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
     * Composites portrait onto [bgColor] with optional tone adjustments & crisp unsharp mask.
     * IMPORTANT: `denoise = false` preserves razor-sharp eyes, eyebrows & hair texture (zero RGB blur!).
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
        val b = if (autoEnhance) brightness + 8f else brightness
        val c = if (autoEnhance) (contrast * 1.10f).coerceIn(0.6f, 1.8f) else contrast
        val s = if (autoEnhance) (saturation * 1.06f).coerceIn(0f, 2f) else saturation
        val sh = if (autoEnhance) max(sharpness, 0.35f) else sharpness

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

        // Pure unsharp mask (denoise = false) keeps skin, eyes, eyebrows & hair razor sharp!
        if (sh > 0.02f) {
            val sharp = ImageProcessor.deblurAndClean(working, strength = sh.coerceIn(0f, 1f), denoise = false)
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

    fun applySharpen(src: Bitmap, amount: Float): Bitmap =
        ImageProcessor.deblurAndClean(src, strength = amount.coerceIn(0f, 1f), denoise = false)
}
