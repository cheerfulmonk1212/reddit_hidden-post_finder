package com.redtrace.app.domain

import com.redtrace.app.domain.parser.OcrTextLine
import com.redtrace.app.domain.parser.OcrUsernameExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrUsernameExtractorTest {

    private fun names(text: String) = OcrUsernameExtractor.extract(text).map { it.username }

    @Test
    fun explicitPrefixes() {
        assertEquals(listOf("spez"), names("u/spez"))
        assertEquals(listOf("spez"), names("/u/spez"))
        assertEquals(listOf("spez"), names("Posted by u/spez 3h ago"))
        assertEquals(listOf("spez"), names("U/spez"))
    }

    @Test
    fun explicitMatchHasHighConfidence() {
        val c = OcrUsernameExtractor.extract("u/spez").single()
        assertTrue(c.confidence >= 0.9f)
        assertFalse(c.isAutoModerator)
    }

    @Test
    fun ocrSpacingNoise() {
        assertEquals(listOf("spez"), names("u / spez"))
        assertEquals(listOf("spez"), names("u\\spez"))
        assertEquals(listOf("spez"), names("/u / spez"))
    }

    @Test
    fun bareHandleNextToOpBadge() {
        assertTrue("spez" in names("spez OP"))
        assertTrue("spez" in names("spez • OP"))
    }

    @Test
    fun bareHandleNextToTimestamp() {
        assertTrue("spez" in names("spez • 3h"))
        assertTrue("spez" in names("spez · 12min"))
        assertTrue("spez" in names("spez • 2d"))
    }

    @Test
    fun bareHandleInTopThirdHeaderOnly() {
        val header = OcrUsernameExtractor.extractFromLines(listOf(OcrTextLine("spez", normalizedTop = 0.1f)))
        assertEquals(listOf("spez"), header.map { it.username })

        val body = OcrUsernameExtractor.extractFromLines(listOf(OcrTextLine("spez", normalizedTop = 0.9f)))
        assertTrue(body.isEmpty())
    }

    @Test
    fun reservedUiWordsFiltered() {
        for (w in listOf("Reddit", "Popular", "Home", "Anonymous", "Promoted", "Share", "Reply")) {
            assertTrue("u/$w leaked", names("u/$w").isEmpty())
            val header = OcrUsernameExtractor.extractFromLines(listOf(OcrTextLine(w, normalizedTop = 0.0f)))
            assertTrue("header $w leaked", header.isEmpty())
        }
        assertTrue(names("Home\nPopular\nReddit\nShare\nReply").isEmpty())
    }

    @Test
    fun subredditsAndNumbersAreNotUsernames() {
        assertTrue(names("r/askreddit").isEmpty())
        assertTrue(names("r / pics").isEmpty())
        assertTrue(names("https://www.reddit.com/r/programming").isEmpty())
        assertTrue(names("u/12345").isEmpty())
        assertEquals(listOf("spez"), names("r/askreddit • 3h\nu/spez"))
    }

    @Test
    fun blankAndNoiseInputs() {
        assertTrue(names("").isEmpty())
        assertTrue(names("   \n \n").isEmpty())
        assertTrue(OcrUsernameExtractor.extractFromLines(emptyList()).isEmpty())
        assertTrue(names("u/ab").isEmpty())
        assertTrue(names("u/" + "a".repeat(21)).isEmpty())
    }

    @Test
    fun autoModeratorRankedBelowHumans() {
        val result = OcrUsernameExtractor.extract("u/AutoModerator\nu/spez")
        assertEquals(listOf("spez", "AutoModerator"), result.map { it.username })
        assertTrue(result[1].isAutoModerator)
        assertTrue(result[1].confidence < result[0].confidence)

        val onlyBot = OcrUsernameExtractor.extract("u/AutoModerator").single()
        assertTrue(onlyBot.isAutoModerator)
        assertTrue(onlyBot.confidence < 0.5f)
    }

    @Test
    fun autoModeratorEvenBelowWeakHuman() {
        val result = OcrUsernameExtractor.extract("u/AutoModerator\nspez • 3h")
        assertEquals("spez", result.first().username)
        assertEquals("AutoModerator", result.last().username)
    }

    @Test
    fun deduplicatesCaseInsensitivelyKeepingBestConfidence() {
        val result = OcrUsernameExtractor.extract("u / spez\nu/spez\n/u/SPEZ")
        assertEquals(1, result.size)
        assertEquals("spez", result.single().username.lowercase())
        assertTrue(result.single().confidence >= 0.9f)
    }

    @Test
    fun explicitOutranksNoisy() {
        val result = OcrUsernameExtractor.extract("u/zeta\nu / alpha")
        assertEquals(listOf("zeta", "alpha"), result.map { it.username })
    }

    @Test
    fun deterministicTieBreakAlphabetical() {
        val a = names("u/zeta\nu/alpha\nu/mike")
        assertEquals(listOf("alpha", "mike", "zeta"), a)
        assertEquals(a, names("u/mike\nu/zeta\nu/alpha"))
        assertEquals(a, names("u/zeta\nu/alpha\nu/mike"))
    }
}
