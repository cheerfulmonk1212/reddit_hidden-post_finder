package com.redtrace.app.core.ocr

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotSelectionTest {

    private val redditText = "r/AskReddit • 3h\nu/spez OP\nUpvote\nReply\nShare"
    private val plainText = "Grocery list: milk, eggs, bread"

    private fun cand(i: Int, name: String = "Screenshot_$i.png") =
        ScreenshotCandidate(uri = "content://media/external/images/media/$i", displayName = name, dateAddedSeconds = 1000L - i)

    private fun generic(n: Int) = (0 until n).map { cand(it, name = "IMG_$it.png") }

    private class Recorder(private val textFor: (ScreenshotCandidate) -> String?) {
        val seen = mutableListOf<String>()
        suspend fun ocr(c: ScreenshotCandidate): String? {
            seen += c.uri
            return textFor(c)
        }
    }

    // ---------------- metadata filter ----------------

    @Test
    fun screenshotMetadataDetection() {
        assertTrue(ScreenshotMetadata.isScreenshot("Screenshot_2024.png", null))
        assertTrue(ScreenshotMetadata.isScreenshot("SCREENSHOT.png", null))
        assertTrue(ScreenshotMetadata.isScreenshot("IMG_1.jpg", "Pictures/Screenshots/"))
        assertTrue(ScreenshotMetadata.isScreenshot("IMG_1.jpg", "pictures/screenshots"))
        assertFalse(ScreenshotMetadata.isScreenshot("IMG_1.jpg", "DCIM/Camera/"))
        assertFalse(ScreenshotMetadata.isScreenshot(null, null))
    }

    // ---------------- tiers ----------------

    @Test
    fun noCandidatesSuggestsPicker() = runTest {
        val rec = Recorder { null }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(emptyList(), screenOcrText = rec::ocr)
        assertNull(r.selected)
        assertEquals(0, r.tierUsed)
        assertTrue(r.fallbackToPickerSuggested)
        assertFalse(r.isRedditScreenshot)
        assertTrue(rec.seen.isEmpty())
    }

    @Test
    fun tier1FilenameMatchIsInstantAndSkipsOcr() = runTest {
        val list = generic(3) + cand(9, name = "Reddit_post.jpg") + generic(2)
        val rec = Recorder { redditText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list, screenOcrText = rec::ocr)
        assertEquals(1, r.tierUsed)
        assertEquals("Reddit_post.jpg", r.selected!!.displayName)
        assertTrue(r.isRedditScreenshot)
        assertEquals(0, r.screenedCount)
        assertTrue("OCR must not run for tier 1", rec.seen.isEmpty())
    }

    @Test
    fun tier1PicksNewestMatchingNameFirstInListOrder() = runTest {
        val list = listOf(cand(0, "IMG.png"), cand(1, "reddit_a.png"), cand(2, "reddit_b.png"))
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list) { null }
        assertEquals("reddit_a.png", r.selected!!.displayName)
    }

    @Test
    fun tier2ShortCircuitsOnFirstPositive() = runTest {
        val list = generic(8)
        val rec = Recorder { if (it.uri.endsWith("/2")) redditText else plainText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list, screenOcrText = rec::ocr)
        assertEquals(2, r.tierUsed)
        assertSame(list[2], r.selected)
        assertTrue(r.isRedditScreenshot)
        assertEquals(3, r.screenedCount)
        assertEquals(3, rec.seen.size) // 4th..8th never OCR'd
        assertFalse(r.fallbackToPickerSuggested)
    }

    @Test
    fun tier2NeverScreensMoreThanFiveNewest() = runTest {
        val list = generic(10)
        val rec = Recorder { plainText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list, screenOcrText = rec::ocr)
        assertEquals(5, rec.seen.size)
        assertEquals(list.take(5).map { it.uri }, rec.seen)
        assertEquals(3, r.tierUsed)
        assertEquals(5, r.screenedCount)
    }

    @Test
    fun redditScreenshotBeyondBudgetIsNotFoundByTier2() = runTest {
        val list = generic(10)
        val rec = Recorder { if (it.uri.endsWith("/5")) redditText else plainText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list, screenOcrText = rec::ocr)
        assertEquals(3, r.tierUsed)
        assertEquals(5, rec.seen.size)
    }

    @Test
    fun tier3FallsBackToNewestWithPickerSuggestion() = runTest {
        val list = generic(3)
        val r = MediaStoreScreenshotDiscovery.selectCandidate(list) { plainText }
        assertEquals(3, r.tierUsed)
        assertSame(list[0], r.selected)
        assertTrue(r.fallbackToPickerSuggested)
        assertFalse(r.isRedditScreenshot)
        assertEquals(3, r.screenedCount)
    }

    @Test
    fun blankOrNullOcrIsTreatedAsNoMatch() = runTest {
        val rec = Recorder { if (it.uri.endsWith("/0")) null else if (it.uri.endsWith("/1")) "  " else redditText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(generic(4), screenOcrText = rec::ocr)
        assertEquals(2, r.tierUsed)
        assertTrue(r.selected!!.uri.endsWith("/2"))
    }

    @Test
    fun zeroBudgetSkipsOcrEntirely() = runTest {
        val rec = Recorder { redditText }
        val r = MediaStoreScreenshotDiscovery.selectCandidate(generic(3), maxTier2Checks = 0, screenOcrText = rec::ocr)
        assertTrue(rec.seen.isEmpty())
        assertEquals(3, r.tierUsed)
    }

    @Test
    fun queryLimitsMatchSpec() {
        assertEquals(15, MediaStoreScreenshotDiscovery.MAX_QUERY_RESULTS)
        assertEquals(5, MediaStoreScreenshotDiscovery.MAX_TIER2_OCR_CANDIDATES)
    }
}

/** Thin alias so the test reads clearly; delegates to the production companion function. */
private object ScreenshotMetadata {
    fun isScreenshot(name: String?, path: String?) = MediaStoreScreenshotDiscovery.isScreenshotMetadata(name, path)
}
