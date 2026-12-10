package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageOpsTest {
    private val a = listOf<HomeItem>(AppItem("a"))
    private val b = listOf<HomeItem>(AppItem("b"))
    private val w = listOf<HomeItem>(WidgetItem(3, "p", WidgetSize.SMALL))

    @Test fun movesPage() = assertEquals(listOf(b, a), PageOps.move(HomeLayout(listOf(a, b)), 0, 1).pages)
    @Test fun removesPageKeepsKnownApps() {
        val l = HomeLayout(listOf(a, b), known = setOf("a", "b"))
        val r = PageOps.remove(l, 0)
        assertEquals(listOf(b), r.pages)
        assertEquals(setOf("a", "b"), r.known)
    }
    @Test fun lastPageLeavesOneEmpty() = assertEquals(listOf(emptyList<HomeItem>()), PageOps.remove(HomeLayout(listOf(a)), 0).pages)
    @Test fun pageWithWidgetStays() {
        assertFalse(PageOps.canRemove(HomeLayout(listOf(w)), 0))
        assertTrue(PageOps.canRemove(HomeLayout(listOf(a)), 0))
    }

    @Test fun addedEmptyPageSurvivesNormalize() {
        val l = PageOps.add(HomeLayout(listOf(a)), id = "page-x")
        val n = LayoutOps.normalize(l, GridSize(4, 6), 4)
        assertEquals(2, n.pages.size)
        assertEquals(listOf<HomeItem>(GapItem("page-x")), n.pages[1])
    }
    @Test fun markerGoesOnceAppArrives() {
        val l = HomeLayout(listOf(a, listOf(GapItem("page-x"), AppItem("b"))))
        val n = LayoutOps.normalize(l, GridSize(4, 6), 4)
        assertEquals(listOf<HomeItem>(AppItem("b")), n.pages[1])
    }

    @Test fun removingLastWidgetKeepsPage() {
        val l = HomeLayout(listOf(a, w))
        val r = LayoutOps.removeItem(l, w[0].id, GridSize(4, 6), 4)
        assertEquals(2, r.pages.size)
        assertTrue(r.pages[1].all { it is GapItem && it.isPageMarker })
    }
}
