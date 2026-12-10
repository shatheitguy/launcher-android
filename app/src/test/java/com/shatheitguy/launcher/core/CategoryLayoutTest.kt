package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryLayoutTest {
    private val apps = listOf(
        AppFacts("com.android.dialer/D#0", "Phone"),
        AppFacts("com.cal/C#0", "Calendar"),
        AppFacts("com.whatsapp/W#0", "WhatsApp"),
        AppFacts("org.telegram/T#0", "Telegram"),
        AppFacts("com.instagram/I#0", "Instagram", androidCategory = 4),
        AppFacts("com.game/G#0", "Chess", androidCategory = 0),
        AppFacts("com.netflix/N#0", "Netflix"),
        AppFacts("com.spotify/S#0", "Spotify"),
    )

    @Test fun groupsEverythingElseIntoCategoryFolders() {
        val w = WidgetItem(5, "p/w", WidgetSize.SMALL)
        val l = CategoryLayoutBuilder.build(
            apps, dock = listOf("com.android.dialer/D#0"), standalone = listOf("com.cal/C#0"),
            widgets = listOf(w), grid = GridSize(4, 6), dockCapacity = 4,
        )
        assertEquals(listOf(AppItem("com.android.dialer/D#0")), l.dock)
        val page = l.pages[0]
        assertEquals(w, page[0])
        assertEquals(AppItem("com.cal/C#0"), page[1])
        val social = page[2] as FolderItem
        assertEquals("Social", social.name)
        assertEquals(listOf("com.instagram/I#0", "org.telegram/T#0", "com.whatsapp/W#0"), social.apps)
        val ent = page[3] as FolderItem
        assertEquals("Entertainment", ent.name)
        assertEquals(2, ent.apps.size)
        // A category with one app stays a plain icon.
        assertEquals(AppItem("com.game/G#0"), page[4])
        assertEquals(apps.map { it.key }.toSet(), l.placedApps())
        assertTrue(l.known.containsAll(apps.map { it.key }))
    }

    @Test fun shortFolderNames() {
        assertEquals("Productivity", CategoryLayoutBuilder.folderName(LibraryCategory.PRODUCTIVITY))
        assertEquals("Utilities", CategoryLayoutBuilder.folderName(LibraryCategory.UTILITIES))
    }

    @Test fun missingKeysIgnored() {
        val l = CategoryLayoutBuilder.build(apps, listOf("gone/X#0"), listOf("gone/Y#0"), emptyList(), GridSize(4, 6), 4)
        assertTrue(l.dock.isEmpty())
    }
}
