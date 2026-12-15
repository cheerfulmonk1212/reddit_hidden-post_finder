package com.redtrace.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.redtrace.app.core.database.dao.BookmarkedItemDao
import com.redtrace.app.core.database.dao.BookmarkedProfileDao
import com.redtrace.app.core.database.dao.CachedActivityDao
import com.redtrace.app.core.database.dao.CachedProfileDao
import com.redtrace.app.core.database.dao.RecentSearchDao
import com.redtrace.app.core.database.entity.BookmarkedItemEntity
import com.redtrace.app.core.database.entity.BookmarkedProfileEntity
import com.redtrace.app.core.database.entity.CachedActivityEntity
import com.redtrace.app.core.database.entity.CachedProfileEntity
import com.redtrace.app.core.database.entity.RecentSearchEntity

@Database(
    entities = [
        CachedActivityEntity::class,
        CachedProfileEntity::class,
        RecentSearchEntity::class,
        BookmarkedProfileEntity::class,
        BookmarkedItemEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class RedTraceDatabase : RoomDatabase() {
    abstract fun cachedActivityDao(): CachedActivityDao
    abstract fun cachedProfileDao(): CachedProfileDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun bookmarkedProfileDao(): BookmarkedProfileDao
    abstract fun bookmarkedItemDao(): BookmarkedItemDao

    companion object {
        const val DATABASE_NAME = "redtrace.db"
    }
}
