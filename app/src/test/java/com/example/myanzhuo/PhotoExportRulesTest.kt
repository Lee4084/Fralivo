package com.example.myanzhuo

import org.junit.Assert.*
import org.junit.Test

class PhotoExportRulesTest {
    @Test fun rotatedCropRetainsTheSamePixels() {
        val photo = Photo(Asset("source", "Afternoon light", width = 4000, height = 3000),
            crop = Crop.forRatio(4000, 3000, 4f / 5))
        val rotated = photo.copy(rotation = 90, crop = photo.crop.rotate())
        assertEquals(3000 to 2400, rotated.crop.pixels(rotated.width, rotated.height))
    }

    @Test fun exportNameRejectsEmptyPathsAndPreservesUserText() {
        assertNull(photoFileName("   ", png = false))
        assertNull(photoFileName("../elsewhere", png = true))
        assertNull(photoFileName("a".repeat(61), png = false))
        assertEquals("Afternoon light.jpg", photoFileName(" Afternoon light.JPG ", png = false))
        assertEquals("Afternoon light.png", photoFileName("Afternoon light.jpg", png = true))
    }
}
