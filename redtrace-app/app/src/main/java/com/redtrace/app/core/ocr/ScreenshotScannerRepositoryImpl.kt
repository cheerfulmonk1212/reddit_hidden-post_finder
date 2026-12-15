package com.redtrace.app.core.ocr

import android.content.Context
import com.redtrace.app.domain.model.ScreenshotScanResult
import com.redtrace.app.domain.parser.BitmapSampleSizeCalculator
import com.redtrace.app.domain.parser.OcrUsernameExtractor
import com.redtrace.app.domain.parser.RedditMarkerScorer
import com.redtrace.app.domain.parser.UriSecurityPolicy
import com.redtrace.app.domain.repository.ScreenshotScannerRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates 3-tier screenshot discovery, OOM-safe bitmap decoding (`<= 1600px`),
 * on-device ML Kit OCR, username extraction, and clean [MlKitOcrEngine] closing.
 */
@Singleton
class ScreenshotScannerRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val screenshotDiscovery: MediaStoreScreenshotDiscovery,
    private val safeBitmapLoader: SafeBitmapLoader,
    private val ocrEngine: MlKitOcrEngine,
) : ScreenshotScannerRepository {

    override suspend fun scanMostRecentRedditScreenshot(): ScreenshotScanResult {
        val discovery = screenshotDiscovery.discoverMostRecentRedditScreenshot()
        val selected = discovery.selected
            ?: return ScreenshotScanResult(
                imageUri = null,
                candidates = emptyList(),
                tierUsed = discovery.tierUsed,
                isRedditScreenshot = false,
                fallbackToPickerSuggested = true,
                message = discovery.message
                    ?: "No recent screenshots available. Choose an image from the system photo picker.",
            )

        return runFullOcrScan(
            contentUri = selected.uri,
            tierUsed = discovery.tierUsed,
            isRedditFromDiscovery = discovery.isRedditScreenshot,
            fallbackSuggested = discovery.fallbackToPickerSuggested,
            discoveryMessage = discovery.message,
        )
    }

    override suspend fun scanImageUri(contentUri: String): ScreenshotScanResult {
        val trimmed = contentUri.trim()
        if (!UriSecurityPolicy.isSafeImageContentUri(trimmed, context.packageName)) {
            return ScreenshotScanResult(
                imageUri = null,
                candidates = emptyList(),
                tierUsed = 0,
                isRedditScreenshot = false,
                fallbackToPickerSuggested = true,
                message = "Rejected unsafe image URI. Please select an image using the system photo picker.",
            )
        }

        return runFullOcrScan(
            contentUri = trimmed,
            tierUsed = 0,
            isRedditFromDiscovery = false,
            fallbackSuggested = false,
            discoveryMessage = null,
        )
    }

    override fun close() {
        ocrEngine.close()
    }

    private suspend fun runFullOcrScan(
        contentUri: String,
        tierUsed: Int,
        isRedditFromDiscovery: Boolean,
        fallbackSuggested: Boolean,
        discoveryMessage: String?,
    ): ScreenshotScanResult {
        val bitmap = try {
            safeBitmapLoader.loadSafeBitmap(
                rawUri = contentUri,
                maxEdgePx = BitmapSampleSizeCalculator.MAX_OCR_EDGE_PX,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            return ScreenshotScanResult(
                imageUri = null,
                candidates = emptyList(),
                tierUsed = tierUsed,
                isRedditScreenshot = false,
                fallbackToPickerSuggested = true,
                message = "Rejected unsafe image URI. Please select an image using the system photo picker.",
            )
        } catch (_: Exception) {
            return ScreenshotScanResult(
                imageUri = contentUri,
                candidates = emptyList(),
                tierUsed = tierUsed,
                isRedditScreenshot = isRedditFromDiscovery,
                fallbackToPickerSuggested = true,
                message = "Unable to decode the selected image. Choose another screenshot.",
            )
        }

        if (bitmap == null) {
            return ScreenshotScanResult(
                imageUri = contentUri,
                candidates = emptyList(),
                tierUsed = tierUsed,
                isRedditScreenshot = isRedditFromDiscovery,
                fallbackToPickerSuggested = true,
                message = "Unable to open the selected image. Choose another screenshot.",
            )
        }

        val ocrResult = try {
            ocrEngine.recognizeBitmap(bitmap = bitmap, recycleBitmapAfter = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ScreenshotScanResult(
                imageUri = contentUri,
                candidates = emptyList(),
                tierUsed = tierUsed,
                isRedditScreenshot = isRedditFromDiscovery,
                fallbackToPickerSuggested = true,
                message = "On-device text recognition failed for this image. You can type the username manually.",
            )
        }

        val candidates = if (ocrResult.lines.isNotEmpty()) {
            OcrUsernameExtractor.extractFromLines(ocrResult.lines)
        } else {
            OcrUsernameExtractor.extract(ocrResult.fullText)
        }

        val markerScore = RedditMarkerScorer.score(ocrResult.fullText)
        val isLikelyReddit = isRedditFromDiscovery || markerScore.isLikelyReddit || candidates.isNotEmpty()
        val finalMessage = when {
            candidates.isNotEmpty() -> discoveryMessage
            !discoveryMessage.isNullOrBlank() -> discoveryMessage
            else -> "No Reddit username detected automatically. Type a username below or choose another screenshot."
        }

        return ScreenshotScanResult(
            imageUri = contentUri,
            candidates = candidates,
            tierUsed = tierUsed,
            isRedditScreenshot = isLikelyReddit,
            fallbackToPickerSuggested = fallbackSuggested || candidates.isEmpty(),
            message = finalMessage,
        )
    }
}
