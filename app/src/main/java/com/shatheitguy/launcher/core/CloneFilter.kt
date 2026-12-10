package com.shatheitguy.launcher.core

/**
 * Apps in Android's clone profile ("Dual apps") show only if they're messaging apps: that's what
 * a second copy is for. Other clones (Camera, Files, Play Store…) stay hidden.
 */
object CloneFilter {
    private val words = listOf(
        "whatsapp", "telegram", "signal", "messenger", "message", "messaging", "sms", "chat",
        "viber", "wechat", "skype", "discord", "botim", "imo", "kakao", "line.android", "threema",
    )

    fun isMessaging(pkg: String, label: String): Boolean {
        val p = pkg.lowercase()
        val l = label.lowercase()
        return words.any { it in p } || words.any { it in l } || l == "line"
    }
}
