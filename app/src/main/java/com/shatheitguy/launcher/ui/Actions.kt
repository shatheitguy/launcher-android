package com.shatheitguy.launcher.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.compose.ui.geometry.Rect
import com.shatheitguy.launcher.data.AppInfo
import com.shatheitguy.launcher.data.BadgeListener

/** Things the launcher asks Android to do. Each one is started by a tap; none changes a setting by itself. */
object Actions {

    private fun options(view: View?, bounds: Rect?): android.os.Bundle? {
        if (view == null || bounds == null) return null
        return ActivityOptions.makeScaleUpAnimation(
            view, bounds.left.toInt(), bounds.top.toInt(), bounds.width.toInt(), bounds.height.toInt(),
        ).toBundle()
    }

    private fun android.graphics.Rect?.orNull() = this

    private fun Rect.toAndroid() = android.graphics.Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

    /**
     * Opens an app that was closed in Recent apps from its first screen, dropping the screens
     * Android kept for it. False if it couldn't (it then opens the usual way).
     */
    private fun launchFresh(context: Context, app: AppInfo, view: View?, bounds: Rect?): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .apply { sourceBounds = bounds?.toAndroid() },
            options(view, bounds),
        )
    }.isSuccess

    fun launch(context: Context, app: AppInfo, view: View?, bounds: Rect?): Boolean = try {
        // (Android offers this for this profile's own apps only, not for clones.)
        val fresh = app.user == android.os.Process.myUserHandle() &&
            com.shatheitguy.launcher.data.Snapshots.takeFresh(context, app.pkg) && launchFresh(context, app, view, bounds)
        if (!fresh) {
            context.getSystemService(LauncherApps::class.java)
                .startMainActivity(app.component, app.user, bounds?.toAndroid(), options(view, bounds))
        }
        true
    } catch (e: Exception) {
        Toast.makeText(context, "Can't open ${app.label}", Toast.LENGTH_SHORT).show()
        false
    }

    fun appInfo(context: Context, app: AppInfo, view: View?, bounds: Rect?) {
        try {
            context.getSystemService(LauncherApps::class.java)
                .startAppDetailsActivity(app.component, app.user, bounds?.toAndroid(), options(view, bounds))
        } catch (_: Exception) {
            start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)))
        }
    }

    /** Opens Android's own uninstall confirmation; the user decides there. */
    fun uninstall(context: Context, app: AppInfo) {
        val i = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null))
            .putExtra(Intent.EXTRA_USER, app.user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        start(context, i)
    }

    fun shortcuts(context: Context, app: AppInfo): List<ShortcutInfo> {
        val la = context.getSystemService(LauncherApps::class.java)
        return try {
            if (!la.hasShortcutHostPermission()) return emptyList()
            val q = LauncherApps.ShortcutQuery()
                .setPackage(app.pkg)
                .setActivity(app.component)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
                )
            la.getShortcuts(q, app.user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy<ShortcutInfo> { if (it.isDeclaredInManifest) 0 else 1 }.thenBy { it.rank })
                .take(4)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun shortcutIcon(context: Context, s: ShortcutInfo): Drawable? = try {
        context.getSystemService(LauncherApps::class.java)
            .getShortcutIconDrawable(s, context.resources.displayMetrics.densityDpi)
    } catch (_: Exception) {
        null
    }

    fun startShortcut(context: Context, s: ShortcutInfo, view: View?, bounds: Rect?) {
        try {
            context.getSystemService(LauncherApps::class.java).startShortcut(s, bounds?.toAndroid(), options(view, bounds))
        } catch (_: Exception) {
            Toast.makeText(context, "Shortcut unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    fun webSearch(context: Context, query: String) {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        if (!start(context, i)) start(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
    }

    fun storeSearch(context: Context, query: String) {
        if (!start(context, Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(query))))) {
            start(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=" + Uri.encode(query) + "&c=apps")))
        }
    }

    /** Pulls down the notification shade (the optional swipe-down action). */
    @SuppressLint("WrongConstant")
    fun expandNotifications(context: Context) {
        try {
            val sb = context.getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        } catch (_: Exception) {
        }
    }

    fun isDefaultHome(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) return rm.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val r = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
        )
        return r?.activityInfo?.packageName == context.packageName
    }

    /** Shows Android's "choose your home app" screen. The user picks; nothing is changed for them. */
    fun requestDefaultHome(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = activity.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    @Suppress("DEPRECATION")
                    activity.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE)
                    return
                } catch (_: Exception) { }
            }
        }
        if (!start(activity, Intent(Settings.ACTION_HOME_SETTINGS))) start(activity, Intent(Settings.ACTION_SETTINGS))
    }

    /** Opens the notification-access screen so the user can allow badges. */
    fun openBadgeAccess(context: Context) {
        val cn = ComponentName(context, BadgeListener::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString())
            if (start(context, i)) return
        }
        start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Android's own navigation chooser (gestures or buttons); only Settings may switch it. */
    fun openNavigationSettings(context: Context) = startFirst(
        context,
        Intent("com.android.settings.NAVIGATION_MODE_SETTINGS"),
        Intent("com.android.settings.GESTURE_NAVIGATION_SETTINGS"),
        Intent("com.android.settings.NAVIGATION_SETTINGS"),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )

    /** The tablet maker's taskbar page, where the dock shown inside apps can be turned off. */
    fun openTaskbarSettings(context: Context) = startFirst(
        context,
        Intent("com.zui.settings.navigation_settings"),
        Intent("com.android.settings.NAVIGATION_SETTINGS"),
        Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS),
    )

    /** "Gestures", "Buttons" or "Two buttons", from the system's navigation setting. */
    fun navigationMode(context: Context): String =
        when (runCatching { android.provider.Settings.Secure.getInt(context.contentResolver, "navigation_mode") }.getOrDefault(-1)) {
            2 -> "Gestures"
            1 -> "Two buttons"
            0 -> "Buttons"
            else -> ""
        }

    private fun startFirst(context: Context, vararg intents: Intent): Boolean = intents.any { i ->
        runCatching {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        }.isSuccess
    }

    fun openWallpaperPicker(context: Context) {
        start(context, Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
    }

    fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    const val REQ_ROLE = 41
}
