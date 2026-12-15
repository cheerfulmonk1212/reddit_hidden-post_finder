package com.redtrace.app.core.ocr

import com.redtrace.app.domain.repository.ScreenshotScannerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class OcrModule {

    @Binds
    @Singleton
    abstract fun bindScreenshotScannerRepository(
        impl: ScreenshotScannerRepositoryImpl,
    ): ScreenshotScannerRepository
}
