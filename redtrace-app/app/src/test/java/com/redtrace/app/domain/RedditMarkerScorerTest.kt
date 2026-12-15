package com.redtrace.app.domain

import com.redtrace.app.domain.parser.RedditMarkerScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedditMarkerScorerTest {

    @Test
    fun redditCommentScreenshotIsPositive() {
        val text = "r/AskReddit • 3h\nu/spez OP\nGreat question\nUpvote\nReply\nShare"
        val r = RedditMarkerScorer.score(text)
        assertTrue(r.isLikelyReddit)
        assertTrue(r.score >= RedditMarkerScorer.DEFAULT_THRESHOLD)
        assertTrue("u_handle" in r.matchedMarkers)
        assertTrue("r_subreddit" in r.matchedMarkers)
    }

    @Test
    fun browserUrlScreenshotIsPositive() {
        assertTrue(RedditMarkerScorer.score("https://www.reddit.com/r/test/comments/abc/").isLikelyReddit)
        assertTrue(RedditMarkerScorer.score("old.reddit.com/user/spez").isLikelyReddit)
    }

    @Test
    fun noisyOcrHandleStillCounts() {
        assertTrue(RedditMarkerScorer.score("u / spez").isLikelyReddit)
    }

    @Test
    fun nonRedditTextIsNegative() {
        val texts = listOf(
            "Meeting notes: buy milk, call mom, send invoice by Friday",
            "Dear John,\nPlease find the attached report.\nRegards",
            "Total: $42.00\nThank you for shopping",
            "",
            "   \n  ",
        )
        for (t in texts) {
            val r = RedditMarkerScorer.score(t)
            assertFalse("false positive: $t", r.isLikelyReddit)
            assertEquals(0, r.score)
            assertTrue(r.matchedMarkers.isEmpty())
        }
    }

    @Test
    fun weakGenericWordsAloneBelowThreshold() {
        assertFalse(RedditMarkerScorer.score("Reply").isLikelyReddit)
        assertFalse(RedditMarkerScorer.score("Share\nReply").isLikelyReddit)
    }

    @Test
    fun spoofedDomainDoesNotCount() {
        assertEquals(0, RedditMarkerScorer.score("visit notreddit.com today").score)
    }

    @Test
    fun customThresholdRespected() {
        assertTrue(RedditMarkerScorer.score("Reply", threshold = 1).isLikelyReddit)
        assertFalse(RedditMarkerScorer.score("u/spez", threshold = 100).isLikelyReddit)
    }

    @Test
    fun filenameHeuristic() {
        assertTrue(RedditMarkerScorer.matchesRedditFilename("Screenshot_2024_Reddit.png"))
        assertTrue(RedditMarkerScorer.matchesRedditFilename("reddit_share.jpg"))
        assertFalse(RedditMarkerScorer.matchesRedditFilename("IMG_1234.jpg"))
        assertFalse(RedditMarkerScorer.matchesRedditFilename(""))
        assertFalse(RedditMarkerScorer.matchesRedditFilename("  "))
    }
}
