package com.shatheitguy.launcher.ui

import android.graphics.RectF
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each app's icon sits on the Home Screen right now, so swiping an app closed can shrink it
 * into its own icon, as on iOS. Only icons fully on screen count (other pages are off to the side).
 */
object IconSpots {
    private val spots = ConcurrentHashMap<Any, Pair<Set<String>, RectF>>()

    internal fun put(owner: Any, pkgs: Set<String>, r: RectF) { spots[owner] = pkgs to r }
    internal fun remove(owner: Any) { spots.remove(owner) }

    /** The on-screen icon for [pkg] (an app's own icon before a folder holding it), or null. */
    fun find(pkg: String, screenW: Int, screenH: Int): RectF? {
        val on = spots.values.filter { (p, r) ->
            pkg in p && r.width() > 1f && r.left >= -1f && r.top >= -1f && r.right <= screenW + 1f && r.bottom <= screenH + 1f
        }
        return (on.firstOrNull { it.first.size == 1 } ?: on.firstOrNull())?.second?.let { RectF(it) }
    }
}

/** Records this icon's place on screen for the apps it opens ([keys] are app keys). */
fun Modifier.iconSpot(keys: List<String>): Modifier = composed {
    val owner = remember { Any() }
    val pkgs = remember(keys) { keys.map { it.substringBefore('/') }.toSet() }
    DisposableEffect(owner) { onDispose { IconSpots.remove(owner) } }
    onGloballyPositioned {
        val b = it.boundsInWindow()
        // Fully visible only: an icon cut off by the page edge is mid-scroll, not a landing spot.
        if (b.width >= it.size.width - 1f) IconSpots.put(owner, pkgs, RectF(b.left, b.top, b.right, b.bottom))
        else IconSpots.remove(owner)
    }
}
