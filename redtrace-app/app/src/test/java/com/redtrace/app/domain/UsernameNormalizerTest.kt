package com.redtrace.app.domain

import com.redtrace.app.domain.parser.UsernameNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameNormalizerTest {

    private fun n(s: String) = UsernameNormalizer.normalize(s)

    @Test
    fun rawHandlesAndPrefixes() {
        assertEquals("spez", n("spez"))
        assertEquals("spez", n("  spez \n"))
        assertEquals("spez", n("u/spez"))
        assertEquals("spez", n("/u/spez"))
        assertEquals("spez", n("U/spez"))
        assertEquals("spez", n("/user/spez"))
        assertEquals("a_b-c9", n("u/a_b-c9"))
        assertEquals("Spez", n("u/Spez")) // case preserved
    }

    @Test
    fun trailingSlashQueryAndFragment() {
        assertEquals("spez", n("u/spez/"))
        assertEquals("spez", n("u/spez?utm_source=share"))
        assertEquals("spez", n("/u/spez/#top"))
    }

    @Test
    fun urls() {
        assertEquals("spez", n("https://www.reddit.com/user/spez"))
        assertEquals("spez", n("https://www.reddit.com/user/spez/"))
        assertEquals("spez", n("https://old.reddit.com/u/spez"))
        assertEquals("spez", n("https://reddit.com/u/spez?x=1&y=2"))
        assertEquals("spez", n("http://np.reddit.com/u/spez"))
        assertEquals("spez", n("https://www.reddit.com/user/spez/comments"))
        assertEquals("spez", n("https://www.reddit.com/user/spez/submitted.json"))
        assertEquals("spez", n("reddit.com/u/spez"))
        assertEquals("spez", n("www.reddit.com/user/spez/"))
        assertEquals("spez", n("HTTPS://WWW.REDDIT.COM/u/spez"))
    }

    @Test
    fun validityBoundaries() {
        assertTrue(UsernameNormalizer.isValidUsername("abc"))
        assertTrue(UsernameNormalizer.isValidUsername("a".repeat(20)))
        assertFalse(UsernameNormalizer.isValidUsername("ab"))
        assertFalse(UsernameNormalizer.isValidUsername("a".repeat(21)))
        assertFalse(UsernameNormalizer.isValidUsername(""))
        assertFalse(UsernameNormalizer.isValidUsername("ab cd"))
        assertFalse(UsernameNormalizer.isValidUsername("abc\n"))
        assertFalse(UsernameNormalizer.isValidUsername("abc!"))
        assertFalse(UsernameNormalizer.isValidUsername("ünïcode"))
    }

    @Test
    fun invalidLengthsRejected() {
        assertNull(n("ab"))
        assertNull(n("u/ab"))
        assertNull(n("a".repeat(21)))
        assertNull(n("u/" + "a".repeat(21)))
        assertEquals("a".repeat(20), n("u/" + "a".repeat(20)))
        assertNull(n("https://www.reddit.com/user/ab"))
    }

    @Test
    fun blankAndGarbageRejected() {
        assertNull(n(""))
        assertNull(n("   "))
        assertNull(n("u/"))
        assertNull(n("/u/"))
        assertNull(n("u/sp ez"))
        assertNull(n("u/spez!"))
        assertNull(n("u/sp€z"))
        assertNull(n("hello world"))
        assertNull(n("r/askreddit"))
        assertNull(n("https://www.reddit.com/r/test"))
    }

    @Test
    fun pathInjectionRejected() {
        assertNull(n("u/../etc"))
        assertNull(n("../spez"))
        assertNull(n("u/spez/../admin"))
        assertNull(n("u/spez%2Fadmin"))
        assertNull(n("u/%2e%2e"))
        assertNull(n("u/spez\\admin"))
        assertNull(n("u/spez\nadmin"))
        assertNull(n("u/spez\u0000"))
        assertNull(n("/user/spez/comments/abc123"))
        assertNull(n("u/spez/evil"))
        assertNull(n("https://www.reddit.com/u/spez/..%2f..%2fadmin"))
    }

    @Test
    fun spoofedOrNonRedditHostsRejected() {
        assertNull(n("https://evil.com/u/spez"))
        assertNull(n("https://reddit.com.evil.com/u/spez"))
        assertNull(n("https://evilreddit.com/u/spez"))
        assertNull(n("https://user@www.reddit.com/u/spez"))
        assertNull(n("https://www.reddit.com@evil.com/u/spez"))
        assertNull(n("ftp://www.reddit.com/u/spez"))
        assertNull(n("javascript:alert(1)"))
        assertNull(n("file:///u/spez"))
    }
}
