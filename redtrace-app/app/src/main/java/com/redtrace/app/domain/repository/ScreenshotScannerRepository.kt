package com.redtrace.app.domain.repository

import com.redtrace.app.domain.model.ScreenshotScanResult

interface ScreenshotScannerRepository {
    suspend fun scanMostRecentRedditScreenshot(): ScreenshotScanResult

    suspend fun scanImageUri(contentUri: String): ScreenshotScanResult

    fun close()
}
