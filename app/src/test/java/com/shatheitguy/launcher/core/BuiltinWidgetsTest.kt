package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinWidgetsTest {
    private val grid = GridSize(4, 6)

    @Test fun providerRoundTrip() {
        BuiltinWidget.entries.forEach { assertEquals(it, BuiltinWidgets.kindOf(BuiltinWidgets.provider(it))) }
        assertNull(BuiltinWidgets.kindOf("com.other/.Widget"))
        assertNull(BuiltinWidgets.kindOf("builtin:nope"))
    }

    @Test fun idsStayNegativeAndUnique() {
        val l = HomeLayout(pages = listOf(listOf(WidgetItem(7, "p/w", WidgetSize.SMALL), WidgetItem(-3, BuiltinWidgets.provider(BuiltinWidget.CLOCK), WidgetSize.SMALL))))
        assertEquals(-4, BuiltinWidgets.nextId(l))
        assertEquals(-1, BuiltinWidgets.nextId(HomeLayout()))
    }

    @Test fun starterGoesOnTopOnce() {
        val l = HomeLayout(pages = listOf(listOf(AppItem("a"), AppItem("b"))), known = setOf("a", "b"))
        val once = BuiltinWidgets.addStarter(l, grid, 4)
        assertEquals(BuiltinWidget.WEATHER, (once.pages[0][0] as WidgetItem).builtin)
        assertEquals(BuiltinWidget.CALENDAR, (once.pages[0][1] as WidgetItem).builtin)
        assertEquals(AppItem("a"), once.pages[0][2])
        assertEquals(once, BuiltinWidgets.addStarter(once, grid, 4))
    }

    @Test fun jsonKeepsBuiltinWidgets() {
        val l = HomeLayout(pages = listOf(BuiltinWidgets.starter() + AppItem("a")), known = setOf("a"))
        val back = LayoutJson.decode(LayoutJson.encode(l))
        assertEquals(l.pages, back!!.pages)
        assertTrue(back.allItems().filterIsInstance<WidgetItem>().all { it.widgetId < 0 })
    }
}
