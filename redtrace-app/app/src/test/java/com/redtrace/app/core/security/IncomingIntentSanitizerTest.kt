package com.redtrace.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingIntentSanitizerTest {

    private fun text(s: String?) = IncomingIntentSanitizer.extractUsernameFromSharedText(s)

    @Test
    fun wholePayloadHandlesAndProfileUrls() {
        assertEquals("spez", text("spez"))
        assertEquals("spez", text("u/spez"))
        assertEquals("spez", text("/u/spez"))
        assertEquals("spez", text("  https://www.reddit.com/user/spez/?utm_source=share  "))
        assertEquals("spez", text("https://old.reddit.com/u/spez"))
    }

    @Test
    fun shareSheetCaptionsWithExplicitMarkers() {
        assertEquals("spez", text("Check out this profile https://www.reddit.com/user/spez/ via Reddit"))
        assertEquals("spez", text("Look at u/spez."))
        assertEquals("spez", text("(u/spez)"))
        assertEquals("alpha", text("u/alpha and u/beta"))
    }

    @Test
    fun proseWithoutMarkersIsNeverTreatedAsHandle() {
        assertNull(text("hello world spez"))
        assertNull(text("I love reddit"))
        assertNull(text("see you tomorrow"))
        assertNull(text(""))
        assertNull(text("   "))
        assertNull(text(null))
    }

    @Test
    fun hostileSharedTextRejected() {
        assertNull(text("https://evil.com/u/spez"))
        assertNull(text("https://reddit.com.evil.com/u/spez"))
        assertNull(text("javascript:alert(1)"))
        assertNull(text("u/../../etc/passwd"))
        assertNull(text("u/ab"))
        assertNull(text("file:///u/spez"))
        assertNull(text("visit https://evil.com/?next=u/spez now"))
    }

    @Test
    fun incomingImageUriSanitization() {
        assertEquals(
            "content://media/external/images/media/42",
            IncomingIntentSanitizer.sanitizeIncomingImageUri("  content://media/external/images/media/42 "),
        )
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri(null))
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri("file:///sdcard/a.png"))
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri("android.resource://com.redtrace.app/1"))
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri("content://media/external/../x"))
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri("content://com.redtrace.app.fileprovider/exports/a.json"))
        assertNull(IncomingIntentSanitizer.sanitizeIncomingImageUri("content://my.app.provider/x", "my.app"))
        assertEquals(
            "content://other.provider/x",
            IncomingIntentSanitizer.sanitizeIncomingImageUri("content://other.provider/x", "my.app"),
        )
    }

    @Test
    fun externalUrlSanitization() {
        assertEquals("https://www.reddit.com/r/test", IncomingIntentSanitizer.sanitizeExternalUrl("https://www.reddit.com/r/test"))
        assertNull(IncomingIntentSanitizer.sanitizeExternalUrl("http://www.reddit.com/r/test"))
        assertNull(IncomingIntentSanitizer.sanitizeExternalUrl("intent://x#Intent;end"))
        assertNull(IncomingIntentSanitizer.sanitizeExternalUrl("https://reddit.com.evil.com/"))
        assertNull(IncomingIntentSanitizer.sanitizeExternalUrl(null))
    }
}
