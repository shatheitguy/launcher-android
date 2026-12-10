package com.shatheitguy.launcher.core

/** Common system jobs the built-in icon set has an original design for. */
enum class IconRole {
    PHONE, MESSAGES, CAMERA, SETTINGS, CLOCK, CALENDAR, PHOTOS, MAIL, MAPS,
    WEATHER, BROWSER, CONTACTS, CALCULATOR, FILES, NOTES, MUSIC,
}

object RoleMatcher {
    /** Exact (normalised) app names that clearly mean a role, whoever made the app. */
    private val labelHints: List<Pair<IconRole, List<String>>> = listOf(
        IconRole.PHONE to listOf("phone", "dialer"),
        IconRole.MESSAGES to listOf("messages", "messaging", "sms"),
        IconRole.CAMERA to listOf("camera"),
        IconRole.SETTINGS to listOf("settings"),
        IconRole.CLOCK to listOf("clock", "alarm", "alarms"),
        IconRole.CALENDAR to listOf("calendar", "calender"),
        IconRole.PHOTOS to listOf("photos", "gallery"),
        IconRole.MAIL to listOf("mail", "email"),
        IconRole.MAPS to listOf("maps"),
        IconRole.WEATHER to listOf("weather"),
        IconRole.CONTACTS to listOf("contacts", "people"),
        IconRole.CALCULATOR to listOf("calculator"),
        IconRole.FILES to listOf("files", "file manager", "my files"),
        IconRole.NOTES to listOf("notes", "notepad", "memo"),
        IconRole.MUSIC to listOf("music"),
    )

    /**
     * The role for an app: its name first (so a package with several launcher entries, like a
     * dialer that also lists Contacts, gets the right one each), then whether its package is the
     * device's default handler for a role ([defaults]: role to package).
     */
    fun roleFor(pkg: String, label: String, defaults: Map<IconRole, String>): IconRole? {
        val l = SearchRanker.normalize(label)
        labelHints.firstOrNull { (_, hints) -> l in hints }?.let { return it.first }
        return IconRole.entries.firstOrNull { defaults[it] == pkg }
    }
}

/**
 * Third-party icon packs (the common "appfilter.xml" format): each entry maps a component
 * "ComponentInfo{package/activity}" to a drawable name.
 */
object AppFilter {
    fun parseComponent(raw: String): Pair<String, String>? {
        val inner = raw.trim().removePrefix("ComponentInfo{").removeSuffix("}")
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.lastIndex) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (cls.startsWith(".")) cls = pkg + cls
        if (pkg.isEmpty() || cls.isEmpty()) return null
        return pkg to cls
    }

    /** Looks up a drawable for an activity: the exact component, else any entry for its package. */
    class Index(entries: List<Pair<String, String>>) {
        private val exact = HashMap<String, String>()
        private val byPackage = HashMap<String, String>()

        init {
            for ((component, drawable) in entries) {
                if (drawable.isBlank()) continue
                val (pkg, cls) = parseComponent(component) ?: continue
                exact.putIfAbsent("$pkg/$cls", drawable)
                byPackage.putIfAbsent(pkg, drawable)
            }
        }

        val size: Int get() = exact.size

        fun lookup(pkg: String, cls: String): String? = exact["$pkg/$cls"] ?: byPackage[pkg]
    }
}
