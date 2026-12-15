package com.redtrace.app.core.ocr

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.redtrace.app.domain.parser.BitmapSampleSizeCalculator
import com.redtrace.app.domain.parser.RedditMarkerScorer
import com.redtrace.app.domain.parser.UriSecurityPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ScreenshotCandidate(
    val uri: String,
    val displayName: String,
    val dateAddedSeconds: Long,
    val relativePath: String? = null,
)

data class ScreenshotDiscoveryResult(
    val selected: ScreenshotCandidate? = null,
    val tierUsed: Int = 0,
    val isRedditScreenshot: Boolean = false,
    val fallbackToPickerSuggested: Boolean = false,
    val screenedCount: Int = 0,
    val message: String? = null,
)

/**
 * 3-tier scoped MediaStore screenshot discovery pipeline:
 * - Queries at most [MAX_QUERY_RESULTS] (15) newest screenshots sorted by `DATE_ADDED DESC`.
 * - Tier 1: Instant filename match via [RedditMarkerScorer.matchesRedditFilename].
 * - Tier 2: Sequential short-circuit OCR on at most [MAX_TIER2_OCR_CANDIDATES] (5) newest
 *   screenshots downsampled to [BitmapSampleSizeCalculator.MAX_SCREENING_EDGE_PX] (960px).
 * - Tier 3: Graceful fallback to the newest screenshot (or photo-picker suggestion if none exist).
 */
@Singleton
class MediaStoreScreenshotDiscovery @Inject constructor(
    @ApplicationContext private val context: Context,
    private val safeBitmapLoader: SafeBitmapLoader,
    private val ocrEngine: MlKitOcrEngine,
) {
    suspend fun discoverMostRecentRedditScreenshot(): ScreenshotDiscoveryResult {
        val candidates = try {
            queryRecentScreenshots()
        } catch (e: SecurityException) {
            return ScreenshotDiscoveryResult(
                selected = null,
                tierUsed = 0,
                isRedditScreenshot = false,
                fallbackToPickerSuggested = true,
                message = "Media access is limited or denied. Choose a screenshot using the system photo picker.",
            )
        }

        return selectCandidate(candidates) { candidate ->
            screenCandidateWithDownsampledOcr(candidate)
        }
    }

    suspend fun queryRecentScreenshots(): List<ScreenshotCandidate> = withContext(Dispatchers.IO) {
        val contentResolver = context.contentResolver

        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.RELATIVE_PATH,
            )
        } else {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
            )
        }

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection =
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            selectionArgs = arrayOf("%Screenshots%", "%Screenshot%")
        } else {
            selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
            selectionArgs = arrayOf("%Screenshot%")
        }

        val cursor: Cursor? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val queryArgs = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(MediaStore.Images.Media.DATE_ADDED),
                )
                putInt(
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                    ContentResolver.QUERY_SORT_DIRECTION_DESCENDING,
                )
                putInt(ContentResolver.QUERY_ARG_LIMIT, MAX_QUERY_RESULTS)
            }
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                queryArgs,
                null,
            )
        } else {
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )
        }

        val results = ArrayList<ScreenshotCandidate>(MAX_QUERY_RESULTS)
        cursor?.use { c ->
            val idIdx = c.getColumnIndex(MediaStore.Images.Media._ID)
            val nameIdx = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val dateIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
            val relPathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
            } else {
                -1
            }

            if (idIdx < 0) return@use

            while (c.moveToNext() && results.size < MAX_QUERY_RESULTS) {
                ensureActive()

                val id = c.getLong(idIdx)
                val displayName = if (nameIdx >= 0 && !c.isNull(nameIdx)) {
                    c.getString(nameIdx).orEmpty()
                } else {
                    ""
                }
                val dateAdded = if (dateIdx >= 0 && !c.isNull(dateIdx)) {
                    c.getLong(dateIdx)
                } else {
                    0L
                }
                val relativePath = if (relPathIdx >= 0 && !c.isNull(relPathIdx)) {
                    c.getString(relPathIdx)
                } else {
                    null
                }

                if (!isScreenshotMetadata(displayName = displayName, relativePath = relativePath)) {
                    continue
                }

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id,
                ).toString()

                if (!UriSecurityPolicy.isSafeImageContentUri(contentUri, context.packageName)) {
                    continue
                }

                results.add(
                    ScreenshotCandidate(
                        uri = contentUri,
                        displayName = displayName,
                        dateAddedSeconds = dateAdded,
                        relativePath = relativePath,
                    ),
                )
            }
        }

        results
    }

    private suspend fun screenCandidateWithDownsampledOcr(candidate: ScreenshotCandidate): String? {
        return try {
            val bitmap = safeBitmapLoader.loadSafeBitmap(
                rawUri = candidate.uri,
                maxEdgePx = BitmapSampleSizeCalculator.MAX_SCREENING_EDGE_PX,
            ) ?: return null
            ocrEngine.recognizeBitmap(bitmap = bitmap, recycleBitmapAfter = true).fullText
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_QUERY_RESULTS = 15
        const val MAX_TIER2_OCR_CANDIDATES = 5

        fun isScreenshotMetadata(
            displayName: String?,
            relativePath: String?,
        ): Boolean {
            val lowerPath = relativePath?.lowercase(Locale.ROOT).orEmpty()
            val lowerName = displayName?.lowercase(Locale.ROOT).orEmpty()
            return "screenshots" in lowerPath || "screenshot" in lowerName
        }

        fun findTier1FilenameMatch(candidates: List<ScreenshotCandidate>): ScreenshotCandidate? =
            candidates.firstOrNull { RedditMarkerScorer.matchesRedditFilename(it.displayName) }

        /**
         * Pure 3-tier selection algorithm, directly unit-testable on the JVM without Android framework mocks.
         */
        suspend fun selectCandidate(
            candidates: List<ScreenshotCandidate>,
            maxTier2Checks: Int = MAX_TIER2_OCR_CANDIDATES,
            screenOcrText: suspend (ScreenshotCandidate) -> String?,
        ): ScreenshotDiscoveryResult {
            if (candidates.isEmpty()) {
                return ScreenshotDiscoveryResult(
                    selected = null,
                    tierUsed = 0,
                    isRedditScreenshot = false,
                    fallbackToPickerSuggested = true,
                    screenedCount = 0,
                    message = "No recent screenshots found. Choose an image from the system photo picker.",
                )
            }

            // Tier 1: Instant filename match.
            val tier1Match = findTier1FilenameMatch(candidates)
            if (tier1Match != null) {
                return ScreenshotDiscoveryResult(
                    selected = tier1Match,
                    tierUsed = 1,
                    isRedditScreenshot = true,
                    fallbackToPickerSuggested = false,
                    screenedCount = 0,
                )
            }

            // Tier 2: Short-circuit downsampled OCR on at most 5 newest screenshots.
            val screeningBudget = maxTier2Checks.coerceAtLeast(0)
            var screenedCount = 0
            for (candidate in candidates.take(screeningBudget)) {
                currentCoroutineContext().ensureActive()
                screenedCount += 1
                val ocrText = screenOcrText(candidate)
                if (!ocrText.isNullOrBlank() && RedditMarkerScorer.score(ocrText).isLikelyReddit) {
                    return ScreenshotDiscoveryResult(
                        selected = candidate,
                        tierUsed = 2,
                        isRedditScreenshot = true,
                        fallbackToPickerSuggested = false,
                        screenedCount = screenedCount,
                    )
                }
            }

            // Tier 3: Graceful fallback to the #1 newest screenshot with picker suggestion.
            return ScreenshotDiscoveryResult(
                selected = candidates.first(),
                tierUsed = 3,
                isRedditScreenshot = false,
                fallbackToPickerSuggested = true,
                screenedCount = screenedCount,
                message = "No Reddit screenshot detected automatically. Showing your newest screenshot — or choose another image.",
            )
        }
    }
}
