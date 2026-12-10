package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconsTest {
    @Test fun genericNamesGetRole() {
        // The dialer package also lists Contacts: each entry gets its own role.
        assertEquals(IconRole.CONTACTS, RoleMatcher.roleFor("Contacts"))
        assertEquals(IconRole.PHONE, RoleMatcher.roleFor("Phone"))
        assertEquals(IconRole.CALENDAR, RoleMatcher.roleFor("Calender"))
        assertEquals(IconRole.WEATHER, RoleMatcher.roleFor("Weather"))
    }

    @Test fun brandedAppsKeepTheirLogo() {
        assertNull(RoleMatcher.roleFor("Brave"))
        assertNull(RoleMatcher.roleFor("YouTube"))
        assertNull(RoleMatcher.roleFor("YT Music"))
        assertNull(RoleMatcher.roleFor("Gmail"))
        assertNull(RoleMatcher.roleFor("Settings Pro Max"))
    }

    @Test fun parseComponents() {
        assertEquals("com.a" to "com.a.Main", AppFilter.parseComponent("ComponentInfo{com.a/com.a.Main}"))
        assertEquals("com.a" to "com.a.Main", AppFilter.parseComponent("ComponentInfo{com.a/.Main}"))
        assertNull(AppFilter.parseComponent("ComponentInfo{}"))
        assertNull(AppFilter.parseComponent("ComponentInfo{com.a/}"))
        assertNull(AppFilter.parseComponent(":LAUNCHER_ACTION_APP_DRAWER"))
    }

    @Test fun indexLookup() {
        val idx = AppFilter.Index(
            listOf(
                "ComponentInfo{com.a/com.a.Main}" to "a_main",
                "ComponentInfo{com.a/com.a.Other}" to "a_other",
                "ComponentInfo{com.b/.Start}" to "b",
                "junk" to "x",
                "ComponentInfo{com.c/com.c.M}" to "",
            )
        )
        assertEquals("a_other", idx.lookup("com.a", "com.a.Other"))
        assertEquals("a_main", idx.lookup("com.a", "com.a.Renamed"))
        assertEquals("b", idx.lookup("com.b", "com.b.Start"))
        assertNull(idx.lookup("com.c", "com.c.M"))
        assertEquals(3, idx.size)
    }
}
