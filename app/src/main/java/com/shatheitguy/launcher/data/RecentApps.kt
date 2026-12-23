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

    /**
     * Apps in the clone profile ("Dual apps"): Android gives Home the usage history of its own
     * profile only, so a clone app never showed. Home's gesture service sees every app that comes
     * to the front ([sawFront]); one that came up with no matching entry in this profile's history
     * was the clone. Its card is listed as the package name plus [CLONE].
     */
    const val CLONE = "#clone"
    private val seen = ArrayDeque<Pair<String, Long>>()
    fun sawFront(pkg: String) = synchronized(seen) {
        seen.addLast(pkg to System.currentTimeMillis())
        while (seen.size > 300) seen.removeFirst()
    }

    /** The card's key: the package name, with [CLONE] for an app of another profile. */
    fun keyOf(pkg: String, otherProfile: Boolean) = if (otherProfile) pkg + CLONE else pkg

    private fun clonePackages(context: Context): Set<String> = runCatching {
        val la = context.getSystemService(android.content.pm.LauncherApps::class.java)
        la.profiles.filter { it != Process.myUserHandle() }
            .flatMap { u -> la.getActivityList(null, u).map { it.componentName.packageName } }.toSet()
    }.getOrDefault(emptySet())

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

    /** Every app coming to the front over the last three days, as far as read ([historyTo]). */
    private val history = ArrayList<Pair<String, Long>>()
    private var historyTo = 0L

    /**
     * The last three days' history. Reading it all takes Android a good part of a second, during
     * which Recent apps had no cards to show: only what's new since last time is read.
     */
    private fun history(usm: UsageStatsManager, now: Long): List<Pair<String, Long>> = synchronized(history) {
        val oldest = now - 3L * 24 * 60 * 60 * 1000
        // The clock was turned back: start over.
        if (historyTo > now) { history.clear(); historyTo = 0L }
        // A little overlap: Android may note an app a moment late.
        val from = maxOf(oldest, historyTo - 10_000)
        history.removeAll { it.second >= from || it.second < oldest }
        val events = usm.queryEvents(from, now) ?: return@synchronized history.toList()
        val e = UsageEvents.Event()
        @Suppress("DEPRECATION")
        val resumed = if (Build.VERSION.SDK_INT >= 29) UsageEvents.Event.ACTIVITY_RESUMED else UsageEvents.Event.MOVE_TO_FOREGROUND
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == resumed) history += e.packageName to e.timeStamp
        }
        historyTo = now
        history.toList()
    }

    /** Packages of recently used apps, newest first, leaving out home screens and Home itself. */
    fun recentPackages(context: Context, max: Int = 12): List<String> {
        if (!hasAccess(context)) return emptyList()
        Snapshots.load(context)
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val out = ArrayList(history(usm, System.currentTimeMillis()).filter { it.second > Snapshots.clearedAt })
        if (homeSettingsAt > Snapshots.clearedAt) out += HOME_SETTINGS to homeSettingsAt
        val clones = clonePackages(context)
        if (clones.isNotEmpty()) {
            val mine = out.groupBy({ it.first }, { it.second })
            val front = synchronized(seen) { seen.toList() }
            for ((pkg, t) in front) {
                if (pkg !in clones || t <= Snapshots.clearedAt) continue
                // This profile's history has it coming up at the same moment: it was the main app.
                if (mine[pkg]?.any { kotlin.math.abs(it - t) < 2500L } == true) continue
                out += (pkg + CLONE) to t
            }
        }
        val exclude = homePackages(context) + context.packageName
        return RecentOrder.of(out, exclude + exclude.map { it + CLONE }, max, Snapshots.dismissed)
    }

    private fun homePackages(context: Context): Set<String> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        // Settings registers a stand-in home screen used at boot; Settings itself stays in the list.
        return context.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet() -
            "com.android.settings" + "com.android.systemui"
    }
}
