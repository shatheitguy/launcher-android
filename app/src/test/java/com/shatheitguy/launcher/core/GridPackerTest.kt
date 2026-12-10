package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridPackerTest {
    private val grid = GridSize(4, 6)
    private fun apps(n: Int, prefix: String = "p") = (0 until n).map { AppItem("$prefix$it/A#0") }

    @Test fun appsFillRowMajor() {
        val r = GridPacker.pack(apps(6), grid)
        assertEquals(listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 0 to 1, 1 to 1), r.placed.map { it.col to it.row })
        assertTrue(r.overflow.isEmpty())
    }

    @Test fun overflowBeyondCapacity() {
        val r = GridPacker.pack(apps(26), grid)
        assertEquals(24, r.placed.size)
        assertEquals(2, r.overflow.size)
    }

    @Test fun iconsFillGapBesideSmallWidget() {
        val w = WidgetItem(1, "x/y", WidgetSize.SMALL)
        val r = GridPacker.pack(listOf(w) + apps(3), grid)
        assertEquals(0 to 0, r.placed[0].col to r.placed[0].row)
        // the next icons go to the right of the 2x2 widget, then wrap beside it on row 1
        assertEquals(listOf(2 to 0, 3 to 0, 2 to 1), r.placed.drop(1).map { it.col to it.row })
    }

    @Test fun mediumWidgetDropsBelowIcon() {
        val w = WidgetItem(1, "x/y", WidgetSize.MEDIUM)
        val r = GridPacker.pack(apps(1) + w + apps(1, "q"), grid)
        assertEquals(0 to 1, r.placed[1].col to r.placed[1].row)
        assertEquals(1 to 0, r.placed[2].col to r.placed[2].row) // fills the hole on row 0
    }

    @Test fun tooWideWidgetOverflows() {
        val r = GridPacker.pack(listOf(WidgetItem(1, "x", WidgetSize.LARGE)), GridSize(3, 6))
        assertEquals(1, r.overflow.size)
    }

    @Test fun freeCellsCountsWidgetArea() {
        assertEquals(24 - 8 - 2, GridPacker.freeCells(listOf(WidgetItem(1, "x", WidgetSize.MEDIUM)) + apps(2), grid))
    }

    @Test fun insertIndexOnOccupiedAndEmptyCells() {
        val items = apps(5)
        assertEquals(2, GridPacker.insertIndexForCell(items, grid, 2, 0))
        assertEquals(4, GridPacker.insertIndexForCell(items, grid, 0, 1))
        assertEquals(5, GridPacker.insertIndexForCell(items, grid, 3, 3))
    }
}
