package com.shatheitguy.launcher.core

import java.text.Normalizer

/** Ranks app names against a typed query: whole name, then start, word starts, initials, contains. */
object SearchRanker {

    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .trim()

    /** 0 means no match; higher is better. */
    fun score(label: String, query: String): Int {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        val l = normalize(label)
        if (l == q) return 100
        if (l.startsWith(q)) return 90
        val words = l.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.any { it.startsWith(q) }) return 75
        val compactQuery = q.replace(" ", "")
        val initials = words.joinToString("") { it.take(1) }
        if (compactQuery.length >= 2 && initials.startsWith(compactQuery)) return 65
        if (l.contains(q)) return 50
        if (compactQuery.length >= 2 && isSubsequence(compactQuery, l.replace(" ", ""))) return 20
        return 0
    }

    private fun isSubsequence(q: String, s: String): Boolean {
        var i = 0
        for (c in s) if (i < q.length && c == q[i]) i++
        return i == q.length
    }

    /**
     * Matches [items] against [query], best first. Ties go to the more used app ([usage]),
     * then alphabetically.
     */
    fun <T> rank(items: List<T>, query: String, label: (T) -> String, usage: (T) -> Double = { 0.0 }): List<T> =
        items.asSequence()
            .map { it to score(label(it), query) }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<T, Int>> { it.second }
                    .thenByDescending { usage(it.first) }
                    .thenBy { normalize(label(it.first)) }
            )
            .map { it.first }
            .toList()

    /** Index letter for the alphabetical App Library list: A–Z, or # for anything else. */
    fun sectionLetter(label: String): Char {
        val c = normalize(label).firstOrNull()?.uppercaseChar() ?: return '#'
        return if (c in 'A'..'Z') c else '#'
    }
}

/** Exponentially decaying launch score: recent, frequent apps rank first in suggestions. */
object UsageScore {
    const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000

    data class Entry(val score: Double, val lastLaunch: Long)

    fun decayed(entry: Entry, now: Long): Double {
        val age = (now - entry.lastLaunch).coerceAtLeast(0)
        return entry.score * Math.pow(0.5, age.toDouble() / HALF_LIFE_MS)
    }

    fun recordLaunch(entry: Entry?, now: Long): Entry =
        Entry(score = (entry?.let { decayed(it, now) } ?: 0.0) + 1.0, lastLaunch = now)
}

/** Counts badge numbers from active notifications. */
object BadgeCounter {
    data class Notif(val pkg: String, val number: Int, val isGroupSummary: Boolean, val ongoing: Boolean, val canBadge: Boolean)

    fun count(notifs: List<Notif>): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (n in notifs) {
            if (n.isGroupSummary || n.ongoing || !n.canBadge) continue
            out[n.pkg] = (out[n.pkg] ?: 0) + n.number.coerceAtLeast(1)
        }
        return out
    }

    fun label(count: Int): String = if (count > 99) "99+" else count.toString()
}
