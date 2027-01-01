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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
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
    val inferenceMs: Long,
    val fallbackNote: String? = null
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
 * Apache-2.0, 44.32 MB, 1024×1024) running on ONNX Runtime Android 1.20.0.
 *
 * Crash-safety hardening:
 *  - Pure CPU Execution Provider (no XNNPACK on DynamicQuantizeLinear/ConvInteger graphs,
 *    preventing native SIGSEGV/SIGABRT partitioning crashes on ARM64 Android).
 *  - BASIC_OPT + SEQUENTIAL + memoryPatternOptimization(false) + setCPUArenaAllocator(false)
 *    + intraOpNumThreads(2) keeps peak native memory bounded on tablets and mid-range phones.
 *  - Direct ByteBuffer input avoids 12 MB JVM heap allocation + copy.
 *  - `sessionMutex` protects both `run()` and `close()` so `onTrimMemory()` can never tear down
 *    the native session mid-inference.
 *  - Persistent disk breadcrumb (`filesDir/models/ormbg_state.txt`) synced before every native
 *    stage so if a device ever suffers a native signal crash, the next launch automatically falls
 *    back to ML Kit + local CIE-Lab ΔE refinement instead of crash-looping.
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

    private val stateFile: File
        get() = File(File(context.filesDir, "models").apply { mkdirs() }, STATE_FILE_NAME)

    /** Returns the stage name if a previous run died mid-native call (without finishing), else null. */
    fun checkPreviousNativeCrashStage(): String? = runCatching {
        val f = stateFile
        if (!f.exists()) return null
        val txt = f.readText().trim()
        if (txt.startsWith("RUNNING:")) txt.removePrefix("RUNNING:") else null
    }.getOrNull()

    fun clearCrashMarker() {
        runCatching { stateFile.writeText("CLEARED") }
    }

    private fun writeStage(stage: String) {
        runCatching {
            FileOutputStream(stateFile, false).use { fos ->
                fos.write(stage.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
        }
    }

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

    private fun createSafeCpuSession(env: OrtEnvironment, modelPath: String): OrtSession {
        OrtSession.SessionOptions().use { opts ->
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            opts.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            opts.setMemoryPatternOptimization(false)
            opts.setCPUArenaAllocator(false)
            opts.setIntraOpNumThreads(2)
            opts.setInterOpNumThreads(1)
            opts.addConfigEntry("session.intra_op.allow_spinning", "0")
            opts.addConfigEntry("session.inter_op.allow_spinning", "0")
            return env.createSession(modelPath, opts)
        }
    }

    override suspend fun predictAlphaMatte(source: Bitmap): RawAlphaMatte = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        sessionMutex.withLock {
            writeStage("RUNNING:extract")
            val modelFile = ensureModelFile()

            val env = ortEnv ?: run {
                writeStage("RUNNING:ort_env")
                OrtEnvironment.getEnvironment().also { ortEnv = it }
            }
            val session = ortSession ?: run {
                writeStage("RUNNING:create_session")
                createSafeCpuSession(env, modelFile.absolutePath).also {
                    inputName = it.inputNames.firstOrNull() ?: "pixel_values"
                    ortSession = it
                }
            }

            // Smooth bilinear resize to 1024×1024 (matches ORMBG preprocessor_config.json exactly)
            writeStage("RUNNING:preprocess")
            val sz = MODEL_INPUT_SIZE
            val planeSize = sz * sz
            val resized = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
            Canvas(resized).drawBitmap(
                source,
                Rect(0, 0, source.width, source.height),
                Rect(0, 0, sz, sz),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )

            val pixels = IntArray(planeSize)
            resized.getPixels(pixels, 0, sz, 0, 0, sz, sz)
            resized.recycle()

            // Direct ByteBuffer in NCHW float32 [0..1] (zero extra JVM heap copy!)
            val inputBuffer = ByteBuffer.allocateDirect(3 * planeSize * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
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

            writeStage("RUNNING:ort_run")
            OnnxTensor.createTensor(env, inputBuffer, shape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val outTensor = result[0] as? OnnxTensor
                        ?: error("Unexpected ORMBG output tensor type")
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
            writeStage("OK:${elapsed}ms")
            val finalAlpha = if (outW * outH == rawAlpha.size) rawAlpha else rawAlpha.copyOf(outW * outH)
            RawAlphaMatte(
                alpha = finalAlpha,
                width = outW,
                height = outH,
                engineName = engineName,
                inferenceMs = elapsed
            )
        }
    }

    override fun close() {
        // Never close mid-inference! Only release if sessionMutex is uncontended.
        if (sessionMutex.tryLock()) {
            try {
                runCatching { ortSession?.close() }
                ortSession = null
            } finally {
                sessionMutex.unlock()
            }
        }
    }

    companion object {
        const val MODEL_INPUT_SIZE = 1024
        const val MODEL_FILE_NAME = "ormbg_int8.onnx"
        const val ASSET_MODEL_PATH = "models/$MODEL_FILE_NAME"
        const val STATE_FILE_NAME = "ormbg_state.txt"
    }
}

/**
 * Lightweight offline fallback engine using ML Kit Selfie Segmentation.
 * Used when ORMBG is unavailable or after a native runtime guard trips on a device.
 */
class MlKitSelfieFallbackEngine : BackgroundRemoverEngine {

    override val engineName: String = "ML Kit Selfie + Lab"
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
