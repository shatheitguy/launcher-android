package com.shatheitguy.launcher.data

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.shatheitguy.launcher.core.BadgeCounter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Badge counts keyed "package#userSerial". Empty until notification access is turned on. */
object Badges {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts
    internal fun set(map: Map<String, Int>) { _counts.value = map }

    fun key(pkg: String, userSerial: Long) = "$pkg#$userSerial"

    fun isAccessGranted(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(context, BadgeListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}

/**
 * Reads active notifications to draw the red count badges. Only runs after you allow
 * notification access in Android settings; it never shows or dismisses anything.
 */
class BadgeListener : NotificationListenerService() {

    // Notification callbacks arrive on Home's main thread, the same one that draws the Home Screen.
    // Counting means several calls into the system per notification, so it runs on its own thread,
    // and a burst of updates (a download's progress, a busy chat) is counted once.
    private val thread = android.os.HandlerThread("badges").apply { start() }
    private val handler = android.os.Handler(thread.looper)
    private val recount = Runnable { refresh() }
    private val serials = HashMap<android.os.UserHandle, Long>()

    private fun schedule(delayMs: Long = 250) {
        handler.removeCallbacks(recount)
        handler.postDelayed(recount, delayMs)
    }

    override fun onListenerConnected() = schedule(0)
    override fun onNotificationPosted(sbn: StatusBarNotification?) = schedule()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = schedule()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = schedule()
    override fun onListenerDisconnected() {
        handler.removeCallbacks(recount)
        Badges.set(emptyMap())
    }

    override fun onDestroy() {
        handler.removeCallbacks(recount)
        thread.quitSafely()
        super.onDestroy()
    }

    private fun refresh() {
        try {
            val um = getSystemService(UserManager::class.java)
            val ranking = currentRanking
            val r = Ranking()
            val list = activeNotifications?.map { sbn ->
                val canBadge = ranking == null || !ranking.getRanking(sbn.key, r) || r.canShowBadge()
                val n = sbn.notification
                val serial = serials.getOrPut(sbn.user) { um.getSerialNumberForUser(sbn.user) }
                BadgeCounter.Notif(
                    pkg = Badges.key(sbn.packageName, serial),
                    number = n.number,
                    isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                    ongoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0,
                    canBadge = canBadge,
                )
            } ?: emptyList()
            Badges.set(BadgeCounter.count(list))
        } catch (_: Exception) {
            // The listener can be unbound mid-call; the next event refreshes again.
        }
    }
}
