package com.shatheitguy.launcher.core

/**
 * Grid shape for the screen. Portrait and landscape hold the same number of cells (columns and
 * rows swap), so rotating never pushes icons onto another page.
 */
data class GridSpec(
    val grid: GridSize,
    /** The grid layouts are normalised against: the portrait one, whatever the orientation. */
    val canonical: GridSize,
    val dockCapacity: Int,
    val isTablet: Boolean,
    val isLandscape: Boolean,
) {
    companion object {
        fun forScreen(widthDp: Float, heightDp: Float, smallestWidthDp: Float): GridSpec {
            val tablet = smallestWidthDp >= 600f
            val landscape = widthDp > heightDp
            val canonical = if (tablet) GridSize(5, 6) else GridSize(4, 6)
            val grid = if (landscape) GridSize(canonical.rows, canonical.cols) else canonical
            return GridSpec(grid, canonical, dockCapacity = if (tablet) 6 else 4, isTablet = tablet, isLandscape = landscape)
        }

        /** Icon edge in dp for a cell, capped so icons don't balloon on big screens. */
        fun iconSizeDp(cellWidthDp: Float, cellHeightDp: Float, tablet: Boolean): Float {
            val cap = if (tablet) 80f else 64f
            return minOf(cellWidthDp * 0.66f, cellHeightDp * 0.62f, cap).coerceAtLeast(36f)
        }
    }
}

/** Builds the first Home Screen from the installed apps. */
object DefaultLayoutBuilder {
    private val firstPageHints = listOf(
        "calendar", "photos", "gallery", "camera", "maps", "clock", "weather", "notes", "keep",
        "mail", "gmail", "settings", "vending", "store", "youtube", "files", "contacts", "calculator",
        "music", "health", "wallet", "translate",
    )

    /**
     * [dockPreferred] are package names in dock order (phone, messages, browser, camera...) resolved
     * from the device's default apps. Everything else goes on pages: likely-familiar apps first,
     * then the rest alphabetically.
     */
    fun build(apps: List<AppFacts>, dockPreferred: List<String>, grid: GridSize, dockCapacity: Int): HomeLayout {
        val byPkg = apps.groupBy { it.pkg }
        val dock = dockPreferred.distinct().mapNotNull { pkg -> byPkg[pkg]?.firstOrNull()?.key }.take(dockCapacity)
        val rest = apps.filter { it.key !in dock }
        fun hintRank(a: AppFacts): Int {
            val hay = (a.pkg + " " + a.label).lowercase()
            val i = firstPageHints.indexOfFirst { hay.contains(it) }
            return if (i < 0) Int.MAX_VALUE else i
        }
        val familiar = rest.filter { it.isSystem && hintRank(it) != Int.MAX_VALUE }.sortedBy(::hintRank)
        val others = rest.filter { it !in familiar }.sortedBy { SearchRanker.normalize(it.label) }
        val items = (familiar + others).map { AppItem(it.key) }
        val raw = HomeLayout(pages = listOf(items), dock = dock.map(::AppItem))
        return LayoutOps.normalize(raw.copy(known = apps.map { it.key }.toSet()), grid, dockCapacity)
    }
}

object WidgetSizing {
    /** Home Screen size for a widget asking for [cols] x [rows] cells. */
    fun forCells(cols: Int, rows: Int): WidgetSize = when {
        cols <= 2 && rows <= 2 -> WidgetSize.SMALL
        rows <= 2 -> WidgetSize.MEDIUM
        else -> WidgetSize.LARGE
    }
}

/**
 * An iOS-style Home Screen: the dock, then the everyday apps as single icons on the first page,
 * then every other app in a folder named after its category. A category with a single app keeps
 * that app as a plain icon. Widgets stay at the top of the first page.
 */
object CategoryLayoutBuilder {
    fun folderName(cat: LibraryCategory): String = cat.title.substringBefore(" &")

    fun build(
        apps: List<AppFacts>,
        dock: List<AppKey>,
        standalone: List<AppKey>,
        widgets: List<WidgetItem>,
        grid: GridSize,
        dockCapacity: Int,
        newFolderId: (LibraryCategory) -> String = { "cat-" + it.name.lowercase() },
    ): HomeLayout {
        val installed = apps.associateBy { it.key }
        val dockKeys = dock.filter { it in installed }.distinct().take(dockCapacity)
        val singles = standalone.filter { it in installed && it !in dockKeys }.distinct()
        val rest = apps.filter { it.key !in dockKeys && it.key !in singles }
        val byCat = rest.groupBy { Categorizer.categorize(it.pkg, it.label, it.androidCategory) }
        val grouped = ArrayList<HomeItem>()
        for (cat in LibraryCategory.entries) {
            val list = byCat[cat] ?: continue
            val keys = list.sortedBy { SearchRanker.normalize(it.label) }.map { it.key }
            grouped += if (keys.size == 1) AppItem(keys[0]) else FolderItem(newFolderId(cat), folderName(cat), keys)
        }
        val items = widgets + singles.map(::AppItem) + grouped
        val raw = HomeLayout(pages = listOf(items), dock = dockKeys.map(::AppItem), known = installed.keys)
        return LayoutOps.normalize(raw, grid, dockCapacity)
    }
}
