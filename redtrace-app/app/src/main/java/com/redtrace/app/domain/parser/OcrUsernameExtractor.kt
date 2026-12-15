package com.redtrace.app.domain.parser

import com.redtrace.app.domain.model.UsernameCandidate
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

data class OcrTextLine(
    val text: String,
    val normalizedTop: Float = 0.5f,
    val normalizedLeft: Float = 0.0f,
)

object OcrUsernameExtractor {
    private const val AUTO_MODERATOR = "automoderator"
    private const val TOP_THIRD_THRESHOLD = 0.34f

    private val SUBREDDIT_PATTERN = Regex("(?<![A-Za-z0-9_-])/?[rR]\\s*[/\\\\]\\s*[A-Za-z0-9_]{2,21}(?![A-Za-z0-9_-])")
    private val URL_SUBREDDIT_PATTERN = Regex("https?://[^\\s]+/r/[A-Za-z0-9_]{2,21}[^\\s]*", RegexOption.IGNORE_CASE)

    private val EXPLICIT_U_PATTERN = Regex("(?<![A-Za-z0-9_-])/?[uU]/([A-Za-z0-9_-]{3,20})(?![A-Za-z0-9_-])")
    private val NOISY_U_PATTERN = Regex("(?<![A-Za-z0-9_-])/?[uU]\\s*[/\\\\]\\s*([A-Za-z0-9_-]{3,20})(?![A-Za-z0-9_-])")

    private val ADJACENT_OP_BEFORE = Regex("(?<![A-Za-z0-9_/-])([A-Za-z0-9_-]{3,20})\\s*(?:[\\u2022\\u00B7|\\-]\\s*)?OP\\b")
    private val ADJACENT_OP_AFTER = Regex("\\bOP\\s*[\\u2022\\u00B7|]\\s*([A-Za-z0-9_-]{3,20})(?![A-Za-z0-9_-])")

    private val ADJACENT_TIMESTAMP_PATTERN = Regex(
        "(?<![A-Za-z0-9_/-])([A-Za-z0-9_-]{3,20})\\s*[\\u2022\\u00B7*]\\s*(?:\\d+\\s*(?:mo|hr|hrs|min|mins|sec|[smhdy])(?:\\.?(?:\\s*ago)?)?|just\\s+now)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val DURATION_TOKEN_PATTERN = Regex("^\\d+(?:mo|hr|hrs|min|mins|sec|[smhdy])$", RegexOption.IGNORE_CASE)

    private val RESERVED_UI_WORDS = setOf(
        "reddit",
        "popular",
        "home",
        "anonymous",
        "promoted",
        "share",
        "reply",
        "upvote",
        "downvote",
        "upvotes",
        "downvotes",
        "award",
        "awards",
        "comments",
        "comment",
        "posts",
        "post",
        "about",
        "overview",
        "saved",
        "history",
        "search",
        "explore",
        "create",
        "inbox",
        "chat",
        "profile",
        "settings",
        "follow",
        "following",
        "followers",
        "joined",
        "join",
        "karma",
        "cake",
        "day",
        "days",
        "hours",
        "minutes",
        "years",
        "ago",
        "now",
        "edited",
        "deleted",
        "removed",
        "best",
        "top",
        "new",
        "hot",
        "controversial",
        "rising",
        "live",
        "sort",
        "filter",
        "more",
        "less",
        "view",
        "all",
        "open",
        "app",
        "continue",
        "cancel",
        "close",
        "back",
        "next",
        "done",
        "hide",
        "report",
        "block",
        "copy",
        "link",
        "mod",
        "admin",
        "sponsored",
        "advertisement",
        "subscribe",
        "subscribed",
        "community",
        "communities",
        "notifications",
        "messages",
        "login",
        "logout",
        "signup",
        "sign",
        "trending",
        "watch",
        "news",
        "latest",
        "answers",
    )

    fun extract(ocrText: String): List<UsernameCandidate> {
        if (ocrText.isBlank()) return emptyList()
        val rawLines = ocrText.lines()
        val denominator = max(1, rawLines.size)
        val lines = rawLines.mapIndexed { index, text ->
            OcrTextLine(
                text = text,
                normalizedTop = index.toFloat() / denominator.toFloat(),
            )
        }
        return extractFromLines(lines)
    }

    fun extractFromLines(lines: List<OcrTextLine>): List<UsernameCandidate> {
        if (lines.isEmpty()) return emptyList()

        val bestByLower = LinkedHashMap<String, UsernameCandidate>()

        fun record(rawHandle: String, confidence: Float, reason: String) {
            val cleaned = rawHandle.trim()
            if (!UsernameNormalizer.isValidUsername(cleaned)) return
            val lower = cleaned.lowercase(Locale.ROOT)
            if (lower in RESERVED_UI_WORDS) return
            if (cleaned.all { it.isDigit() }) return
            if (DURATION_TOKEN_PATTERN.matches(cleaned)) return

            val isAutoMod = lower == AUTO_MODERATOR
            val effectiveConfidence = if (isAutoMod) min(confidence, 0.15f) else confidence
            val candidate = UsernameCandidate(
                username = cleaned,
                confidence = effectiveConfidence,
                matchReason = reason,
                isAutoModerator = isAutoMod,
            )

            val existing = bestByLower[lower]
            if (existing == null || candidate.confidence > existing.confidence) {
                bestByLower[lower] = candidate
            }
        }

        for (line in lines) {
            val text = line.text.trim()
            if (text.isEmpty()) continue

            // Mask subreddit tokens so they are never treated as usernames.
            val sanitizedForBare = text
                .replace(URL_SUBREDDIT_PATTERN, " ")
                .replace(SUBREDDIT_PATTERN, " ")

            // 1. Exact u/username or /u/username
            for (match in EXPLICIT_U_PATTERN.findAll(sanitizedForBare)) {
                record(match.groupValues[1], 0.95f, "explicit_u_prefix")
            }

            // 2. OCR spacing / slash noise: "u / username", "u\username"
            for (match in NOISY_U_PATTERN.findAll(sanitizedForBare)) {
                record(match.groupValues[1], 0.88f, "noisy_u_prefix")
            }

            // 3. Bare handle adjacent to OP badge
            for (match in ADJACENT_OP_BEFORE.findAll(sanitizedForBare)) {
                record(match.groupValues[1], 0.82f, "adjacent_to_op")
            }
            for (match in ADJACENT_OP_AFTER.findAll(sanitizedForBare)) {
                record(match.groupValues[1], 0.82f, "adjacent_to_op")
            }

            // 4. Bare handle adjacent to relative timestamp ("alice • 3h", "bob · 2d")
            for (match in ADJACENT_TIMESTAMP_PATTERN.findAll(sanitizedForBare)) {
                record(match.groupValues[1], 0.78f, "adjacent_to_timestamp")
            }

            // 5. Bare handle in top-third profile header (standalone token line)
            if (line.normalizedTop <= TOP_THIRD_THRESHOLD) {
                val trimmedBare = sanitizedForBare.trim()
                if (trimmedBare.isNotEmpty() && !trimmedBare.contains(' ') && UsernameNormalizer.isValidUsername(trimmedBare)) {
                    record(trimmedBare, 0.70f, "top_third_header")
                }
            }
        }

        return bestByLower.values.sortedWith(
            compareBy<UsernameCandidate>(
                { it.isAutoModerator },
                { -it.confidence },
                { it.username.lowercase(Locale.ROOT) },
            ),
        )
    }
}
