package com.shatheitguy.launcher.ui

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.shatheitguy.launcher.core.AppKey
import com.shatheitguy.launcher.core.AppKeys
import com.shatheitguy.launcher.core.Categorizer
import com.shatheitguy.launcher.core.DefaultLayoutBuilder
import com.shatheitguy.launcher.core.GridSpec
import com.shatheitguy.launcher.core.HomeItem
import com.shatheitguy.launcher.core.HomeLayout
import com.shatheitguy.launcher.core.LayoutOps
import com.shatheitguy.launcher.core.LibraryBuilder
import com.shatheitguy.launcher.core.LibraryGroup
import com.shatheitguy.launcher.core.Location
import com.shatheitguy.launcher.core.UsageScore
import com.shatheitguy.launcher.core.WidgetItem
import com.shatheitguy.launcher.core.WidgetSize
import com.shatheitguy.launcher.data.AppInfo
import com.shatheitguy.launcher.data.AppRepository
import com.shatheitguy.launcher.data.Badges
import com.shatheitguy.launcher.data.LayoutStore
import com.shatheitguy.launcher.data.Prefs
import com.shatheitguy.launcher.data.Widgets
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID
import com.shatheitguy.launcher.core.BuiltinWidget
import com.shatheitguy.launcher.core.BuiltinWidgets

/**
 * Owns the layout, the app list and settings. Lives as long as the launcher activity, and
 * the layout is written to disk on every change, so nothing is lost to rotation or process death.
 */
class LauncherViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val repo = AppRepository(app, viewModelScope, prefs.iconSource.value).also {
        // Start with the right look so the first icons drawn aren't redrawn a moment later.
        val systemDark = (app.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        it.setIconsDark(iconsDarkFor(prefs.iconLook.value, systemDark))
    }
    val widgets = Widgets(app)
    val weather = com.shatheitguy.launcher.data.WeatherSource(app)
    private val store = LayoutStore(app, viewModelScope)
    val updates = com.shatheitguy.launcher.data.UpdateCenter(app, viewModelScope, prefs)

    var layout by mutableStateOf<HomeLayout?>(null)
        private set
    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var badges by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var usage by mutableStateOf<Map<AppKey, UsageScore.Entry>>(emptyMap())
        private set

    val appsByKey by derivedStateOf { apps.associateBy { it.key } }

    val libraryGroups: List<LibraryGroup> by derivedStateOf {
        val now = System.currentTimeMillis()
        val u = usage
        LibraryBuilder.build(apps.map { it.facts }, { k -> u[k]?.let { UsageScore.decayed(it, now) } ?: 0.0 }, now)
    }

    var spec by mutableStateOf<GridSpec?>(null)
        private set
    private var orphanCheckDone = false

    /** Saved across process death so the launcher reopens on the same page. */
    var savedPage: Int
        get() = saved["page"] ?: 0
        set(v) { saved["page"] = v }

    init {
        repo.start()
        viewModelScope.launch {
            combine(repo.apps, repo.loaded) { list, loaded -> list to loaded }.collect { (list, loaded) ->
                apps = list
                if (loaded) onAppsChanged()
            }
        }
        viewModelScope.launch { Badges.counts.collect { badges = it } }
        viewModelScope.launch { prefs.usage.collect { usage = it } }
    }

    fun updateSpec(next: GridSpec) {
        if (next == spec) return
        val first = spec == null
        spec = next
        if (first) onAppsChanged() else layout?.let { commit(LayoutOps.normalize(it, next.grid, next.dockCapacity)) }
    }

    private fun onAppsChanged() {
        val s = spec ?: return
        if (!repo.loaded.value) return
        val keys = apps.map { it.key }
        val current = layout ?: store.load()
        val next = when {
            // A fresh Home Screen keeps apps as plain icons; folders are the user's to make (or
            // Settings → Group Apps into Folders).
            current == null -> plainLayout(s, defaultDock(), BuiltinWidgets.starter())
            else -> LayoutOps.reconcile(current, keys, prefs.addNewToHome.value, s.grid, s.dockCapacity)
        }
        prefs.groupedByCategory = true
        val withWidgets = if (prefs.starterWidgetsAdded) next else BuiltinWidgets.addStarter(next, s.grid, s.dockCapacity)
        prefs.starterWidgetsAdded = true
        commit(withWidgets)
        if (!orphanCheckDone) {
            orphanCheckDone = true
            // If the saved layout couldn't be read, its widgets may still be wanted: never delete them.
            if (!store.loadFailed) widgets.deleteOrphans(withWidgets.widgetIds())
        }
    }

    private fun defaultDock(): List<AppKey> {
        val byPkg = apps.groupBy { it.pkg }
        return repo.preferredDockPackages().distinct().mapNotNull { byPkg[it]?.firstOrNull()?.key }
    }

    /** Every app as its own icon, no folders: the dock, the starter widgets, then the apps in order. */
    private fun plainLayout(s: GridSpec, dock: List<AppKey>, widgets: List<WidgetItem>): HomeLayout {
        val base = DefaultLayoutBuilder.build(apps.map { it.facts }, emptyList(), s.grid, s.dockCapacity)
        val dockKeys = dock.distinct().take(s.dockCapacity)
        val items = widgets + base.allItems().filterIsInstance<com.shatheitguy.launcher.core.AppItem>().filter { it.key !in dockKeys }.toList()
        val raw = base.copy(pages = listOf(items), dock = dockKeys.map { com.shatheitguy.launcher.core.AppItem(it) })
        return LayoutOps.normalize(raw, s.grid, s.dockCapacity)
    }

    /** Everyday apps as single icons, every other app in a category folder, like a fresh iOS Home Screen. */
    private fun groupedLayout(s: GridSpec, dock: List<AppKey>, widgets: List<WidgetItem>): HomeLayout =
        com.shatheitguy.launcher.core.CategoryLayoutBuilder.build(
            apps = apps.map { it.facts },
            dock = dock,
            standalone = repo.everydayApps(apps),
            widgets = widgets,
            grid = s.grid,
            dockCapacity = s.dockCapacity,
            newFolderId = { UUID.randomUUID().toString().take(8) },
        )

    /** Re-groups the Home Screen into category folders, keeping the dock and widgets. */
    fun arrangeByCategory() {
        val s = spec ?: return
        val l = layout ?: return
        commit(groupedLayout(
            s,
            l.dock.filterIsInstance<com.shatheitguy.launcher.core.AppItem>().map { it.key },
            l.allItems().filterIsInstance<WidgetItem>().toList(),
        ))
    }

    private fun commit(next: HomeLayout) {
        if (next == layout) return
        layout = next
        store.save(next)
    }

    /** Applies [f] to the current layout with the current grid and dock size. */
    fun edit(f: (HomeLayout, GridSpec) -> HomeLayout) {
        val l = layout ?: return
        val s = spec ?: return
        commit(f(l, s))
    }

    fun flush() = store.flush()

    /**
     * Setting up a phone from a computer (adb): Home's own folder on the phone,
     * Android/data/<package>/files. An empty file named export_layout makes Home write its layout
     * (layout_current.json) and its apps (apps.txt: name, then key) there. A layout_import.json
     * there replaces the Home Screen, once; the layout it replaced is kept as layout_backup.json.
     */
    fun layoutTransfer(dir: java.io.File?) {
        dir ?: return
        val current = layout ?: return
        val export = java.io.File(dir, "export_layout")
        if (export.exists()) {
            runCatching {
                java.io.File(dir, "layout_current.json").writeText(com.shatheitguy.launcher.core.LayoutJson.encode(current))
                java.io.File(dir, "apps.txt").writeText(apps.joinToString("\n") { "${it.label}\t${it.key}" })
            }
            export.delete()
        }
        val file = java.io.File(dir, "layout_import.json")
        if (!file.exists()) return
        val next = runCatching { com.shatheitguy.launcher.core.LayoutJson.decode(file.readText()) }.getOrNull()
        file.delete()
        next ?: return
        runCatching { java.io.File(dir, "layout_backup.json").writeText(com.shatheitguy.launcher.core.LayoutJson.encode(current)) }
        edit { l, sp ->
            com.shatheitguy.launcher.core.LayoutOps.normalize(next.copy(known = l.known + next.known + next.placedApps()), sp.grid, sp.dockCapacity)
        }
        flush()
    }

    fun move(item: HomeItem, to: Location) = edit { l, s -> LayoutOps.move(l, item, to, s.grid, s.dockCapacity) }

    fun merge(item: HomeItem, targetId: String) = edit { l, s ->
        val target = l.find(targetId)
        val name = if (target is com.shatheitguy.launcher.core.AppItem && item is com.shatheitguy.launcher.core.AppItem)
            Categorizer.folderName(appsByKey[target.key]?.facts, appsByKey[item.key]?.facts) else ""
        LayoutOps.merge(l, item, targetId, UUID.randomUUID().toString().take(8), name, s.grid, s.dockCapacity)
    }

    fun removeFromHome(id: String) {
        val item = layout?.find(id)
        if (item == null && id.startsWith("a:")) {
            // An app inside a folder: take it out of the folder; it stays in the App Library.
            val app = com.shatheitguy.launcher.core.AppItem(id.removePrefix("a:"))
            edit { l, s -> LayoutOps.normalize(LayoutOps.detach(l, app), s.grid, s.dockCapacity) }
            return
        }
        edit { l, s -> LayoutOps.removeItem(l, id, s.grid, s.dockCapacity) }
        if (item is WidgetItem && item.widgetId >= 0) widgets.delete(item.widgetId)
    }

    /** Takes an app out of the folder it is in and puts it at the end of the Home Screen. */
    fun removeFromFolder(key: AppKey, page: Int) = edit { l, s ->
        val detached = LayoutOps.detach(l, com.shatheitguy.launcher.core.AppItem(key))
        LayoutOps.addApp(detached, key, page, s.grid, s.dockCapacity)
    }

    fun addToHome(key: AppKey, page: Int) = edit { l, s -> LayoutOps.addApp(l, key, page, s.grid, s.dockCapacity) }

    fun addWidget(widgetId: Int, provider: String, size: WidgetSize, page: Int) =
        edit { l, s -> LayoutOps.addWidget(l, WidgetItem(widgetId, provider, size), page, s.grid, s.dockCapacity) }

    /** Adds one of Home's own widgets to [page]. */
    fun addBuiltinWidget(kind: BuiltinWidget, size: WidgetSize, page: Int) =
        edit { l, s -> LayoutOps.addWidget(l, WidgetItem(BuiltinWidgets.nextId(l), BuiltinWidgets.provider(kind), size), page, s.grid, s.dockCapacity) }

    fun resizeWidget(widgetId: Int, size: WidgetSize) =
        edit { l, s -> LayoutOps.resizeWidget(l, widgetId, size, s.grid, s.dockCapacity) }

    fun renameFolder(folderId: String, name: String) = edit { l, _ -> LayoutOps.renameFolder(l, folderId, name) }

    fun recordLaunch(key: AppKey) = prefs.recordLaunch(key)

    fun setIconLook(look: String) = prefs.setIconLook(look)

    fun setIconSource(source: String) {
        prefs.setIconSource(source)
        repo.setIconSource(source)
    }

    fun usageOf(key: AppKey): Double {
        val now = System.currentTimeMillis()
        return usage[key]?.let { UsageScore.decayed(it, now) } ?: 0.0
    }

    fun badgeFor(key: AppKey): Int = badges[Badges.key(AppKeys.packageOf(key), AppKeys.userOf(key))] ?: 0

    fun resetLayout() {
        val s = spec ?: return
        layout?.widgetIds()?.filter { it >= 0 }?.forEach { widgets.delete(it) }
        store.clear()
        commit(plainLayout(s, defaultDock(), BuiltinWidgets.starter()))
    }

    override fun onCleared() {
        // viewModelScope is already cancelled here, so a launched save would never run.
        store.flushNow()
        repo.stop()
    }
}

/** Whether icons draw dark for an icon-look preference, given the system theme. */
fun iconsDarkFor(look: String, systemDark: Boolean): Boolean = when (look) {
    com.shatheitguy.launcher.data.ICON_LOOK_DARK -> true
    com.shatheitguy.launcher.data.ICON_LOOK_LIGHT -> false
    else -> systemDark
}
