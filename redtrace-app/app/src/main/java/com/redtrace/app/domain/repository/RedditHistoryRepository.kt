package com.redtrace.app.domain.repository

import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.CommentContext
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import kotlinx.coroutines.flow.Flow

interface RedditHistoryRepository {
    suspend fun lookupInitial(
        username: String,
        forceRefresh: Boolean = false,
    ): LookupPageResult

    suspend fun loadMore(
        username: String,
        cursor: PaginationCursor,
    ): LookupPageResult

    suspend fun fetchCommentContext(comment: RedditActivityItem): CommentContext

    fun observeActivities(
        username: String,
        filter: ActivityFilter,
    ): Flow<List<RedditActivityItem>>

    fun observeProfileSummary(username: String): Flow<ProfileSummary?>
}
