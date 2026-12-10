package com.shatheitguy.launcher.core

/** App Library groups, in the order they are shown after Suggestions and Recently Added. */
enum class LibraryCategory(val title: String) {
    SOCIAL("Social"),
    PRODUCTIVITY("Productivity & Finance"),
    UTILITIES("Utilities"),
    CREATIVITY("Creativity"),
    ENTERTAINMENT("Entertainment"),
    INFORMATION("Information & Reading"),
    GAMES("Games"),
    SHOPPING("Shopping & Food"),
    TRAVEL("Travel"),
    HEALTH("Health & Fitness"),
    OTHER("Other"),
}

/** Minimal app facts the pure logic needs. */
data class AppFacts(
    val key: AppKey,
    val label: String,
    val androidCategory: Int = -1,
    val firstInstall: Long = 0L,
    val isSystem: Boolean = false,
) {
    val pkg: String get() = AppKeys.packageOf(key)
}

object Categorizer {
    // android.content.pm.ApplicationInfo.CATEGORY_* values (kept here so this file has no Android deps)
    private const val GAME = 0
    private const val AUDIO = 1
    private const val VIDEO = 2
    private const val IMAGE = 3
    private const val SOCIAL = 4
    private const val NEWS = 5
    private const val MAPS = 6
    private const val PRODUCTIVITY = 7
    private const val ACCESSIBILITY = 8

    private val keywordRules: List<Pair<LibraryCategory, List<String>>> = listOf(
        LibraryCategory.GAMES to listOf("game", "games", "puzzle", "chess", "solitaire", "sudoku", "supercell", "king.", "rovio", "miniclip"),
        LibraryCategory.SOCIAL to listOf("whatsapp", "telegram", "messenger", "message", "messaging", "sms", "mms", "facebook", "instagram",
            "snapchat", "twitter", "tiktok", "musically", "discord", "signal", "skype", "linkedin", "reddit", "threads", "viber",
            "wechat", "line.android", "dialer", "phone", "contacts", "teams", "zoom", "meet", "botim"),
        LibraryCategory.HEALTH to listOf("health", "fit", "fitness", "workout", "strava", "sleep", "meditat", "calm", "headspace", "step"),
        LibraryCategory.TRAVEL to listOf("maps", "map", "uber", "careem", "lyft", "airbnb", "booking", "expedia", "trip", "travel", "airline",
            "emirates", "flight", "waze", "transit", "rta", "navigation", "earth"),
        LibraryCategory.SHOPPING to listOf("shop", "amazon", "noon", "ebay", "aliexpress", "temu", "shein", "talabat", "deliveroo",
            "zomato", "food", "eats", "grocery", "carrefour", "ikea", "store", "market"),
        LibraryCategory.ENTERTAINMENT to listOf("youtube", "netflix", "spotify", "music", "video", "player", "tv", "prime", "disney",
            "anghami", "shahid", "podcast", "radio", "twitch", "vlc", "movie", "stream"),
        LibraryCategory.CREATIVITY to listOf("camera", "photo", "gallery", "edit", "lightroom", "snapseed", "canva", "picsart", "draw",
            "paint", "sketch", "capcut", "inshot", "studio", "recorder", "screenshot"),
        LibraryCategory.PRODUCTIVITY to listOf("office", "docs", "sheets", "slides", "word", "excel", "powerpoint", "outlook", "gmail", "mail",
            "calendar", "notes", "keep", "drive", "dropbox", "onedrive", "notion", "todo", "task", "bank", "pay", "wallet", "finance",
            "money", "invest", "crypto", "pdf", "scanner", "authenticator", "slack", "trello", "evernote", "chatgpt", "claude", "gemini"),
        LibraryCategory.INFORMATION to listOf("news", "weather", "read", "book", "kindle", "wiki", "quran", "bible", "dictionary",
            "translate", "learn", "duolingo", "magazine", "medium", "rss"),
        LibraryCategory.UTILITIES to listOf("settings", "clock", "calculator", "files", "filemanager", "browser", "chrome", "firefox",
            "opera", "edge", "brave", "vpn", "security", "cleaner", "launcher", "keyboard", "wifi", "bluetooth", "flashlight",
            "compass", "backup", "tool", "manager", "store", "vending", "installer", "remote", "smart", "home", "assistant", "search"),
    )

    /** Picks a category from Android's own app category, then keywords in the package and name. */
    fun categorize(pkg: String, label: String, androidCategory: Int): LibraryCategory {
        when (androidCategory) {
            GAME -> return LibraryCategory.GAMES
            AUDIO, VIDEO -> return LibraryCategory.ENTERTAINMENT
            IMAGE -> return LibraryCategory.CREATIVITY
            SOCIAL -> return LibraryCategory.SOCIAL
            NEWS -> return LibraryCategory.INFORMATION
            MAPS -> return LibraryCategory.TRAVEL
            PRODUCTIVITY -> return LibraryCategory.PRODUCTIVITY
            ACCESSIBILITY -> return LibraryCategory.UTILITIES
        }
        val haystack = (pkg + " " + label).lowercase()
        for ((cat, words) in keywordRules) if (words.any { haystack.contains(it) }) return cat
        return LibraryCategory.OTHER
    }

    /** A folder name for two apps dropped together, like iOS: their shared category, else "Folder". */
    fun folderName(a: AppFacts?, b: AppFacts?): String {
        if (a == null || b == null) return "Folder"
        val ca = categorize(a.pkg, a.label, a.androidCategory)
        val cb = categorize(b.pkg, b.label, b.androidCategory)
        return if (ca == cb && ca != LibraryCategory.OTHER) ca.title.substringBefore(" &") else "Folder"
    }
}

data class LibraryGroup(val title: String, val apps: List<AppKey>, val isSmart: Boolean = false)

object LibraryBuilder {
    /**
     * App Library groups: Suggestions (most used), Recently Added (newest installs), then one group
     * per category with apps in each ordered by use, then name. Empty groups are left out.
     */
    fun build(
        apps: List<AppFacts>, usage: (AppKey) -> Double, now: Long,
        recentWindowMs: Long = 14L * 24 * 60 * 60 * 1000,
    ): List<LibraryGroup> {
        val out = ArrayList<LibraryGroup>()
        val suggestions = apps.filter { usage(it.key) > 0.05 }.sortedByDescending { usage(it.key) }.take(8).map { it.key }
        if (suggestions.isNotEmpty()) out += LibraryGroup("Suggestions", suggestions, isSmart = true)
        val recent = apps.filter { !it.isSystem && it.firstInstall > 0 && now - it.firstInstall < recentWindowMs }
            .sortedByDescending { it.firstInstall }.take(8).map { it.key }
        if (recent.isNotEmpty()) out += LibraryGroup("Recently Added", recent, isSmart = true)
        val byCat = apps.groupBy { Categorizer.categorize(it.pkg, it.label, it.androidCategory) }
        for (cat in LibraryCategory.entries) {
            val list = byCat[cat] ?: continue
            out += LibraryGroup(
                cat.title,
                list.sortedWith(compareByDescending<AppFacts> { usage(it.key) }.thenBy { SearchRanker.normalize(it.label) }).map { it.key },
            )
        }
        return out
    }
}
