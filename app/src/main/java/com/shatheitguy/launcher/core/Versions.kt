package com.shatheitguy.launcher.core

object Versions {
    /** True when [remote] ("1.0.2", "v1.1") is a later version than [local]. */
    fun isNewer(remote: String, local: String?): Boolean {
        if (local == null) return true
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', ' ').mapNotNull { it.toIntOrNull() }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
