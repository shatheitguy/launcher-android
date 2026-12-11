package com.shatheitguy.launcher.core

import org.junit.Test

/** Moving a widget anywhere on a page keeps it (and only that page's icons) on the page. */
class WidgetDragTest {
    private val grid = GridSize(4, 6)
    private fun app(n: String) = AppItem("pkg.$n/Main#0")

    @Test fun widgetStaysOnItsPageWhereverItIsAimed() {
        val problems = ArrayList<String>()
        for (size in WidgetSize.entries) for (fill in listOf(4, 10, 16)) {
            val w = WidgetItem(1, "p/w", size)
            val page0 = listOf<HomeItem>(w) + (1..fill).map { app("a$it") }
            val page1 = (1..5).map { app("b$it") }
            val l = HomeLayout(pages = listOf(page0, page1))
            for (row in 0 until grid.rows) for (col in 0 until grid.cols) {
                val base = LayoutOps.detach(l, w)
                val ins = LayoutOps.insert(base, w, Location.Cell(0, col, row), 4, grid) ?: continue
                val out = LayoutOps.normalize(ins, grid, 4, dropEmptyPages = false)
                val pulled = out.pages[0].filterIsInstance<AppItem>().filter { it.key.startsWith("pkg.b") }
                val widgetPage = out.pages.indexOfFirst { p -> p.any { it.id == w.id } }
                if (pulled.isNotEmpty() || widgetPage != 0) problems += ("size=$size fill=$fill cell=($col,$row): widget on page $widgetPage, pulled ${pulled.map { it.key }} pages=${out.pages.map { p -> p.map { (it as? AppItem)?.key?.removePrefix("pkg.")?.removeSuffix("/Main#0") ?: it.id } }}")
            }
        }
        org.junit.Assert.assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
