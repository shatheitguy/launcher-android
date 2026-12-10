package com.shatheitguy.launcher.core

data class Placement(val item: HomeItem, val col: Int, val row: Int) {
    val cols: Int get() = item.cols
    val rows: Int get() = item.rows
}

data class PackResult(val placed: List<Placement>, val overflow: List<HomeItem>)

/**
 * Lays a page's items out in reading order. Each item takes the first free spot where it fits,
 * so single icons fill the gaps left beside a wide widget, like the stock iOS home screen.
 */
object GridPacker {

    fun pack(items: List<HomeItem>, grid: GridSize): PackResult {
        val taken = Array(grid.rows) { BooleanArray(grid.cols) }
        val placed = ArrayList<Placement>(items.size)
        val overflow = ArrayList<HomeItem>()
        for (item in items) {
            val spot = findSpot(taken, grid, item.cols, item.rows)
            if (spot == null) {
                overflow += item
                continue
            }
            val (c, r) = spot
            for (dr in 0 until item.rows) for (dc in 0 until item.cols) taken[r + dr][c + dc] = true
            placed += Placement(item, c, r)
        }
        return PackResult(placed, overflow)
    }

    private fun findSpot(taken: Array<BooleanArray>, grid: GridSize, w: Int, h: Int): Pair<Int, Int>? {
        if (w > grid.cols || h > grid.rows) return null
        for (r in 0..grid.rows - h) {
            for (c in 0..grid.cols - w) {
                if (fits(taken, c, r, w, h)) return c to r
            }
        }
        return null
    }

    private fun fits(taken: Array<BooleanArray>, c: Int, r: Int, w: Int, h: Int): Boolean {
        for (dr in 0 until h) for (dc in 0 until w) if (taken[r + dr][c + dc]) return false
        return true
    }

    /** Cells left over on a page once [items] are packed. */
    fun freeCells(items: List<HomeItem>, grid: GridSize): Int =
        grid.capacity - pack(items, grid).placed.sumOf { it.cols * it.rows }

    /**
     * The list index a drop on cell ([col],[row]) should insert at: before the item covering that
     * cell, or after every item that starts earlier in reading order when the cell is empty.
     */
    fun insertIndexForCell(items: List<HomeItem>, grid: GridSize, col: Int, row: Int): Int {
        val placed = pack(items, grid).placed
        placed.forEachIndexed { i, p ->
            if (col in p.col until p.col + p.cols && row in p.row until p.row + p.rows) {
                return items.indexOf(p.item).takeIf { it >= 0 } ?: i
            }
        }
        val target = row * grid.cols + col
        return placed.count { it.row * grid.cols + it.col < target }
    }
}
