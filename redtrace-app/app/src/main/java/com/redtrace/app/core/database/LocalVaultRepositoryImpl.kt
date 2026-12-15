package com.redtrace.app.core.database

import android.content.Context
import coil3.SingletonImageLoader
import com.redtrace.app.core.database.DatabaseMappers.toBookmarkedItemEntity
import com.redtrace.app.core.database.DatabaseMappers.toDomain
import com.redtrace.app.core.database.dao.BookmarkedItemDao
import com.redtrace.app.core.database.dao.BookmarkedProfileDao
import com.redtrace.app.core.database.dao.CachedActivityDao
import com.redtrace.app.core.database.dao.CachedProfileDao
import com.redtrace.app.core.database.dao.RecentSearchDao
import com.redtrace.app.core.database.entity.BookmarkedProfileEntity
import com.redtrace.app.core.database.entity.RecentSearchEntity
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.repository.LocalVaultRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalVaultRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: RedTraceDatabase,
    private val cachedActivityDao: CachedActivityDao,
    private val cachedProfileDao: CachedProfileDao,
    private val recentSearchDao: RecentSearchDao,
    private val bookmarkedProfileDao: BookmarkedProfileDao,
    private val bookmarkedItemDao: BookmarkedItemDao,
) : LocalVaultRepository {

    override fun observeRecentSearches(): Flow<List<RecentSearch>> =
        recentSearchDao.observeRecent().map { list -> list.map { it.toDomain() } }

    override suspend fun recordRecentSearch(
        username: String,
        status: ProfileStatus,
    ) {
        val trimmed = username.trim()
        if (trimmed.isEmpty()) return
        recentSearchDao.upsert(
            RecentSearchEntity(
                usernameLower = trimmed.lowercase(Locale.ROOT),
                username = trimmed,
                status = status.name,
                searchedAtEpochMillis = System.currentTimeMillis(),
            ),
        )
    }

    override fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>> =
        bookmarkedProfileDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun toggleProfileBookmark(
        username: String,
        status: ProfileStatus,
    ) {
        val trimmed = username.trim()
        if (trimmed.isEmpty()) return
        val lower = trimmed.lowercase(Locale.ROOT)
        val existing = bookmarkedProfileDao.getByUsername(lower)
        if (existing != null) {
            bookmarkedProfileDao.deleteByUsername(lower)
        } else {
            bookmarkedProfileDao.upsert(
                BookmarkedProfileEntity(
                    usernameLower = lower,
                    username = trimmed,
                    status = status.name,
                    bookmarkedAtEpochMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    override fun observeBookmarkedItems(): Flow<List<RedditActivityItem>> =
        bookmarkedItemDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun toggleItemBookmark(fullname: String) {
        val normalized = fullname.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return
        val existing = bookmarkedItemDao.getByFullname(normalized)
        if (existing != null) {
            bookmarkedItemDao.deleteByFullname(normalized)
            return
        }
        val cached = cachedActivityDao.getByFullname(normalized) ?: return
        bookmarkedItemDao.upsert(
            cached.toBookmarkedItemEntity(bookmarkedAtEpochMillis = System.currentTimeMillis()),
        )
    }

    override suspend fun isCacheValid(
        username: String,
        ttlHours: Int,
        nowEpochMillis: Long,
    ): Boolean {
        val lower = username.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty() || ttlHours <= 0) return false
        val profile = cachedProfileDao.getByUsername(lower) ?: return false
        val ttlMillis = ttlHours.toLong() * MILLIS_PER_HOUR
        val ageMillis = nowEpochMillis - profile.fetchedAtEpochMillis
        return ageMillis in 0L until ttlMillis
    }

    override suspend fun clearExpiredCache(
        ttlHours: Int,
        nowEpochMillis: Long,
    ) {
        val safeHours = ttlHours.coerceAtLeast(0)
        val cutoff = nowEpochMillis - safeHours.toLong() * MILLIS_PER_HOUR
        cachedProfileDao.deleteOlderThan(cutoff)
        cachedActivityDao.deleteOlderThan(cutoff)
    }

    override suspend fun wipeAllLocalData() {
        withContext(Dispatchers.IO) {
            database.clearAllTables()

            runCatching {
                val imageLoader = SingletonImageLoader.get(context)
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
            }

            val exportsDir = File(context.cacheDir, EXPORTS_DIR_NAME)
            if (exportsDir.exists()) {
                exportsDir.deleteRecursively()
            }
        }
    }

    companion object {
        private const val MILLIS_PER_HOUR = 3_600_000L
        const val EXPORTS_DIR_NAME = "exports"
    }
}
