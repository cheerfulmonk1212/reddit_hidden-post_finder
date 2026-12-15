package com.redtrace.app.core.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPureHelpersTest {

    // EXIF orientation values per the EXIF/TIFF spec (independent oracle, not the production constants).
    private val normal = 1
    private val flipH = 2
    private val rotate180 = 3
    private val flipV = 4
    private val transpose = 5
    private val rotate90 = 6
    private val transverse = 7
    private val rotate270 = 8

    private fun t(o: Int) = SafeBitmapLoader.exifTransformForOrientation(o)

    @Test
    fun exifIdentityForNormalAndUnknownValues() {
        for (o in listOf(0, normal, 9, -1, 99)) assertTrue("orientation $o", t(o).isIdentity)
    }

    @Test
    fun exifRotations() {
        assertEquals(90f, t(rotate90).rotationDegrees, 0f)
        assertEquals(180f, t(rotate180).rotationDegrees, 0f)
        assertEquals(270f, t(rotate270).rotationDegrees, 0f)
        for (o in listOf(rotate90, rotate180, rotate270)) {
            assertFalse(t(o).flipHorizontal)
            assertFalse(t(o).flipVertical)
            assertFalse(t(o).isIdentity)
        }
    }

    @Test
    fun exifFlipsAndMirrorRotations() {
        assertTrue(t(flipH).flipHorizontal)
        assertEquals(0f, t(flipH).rotationDegrees, 0f)
        assertTrue(t(flipV).flipVertical)
        assertEquals(0f, t(flipV).rotationDegrees, 0f)
        for (o in listOf(transpose, transverse)) {
            assertFalse(t(o).isIdentity)
            assertTrue(t(o).rotationDegrees == 90f || t(o).rotationDegrees == 270f)
            assertTrue(t(o).flipHorizontal || t(o).flipVertical)
        }
    }

    @Test
    fun normalizedCoordinatesAreClampedToUnitRange() {
        assertEquals(0.5f, MlKitOcrEngine.normalizeCoordinate(50, 100), 1e-6f)
        assertEquals(0f, MlKitOcrEngine.normalizeCoordinate(0, 100), 0f)
        assertEquals(1f, MlKitOcrEngine.normalizeCoordinate(100, 100), 0f)
        assertEquals(1f, MlKitOcrEngine.normalizeCoordinate(500, 100), 0f)
        assertEquals(0f, MlKitOcrEngine.normalizeCoordinate(-20, 100), 0f)
    }

    @Test
    fun invalidDimensionFallsBackToDefault() {
        assertEquals(0.5f, MlKitOcrEngine.normalizeCoordinate(10, 0), 0f)
        assertEquals(0.5f, MlKitOcrEngine.normalizeCoordinate(10, -5), 0f)
        assertEquals(0.25f, MlKitOcrEngine.normalizeCoordinate(10, 0, defaultValue = 0.25f), 0f)
    }
}
