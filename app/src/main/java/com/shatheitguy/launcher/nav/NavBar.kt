package com.shatheitguy.launcher.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Height (dp) of Home's own button bar while it's showing, 0 otherwise. Android doesn't count it
 * as a navigation bar, so Home's own screens read this to keep the dock and lists clear of it.
 */
object NavBar {
    var heightDp by mutableIntStateOf(0)

    /**
     * Room (dp) for Home's own swipe handle while the gesture strip is up, 0 otherwise. Where
     * Android reports no bottom inset (tablets without their own launcher), the dock would
     * otherwise sit under the handle.
     */
    var handleDp by mutableIntStateOf(0)
}
