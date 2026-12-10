package com.shatheitguy.launcher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiscLogicTest {

    @Test fun jsonRoundTrip() {
        val l = HomeLayout(
            pages = listOf(
                listOf(AppItem("a/A#0"), WidgetItem(12, "w/W", WidgetSize.MEDIUM)),
                listOf(FolderItem("f1", "Work \"stuff\"", listOf("b/B#0", "c/C#10"))),
            ),
            dock = listOf(AppItem("d/D#0")),
            known = setOf("a/A#0", "b/B#0"),
        )
        assertEquals(l, LayoutJson.decode(LayoutJson.encode(l)))
    }

    @Test fun jsonSkipsBrokenEntries() {
        val text = """{"pages":[[{"t":"app","k":"a/A#0"},{"t":"bogus"},{"t":"folder","id":"x","apps":[]}]],"dock":[]}"""
        val l = LayoutJson.decode(text)!!
        assertEquals(listOf(AppItem("a/A#0")), l.pages[0])
        assertNull(LayoutJson.decode("not json"))
    }

    @Test fun searchRanking() {
        val names = listOf("Google Maps", "Messages", "Mail", "Gmail", "Maps Pro", "Calendar", "Café Finder")
        assertEquals(listOf("Mail", "Maps Pro", "Google Maps", "Gmail", "Messages"), SearchRanker.rank(names, "ma", { it }).take(5))
        assertEquals(listOf("Gmail", "Google Maps"), SearchRanker.rank(names, "gm", { it }).take(2))
        assertEquals(listOf("Café Finder"), SearchRanker.rank(names, "cafe", { it }))
        assertTrue(SearchRanker.rank(names, "zzz", { it }).isEmpty())
        assertTrue(SearchRanker.rank(names, "  ", { it }).isEmpty())
    }

    @Test fun searchTieBreaksByUsage() {
        val names = listOf("Notes", "Notion")
        assertEquals("Notion", SearchRanker.rank(names, "no", { it }, { if (it == "Notion") 3.0 else 1.0 }).first())
    }

    @Test fun sectionLetters() {
        assertEquals('A', SearchRanker.sectionLetter("ápp"))
        assertEquals('#', SearchRanker.sectionLetter("123"))
        assertEquals('#', SearchRanker.sectionLetter(""))
    }

    @Test fun usageDecaysByHalfLife() {
        val e = UsageScore.recordLaunch(null, 0)
        assertEquals(1.0, e.score, 1e-9)
        assertEquals(0.5, UsageScore.decayed(e, UsageScore.HALF_LIFE_MS), 1e-9)
        val again = UsageScore.recordLaunch(e, UsageScore.HALF_LIFE_MS)
        assertEquals(1.5, again.score, 1e-9)
    }

    @Test fun badgeCounting() {
        val n = listOf(
            BadgeCounter.Notif("a", 0, false, false, true),
            BadgeCounter.Notif("a", 3, false, false, true),
            BadgeCounter.Notif("a", 0, true, false, true), // group summary
            BadgeCounter.Notif("b", 0, false, true, true), // ongoing
            BadgeCounter.Notif("c", 0, false, false, false), // channel hides badges
        )
        assertEquals(mapOf("a" to 4), BadgeCounter.count(n))
        assertEquals("99+", BadgeCounter.label(120))
    }

    @Test fun categories() {
        assertEquals(LibraryCategory.GAMES, Categorizer.categorize("com.x", "X", 0))
        assertEquals(LibraryCategory.SOCIAL, Categorizer.categorize("com.whatsapp", "WhatsApp", -1))
        assertEquals(LibraryCategory.UTILITIES, Categorizer.categorize("com.android.settings", "Settings", -1))
        assertEquals(LibraryCategory.OTHER, Categorizer.categorize("com.qq.zz", "Qzx", -1))
        val a = AppFacts("com.whatsapp/M#0", "WhatsApp")
        val b = AppFacts("org.telegram/M#0", "Telegram")
        assertEquals("Social", Categorizer.folderName(a, b))
        assertEquals("Folder", Categorizer.folderName(a, AppFacts("com.android.settings/S#0", "Settings")))
    }

    @Test fun libraryGroups() {
        val now = 100L * 24 * 60 * 60 * 1000
        val apps = listOf(
            AppFacts("com.whatsapp/M#0", "WhatsApp", firstInstall = now - 1000),
            AppFacts("com.android.settings/S#0", "Settings", isSystem = true),
            AppFacts("com.game/G#0", "Game", androidCategory = 0),
        )
        val groups = LibraryBuilder.build(apps, { if (it.startsWith("com.game")) 2.0 else 0.0 }, now)
        assertEquals(listOf("Suggestions", "Recently Added", "Social", "Utilities", "Games"), groups.map { it.title })
        assertEquals(listOf("com.game/G#0"), groups[0].apps)
    }

    @Test fun gridSpecKeepsCapacityAcrossRotation() {
        val p = GridSpec.forScreen(411f, 891f, 411f)
        val l = GridSpec.forScreen(891f, 411f, 411f)
        assertEquals(GridSize(4, 6), p.grid)
        assertEquals(GridSize(6, 4), l.grid)
        assertEquals(p.canonical, l.canonical)
        val t = GridSpec.forScreen(800f, 1280f, 800f)
        assertTrue(t.isTablet)
        assertEquals(6, t.dockCapacity)
        assertEquals(64f, GridSpec.iconSizeDp(200f, 200f, false), 0.01f)
    }

    @Test fun defaultLayoutPutsDockAppsAndFamiliarFirst() {
        val apps = listOf(
            AppFacts("com.zed/Z#0", "Zed"),
            AppFacts("com.android.dialer/D#0", "Phone", isSystem = true),
            AppFacts("com.google.android.calendar/C#0", "Calendar", isSystem = true),
            AppFacts("com.alpha/A#0", "Alpha"),
        )
        val l = DefaultLayoutBuilder.build(apps, listOf("com.android.dialer", "com.missing"), GridSize(4, 6), 4)
        assertEquals(listOf(AppItem("com.android.dialer/D#0")), l.dock)
        assertEquals(listOf("com.google.android.calendar/C#0", "com.alpha/A#0", "com.zed/Z#0"), l.pages[0].map { (it as AppItem).key })
        assertEquals(4, l.known.size)
    }

    @Test fun widgetSizing() {
        assertEquals(WidgetSize.SMALL, WidgetSizing.forCells(1, 1))
        assertEquals(WidgetSize.SMALL, WidgetSizing.forCells(2, 2))
        assertEquals(WidgetSize.MEDIUM, WidgetSizing.forCells(4, 1))
        assertEquals(WidgetSize.LARGE, WidgetSizing.forCells(3, 3))
    }
}
