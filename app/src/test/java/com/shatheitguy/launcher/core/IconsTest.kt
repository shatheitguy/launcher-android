package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconsTest {
    private val defaults = mapOf(
        IconRole.PHONE to "com.google.android.dialer",
        IconRole.BROWSER to "com.brave.browser",
        IconRole.MAIL to "com.google.android.gm",
    )

    @Test fun nameWinsOverPackage() {
        // The dialer package also lists Contacts: each entry gets its own role.
        assertEquals(IconRole.CONTACTS, RoleMatcher.roleFor("com.google.android.dialer", "Contacts", defaults))
        assertEquals(IconRole.PHONE, RoleMatcher.roleFor("com.google.android.dialer", "Phone", defaults))
    }

    @Test fun defaultHandlerGetsRole() {
        assertEquals(IconRole.BROWSER, RoleMatcher.roleFor("com.brave.browser", "Brave", defaults))
        assertEquals(IconRole.MAIL, RoleMatcher.roleFor("com.google.android.gm", "Gmail", defaults))
    }

    @Test fun lookalikeNamesDoNotMatch() {
        assertNull(RoleMatcher.roleFor("com.google.android.apps.youtube.music", "YT Music", defaults))
        assertNull(RoleMatcher.roleFor("com.x", "Settings Pro Max", defaults))
        assertEquals(IconRole.CALENDAR, RoleMatcher.roleFor("com.sha.calender", "Calender", defaults))
        assertEquals(IconRole.WEATHER, RoleMatcher.roleFor("com.sha.weather", "Weather", defaults))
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
