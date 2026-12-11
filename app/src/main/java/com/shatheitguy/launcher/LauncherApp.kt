package com.shatheitguy.launcher

import android.app.Application
import android.content.ComponentCallbacks2
import com.shatheitguy.launcher.data.Snapshots

class LauncherApp : Application() {
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Home stays in memory as the home app; when Android runs short, give back the switcher
        // pictures (they're only a nicer look for the cards) rather than be killed for them.
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) Snapshots.trim()
    }
}
