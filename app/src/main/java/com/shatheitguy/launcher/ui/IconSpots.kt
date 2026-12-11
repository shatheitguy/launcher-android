package com.shatheitguy.launcher.ui

import android.graphics.RectF
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each app's icon sits on the Home Screen, so swiping an app closed can shrink it into its
 * own icon, as on iOS. Nothing is worked out while you use Home: icons only register themselves,
 * and their place is measured once, when an app closes. Main thread only for [find].
 */
object IconSpots {
    private val spots = ConcurrentHashMap<Any, Pair<Set<String>, CoordsHolder>>()

    internal fun put(owner: Any, pkgs: Set<String>, coords: CoordsHolder) { spots[owner] = pkgs to coords }
    internal fun remove(owner: Any) { spots.remove(owner) }

    /** The icon for [pkg] fully on screen now (an app's own icon before a folder holding it), or null. */
    fun find(pkg: String, screenW: Int, screenH: Int): RectF? {
        var folder: RectF? = null
        for ((pkgs, holder) in spots.values) {
            if (pkg !in pkgs) continue
            val lc = holder.value ?: continue
            if (!lc.isAttached) continue
            val b = runCatching { lc.boundsInWindow() }.getOrNull() ?: continue
            // Fully visible only: an icon cut off at the page edge is on another page.
            val whole = b.width >= lc.size.width - 1f && b.height >= lc.size.height - 1f
            if (!whole || b.left < -1f || b.top < -1f || b.right > screenW + 1f || b.bottom > screenH + 1f) continue
            val r = RectF(b.left, b.top, b.right, b.bottom)
            if (pkgs.size == 1) return r
            if (folder == null) folder = r
        }
        return folder
    }
}

/** Registers this icon (its [coords]) for the apps it opens ([keys] are app keys). Costs nothing per frame. */
fun Modifier.iconSpot(keys: List<String>, coords: CoordsHolder): Modifier = composed {
    val owner = remember { Any() }
    val pkgs = remember(keys) { keys.map { it.substringBefore('/') }.toSet() }
    DisposableEffect(owner, pkgs) {
        IconSpots.put(owner, pkgs, coords)
        onDispose { IconSpots.remove(owner) }
    }
    this
}
