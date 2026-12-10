package com.shatheitguy.launcher.core

/** Helpers for "package/activity#user" app keys. */
object AppKeys {
    fun of(pkg: String, cls: String, user: Long): AppKey = "$pkg/$cls#$user"
    fun packageOf(key: AppKey): String = key.substringBefore('/')
    fun userOf(key: AppKey): Long = key.substringAfterLast('#', "0").toLongOrNull() ?: 0L
    fun classOf(key: AppKey): String = key.substringAfter('/').substringBeforeLast('#')
}

/**
 * Every change to the home screen is a pure function from one [HomeLayout] to the next.
 *
 * Indexes in a target [Location] refer to the layout *after* the moved item was taken out
 * (see [detach]); empty pages are kept until [normalize] runs with dropEmptyPages = true.
 */
object LayoutOps {

    fun locate(layout: HomeLayout, id: String): Location? {
        layout.pages.forEachIndexed { p, page ->
            val i = page.indexOfFirst { it.id == id }
            if (i >= 0) return Location.Page(p, i)
        }
        val d = layout.dock.indexOfFirst { it.id == id }
        if (d >= 0) return Location.Dock(d)
        if (id.startsWith("a:")) {
            val key = id.removePrefix("a:")
            layout.allItems().filterIsInstance<FolderItem>().forEach { f ->
                val i = f.apps.indexOf(key)
                if (i >= 0) return Location.Folder(f.folderId, i)
            }
        }
        return null
    }

    /** Takes [item] out of wherever it is: a page, the dock, or a folder (for apps). Pages stay. */
    fun detach(layout: HomeLayout, item: HomeItem): HomeLayout {
        val pages = layout.pages.map { page -> page.filterNot { it.id == item.id } }
        val dock = layout.dock.filterNot { it.id == item.id }
        val removedTopLevel = pages.sumOf { it.size } + dock.size <
            layout.pages.sumOf { it.size } + layout.dock.size
        if (removedTopLevel || item !is AppItem) return layout.copy(pages = pages, dock = dock)
        return removeKeyFromFolders(layout.copy(pages = pages, dock = dock), item.key)
    }

    private fun removeKeyFromFolders(layout: HomeLayout, key: AppKey): HomeLayout {
        fun strip(list: List<HomeItem>) = list.mapNotNull { it ->
            if (it is FolderItem && key in it.apps) {
                val left = it.apps - key
                if (left.isEmpty()) null else it.copy(apps = left)
            } else it
        }
        return layout.copy(pages = layout.pages.map(::strip), dock = strip(layout.dock))
    }

    /**
     * Puts [item] at [at]. Returns null when the spot cannot take it: a full dock, a widget
     * dropped on the dock, or anything but an app dropped into a folder.
     */
    fun insert(layout: HomeLayout, item: HomeItem, at: Location, dockCapacity: Int): HomeLayout? = when (at) {
        is Location.Page -> {
            val pages = layout.pages.toMutableList()
            while (pages.size <= at.page) pages += emptyList<HomeItem>()
            val page = pages[at.page].toMutableList()
            page.add(at.index.coerceIn(0, page.size), item)
            pages[at.page] = page
            layout.copy(pages = pages)
        }
        is Location.Dock -> {
            if (item is WidgetItem || layout.dock.size >= dockCapacity) null
            else layout.copy(dock = layout.dock.toMutableList().apply { add(at.index.coerceIn(0, size), item) })
        }
        is Location.Folder -> {
            if (item !is AppItem) null
            else {
                var found = false
                fun put(list: List<HomeItem>) = list.map {
                    if (it is FolderItem && it.folderId == at.folderId) {
                        found = true
                        val apps = (it.apps - item.key).toMutableList()
                        apps.add(at.index.coerceIn(0, apps.size), item.key)
                        it.copy(apps = apps)
                    } else it
                }
                val next = layout.copy(pages = layout.pages.map(::put), dock = put(layout.dock))
                if (found) next else null
            }
        }
    }

    /** Moves [item] to [to] and tidies up. Leaves the layout as it was if the move isn't allowed. */
    fun move(layout: HomeLayout, item: HomeItem, to: Location, grid: GridSize, dockCapacity: Int): HomeLayout {
        val detached = detach(layout, item)
        val inserted = insert(detached, item, to, dockCapacity) ?: return layout
        return normalize(inserted, grid, dockCapacity)
    }

    /**
     * Drops [dragged] onto [targetId]: an app on an app makes a new folder in the target's place,
     * an app on a folder joins it. Folders and widgets can't be put in folders.
     */
    fun merge(
        layout: HomeLayout, dragged: HomeItem, targetId: String,
        newFolderId: String, newFolderName: String, grid: GridSize, dockCapacity: Int,
    ): HomeLayout {
        if (dragged !is AppItem || dragged.id == targetId) return layout
        val detached = detach(layout, dragged)
        var merged = false
        fun swap(list: List<HomeItem>) = list.map {
            when {
                it.id != targetId -> it
                it is AppItem -> { merged = true; FolderItem(newFolderId, newFolderName, listOf(it.key, dragged.key)) }
                it is FolderItem -> { merged = true; it.copy(apps = it.apps - dragged.key + dragged.key) }
                else -> it
            }
        }
        val next = detached.copy(pages = detached.pages.map(::swap), dock = swap(detached.dock))
        return if (merged) normalize(next, grid, dockCapacity) else layout
    }

    /**
     * Makes the layout consistent: each app placed at most once, no empty folders, widgets out of
     * the dock, the dock within its capacity, and every page within the grid (extra items flow on
     * to the next page).
     */
    fun normalize(
        layout: HomeLayout, grid: GridSize, dockCapacity: Int, dropEmptyPages: Boolean = true,
    ): HomeLayout {
        val seen = HashSet<AppKey>()
        val seenWidgets = HashSet<Int>()
        fun clean(item: HomeItem): HomeItem? = when (item) {
            is AppItem -> if (seen.add(item.key)) item else null
            is FolderItem -> {
                val apps = item.apps.filter { seen.add(it) }
                if (apps.isEmpty()) null else item.copy(apps = apps)
            }
            is WidgetItem -> when {
                !seenWidgets.add(item.widgetId) -> null
                item.size.cols > grid.cols || item.size.rows > grid.rows ->
                    WidgetSize.entries.lastOrNull { it.cols <= grid.cols && it.rows <= grid.rows }
                        ?.let { item.copy(size = it) }
                else -> item
            }
        }

        // The dock is cleaned first so its apps win over duplicates on pages.
        val dockItems = layout.dock.mapNotNull(::clean)
        val dock = dockItems.filter { it !is WidgetItem }.take(dockCapacity)
        val spill = dockItems.filter { it !in dock }

        val queue = layout.pages.map { page -> page.mapNotNull(::clean) }.toMutableList()
        if (spill.isNotEmpty()) {
            if (queue.isEmpty()) queue += emptyList<HomeItem>()
            queue[queue.lastIndex] = queue.last() + spill
        }

        val pages = ArrayList<List<HomeItem>>()
        var carry = emptyList<HomeItem>()
        var i = 0
        while (i < queue.size || carry.isNotEmpty()) {
            val items = carry + (queue.getOrNull(i) ?: emptyList())
            val result = GridPacker.pack(items, grid)
            val placedIds = result.placed.mapTo(HashSet()) { it.item.id }
            pages += items.filter { it.id in placedIds }
            carry = result.overflow
            i++
        }

        val finalPages = if (dropEmptyPages) pages.filter { it.isNotEmpty() } else pages
        return layout.copy(
            pages = finalPages.ifEmpty { listOf(emptyList()) },
            dock = dock,
            known = layout.known + seen,
        )
    }

    /** Removes an app everywhere (it was uninstalled). Its folder disappears if it was the last one. */
    fun removeApp(layout: HomeLayout, key: AppKey): HomeLayout {
        val stripped = removeKeyFromFolders(detach(layout, AppItem(key)), key)
        return stripped.copy(known = stripped.known - key)
    }

    /** Removes an item from the Home Screen; apps stay in the App Library. */
    fun removeItem(layout: HomeLayout, id: String, grid: GridSize, dockCapacity: Int): HomeLayout {
        val item = layout.find(id) ?: return layout
        return normalize(detach(layout, item), grid, dockCapacity)
    }

    /** Adds an app at the end of the first page from [fromPage] on that has a free cell. */
    fun addApp(layout: HomeLayout, key: AppKey, fromPage: Int, grid: GridSize, dockCapacity: Int): HomeLayout {
        if (key in layout.placedApps()) return layout
        val start = fromPage.coerceIn(0, layout.pages.lastIndex.coerceAtLeast(0))
        val page = (start until layout.pages.size).firstOrNull { GridPacker.freeCells(layout.pages[it], grid) > 0 }
            ?: layout.pages.size
        val index = layout.pages.getOrNull(page)?.size ?: 0
        val next = insert(layout, AppItem(key), Location.Page(page, index), dockCapacity) ?: return layout
        return normalize(next, grid, dockCapacity)
    }

    /** Adds a widget at the top of [page]; what was there flows down. */
    fun addWidget(layout: HomeLayout, widget: WidgetItem, page: Int, grid: GridSize, dockCapacity: Int): HomeLayout {
        val next = insert(layout, widget, Location.Page(page.coerceAtLeast(0), 0), dockCapacity) ?: return layout
        return normalize(next, grid, dockCapacity)
    }

    fun renameFolder(layout: HomeLayout, folderId: String, name: String): HomeLayout {
        fun ren(list: List<HomeItem>) = list.map {
            if (it is FolderItem && it.folderId == folderId) it.copy(name = name) else it
        }
        return layout.copy(pages = layout.pages.map(::ren), dock = ren(layout.dock))
    }

    fun resizeWidget(layout: HomeLayout, widgetId: Int, size: WidgetSize, grid: GridSize, dockCapacity: Int): HomeLayout {
        val pages = layout.pages.map { page ->
            page.map { if (it is WidgetItem && it.widgetId == widgetId) it.copy(size = size) else it }
        }
        return normalize(layout.copy(pages = pages), grid, dockCapacity)
    }

    /**
     * Brings the layout in line with what is installed ([installed], in display order).
     * Missing apps are removed, except that an app whose launcher activity was renamed by an
     * update keeps its spot. Apps never seen before are added at the end when [addNewApps].
     */
    fun reconcile(
        layout: HomeLayout, installed: List<AppKey>, addNewApps: Boolean,
        grid: GridSize, dockCapacity: Int,
    ): HomeLayout {
        if (installed.isEmpty()) return layout // the app list is not ready yet; never wipe the layout
        val installedSet = installed.toSet()
        val placed = layout.placedApps()
        val unplacedNew = installed.filter { it !in placed && it !in layout.known }.toMutableList()

        // Activity renamed by an update: same package and user, one new key to take its place.
        val renames = HashMap<AppKey, AppKey>()
        for (gone in placed - installedSet) {
            val pkg = AppKeys.packageOf(gone)
            val user = AppKeys.userOf(gone)
            val candidates = unplacedNew.filter { AppKeys.packageOf(it) == pkg && AppKeys.userOf(it) == user }
            if (candidates.size == 1) {
                renames[gone] = candidates[0]
                unplacedNew.remove(candidates[0])
            }
        }

        fun fix(list: List<HomeItem>): List<HomeItem> = list.mapNotNull { item ->
            when (item) {
                is AppItem -> when {
                    item.key in installedSet -> item
                    item.key in renames -> AppItem(renames.getValue(item.key))
                    else -> null
                }
                is FolderItem -> {
                    val apps = item.apps.mapNotNull { k -> if (k in installedSet) k else renames[k] }
                    if (apps.isEmpty()) null else item.copy(apps = apps)
                }
                is WidgetItem -> item
            }
        }

        var next = layout.copy(
            pages = layout.pages.map(::fix),
            dock = fix(layout.dock),
            known = (layout.known intersect installedSet) + renames.values,
        )
        if (addNewApps && unplacedNew.isNotEmpty()) {
            val pages = next.pages.toMutableList()
            if (pages.isEmpty()) pages += emptyList<HomeItem>()
            pages[pages.lastIndex] = pages.last() + unplacedNew.map(::AppItem)
            next = next.copy(pages = pages)
        }
        next = next.copy(known = next.known + unplacedNew)
        return normalize(next, grid, dockCapacity)
    }
}
