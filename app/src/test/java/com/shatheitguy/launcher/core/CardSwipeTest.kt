package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSwipeTest {
    private val d = 2.5f
    private val h = 1400f

    @Test fun quickFlickClosesAfterShortDrag() = assertTrue(CardSwipe.closes(-80f, -2500f, h, d))
    @Test fun slowShortDragSpringsBack() = assertFalse(CardSwipe.closes(-200f, -300f, h, d))
    @Test fun slowLongDragCloses() = assertTrue(CardSwipe.closes(-500f, -100f, h, d))
    @Test fun flickBackDownKeeps() = assertFalse(CardSwipe.closes(-600f, 1500f, h, d))
    @Test fun tinyTwitchDoesNotClose() = assertFalse(CardSwipe.closes(-10f, -3000f, h, d))

    @Test fun flyKeepsFingerSpeedWithinLimits() {
        assertEquals(100, CardSwipe.flyMillis(400f, -4000f))
        assertEquals(90, CardSwipe.flyMillis(100f, -9000f))
        assertEquals(200, CardSwipe.flyMillis(1500f, -500f))
    }
}
