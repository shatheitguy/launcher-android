package com.shatheitguy.launcher.nav

/**
 * Home's screens and its gesture service run in one process: Home tells the gestures directly
 * when Recent apps is on screen, so the card under the finger can step aside at that moment.
 */
object HomeSignals {
    @Volatile var onSwitcherDrawn: (() -> Unit)? = null

    /**
     * Home's window as it looks now, drawn by Home itself (no wallpaper: Android draws that behind
     * the window). Main thread. The cover while a closed card's app is force-stopped.
     */
    @Volatile var homeStill: (() -> android.graphics.Bitmap?)? = null

    /**
     * Until this uptime Home's next resume is Home coming back from a force-stop in Settings,
     * not you returning: it skips its usual refreshes.
     */
    @Volatile var quietResumeUntil = 0L

    /** A card was closed in Recent apps: the gestures force-stop its app. Main thread. */
    @Volatile var onForceStop: ((String) -> Unit)? = null

    fun switcherDrawn() { onSwitcherDrawn?.invoke() }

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
