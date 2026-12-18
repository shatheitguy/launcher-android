package com.shatheitguy.launcher.ui

import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.shatheitguy.launcher.core.WidgetSize
import com.shatheitguy.launcher.data.AppInfo
import com.shatheitguy.launcher.data.BadgeListener
import com.shatheitguy.launcher.data.Badges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the screens ask of the activity: launching, system screens, widget binding. */
interface LauncherHost {
    fun launch(app: AppInfo, bounds: Rect?)
    fun appInfo(app: AppInfo, bounds: Rect?)
    fun uninstall(app: AppInfo)
    fun startShortcut(s: ShortcutInfo, bounds: Rect?)
    fun haptic()
    fun expandNotifications()
    fun requestDefaultHome()
    fun dismissDefaultHomeHint()
    fun addWidget(info: AppWidgetProviderInfo, size: WidgetSize)
    fun applyWallpaper(preset: Wallpapers.Preset)
    fun openBuiltinWidget(kind: com.shatheitguy.launcher.core.BuiltinWidget, bounds: Rect?)
    fun addBuiltinWidget(kind: com.shatheitguy.launcher.core.BuiltinWidget, size: WidgetSize)
    val showDefaultHomeHint: Boolean
    val isDefaultHome: Boolean
    val badgeAccess: Boolean
}

class MainActivity : ComponentActivity(), LauncherHost {
    private val vm: LauncherViewModel by viewModels()
    private lateinit var ui: UiState
    private var lastHomePress = 0L

    private var defaultHomeState by mutableStateOf(false)
    private var badgeAccessState by mutableStateOf(false)
    private var hintDismissed by mutableStateOf(false)

    /** A widget being added: kept across the bind/configure screens, and across process death. */
    private data class PendingWidget(val id: Int, val provider: String, val size: WidgetSize, val page: Int)
    private var pending: PendingWidget? = null
    /** Set when Home opened an app, so coming back plays the zoom-in. */
    private var leftForApp = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        ui = UiState(vm)
        com.shatheitguy.launcher.nav.HomeSignals.homeStill = stillHook
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) { ui.settingsPage = intent.getStringExtra(EXTRA_SETTINGS_PAGE) ?: SettingsPage.MAIN; ui.settingsOpen = true }
        if (intent?.getBooleanExtra(EXTRA_OPEN_SWITCHER, false) == true) { ui.switcherFrom = intent.getStringExtra(EXTRA_SWITCHER_FROM); ui.switcherFromScale = intent.getFloatExtra(EXTRA_SWITCHER_SCALE, 1f); ui.blurAtOnce = true; ui.switcherOpen = true }
        hintDismissed = vm.prefs.seenDefaultHomeHint
        // Android restarts Home when its theme changes (a System Icon Shape picked in Settings):
        // Settings comes back on the page it was on.
        savedInstanceState?.getString("settings_page")?.let { ui.settingsPage = it; ui.settingsOpen = true }
        savedInstanceState?.let { b ->
            val id = b.getInt("pw_id", -1)
            if (id >= 0) {
                pending = PendingWidget(
                    id, b.getString("pw_provider").orEmpty(),
                    runCatching { WidgetSize.valueOf(b.getString("pw_size") ?: "") }.getOrDefault(WidgetSize.SMALL),
                    b.getInt("pw_page"),
                )
            }
        }

        setContent {
            val systemDark = isSystemInDarkTheme()
            val iconLook by vm.prefs.iconLook.collectAsState()
            LaunchedEffect(iconLook, systemDark) { vm.repo.setIconsDark(iconsDarkFor(iconLook, systemDark)) }
            val level by vm.prefs.glassLevel.collectAsState()
            // Clear → Tinted: the glass gets less see-through, and past halfway, darker too.
            val clarity = 0.95f + (0.15f - 0.95f) * level
            // The tinted end is a solid smoky glass, not just a darker see-through one.
            val tint = ((level - 0.45f) * 1.55f).coerceIn(0f, 0.85f)
            val base = if (systemDark) DarkPalette else LightPalette
            CompositionLocalProvider(LocalPalette provides base.withGlass(clarity, tint)) {
                LauncherRoot(vm, ui, this)
            }
        }

        lifecycleScope.launch {
            snapshotFlow { (ui.blurHome || ui.onLibrary || ui.todayPeek) && !ui.homeCovered }.collect { setWindowBlur(it) }
        }
        // Settings opened, or closed with Done while on screen: it was just in use.
        lifecycleScope.launch {
            snapshotFlow { ui.settingsOpen }.collect { open ->
                if (open || inFront) com.shatheitguy.launcher.data.RecentApps.homeSettingsAt = System.currentTimeMillis()
            }
        }
        // Home's own Auto-Rotate: turns with the sensor even when Android's rotation is locked.
        lifecycleScope.launch {
            vm.prefs.autoRotate.collect { on ->
                requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_NOSENSOR
            }
        }
        // Whether the wallpaper really gets blurred: without it the App Library needs a darker backing.
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            ui.blurAvailable = windowManager.isCrossWindowBlurEnabled
            windowManager.addCrossWindowBlurEnabledListener(mainExecutor) { ui.blurAvailable = it }
        }
        lifecycleScope.launch {
            // Edit mode: the + and Done buttons take the status bar's place, as on iOS.
            snapshotFlow { ui.jiggle || ui.editPages }.collect { edit ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (edit) hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                    else show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (ui.settingsOpen) outState.putString("settings_page", ui.settingsPage)
        pending?.let {
            outState.putInt("pw_id", it.id)
            outState.putString("pw_provider", it.provider)
            outState.putString("pw_size", it.size.name)
            outState.putInt("pw_page", it.page)
        }
    }

    override fun onStart() {
        super.onStart()
        vm.widgets.startListening()
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        com.shatheitguy.launcher.nav.HomeSignals.homeInFront = true
        if (leftForApp) { leftForApp = false; ui.launching = false; ui.returnCount++ }
        // Back from a force-stop in Settings (closing a Recent apps card): nothing has changed,
        // so none of the refreshes below (they stuttered Recent apps just as it came back).
        if (android.os.SystemClock.uptimeMillis() < com.shatheitguy.launcher.nav.HomeSignals.quietResumeUntil) {
            com.shatheitguy.launcher.nav.HomeSignals.quietResumeUntil = 0L
            return
        }
        ui.resumeCount++
        vm.layoutTransfer(getExternalFilesDir(null))
        lifecycleScope.launch { vm.weather.refresh() }
        defaultHomeState = Actions.isDefaultHome(this)
        vm.repo.refreshDatedIcons()
        badgeAccessState = Badges.isAccessGranted(this)
        if (badgeAccessState) {
            runCatching { NotificationListenerService.requestRebind(ComponentName(this, BadgeListener::class.java)) }
        }
    }

    override fun onPause() {
        super.onPause()
        com.shatheitguy.launcher.nav.HomeSignals.homeInFront = false
        // Leaving for an app with Settings open: Settings goes into Recent apps as it was.
        if (ui.settingsOpen) noteSettings()
        inFront = false
    }

    private val stillHook: () -> android.graphics.Bitmap? = { drawStill() }

    /** Home's window drawn into a picture at half size (for the force-stop cover), or null. */
    private fun drawStill(): android.graphics.Bitmap? = runCatching {
        val v = window.decorView
        if (v.width <= 0 || v.height <= 0) return null
        val k = 0.5f
        val b = android.graphics.Bitmap.createBitmap((v.width * k).toInt(), (v.height * k).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.scale(k, k)
        v.draw(c)
        b
    }.getOrNull()

    /** Home is the screen in front (between onResume and onPause). */
    private var inFront = false

    /**
     * Home's Settings was just in front: note when, for its place in Recent apps, and keep a
     * picture of it for its card there.
     */
    private fun noteSettings() {
        com.shatheitguy.launcher.data.RecentApps.homeSettingsAt = System.currentTimeMillis()
        val v = window.decorView
        if (v.width <= 0 || v.height <= 0) return
        runCatching {
            val k = 1f / 3f
            val b = android.graphics.Bitmap.createBitmap((v.width * k).toInt(), (v.height * k).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(android.graphics.Color.BLACK)
            c.scale(k, k)
            v.draw(c)
            com.shatheitguy.launcher.data.Snapshots.put(com.shatheitguy.launcher.data.RecentApps.HOME_SETTINGS, b.asImageBitmap())
        }
    }

    override fun onDestroy() {
        // Only this window's picture: a newer Home window may have taken over already.
        if (com.shatheitguy.launcher.nav.HomeSignals.homeStill === stillHook) com.shatheitguy.launcher.nav.HomeSignals.homeStill = null
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        vm.widgets.stopListening()
        vm.flush()
        ui.cancelDrag()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Going to Recent apps (or Home) from Settings on screen: Settings becomes a card there.
        if (ui.settingsOpen && inFront) noteSettings()
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            ui.home(alreadyOnHome = false)
            ui.settingsPage = intent.getStringExtra(EXTRA_SETTINGS_PAGE) ?: SettingsPage.MAIN
            ui.settingsOpen = true
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_SWITCHER, false)) {
            ui.home(alreadyOnHome = false)
            ui.switcherFrom = intent.getStringExtra(EXTRA_SWITCHER_FROM)
            ui.switcherFromScale = intent.getFloatExtra(EXTRA_SWITCHER_SCALE, 1f)
            ui.blurAtOnce = true
            ui.switcherOpen = true
            return
        }
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            val broughtToFront = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT != 0
            val alreadyOnHome = hasWindowFocus() && !broughtToFront
            // Home pressed twice in quick succession opens Recent apps, like the old iPhone Home
            // button; the system's own Recents button can't reach other launchers.
            val now = android.os.SystemClock.uptimeMillis()
            val double = now - lastHomePress < 450
            lastHomePress = if (double) 0L else now
            if (double) {
                ui.home(alreadyOnHome = false)
                ui.switcherOpen = true
            } else ui.home(alreadyOnHome)
        }
    }

    /**
     * Android has finished bringing Home's window in, wallpaper included: only now is Home really
     * on screen, so the gestures' closing card can step aside. (Before this the screen can still
     * show the closing app's window, or Home over a black background.)
     */
    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        window.decorView.postOnAnimation {
            window.decorView.postDelayed({ com.shatheitguy.launcher.nav.HomeSignals.homeDrawn() }, 40)
        }
    }

    private fun setWindowBlur(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        try {
            if (windowManager.isCrossWindowBlurEnabled) {
                window.setBackgroundBlurRadius(if (on) (36 * resources.displayMetrics.density).toInt() else 0)
            }
        } catch (_: Exception) { }
    }

    // ---- LauncherHost ----

    override val showDefaultHomeHint: Boolean get() = !defaultHomeState && !hintDismissed
    override val isDefaultHome: Boolean get() = defaultHomeState
    override val badgeAccess: Boolean get() = badgeAccessState

    override fun launch(app: AppInfo, bounds: Rect?) {
        com.shatheitguy.launcher.nav.HomeSignals.leavingHome()
        com.shatheitguy.launcher.nav.HomeSignals.opened(app.pkg)
        if (Actions.launch(this, app, window.decorView, bounds)) {
            leftForApp = true
            ui.launching = true
            vm.recordLaunch(app.key)
            ui.searchOpen = false
        }
    }

    override fun appInfo(app: AppInfo, bounds: Rect?) = Actions.appInfo(this, app, window.decorView, bounds)
    override fun uninstall(app: AppInfo) = Actions.uninstall(this, app)
    override fun startShortcut(s: ShortcutInfo, bounds: Rect?) {
        leftForApp = true
        com.shatheitguy.launcher.nav.HomeSignals.leavingHome()
        Actions.startShortcut(this, s, window.decorView, bounds)
    }
    override fun haptic() { window.decorView.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
    override fun expandNotifications() = Actions.expandNotifications(this)
    override fun requestDefaultHome() = Actions.requestDefaultHome(this)

    override fun dismissDefaultHomeHint() {
        hintDismissed = true
        vm.prefs.seenDefaultHomeHint = true
    }

    /** A tap on one of Home's widgets opens the matching app, as on iOS. */
    override fun openBuiltinWidget(kind: com.shatheitguy.launcher.core.BuiltinWidget, bounds: Rect?) {
        val role = when (kind) {
            com.shatheitguy.launcher.core.BuiltinWidget.WEATHER -> com.shatheitguy.launcher.core.IconRole.WEATHER
            com.shatheitguy.launcher.core.BuiltinWidget.CALENDAR -> com.shatheitguy.launcher.core.IconRole.CALENDAR
            com.shatheitguy.launcher.core.BuiltinWidget.CLOCK -> com.shatheitguy.launcher.core.IconRole.CLOCK
            com.shatheitguy.launcher.core.BuiltinWidget.BATTERY -> null
        }
        if (kind == com.shatheitguy.launcher.core.BuiltinWidget.WEATHER && !vm.weather.hasPermission()) {
            // Android shows its own location prompt; the user decides there.
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            return
        }
        val app = role?.let { r -> vm.apps.firstOrNull { com.shatheitguy.launcher.core.RoleMatcher.roleFor(it.label) == r } }
        if (app != null) { launch(app, bounds); return }
        val intent = when (kind) {
            com.shatheitguy.launcher.core.BuiltinWidget.CALENDAR -> Intent(Intent.ACTION_VIEW, android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build())
            com.shatheitguy.launcher.core.BuiltinWidget.CLOCK -> Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
            com.shatheitguy.launcher.core.BuiltinWidget.BATTERY -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            com.shatheitguy.launcher.core.BuiltinWidget.WEATHER -> null
        } ?: return
        leftForApp = true
        com.shatheitguy.launcher.nav.HomeSignals.leavingHome()
        Actions.start(this, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun addBuiltinWidget(kind: com.shatheitguy.launcher.core.BuiltinWidget, size: WidgetSize) {
        vm.addBuiltinWidget(kind, size, ui.currentPage.coerceAtMost((vm.layout?.pages?.size ?: 1) - 1))
        if (kind == com.shatheitguy.launcher.core.BuiltinWidget.WEATHER) lifecycleScope.launch { vm.weather.refresh() }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOCATION) lifecycleScope.launch { vm.weather.refresh(force = true) }
    }

    override fun applyWallpaper(preset: Wallpapers.Preset) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.Default) {
                runCatching {
                    val dm = resources.displayMetrics
                    val side = maxOf(dm.widthPixels, dm.heightPixels)
                    val bmp = Wallpapers.render(preset, side, side)
                    WallpaperManager.getInstance(this@MainActivity).setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
                }.isSuccess
            }
            Toast.makeText(this@MainActivity, if (ok) "Wallpaper set" else "Couldn't set wallpaper", Toast.LENGTH_SHORT).show()
        }
    }

    override fun addWidget(info: AppWidgetProviderInfo, size: WidgetSize) {
        val id = try { vm.widgets.allocate() } catch (e: Exception) {
            Toast.makeText(this, "Can't add widgets right now", Toast.LENGTH_SHORT).show(); return
        }
        val page = ui.currentPage.coerceIn(0, ((vm.layout?.pages?.size ?: 1) - 1).coerceAtLeast(0))
        pending = PendingWidget(id, info.provider.flattenToString(), size, page)
        if (vm.widgets.bindIfAllowed(id, info)) {
            configureOrAdd(id)
        } else {
            // Android asks the user to allow this app to create widgets.
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, REQ_BIND)
            } catch (_: Exception) {
                cancelPending()
            }
        }
    }

    private fun configureOrAdd(id: Int) {
        val info = vm.widgets.info(id)
        if (info == null) { cancelPending(); return }
        val optional = Build.VERSION.SDK_INT >= 28 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure != null && !optional) {
            try {
                vm.widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null)
                return
            } catch (_: Exception) {
                // Some configure screens can't be started by a third-party launcher; add it unconfigured.
            }
        }
        finishPending()
    }

    private fun finishPending() {
        val p = pending ?: return
        pending = null
        vm.addWidget(p.id, p.provider, p.size, p.page)
        ui.requestPage(p.page)
    }

    private fun cancelPending() {
        pending?.let { vm.widgets.delete(it.id) }
        pending = null
    }

    @Deprecated("Uses the platform result API, which the widget host's configure call requires")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> {
                val p = pending
                if (resultCode == RESULT_OK && p != null) configureOrAdd(p.id) else cancelPending()
            }
            REQ_CONFIG -> if (resultCode == RESULT_OK) finishPending() else cancelPending()
            Actions.REQ_ROLE -> defaultHomeState = Actions.isDefaultHome(this)
        }
    }

    companion object {
        private const val REQ_BIND = 11
        private const val REQ_CONFIG = 12
        const val REQ_LOCATION = 51
        /** Sent by Home gestures (swipe up and hold): show the App Switcher. */
        const val EXTRA_OPEN_SWITCHER = "com.shatheitguy.launcher.OPEN_SWITCHER"
        /** Opens Home's own Settings (in place of a system screen that can't work with Home). */
        const val EXTRA_OPEN_SETTINGS = "com.shatheitguy.launcher.OPEN_SETTINGS"
        /** With [EXTRA_OPEN_SETTINGS]: the page to open on (a SettingsPage value). */
        const val EXTRA_SETTINGS_PAGE = "com.shatheitguy.launcher.SETTINGS_PAGE"
        /** The app Recent apps was opened from: its picture zooms down into its card. */
        const val EXTRA_SWITCHER_FROM = "com.shatheitguy.launcher.SWITCHER_FROM"
        /** How small the app's picture already is (the swipe shrank it), so the zoom carries on from there. */
        const val EXTRA_SWITCHER_SCALE = "com.shatheitguy.launcher.SWITCHER_SCALE"
    }
}
