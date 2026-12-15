package com.redtrace.app.domain.parser

import kotlin.math.max

object BitmapSampleSizeCalculator {
    const val MAX_OCR_EDGE_PX = 1600
    const val MAX_SCREENING_EDGE_PX = 960

    private const val MAX_POWER_OF_TWO = 1 shl 30

    /**
     * Computes a power-of-two `BitmapFactory.Options.inSampleSize` value (>= 1)
     * that guarantees the downsampled image's longest edge is <= [maxEdge].
     *
     * Returns 1 defensively when any dimension or [maxEdge] is <= 0.
     */
    fun calculateInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        maxEdge: Int = MAX_OCR_EDGE_PX,
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0 || maxEdge <= 0) {
            return 1
        }

        val longestEdge = max(rawWidth, rawHeight).toLong()
        val limit = maxEdge.toLong()
        if (longestEdge <= limit) {
            return 1
        }

        var inSampleSize = 1
        while (inSampleSize < MAX_POWER_OF_TWO && longestEdge > limit * inSampleSize.toLong()) {
            inSampleSize = inSampleSize shl 1
        }
        return inSampleSize
    }
}
