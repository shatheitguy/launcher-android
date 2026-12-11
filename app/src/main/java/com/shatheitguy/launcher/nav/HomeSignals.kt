package com.shatheitguy.launcher.nav

/**
 * Home's screens and its gesture service run in one process: Home tells the gestures directly
 * when Recent apps is on screen, so the card under the finger can step aside at that moment.
 */
object HomeSignals {
    @Volatile var onSwitcherDrawn: (() -> Unit)? = null

    fun switcherDrawn() { onSwitcherDrawn?.invoke() }
}
