package com.shatheitguy.launcher.core

/** Orders apps by when they last came to the front, newest first, from (package, time) events. */
object RecentOrder {
    fun of(events: List<Pair<String, Long>>, exclude: Set<String>, max: Int): List<String> {
        val last = HashMap<String, Long>()
        for ((pkg, t) in events) if (pkg !in exclude) last[pkg] = maxOf(last[pkg] ?: 0L, t)
        return last.entries.sortedByDescending { it.value }.take(max).map { it.key }
    }
}
