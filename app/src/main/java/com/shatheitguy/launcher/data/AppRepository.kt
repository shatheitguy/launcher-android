package com.shatheitguy.launcher.data

import com.shatheitguy.launcher.core.CloneFilter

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
import com.shatheitguy.launcher.core.IconRole
import com.shatheitguy.launcher.core.RoleMatcher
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
class AppRepository(private val context: Context, private val scope: CoroutineScope, initialIconSource: String) {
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

    @Volatile private var iconSource: String = initialIconSource
    @Volatile private var iconPack: IconPack? = null
    @Volatile private var roleDefaults: Map<IconRole, String> = emptyMap()
    private var iconJob: Job? = null

    /** Switches between Home's icon set, apps' own icons and an icon pack, then redraws every icon. */
    fun setIconSource(source: String) {
        if (source == iconSource) return
        iconSource = source
        iconJob?.cancel()
        iconJob = scope.launch {
            withContext(Dispatchers.IO) { loadIconPack() }
            renderAll(_apps.value)
        }
    }

    @Volatile private var iconsDark = false

    /** Switches every icon between its light and dark look, then redraws them. */
    fun setIconsDark(dark: Boolean) {
        if (dark == iconsDark) return
        iconsDark = dark
        iconFactory.dark = dark
        iconJob?.cancel()
        iconJob = scope.launch { renderAll(_apps.value) }
    }

    private fun loadIconPack() {
        val src = iconSource
        iconPack = if (src == ICONS_BUILTIN || src == ICONS_SYSTEM) null else IconPack.load(context, src)
    }

    /** Redraws icons that show the date (the built-in Calendar icon). */
    fun refreshDatedIcons() {
        if (iconSource != ICONS_BUILTIN) return
        val dated = _apps.value.filter { RoleMatcher.roleFor(it.label) == IconRole.CALENDAR }
        if (dated.isNotEmpty()) scope.launch { renderAll(dated) }
    }

    private suspend fun renderAll(list: List<AppInfo>) {
        list.chunked(16).forEach { chunk ->
            val rendered = withContext(Dispatchers.Default) {
                chunk.mapNotNull { app -> runCatching { app.key to renderIcon(app) }.getOrNull() }
            }
            rendered.forEach { (k, v) -> icons[k] = v }
        }
    }

    private val dateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = refreshDatedIcons()
    }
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
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        androidx.core.content.ContextCompat.registerReceiver(context, dateReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch(Dispatchers.IO) { loadIconPack() }
        scheduleReload(0)
    }

    fun stop() {
        runCatching { launcherApps.unregisterCallback(callback) }
        runCatching { context.unregisterReceiver(dateReceiver) }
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
        val list = withContext(Dispatchers.IO) { roleDefaults = resolveRoleDefaults(); query() }
        val dirty = synchronized(dirtyPackages) { HashSet(dirtyPackages).also { dirtyPackages.clear() } }
        try {
            reloadWith(list, dirty)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A newer change cancelled this pass mid-way: hand the changed apps to the next pass,
            // or their new icons would never be drawn.
            synchronized(dirtyPackages) { dirtyPackages += dirty }
            throw e
        }
    }

    private suspend fun reloadWith(list: List<AppInfo>, dirty: Set<String>) {
        // The chosen icon pack was updated or removed: reload it and redraw everything.
        val packChanged = iconSource in dirty
        if (packChanged) withContext(Dispatchers.IO) { loadIconPack() }
        _apps.value = list
        _loaded.value = true
        // Render icons: changed packages again, everything else only if missing.
        val keys = list.map { it.key }.toSet()
        icons.keys.filter { it !in keys }.forEach { icons.remove(it) }
        // A changed default app (new browser, say) can move a built-in icon, so redraw on any change.
        val todo = if (packChanged || dirty.isNotEmpty() && iconSource == ICONS_BUILTIN) list
        else list.filter { it.key !in icons || it.pkg in dirty }
        renderAll(todo)
    }

    private fun query(): List<AppInfo> {
        val profiles = runCatching { launcherApps.profiles }.getOrDefault(listOf(Process.myUserHandle()))
        val out = ArrayList<AppInfo>()
        for (user in profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = runCatching { launcherApps.getActivityList(null, user) }.getOrElse {
                Log.w(TAG, "getActivityList failed for $user", it); emptyList()
            }
            val clone = isCloneProfile(user)
            for (a in activities) {
                if (a.componentName.packageName == context.packageName) continue
                if (clone && !CloneFilter.isMessaging(a.componentName.packageName, a.label?.toString().orEmpty())) continue
                out += toInfo(a, user, serial)
            }
        }
        return out.sortedBy { SearchRanker.normalize(it.label) }
    }

    /** Android's clone profile ("Dual apps"); Android 15+ tells launchers which profile is which. */
    private fun isCloneProfile(user: UserHandle): Boolean {
        if (user == Process.myUserHandle() || android.os.Build.VERSION.SDK_INT < 35) return false
        return runCatching {
            val info = LauncherApps::class.java.getMethod("getLauncherUserInfo", UserHandle::class.java).invoke(launcherApps, user)
            info?.javaClass?.getMethod("getUserType")?.invoke(info) == "android.os.usertype.profile.CLONE"
        }.getOrDefault(false)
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

    /**
     * Home's own entry (left out of [apps], so Home's icon isn't on its own Home Screen), with its
     * icon in [icons]: Recent apps shows Home's Settings as a card with it. Call off the main thread.
     */
    fun selfApp(): AppInfo? {
        selfApp?.let { if (it.key in icons) return it }
        val user = Process.myUserHandle()
        val a = runCatching { launcherApps.getActivityList(context.packageName, user).firstOrNull() }.getOrNull() ?: return null
        val info = toInfo(a, user, userManager.getSerialNumberForUser(user))
        val icon = runCatching { renderIcon(info) }.getOrNull()
        if (icon != null) scope.launch(Dispatchers.Main) { icons[info.key] = icon }
        selfApp = info
        return info
    }
    @Volatile private var selfApp: AppInfo? = null

    private fun renderIcon(app: AppInfo): ImageBitmap {
        val info = launcherApps.resolveActivity(Intent(Intent.ACTION_MAIN).setComponent(app.component)
            .addCategory(Intent.CATEGORY_LAUNCHER), app.user)
        when (iconSource) {
            ICONS_BUILTIN -> RoleMatcher.roleFor(app.label)?.let { role ->
                return iconFactory.badgeIfNeeded(BuiltinIcons.render(role, iconPx, iconsDark), app.user).asImageBitmap()
            }
            ICONS_SYSTEM -> Unit
            else -> iconPack?.drawableFor(app.component)?.let { d ->
                return iconFactory.create(d, iconPx, app.user).asImageBitmap()
            }
        }
        val drawable = info?.getIcon(DisplayMetrics.DENSITY_XXXHIGH)
        return iconFactory.create(drawable, iconPx, app.user).asImageBitmap()
    }

    fun find(key: AppKey): AppInfo? = _apps.value.firstOrNull { it.key == key }

    /** Apps doing an everyday job (Phone, Camera, Calendar…), in a stable order: they stay single icons. */
    fun everydayApps(list: List<AppInfo>): List<AppKey> =
        list.mapNotNull { a -> RoleMatcher.roleFor(a.label)?.let { it to a.key } }
            .sortedBy { it.first.ordinal }
            .map { it.second }

    /** Which package handles each common job on this device, for the built-in icon set. */
    private fun resolveRoleDefaults(): Map<IconRole, String> {
        val pm = context.packageManager
        fun resolve(i: Intent): String? = runCatching {
            pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()?.takeIf { it != "android" && !it.contains("resolver") }
        fun category(cat: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, cat)
        val out = HashMap<IconRole, String>()
        fun put(role: IconRole, i: Intent) { resolve(i)?.let { out[role] = it } }
        put(IconRole.PHONE, Intent(Intent.ACTION_DIAL))
        put(IconRole.MESSAGES, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        put(IconRole.CAMERA, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        put(IconRole.SETTINGS, Intent(android.provider.Settings.ACTION_SETTINGS))
        put(IconRole.CLOCK, Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
        put(IconRole.CALENDAR, category(Intent.CATEGORY_APP_CALENDAR))
        put(IconRole.PHOTOS, category(Intent.CATEGORY_APP_GALLERY))
        put(IconRole.MAIL, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
        put(IconRole.MAPS, category(Intent.CATEGORY_APP_MAPS))
        put(IconRole.WEATHER, category("android.intent.category.APP_WEATHER"))
        put(IconRole.BROWSER, Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE))
        put(IconRole.CONTACTS, category(Intent.CATEGORY_APP_CONTACTS))
        put(IconRole.CALCULATOR, category(Intent.CATEGORY_APP_CALCULATOR))
        put(IconRole.FILES, category("android.intent.category.APP_FILES"))
        put(IconRole.MUSIC, category(Intent.CATEGORY_APP_MUSIC))
        return out
    }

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
