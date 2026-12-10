package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentOrderTest {
    @Test fun newestFirstAndEachAppOnce() {
        val ev = listOf("maps" to 1L, "mail" to 2L, "maps" to 5L, "chat" to 3L)
        assertEquals(listOf("maps", "chat", "mail"), RecentOrder.of(ev, emptySet(), 10))
    }

    @Test fun skipsExcludedPackagesAndCaps() {
        val ev = listOf("home" to 9L, "a" to 1L, "b" to 2L, "c" to 3L)
        assertEquals(listOf("c", "b"), RecentOrder.of(ev, setOf("home"), 2))
    }

    @Test fun emptyWhenNoEvents() {
        assertEquals(emptyList<String>(), RecentOrder.of(emptyList(), emptySet(), 5))
    }
}
