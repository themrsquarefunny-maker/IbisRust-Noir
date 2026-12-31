package com.ibisrust.noir.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrushStyleTest {
    @Test fun nativeIdsAreUniqueAndDoNotCollideWithEraserOrShapes() {
        val ids = BrushStyle.values().map { it.nativeId }
        assertEquals(ids.size, ids.distinct().size)
        for (id in ids) {
            assertFalse("must not erase", id == Tool.ERASER.nativeId)
            assertTrue("must not be a shape tool", id !in listOf(
                Tool.LINE.nativeId, Tool.RECTANGLE.nativeId, Tool.OVAL.nativeId
            ))
        }
    }

    @Test fun fromNativeIdRoundTripsEveryStyle() {
        for (style in BrushStyle.values()) {
            assertEquals(style, BrushStyle.fromNativeId(style.nativeId))
        }
    }

    @Test fun unknownNativeIdFallsBackToSoftRound() {
        assertEquals(BrushStyle.SOFT_ROUND, BrushStyle.fromNativeId(-1))
        assertEquals(BrushStyle.SOFT_ROUND, BrushStyle.fromNativeId(Tool.ERASER.nativeId))
    }

    @Test fun everyStyleHasLabelAndDescription() {
        for (style in BrushStyle.values()) {
            assertTrue(style.label.isNotBlank())
            assertTrue(style.description.isNotBlank())
        }
    }
}
