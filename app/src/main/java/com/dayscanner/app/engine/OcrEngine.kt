package com.dayscanner.app.engine

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

enum class OcrLanguage(val label: String) {
    ENGLISH("English / Latin"),
    HINDI("Hindi / Devanagari")
}

object OcrEngine {
    suspend fun recognizeText(bitmap: Bitmap, language: OcrLanguage): Result<String> =
        suspendCancellableCoroutine { cont ->
            val recognizer = when (language) {
                OcrLanguage.ENGLISH -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                OcrLanguage.HINDI -> TextRecognition.getClient(
                    DevanagariTextRecognizerOptions.Builder().build()
                )
            }
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(Result.success(visionText.text.trim()))
                }
                .addOnFailureListener { err ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(Result.failure(err))
                }
        }
}
