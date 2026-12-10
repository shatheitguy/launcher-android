package com.shatheitguy.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.shatheitguy.launcher.core.AppFacts
import com.shatheitguy.launcher.core.AppKey
import com.shatheitguy.launcher.core.AppKeys
import com.shatheitguy.launcher.core.SearchRanker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppInfo(
    val key: AppKey,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val facts: AppFacts,
    val canUninstall: Boolean,
) {
    val pkg: String get() = component.packageName
    val isWorkProfile: Boolean get() = user != Process.myUserHandle()
}

/**
 * Installed launchable apps across all profiles, kept current through LauncherApps callbacks.
 * Icons are rendered once off the main thread into [icons].
 */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val iconFactory = IconFactory(context)

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    /** Squircle icons by app key; filled in batches as they render. */
    val icons = mutableStateMapOf<AppKey, ImageBitmap>()

    private val iconPx = (72 * context.resources.displayMetrics.density).toInt().coerceIn(96, 216)
    private var reloadJob: Job? = null
    private val dirtyPackages = HashSet<String>()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach(::changed)
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            packageNames.forEach(::changed)
    }

    fun start() {
        launcherApps.registerCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
        scheduleReload(0)
    }

    fun stop() {
        runCatching { launcherApps.unregisterCallback(callback) }
    }

    private fun changed(pkg: String) {
        synchronized(dirtyPackages) { dirtyPackages += pkg }
        scheduleReload(250)
    }

    /** Debounced: a burst of package events (an update, a profile turning on) reloads once. */
    fun scheduleReload(delayMs: Long) {
        reloadJob?.cancel()
        reloadJob = scope.launch {
            delay(delayMs)
            reload()
        }
    }

    private suspend fun reload() {
        val list = withContext(Dispatchers.IO) { query() }
        val dirty = synchronized(dirtyPackages) { HashSet(dirtyPackages).also { dirtyPackages.clear() } }
        _apps.value = list
        _loaded.value = true
        // Render icons: changed packages again, everything else only if missing.
        val keys = list.map { it.key }.toSet()
        icons.keys.filter { it !in keys }.forEach { icons.remove(it) }
        val todo = list.filter { it.key !in icons || it.pkg in dirty }
        todo.chunked(16).forEach { chunk ->
            val rendered = withContext(Dispatchers.Default) {
                chunk.mapNotNull { app -> runCatching { app.key to renderIcon(app) }.getOrNull() }
            }
            rendered.forEach { (k, v) -> icons[k] = v }
        }
    }

    private fun query(): List<AppInfo> {
        val profiles = runCatching { launcherApps.profiles }.getOrDefault(listOf(Process.myUserHandle()))
        val out = ArrayList<AppInfo>()
        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = runCatching { launcherApps.getActivityList(null, user) }.getOrElse {
                Log.w(TAG, "getActivityList failed for $user", it); emptyList()
            }
            for (a in activities) {
                if (a.componentName.packageName == context.packageName) continue
                out += toInfo(a, user, serial)
            }
        }
        return out.sortedBy { SearchRanker.normalize(it.label) }
    }

    private fun toInfo(a: LauncherActivityInfo, user: UserHandle, serial: Long): AppInfo {
        val ai = a.applicationInfo
        val isSystem = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val updatedSystem = ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        val key = AppKeys.of(a.componentName.packageName, a.componentName.className, serial)
        val label = a.label?.toString()?.trim().orEmpty().ifEmpty { a.componentName.packageName }
        return AppInfo(
            key = key,
            label = label,
            component = a.componentName,
            user = user,
            facts = AppFacts(key, label, ai.category, a.firstInstallTime, isSystem),
            canUninstall = !isSystem || updatedSystem,
        )
    }

    private fun renderIcon(app: AppInfo): ImageBitmap {
        val info = launcherApps.resolveActivity(Intent(Intent.ACTION_MAIN).setComponent(app.component)
            .addCategory(Intent.CATEGORY_LAUNCHER), app.user)
        val drawable = info?.getIcon(DisplayMetrics.DENSITY_XXXHIGH)
        return iconFactory.create(drawable, iconPx, app.user).asImageBitmap()
    }

    fun find(key: AppKey): AppInfo? = _apps.value.firstOrNull { it.key == key }

    /** Package names of the device's default phone, messages, browser and camera apps, then a few more. */
    fun preferredDockPackages(): List<String> {
        val pm = context.packageManager
        fun resolve(i: Intent): String? = runCatching {
            pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()?.takeIf { it != "android" && !it.contains("resolver") }
        return listOfNotNull(
            resolve(Intent(Intent.ACTION_DIAL)),
            resolve(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
            resolve(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)),
            resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
            resolve(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))),
            resolve(Intent(android.provider.Settings.ACTION_SETTINGS)),
            resolve(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}"))),
        )
    }

    companion object { private const val TAG = "AppRepository" }
}
