package com.shatheitguy.launcher.core

/**
 * Apps in Android's clone profile ("Dual apps") show only if they're chat apps like WhatsApp,
 * Messenger or Telegram: that's what a second copy is for. Other clones, the phone's SMS
 * Messages app included, stay hidden.
 */
object CloneFilter {
    private val words = listOf(
        "whatsapp", "telegram", "signal", "messenger", "chat",
        "viber", "wechat", "skype", "discord", "botim", "imo", "kakao", "line.android", "threema",
    )

    fun isMessaging(pkg: String, label: String): Boolean {
        val p = pkg.lowercase()
        val l = label.lowercase()
        // Signal's package is "…securesms"; the label settles it.
        return words.any { it in p } || words.any { it in l } || l == "line"
    }
}
