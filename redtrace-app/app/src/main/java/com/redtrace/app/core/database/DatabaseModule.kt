package com.redtrace.app.core.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.redtrace.app.core.database.dao.BookmarkedItemDao
import com.redtrace.app.core.database.dao.BookmarkedProfileDao
import com.redtrace.app.core.database.dao.CachedActivityDao
import com.redtrace.app.core.database.dao.CachedProfileDao
import com.redtrace.app.core.database.dao.RecentSearchDao
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideRedTraceDatabase(
        @ApplicationContext context: Context,
    ): RedTraceDatabase = Room.databaseBuilder(
        context,
        RedTraceDatabase::class.java,
        RedTraceDatabase.DATABASE_NAME,
    )
        .fallbackToDestructiveMigration()
        .build()

    @Provides
    fun provideCachedActivityDao(database: RedTraceDatabase): CachedActivityDao =
        database.cachedActivityDao()

    @Provides
    fun provideCachedProfileDao(database: RedTraceDatabase): CachedProfileDao =
        database.cachedProfileDao()

    @Provides
    fun provideRecentSearchDao(database: RedTraceDatabase): RecentSearchDao =
        database.recentSearchDao()

    @Provides
    fun provideBookmarkedProfileDao(database: RedTraceDatabase): BookmarkedProfileDao =
        database.bookmarkedProfileDao()

    @Provides
    fun provideBookmarkedItemDao(database: RedTraceDatabase): BookmarkedItemDao =
        database.bookmarkedItemDao()

    @Provides
    @Singleton
    fun provideSettingsDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile(SettingsRepositoryImpl.DATASTORE_NAME) },
    )

    @Provides
    @Singleton
    fun provideHistoryCacheStore(
        impl: RoomHistoryCacheStore,
    ): HistoryCacheStore = impl

    @Provides
    @Singleton
    fun provideLocalVaultRepository(
        impl: LocalVaultRepositoryImpl,
    ): LocalVaultRepository = impl

    @Provides
    @Singleton
    fun provideSettingsRepository(
        impl: SettingsRepositoryImpl,
    ): SettingsRepository = impl
}
