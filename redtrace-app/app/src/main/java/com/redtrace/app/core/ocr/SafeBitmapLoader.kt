package com.redtrace.app.core.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.redtrace.app.domain.parser.BitmapSampleSizeCalculator
import com.redtrace.app.domain.parser.UriSecurityPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Pure description of the geometric transform needed to normalize an EXIF orientation.
 */
data class ExifTransform(
    val rotationDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
) {
    val isIdentity: Boolean
        get() = rotationDegrees == 0f && !flipHorizontal && !flipVertical
}

/**
 * OOM-safe, security-validated bitmap loader for on-device OCR.
 *
 * Security & memory guarantees:
 * 1. Validates every URI with [UriSecurityPolicy.isSafeImageContentUri] BEFORE any stream access.
 * 2. Decodes bounds first (`inJustDecodeBounds = true`) and computes a power-of-two `inSampleSize`
 *    via [BitmapSampleSizeCalculator.calculateInSampleSize].
 * 3. Reads EXIF orientation from a fresh stream, applies rotation/flip and any residual edge cap,
 *    and recycles the intermediate unrotated bitmap immediately.
 */
@Singleton
class SafeBitmapLoader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun loadSafeBitmap(
        rawUri: String,
        maxEdgePx: Int = BitmapSampleSizeCalculator.MAX_OCR_EDGE_PX,
    ): Bitmap? {
        val sanitized = rawUri.trim()
        if (!UriSecurityPolicy.isSafeImageContentUri(sanitized, context.packageName)) {
            throw SecurityException("Rejected unsafe image content URI")
        }
        return loadSafeBitmap(Uri.parse(sanitized), maxEdgePx)
    }

    suspend fun loadSafeBitmap(
        uri: Uri,
        maxEdgePx: Int = BitmapSampleSizeCalculator.MAX_OCR_EDGE_PX,
    ): Bitmap? {
        val uriString = uri.toString()
        if (!UriSecurityPolicy.isSafeImageContentUri(uriString, context.packageName)) {
            throw SecurityException("Rejected unsafe image content URI")
        }

        val boundedMaxEdge = maxEdgePx.coerceIn(
            minimumValue = MIN_EDGE_PX,
            maximumValue = BitmapSampleSizeCalculator.MAX_OCR_EDGE_PX,
        )

        return withContext(Dispatchers.IO) {
            val contentResolver = context.contentResolver

            // Pass 1: Read raw dimensions without allocating pixel memory.
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            } ?: return@withContext null

            val rawWidth = boundsOptions.outWidth
            val rawHeight = boundsOptions.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) {
                return@withContext null
            }

            ensureActive()

            // Pass 2: Decode downsampled bitmap from a fresh stream.
            val sampleSize = BitmapSampleSizeCalculator.calculateInSampleSize(
                rawWidth = rawWidth,
                rawHeight = rawHeight,
                maxEdge = boundedMaxEdge,
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext null

            try {
                ensureActive()

                // Pass 3: Read EXIF orientation from a fresh stream.
                val orientation = runCatching {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

                ensureActive()

                val transform = exifTransformForOrientation(orientation)
                val decodedLongest = max(decoded.width, decoded.height)
                val needsScaleDown = decodedLongest > boundedMaxEdge

                if (transform.isIdentity && !needsScaleDown) {
                    return@withContext decoded
                }

                val matrix = Matrix()
                if (transform.flipHorizontal || transform.flipVertical) {
                    matrix.postScale(
                        if (transform.flipHorizontal) -1f else 1f,
                        if (transform.flipVertical) -1f else 1f,
                    )
                }
                if (transform.rotationDegrees != 0f) {
                    matrix.postRotate(transform.rotationDegrees)
                }
                if (needsScaleDown) {
                    val scale = boundedMaxEdge.toFloat() / decodedLongest.toFloat()
                    matrix.postScale(scale, scale)
                }

                val transformed = Bitmap.createBitmap(
                    decoded,
                    0,
                    0,
                    decoded.width,
                    decoded.height,
                    matrix,
                    true,
                )
                if (transformed !== decoded && !decoded.isRecycled) {
                    decoded.recycle()
                }
                transformed
            } catch (e: CancellationException) {
                if (!decoded.isRecycled) {
                    decoded.recycle()
                }
                throw e
            } catch (t: Throwable) {
                if (!decoded.isRecycled) {
                    decoded.recycle()
                }
                throw t
            }
        }
    }

    companion object {
        private const val MIN_EDGE_PX = 64

        fun exifTransformForOrientation(orientation: Int): ExifTransform = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(rotationDegrees = 90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(rotationDegrees = 180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(rotationDegrees = 270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(flipHorizontal = true)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(flipVertical = true)
            ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(
                rotationDegrees = 90f,
                flipHorizontal = true,
            )
            ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(
                rotationDegrees = 270f,
                flipHorizontal = true,
            )
            else -> ExifTransform()
        }
    }
}
