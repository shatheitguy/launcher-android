package com.shatheitguy.launcher.data

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/**
 * Closing an app's card in Recent apps stops what it is playing, as closing it does on iOS.
 *
 * Only Android's own launcher may close an app's task outright, and a player keeps going in its
 * foreground service whatever Home asks of its process. So Home stops it the way the lock screen's
 * player controls do: through the app's media session. That needs notification access, which Home
 * already asks for its badges; without it nothing happens here.
 */
object MediaStop {
    /**
     * Stops [pkg]'s playback; true if it had a session to stop. Blocks briefly (binder calls):
     * call off the main thread.
     */
    fun stop(context: Context, pkg: String): Boolean = runCatching {
        if (!Badges.isAccessGranted(context)) return false
        val sessions = context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, BadgeListener::class.java))
            .filter { it.packageName == pkg }
        sessions.forEach { c ->
            runCatching {
                val playing = c.playbackState?.state.let {
                    it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING ||
                        it == PlaybackState.STATE_CONNECTING || it == PlaybackState.STATE_FAST_FORWARDING ||
                        it == PlaybackState.STATE_REWINDING
                }
                // Pause first: some players take stop as pause anyway, others ignore it while
                // playing. Then stop, which lets a player end its service and its notification.
                if (playing) c.transportControls.pause()
                c.transportControls.stop()
            }
        }
        sessions.isNotEmpty()
    }.getOrDefault(false)
}
