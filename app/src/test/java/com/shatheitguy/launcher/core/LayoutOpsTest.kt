package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutOpsTest {
    private val grid = GridSize(4, 6)
    private val dockCap = 4
    private fun k(n: String) = "pkg.$n/Main#0"
    private fun app(n: String) = AppItem(k(n))
    /** App keys in order, with "_" for an empty cell left on purpose. */
    private fun keysOf(page: List<HomeItem>) = page.map { if (it is GapItem) "_" else (it as AppItem).key }

    @Test fun movingLeavesAHoleAndLandsInTheExactCell() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"), app("c"))))
        // Drop "a" on the empty cell at column 2 of row 1: b and c stay put.
        val out = LayoutOps.move(l, app("a"), Location.Cell(0, 2, 1), grid, dockCap)
        assertEquals(listOf("_", k("b"), k("c"), "_", "_", "_", k("a")), keysOf(out.pages[0]))
        val placed = GridPacker.pack(out.pages[0], grid).placed.first { it.item == app("a") }
        assertEquals(2 to 1, placed.col to placed.row)
    }

    @Test fun droppingOnAnIconPushesOnlyUpToTheNextHole() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"), GapItem("g"), app("c"), app("x"))))
        val out = LayoutOps.move(l, app("x"), Location.Cell(0, 0, 0), grid, dockCap)
        // x takes a's cell; a and b shift into the hole; c doesn't move.
        assertEquals(listOf(k("x"), k("a"), k("b"), k("c")), keysOf(out.pages[0]))
    }

    @Test fun droppingOnAHoleFillsIt() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), GapItem("g"), app("b"), app("c"))))
        val out = LayoutOps.move(l, app("c"), Location.Cell(0, 1, 0), grid, dockCap)
        assertEquals(listOf(k("a"), k("c"), k("b")), keysOf(out.pages[0]))
    }

    @Test fun trailingHolesAndHoleOnlyPagesGo() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), GapItem("1"), GapItem("2")), listOf(GapItem("3"))))
        val out = LayoutOps.normalize(l, grid, dockCap)
        assertEquals(listOf(listOf(k("a"))), out.pages.map(::keysOf))
    }

    @Test fun moveToDockAndBack() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"))))
        val docked = LayoutOps.move(l, app("a"), Location.Dock(0), grid, dockCap)
        assertEquals(listOf(app("a")), docked.dock)
        assertEquals(listOf("_", k("b")), keysOf(docked.pages[0]))
        val back = LayoutOps.move(docked, app("a"), Location.Cell(0, 0, 0), grid, dockCap)
        assertTrue(back.dock.isEmpty())
        assertEquals(listOf(k("a"), k("b")), keysOf(back.pages[0]))
    }

    @Test fun fullDockRefusesDrop() {
        val l = HomeLayout(pages = listOf(listOf(app("x"))), dock = listOf(app("a"), app("b"), app("c"), app("d")))
        val out = LayoutOps.move(l, app("x"), Location.Dock(1), grid, dockCap)
        assertSame(l, out)
    }

    @Test fun widgetNotAllowedInDock() {
        val w = WidgetItem(7, "p/w", WidgetSize.SMALL)
        assertNull(LayoutOps.insert(HomeLayout(), w, Location.Dock(0), dockCap))
    }

    @Test fun fullPageOverflowsToNextPage() {
        val full = (0 until 24).map { app("p$it") }
        val l = HomeLayout(pages = listOf(full, listOf(app("q"))))
        val out = LayoutOps.move(l, app("q"), Location.Page(0, 0), grid, dockCap)
        assertEquals(24, out.pages[0].size)
        assertEquals(k("q"), (out.pages[0][0] as AppItem).key)
        assertEquals(listOf(k("p23")), keysOf(out.pages[1]))
    }

    @Test fun movingLastItemOffPageDropsEmptyPage() {
        val l = HomeLayout(pages = listOf(listOf(app("a")), listOf(app("b"))))
        val out = LayoutOps.move(l, app("b"), Location.Page(0, 1), grid, dockCap)
        assertEquals(1, out.pages.size)
    }

    @Test fun dropOnNewPageCreatesIt() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"))))
        val out = LayoutOps.move(l, app("b"), Location.Page(1, 0), grid, dockCap)
        assertEquals(2, out.pages.size)
        assertEquals(listOf(k("b")), keysOf(out.pages[1]))
    }

    @Test fun mergeTwoAppsMakesFolderInTargetSpot() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"), app("c"))))
        val out = LayoutOps.merge(l, app("c"), app("a").id, "f1", "Social", grid, dockCap)
        val folder = out.pages[0][0] as FolderItem
        assertEquals(listOf(k("a"), k("c")), folder.apps)
        assertEquals("Social", folder.name)
        assertEquals(2, out.pages[0].size)
    }

    @Test fun mergeIntoExistingFolderAppends() {
        val f = FolderItem("f1", "F", listOf(k("a"), k("b")))
        val l = HomeLayout(pages = listOf(listOf(f, app("c"))))
        val out = LayoutOps.merge(l, app("c"), f.id, "unused", "x", grid, dockCap)
        assertEquals(listOf(k("a"), k("b"), k("c")), (out.pages[0][0] as FolderItem).apps)
    }

    @Test fun folderCannotGoInFolder() {
        val f1 = FolderItem("f1", "F", listOf(k("a")))
        val l = HomeLayout(pages = listOf(listOf(f1, app("c"))))
        assertSame(l, LayoutOps.merge(l, f1, app("c").id, "f2", "x", grid, dockCap))
    }

    @Test fun dragOutOfFolderToPage() {
        val f = FolderItem("f1", "F", listOf(k("a"), k("b")))
        val l = HomeLayout(pages = listOf(listOf(f)))
        val out = LayoutOps.move(l, app("b"), Location.Page(0, 1), grid, dockCap)
        assertEquals(listOf(k("a")), (out.pages[0][0] as FolderItem).apps)
        assertEquals(k("b"), (out.pages[0][1] as AppItem).key)
    }

    @Test fun lastAppLeavingFolderRemovesFolder() {
        val f = FolderItem("f1", "F", listOf(k("a")))
        val l = HomeLayout(pages = listOf(listOf(f)))
        val out = LayoutOps.move(l, app("a"), Location.Page(0, 0), grid, dockCap)
        assertEquals(listOf(app("a")), out.pages[0])
    }

    @Test fun reorderInsideFolder() {
        val f = FolderItem("f1", "F", listOf(k("a"), k("b"), k("c")))
        val l = HomeLayout(pages = listOf(listOf(f)))
        val out = LayoutOps.move(l, app("c"), Location.Folder("f1", 0), grid, dockCap)
        assertEquals(listOf(k("c"), k("a"), k("b")), (out.pages[0][0] as FolderItem).apps)
    }

    @Test fun normalizeRemovesDuplicatesPreferringDock() {
        val l = HomeLayout(pages = listOf(listOf(app("a"), app("b"), FolderItem("f", "F", listOf(k("b"), k("c"))))), dock = listOf(app("a")))
        val out = LayoutOps.normalize(l, grid, dockCap)
        assertEquals(listOf(app("a")), out.dock)
        assertEquals(app("b"), out.pages[0][0])
        assertEquals(listOf(k("c")), (out.pages[0][1] as FolderItem).apps)
    }

    @Test fun normalizeShrinksWidgetThatCannotFit() {
        val l = HomeLayout(pages = listOf(listOf(WidgetItem(1, "x", WidgetSize.LARGE))))
        val out = LayoutOps.normalize(l, GridSize(3, 6), dockCap)
        assertEquals(WidgetSize.SMALL, (out.pages[0][0] as WidgetItem).size)
    }

    @Test fun normalizeKeepsEmptyPagesWhenAsked() {
        val l = HomeLayout(pages = listOf(listOf(app("a")), emptyList(), listOf(app("b"))))
        assertEquals(3, LayoutOps.normalize(l, grid, dockCap, dropEmptyPages = false).pages.size)
        assertEquals(2, LayoutOps.normalize(l, grid, dockCap).pages.size)
    }

    @Test fun removeAppUninstalledEverywhere() {
        val l = HomeLayout(
            pages = listOf(listOf(app("a"), FolderItem("f", "F", listOf(k("a"), k("b"))))),
            dock = listOf(app("c")), known = setOf(k("a"), k("b"), k("c")),
        )
        val out = LayoutOps.removeApp(l, k("a"))
        assertFalse(k("a") in out.placedApps())
        assertFalse(k("a") in out.known)
    }

    @Test fun removeItemKeepsKnownSoItIsNotReAdded() {
        val l = LayoutOps.normalize(HomeLayout(pages = listOf(listOf(app("a"), app("b")))), grid, dockCap)
        val removed = LayoutOps.removeItem(l, app("a").id, grid, dockCap)
        val reconciled = LayoutOps.reconcile(removed, listOf(k("a"), k("b")), addNewApps = true, grid = grid, dockCapacity = dockCap)
        assertFalse(k("a") in reconciled.placedApps())
    }

    @Test fun reconcileAddsNewAppsAndDropsMissing() {
        val l = LayoutOps.normalize(HomeLayout(pages = listOf(listOf(app("a"), app("b")))), grid, dockCap)
        val out = LayoutOps.reconcile(l, listOf(k("a"), k("n")), addNewApps = true, grid = grid, dockCapacity = dockCap)
        assertEquals(listOf(k("a"), k("n")), keysOf(out.pages[0]))
        assertTrue(k("n") in out.known)
    }

    @Test fun reconcileLibraryOnlyRemembersButDoesNotPlace() {
        val l = LayoutOps.normalize(HomeLayout(pages = listOf(listOf(app("a")))), grid, dockCap)
        val out = LayoutOps.reconcile(l, listOf(k("a"), k("n")), addNewApps = false, grid = grid, dockCapacity = dockCap)
        assertEquals(listOf(k("a")), keysOf(out.pages[0]))
        assertTrue(k("n") in out.known)
    }

    @Test fun reconcileKeepsSpotWhenActivityRenamed() {
        val l = LayoutOps.normalize(HomeLayout(pages = listOf(listOf(app("a"), app("b")))), grid, dockCap)
        val renamed = "pkg.a/NewMain#0"
        val out = LayoutOps.reconcile(l, listOf(renamed, k("b")), addNewApps = true, grid = grid, dockCapacity = dockCap)
        assertEquals(listOf(renamed, k("b")), keysOf(out.pages[0]))
    }

    @Test fun reconcileWithEmptyListLeavesLayoutAlone() {
        val l = HomeLayout(pages = listOf(listOf(app("a"))))
        assertSame(l, LayoutOps.reconcile(l, emptyList(), true, grid, dockCap))
    }

    @Test fun addAppGoesToFirstPageWithRoom() {
        val full = (0 until 24).map { app("p$it") }
        val l = LayoutOps.normalize(HomeLayout(pages = listOf(full, listOf(app("x")))), grid, dockCap)
        val out = LayoutOps.addApp(l, k("new"), 0, grid, dockCap)
        assertEquals(listOf(k("x"), k("new")), keysOf(out.pages[1]))
        assertSame(out, LayoutOps.addApp(out, k("new"), 0, grid, dockCap))
    }

    @Test fun addWidgetGoesToTopAndPushesIcons() {
        val l = HomeLayout(pages = listOf((0 until 24).map { app("p$it") }))
        val out = LayoutOps.addWidget(l, WidgetItem(3, "x", WidgetSize.SMALL), 0, grid, dockCap)
        assertTrue(out.pages[0][0] is WidgetItem)
        assertEquals(2, out.pages.size)
        assertEquals(4, out.pages[1].size)
    }

    @Test fun resizeAndRename() {
        val l = HomeLayout(pages = listOf(listOf(WidgetItem(3, "x", WidgetSize.SMALL), FolderItem("f", "Old", listOf(k("a"))))))
        val r = LayoutOps.resizeWidget(l, 3, WidgetSize.MEDIUM, grid, dockCap)
        assertEquals(WidgetSize.MEDIUM, (r.pages[0][0] as WidgetItem).size)
        assertEquals("New", (LayoutOps.renameFolder(r, "f", "New").pages[0][1] as FolderItem).name)
    }

    @Test fun locateFindsFolderChildren() {
        val l = HomeLayout(pages = listOf(listOf(app("x"), FolderItem("f", "F", listOf(k("a"), k("b"))))), dock = listOf(app("d")))
        assertEquals(Location.Page(0, 0), LayoutOps.locate(l, app("x").id))
        assertEquals(Location.Folder("f", 1), LayoutOps.locate(l, app("b").id))
        assertEquals(Location.Dock(0), LayoutOps.locate(l, app("d").id))
        assertNotNull(l.folder("f"))
    }

    @Test fun appKeyParts() {
        val key = AppKeys.of("com.x", "com.x.Main", 10)
        assertEquals("com.x", AppKeys.packageOf(key))
        assertEquals("com.x.Main", AppKeys.classOf(key))
        assertEquals(10L, AppKeys.userOf(key))
    }
}
