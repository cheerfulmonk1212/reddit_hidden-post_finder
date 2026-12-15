package com.redtrace.app.core.network

import com.redtrace.app.core.network.dto.ArcticShiftCommentDto
import com.redtrace.app.core.network.dto.ArcticShiftPostDto
import com.redtrace.app.core.network.dto.ArcticShiftPostsResponse
import com.redtrace.app.core.network.dto.DtoMappers
import com.redtrace.app.core.network.dto.DtoMappers.toDomain
import com.redtrace.app.core.network.dto.RedditAboutDataDto
import com.redtrace.app.core.network.dto.RedditListingResponse
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.SourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtoMappersTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    @Test
    fun utcParsingAcceptsIntDoubleAndStringAndRejectsGarbage() {
        assertEquals(1_700_000_000L, DtoMappers.parseUtcSeconds(JsonPrimitive(1_700_000_000L)))
        assertEquals(1_700_000_000L, DtoMappers.parseUtcSeconds(JsonPrimitive(1_700_000_000.0)))
        assertEquals(1_700_000_000L, DtoMappers.parseUtcSeconds(JsonPrimitive("1700000000")))
        assertEquals(1_700_000_000L, DtoMappers.parseUtcSeconds(JsonPrimitive("1700000000.5")))
        assertEquals(0L, DtoMappers.parseUtcSeconds(JsonPrimitive("yesterday")))
        assertEquals(0L, DtoMappers.parseUtcSeconds(null))
        assertNull(DtoMappers.parseUtcSecondsOrNull(null))
        assertNull(DtoMappers.parseUtcSecondsOrNull(JsonPrimitive(0)))
    }

    @Test
    fun urlsMustBeHttps() {
        assertEquals("https://i.redd.it/a.jpg?x=1&y=2", DtoMappers.sanitizeHttpsUrl("https://i.redd.it/a.jpg?x=1&amp;y=2"))
        assertNull(DtoMappers.sanitizeHttpsUrl("http://i.redd.it/a.jpg"))
        assertNull(DtoMappers.sanitizeHttpsUrl("javascript:alert(1)"))
        assertNull(DtoMappers.sanitizeHttpsUrl("self"))
        assertNull(DtoMappers.sanitizeHttpsUrl("  "))
        assertNull(DtoMappers.sanitizeHttpsUrl(null))
    }

    @Test
    fun iconPrefersSnoovatarAndSkipsInsecure() {
        assertEquals(
            "https://x/snoo.png",
            DtoMappers.resolveIconUrl(RedditAboutDataDto(snoovatarImg = "https://x/snoo.png", iconImg = "https://x/i.png")),
        )
        assertEquals(
            "https://x/i.png",
            DtoMappers.resolveIconUrl(RedditAboutDataDto(snoovatarImg = "http://x/snoo.png", iconImg = "https://x/i.png")),
        )
        assertNull(DtoMappers.resolveIconUrl(null))
    }

    @Test
    fun arcticPostMapsAndDetectsMedia() {
        val dto = ArcticShiftPostDto(
            id = "ABC", author = "spez", subreddit = "pics", title = "t", url = "https://i.redd.it/x.jpg",
            score = 7, createdUtc = JsonPrimitive(5L), over18 = true,
        )
        val item = dto.toDomain("fallback")!!
        assertEquals("t3_abc", item.fullname)
        assertEquals("abc", item.id)
        assertEquals(ActivityKind.POST, item.kind)
        assertTrue(item.isMedia)
        assertTrue(item.isNsfw)
        assertEquals(setOf(SourceKind.ARCTIC_SHIFT), item.sources)
        assertEquals("/r/pics/comments/abc/", item.permalink)
    }

    @Test
    fun textPostIsNotMediaAndMissingIdsAreDropped() {
        assertFalse(ArcticShiftPostDto(id = "a1", subreddit = "x", url = "https://example.com/article").toDomain("u")!!.isMedia)
        assertNull(ArcticShiftPostDto(id = null, name = null).toDomain("u"))
        assertNull(ArcticShiftPostDto(id = "  ").toDomain("u"))
    }

    @Test
    fun missingAuthorFallsBack() {
        val c = ArcticShiftCommentDto(id = "c1", body = "x", subreddit = "t", linkId = "t3_p1").toDomain("spez")!!
        assertEquals("spez", c.author)
        assertEquals("t1_c1", c.fullname)
        assertEquals("/r/t/comments/p1/_/c1/", c.permalink)
    }

    @Test
    fun lenientJsonParsingToleratesUnknownKeysAndOddTypes() {
        val body = """{"data":[{"id":"a1","created_utc":"1700000000","score":null,"future_field":{"x":1}}]}"""
        val parsed = json.decodeFromString(ArcticShiftPostsResponse.serializer(), body)
        val item = parsed.data.single().toDomain("u")!!
        assertEquals(1_700_000_000L, item.createdUtcSeconds)
        assertEquals(0, item.score)
    }

    @Test
    fun redditListingKindDrivesMappingAndMismatchIsDropped() {
        val body = """{"kind":"Listing","data":{"after":"t3_zzz","children":[
            {"kind":"t3","data":{"id":"p1","subreddit":"a","title":"T","selftext":"S","created_utc":1.7E9}},
            {"kind":"t1","data":{"id":"c1","subreddit":"a","body":"B","link_id":"t3_p1","created_utc":1700000001}}
        ]}}"""
        val listing = json.decodeFromString(RedditListingResponse.serializer(), body)
        assertEquals("t3_zzz", listing.data!!.after)
        val kids = listing.data!!.children
        val asPosts = kids.mapNotNull { it.toDomain(ActivityKind.POST, SourceKind.REDDIT_LIVE, "spez") }
        assertEquals(listOf("t3_p1"), asPosts.map { it.fullname })
        val asComments = kids.mapNotNull { it.toDomain(ActivityKind.COMMENT, SourceKind.REDDIT_LIVE, "spez") }
        assertEquals(listOf("t1_c1"), asComments.map { it.fullname })
        assertEquals(1_700_000_000L, asPosts[0].createdUtcSeconds)
        assertEquals("B", asComments[0].body)
    }
}
