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

    @Test fun closedAppsStayOutUntilUsedAgain() {
        val ev = listOf("a" to 5L, "b" to 9L)
        assertEquals(listOf("b"), RecentOrder.of(ev, emptySet(), 10, dismissed = mapOf("a" to 6L)))
        assertEquals(listOf("a", "b"), RecentOrder.of(ev + ("a" to 10L), emptySet(), 10, dismissed = mapOf("a" to 6L)))
    }

    @Test fun emptyWhenNoEvents() {
        assertEquals(emptyList<String>(), RecentOrder.of(emptyList(), emptySet(), 5))
    }
}
