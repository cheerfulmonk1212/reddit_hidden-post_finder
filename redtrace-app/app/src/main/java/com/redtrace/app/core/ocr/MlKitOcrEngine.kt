package com.redtrace.app.core.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.redtrace.app.domain.parser.OcrTextLine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrRecognitionResult(
    val fullText: String,
    val lines: List<OcrTextLine>,
)

/**
 * 100% on-device Google ML Kit Text Recognition v2 wrapper.
 *
 * Manages the underlying [TextRecognizer] lifecycle cleanly via [Closeable.close],
 * converts ML Kit bounding boxes into normalized `[0f..1f]` [OcrTextLine] coordinates,
 * and recycles transient [Bitmap] instances safely once ML Kit inference completes.
 */
@Singleton
class MlKitOcrEngine @Inject constructor() : Closeable {
    private val lock = Any()

    @Volatile
    private var recognizer: TextRecognizer? = null

    private fun getOrCreateRecognizer(): TextRecognizer {
        recognizer?.let { return it }
        return synchronized(lock) {
            recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                recognizer = it
            }
        }
    }

    /**
     * Runs on-device OCR against an already EXIF-normalized [bitmap].
     *
     * When [recycleBitmapAfter] is `true` (default), [bitmap] is recycled inside ML Kit's
     * `addOnCompleteListener` once native inference finishes (avoiding use-after-recycle races
     * if the coroutine is cancelled mid-inference), or immediately in `finally` if an error or
     * cancellation occurs before `process()` starts.
     */
    suspend fun recognizeBitmap(
        bitmap: Bitmap,
        recycleBitmapAfter: Boolean = true,
    ): OcrRecognitionResult {
        var taskStarted = false
        try {
            currentCoroutineContext().ensureActive()
            val imageWidth = bitmap.width
            val imageHeight = bitmap.height
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val activeRecognizer = getOrCreateRecognizer()

            val visionText = suspendCancellableCoroutine<Text> { continuation ->
                val task = activeRecognizer.process(inputImage)
                taskStarted = true
                task
                    .addOnCompleteListener {
                        if (recycleBitmapAfter && !bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resumeWithException(error)
                        }
                    }
                    .addOnCanceledListener {
                        if (continuation.isActive) {
                            continuation.cancel()
                        }
                    }
            }

            val normalizedLines = buildList {
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val trimmed = line.text.trim()
                        if (trimmed.isEmpty()) continue
                        val box = line.boundingBox
                        val normalizedTop = if (box != null) {
                            normalizeCoordinate(
                                pixelOffset = box.top,
                                totalDimension = imageHeight,
                                defaultValue = DEFAULT_NORMALIZED_TOP,
                            )
                        } else {
                            DEFAULT_NORMALIZED_TOP
                        }
                        val normalizedLeft = if (box != null) {
                            normalizeCoordinate(
                                pixelOffset = box.left,
                                totalDimension = imageWidth,
                                defaultValue = DEFAULT_NORMALIZED_LEFT,
                            )
                        } else {
                            DEFAULT_NORMALIZED_LEFT
                        }
                        add(
                            OcrTextLine(
                                text = trimmed,
                                normalizedTop = normalizedTop,
                                normalizedLeft = normalizedLeft,
                            ),
                        )
                    }
                }
            }

            return OcrRecognitionResult(
                fullText = visionText.text,
                lines = normalizedLines,
            )
        } finally {
            if (!taskStarted && recycleBitmapAfter && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    override fun close() {
        val current = synchronized(lock) {
            recognizer.also { recognizer = null }
        }
        current?.close()
    }

    companion object {
        private const val DEFAULT_NORMALIZED_TOP = 0.5f
        private const val DEFAULT_NORMALIZED_LEFT = 0.0f

        fun normalizeCoordinate(
            pixelOffset: Int,
            totalDimension: Int,
            defaultValue: Float = DEFAULT_NORMALIZED_TOP,
        ): Float {
            if (totalDimension <= 0) return defaultValue
            return (pixelOffset.toFloat() / totalDimension.toFloat()).coerceIn(0f, 1f)
        }
    }
}
