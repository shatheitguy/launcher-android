package com.shatheitguy.launcher.core

/**
 * When a Recent apps card let go of mid-swipe should close its app, iPhone-style: a quick flick
 * up closes it even after a short drag; a slow drag needs to travel about a third of the card.
 */
object CardSwipe {
    /** [offsetPx] is negative upward; [velocityPxPerSec] negative upward. */
    fun closes(offsetPx: Float, velocityPxPerSec: Float, cardHeightPx: Float, density: Float): Boolean {
        val vDp = velocityPxPerSec / density
        if (vDp > 300f) return false // flicked back down
        if (vDp < -650f && offsetPx < -12f * density) return true
        return -offsetPx > cardHeightPx * 0.30f
    }

    /** How long the card takes to fly off: it keeps the finger's speed, within sensible limits. */
    fun flyMillis(remainingPx: Float, velocityPxPerSec: Float): Int {
        val v = -velocityPxPerSec
        if (v <= 0f) return 200
        return (remainingPx / v * 1000f).toInt().coerceIn(90, 200)
    }
}
