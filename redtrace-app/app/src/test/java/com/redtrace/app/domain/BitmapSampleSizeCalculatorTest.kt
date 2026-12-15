package com.redtrace.app.domain

import com.redtrace.app.domain.parser.BitmapSampleSizeCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapSampleSizeCalculatorTest {

    private fun s(w: Int, h: Int, max: Int = 1600) = BitmapSampleSizeCalculator.calculateInSampleSize(w, h, max)

    @Test
    fun constantsMatchSpec() {
        assertEquals(1600, BitmapSampleSizeCalculator.MAX_OCR_EDGE_PX)
        assertEquals(960, BitmapSampleSizeCalculator.MAX_SCREENING_EDGE_PX)
    }

    @Test
    fun smallImagesAreNotSampled() {
        assertEquals(1, s(10, 10))
        assertEquals(1, s(1600, 1600))
        assertEquals(1, s(1600, 900))
        assertEquals(1, s(960, 960, 960))
    }

    @Test
    fun ocrLimit1600() {
        assertEquals(2, s(1601, 100))
        assertEquals(2, s(3200, 100))
        assertEquals(4, s(3201, 100))
        assertEquals(2, s(3000, 2000))
        assertEquals(2, s(1080, 2400)) // portrait phone screenshot
        assertEquals(4, s(1000, 4000)) // portrait
        assertEquals(4, s(4000, 1000)) // landscape
        assertEquals(8, s(12000, 9000))
    }

    @Test
    fun screeningLimit960() {
        val max = BitmapSampleSizeCalculator.MAX_SCREENING_EDGE_PX
        assertEquals(2, s(1920, 1080, max))
        assertEquals(4, s(1921, 1080, max))
        assertEquals(2, s(1080, 1920, max))
        assertEquals(8, s(4000, 3000, max))
    }

    @Test
    fun invalidDimensionsReturnOne() {
        assertEquals(1, s(0, 0))
        assertEquals(1, s(0, 5000))
        assertEquals(1, s(5000, 0))
        assertEquals(1, s(-1, 5000))
        assertEquals(1, s(5000, -1))
        assertEquals(1, s(5000, 5000, 0))
        assertEquals(1, s(5000, 5000, -10))
    }

    @Test
    fun invariantsHoldAcrossManySizes() {
        val sizes = listOf(1, 7, 959, 960, 961, 1599, 1600, 1601, 2999, 3200, 3201, 4096, 8191, 16384, 100_000, Int.MAX_VALUE)
        for (max in listOf(960, 1600)) {
            for (w in sizes) for (h in sizes) {
                val r = s(w, h, max)
                assertTrue("not power of two: $r", r >= 1 && (r and (r - 1)) == 0)
                val longest = maxOf(w, h).toLong()
                assertTrue("edge too large for ${w}x$h/$max -> $r", longest <= max.toLong() * r)
                if (r > 1) {
                    assertTrue("not minimal for ${w}x$h/$max -> $r", longest > max.toLong() * (r / 2))
                }
            }
        }
    }
}
