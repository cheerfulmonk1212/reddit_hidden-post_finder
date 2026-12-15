package com.redtrace.app.core.security

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {

    @Provides
    @Singleton
    fun provideIncomingIntentSanitizer(
        @ApplicationContext context: Context,
    ): IncomingIntentSanitizer = IncomingIntentSanitizer(context)

    @Provides
    @Singleton
    fun provideBiometricAuthManager(
        @ApplicationContext context: Context,
    ): BiometricAuthManager = BiometricAuthManager(context)

    @Provides
    @Singleton
    fun provideHistoryExporter(
        @ApplicationContext context: Context,
    ): HistoryExporter = HistoryExporter(context)
}
