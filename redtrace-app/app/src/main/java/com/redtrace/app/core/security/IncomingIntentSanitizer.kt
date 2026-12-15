package com.redtrace.app.core.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.redtrace.app.domain.parser.UriSecurityPolicy
import com.redtrace.app.domain.parser.UsernameNormalizer
import java.util.Locale

sealed interface IncomingShareResult {
    data class Username(val username: String) : IncomingShareResult
    data class ImageUri(val contentUri: String) : IncomingShareResult
    data class Rejected(val reason: String) : IncomingShareResult
    data object Ignored : IncomingShareResult
}

/**
 * Sanitizes inbound `ACTION_SEND` intents (plain-text and image MIME types) and constructs
 * strictly validated external `ACTION_VIEW` intents for Reddit URLs.
 */
class IncomingIntentSanitizer(
    private val context: Context,
) {
    fun sanitize(intent: Intent?): IncomingShareResult {
        if (intent == null || intent.action != Intent.ACTION_SEND) {
            return IncomingShareResult.Ignored
        }

        val mimeType = intent.type?.lowercase(Locale.ROOT)?.trim().orEmpty()
        return when {
            mimeType == "text/plain" || mimeType.startsWith("text/") -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                val normalizedUsername = extractUsernameFromSharedText(sharedText)
                if (normalizedUsername != null) {
                    IncomingShareResult.Username(normalizedUsername)
                } else {
                    IncomingShareResult.Rejected(
                        "Shared text did not contain a valid Reddit username or profile URL.",
                    )
                }
            }

            mimeType.startsWith("image/") -> {
                val streamUri = IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java,
                ) ?: intent.clipData
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.uri

                val safeUri = sanitizeIncomingImageUri(
                    rawUri = streamUri?.toString(),
                    appPackageName = context.packageName,
                )
                if (safeUri != null) {
                    IncomingShareResult.ImageUri(safeUri)
                } else {
                    IncomingShareResult.Rejected(
                        "Rejected unsafe shared image URI.",
                    )
                }
            }

            else -> IncomingShareResult.Ignored
        }
    }

    fun buildSafeExternalViewIntent(rawUrl: String?): Intent? {
        val safeUrl = sanitizeExternalUrl(rawUrl) ?: return null
        return Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
    }

    fun buildSafePermalinkViewIntent(permalink: String?): Intent? {
        val safeUrl = UriSecurityPolicy.buildSafePermalinkUrl(permalink) ?: return null
        return buildSafeExternalViewIntent(safeUrl)
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val EDGE_PUNCTUATION = charArrayOf(
            '.', ',', ';', ':', '!', '?', '(', ')', '[', ']', '{', '}', '<', '>', '"', '\'',
        )

        /**
         * Pure JVM-testable parser for shared text payloads (raw username, `u/name`, Reddit
         * profile URL, or share-sheet text containing an explicit Reddit URL or `u/name`).
         */
        fun extractUsernameFromSharedText(sharedText: String?): String? {
            if (sharedText.isNullOrBlank()) return null
            val trimmed = sharedText.trim()

            // Fast path: the entire payload is a username, u/handle, or Reddit profile URL.
            UsernameNormalizer.normalize(trimmed)?.let { return it }

            // Embedded share-sheet caption path: only accept tokens that explicitly carry a
            // Reddit URL or a u/ or user/ prefix (never treat arbitrary prose words as handles).
            for (rawToken in trimmed.split(WHITESPACE_REGEX)) {
                val token = rawToken.trim(*EDGE_PUNCTUATION)
                if (token.isEmpty()) continue
                if (!looksLikeExplicitRedditToken(token)) continue
                UsernameNormalizer.normalize(token)?.let { return it }
            }

            return null
        }

        fun sanitizeIncomingImageUri(
            rawUri: String?,
            appPackageName: String = UriSecurityPolicy.APP_PACKAGE_NAME,
        ): String? {
            val trimmed = rawUri?.trim() ?: return null
            return trimmed.takeIf {
                UriSecurityPolicy.isSafeImageContentUri(it, appPackageName)
            }
        }

        fun sanitizeExternalUrl(rawUrl: String?): String? =
            UriSecurityPolicy.sanitizeExternalRedditUrl(rawUrl)

        private fun looksLikeExplicitRedditToken(token: String): Boolean {
            val lower = token.lowercase(Locale.ROOT)
            return "://" in lower ||
                "reddit.com/" in lower ||
                lower.startsWith("u/") ||
                lower.startsWith("/u/") ||
                lower.startsWith("user/") ||
                lower.startsWith("/user/")
        }
    }
}
