package com.dayscanner.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 100% offline on-device portrait background remover with studio-grade matting & edge refinement.
 *
 * Primary model:
 *  - ORMBG INT8 (`assets/models/ormbg_int8.onnx`, 44.32 MB, Apache-2.0, 1024×1024) on ONNX Runtime.
 *  - Lightweight offline fallback: ML Kit Selfie Segmentation (only if ORMBG fails to load/run).
 *
 * Full-resolution edge refinement pipeline (never blurs foreground RGB of face/eyes/hair!):
 *  1. High-resolution continuous soft alpha matte inference (1024×1024) off UI thread.
 *  2. Detached background / noise island cleanup outside the main person silhouette.
 *  3. Smooth bilinear upscale to FULL native photo resolution (zero nearest-neighbor).
 *  4. Local Foreground vs. Background CIE-Lab color-similarity refinement strictly inside the
 *     uncertain boundary band around ears, hairline, beard, jawline & neck (suppresses dark
 *     doorway / brown gate chunks stuck behind the head without eating actual dark hair!).
 *  5. Edge-aware Joint Bilateral Filter strictly on the alpha channel guided by full-res RGB.
 *  6. Soft erosion/choke + smoothstep ramp (Soft / Auto / Tight) + trapped-pocket flood cleanup.
 *  7. Narrow-band 3×3 Gaussian anti-aliasing strictly on the transition band (0.005..0.995).
 *  8. Inward color decontamination (despill) on semi-transparent fringe pixels — zero halo on
 *     White, Blue, Red, Gray, and Black backgrounds while interior RGB stays bit-for-bit untouched!
 */
object BgRemover {

    data class CutoutStats(
        val inputW: Int,
        val inputH: Int,
        val maskW: Int,
        val maskH: Int,
        val engineName: String = "ORMBG INT8 (1024)",
        val inferenceMs: Long = 0L,
        val fallbackNote: String? = null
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
        val despillStrength: Float,
        val labStrength: Float
    ) {
        SOFT("soft", "Soft", 0.24f, 0.68f, 0, 0.48f, 0.45f),
        AUTO("auto", "Auto", 0.34f, 0.72f, 1, 0.72f, 0.78f),
        TIGHT("tight", "Tight", 0.46f, 0.78f, 2, 0.92f, 1.00f);

        companion object {
            fun fromId(id: String): CutoutMode = entries.firstOrNull { it.id == id } ?: AUTO
        }
    }

    @Volatile private var appContext: Context? = null
    @Volatile private var primaryEngine: OrmbgOnnxEngine? = null
    @Volatile private var fallbackEngine: MlKitSelfieFallbackEngine? = null

    /** Fast sRGB [0..255] -> linear [0..1] lookup table for CIE-Lab color comparison. */
    private val srgbToLinear = FloatArray(256) { i ->
        val c = i / 255f
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun getPrimaryEngine(): OrmbgOnnxEngine? {
        val ctx = appContext ?: return null
        return primaryEngine ?: synchronized(this) {
            primaryEngine ?: OrmbgOnnxEngine(ctx).also { primaryEngine = it }
        }
    }

    private fun getFallbackEngine(): MlKitSelfieFallbackEngine {
        return fallbackEngine ?: synchronized(this) {
            fallbackEngine ?: MlKitSelfieFallbackEngine().also { fallbackEngine = it }
        }
    }

    /** Frees cached ONNX Runtime native session memory when the app goes to background under pressure. */
    fun releaseModelMemory() {
        primaryEngine?.close()
    }

    suspend fun removeBackgroundToTransparent(
        source: Bitmap,
        mode: CutoutMode = CutoutMode.AUTO
    ): Bitmap = removeBackgroundWithStats(source, mode).bitmap

    /**
     * Runs the primary bundled offline matting model (ORMBG INT8 1024×1024) with automatic
     * offline fallback to ML Kit Selfie Segmentation if ORMBG cannot initialize on this device.
     */
    suspend fun removeBackgroundWithStats(
        source: Bitmap,
        mode: CutoutMode = CutoutMode.AUTO,
        forceFallback: Boolean = false
    ): CutoutResult {
        val argbSrc = if (source.config == Bitmap.Config.ARGB_8888) source
        else source.copy(Bitmap.Config.ARGB_8888, false)

        val ormbg = if (!forceFallback) getPrimaryEngine() else null
        val prevCrashStage = ormbg?.checkPreviousNativeCrashStage()

        val matte: RawAlphaMatte = if (!forceFallback && ormbg != null && prevCrashStage == null) {
            runCatching { ormbg.predictAlphaMatte(argbSrc) }
                .getOrElse { err ->
                    val fb = getFallbackEngine().predictAlphaMatte(argbSrc)
                    RawAlphaMatte(
                        alpha = fb.alpha,
                        width = fb.width,
                        height = fb.height,
                        engineName = fb.engineName,
                        inferenceMs = fb.inferenceMs,
                        fallbackNote = "ORMBG err: ${err.javaClass.simpleName}"
                    )
                }
        } else {
            val fb = getFallbackEngine().predictAlphaMatte(argbSrc)
            val note = if (prevCrashStage != null) "Safe mode (prev crash @ $prevCrashStage)" else null
            RawAlphaMatte(
                alpha = fb.alpha,
                width = fb.width,
                height = fb.height,
                engineName = fb.engineName,
                inferenceMs = fb.inferenceMs,
                fallbackNote = note
            )
        }

        val w = argbSrc.width
        val h = argbSrc.height
        val mw = matte.width
        val mh = matte.height
        val rawConf = matte.alpha

        // Step 2: Detached background / noise island cleanup on raw probability mask
        val keepRaw = largestComponentKeepMask(
            rawConf,
            mw,
            mh,
            threshold = (mode.low - 0.08f).coerceAtLeast(0.16f)
        )
        if (keepRaw != null) {
            for (i in rawConf.indices) {
                if (!keepRaw[i]) rawConf[i] = 0f
            }
        }

        // Extract FULL-resolution original RGB pixels (never blurred or modified in the interior!)
        val srcPixels = IntArray(w * h)
        argbSrc.getPixels(srcPixels, 0, w, 0, 0, w, h)
        if (argbSrc !== source) argbSrc.recycle()

        // Step 3: Smooth bilinear upscale of continuous soft matte to FULL native resolution
        val upscaledMask = upscaleMaskBilinear(rawConf, mw, mh, w, h)

        // Step 4: Local Foreground vs. Background CIE-Lab color-similarity refinement strictly in the
        //         uncertain boundary band around ears, hairline, beard, jawline & neck.
        //         Suppresses dark doorway / brown gate chunks stuck behind the head while preserving
        //         real dark hair and warm skin contours.
        val colorRefinedMask = refineBoundaryByLocalLabSimilarity(
            mask = upscaledMask,
            rgb = srcPixels,
            w = w,
            h = h,
            strength = mode.labStrength
        )

        // Step 5: Edge-aware joint bilateral filter strictly on the alpha mask guided by RGB photo
        val guideRadius = (max(w, h) / 520f).roundToInt().coerceIn(2, 4)
        val guidedMask = jointBilateralRefineMask(colorRefinedMask, srcPixels, w, h, radius = guideRadius)

        // Step 6: Soft inward erosion/choke (0–2 px) shaves off leftover BG fringe pixels
        val chokedMask = softErodeMask(guidedMask, w, h, radius = mode.erodeRadius)

        // Sample median background RGB from confident background pixels (for trapped-pocket flood + spill fallback)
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
                if (chokedMask[rowOff + sx] < 0.08f) {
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

        // Remove trapped white/gray/doorway pockets clinging around ears, hair wisps, neck & collar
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

        // Smoothstep soft alpha ramp — zero hard binary 0/255 cutoff!
        val alphaBuf = FloatArray(w * h)
        val rampSpan = (mode.high - mode.low).coerceAtLeast(0.16f)
        for (i in alphaBuf.indices) {
            var prob = chokedMask[i]
            if (hasBgModel && prob in (mode.low - 0.05f)..0.78f) {
                val px = srcPixels[i]
                val dr = (((px shr 16) and 0xFF) - bgR).toFloat()
                val dg = (((px shr 8) and 0xFF) - bgG).toFloat()
                val db = ((px and 0xFF) - bgB).toFloat()
                val dist = sqrt(dr * dr + dg * dg + db * db)
                val simCut = 34f + mode.despillStrength * 24f
                if (dist < simCut) {
                    val suppress = (1f - dist / simCut) * mode.despillStrength *
                        (1f - ((prob - mode.low) / 0.42f).coerceIn(0f, 1f))
                    prob = (prob - suppress * 0.36f).coerceAtLeast(0f)
                }
            }
            val t = ((prob - mode.low) / rampSpan).coerceIn(0f, 1f)
            alphaBuf[i] = t * t * (3f - 2f * t)
        }

        // Step 7: Subtle anti-aliased Gaussian feather strictly on the narrow alpha transition band
        val featherPasses = if (w >= 1400) 2 else 1
        var featheredAlpha = alphaBuf
        repeat(featherPasses) {
            featheredAlpha = featherAlphaEdgeBand(featheredAlpha, w, h)
        }

        // Step 8: Inward color decontamination (despill) ONLY on semi-transparent boundary pixels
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
                        val pull = ((1f - aF) * mode.despillStrength).coerceIn(0f, 0.88f)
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
        return CutoutResult(
            bitmap = out,
            stats = CutoutStats(
                inputW = w,
                inputH = h,
                maskW = mw,
                maskH = mh,
                engineName = matte.engineName,
                inferenceMs = matte.inferenceMs,
                fallbackNote = matte.fallbackNote
            )
        )
    }

    /**
     * Local Foreground vs. Background CIE-Lab color-similarity refinement.
     *
     * Runs strictly inside the uncertain boundary band (0.06 < m < 0.90) around ears, hairline,
     * beard, jawline & neck. Compares each candidate pixel in perceptual CIE-Lab space against:
     *   - local inner foreground swatches (m >= 0.88 — captures dark hair, skin, beard, collar)
     *   - local outer background swatches (m <= 0.14 — captures dark doorway, brown shutter, wall)
     * Smoothly suppresses pixels that strongly match the outer background cluster while staying
     * clearly separated from local inner foreground, eliminating stuck chunks behind ears/hair
     * without eating into actual dark hair!
     */
    private fun refineBoundaryByLocalLabSimilarity(
        mask: FloatArray,
        rgb: IntArray,
        w: Int,
        h: Int,
        strength: Float
    ): FloatArray {
        if (strength <= 0.01f) return mask
        val out = mask.copyOf()

        val radius = (max(w, h) / 48f).roundToInt().coerceIn(16, 40)
        val stride = max(2, radius / 5)
        val maxSamples = 14
        val fgL = FloatArray(maxSamples); val fgA = FloatArray(maxSamples); val fgB = FloatArray(maxSamples)
        val bgL = FloatArray(maxSamples); val bgA = FloatArray(maxSamples); val bgB = FloatArray(maxSamples)

        // Thresholds in CIE-Lab Delta-E units (tuned carefully so dark hair next to dark doorway stays safe)
        val bgMatchMax = 16f + strength * 10f      // must genuinely match local outer BG cluster
        val sepMargin = 10f - strength * 3.5f      // dFg must clearly exceed dBg
        val fgSafeCut = 9.5f                       // never suppress if pixel closely matches inner FG hair/skin

        for (y in 0 until h) {
            val row = y * w
            val yMin = max(0, y - radius)
            val yMax = min(h - 1, y + radius)
            for (x in 0 until w) {
                val idx = row + x
                val m = mask[idx]
                if (m <= 0.06f || m >= 0.90f) continue

                val xMin = max(0, x - radius)
                val xMax = min(w - 1, x + radius)

                var fgCount = 0
                var bgCount = 0
                var ny = yMin
                while (ny <= yMax && (fgCount < maxSamples || bgCount < maxSamples)) {
                    val nRow = ny * w
                    var nx = xMin
                    while (nx <= xMax) {
                        val nIdx = nRow + nx
                        val nm = mask[nIdx]
                        if (nm >= 0.88f && fgCount < maxSamples) {
                            val px = rgb[nIdx]
                            val l = srgbToLinear[(px shr 16) and 0xFF]
                            val g = srgbToLinear[(px shr 8) and 0xFF]
                            val b = srgbToLinear[px and 0xFF]
                            fgL[fgCount] = rgbLinearToL(l, g, b)
                            fgA[fgCount] = rgbLinearToA(l, g, b)
                            fgB[fgCount] = rgbLinearToB(l, g, b)
                            fgCount++
                        } else if (nm <= 0.14f && bgCount < maxSamples) {
                            val px = rgb[nIdx]
                            val l = srgbToLinear[(px shr 16) and 0xFF]
                            val g = srgbToLinear[(px shr 8) and 0xFF]
                            val b = srgbToLinear[px and 0xFF]
                            bgL[bgCount] = rgbLinearToL(l, g, b)
                            bgA[bgCount] = rgbLinearToA(l, g, b)
                            bgB[bgCount] = rgbLinearToB(l, g, b)
                            bgCount++
                        }
                        if (fgCount >= maxSamples && bgCount >= maxSamples) break
                        nx += stride
                    }
                    ny += stride
                }

                if (fgCount < 3 || bgCount < 3) continue

                val cpx = rgb[idx]
                val cr = srgbToLinear[(cpx shr 16) and 0xFF]
                val cg = srgbToLinear[(cpx shr 8) and 0xFF]
                val cb = srgbToLinear[cpx and 0xFF]
                val cL = rgbLinearToL(cr, cg, cb)
                val cA = rgbLinearToA(cr, cg, cb)
                val cB = rgbLinearToB(cr, cg, cb)

                var minFgSq = Float.MAX_VALUE
                for (i in 0 until fgCount) {
                    val dl = cL - fgL[i]; val da = cA - fgA[i]; val db = cB - fgB[i]
                    val dSq = dl * dl + da * da + db * db
                    if (dSq < minFgSq) minFgSq = dSq
                }
                val dFg = sqrt(minFgSq)
                if (dFg < fgSafeCut) continue // strongly matches local inner hair/skin/collar — protect!

                var minBgSq = Float.MAX_VALUE
                for (i in 0 until bgCount) {
                    val dl = cL - bgL[i]; val da = cA - bgA[i]; val db = cB - bgB[i]
                    val dSq = dl * dl + da * da + db * db
                    if (dSq < minBgSq) minBgSq = dSq
                }
                val dBg = sqrt(minBgSq)

                val diff = dFg - dBg
                if (dBg < bgMatchMax && diff > sepMargin) {
                    val bgConfidence = (1f - dBg / bgMatchMax).coerceIn(0f, 1f)
                    val marginConfidence = ((diff - sepMargin) / 14f).coerceIn(0f, 1f)
                    val bandWeight = (1f - (m - 0.15f) / 0.78f).coerceIn(0.20f, 1f)
                    val suppress = (bgConfidence * marginConfidence * strength * bandWeight * 0.92f).coerceIn(0f, 0.95f)
                    out[idx] = (m * (1f - suppress)).coerceIn(0f, 1f)
                }
            }
        }
        return out
    }

    // Fast inline sRGB-linear -> CIE-Lab (D65) helpers
    private fun labF(t: Float): Float = if (t > 0.008856f) cbrt(t) else (7.787f * t) + (16f / 116f)

    private fun rgbLinearToL(r: Float, g: Float, b: Float): Float {
        val y = 0.2126729f * r + 0.7151522f * g + 0.0721750f * b
        return 116f * labF(y) - 16f
    }

    private fun rgbLinearToA(r: Float, g: Float, b: Float): Float {
        val x = (0.4124564f * r + 0.3575761f * g + 0.1804375f * b) / 0.95047f
        val y = 0.2126729f * r + 0.7151522f * g + 0.0721750f * b
        return 500f * (labF(x) - labF(y))
    }

    private fun rgbLinearToB(r: Float, g: Float, b: Float): Float {
        val y = 0.2126729f * r + 0.7151522f * g + 0.0721750f * b
        val z = (0.0193339f * r + 0.1191920f * g + 0.9503041f * b) / 1.08883f
        return 200f * (labF(y) - labF(z))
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
     * neck & collar using a soft color-distance flood seeded from confident outer background pixels.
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
        val tol = 32f + despillStrength * 24f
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
            if (mask[p] < 0.82f) mask[p] *= softFade * softFade

            val x = p % w
            val y = p / w
            if (x > 0 && !visited[p - 1] && mask[p - 1] < 0.82f) {
                val n = rgb[p - 1]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p - 1] = true; queue.add(p - 1) }
            }
            if (x + 1 < w && !visited[p + 1] && mask[p + 1] < 0.82f) {
                val n = rgb[p + 1]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p + 1] = true; queue.add(p + 1) }
            }
            if (y > 0 && !visited[p - w] && mask[p - w] < 0.82f) {
                val n = rgb[p - w]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p - w] = true; queue.add(p - w) }
            }
            if (y + 1 < h && !visited[p + w] && mask[p + w] < 0.82f) {
                val n = rgb[p + w]
                val ndr = ((n shr 16) and 0xFF) - bgR; val ndg = ((n shr 8) and 0xFF) - bgG; val ndb = (n and 0xFF) - bgB
                if (sqrt((ndr * ndr + ndg * ndg + ndb * ndb).toFloat()) < tol) { visited[p + w] = true; queue.add(p + w) }
            }
        }
    }

    /**
     * Fast edge-aware joint bilateral filter strictly on the upscaled float mask, guided by the
     * original RGB photo. Skips confident solid interior & empty background for speed while snapping
     * contours cleanly to ears, jawline, hair wisps & shoulders.
     */
    private fun jointBilateralRefineMask(
        mask: FloatArray,
        rgb: IntArray,
        w: Int,
        h: Int,
        radius: Int
    ): FloatArray {
        val out = mask.copyOf()
        val sigmaColorSq2 = 2f * 26f * 26f
        val sigmaSpaceSq2 = 2f * (radius * 0.85f) * (radius * 0.85f)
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
                if (c < 0.008f || c > 0.992f) {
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
                        nx++
                    }
                    ny++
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
                out[idx] = minV * 0.56f + c * 0.44f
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
        val maxSide = 256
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
