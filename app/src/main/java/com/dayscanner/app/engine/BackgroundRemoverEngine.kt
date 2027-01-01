package com.dayscanner.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/**
 * Raw continuous soft alpha matte predicted by an offline on-device segmentation engine.
 * Values are strictly in [0f, 1f], row-major of size [width * height].
 */
class RawAlphaMatte(
    val alpha: FloatArray,
    val width: Int,
    val height: Int,
    val engineName: String,
    val inferenceMs: Long
)

/**
 * Swappable 100% offline background removal engine contract.
 * Keeps UI and post-processing decoupled from the underlying ML runtime/model.
 */
interface BackgroundRemoverEngine {
    val engineName: String
    val inputSize: Int
    suspend fun predictAlphaMatte(source: Bitmap): RawAlphaMatte
    fun close()
}

/**
 * Primary high-accuracy offline matting engine powered by ORMBG INT8 (`ormbg_int8.onnx`,
 * Apache-2.0, 44.32 MB, 1024×1024) running on ONNX Runtime Android.
 *
 * - 100% offline: loaded strictly from bundled APK assets (`assets/models/ormbg_int8.onnx`).
 * - Lazy-loaded only on first Remove BG invocation; extracted once via atomic rename to app
 *   private storage so ORT maps the file directly without spiking JVM heap.
 * - Multi-threaded CPU / XNNPACK execution with safe fallback and zero background spinning.
 */
class OrmbgOnnxEngine(
    private val context: Context
) : BackgroundRemoverEngine {

    override val engineName: String = "ORMBG INT8 (1024)"
    override val inputSize: Int = MODEL_INPUT_SIZE

    private val sessionMutex = Mutex()
    @Volatile private var ortEnv: OrtEnvironment? = null
    @Volatile private var ortSession: OrtSession? = null
    @Volatile private var inputName: String = "pixel_values"

    private fun ensureModelFile(): File {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val target = File(dir, MODEL_FILE_NAME)
        val expectedBytes = runCatching {
            context.assets.openFd(ASSET_MODEL_PATH).use { it.length }
        }.getOrDefault(-1L)
        if (target.exists() && (expectedBytes <= 0L || target.length() == expectedBytes) && target.length() > 1_000_000L) {
            return target
        }
        val tmp = File(dir, "$MODEL_FILE_NAME.tmp")
        context.assets.open(ASSET_MODEL_PATH).use { input ->
            FileOutputStream(tmp).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.flush()
            }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    private suspend fun getOrCreateSession(): Pair<OrtEnvironment, OrtSession> = sessionMutex.withLock {
        val existingEnv = ortEnv
        val existingSession = ortSession
        if (existingEnv != null && existingSession != null) {
            return existingEnv to existingSession
        }
        withContext(Dispatchers.IO) {
            val env = existingEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val modelFile = ensureModelFile()
            val threads = max(2, min(4, Runtime.getRuntime().availableProcessors()))

            val session = createSessionSafely(env, modelFile.absolutePath, threads, useXnnpack = true)
                ?: createSessionSafely(env, modelFile.absolutePath, threads, useXnnpack = false)
                ?: error("Could not initialize ORMBG offline session")

            inputName = session.inputNames.firstOrNull() ?: "pixel_values"
            ortSession = session
            env to session
        }
    }

    private fun createSessionSafely(
        env: OrtEnvironment,
        modelPath: String,
        threads: Int,
        useXnnpack: Boolean
    ): OrtSession? = runCatching {
        OrtSession.SessionOptions().use { opts ->
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setIntraOpNumThreads(threads)
            opts.setInterOpNumThreads(1)
            opts.addConfigEntry("session.intra_op.allow_spinning", "0")
            opts.addConfigEntry("session.inter_op.allow_spinning", "0")
            if (useXnnpack) {
                runCatching {
                    opts.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                }
            }
            env.createSession(modelPath, opts)
        }
    }.getOrNull()

    override suspend fun predictAlphaMatte(source: Bitmap): RawAlphaMatte = withContext(Dispatchers.Default) {
        val t0 = SystemClock.elapsedRealtime()
        val (env, session) = getOrCreateSession()

        // Smooth bilinear resize to 1024×1024 (matches ORMBG preprocessor_config.json exactly)
        val sz = MODEL_INPUT_SIZE
        val resized = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        Canvas(resized).drawBitmap(
            source,
            Rect(0, 0, source.width, source.height),
            Rect(0, 0, sz, sz),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )

        val pixels = IntArray(sz * sz)
        resized.getPixels(pixels, 0, sz, 0, 0, sz, sz)
        resized.recycle()

        // Pack into NCHW float32 tensor rescaled strictly to [0..1] (no mean/std shift for ORMBG)
        val planeSize = sz * sz
        val inputBuffer = FloatBuffer.allocate(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            inputBuffer.put(i, ((pixels[i] shr 16) and 0xFF) * inv255)
            inputBuffer.put(planeSize + i, ((pixels[i] shr 8) and 0xFF) * inv255)
            inputBuffer.put(2 * planeSize + i, (pixels[i] and 0xFF) * inv255)
        }
        inputBuffer.rewind()

        val shape = longArrayOf(1L, 3L, sz.toLong(), sz.toLong())
        val rawAlpha = FloatArray(planeSize)
        var outW = sz
        var outH = sz

        OnnxTensor.createTensor(env, inputBuffer, shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val outValue = result[0]
                val outTensor = outValue as OnnxTensor
                val outShape = outTensor.info.shape
                if (outShape.size == 4) {
                    outH = outShape[2].toInt()
                    outW = outShape[3].toInt()
                }
                val outBuf = outTensor.floatBuffer
                outBuf.rewind()
                val count = min(rawAlpha.size, outBuf.remaining())
                for (i in 0 until count) {
                    val v = outBuf.get(i)
                    rawAlpha[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
                }
            }
        }

        val elapsed = SystemClock.elapsedRealtime() - t0
        val finalAlpha = if (outW * outH == rawAlpha.size) rawAlpha else rawAlpha.copyOf(outW * outH)
        RawAlphaMatte(
            alpha = finalAlpha,
            width = outW,
            height = outH,
            engineName = engineName,
            inferenceMs = elapsed
        )
    }

    override fun close() {
        runCatching { ortSession?.close() }
        ortSession = null
    }

    companion object {
        const val MODEL_INPUT_SIZE = 1024
        const val MODEL_FILE_NAME = "ormbg_int8.onnx"
        const val ASSET_MODEL_PATH = "models/$MODEL_FILE_NAME"
    }
}

/**
 * Lightweight offline fallback engine using ML Kit Selfie Segmentation.
 * Used only if the primary ORMBG ONNX session fails to initialize on constrained devices.
 */
class MlKitSelfieFallbackEngine : BackgroundRemoverEngine {

    override val engineName: String = "ML Kit Selfie (Fallback)"
    override val inputSize: Int = 256

    private val segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .enableRawSizeMask()
            .build()
        Segmentation.getClient(options)
    }

    override suspend fun predictAlphaMatte(source: Bitmap): RawAlphaMatte {
        val t0 = SystemClock.elapsedRealtime()
        val argbSrc = if (source.config == Bitmap.Config.ARGB_8888) source
        else source.copy(Bitmap.Config.ARGB_8888, false)
        val mask = suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(argbSrc, 0)
            segmenter.process(input)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { err -> cont.resumeWithException(err) }
        }
        if (argbSrc !== source) argbSrc.recycle()

        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer
        buf.rewind()
        val conf = FloatArray(mw * mh)
        for (i in conf.indices) {
            conf[i] = buf.float.coerceIn(0f, 1f)
        }
        return RawAlphaMatte(
            alpha = conf,
            width = mw,
            height = mh,
            engineName = engineName,
            inferenceMs = SystemClock.elapsedRealtime() - t0
        )
    }

    override fun close() {
        runCatching { segmenter.close() }
    }
}
