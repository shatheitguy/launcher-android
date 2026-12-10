package com.shatheitguy.launcher.core

/** Orders apps by when they last came to the front, newest first, from (package, time) events. */
object RecentOrder {
    /** Apps closed from the switcher ([dismissed]: package → when) stay out until used again. */
    fun of(events: List<Pair<String, Long>>, exclude: Set<String>, max: Int, dismissed: Map<String, Long> = emptyMap()): List<String> {
        val last = HashMap<String, Long>()
        for ((pkg, t) in events) if (pkg !in exclude) last[pkg] = maxOf(last[pkg] ?: 0L, t)
        return last.entries.filter { it.value > (dismissed[it.key] ?: Long.MIN_VALUE) }
            .sortedByDescending { it.value }.take(max).map { it.key }
    }
}
