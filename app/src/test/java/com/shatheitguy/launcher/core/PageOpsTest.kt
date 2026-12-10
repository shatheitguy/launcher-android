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
}
