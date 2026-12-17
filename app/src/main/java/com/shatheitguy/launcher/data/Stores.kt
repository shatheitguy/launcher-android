package com.shatheitguy.launcher.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.shatheitguy.launcher.core.AppKey
import com.shatheitguy.launcher.core.HomeLayout
import com.shatheitguy.launcher.core.LayoutJson
import com.shatheitguy.launcher.core.UsageScore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** The Home Screen layout on disk. Writes are atomic, so a crash mid-save never corrupts it. */
class LayoutStore(context: Context, private val scope: CoroutineScope) {
    private val file = AtomicFile(File(context.filesDir, "home_layout.json"))
    private var pending: Job? = null
    @Volatile private var latest: HomeLayout? = null

    /**
     * True once a saved layout existed but couldn't be read. Home then starts a fresh layout, but
     * keeps the unreadable file as home_layout.bad.json and must not clean up the old widgets.
     */
    @Volatile var loadFailed = false
        private set

    fun load(): HomeLayout? = try {
        if (!file.baseFile.exists()) null else LayoutJson.decode(String(file.readFully(), Charsets.UTF_8))
    } catch (e: Exception) {
        Log.w("LayoutStore", "could not read layout", e)
        loadFailed = true
        runCatching { file.baseFile.copyTo(File(file.baseFile.parentFile, "home_layout.bad.json"), overwrite = true) }
        null
    } catch (e: OutOfMemoryError) {
        Log.w("LayoutStore", "could not read layout", e)
        loadFailed = true
        null
    }

    /** Saves shortly after the last change; [flush] writes immediately (when the app goes to the background). */
    fun save(layout: HomeLayout) {
        latest = layout
        pending?.cancel()
        pending = scope.launch(Dispatchers.IO) {
            delay(300)
            write()
        }
    }

    fun flush() {
        pending?.cancel()
        scope.launch(Dispatchers.IO) { write() }
    }

    /** Writes now on this thread; for when [scope] is already gone (the view model is being cleared). */
    fun flushNow() {
        pending?.cancel()
        write()
    }

    @Synchronized private fun write() {
        val l = latest ?: return
        var out: java.io.FileOutputStream? = null
        try {
            out = file.startWrite()
            out.write(LayoutJson.encode(l).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            Log.w("LayoutStore", "could not save layout", e)
            out?.let { file.failWrite(it) }
        }
    }

    fun clear() {
        pending?.cancel()
        latest = null
        file.delete()
    }
}

enum class SwipeDownAction { SEARCH, NOTIFICATIONS }

const val ICONS_BUILTIN = "builtin"
const val ICON_LOOK_AUTO = "auto"
const val ICON_LOOK_LIGHT = "light"
const val ICON_LOOK_DARK = "dark"
const val ICONS_SYSTEM = "system"
/** Shared-preferences file and key of the lock screen switch (read by the gestures service too). */
const val PREFS_FILE = "launcher"
const val LOCK_SCREEN = "lock_screen"

/** Small settings and the launch history used for Suggestions and search order. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** The Today View's widgets, top to bottom (see TodayWidget in TodayView.kt). */
    private val _todayWidgets = MutableStateFlow(
        (sp.getString("today_widgets", null) ?: "battery,screentime").split(',').filter { it.isNotBlank() }
    )
    val todayWidgets: StateFlow<List<String>> = _todayWidgets
    fun setTodayWidgets(v: List<String>) { sp.edit().putString("today_widgets", v.joinToString(",")).apply(); _todayWidgets.value = v }

    private val _addNewToHome = MutableStateFlow(sp.getBoolean("add_new_to_home", true))
    val addNewToHome: StateFlow<Boolean> = _addNewToHome
    fun setAddNewToHome(v: Boolean) { sp.edit().putBoolean("add_new_to_home", v).apply(); _addNewToHome.value = v }

    private val _swipeDown = MutableStateFlow(
        runCatching { SwipeDownAction.valueOf(sp.getString("swipe_down", null) ?: "") }.getOrDefault(SwipeDownAction.SEARCH)
    )
    val swipeDown: StateFlow<SwipeDownAction> = _swipeDown
    fun setSwipeDown(v: SwipeDownAction) { sp.edit().putString("swipe_down", v.name).apply(); _swipeDown.value = v }

    /** "builtin" (Home's own icon set), "system" (each app's icon) or an icon pack's package name. */
    // Home's own icon designs are retired: apps keep their own icons (or an icon pack's).
    private val _iconSource = MutableStateFlow(
        (sp.getString("icon_source", ICONS_SYSTEM) ?: ICONS_SYSTEM).let { if (it == ICONS_BUILTIN) ICONS_SYSTEM else it },
    )
    val iconSource: StateFlow<String> = _iconSource
    fun setIconSource(v: String) { sp.edit().putString("icon_source", v).apply(); _iconSource.value = v }

    /** Icon look: [ICON_LOOK_AUTO] follows the system's dark theme. */
    private val _iconLook = MutableStateFlow(sp.getString("icon_look", ICON_LOOK_AUTO) ?: ICON_LOOK_AUTO)
    val iconLook: StateFlow<String> = _iconLook
    fun setIconLook(v: String) { sp.edit().putString("icon_look", v).apply(); _iconLook.value = v }

    private fun flag(key: String, def: Boolean) = MutableStateFlow(sp.getBoolean(key, def))
    private fun put(key: String, v: Boolean, f: MutableStateFlow<Boolean>) { sp.edit().putBoolean(key, v).apply(); f.value = v }

    /** App names under icons on the Home Screen (folders and the App Library always show them). */
    private val _showNames = flag("show_names", true)
    val showNames: StateFlow<Boolean> = _showNames
    fun setShowNames(v: Boolean) = put("show_names", v, _showNames)

    /** The Search button above the dock; off shows the page dots instead. */
    private val _showSearch = flag("show_search", true)
    val showSearch: StateFlow<Boolean> = _showSearch
    fun setShowSearch(v: Boolean) = put("show_search", v, _showSearch)

    /** Keeps the layout as it is: no edit mode, no dragging. */
    private val _lockLayout = flag("lock_layout", false)
    val lockLayout: StateFlow<Boolean> = _lockLayout
    fun setLockLayout(v: Boolean) = put("lock_layout", v, _lockLayout)

    /**
     * Home turns with the device, whatever Android's own Auto-rotate is set to; apps keep following
     * Android's setting. Off: Home stays upright. On by default on tablets (600 dp and wider), off on phones.
     */
    private val _autoRotate = flag("auto_rotate", context.resources.configuration.smallestScreenWidthDp >= 600)
    val autoRotate: StateFlow<Boolean> = _autoRotate
    fun setAutoRotate(v: Boolean) = put("auto_rotate", v, _autoRotate)

    /** Looks for a newer version on GitHub when Home starts (at most once a day). */
    private val _autoUpdate = flag("auto_update", true)
    val autoUpdate: StateFlow<Boolean> = _autoUpdate
    fun setAutoUpdate(v: Boolean) = put("auto_update", v, _autoUpdate)

    /** Glass look, like iOS's Clear/Tinted: 0 frosted … 1 clear, and 0 clear … 1 dark tint. */
    val glassClarity = MutableStateFlow(sp.getFloat("glass_clarity", 0.5f))
    val glassTint = MutableStateFlow(sp.getFloat("glass_tint", 0f))
    fun setGlassClarity(v: Float) { sp.edit().putFloat("glass_clarity", v).apply(); glassClarity.value = v }
    fun setGlassTint(v: Float) { sp.edit().putFloat("glass_tint", v).apply(); glassTint.value = v }

    /** One slider, like iOS's Liquid Glass setting: 0 is Clear, 1 is Tinted. */
    val glassLevel = MutableStateFlow(sp.getFloat("glass_level", 0.55f))
    fun setGlassLevel(v: Float) { sp.edit().putFloat("glass_level", v).apply(); glassLevel.value = v }

    // ---- Home's lock screen (see LockScreen.kt) ----
    /** Shown over Android's lock screen whenever the screen turns on. */
    val lockScreen = MutableStateFlow(sp.getBoolean(LOCK_SCREEN, false))
    fun setLockScreen(v: Boolean) { sp.edit().putBoolean(LOCK_SCREEN, v).apply(); lockScreen.value = v }
    /** The clock's typeface, an index into LockFonts. */
    val lockFont = MutableStateFlow(sp.getInt("lock_font", 0))
    fun setLockFont(v: Int) { sp.edit().putInt("lock_font", v).apply(); lockFont.value = v }
    /** Thin (0) to heavy (1). */
    val lockWeight = MutableStateFlow(sp.getFloat("lock_weight", 0.62f))
    fun setLockWeight(v: Float) { sp.edit().putFloat("lock_weight", v).apply(); lockWeight.value = v }
    /** An index into LockColors. */
    val lockColor = MutableStateFlow(sp.getInt("lock_color", 0))
    fun setLockColor(v: Int) { sp.edit().putInt("lock_color", v).apply(); lockColor.value = v }
    /** Glass (see-through, lit edge) or Solid. */
    val lockGlass = MutableStateFlow(sp.getBoolean("lock_glass", true))
    fun setLockGlass(v: Boolean) { sp.edit().putBoolean("lock_glass", v).apply(); lockGlass.value = v }
    /** How strongly the colour shows: faint (0) to strong (1). */
    val lockTint = MutableStateFlow(sp.getFloat("lock_tint", 0.6f))
    fun setLockTint(v: Float) { sp.edit().putFloat("lock_tint", v).apply(); lockTint.value = v }

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) { sp.edit().putLong("last_update_check", v).apply() }

    private val _usage = MutableStateFlow(readUsage())
    val usage: StateFlow<Map<AppKey, UsageScore.Entry>> = _usage

    fun recordLaunch(key: AppKey, now: Long = System.currentTimeMillis()) {
        val next = _usage.value.toMutableMap()
        next[key] = UsageScore.recordLaunch(next[key], now)
        // Keep the file small: forget apps whose score has faded to nothing.
        val trimmed = next.filterValues { UsageScore.decayed(it, now) > 0.01 }
        _usage.value = trimmed
        val o = JSONObject()
        trimmed.forEach { (k, e) -> o.put(k, "${e.score},${e.lastLaunch}") }
        sp.edit().putString("usage", o.toString()).apply()
    }

    private fun readUsage(): Map<AppKey, UsageScore.Entry> = try {
        val o = JSONObject(sp.getString("usage", "{}") ?: "{}")
        o.keys().asSequence().mapNotNull { k ->
            val parts = o.optString(k).split(',')
            val s = parts.getOrNull(0)?.toDoubleOrNull()
            val t = parts.getOrNull(1)?.toLongOrNull()
            if (s == null || t == null) null else k to UsageScore.Entry(s, t)
        }.toMap()
    } catch (_: Exception) {
        emptyMap()
    }

    /** Set once the Home Screen has been arranged into category folders, so it only happens by itself once. */
    var groupedByCategory: Boolean
        get() = sp.getBoolean("grouped_by_category", false)
        set(v) { if (v != groupedByCategory) sp.edit().putBoolean("grouped_by_category", v).apply() }

    /** Set once Home's starter widgets (Weather, Calendar) have been put on the first page. */
    var starterWidgetsAdded: Boolean
        get() = sp.getBoolean("starter_widgets_added", false)
        set(v) { if (v != starterWidgetsAdded) sp.edit().putBoolean("starter_widgets_added", v).apply() }

    var seenDefaultHomeHint: Boolean
        get() = sp.getBoolean("seen_default_hint", false)
        set(v) { sp.edit().putBoolean("seen_default_hint", v).apply() }
}
