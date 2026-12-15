package com.redtrace.app.domain

import com.redtrace.app.domain.parser.UriSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UriSecurityPolicyTest {

    private fun img(s: String?) = UriSecurityPolicy.isSafeImageContentUri(s)
    private fun ext(s: String?) = UriSecurityPolicy.isSafeExternalRedditUrl(s)

    @Test
    fun allowsLegitimateContentImageUris() {
        assertTrue(img("content://media/external/images/media/1234"))
        assertTrue(img("content://com.android.providers.media.documents/document/image%3A1234"))
        assertTrue(img("content://com.google.android.apps.photos.contentprovider/1/2/mediakey"))
    }

    @Test
    fun rejectsNonContentSchemes() {
        assertFalse(img(null))
        assertFalse(img(""))
        assertFalse(img("   "))
        assertFalse(img("file:///sdcard/Pictures/a.jpg"))
        assertFalse(img("android.resource://com.redtrace.app/123"))
        assertFalse(img("android.resource://other.app/drawable/x"))
        assertFalse(img("http://example.com/a.jpg"))
        assertFalse(img("https://example.com/a.jpg"))
        assertFalse(img("javascript:alert(1)"))
        assertFalse(img("/sdcard/a.jpg"))
        assertFalse(img("content://"))
        assertFalse(img("content:///no/authority"))
    }

    @Test
    fun rejectsTraversal() {
        assertFalse(img("content://media/external/../secret"))
        assertFalse(img("content://media/external/%2e%2e/secret"))
        assertFalse(img("content://media/external/%252e%252e/secret"))
        assertFalse(img("content://media/external/..%2fsecret"))
        assertFalse(img("content://media/external\\..\\secret"))
        assertFalse(img("content://media/ext\u0000ernal/1"))
    }

    @Test
    fun rejectsOwnAppProviderAndInternalPaths() {
        assertFalse(img("content://com.redtrace.app.fileprovider/exports/a.json"))
        assertFalse(img("content://com.redtrace.app/files/x"))
        assertFalse(img("content://COM.REDTRACE.APP.fileprovider/exports/a.json"))
        assertFalse(img("content://media/data/data/com.redtrace.app/files/x.png"))
        assertFalse(img("content://media/data/user/0/com.redtrace.app/cache/x.png"))
        assertFalse(img("content://media/%2Fdata%2Fdata%2Fcom.redtrace.app%2Ffiles%2Fx"))
        assertFalse(img("content://media/proc/self/maps"))
    }

    @Test
    fun rejectsUserInfoAuthoritySpoof() {
        assertFalse(img("content://evil@media/external/1"))
        assertFalse(img("content://media@com.redtrace.app/files/1"))
    }

    @Test
    fun customPackageNameIsHonoured() {
        assertFalse(UriSecurityPolicy.isSafeImageContentUri("content://my.pkg.fileprovider/x", "my.pkg"))
        assertTrue(UriSecurityPolicy.isSafeImageContentUri("content://media/external/images/1", "my.pkg"))
    }

    @Test
    fun allowsOnlyHttpsRedditExternalLinks() {
        assertTrue(ext("https://www.reddit.com/r/test/comments/abc/title/"))
        assertTrue(ext("https://old.reddit.com/user/spez"))
        assertTrue(ext("https://reddit.com/u/spez?x=1"))
        assertTrue(ext("https://redd.it/abc"))
        assertTrue(ext("https://i.redd.it/x.jpg"))
        assertTrue(ext("https://www.reddit.com:443/r/test"))
        assertTrue(ext("HTTPS://WWW.REDDIT.COM/r/test"))
    }

    @Test
    fun rejectsDangerousExternalLinks() {
        assertFalse(ext(null))
        assertFalse(ext(""))
        assertFalse(ext("http://www.reddit.com/r/test"))
        assertFalse(ext("javascript:alert(1)"))
        assertFalse(ext("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(ext("intent:#Intent;component=com.evil/.X;end"))
        assertFalse(ext("content://media/external/images/1"))
        assertFalse(ext("file:///etc/passwd"))
        assertFalse(ext("data:text/html,<script>1</script>"))
        assertFalse(ext("//www.reddit.com/r/test"))
        assertFalse(ext("www.reddit.com/r/test"))
    }

    @Test
    fun rejectsSpoofedHosts() {
        assertFalse(ext("https://reddit.com.evil.com/r/test"))
        assertFalse(ext("https://evilreddit.com/"))
        assertFalse(ext("https://notreddit.com/"))
        assertFalse(ext("https://www.reddit.com@evil.com/"))
        assertFalse(ext("https://evil.com/?u=https://www.reddit.com/"))
        assertFalse(ext("https://evil.com/www.reddit.com"))
        assertFalse(ext("https://www.reddit.com:8443/r/test"))
        assertFalse(ext("https://www.reddit.com\\@evil.com/"))
        assertFalse(ext("https://www.reddit.com.evil.com\\.reddit.com/"))
    }

    @Test
    fun rejectsTraversalWhitespaceAndControlCharsInExternalUrl() {
        assertFalse(ext("https://www.reddit.com/a/../b"))
        assertFalse(ext("https://www.reddit.com/%2e%2e/b"))
        assertFalse(ext("https://www.reddit.com/r/te st"))
        assertFalse(ext("https://www.reddit.com/r/test\nHost: evil.com"))
    }

    @Test
    fun sanitizeReturnsUrlOrNull() {
        assertEquals("https://redd.it/abc", UriSecurityPolicy.sanitizeExternalRedditUrl("  https://redd.it/abc "))
        assertNull(UriSecurityPolicy.sanitizeExternalRedditUrl("http://redd.it/abc"))
        assertNull(UriSecurityPolicy.sanitizeExternalRedditUrl(null))
    }

    @Test
    fun permalinkBuilder() {
        assertEquals(
            "https://www.reddit.com/r/test/comments/abc/x/",
            UriSecurityPolicy.buildSafePermalinkUrl("/r/test/comments/abc/x/"),
        )
        assertEquals(
            "https://www.reddit.com/r/test/comments/abc/x/",
            UriSecurityPolicy.buildSafePermalinkUrl("r/test/comments/abc/x/"),
        )
        assertEquals(
            "https://www.reddit.com/r/test",
            UriSecurityPolicy.buildSafePermalinkUrl("https://www.reddit.com/r/test"),
        )
        assertNull(UriSecurityPolicy.buildSafePermalinkUrl(null))
        assertNull(UriSecurityPolicy.buildSafePermalinkUrl(""))
        assertNull(UriSecurityPolicy.buildSafePermalinkUrl("http://www.reddit.com/r/test"))
        assertNull(UriSecurityPolicy.buildSafePermalinkUrl("https://evil.com/r/test"))
        assertNull(UriSecurityPolicy.buildSafePermalinkUrl("/r/../../x"))
    }
}
