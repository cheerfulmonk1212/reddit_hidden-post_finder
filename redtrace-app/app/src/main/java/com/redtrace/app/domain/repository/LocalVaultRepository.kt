package com.redtrace.app.domain.repository

import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import kotlinx.coroutines.flow.Flow

interface LocalVaultRepository {
    fun observeRecentSearches(): Flow<List<RecentSearch>>

    suspend fun recordRecentSearch(
        username: String,
        status: ProfileStatus,
    )

    fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>>

    suspend fun toggleProfileBookmark(
        username: String,
        status: ProfileStatus,
    )

    fun observeBookmarkedItems(): Flow<List<RedditActivityItem>>

    suspend fun toggleItemBookmark(fullname: String)

    suspend fun isCacheValid(
        username: String,
        ttlHours: Int,
        nowEpochMillis: Long,
    ): Boolean

    suspend fun clearExpiredCache(
        ttlHours: Int,
        nowEpochMillis: Long,
    )

    suspend fun wipeAllLocalData()
}
