package com.shatheitguy.launcher.data

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Pictures of apps' last screens for the App Switcher cards, taken by Home gestures as you swipe
 * away from an app. In memory only: gone when Home's process ends. Touch from the main thread.
 */
object Snapshots {
    val shots = mutableStateMapOf<String, ImageBitmap>()

    /** Apps closed from the switcher, and when; they come back once used again. */
    val dismissed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun dismiss(pkg: String) {
        dismissed[pkg] = System.currentTimeMillis()
        shots.remove(pkg)
    }
}
