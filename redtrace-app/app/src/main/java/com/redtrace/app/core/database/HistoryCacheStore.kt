package com.redtrace.app.core.database

import androidx.room.withTransaction
import com.redtrace.app.core.database.DatabaseMappers.toCachedEntity
import com.redtrace.app.core.database.DatabaseMappers.toCursor
import com.redtrace.app.core.database.DatabaseMappers.toDomain
import com.redtrace.app.core.database.dao.BookmarkedItemDao
import com.redtrace.app.core.database.dao.CachedActivityDao
import com.redtrace.app.core.database.dao.CachedProfileDao
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class CachedProfileSnapshot(
    val summary: ProfileSummary,
    val nextCursor: PaginationCursor,
)

interface HistoryCacheStore {
    suspend fun getCachedProfile(usernameLower: String): CachedProfileSnapshot?

    suspend fun getCachedActivities(usernameLower: String): List<RedditActivityItem>

    suspend fun saveLookupResult(
        usernameLower: String,
        profile: ProfileSummary,
        items: List<RedditActivityItem>,
        nextCursor: PaginationCursor,
        replaceExisting: Boolean,
    )

    fun observeActivities(usernameLower: String): Flow<List<RedditActivityItem>>

    fun observeProfileSummary(usernameLower: String): Flow<ProfileSummary?>

    suspend fun getBookmarkedFullnames(): Set<String>
}

@Singleton
class RoomHistoryCacheStore @Inject constructor(
    private val database: RedTraceDatabase,
    private val cachedActivityDao: CachedActivityDao,
    private val cachedProfileDao: CachedProfileDao,
    private val bookmarkedItemDao: BookmarkedItemDao,
) : HistoryCacheStore {

    override suspend fun getCachedProfile(usernameLower: String): CachedProfileSnapshot? {
        val entity = cachedProfileDao.getByUsername(usernameLower) ?: return null
        return CachedProfileSnapshot(
            summary = entity.toDomain(),
            nextCursor = entity.toCursor(),
        )
    }

    override suspend fun getCachedActivities(usernameLower: String): List<RedditActivityItem> {
        val bookmarked = bookmarkedItemDao.getAllFullnames().toHashSet()
        return cachedActivityDao.getByUsername(usernameLower).map { entity ->
            entity.toDomain(isBookmarked = entity.fullname in bookmarked)
        }
    }

    override suspend fun saveLookupResult(
        usernameLower: String,
        profile: ProfileSummary,
        items: List<RedditActivityItem>,
        nextCursor: PaginationCursor,
        replaceExisting: Boolean,
    ) {
        val cachedAt = profile.fetchedAtEpochMillis
        val activityEntities = items.map { item ->
            item.toCachedEntity(
                usernameLower = usernameLower,
                cachedAtEpochMillis = cachedAt,
            )
        }
        val profileEntity = profile.toCachedEntity(
            usernameLower = usernameLower,
            nextCursor = nextCursor,
        )
        database.withTransaction {
            if (replaceExisting) {
                cachedActivityDao.deleteByUsername(usernameLower)
            }
            if (activityEntities.isNotEmpty()) {
                cachedActivityDao.upsertAll(activityEntities)
            }
            cachedProfileDao.upsert(profileEntity)
        }
    }

    override fun observeActivities(usernameLower: String): Flow<List<RedditActivityItem>> =
        combine(
            cachedActivityDao.observeByUsername(usernameLower),
            bookmarkedItemDao.observeFullnames(),
        ) { entities, bookmarkedFullnames ->
            val bookmarkedSet = bookmarkedFullnames.toHashSet()
            entities.map { entity ->
                entity.toDomain(isBookmarked = entity.fullname in bookmarkedSet)
            }
        }

    override fun observeProfileSummary(usernameLower: String): Flow<ProfileSummary?> =
        cachedProfileDao.observeByUsername(usernameLower).map { it?.toDomain() }

    override suspend fun getBookmarkedFullnames(): Set<String> =
        bookmarkedItemDao.getAllFullnames().toHashSet()
}
