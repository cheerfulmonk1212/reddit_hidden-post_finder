package com.redtrace.app.domain.parser

import java.net.URI
import java.util.Locale

object UsernameNormalizer {
    private val USERNAME_REGEX = Regex("^[A-Za-z0-9_-]{3,20}$")

    private val ALLOWED_REDDIT_HOSTS = setOf(
        "reddit.com",
        "www.reddit.com",
        "old.reddit.com",
        "np.reddit.com",
        "m.reddit.com",
        "sh.reddit.com",
        "new.reddit.com",
    )

    private val ALLOWED_PROFILE_SUBPATHS = setOf(
        "overview",
        "submitted",
        "comments",
        "posts",
        "gilded",
        "upvoted",
        "downvoted",
        "saved",
        "hidden",
        "about.json",
        "submitted.json",
        "comments.json",
    )

    fun isValidUsername(username: String): Boolean = USERNAME_REGEX.matches(username)

    fun normalize(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        if (containsDangerousSequence(trimmed)) return null

        // Fast path: raw username
        if (isValidUsername(trimmed)) {
            return trimmed
        }

        val candidate = when {
            looksLikeUrlOrRedditHost(trimmed) -> extractFromUrl(trimmed)
            else -> extractFromPrefixedHandle(trimmed)
        } ?: return null

        return candidate.takeIf { isValidUsername(it) }
    }

    private fun containsDangerousSequence(input: String): Boolean {
        val lower = input.lowercase(Locale.ROOT)
        if (input.any { it.code < 0x20 || it.code == 0x7F }) return true
        if ('\\' in input) return true
        if (".." in lower || "%2e" in lower || "%2f" in lower || "%5c" in lower) return true
        return false
    }

    private fun looksLikeUrlOrRedditHost(input: String): Boolean {
        val lower = input.lowercase(Locale.ROOT)
        if ("://" in lower) return true
        val firstSegment = lower.substringBefore('/').substringBefore('?').substringBefore('#')
        return firstSegment in ALLOWED_REDDIT_HOSTS || firstSegment.contains('.')
    }

    private fun extractFromUrl(input: String): String? {
        val withScheme = if ("://" in input) input else "https://$input"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.userInfo != null) return null

        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in ALLOWED_REDDIT_HOSTS) return null

        val rawPath = uri.rawPath ?: return null
        if (containsDangerousSequence(rawPath)) return null

        return extractFromPathSegments(rawPath)
    }

    private fun extractFromPrefixedHandle(input: String): String? {
        val withoutQueryOrFragment = input.substringBefore('?').substringBefore('#')
        return extractFromPathSegments(withoutQueryOrFragment)
    }

    private fun extractFromPathSegments(path: String): String? {
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return null

        val prefix = segments[0].lowercase(Locale.ROOT)
        if (prefix != "u" && prefix != "user") return null

        if (segments.size > 2) {
            val extraSegments = segments.subList(2, segments.size)
            if (extraSegments.any { it.lowercase(Locale.ROOT) !in ALLOWED_PROFILE_SUBPATHS }) {
                return null
            }
        }

        return segments[1]
    }
}
