package com.shatheitguy.launcher.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import com.shatheitguy.launcher.core.RecentOrder

/**
 * Recently used apps for Home's App Switcher, from Android's usage history. Needs "Usage access",
 * which only the person can grant, in Settings. Nothing leaves the device.
 */
object RecentApps {
    /**
     * Home's own Settings, listed in Recent apps like an app (as Settings is on iOS) under this
     * stand-in package name. [homeSettingsAt] is when it was last in front (wall clock, 0 = not
     * since Home started), which places its card among the apps.
     */
    const val HOME_SETTINGS = "com.shatheitguy.launcher:settings"
    @Volatile var homeSettingsAt = 0L

    fun hasAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun accessSettingsIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .setData(android.net.Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Packages of recently used apps, newest first, leaving out home screens and Home itself. */
    fun recentPackages(context: Context, max: Int = 12): List<String> {
        if (!hasAccess(context)) return emptyList()
        Snapshots.load(context)
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 3L * 24 * 60 * 60 * 1000, now)
        val out = ArrayList<Pair<String, Long>>()
        val e = UsageEvents.Event()
        @Suppress("DEPRECATION")
        val resumed = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_RESUMED else UsageEvents.Event.MOVE_TO_FOREGROUND
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == resumed && e.timeStamp > Snapshots.clearedAt) out += e.packageName to e.timeStamp
        }
        if (homeSettingsAt > Snapshots.clearedAt) out += HOME_SETTINGS to homeSettingsAt
        return RecentOrder.of(out, homePackages(context) + context.packageName, max, Snapshots.dismissed)
    }

    private fun homePackages(context: Context): Set<String> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        // Settings registers a stand-in home screen used at boot; Settings itself stays in the list.
        return context.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet() -
            "com.android.settings" + "com.android.systemui"
    }
}
