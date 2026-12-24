package com.shatheitguy.launcher.nav

/**
 * Home's screens and its gesture service run in one process: Home tells the gestures directly
 * when Recent apps is on screen, so the card under the finger can step aside at that moment.
 */
object HomeSignals {
    @Volatile var onSwitcherDrawn: (() -> Unit)? = null

    fun switcherDrawn() { onSwitcherDrawn?.invoke() }

    /**
     * A finger has landed on Recent apps, its cards being there: the swipe's own card, if still over
     * them, goes at once. It stayed for up to a second otherwise, so an app flicked away quickly was
     * still to be seen (in that card), and then vanished, like a ghost. Main thread.
     */
    @Volatile var onSwitcherTouched: (() -> Unit)? = null

    /**
     * Recent apps taken over from a swipe: the blurred picture of Home the swipe's card showed
     * behind it. Home's own blur can't reach the wallpaper (Android draws it, sharp, under Home's
     * window), so Recent apps lays this picture behind its cards instead: nothing changes at the
     * hand-over, and the wallpaper stays blurred as on iOS. Taken (and cleared) by Recent apps.
     */
    @Volatile var switcherBackdrop: android.graphics.Bitmap? = null

    /**
     * The gesture service's blurred picture of the Home page in front (wallpaper included), or
     * null; set while the service runs. The Today View fades it in: Android draws the wallpaper
     * behind Home's window, so Home's own blur can't reach it. Main thread.
     */
    @Volatile var homeBlurNow: (() -> android.graphics.Bitmap?)? = null

    /** Home is about to open an app: anything the gestures still show must go first. Main thread. */
    @Volatile var onLeavingHome: (() -> Unit)? = null

    fun leavingHome() { onLeavingHome?.invoke() }

    /**
     * Nothing of Home's own (Recent apps, a folder, Settings…) is over the Home Screen. A picture
     * of Home taken otherwise had Recent apps' cards in it: a card closed there then showed
     * faintly behind the next app swiped up, and went away a moment later.
     */
    @Volatile var homeClear = true

    /** The same, asked of Home this very moment. Main thread. */
    @Volatile var nothingOverHome: (() -> Boolean)? = null

    /** Something has just opened over the Home Screen: a picture of it on its way is no good. Main thread. */
    @Volatile var onHomeCovered: (() -> Unit)? = null

    /** Home has settled on screen with nothing over it. Main thread. */
    @Volatile var onHomeIdle: (() -> Unit)? = null

    fun homeIdle() { onHomeIdle?.invoke() }

    /** The gestures are closing an app into its icon (with their own zoom): Home skips its own. */
    @Volatile var gestureClosedAt = 0L

    /**
     * Home's screen is the one in front (resumed). Told by Home itself: Android doesn't always
     * report Home coming back, and the gestures then treated the last app as still open.
     */
    @Volatile var homeInFront = false

    /**
     * The Home Screen page an app closing now comes back to (the page Home is settled on; from
     * the App Library, the first page). Pictures of Home behind a closing app must show this page.
     */
    @Volatile var homePage = 0

    /** The app Home (or the gestures) last opened, and when (uptime): a lock screen may come up first. */
    @Volatile var openedPkg: String? = null
    @Volatile var openedAt = 0L

    fun opened(pkg: String) { openedPkg = pkg; openedAt = android.os.SystemClock.uptimeMillis() }

    /** Home has drawn its first frames after coming back to the front. Main thread. */
    @Volatile var onHomeDrawn: (() -> Unit)? = null

    fun homeDrawn() { onHomeDrawn?.invoke() }
}
