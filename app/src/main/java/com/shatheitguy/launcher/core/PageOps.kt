package com.shatheitguy.launcher.core

/** Edit Pages: reorder Home Screen pages, or remove one (its apps stay in the App Library). */
object PageOps {
    fun move(layout: HomeLayout, from: Int, to: Int): HomeLayout {
        if (from !in layout.pages.indices || to !in layout.pages.indices || from == to) return layout
        val pages = layout.pages.toMutableList()
        val p = pages.removeAt(from)
        pages.add(to, p)
        return layout.copy(pages = pages)
    }

    /** A page with widgets on it can't be removed here; move or remove the widgets first. */
    fun canRemove(layout: HomeLayout, page: Int): Boolean =
        page in layout.pages.indices && layout.pages[page].none { it is WidgetItem }

    /** Adds an empty page at [at] (the end by default); it stays until removed, even with nothing on it. */
    fun add(layout: HomeLayout, at: Int = layout.pages.size, id: String = "page-" + System.nanoTime().toString(36)): HomeLayout {
        val pages = layout.pages.toMutableList()
        pages.add(at.coerceIn(0, pages.size), listOf(GapItem(id)))
        return layout.copy(pages = pages)
    }

    fun remove(layout: HomeLayout, page: Int): HomeLayout {
        if (!canRemove(layout, page)) return layout
        val pages = layout.pages.toMutableList().apply { removeAt(page) }
        return layout.copy(pages = pages.ifEmpty { listOf(emptyList()) })
    }
}
