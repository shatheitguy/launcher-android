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
}
