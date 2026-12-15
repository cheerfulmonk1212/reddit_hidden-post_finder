package com.redtrace.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.redtrace.app.core.database.entity.BookmarkedItemEntity
import com.redtrace.app.core.database.entity.BookmarkedProfileEntity
import com.redtrace.app.core.database.entity.CachedActivityEntity
import com.redtrace.app.core.database.entity.CachedProfileEntity
import com.redtrace.app.core.database.entity.RecentSearchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedActivityDao {
    @Query(
        "SELECT * FROM cached_activities WHERE username_lower = :usernameLower " +
            "ORDER BY created_utc_seconds DESC, fullname ASC",
    )
    fun observeByUsername(usernameLower: String): Flow<List<CachedActivityEntity>>

    @Query(
        "SELECT * FROM cached_activities WHERE username_lower = :usernameLower " +
            "ORDER BY created_utc_seconds DESC, fullname ASC",
    )
    suspend fun getByUsername(usernameLower: String): List<CachedActivityEntity>

    @Query("SELECT * FROM cached_activities WHERE fullname = :fullname LIMIT 1")
    suspend fun getByFullname(fullname: String): CachedActivityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CachedActivityEntity>)

    @Query("DELETE FROM cached_activities WHERE username_lower = :usernameLower")
    suspend fun deleteByUsername(usernameLower: String)

    @Query("DELETE FROM cached_activities WHERE cached_at_epoch_millis < :cutoffEpochMillis")
    suspend fun deleteOlderThan(cutoffEpochMillis: Long)

    @Query("DELETE FROM cached_activities")
    suspend fun deleteAll()
}

@Dao
interface CachedProfileDao {
    @Query("SELECT * FROM cached_profiles WHERE username_lower = :usernameLower LIMIT 1")
    fun observeByUsername(usernameLower: String): Flow<CachedProfileEntity?>

    @Query("SELECT * FROM cached_profiles WHERE username_lower = :usernameLower LIMIT 1")
    suspend fun getByUsername(usernameLower: String): CachedProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: CachedProfileEntity)

    @Query("DELETE FROM cached_profiles WHERE fetched_at_epoch_millis < :cutoffEpochMillis")
    suspend fun deleteOlderThan(cutoffEpochMillis: Long)

    @Query("DELETE FROM cached_profiles")
    suspend fun deleteAll()
}

@Dao
interface RecentSearchDao {
    @Query("SELECT * FROM recent_searches ORDER BY searched_at_epoch_millis DESC LIMIT 25")
    fun observeRecent(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: RecentSearchEntity)

    @Query("DELETE FROM recent_searches")
    suspend fun deleteAll()
}

@Dao
interface BookmarkedProfileDao {
    @Query("SELECT * FROM bookmarked_profiles ORDER BY bookmarked_at_epoch_millis DESC")
    fun observeAll(): Flow<List<BookmarkedProfileEntity>>

    @Query("SELECT * FROM bookmarked_profiles WHERE username_lower = :usernameLower LIMIT 1")
    suspend fun getByUsername(usernameLower: String): BookmarkedProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: BookmarkedProfileEntity)

    @Query("DELETE FROM bookmarked_profiles WHERE username_lower = :usernameLower")
    suspend fun deleteByUsername(usernameLower: String)

    @Query("DELETE FROM bookmarked_profiles")
    suspend fun deleteAll()
}

@Dao
interface BookmarkedItemDao {
    @Query("SELECT * FROM bookmarked_items ORDER BY bookmarked_at_epoch_millis DESC")
    fun observeAll(): Flow<List<BookmarkedItemEntity>>

    @Query("SELECT fullname FROM bookmarked_items")
    fun observeFullnames(): Flow<List<String>>

    @Query("SELECT fullname FROM bookmarked_items")
    suspend fun getAllFullnames(): List<String>

    @Query("SELECT * FROM bookmarked_items WHERE fullname = :fullname LIMIT 1")
    suspend fun getByFullname(fullname: String): BookmarkedItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: BookmarkedItemEntity)

    @Query("DELETE FROM bookmarked_items WHERE fullname = :fullname")
    suspend fun deleteByFullname(fullname: String)

    @Query("DELETE FROM bookmarked_items")
    suspend fun deleteAll()
}
