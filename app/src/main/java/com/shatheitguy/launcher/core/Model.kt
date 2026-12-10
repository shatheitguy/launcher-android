package com.shatheitguy.launcher.core

/**
 * The home screen as plain data: no Android types, so it can be unit-tested and saved as JSON.
 *
 * Apps are identified by a stable [AppKey] string ("package/activity#userSerial").
 * Pages are ordered lists; where each item lands on screen is worked out by [GridPacker].
 */
typealias AppKey = String

enum class WidgetSize(val cols: Int, val rows: Int) {
    SMALL(2, 2), MEDIUM(4, 2), LARGE(4, 4);
}

sealed interface HomeItem {
    val id: String
    val cols: Int get() = 1
    val rows: Int get() = 1
}

data class AppItem(val key: AppKey) : HomeItem {
    override val id: String get() = "a:$key"
}

data class FolderItem(val folderId: String, val name: String, val apps: List<AppKey>) : HomeItem {
    override val id: String get() = "f:$folderId"
}

data class WidgetItem(val widgetId: Int, val provider: String, val size: WidgetSize) : HomeItem {
    override val id: String get() = "w:$widgetId"
    override val cols: Int get() = size.cols
    override val rows: Int get() = size.rows
}

/**
 * An empty cell you left on purpose, so icons stay where you put them (like iOS 18 and later)
 * instead of always packing to the top. Invisible; never in the dock or a folder.
 */
/** Holds an otherwise empty page open (added in Edit Pages); dropped once the page has anything else. */
val GapItem.isPageMarker: Boolean get() = gapId.startsWith("page-")

data class GapItem(val gapId: String) : HomeItem {
    override val id: String get() = "g:$gapId"
}

data class HomeLayout(
    val pages: List<List<HomeItem>> = listOf(emptyList()),
    val dock: List<HomeItem> = emptyList(),
    /** Every app key this layout has ever seen, so a newly installed app can be told apart
     *  from one the user removed from the Home Screen on purpose. */
    val known: Set<AppKey> = emptySet(),
) {
    fun allItems(): Sequence<HomeItem> = pages.asSequence().flatten() + dock.asSequence()

    /** Every app key placed anywhere: on a page, in the dock or inside a folder. */
    fun placedApps(): Set<AppKey> = buildSet {
        allItems().forEach {
            when (it) {
                is AppItem -> add(it.key)
                is FolderItem -> addAll(it.apps)
                is WidgetItem, is GapItem -> Unit
            }
        }
    }

    fun widgetIds(): Set<Int> = allItems().filterIsInstance<WidgetItem>().map { it.widgetId }.toSet()

    fun find(id: String): HomeItem? = allItems().firstOrNull { it.id == id }

    fun folder(folderId: String): FolderItem? =
        allItems().filterIsInstance<FolderItem>().firstOrNull { it.folderId == folderId }
}

/** Where an item sits, or where it should go. */
sealed interface Location {
    data class Page(val page: Int, val index: Int) : Location
    data class Dock(val index: Int) : Location
    data class Folder(val folderId: String, val index: Int) : Location
    /** A particular cell on a page: what you get when you drop an icon on the grid. */
    data class Cell(val page: Int, val col: Int, val row: Int) : Location
}

/** The grid an app page is laid out on. */
data class GridSize(val cols: Int, val rows: Int) {
    val capacity: Int get() = cols * rows
}

/** Home's own widgets, drawn by the launcher itself (no other app needed). */
enum class BuiltinWidget(val title: String, val blurb: String) {
    WEATHER("Weather", "Current conditions and today's high and low where you are."),
    CALENDAR("Calendar", "Today's date at a glance."),
    CLOCK("Clock", "The time, on a classic clock face."),
    BATTERY("Batteries", "How much charge this device has left."),
}

object BuiltinWidgets {
    const val PREFIX = "builtin:"

    fun provider(kind: BuiltinWidget) = PREFIX + kind.name.lowercase()

    fun kindOf(provider: String): BuiltinWidget? =
        if (!provider.startsWith(PREFIX)) null
        else BuiltinWidget.entries.firstOrNull { it.name.equals(provider.removePrefix(PREFIX), ignoreCase = true) }

    /** Built-in widgets use negative ids so they can never clash with ids Android hands out. */
    fun nextId(layout: HomeLayout?): Int = minOf(-1, (layout?.widgetIds()?.minOrNull() ?: 0) - 1)

    /** The widgets a fresh Home Screen starts with, like the iOS one: Weather and Calendar side by side. */
    fun starter(): List<WidgetItem> = listOf(
        WidgetItem(-1, provider(BuiltinWidget.WEATHER), WidgetSize.SMALL),
        WidgetItem(-2, provider(BuiltinWidget.CALENDAR), WidgetSize.SMALL),
    )

    /** Puts the starter widgets at the top of the first page, once, unless Home's widgets are already there. */
    fun addStarter(layout: HomeLayout, grid: GridSize, dockCapacity: Int): HomeLayout {
        if (layout.allItems().any { it is WidgetItem && kindOf(it.provider) != null }) return layout
        val base = nextId(layout)
        val add = starter().mapIndexed { i, w -> w.copy(widgetId = base - i) }
        val pages = layout.pages.toMutableList().ifEmpty { mutableListOf(emptyList()) }
        pages[0] = add + pages[0]
        return LayoutOps.normalize(layout.copy(pages = pages), grid, dockCapacity)
    }
}

val WidgetItem.builtin: BuiltinWidget? get() = BuiltinWidgets.kindOf(provider)
