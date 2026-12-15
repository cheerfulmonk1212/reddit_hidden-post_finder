package com.redtrace.app.domain.parser

data class MarkerScoreResult(
    val score: Int,
    val isLikelyReddit: Boolean,
    val matchedMarkers: Set<String>,
)

object RedditMarkerScorer {
    const val DEFAULT_THRESHOLD = 3

    private val FILENAME_REDDIT_REGEX = Regex(
        "(?i)(reddit|frontpage|narwhal|relay|infinity|boost)",
    )

    private val U_HANDLE_REGEX = Regex("(?<![A-Za-z0-9_-])/?[uU]\\s*[/\\\\]\\s*[A-Za-z0-9_-]{3,20}(?![A-Za-z0-9_-])")
    private val R_SUBREDDIT_REGEX = Regex("(?<![A-Za-z0-9_-])/?[rR]\\s*[/\\\\]\\s*[A-Za-z0-9_]{2,21}(?![A-Za-z0-9_-])")
    private val REDDIT_DOMAIN_REGEX = Regex("(?i)\\b(?:(?:old|www|np|m|sh)\\.)?reddit\\.com\\b|\\bredd\\.it\\b")
    private val REDDIT_BRAND_REGEX = Regex("(?i)\\breddit\\b")
    private val UPVOTE_REGEX = Regex("(?i)\\b(?:upvote|downvote|upvotes|downvotes)\\b")
    private val KARMA_REGEX = Regex("(?i)\\bkarma\\b")
    private val AWARD_REGEX = Regex("(?i)\\baward\\b")
    private val AUTOMOD_REGEX = Regex("(?i)\\bautomoderator\\b")
    private val REPLY_REGEX = Regex("(?i)\\breply\\b")
    private val SHARE_REGEX = Regex("(?i)\\bshare\\b")
    private val OP_BADGE_REGEX = Regex("\\bOP\\b")
    private val POSTED_BY_REGEX = Regex("(?i)\\bposted\\s+by\\b")
    private val COMMENTS_REGEX = Regex("(?i)\\bcomments?\\b")
    private val RELATIVE_TIME_REGEX = Regex("(?i)[\\u2022\\u00B7*]\\s*\\d+\\s*(?:mo|hr|min|[smhdy])\\b")

    fun matchesRedditFilename(displayName: String): Boolean {
        if (displayName.isBlank()) return false
        return FILENAME_REDDIT_REGEX.containsMatchIn(displayName)
    }

    fun score(
        ocrText: String,
        threshold: Int = DEFAULT_THRESHOLD,
    ): MarkerScoreResult {
        if (ocrText.isBlank()) {
            return MarkerScoreResult(score = 0, isLikelyReddit = false, matchedMarkers = emptySet())
        }

        var total = 0
        val matched = LinkedHashSet<String>()

        fun check(regex: Regex, weight: Int, markerName: String) {
            if (regex.containsMatchIn(ocrText)) {
                total += weight
                matched += markerName
            }
        }

        check(U_HANDLE_REGEX, 3, "u_handle")
        check(R_SUBREDDIT_REGEX, 3, "r_subreddit")
        check(REDDIT_DOMAIN_REGEX, 3, "reddit_domain")
        check(REDDIT_BRAND_REGEX, 2, "reddit_brand")
        check(UPVOTE_REGEX, 2, "upvote")
        check(KARMA_REGEX, 2, "karma")
        check(AWARD_REGEX, 2, "award")
        check(AUTOMOD_REGEX, 2, "automoderator")
        check(REPLY_REGEX, 1, "reply")
        check(SHARE_REGEX, 1, "share")
        check(OP_BADGE_REGEX, 1, "op_badge")
        check(POSTED_BY_REGEX, 1, "posted_by")
        check(COMMENTS_REGEX, 1, "comments")
        check(RELATIVE_TIME_REGEX, 1, "relative_timestamp")

        return MarkerScoreResult(
            score = total,
            isLikelyReddit = total >= threshold,
            matchedMarkers = matched,
        )
    }
}
