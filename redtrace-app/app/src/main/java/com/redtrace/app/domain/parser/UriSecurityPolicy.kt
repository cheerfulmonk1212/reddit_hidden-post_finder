package com.redtrace.app.domain.parser

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object UriSecurityPolicy {
    const val APP_PACKAGE_NAME = "com.redtrace.app"

    private val ALLOWED_EXTERNAL_REDDIT_HOSTS = setOf(
        "reddit.com",
        "www.reddit.com",
        "old.reddit.com",
        "np.reddit.com",
        "m.reddit.com",
        "sh.reddit.com",
        "new.reddit.com",
        "redd.it",
        "i.redd.it",
        "v.redd.it",
    )

    private val INTERNAL_ANDROID_STORAGE_MARKERS = listOf(
        "/data/data/",
        "/data/user/",
        "/data/user_de/",
        "/proc/",
    )

    private val URI_SCHEME_PREFIX_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    private val ALLOWED_PERMALINK_ROOT_SEGMENTS = setOf(
        "r",
        "u",
        "user",
        "comments",
        "gallery",
        "s",
    )

    private val APP_INTERNAL_DIR_MARKERS = listOf(
        "/files/",
        "/cache/",
        "/databases/",
        "/shared_prefs/",
        "/code_cache/",
    )

    /**
     * Validates that an incoming shared or picked image URI is strictly an external `content://` URI
     * free of path traversal or references to our own app's internal storage/provider.
     */
    fun isSafeImageContentUri(
        rawUri: String?,
        appPackageName: String = APP_PACKAGE_NAME,
    ): Boolean {
        if (rawUri.isNullOrBlank()) return false
        val trimmed = rawUri.trim()
        if (hasControlChars(trimmed)) return false

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "content") return false
        if (uri.userInfo != null) return false
        if (uri.port != -1) return false

        val authority = uri.rawAuthority?.lowercase(Locale.ROOT)?.trim()
        if (authority.isNullOrEmpty() || ':' in authority) return false

        val host = uri.host?.lowercase(Locale.ROOT)?.trim()
        val normalizedPkg = appPackageName.lowercase(Locale.ROOT).trim()
        if (normalizedPkg.isNotEmpty()) {
            val authorityTargetsApp = authority == normalizedPkg || authority.startsWith("$normalizedPkg.")
            val hostTargetsApp = host != null && (host == normalizedPkg || host.startsWith("$normalizedPkg."))
            if (authorityTargetsApp || hostTargetsApp) {
                return false
            }
        }

        val variants = buildDecodedVariants(trimmed) + buildDecodedVariants(uri.rawPath.orEmpty())
        for (variant in variants) {
            val lower = variant.lowercase(Locale.ROOT)
            if ("\\" in lower || ".." in lower) return false
            if (INTERNAL_ANDROID_STORAGE_MARKERS.any { it in lower }) return false
            if (normalizedPkg.isNotEmpty() && normalizedPkg in lower) {
                if (APP_INTERNAL_DIR_MARKERS.any { it in lower } || "/$normalizedPkg" in lower) {
                    return false
                }
            }
        }

        return true
    }

    /**
     * Validates that an external URL to launch via `ACTION_VIEW` is strictly an `https://` URL
     * pointing to an allowlisted Reddit host.
     */
    fun isSafeExternalRedditUrl(rawUrl: String?): Boolean =
        sanitizeExternalRedditUrl(rawUrl) != null

    fun sanitizeExternalRedditUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        if (hasControlChars(trimmed) || trimmed.any { it.isWhitespace() }) return null

        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https") return null
        if (uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null

        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in ALLOWED_EXTERNAL_REDDIT_HOSTS) return null

        val pathVariants = buildDecodedVariants(uri.rawPath.orEmpty())
        for (variant in pathVariants) {
            val lower = variant.lowercase(Locale.ROOT)
            if ("\\" in lower || ".." in lower) return null
        }

        return trimmed
    }

    fun buildSafePermalinkUrl(permalink: String?): String? {
        if (permalink.isNullOrBlank()) return null
        val trimmed = permalink.trim()
        if (hasControlChars(trimmed) || trimmed.any { it.isWhitespace() }) return null

        if (trimmed.startsWith("https://", ignoreCase = true)) {
            return sanitizeExternalRedditUrl(trimmed)
        }
        if (URI_SCHEME_PREFIX_REGEX.containsMatchIn(trimmed) || trimmed.startsWith("//")) {
            return null
        }

        val normalizedPath = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        val firstSegment = normalizedPath.removePrefix("/")
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .lowercase(Locale.ROOT)
        if (firstSegment !in ALLOWED_PERMALINK_ROOT_SEGMENTS) {
            return null
        }

        return sanitizeExternalRedditUrl("https://www.reddit.com$normalizedPath")
    }

    private fun hasControlChars(value: String): Boolean =
        value.any { it.code < 0x20 || it.code == 0x7F }

    private fun buildDecodedVariants(input: String): List<String> {
        if (input.isEmpty()) return emptyList()
        val once = runCatching {
            URLDecoder.decode(input.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(input)
        val twice = runCatching {
            URLDecoder.decode(once.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(once)
        return listOf(input, once, twice)
    }
}
