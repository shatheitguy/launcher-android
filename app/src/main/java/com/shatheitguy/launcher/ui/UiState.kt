package com.shatheitguy.launcher.ui

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import com.shatheitguy.launcher.core.AppItem
import com.shatheitguy.launcher.core.FolderItem
import com.shatheitguy.launcher.core.GridPacker
import com.shatheitguy.launcher.core.GridSize
import com.shatheitguy.launcher.core.HomeItem
import com.shatheitguy.launcher.core.HomeLayout
import com.shatheitguy.launcher.core.LayoutOps
import com.shatheitguy.launcher.core.Location
import com.shatheitguy.launcher.core.WidgetItem
import com.shatheitguy.launcher.core.GapItem
import kotlin.math.floor

/** Where things are on screen, in root pixels, so a drag can be hit-tested without asking the views. */
data class HomeGeometry(
    val grid: GridSize,
    val gridLeft: Float,
    val gridTop: Float,
    val cellW: Float,
    val cellH: Float,
    val iconPx: Float,
    /** Distance from a cell's top to its icon's centre. */
    val iconCenterInCell: Float,
    val dockRect: Rect,
    val dockSlotW: Float,
    val dockCapacity: Int,
    val screenW: Float,
    val edgePx: Float,
) {
    fun dockStartX(count: Int): Float = dockRect.center.x - count * dockSlotW / 2f
}

data class FolderGeometry(
    val folderId: String,
    val panel: Rect,
    val gridLeft: Float,
    val gridTop: Float,
    val cellW: Float,
    val cellH: Float,
    val cols: Int,
    val perPage: Int,
    val page: Int,
)

sealed interface DropTarget {
    data class Insert(val at: Location) : DropTarget
    data class Merge(val targetId: String) : DropTarget
}

enum class MenuSource { HOME, DOCK, FOLDER, LIBRARY }

data class MenuState(val item: HomeItem, val bounds: Rect, val source: MenuSource)

sealed interface AlertState {
    data class RemoveApp(val item: AppItem, val inFolder: Boolean, val onHome: Boolean) : AlertState
    data object ResetLayout : AlertState
    data object ArrangeByCategory : AlertState
}

class DragSession(
    val item: HomeItem,
    val fromLibrary: Boolean,
    val ghostSize: Size,
    val touchOffset: Offset,
    val ghostBitmap: ImageBitmap?,
    initialPointer: Offset,
    initialTarget: DropTarget?,
) {
    var pointer by mutableStateOf(initialPointer)
    var target by mutableStateOf(initialTarget)
    var lastInsert: DropTarget.Insert? = initialTarget as? DropTarget.Insert
    internal var pending: DropTarget? = null
    internal var pendingSince = 0L
    internal var edgeSince = 0L
    internal var edgeSide = 0
    internal var edgeFlips = 0
    /** Where the icon came to rest, and since when: icons only make room once it holds still. */
    internal var stillAt = initialPointer
    internal var stillSince = 0L
    val ghostTopLeft: Offset get() = pointer - touchOffset
    /** The centre of the icon under the finger: drops go where the icon is, not the fingertip. */
    val ghostCenter: Offset get() = ghostTopLeft + Offset(ghostSize.width / 2f, ghostSize.height / 2f)
}

/**
 * The item you just let go of, flying from under your finger into its new spot. The spot reports
 * where it is ([target]); until then, and while it flies, the real item stays hidden.
 */
class Landing(
    val item: HomeItem,
    val from: Offset,
    val size: Size,
    val bitmap: ImageBitmap?,
    val merge: Boolean,
) {
    var target by mutableStateOf<Rect?>(null)
}

data class PageRequest(val page: Int, val nonce: Int, val animate: Boolean = true)

/** Everything on screen that isn't the saved layout: overlays, edit mode, the drag in progress. */
@Stable
class UiState(val vm: LauncherViewModel) {
    /** The item settling into place after a drop, if any. */
    var landing by mutableStateOf<Landing?>(null)

    /** Bumped each time you come back to Home from an app, to play the zoom-in. */
    var returnCount by mutableStateOf(0)
    /** True for a moment while an app is opening, to push the Home Screen back. */
    var launching by mutableStateOf(false)

    var jiggle by mutableStateOf(false)
    var openFolderId by mutableStateOf<String?>(null)
    var folderOrigin by mutableStateOf<Rect?>(null)
    var renamingFolder by mutableStateOf(false)
    var libraryGroup by mutableStateOf<String?>(null)
    var librarySearch by mutableStateOf(false)
    var searchOpen by mutableStateOf(false)
    var switcherOpen by mutableStateOf(false)
    /**
     * Recent apps taken over from a swipe: the swipe's card already showed Home blurred and
     * dimmed, so the real blur is there at once rather than fading in from a sharp Home (a flash).
     */
    var blurAtOnce by mutableStateOf(false)
    /**
     * Recent apps' own blurred picture of Home covers the whole screen: Home underneath can't be
     * seen, so it isn't drawn (or blurred) at all, which keeps the phone smooth.
     */
    var homeCovered by mutableStateOf(false)
    /** Bumped every time Home comes back to the front, so screens can re-check permissions. */
    var resumeCount by mutableIntStateOf(0)
    var menu by mutableStateOf<MenuState?>(null)
    var alert by mutableStateOf<AlertState?>(null)
    var widgetPicker by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    /** Which settings page is showing (see [SettingsPage]). */
    var settingsPage by mutableStateOf(SettingsPage.MAIN)
    /** The menu under the + button in edit mode. */
    var editMenu by mutableStateOf(false)
    var editPages by mutableStateOf(false)
    /** "Lock Home Screen Layout": no edit mode, no dragging. */
    var locked by mutableStateOf(false)
    var drag by mutableStateOf<DragSession?>(null)
        private set

    var geometry: HomeGeometry? = null
    var folderGeometry: FolderGeometry? = null
    var currentPage by mutableIntStateOf(0)
    var pageRequest by mutableStateOf<PageRequest?>(null)
        private set
    private var nonce = 0
    /** Pointer id of the press an item is handling, so the page behind it ignores that press. */
    var itemPointer: Long = -1

    /** The Today View (widgets, left of the first page) is open. */
    var todayOpen by mutableStateOf(false)
    /** The Today View is being edited (touch and hold): widgets jiggle, with minus and plus. */
    var todayEditing by mutableStateOf(false)
    /** How dark the App Library's backing is; drawn full screen by the Home Screen. */
    var libraryScrim by androidx.compose.runtime.mutableFloatStateOf(0.42f)
    /** The Today View is on screen at all, even part way through a swipe. */
    var todayPeek by mutableStateOf(false)

    val anyOverlay: Boolean
        get() = openFolderId != null || libraryGroup != null || searchOpen || switcherOpen || menu != null ||
            alert != null || widgetPicker || settingsOpen || editPages || editMenu || todayOpen

    /** Wallpaper/home blur: on whenever something sits on top of the Home Screen. */
    val blurHome: Boolean by derivedStateOf {
        openFolderId != null || libraryGroup != null || searchOpen || switcherOpen || menu != null || widgetPicker || settingsOpen || editPages || todayOpen
    }

    /** Package Recent apps was opened from (its picture zooms into its card), or null. */
    var switcherFrom by mutableStateOf<String?>(null)
    /** The size the app's picture had already shrunk to under the finger (1 = full screen). */
    var switcherFromScale = 1f

    /** The App Library page is showing: the wallpaper blurs behind it, as on iOS. */
    var onLibrary by mutableStateOf(false)

    /** Android blurs the wallpaper behind Home's window (some phones, or battery saver, turn it off). */
    var blurAvailable by mutableStateOf(false)

    /** The Home Screen pager is moving (swiped or flipped during a drag). */
    var pageScrolling by mutableStateOf(false)

    fun requestPage(page: Int, animate: Boolean = true) {
        pageRequest = PageRequest(page, ++nonce, animate)
    }

    /** The layout as it should look right now: with the dragged item previewed at its drop spot. */
    val previewLayout: HomeLayout? by derivedStateOf {
        val l = vm.layout ?: return@derivedStateOf null
        val s = drag ?: return@derivedStateOf l
        val spec = vm.spec ?: return@derivedStateOf l
        val shown = when (val t = s.target) {
            is DropTarget.Insert -> t
            is DropTarget.Merge -> s.lastInsert
            null -> null
        } ?: return@derivedStateOf if (s.fromLibrary) l else LayoutOps.normalize(LayoutOps.detach(l, s.item), spec.grid, spec.dockCapacity, dropEmptyPages = false)
        val base = LayoutOps.detach(l, s.item)
        LayoutOps.insert(base, s.item, shown.at, spec.dockCapacity, spec.grid)
            ?.let { LayoutOps.normalize(it, spec.grid, spec.dockCapacity, dropEmptyPages = false) }
            ?: l
    }

    // ---- overlays ----

    /** Closes the top-most thing. Returns false when there was nothing to close. */
    fun back(): Boolean {
        when {
            drag != null -> cancelDrag()
            alert != null -> alert = null
            menu != null -> menu = null
            editMenu -> editMenu = false
            settingsOpen -> if (settingsPage != SettingsPage.MAIN) settingsPage = SettingsPage.MAIN else settingsOpen = false
            editPages -> editPages = false
            widgetPicker -> widgetPicker = false
            renamingFolder -> renamingFolder = false
            openFolderId != null -> closeFolder()
            libraryGroup != null -> libraryGroup = null
            searchOpen -> searchOpen = false
            todayOpen -> todayOpen = false
            switcherOpen -> switcherOpen = false
            librarySearch -> librarySearch = false
            jiggle -> jiggle = false
            else -> return false
        }
        return true
    }

    /** Home pressed. On the Home Screen already: close everything, or go to the first page. */
    fun home(alreadyOnHome: Boolean) {
        val hadSomething = anyOverlay || jiggle || librarySearch || drag != null
        cancelDrag()
        alert = null; menu = null; settingsOpen = false; widgetPicker = false; editPages = false; editMenu = false
        renamingFolder = false; openFolderId = null; libraryGroup = null; searchOpen = false; switcherOpen = false
        librarySearch = false; jiggle = false; todayOpen = false
        if (alreadyOnHome && !hadSomething) requestPage(0)
        else if (!alreadyOnHome && currentPage != 0 && vm.layout?.let { currentPage >= it.pages.size } == true) {
            requestPage(0, animate = false)
        }
    }

    fun openFolder(folder: FolderItem, origin: Rect?) {
        folderOrigin = origin
        renamingFolder = false
        openFolderId = folder.folderId
    }

    fun closeFolder() {
        openFolderId = null
        renamingFolder = false
        folderGeometry = null
    }

    // ---- drag and drop ----

    fun startDrag(item: HomeItem, pointer: Offset, itemBounds: Rect, fromLibrary: Boolean, ghost: ImageBitmap? = null) {
        if (locked) return
        val l = vm.layout ?: return
        menu = null
        jiggle = true
        val located = if (fromLibrary) null else LayoutOps.locate(l, item.id)
        // On a page, the starting spot is the item's own cell, so letting go without moving puts it back.
        val origin = (located as? Location.Page)?.let { at ->
            val grid = vm.spec?.grid ?: return@let null
            GridPacker.pack(l.pages[at.page], grid).placed.firstOrNull { it.item.id == item.id }
                ?.let { Location.Cell(at.page, it.col, it.row) }
        } ?: located
        drag = DragSession(
            item = item,
            fromLibrary = fromLibrary || origin == null,
            ghostSize = itemBounds.size,
            touchOffset = pointer - itemBounds.topLeft,
            ghostBitmap = ghost,
            initialPointer = pointer,
            initialTarget = origin?.let { DropTarget.Insert(it) },
        )
        if (fromLibrary) {
            libraryGroup = null
            librarySearch = false
            searchOpen = false
            requestPage((l.pages.size - 1).coerceAtLeast(0))
        }
    }

    fun moveDrag(pointer: Offset) {
        val s = drag ?: return
        s.pointer = pointer
        tick()
    }

    /** Runs on every move and on a timer while dragging: settles the drop target and flips pages at the edges. */
    fun tick() {
        val s = drag ?: return
        val now = SystemClock.uptimeMillis()
        // While a page slides past, cell positions don't match the screen: leave icons where they
        // are until it settles, then give the finger a moment before anything moves.
        if (pageScrolling) { s.pending = null; s.pendingSince = now; s.edgeSince = now; return }
        // Gliding across icons on the way somewhere mustn't shuffle them: only once the icon has
        // (nearly) stopped does anything make room, as on iOS.
        val g0 = geometry
        val stillRadius = (g0?.iconPx ?: 120f) * 0.18f
        if ((s.pointer - s.stillAt).getDistance() > stillRadius) { s.stillAt = s.pointer; s.stillSince = now }
        val desired = computeTarget(s)
        if (desired == s.target) {
            s.pending = null
        } else if (desired != s.pending) {
            s.pending = desired
            s.pendingSince = now
        } else {
            val wait = when (desired) {
                is DropTarget.Merge -> 240L
                is DropTarget.Insert -> if (desired.at is Location.Folder) 120L else 220L
                null -> 150L
            }
            val settled = desired !is DropTarget.Insert || desired.at !is Location.Cell || now - s.stillSince >= 140L
            if (now - s.pendingSince >= wait && settled) {
                s.target = desired
                if (desired is DropTarget.Insert) s.lastInsert = desired
                s.pending = null
            }
        }

        // Hold at a screen edge to move to the next or previous page.
        val g = geometry ?: return
        if (openFolderId != null) return
        // Like iOS, the page turns when the icon is pushed against the screen's edge, not merely
        // over the first or last column (dropping it there must not flip the page). The icon's
        // centre or the finger, whichever is nearer the edge, has to reach the narrow edge band.
        val iconX = s.ghostTopLeft.x + s.ghostSize.width / 2f
        val side = when {
            minOf(s.pointer.x, iconX) < g.edgePx -> -1
            maxOf(s.pointer.x, iconX) > g.screenW - g.edgePx -> 1
            else -> 0
        }
        if (side == 0 || s.pointer.y > g.dockRect.top) { s.edgeSide = 0; return }
        if (side != s.edgeSide) { s.edgeSide = side; s.edgeSince = now; s.edgeFlips = 0; return }
        // First flip comes quickly; holding on keeps flipping, more slowly, so it doesn't overshoot.
        if (now - s.edgeSince > if (s.edgeFlips == 0) 420 else 800) {
            s.edgeFlips++
            val pages = previewLayout?.pages?.size ?: 1
            val next = (currentPage + side).coerceIn(0, pages) // index == pages is the blank page for a new one
            if (next != currentPage) requestPage(next)
            s.edgeSince = now
        }
    }

    private fun computeTarget(s: DragSession): DropTarget? {
        val l = vm.layout ?: return s.target
        val spec = vm.spec ?: return s.target
        val g = geometry ?: return s.target
        val p = s.pointer
        val item = s.item

        // Inside an open folder.
        val fid = openFolderId
        val fg = folderGeometry
        if (fid != null && fg != null && fg.folderId == fid) {
            if (fg.panel.contains(p)) {
                if (item !is AppItem) return s.target
                val folder = l.folder(fid) ?: return s.target
                val count = (folder.apps - item.key).size
                val col = floor((p.x - fg.gridLeft) / fg.cellW).toInt().coerceIn(0, fg.cols - 1)
                val row = floor((p.y - fg.gridTop) / fg.cellH).toInt().coerceAtLeast(0)
                val idx = (fg.page * fg.perPage + row * fg.cols + col).coerceIn(0, count)
                return DropTarget.Insert(Location.Folder(fid, idx))
            }
            // Dragged out of the folder: close it and carry on over the Home Screen.
            closeFolder()
        }

        val preview = previewLayout ?: l
        val base = LayoutOps.detach(l, item)

        // Over the dock.
        if (p.y >= g.dockRect.top - g.cellH * 0.1f) {
            if (item is WidgetItem) return null
            val baseCount = base.dock.size
            if (baseCount >= spec.dockCapacity) {
                // Full dock: only merging into a folder or app there is possible.
                return mergeTargetInDock(preview, g, p, item) ?: s.lastInsert
            }
            mergeTargetInDock(preview, g, p, item)?.let { return it }
            val start = g.dockStartX(baseCount + 1)
            val idx = floor((p.x - start) / g.dockSlotW).toInt().coerceIn(0, baseCount)
            return DropTarget.Insert(Location.Dock(idx))
        }

        // Over a page.
        val page = currentPage
        if (page > base.pages.size) return s.target
        if (page == base.pages.size || page >= preview.pages.size) return DropTarget.Insert(Location.Page(page, 0))
        val probe = if (item is WidgetItem) {
            s.ghostTopLeft + Offset(g.cellW / 2f, g.cellH / 2f)
        } else s.ghostCenter
        val col = floor((probe.x - g.gridLeft) / g.cellW).toInt().coerceIn(0, g.grid.cols - 1)
        val row = floor((probe.y - g.gridTop) / g.cellH).toInt().coerceIn(0, g.grid.rows - 1)
        val previewPage = preview.pages[page]
        val placed = GridPacker.pack(previewPage, g.grid).placed
        val hit = placed.firstOrNull { col in it.col until it.col + it.cols && row in it.row until it.row + it.rows }
        if (hit != null && hit.item !is GapItem) {
            // Over its own spot. A widget covers several cells, so a short move (one or two cells)
            // still lands on itself: that's a new spot for it, not "stay put".
            if (hit.item.id == item.id && item !is WidgetItem) return s.target
            if (item is AppItem && hit.item !is WidgetItem) {
                val cx = g.gridLeft + (hit.col + 0.5f) * g.cellW
                val cy = g.gridTop + hit.row * g.cellH + g.iconCenterInCell
                val d = (probe - Offset(cx, cy)).getDistance()
                // Over most of the icon makes a folder; once it's lit up, it stays lit until
                // the icon is clearly pulled away, so a wobbly finger doesn't lose it.
                val already = (s.target as? DropTarget.Merge)?.targetId == hit.item.id ||
                    (s.pending as? DropTarget.Merge)?.targetId == hit.item.id
                if (d < g.iconPx * (if (already) 0.75f else 0.5f)) return DropTarget.Merge(hit.item.id)
                // Closing in on an icon (to make a folder): don't push it out of the way.
                if (d < g.iconPx * 0.62f) return s.target
            }
        }
        // Near a cell's edge, keep the spot already chosen instead of flicking between two cells.
        (s.target as? DropTarget.Insert)?.let { t ->
            val at = t.at as? Location.Cell ?: return@let
            if (at.page != page) return@let
            val margin = 0.22f
            val l0 = g.gridLeft + (at.col - margin) * g.cellW
            val r0 = g.gridLeft + (at.col + 1 + margin) * g.cellW
            val t0 = g.gridTop + (at.row - margin) * g.cellH
            val b0 = g.gridTop + (at.row + 1 + margin) * g.cellH
            if (probe.x in l0..r0 && probe.y in t0..b0) return s.target
        }
        // Exactly the cell under the finger: icons stay where you put them.
        return DropTarget.Insert(Location.Cell(page, col, row))
    }

    private fun mergeTargetInDock(preview: HomeLayout, g: HomeGeometry, p: Offset, item: HomeItem): DropTarget? {
        if (item !is AppItem) return null
        val n = preview.dock.size
        val start = g.dockStartX(n)
        val idx = floor((p.x - start) / g.dockSlotW).toInt()
        val other = preview.dock.getOrNull(idx) ?: return null
        if (other.id == item.id) return null
        val cx = start + (idx + 0.5f) * g.dockSlotW
        val cy = g.dockRect.center.y
        return if ((p - Offset(cx, cy)).getDistance() < g.iconPx * 0.5f) DropTarget.Merge(other.id) else null
    }

    fun drop() {
        val s = drag ?: return
        // A target still waiting out its delay counts if the finger has rested on it at all.
        // A folder about to be made counts once the icon has rested over it briefly.
        val now = SystemClock.uptimeMillis()
        val target = s.pending?.takeIf { it !is DropTarget.Merge || now - s.pendingSince >= 120L } ?: s.target
        landing = Landing(s.item, s.ghostTopLeft, s.ghostSize, s.ghostBitmap, merge = target is DropTarget.Merge)
        drag = null
        when (target) {
            is DropTarget.Insert -> vm.move(s.item, target.at)
            is DropTarget.Merge -> vm.merge(s.item, target.targetId)
            null -> Unit
        }
    }

    fun cancelDrag() { drag = null }
}
