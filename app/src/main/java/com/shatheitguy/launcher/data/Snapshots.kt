package com.shatheitguy.launcher.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Pictures of apps' last screens for the App Switcher cards, taken by Home gestures as you swipe
 * away from an app. Pictures live in memory only and are gone when Home's process ends; which
 * apps were closed (and "Clear all") is remembered. Touch [shots] from the main thread.
 */
object Snapshots {
    val shots = mutableStateMapOf<String, ImageBitmap>()

    /** Apps closed from the switcher, and when; they come back once used again. */
    val dismissed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** "Clear all": every app used before this moment stays out until used again. */
    @Volatile var clearedAt = 0L
        private set

    @Volatile private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("switcher", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        val p = prefs(context)
        clearedAt = p.getLong("cleared_at", 0L)
        p.all.forEach { (k, v) -> if (k.startsWith("closed:") && v is Long) dismissed[k.removePrefix("closed:")] = v }
        loaded = true
    }

    fun clearAll(context: Context) {
        clearedAt = System.currentTimeMillis()
        dismissed.clear()
        shots.clear()
        prefs(context).edit().clear().putLong("cleared_at", clearedAt).apply()
    }

    fun dismiss(context: Context, pkg: String) {
        val now = System.currentTimeMillis()
        dismissed[pkg] = now
        shots.remove(pkg)
        prefs(context).edit().putLong("closed:$pkg", now).apply()
    }
}
