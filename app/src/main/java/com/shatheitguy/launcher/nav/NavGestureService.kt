package com.shatheitguy.launcher.nav

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.shatheitguy.launcher.R
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.shatheitguy.launcher.data.RecentApps
import com.shatheitguy.launcher.data.Snapshots
import com.shatheitguy.launcher.ui.MainActivity
import kotlin.math.abs

/**
 * Home's own navigation gestures, on a thin strip along the bottom edge:
 * swipe up → Home, swipe up and hold → Home's App Switcher, swipe sideways → previous app.
 * Back stays with Android's edge swipes. Draws an iOS-style handle inside apps.
 */
class NavGestureService : AccessibilityService() {
    /** The bottom overlay: the gesture strip, or Home's own button bar in 3-button mode. */
    private var strip: View? = null
    private var stripIsBar = false
    private var stripLp: WindowManager.LayoutParams? = null
    private var keyboardShown = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var frontPackage: String? = null

    /** Follows Android's System navigation choice: the strip only exists in gesture mode. */
    private val navObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = applyNavMode()
    }


    // ---- The lock screen ----
    // Home's strip and bar are drawn over everything, the lock screen included: left as they were,
    // swiping up and holding there opened Recent apps without unlocking. While the device is
    // locked they take no touches at all and show nothing; Android's lock screen handles the edge.
    private val keyguard by lazy { getSystemService(android.app.KeyguardManager::class.java) }
    private var lockedNow = false
    private fun deviceLocked() = runCatching { keyguard.isKeyguardLocked }.getOrDefault(false)

    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            updateForLockScreen()
            // Android can say the screen is on a moment before the lock screen reports itself.
            main.postDelayed({ updateForLockScreen() }, 300)
        }
    }

    /** Unlocking isn't always announced: while the screen is on and locked, look again. */
    private val lockRecheck = Runnable { updateForLockScreen() }

    private fun updateForLockScreen() {
        val locked = deviceLocked()
        main.removeCallbacks(lockRecheck)
        if (locked && runCatching { getSystemService(android.os.PowerManager::class.java).isInteractive }.getOrDefault(false))
            main.postDelayed(lockRecheck, 700)
        if (locked == lockedNow) return
        lockedNow = locked
        val v = strip ?: return
        val lp = stripLp ?: return
        (v as? StripView)?.locked = locked
        if (locked) {
            clearOverlays()
            // The line shows on the lock screen, as on iOS (where Android draws none itself); it
            // takes no touches.
            v.visibility = if (v is StripView && !v.systemLine) View.VISIBLE else View.INVISIBLE
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            runCatching { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) }
        } else {
            v.visibility = View.VISIBLE
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            runCatching { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) }
            // The keyboard may have come or gone meanwhile.
            keyboardShown = false
            updateForKeyboard()
        }
    }

    override fun onServiceConnected() {
        runCatching {
            registerReceiver(screenReceiver, android.content.IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            })
        }
        // Opening an app from Home: a closing card must not linger over it.
        HomeSignals.onLeavingHome = { homeLeft(); clearOverlays() }
        HomeSignals.onHomeIdle = { fitStrip(); captureHome() }
        HomeSignals.onHomeCovered = { homeLeft() }
        HomeSignals.onSwitcherTouched = {
            if (awaitingSwitcher) {
                awaitingSwitcher = false
                main.removeCallbacks(switcherGiveUp)
                removeCard()
            }
        }
        HomeSignals.homeBlurNow = { homeBlurFor(screenSideways()) }
        super.onServiceConnected()
        contentResolver.registerContentObserver(Settings.Secure.getUriFor("navigation_mode"), false, navObserver)
        applyNavMode()
    }

    private fun gestureMode(): Boolean =
        runCatching { Settings.Secure.getInt(contentResolver, "navigation_mode") }.getOrDefault(2) == 2

    /**
     * On tablets Android hands the 3 navigation buttons to the system launcher's taskbar, so with
     * that launcher gone nothing draws them. Home draws its own bar in 3-button mode.
     */
    private fun applyNavMode() {
        if (lockScreenUp) return
        val bar = !gestureMode()
        if (strip != null && stripIsBar != bar) removeStrip()
        addStrip(bar)
    }

    /**
     * A phone's App Lock screen won't start its fingerprint check by itself while another app's
     * window is drawn over it (a guard against fake prompts): while one is up, Home's bar steps
     * aside completely (Android's own navigation works underneath) and comes back after.
     */
    private var lockScreenUp = false
    private var lockPkg: String? = null

    /** Only its timing made it look like a lock screen, not its name. */
    private var lockGuessed = false

    /**
     * Android's fingerprint prompt is up. Its window goes by the app's own words ("Unlock My
     * Bank"), so it's known by Android's own buttons in it, or, where a phone maker has renamed
     * those, by showing its window's title as text; nothing else in it is looked at.
     */
    private fun fingerprintUp(): Boolean = runCatching {
        windows.any { w ->
            (w.isFocused || w.isActive) && w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM &&
                w.root?.let { root ->
                    root.packageName == "com.android.systemui" &&
                        promptIn(root, w.title)
                } == true
        }
    }.getOrDefault(false)

    private val promptParts = listOf("button_negative", "button_use_credential", "button_cancel", "biometric_icon", "lockPassword", "lockPattern")

    /** Goes through the window's items itself: Android's own lookups come back empty for this window. */
    private fun promptIn(root: android.view.accessibility.AccessibilityNodeInfo, title: CharSequence?): Boolean {
        val t = title?.toString()?.trim().orEmpty()
        val todo = ArrayDeque(listOf(root))
        var seen = 0
        while (todo.isNotEmpty() && seen++ < 80) {
            val n = todo.removeFirst()
            if (n.viewIdResourceName?.substringAfter(":id/") in promptParts) return true
            if (t.isNotEmpty() && n.text?.toString()?.trim() == t) return true
            for (i in 0 until n.childCount) n.getChild(i)?.let { todo.addLast(it) }
        }
        return false
    }

    private val promptLook = Runnable {
        if (!lockScreenUp && !lockedNow && fingerprintUp()) {
            android.util.Log.d("NavGesture", "fingerprint prompt: stepping aside")
            lockGuessed = false
            stepAsideForLock(true, frontPackage)
        }
    }

    /**
     * The windows changed: is one a fingerprint prompt? It's announced before there is anything in
     * it, so it's looked at again over the next second.
     */
    private fun lookForPrompt() {
        main.removeCallbacks(promptLook)
        if (lockScreenUp || lockedNow) return
        for (ms in longArrayOf(60, 300, 700, 1200)) main.postDelayed(promptLook, ms)
    }

    private fun stepAsideForLock(on: Boolean, pkg: String? = null) {
        if (on == lockScreenUp) return
        main.removeCallbacks(lockCheck)
        lockScreenUp = on
        promptAt = 0L
        if (on) { lockPkg = pkg; lockSince = SystemClock.uptimeMillis(); clearOverlays(); removeStrip(); main.postDelayed(lockCheck, 250) }
        else { lockPkg = null; applyNavMode() }
    }

    private var lockSince = 0L
    /** When the fingerprint prompt was last seen while the bar is away; 0 if it hasn't been. */
    private var promptAt = 0L
    /** A screen that kept the bar away too long; ignored until another app comes to the front. */
    private var lockIgnored: String? = null

    /**
     * The bar is never gone for good: it comes back as soon as the lock screen isn't the screen in
     * front, or after 12 s (3 s for one only guessed to be a lock screen). A screen
     * wrongly taken for a lock screen can never leave the phone without Home's navigation.
     */
    private val lockCheck = object : Runnable {
        override fun run() {
            if (!lockScreenUp) return
            val front = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            val gone = front != null && front != lockPkg && front != "com.android.systemui"
            val since = SystemClock.uptimeMillis() - lockSince
            // A fingerprint prompt is waiting for a finger: nothing of Home's may come over it.
            val now = SystemClock.uptimeMillis()
            if (since < 30_000 && fingerprintUp()) { promptAt = now; main.postDelayed(this, 250); return }
            // It was there and has gone: the finger was read (or the prompt closed).
            if (promptAt != 0L && now - promptAt > 700) { stepAsideForLock(false); return }
            // One known to be a lock screen gets longer: coming back over it after 3 s stopped the
            // fingerprint from working for anyone who took longer than that.
            if (gone) stepAsideForLock(false)
            else if (since > (if (lockGuessed) 3000 else 12_000)) {
                // Still up after that: whatever this screen is, it doesn't send the bar away again.
                lockIgnored = lockPkg
                stepAsideForLock(false)
            } else main.postDelayed(this, 250)
        }
    }

    private val lockNames = Regex(
        "(?i)(applock|app_lock|appauthentication|authenticationactivity|lockactivity|lockscreen|confirmlock|" +
            "devicecredential|unlock|biometric|fingerprint|passcode|pinactivity|pinentry)",
    )

    /** Android's own small windows that come up as an app opens; none is a lock screen. */
    private val notLocks = Regex("(?i)(permissioncontroller|packageinstaller|com\\.google\\.android\\.gms|^android$)")

    /** A lock screen: named like one, or another app's screen coming up right as an app was opened. */
    private fun isLockScreen(pkg: String, cls: String): Boolean {
        if (pkg == packageName || pkg.contains("inputmethod") || pkg.contains("keyboard")) return false
        if (pkg == lockIgnored) return false
        if (lockNames.containsMatchIn(cls) || pkg.contains("applock", ignoreCase = true)) return true
        if (pkg == "com.android.systemui" || notLocks.containsMatchIn(pkg)) return false
        val opened = HomeSignals.openedPkg ?: return false
        return pkg != opened && SystemClock.uptimeMillis() - HomeSignals.openedAt < 2500
    }

    private fun removeStrip() {
        strip?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        strip = null
        NavBar.heightDp = 0
        NavBar.handleDp = 0
    }

    /**
     * While a keyboard is open the bar or strip would sit over its bottom row, so it steps aside
     * (invisible, letting touches through) and comes back when the keyboard closes. Only the
     * windows' types are looked at.
     */
    private fun updateForKeyboard() {
        if (lockedNow) return
        val v = strip ?: return
        val lp = stripLp ?: return
        val d = resources.displayMetrics.density
        // A real keyboard along the bottom; a small floating one or a pen toolbar doesn't count.
        val ime = runCatching {
            windows.any { w ->
                w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD && android.graphics.Rect().let {
                    w.getBoundsInScreen(it)
                    it.height() > 120 * d && it.width() > resources.displayMetrics.widthPixels * 0.6f
                }
            }
        }.getOrDefault(false)
        if (ime == keyboardShown) return
        keyboardShown = ime
        val wm = getSystemService(WindowManager::class.java)
        if (v is StripView) {
            v.keyboard = ime
            fitStrip()
            return
        }
        // Buttons: phones draw Android's bar under ours and the keyboard sits above both, so the
        // bar stays. Tablets have no system bar, so the keyboard reaches the edge: step aside.
        if ((v as? ButtonBarView)?.systemBarBelow == true) return
        v.visibility = if (ime) View.INVISIBLE else View.VISIBLE
        lp.flags = if (ime) lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        runCatching { wm.updateViewLayout(v, lp) }
        NavBar.heightDp = if (ime) 0 else (lp.height / d).toInt()
    }

    private var homeSettingsAt = 0L
    private fun openHomeSettings(force: Boolean = false) {
        // Personalize can report several windows in a row: Home's Settings opens once.
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && now - homeSettingsAt < 1500) return
        homeSettingsAt = now
        runCatching {
            // A quick fade, not Android's going-home animation: Settings is already showing
            // when Home appears, instead of the Home Screen first.
            val fade = android.app.ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
            startActivity(Intent(this, com.shatheitguy.launcher.ui.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(com.shatheitguy.launcher.ui.MainActivity.EXTRA_OPEN_SETTINGS, true), fade.toBundle())
        }
    }

    /** Presses Close app on Android's crash message, retrying while its buttons are laid out. */
    private fun closeCrashMessage(tries: Int) {
        val done = runCatching {
            windows.any { w ->
                val root = w.root ?: return@any false
                root.packageName == "android" &&
                    root.findAccessibilityNodeInfosByViewId("android:id/aerr_close").firstOrNull()
                        ?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }.getOrDefault(false)
        if (!done && tries > 0) main.postDelayed({ closeCrashMessage(tries - 1) }, 80)
    }

    /** Android's "Personalize keeps stopping" (or "has stopped") message is on screen. */
    private fun personalizeFailed(event: AccessibilityEvent): Boolean {
        val label = personalizeLabel ?: runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(PERSONALIZE, 0)).toString()
        }.getOrNull()?.also { personalizeLabel = it } ?: return false
        val text = event.text.joinToString(" ")
        // A system message from Android naming Personalize: its crash message.
        return label.isNotBlank() && text.contains(label)
    }
    private var personalizeLabel: String? = null

    /** The tapped row in Android's Settings is its Personalize item (its title comes first). */
    private fun personalizeTapped(event: AccessibilityEvent): Boolean {
        val label = personalizeLabel ?: runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(PERSONALIZE, 0)).toString()
        }.getOrNull()?.also { personalizeLabel = it } ?: return false
        return event.text.firstOrNull()?.toString()?.trim() == label
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            updateForLockScreen()
            lookForPrompt()
            updateForKeyboard()
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            // Settings > Personalize tapped: Home's own Settings opens straight away, before
            // Personalize crashes (Android then closes Settings and shows the previous app).
            if (event.packageName == "com.android.settings" && personalizeTapped(event)) openHomeSettings()
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        updateForLockScreen()
        if (event.packageName == "com.android.systemui") lookForPrompt()
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()
        if (lockIgnored != null && pkg != lockIgnored && pkg != "com.android.systemui" && !pkg.contains("inputmethod") && !pkg.contains("keyboard")) lockIgnored = null
        if (isLockScreen(pkg, cls)) {
            if (!lockScreenUp) lockGuessed = !lockNames.containsMatchIn(cls) && !pkg.contains("applock", ignoreCase = true)
            HomeSignals.openedPkg = null
            stepAsideForLock(true, pkg)
        }
        // An app's own lock (WhatsApp's, a bank's) unlocked: its next screen is the app itself.
        else if (lockScreenUp && !lockGuessed && pkg == lockPkg && pkg != "com.android.systemui" &&
            cls.contains('.') && !cls.startsWith("android.") && !cls.startsWith("androidx.") && !fingerprintUp()) stepAsideForLock(false)
        else if (lockScreenUp && pkg != lockPkg && pkg != "com.android.systemui" && !pkg.contains("inputmethod") && !pkg.contains("keyboard")) stepAsideForLock(false)
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        if (pkg != packageName && pkg != "android") {
            com.shatheitguy.launcher.data.RecentApps.sawFront(pkg)
            // Closed, then opened some other way (a notification): in use again, so it keeps its screens.
            Snapshots.takeFresh(this, pkg)
        }
        // The strip should always be there; if adding it ever failed, try again.
        if (strip == null && !lockScreenUp) applyNavMode()
        // Settings > Personalize opens Motorola's own Personalize screen, which needs Motorola's
        // launcher (gone on this phone) and crashes: Home's own Settings opens instead.
        // It usually fails before its screen even shows, so Android's "Personalize keeps stopping"
        // message is what comes up: that is closed (as "Close app" does) and Home's Settings opens.
        // Any of its windows (its screen, or the one it shows as it restarts after crashing).
        if (pkg == PERSONALIZE) { openHomeSettings(); return }
        if (pkg == "android" && personalizeFailed(event)) {
            // Its own Close app button, not Back: Back would also close Settings behind it.
            closeCrashMessage(6)
            openHomeSettings()
            return
        }
        // Another app came up while a card was still closing (opened from a notification, say): drop the card.
        if (card != null && !awaitingSwitcher && pkg != packageName && pkg != (sideFront ?: frontPackage) && isApp(pkg)) removeCard()
        // Our own swipe overlays appearing are not Home coming to the front; Home's own screen is,
        // card or no card (otherwise Recent apps opened mid-swipe went unnoticed, and a sideways
        // swipe there flipped back and forth between it and the app).
        if (pkg == packageName && !HomeSignals.homeInFront && event.className?.toString()?.endsWith(".MainActivity") != true) return
        if (pkg == sideWaitFor) {
            sideWaitFor = null
            main.removeCallbacks(sideGiveUp)
            // One more frame or two for the app to draw, then reveal it.
            main.postDelayed({ removeSide() }, 120)
        }
        val arrived = pkg != frontPackage
        if (arrived) frontArrivedAt = SystemClock.uptimeMillis()
        if (arrived && pkg != packageName) homeLeft()
        // Another app (or Home) came to the front some other way than a sideways swipe (opened
        // from Home, a notification or Recent apps): the app a sideways swipe began from no
        // longer counts. Left set, it won over the app really in front, so swiping up went to
        // the wrong card (the one before) and the app slid away instead of shrinking.
        if (arrived && (pkg == packageName || isApp(pkg))) sideFront = null
        frontPackage = pkg
        // Opening some other app (not one being swiped through) starts the order afresh; a dialog
        // shown over an app by a system piece (Google's sign-in helper, permissions) doesn't count.
        if (pkg != packageName && isApp(pkg)) lastApp = pkg
        if (arrived && pkg != packageName && sideList.isNotEmpty() && pkg !in sideList && isApp(pkg)) sideList = emptyList()
        fitStrip()
        (strip as? StripView)?.let { s ->
            s.showHandle = pkg != packageName
            // Dark line over a light app, light over a dark one, from the app's last picture.
            if (pkg != packageName) runCatching { Snapshots.shots[pkg]?.asAndroidBitmap() }.getOrNull()?.let { s.inkFrom(it) }
            // An app just opened: the line shows for a moment, then goes, as on iOS.
            if (arrived && pkg != packageName && isApp(pkg)) s.showLineBriefly()
        }
    }

    // ---- The app following the finger, as on iOS ----

    /** The newest picture taken, of which app, and when (uptime). Main thread. */
    private var lastShot: Bitmap? = null
    private var lastShotPkg: String? = null
    private var lastShotAt = 0L
    private var card: LiveCard? = null

    /**
     * Draws a picture with rounded corners by painting a round rect with the picture as its fill:
     * far cheaper for the GPU, frame after frame, than cutting it out with a clip path.
     */
    private class RoundedPicture {
        private var bmp: Bitmap? = null
        private val m = android.graphics.Matrix()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun draw(canvas: Canvas, b: Bitmap, rect: RectF, r: Float) {
            if (b !== bmp) {
                bmp = b
                paint.shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            }
            m.setScale(rect.width() / b.width, rect.height() / b.height)
            m.postTranslate(rect.left, rect.top)
            paint.shader.setLocalMatrix(m)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    /**
     * The app's picture, drawn over everything while you swipe up: it shrinks and lifts with the
     * finger over a darkening backdrop, then either hands over to Recent apps, shrinks away to
     * Home, or springs back to full screen.
     */
    @SuppressLint("ViewConstructor")
    private inner class LiveCard(context: Context, var bmp: Bitmap) : View(context) {
        private val d = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val picture = RoundedPicture()
        private val rect = RectF()
        private val homeRect = RectF()
        private val cropSrc = android.graphics.Rect()
        private val cropDst = RectF()
        /** Handing over to Recent apps: the backdrop gives way to its own (0 to 1); the card stays. */
        var reveal = 0f
            set(v) { field = v; invalidate() }
        private val homePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        /** 0 = full screen, 1 = card size. */
        var progress = 0f
            set(v) { field = v; invalidate() }
        /** Extra fade and shrink while leaving for Home (0 to 1). */
        var leaving = 0f
            set(v) { field = v; invalidate() }
        /** Settling into Recent apps' front card (0 to 1): from where the finger left it to the card's exact spot. */
        var settle = 0f
            set(v) { field = v; invalidate() }

        /** How far the finger has gone up, in pixels: the card's bottom edge stays with it. */
        var lift = 0f
            set(v) { field = v; invalidate() }

        /** The scale the picture is drawn at while following the finger. */
        val scale: Float get() = 1f - 0.5f * progress

        /** The apps used before, drawn stacked behind to the left as in Recent apps (nearest first). */
        var behind: List<Bitmap> = emptyList()
            set(v) { field = v; invalidate() }
        private val behindPics = List(2) { RoundedPicture() }
        private val behindRect = RectF()

        /** Closing: the app's icon on the Home Screen (null: none on screen) and how far into it (0 to 1). */
        var iconSpot: RectF? = null
        var toIcon = 0f
            set(v) { field = v; invalidate() }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            // The backdrop gives way to Recent apps' own as the card settles.
            // The app itself is still there underneath: a dark backdrop covers it within the first
            // bit of the swipe, so only the card is seen, as on iOS.
            // Closing: Home (with its wallpaper) is ready underneath by about a third of the way in.
            // A picture of Home taken in the other orientation (before the device was turned) would
            // flash a sideways Home Screen: only one that matches the screen now is used.
            val home = homeShotFor(w > h)
            val cover = (1f - reveal) * if (home != null)
                (progress * 5f).coerceIn(0f, 1f).coerceAtLeast(settle) * (1f - leaving)
            else
                (progress * 5f).coerceIn(0f, 1f).coerceAtLeast(settle) * (1f - leaving)
            // How far the backdrop has gone into Recent apps' look (blurred, 52% darker): it follows
            // the finger, as on iOS, so it's all there by the time you pause and nothing changes when
            // Recent apps takes over; closing into the icon, it clears again as the app flies home.
            // (Full by about a fifth of the way up the screen.)
            val deep = ((progress * 2.5f).coerceIn(0f, 1f).coerceAtLeast(settle)) * (1f - toIcon)
            if (home != null) {
                // The Home Screen behind the app, a little zoomed and dimmed as on iOS; it settles to
                // its real size as the app closes, and darkens into Recent apps' backdrop on a pause.
                val z = 1f + 0.06f * (1f - toIcon) * (1f - settle) * (progress * 2f).coerceIn(0f, 1f)
                homeRect.set(w / 2f * (1 - z), h / 2f * (1 - z), w / 2f * (1 + z), h / 2f * (1 + z))
                // Settling into Recent apps, the Home picture blurs and darkens into exactly its
                // backdrop, so the hand-over shows no change: Home there is dimmed 22% itself and
                // Recent apps lays 38% black over it, 52% in all (1 - 0.78 x 0.62).
                val blur = homeBlurFor(w > h)
                // The sharp picture always fully solid, the blurred one blended over it: two half-strength
                // layers would let a quarter of the app's real window underneath show through.
                homePaint.alpha = (255 * cover).toInt()
                canvas.drawBitmap(home, null, homeRect, homePaint)
                if (blur != null && deep > 0f) {
                    homePaint.alpha = (255 * cover * deep).toInt()
                    canvas.drawBitmap(blur, null, homeRect, homePaint)
                }
                val dim = (1f - 0.78f * 0.62f) * deep
                canvas.drawColor(Color.argb((255 * dim * cover).toInt(), 0, 0, 0))
            } else {
                // No picture of Home this way round yet (the device was just turned): the blurred
                // one from the other way round, its middle cut to fit, dimmed as Recent apps dims.
                // Blurred and dimmed, it looks the same, so nothing brightens when Recent apps
                // takes over; plain dark only if there's no picture at all.
                val other = homeBlurFor(w <= h)
                if (other != null) {
                    val bw = other.width.toFloat()
                    val bh = other.height.toFloat()
                    val k = maxOf(w / bw, h / bh)
                    val sw = w / k
                    val sh = h / k
                    cropSrc.set(((bw - sw) / 2f).toInt(), ((bh - sh) / 2f).toInt(), ((bw + sw) / 2f).toInt(), ((bh + sh) / 2f).toInt())
                    cropDst.set(0f, 0f, w, h)
                    homePaint.alpha = (255 * cover).toInt()
                    canvas.drawBitmap(other, cropSrc, cropDst, homePaint)
                    val dim = (1f - 0.78f * 0.62f) * deep
                    canvas.drawColor(Color.argb((255 * dim * cover).toInt(), 0, 0, 0))
                } else canvas.drawColor(Color.argb((255 * cover).toInt(), 8, 8, 10))
                // (Solid either way: Android's own gesture may be moving the app's real window
                // underneath at the same time, and none of it may show through.)
            }
            // Following the finger: shrinking and rising. Settled: exactly Recent apps' front card
            // (60% of the screen, centred under its 42 dp name row, 30 dp corners).
            val dragScale = scale * (1f - 0.55f * leaving)
            val sc = dragScale + (1f - CARD_SHRINK - dragScale) * settle
            val cw = w * sc
            val ch = h * sc
            val cx = w / 2f
            val dragY = h - 0.85f * lift - ch / 2f
            val cy = dragY + (h / 2f + 21 * d - dragY) * settle
            rect.set(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f)
            val r = ((14 + 22 * progress) * (1f - settle) + 30 * settle) * d
            // The cards behind come in as the app gets small, already where Recent apps puts them
            // (each half a card further left and 3.5% smaller), so nothing pops in afterwards.
            // Closing into its icon, they go at once: they stay where the card was while it flies
            // off, so a big picture of the previous app would flash up over Home.
            val show = (((progress - 0.25f) * 2.5f).coerceIn(0f, 1f)).coerceAtLeast(settle) * (1f - leaving) *
                (1f - toIcon * 6f).coerceAtLeast(0f)
            if (show > 0f) for (i in behind.indices.reversed()) {
                val depth = i + 1
                val bs = 1f - depth * 0.035f
                val bx = cx - depth * cw * 0.52f
                behindRect.set(bx - cw * bs / 2f, cy - ch * bs / 2f, bx + cw * bs / 2f, cy + ch * bs / 2f)
                if (behindRect.right < 0f) continue
                val pic = behindPics[i]
                pic.paint.alpha = (255 * show).toInt()
                pic.draw(canvas, behind[i], behindRect, r)
            }
            var rr = r
            var fade = 1f - leaving
            if (toIcon > 0f) {
                // Into its icon, as on iOS. With no icon on this page (it's on another page, or only
                // in the App Library), as iOS does too: the app keeps its shape and shrinks into the
                // middle of the screen as it fades, rather than squashing into a square.
                val t = toIcon
                val spot = iconSpot
                val to = spot ?: run {
                    val k = 0.28f
                    val cw = rect.width() * k
                    val ch = rect.height() * k
                    RectF(w / 2f - cw / 2f, h / 2f - ch / 2f, w / 2f + cw / 2f, h / 2f + ch / 2f)
                }
                rect.set(
                    rect.left + (to.left - rect.left) * t, rect.top + (to.top - rect.top) * t,
                    rect.right + (to.right - rect.right) * t, rect.bottom + (to.bottom - rect.bottom) * t,
                )
                rr = if (spot != null) r + (to.width() * 0.225f - r) * t else r
                // The picture gives way to the real icon underneath over the last stretch; with no
                // icon, it fades out over the second half.
                fade *= if (spot != null) (1f - ((t - 0.55f) / 0.45f).coerceIn(0f, 1f))
                else (1f - ((t - 0.3f) / 0.6f).coerceIn(0f, 1f))
            }
            picture.paint.alpha = (255 * fade).toInt().coerceIn(0, 255)
            picture.draw(canvas, bmp, rect, rr)
        }
    }

    private fun showCard(bmp: Bitmap): LiveCard? {
        card?.let { return it }
        val v = LiveCard(this, bmp)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Home gestures card"
        }
        val wm = getSystemService(WindowManager::class.java)
        if (runCatching { wm.addView(v, lp) }.isFailure) return null
        card = v
        armWatchdog()
        return v
    }

    /**
     * Safety net: a swipe's picture never stays on screen once the finger is up. Whatever went
     * wrong (an app that never answered, a missed event), the screen can't look frozen behind it.
     */
    private var overlaySince = 0L
    private val watchdog = object : Runnable {
        override fun run() {
            if (card == null && side == null) { overlaySince = 0L; return }
            val now = SystemClock.uptimeMillis()
            val touching = (strip as? StripView)?.tracking == true
            if (touching) overlaySince = now
            if (!touching && now - overlaySince > 2500) { clearOverlays(); overlaySince = 0L; return }
            main.postDelayed(this, 400)
        }
    }
    private fun armWatchdog() {
        overlaySince = SystemClock.uptimeMillis()
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, 400)
    }

    private fun removeCard() {
        val v = card ?: return
        card = null
        runCatching { getSystemService(WindowManager::class.java).removeView(v) }
    }

    /** Animates the card's [LiveCard.progress] or [LiveCard.leaving] to [to], then runs [end]. */
    private fun animateCard(leave: Boolean, to: Float, ms: Long, end: () -> Unit) {
        val v = card ?: run { end(); return }
        val from = if (leave) v.leaving else v.progress
        android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            val lift0 = v.lift
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                if (leave) v.leaving = f
                else { v.progress = f; v.lift = if (from > 0f) lift0 * f / from else 0f }
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (card === v) end() }
            })
            start()
        }
    }

    override fun onInterrupt() = Unit

    /**
     * The screen turned: a picture of Home this way round can be taken straight away. Each way
     * round keeps its own picture, so turning back and forth doesn't leave the swipe without one.
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        homeShotAsked = 0L
    }



    /**
     * Pictures of the Home Screen as it was last left, upright and sideways: the backdrop while an
     * app is swiped up. Memory only. A picture the other way round would flash a sideways Home
     * Screen, so only the one matching the screen is shown as it is.
     */
    @Volatile private var homeShotUpright: Bitmap? = null
    @Volatile private var homeShotSideways: Bitmap? = null
    /** The same, blurred, for settling into Recent apps' blurred backdrop. */
    @Volatile private var homeBlurUpright: Bitmap? = null
    @Volatile private var homeBlurSideways: Bitmap? = null
    /** Which page each picture shows: one of another page would jump to the real one at the end. */
    @Volatile private var homePageUpright = -1
    @Volatile private var homePageSideways = -1
    private fun pictureFits(sideways: Boolean) = (if (sideways) homePageSideways else homePageUpright) == HomeSignals.homePage
    private fun homeShotFor(sideways: Boolean) = (if (sideways) homeShotSideways else homeShotUpright)?.takeIf { pictureFits(sideways) }
    private fun homeBlurFor(sideways: Boolean) = (if (sideways) homeBlurSideways else homeBlurUpright)?.takeIf { pictureFits(sideways) }
    private fun screenSideways() = resources.displayMetrics.let { it.widthPixels > it.heightPixels }

    /** A soft blur, cheaply: halve the picture again and again, then draw the tiny result stretched. */
    private fun blurOf(b: Bitmap): Bitmap {
        var cur = b
        // Five halvings (1/32): about as soft as Home's own blur behind Recent apps, so the
        // hand-over doesn't sharpen or soften the backdrop.
        repeat(5) {
            val next = Bitmap.createScaledBitmap(cur, (cur.width / 2).coerceAtLeast(1), (cur.height / 2).coerceAtLeast(1), true)
            if (cur !== b) cur.recycle()
            cur = next
        }
        return cur
    }
    private var homeShotAsked = 0L

    /**
     * Something else covers a good part of the screen (the notification shade, a control-centre
     * panel, another app's floating window): a picture now would show that, not the app or Home.
     */
    private fun screenCovered(): Boolean = runCatching {
        val dm = resources.displayMetrics
        val screen = dm.widthPixels.toLong() * dm.heightPixels
        val r = android.graphics.Rect()
        windows.any { w ->
            val t = w.type
            if (t != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM &&
                t != android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return@any false
            w.getBoundsInScreen(r)
            if (r.width().toLong() * r.height() < screen / 4) return@any false
            // Home's own swipe windows don't count.
            val owner = runCatching { w.root?.packageName?.toString() }.getOrNull()
            owner != packageName && !(t == android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && owner == null)
        }
    }.getOrDefault(false)

    /** Home's own screen is in front (Home says so itself; no gesture card or switch under way). */
    private fun homeFront(): Boolean = HomeSignals.homeInFront && sideWaitFor == null

    private val captureLater = Runnable { captureHome() }

    /** Counts Home being left (an app opening): a picture begun before that is thrown away. */
    private var homeGen = 0
    private fun homeLeft() { homeGen++; main.removeCallbacks(captureLater) }

    /** Nothing of Home's own is over it, nor still fading out. Main thread. */
    private fun homeBare() = HomeSignals.homeInFront && HomeSignals.homeClear && HomeSignals.nothingOverHome?.invoke() != false

    private fun captureHome() {
        if (Build.VERSION.SDK_INT < 30 || !homeBare() || card != null || side != null || keyboardShown) return
        if (screenCovered()) return
        val now = SystemClock.uptimeMillis()
        // At most one picture every 0.7 s; one asked for sooner is taken then, not dropped,
        // or flicking to another page and back left the picture on the wrong page.
        main.removeCallbacks(captureLater)
        if (now - homeShotAsked < 700) { main.postDelayed(captureLater, homeShotAsked + 700 - now); return }
        homeShotAsked = now
        captureHomeApi30()
    }

    @androidx.annotation.RequiresApi(30)
    private fun captureHomeApi30() {
        val gen = homeGen
        val page = HomeSignals.homePage
        runCatching {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        if (hw != null) {
                            val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                            hw.recycle()
                            val small = Bitmap.createScaledBitmap(soft, soft.width / 2, soft.height / 2, true)
                            if (small !== soft) soft.recycle()
                            // Only if Home is still what's in front and nothing started opening while
                            // the picture was taken: an app fading in would be in it, then show
                            // faded over Home behind every close.
                            val blur = blurOf(small)
                            main.post {
                                val good = homeBare() && gen == homeGen
                                android.util.Log.d("NavGesture", "home picture ${if (good) "kept" else "dropped"}")
                                if (good && page == HomeSignals.homePage) {
                                    if (small.width > small.height) { homeShotSideways = small; homeBlurSideways = blur; homePageSideways = page }
                                    else { homeShotUpright = small; homeBlurUpright = blur; homePageUpright = page }
                                }
                            }
                        }
                    }
                    result.hardwareBuffer.close()
                }
                override fun onFailure(errorCode: Int) = Unit
            })
        }
    }

    /** Takes down whatever the gestures are showing, at once. */
    private fun clearOverlays() {
        awaitingSwitcher = false
        main.removeCallbacks(switcherGiveUp)
        main.removeCallbacks(sideGiveUp)
        sideWaitFor = null
        removeCard()
        removeSide()
    }

    override fun onDestroy() {
        HomeSignals.homeBlurNow = null
        main.removeCallbacks(watchdog)
        main.removeCallbacks(promptLook)
        main.removeCallbacks(lockRecheck)
        main.removeCallbacks(sideGiveUp)
        main.removeCallbacks(switcherGiveUp)
        com.shatheitguy.launcher.nav.HomeSignals.onSwitcherDrawn = null
        HomeSignals.onLeavingHome = null
        HomeSignals.onHomeIdle = null
        HomeSignals.onHomeCovered = null
        HomeSignals.onSwitcherTouched = null
        HomeSignals.onHomeDrawn = null
        runCatching { unregisterReceiver(screenReceiver) }
        removeCard()
        removeSide()
        runCatching { contentResolver.unregisterContentObserver(navObserver) }
        removeStrip()
        worker.shutdown()
        super.onDestroy()
    }

    /**
     * Phones still draw Android's own 3-button bar (tablets leave it to the removed launcher), so
     * Home's bar is at least as tall as that one and covers it completely.
     */
    private fun barHeightPx(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val system = if (id != 0) resources.getDimensionPixelSize(id) else 0
        return maxOf((BAR_DP * resources.displayMetrics.density).toInt(), system)
    }

    /**
     * The height of Android's own navigation bar at the bottom, 0 if there is none. Phones keep
     * theirs in gesture mode and draw their own line in it; tablets hand it to the system
     * launcher's taskbar, so with that launcher gone nothing is there.
     */
    private fun systemBarPx(): Int = if (Build.VERSION.SDK_INT < 30) 0 else runCatching {
        getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom
    }.getOrDefault(0)

    /**
     * The gesture strip's height. Over apps: a little taller than Android's own bar, so a thumb
     * starting just above the edge still lands on it; taps go through to the app (see [passTap]).
     * On the Home Screen: just the room under the dock ([NavBar.handleDp]), or it would lie over
     * the lower part of the dock's icons. With a keyboard: Android's bar under it (phones), or a
     * thin edge under its keys (tablets, where the keyboard reaches the edge).
     */
    private fun stripPx(): Int {
        val d = resources.displayMetrics.density
        val system = systemBarPx()
        return when {
            keyboardShown -> if (system > 0) maxOf(system, (20 * d).toInt()) else (14 * d).toInt()
            HomeSignals.homeInFront -> maxOf(system, (HANDLE_DP * d).toInt())
            else -> maxOf(system, (34 * d).toInt())
        }
    }

    private fun fitStrip() {
        val v = strip as? StripView ?: return
        val lp = stripLp ?: return
        val h = stripPx()
        if (lp.height == h) return
        lp.height = h
        runCatching { getSystemService(WindowManager::class.java).updateViewLayout(v, lp) }
    }

    /** A tap is on its way through the strip: the strip takes no touches until it has landed. */
    private var passing = false
    /** The tap came back to the strip: Android hadn't yet heard that it lets touches through. */
    private var bounced = false

    /**
     * A tap on the strip was meant for the app under it (a tab, a button, an icon near the edge):
     * the strip lets go of touches for a moment and the same tap is made again underneath.
     */
    private fun passTap(x: Float, y: Float) {
        val v = strip as? StripView ?: return
        val lp = stripLp ?: return
        if (passing || lockedNow) return
        val wm = getSystemService(WindowManager::class.java)
        passing = true
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, lp) }
        val back = object : Runnable {
            override fun run() {
                main.removeCallbacks(this)
                if (!passing) return
                passing = false
                // Locked meanwhile: the strip stays out of the way, as the lock screen needs.
                if (lockedNow) return
                lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                runCatching { wm.updateViewLayout(v, lp) }
            }
        }
        // Whatever happens, the strip takes touches again.
        main.postDelayed(back, 900)
        // Android needs a frame or two to hear that the strip lets touches through; when it was
        // slower than that, the tap is made again (up to three times).
        fun send(tries: Int) {
            if (!passing || lockedNow) { back.run(); return }
            bounced = false
            fun landed() {
                if (bounced && tries < 3) main.postDelayed({ send(tries + 1) }, 60L * tries) else back.run()
            }
            val tap = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(
                    android.graphics.Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }, 0, 30))
                .build()
            val sent = runCatching {
                dispatchGesture(tap, object : GestureResultCallback() {
                    override fun onCompleted(g: android.accessibilityservice.GestureDescription?) = landed()
                    override fun onCancelled(g: android.accessibilityservice.GestureDescription?) = back.run()
                }, main)
            }.getOrDefault(false)
            android.util.Log.d("NavGesture", "tap passed through: sent=$sent try=$tries")
            if (!sent) back.run()
        }
        main.postDelayed({ send(1) }, 40)
    }

    private fun addStrip(bar: Boolean) {
        if (strip != null) return
        val wm = getSystemService(WindowManager::class.java)
        // Gestures: see stripPx. Buttons: the usual navigation bar height.
        val system = if (bar) 0 else systemBarPx()
        val h = if (bar) barHeightPx() else stripPx()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Home gestures"
        }
        keyboardShown = false
        val v: View = if (bar) ButtonBarView(this) else StripView(this).also {
            // Android draws its own line in its bar: a second one of Home's showed above it.
            it.systemLine = system > 0
            it.showHandle = frontPackage != packageName
        }
        // The window token can go away while the service is being torn down; a failed add must not
        // take the Home Screen (same process) down with it.
        if (runCatching { wm.addView(v, lp) }.isFailure) return
        strip = v
        stripLp = lp
        stripIsBar = bar
        keyboardShown = false
        // Added while locked (the service starting at boot): it waits for the unlock.
        lockedNow = false
        updateForLockScreen()
        updateForKeyboard()
        NavBar.heightDp = if (bar) (h / resources.displayMetrics.density).toInt() else 0
        // The handle sits 9 dp above the edge and is 5 dp tall: keep the dock a little clear of it.
        NavBar.handleDp = if (bar) 0 else HANDLE_DP
    }

    /**
     * Goes Home with Home's own close animation (the app shrinks away, Home settles in). The
     * system's animation for this expects the tablet's built-in launcher, so it's not used.
     */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** A snapshot under way for the app in front; actions wait briefly for it, then go regardless. */
    private var capturing = false
    private val afterCapture = ArrayList<() -> Unit>()

    /**
     * Starts taking a picture of the app in front for its App Switcher card. Called as soon as a
     * swipe begins, so it's usually finished by the time the finger lifts.
     */
    private fun startCapture() {
        if (Build.VERSION.SDK_INT >= 30) startCaptureApi30()
    }

    /**
     * The screenshot includes Home's own handle at the bottom: cover it with the line of the app
     * just above it, so previews show the app alone (as on iOS).
     */
    private fun removeHandle(b: Bitmap) {
        if (!b.isMutable || (strip as? StripView)?.let { it.showHandle && !it.systemLine } != true) return
        val scale = b.height.toFloat() / resources.displayMetrics.heightPixels
        val d = resources.displayMetrics.density * scale
        val top = (b.height - 17 * d).toInt().coerceAtLeast(0)
        val bottom = (b.height - 6 * d).toInt().coerceAtMost(b.height)
        val half = (80 * d).toInt()
        val left = (b.width / 2 - half).coerceAtLeast(0)
        val right = (b.width / 2 + half).coerceAtMost(b.width)
        if (top <= 0 || bottom <= top || right <= left) return
        val row = IntArray(right - left)
        b.getPixels(row, 0, row.size, left, top - 1, row.size, 1)
        for (y in top until bottom) b.setPixels(row, 0, row.size, left, y, row.size, 1)
    }

    /** When the app in front came up (uptime): see [startCaptureApi30]. */
    @Volatile private var frontArrivedAt = 0L
    private val captureWhenSettled = Runnable { if ((strip as? StripView)?.tracking == true) startCapture() }

    @androidx.annotation.RequiresApi(30)
    private fun startCaptureApi30() {
        val pkg = sideFront ?: frontPackage
        if (capturing || pkg == null || pkg == packageName || homeFront()) return
        // Swiping again and again: a picture of this app from a moment ago is good enough.
        if (lastShotPkg == pkg && lastShot != null && SystemClock.uptimeMillis() - lastShotAt < 2000) return
        // The shade or a control-centre panel is over the app: keep the app's last good picture.
        if (screenCovered()) return
        // The app came up only just now: its opening animation (from Home or a Recent apps card)
        // may still be moving it into place, and a picture now shows it part way down the screen,
        // which the card then showed as the app sliding down. Take it once that's over (if the
        // finger is still down); until then the card uses the app's last good picture.
        // With no good picture stored at all, one now is better than none.
        val since = SystemClock.uptimeMillis() - frontArrivedAt
        if (pkg == frontPackage && since < ARRIVAL_SETTLE_MS && shotOf(pkg) != null) {
            main.removeCallbacks(captureWhenSettled)
            main.postDelayed(captureWhenSettled, ARRIVAL_SETTLE_MS - since)
            return
        }
        capturing = true
        val main = android.os.Handler(mainLooper)
        val done = {
            main.post {
                capturing = false
                val waiting = afterCapture.toList()
                afterCapture.clear()
                waiting.forEach { it() }
                // No picture after all (too soon after the last, say): the card goes on with the stored one.
                (strip as? StripView)?.shotArrived()
            }
        }
        runCatching {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    // Off the main thread: copying and shrinking a full-screen picture takes a few ms.
                    runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        if (hw != null) {
                            val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                            hw.recycle()
                            val small = Bitmap.createScaledBitmap(soft, soft.width / 3, soft.height / 3, true).let {
                                if (it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true).also { _ -> it.recycle() }
                            }
                            soft.recycle()
                            removeHandle(small)
                            val image = small.asImageBitmap()
                            val at = SystemClock.uptimeMillis()
                            main.post {
                                Snapshots.put(pkg, image)
                                lastShot = small; lastShotPkg = pkg; lastShotAt = at
                                (strip as? StripView)?.shotArrived()
                                if (pkg == frontPackage) (strip as? StripView)?.inkFrom(small)
                            }
                            // Ready to use now; saving it (slow compression) needn't hold anything up.
                            result.hardwareBuffer.close()
                            done()
                            Snapshots.saveToDisk(this@NavGestureService, pkg, small)
                            return
                        }
                    }
                    result.hardwareBuffer.close()
                    done()
                }
                override fun onFailure(errorCode: Int) {
                    android.util.Log.w("HomeShots", "screenshot of $pkg failed: $errorCode")
                    done()
                    // Too soon after the last one (Home's own picture of the Home Screen, often):
                    // try again as soon as Android allows, if the finger is still down.
                    if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) main.postDelayed({
                        if ((strip as? StripView)?.tracking == true && card?.bmp.let { it == null || it !== lastShot }) startCapture()
                    }, 340)
                }
            })
        }.onFailure { capturing = false; android.util.Log.w("HomeShots", "screenshot of $pkg not started", it) }
    }

    /** Runs [then] once the snapshot (if one is under way) is in, waiting at most a moment. */
    private fun captureFront(waitMs: Long = 90, then: () -> Unit) {
        startCapture()
        if (!capturing) { then(); return }
        var ran = false
        val once = { if (!ran) { ran = true; then() } }
        afterCapture += once
        main.postDelayed({ afterCapture.remove(once); once() }, waitMs)
    }

    /**
     * A stand-in picture for an app with none yet (just opened, and too soon for Android to take
     * another): its icon on a dark card. Closing then still shrinks into the icon, never Android's
     * own close, which on some phones slides the app down the screen.
     */
    private fun placeholderShot(pkg: String): Bitmap? = runCatching {
        val dm = resources.displayMetrics
        val w = dm.widthPixels / 3; val h = dm.heightPixels / 3
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawColor(android.graphics.Color.rgb(28, 28, 30))
        val icon = packageManager.getApplicationIcon(pkg)
        val side = (w * 0.28f).toInt()
        val l = (w - side) / 2; val t = (h - side) / 2
        icon.setBounds(l, t, l + side, t + side)
        icon.draw(cv)
        b
    }.getOrNull()

    private fun goHome() = captureFront { goHomeNow() }

    private fun goHomeNow() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        // Android's own transition: it brings the wallpaper in with Home (a custom one left it
        // black for a moment, with the app's window still showing).
        if (!performGlobalAction(GLOBAL_ACTION_HOME)) runCatching { startActivity(home) }
    }

    /** Home comes up at once underneath, and the app's card shrinks into its icon there. */
    private fun closeIntoIcon(c: LiveCard) {
        HomeSignals.gestureClosedAt = SystemClock.uptimeMillis()
        // The picture of Home behind the card stays until the real Home has drawn and the card is
        // in its icon, then gives way to it; never on a timer alone, which on a busy moment showed
        // a half-drawn screen. (Some tablets keep the app's own window up a moment after Home has
        // drawn: giving way as soon as Home drew showed it, faded, over Home.)
        var drawn = false
        var homeReady = false
        var shrunk = false
        var revealed = false
        // Android never said Home is in: show it anyway after a moment; never leave the card up.
        val giveUp = Runnable { if (card === c) removeCard() }
        val finish = { if (shrunk && revealed) { main.removeCallbacks(giveUp); if (card === c) removeCard() } }
        val reveal = {
            if (!drawn && homeReady && shrunk && card === c) {
                drawn = true
                android.animation.ValueAnimator.ofFloat(c.reveal, 1f).apply {
                    duration = 140
                    addUpdateListener { a -> c.reveal = a.animatedValue as Float }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) { revealed = true; finish() }
                    })
                    start()
                }
            }
        }
        HomeSignals.onHomeDrawn = { main.post { homeReady = true; reveal() } }
        main.postDelayed({ homeReady = true; reveal() }, 700)
        main.postDelayed(giveUp, 1500)
        val pkg = sideFront ?: frontPackage
        // Home settles in with a slight zoom, as on iOS, while the card flies into the icon.
        val pictured = homeShotFor(screenSideways()) != null
        // With Home's picture showing, nothing of Android's own should move: as for Recent apps,
        // "no animation" as well as an instant one, or Lenovo tablets fade the app's real window
        // out over Home on their own, a shadow after the card has gone.
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or (if (pictured) Intent.FLAG_ACTIVITY_NO_ANIMATION else 0))
        val enter = if (pictured) R.anim.stay else R.anim.home_enter
        if (runCatching { startActivity(home, ActivityOptions.makeCustomAnimation(this, enter, R.anim.stay).toBundle()) }.isFailure)
            performGlobalAction(GLOBAL_ACTION_HOME)
        val dm = resources.displayMetrics
        c.iconSpot = pkg?.let { com.shatheitguy.launcher.ui.IconSpots.find(it, dm.widthPixels, dm.heightPixels) }
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 330
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { a ->
                // Home may only just be laying out its icons: keep looking for a moment.
                if (c.iconSpot == null && a.animatedFraction < 0.5f && pkg != null)
                    c.iconSpot = com.shatheitguy.launcher.ui.IconSpots.find(pkg, dm.widthPixels, dm.heightPixels)
                c.toIcon = a.animatedValue as Float
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { shrunk = true; reveal(); finish() }
            })
            start()
        }
    }

    private fun openSwitcher() { if (card != null) openSwitcherNow() else captureFront { openSwitcherNow() } }

    /**
     * Recent apps from a swipe and pause. Just after an app opens, its picture may not be in yet,
     * and with no card under the finger Android slid the app's real window off on its own while
     * Recent apps slid in: so wait for the picture (a moment at most), put the card where the
     * finger has lifted it, and hand over from that as always.
     */
    private fun openSwitcherFromSwipe(lift: Float) {
        if (card != null) { openSwitcherNow(); return }
        var done = false
        val go = {
            if (!done) {
                done = true
                val pkg = sideFront ?: frontPackage
                val shot = if (pkg != null && pkg != packageName && !homeFront()) shotOf(pkg) else null
                if (card == null && shot != null) showCard(shot)?.apply {
                    progress = (lift / (resources.displayMetrics.heightPixels * 0.45f)).coerceIn(0f, 1.15f)
                    this.lift = lift
                }
                openSwitcherNow()
            }
        }
        startCapture()
        if (!capturing) { go(); return }
        afterCapture += go
        main.postDelayed({ afterCapture.remove(go); go() }, 300)
    }

    /** The settled card is waiting for Recent apps to come up underneath it. */
    private var awaitingSwitcher = false
    private val switcherGiveUp = Runnable { awaitingSwitcher = false; removeCard() }

    private fun openSwitcherNow() {
        val from = (sideFront ?: frontPackage)?.takeIf { it != packageName && (card != null || Snapshots.shots.containsKey(it)) }
        // The card under the finger settles into the front card's place itself; Recent apps then
        // opens with it already there, so there's one movement, not two.
        val handOver = card != null && from != null
        // With a picture of the app, Home appears at once and shrinks that picture into its card,
        // like iOS; without one, the usual close animation.
        // Both "no animation" and an explicit instant one: given only "no animation", Lenovo tablets
        // slide the app's real window off on their own; given only the instant one, they slide in
        // Android's saved (possibly old) picture of Home. Either shows past the card.
        val anim = if (from != null) ActivityOptions.makeCustomAnimation(this, R.anim.stay, R.anim.stay)
        else ActivityOptions.makeCustomAnimation(this, R.anim.home_enter, R.anim.app_close)
        val open = {
            runCatching { startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or (if (from != null) Intent.FLAG_ACTIVITY_NO_ANIMATION else 0))
                    .putExtra(MainActivity.EXTRA_OPEN_SWITCHER, true)
                    .putExtra(MainActivity.EXTRA_SWITCHER_FROM, from)
                    .putExtra(MainActivity.EXTRA_SWITCHER_SCALE, if (handOver) 1f - CARD_SHRINK else 1f),
                anim.toBundle(),
            ) }
        }
        val c = card
        HomeSignals.switcherBackdrop = if (handOver) homeBlurFor(screenSideways())?.takeIf { homeShotFor(screenSideways()) != null } else null
        if (!handOver || c == null) { open(); removeCard(); return }
        // Recent apps starts opening at once while the card settles into its front card's place;
        // the card steps aside as soon as both are done, so there's no wait in between.
        var settled = false
        var drawn = false
        // Home's own blur and dimming behind Recent apps take about a quarter of a second to come
        // in (see LauncherRoot): stepping aside sooner flashes a lighter backdrop for a frame.
        var ripe = false
        val finish = {
            if (settled && drawn && ripe && awaitingSwitcher) {
                awaitingSwitcher = false
                main.removeCallbacks(switcherGiveUp)
                // Recent apps underneath looks just like the settled card, so the card simply goes.
                // (Fading it out showed what was under it mid-change: a brighter flash.)
                if (card === c) removeCard()
            }
        }
        awaitingSwitcher = true
        com.shatheitguy.launcher.nav.HomeSignals.onSwitcherDrawn = { main.post { drawn = true; finish() } }
        open()
        main.postDelayed({ ripe = true; finish() }, 300)
        main.postDelayed(switcherGiveUp, 1500)
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220
            interpolator = android.view.animation.DecelerateInterpolator(1.8f)
            addUpdateListener { a -> c.settle = a.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { settled = true; finish() }
            })
            start()
        }
    }

    // ---- Sideways along the bottom: switching apps, as on iOS ----

    /**
     * Your apps, most recent first, held still while you swipe through them: like iOS, each swipe
     * right goes one further back and each swipe left one forward, instead of flipping between the
     * same two apps. A few seconds in one app and the order starts afresh.
     */
    private var sideList: List<String> = emptyList()
    private var sideIndex = 0
    private var sideLastSwitch = 0L
    private var side: SideCard? = null
    /** The app a finished sideways swipe is waiting to see in front before its slide goes away. */
    private var sideWaitFor: String? = null
    private val sideGiveUp = Runnable { sideWaitFor = null; removeSide() }

    /** Only apps that can be opened, as Recent apps shows them (not system screens used in passing). */
    private fun openable(pkgs: List<String>): List<String> =
        pkgs.filter { runCatching { packageManager.getLaunchIntentForPackage(it) != null }.getOrDefault(false) }

    /** The last real app (one you can open) seen in front. */
    private var lastApp: String? = null
    private val appCache = HashMap<String, Boolean>()
    private fun isApp(pkg: String): Boolean = appCache.getOrPut(pkg) {
        runCatching { packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
    }

    @Volatile private var recentCache: List<String>? = null
    @Volatile private var recentCacheAt = 0L
    /** [Snapshots.closings] when it was read: an app closed since is still in it. */
    @Volatile private var recentCacheClosings = 0

    /** The app in front when the finger landed. */
    private var sideFront: String? = null

    private fun findPrevious() {
        // A finger landing while the last switch is still settling carries on from where it went.
        val pending = sideWaitFor
        if (pending != null) { main.removeCallbacks(sideGiveUp); sideWaitFor = null; removeSide() }
        // On the Home Screen or in Recent apps there's no app to swipe away from: like iOS, sideways
        // swipes along the bottom do nothing there.
        if (pending == null && homeFront()) { frontPackage = packageName; sideFront = null; sideList = emptyList(); return }
        // Some apps never announce themselves (one still on its splash screen, say): ask Android
        // which app owns the active window. Trusting the last announced app instead built the
        // card from the app before, and Recent apps then centred that one.
        if (pending == null) runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            ?.takeIf { it != frontPackage && it != packageName && it != "com.android.systemui" && isApp(it) }
            ?.let { frontPackage = it; lastApp = it }
        sideFront = pending ?: frontPackage?.takeIf { isApp(it) } ?: lastApp
            ?: frontPackage
            ?: runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                ?.takeIf { it != packageName && it != "com.android.systemui" }
        val front = sideFront ?: return
        val live = sideList.isNotEmpty() && SystemClock.uptimeMillis() - sideLastSwitch < SIDE_SESSION_MS &&
            sideList.getOrNull(sideIndex) == front
        if (live) { prefetchSide(); return }
        sideList = emptyList(); sideIndex = 0
        runCatching {
            worker.execute {
                // Reading usage history is slow: reuse it for a few seconds of swiping.
                val now = SystemClock.uptimeMillis()
                val closings = Snapshots.closings
                val recent = recentCache?.takeIf { now - recentCacheAt < 4000 && closings == recentCacheClosings }
                    ?: runCatching { openable(RecentApps.recentPackages(this, 16)).take(10) }.getOrNull()?.also { recentCache = it; recentCacheAt = now; recentCacheClosings = closings }
                    ?: return@execute
                val l = listOf(front) + recent.filter { it != front }
                main.post { if (sideFront == front && sideList.isEmpty()) { sideList = l; sideIndex = 0; prefetchSide() } }
            }
        }
    }

    /** Right: one app further back. Left: one forward (none past the newest). */
    private fun sideTarget(right: Boolean): String? =
        sideList.getOrNull(sideIndex + if (right) 1 else -1)?.takeIf { it != packageName }

    /** Pictures of the apps either side, read from storage ahead of the swipe (never on the main thread mid-swipe). */
    private val sideShots = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    private fun prefetchSide() {
        val around = (sideIndex - 1..sideIndex + 2).mapNotNull { sideList.getOrNull(it) }
        if (around.isEmpty()) return
        runCatching {
            worker.execute {
                for (p in around) if (!sideShots.containsKey(p)) {
                    val b = runCatching { (Snapshots.shots[p] ?: Snapshots.readFromDisk(this, listOf(p))[p])?.asAndroidBitmap() }.getOrNull()
                    if (b != null) sideShots[p] = b
                }
                // Keep only a handful in memory.
                if (sideShots.size > 6) sideShots.keys.filter { it !in around }.forEach { sideShots.remove(it) }
            }
        }
    }

    private fun shotOf(pkg: String?): Bitmap? = pkg?.let { p ->
        if (lastShotPkg == p && lastShot != null) lastShot
        else sideShots[p] ?: runCatching { Snapshots.shots[p]?.asAndroidBitmap() }.getOrNull()
    }

    /**
     * Both apps side by side under the finger: the one in front slides away and the other follows
     * it in from the side the finger moves away from, each a little smaller while moving.
     */
    @SuppressLint("ViewConstructor")
    private inner class SideCard(context: Context, val current: Bitmap?, val other: Bitmap?) : View(context) {
        private val d = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val blank = Paint().apply { color = Color.rgb(28, 28, 30) }
        private val curPic = RoundedPicture()
        private val otherPic = RoundedPicture()
        private val rect = RectF()
        var shift = 0f
            set(v) { field = v; invalidate() }

        private fun card(canvas: Canvas, bmp: Bitmap?, cx: Float, cw: Float, ch: Float, r: Float) {
            rect.set(cx - cw / 2f, height / 2f - ch / 2f, cx + cw / 2f, height / 2f + ch / 2f)
            if (bmp == null) canvas.drawRoundRect(rect, r, r, blank)
            else (if (bmp === current) curPic else otherPic).draw(canvas, bmp, rect, r)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val gap = 18 * d
            val p = (abs(shift) / (w + gap)).coerceIn(0f, 1f)
            // Dips a little in size mid-move and is full size again once the other app is in place.
            val sc = 1f - 0.08f * (p * 6f).coerceAtMost(1f) * (1f - p)
            val cw = w * sc
            val ch = height * sc
            val r = 26 * d * (1f - p) + 12 * d
            canvas.drawColor(Color.BLACK)
            val cx = w / 2f + shift
            card(canvas, current, cx, cw, ch, r)
            if (shift != 0f) card(canvas, other, cx - kotlin.math.sign(shift) * (cw + gap), cw, ch, r)
        }
    }

    private fun overlayParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        title = "Home gestures card"
    }

    private fun showSide(target: String): SideCard? {
        side?.let { return it }
        val v = SideCard(this, shotOf(sideFront ?: frontPackage), shotOf(target))
        if (runCatching { getSystemService(WindowManager::class.java).addView(v, overlayParams()) }.isFailure) return null
        side = v
        armWatchdog()
        return v
    }

    private fun removeSide() {
        val v = side ?: return
        side = null
        runCatching { getSystemService(WindowManager::class.java).removeView(v) }
    }

    private fun animateSide(to: Float, ms: Long, end: () -> Unit) {
        val v = side ?: run { end(); return }
        android.animation.ValueAnimator.ofFloat(v.shift, to).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator(1.5f)
            addUpdateListener { a -> v.shift = a.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (side === v) end() }
            })
            start()
        }
    }

    /** Opens [target] under the slide that already showed the move; the system's own would go its own way. */
    private fun switchTo(target: String, right: Boolean) {
        val from = sideFront ?: frontPackage
        val launch = packageManager.getLaunchIntentForPackage(target)
        if (launch == null) { removeSide(); return }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Snapshots.takeFresh(this, target)) launch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // Android swaps the apps underneath at once (its own slide would show through ours).
        val started = runCatching { startActivity(launch, ActivityOptions.makeCustomAnimation(this, R.anim.stay, R.anim.stay).toBundle()) }.isSuccess
        // Android doesn't always announce an app it brings back to the front: we know which it is.
        if (started) { frontPackage = target; sideFront = target; lastApp = target; HomeSignals.opened(target) }
        val at = sideList.indexOf(target)
        if (at >= 0) sideIndex = at
        else if (from != null) { sideList = listOf(from, target); sideIndex = 1 }
        sideLastSwitch = SystemClock.uptimeMillis()
        // Our slide steps aside once the app is really on screen (or after a moment at most).
        sideWaitFor = target
        main.postDelayed(sideGiveUp, 900)
    }

    /** A sideways swipe ended far enough: finish the slide, then switch; with no slide, switch with a plain slide-in. */
    private fun finishSide(right: Boolean) {
        val target = sideTarget(right)
        val v = side
        if (target == null && sideList.isNotEmpty()) {
            // The last app (or the newest) already: nothing further, spring back.
            animateSide(0f, 200) { removeSide() }
            return
        }
        if (target == null) {
            // The history wasn't ready yet: look it up now and switch without the live slide.
            animateSide(0f, 150) { removeSide() }
            // On the Home Screen or in Recent apps: nothing to switch from.
            if (sideFront == null) return
            val front = sideFront ?: frontPackage
            runCatching {
                worker.execute {
                    if (!right || front == null) return@execute
                    val l = runCatching { listOf(front) + openable(RecentApps.recentPackages(this, 16)).filter { it != front }.take(10) }.getOrNull()
                    val p = l?.getOrNull(1) ?: return@execute
                    main.post { sideList = l; sideIndex = 0; switchTo(p, right) }
                }
            }
            return
        }
        if (v == null) { switchTo(target, right); return }
        val gap = 18 * resources.displayMetrics.density
        animateSide((if (right) 1f else -1f) * (v.width + gap), 210) { switchTo(target, right) }
    }

    @SuppressLint("ViewConstructor")
    private inner class StripView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
        /** Android draws its own line under the strip: Home draws none. */
        var systemLine = false
        var showHandle = false
            set(v) { if (field != v) { field = v; if (v) { main.removeCallbacks(hideLine); shown = 0f }; invalidate() } }
        /** The app under the line is light: the line is drawn dark, as on iOS. */
        private var onLight = false
        /** How much of the line shows: in an app it stays out of sight until the edge is touched. */
        private var shown = 0f
        private var lineAnim: android.animation.ValueAnimator? = null
        private val hideLine = Runnable { fadeLine(false) }

        /** Over the lock screen the line stays (and does nothing: Android handles the edge there). */
        var locked = false
            set(v) { if (field != v) { field = v; invalidate() } }

        fun showLineBriefly() {
            if (systemLine) return
            main.removeCallbacks(hideLine)
            fadeLine(true)
            main.postDelayed(hideLine, 2500)
        }

        private fun fadeLine(on: Boolean) {
            val to = if (on) 1f else 0f
            if (shown == to && lineAnim == null) return
            lineAnim?.cancel()
            lineAnim = android.animation.ValueAnimator.ofFloat(shown, to).apply {
                duration = if (on) 120 else 350
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { if (lineAnim === animation) lineAnim = null }
                })
                start()
            }
        }

        /** Picks the line's colour from what the app shows just behind it. */
        fun inkFrom(b: Bitmap) {
            runCatching {
                if (b.isRecycled || b.width < 4 || b.height < 4) return
                val scale = b.height.toFloat() / resources.displayMetrics.heightPixels
                val y0 = (b.height - 26 * d * scale).toInt().coerceIn(0, b.height - 1)
                val x0 = (b.width * 0.3f).toInt(); val x1 = (b.width * 0.7f).toInt()
                var sum = 0.0; var n = 0
                var y = y0
                while (y < b.height) {
                    var x = x0
                    while (x < x1) {
                        val c = b.getPixel(x, y)
                        sum += (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
                        n++; x += 4
                    }
                    y += 3
                }
                val light = n > 0 && sum / n > 0.58
                if (light != onLight) { onLight = light; invalidate() }
            }
        }
        /** The keyboard is open: the strip is thin and the handle hidden (the keyboard has its own). */
        var keyboard = false
            set(v) { if (field != v) { field = v; invalidate() } }

        /** This touch is the strip's own tap come back. */
        private var ignoring = false
        private var x0 = 0f
        private var y0 = 0f
        private var armed = false
        private var fired = false
        /** This swipe has already asked for a picture; one per swipe is enough. */
        private var captureAsked = false
        private var downAt = 0L
        private var lastUp = 0f

        /** The picture for this swipe has come in: show it under the finger if still swiping up. */
        fun shotArrived() {
            if (downAt == 0L) return
            updateCard(lastUp)
        }

        val tracking: Boolean get() = downAt != 0L
        private var behindAsked = false

        private fun updateCard(up: Float) {
            if (fired && card == null) return
            val pkg = sideFront ?: frontPackage
            if (pkg == null || pkg == packageName || homeFront()) return
            // The picture taken for this swipe (or one from a moment ago). A stored older one would
            // show the app as it was, then jump when the new one came in: wait for it instead, a
            // fraction of a second at most; only if no picture can be taken use the stored one.
            val recent = lastShotPkg == pkg && lastShot != null && (lastShotAt >= downAt || downAt - lastShotAt < 2000)
            val fresh = if (recent) lastShot else null
            if (fresh == null && capturing && SystemClock.uptimeMillis() - downAt < 300) return
            val shot = fresh ?: (if (lastShotPkg == pkg) lastShot else null)
                ?: sideShots[pkg] ?: runCatching { Snapshots.shots[pkg]?.asAndroidBitmap() }.getOrNull()
                ?: (if (!capturing) placeholderShot(pkg) else null) ?: return
            if (up < 8 * d) { if (card != null) card?.progress = 0f; return }
            val c = card ?: showCard(shot) ?: return
            if (fresh != null && c.bmp !== fresh) c.bmp = fresh
            if (!behindAsked) {
                behindAsked = true
                // The same order Recent apps will show, read fresh, so the cards behind don't change.
                runCatching {
                    worker.execute {
                        val next = runCatching { openable(RecentApps.recentPackages(this@NavGestureService, 8)).filter { it != pkg }.take(2) }.getOrNull()
                            ?: return@execute
                        val shots = next.mapNotNull { p ->
                            sideShots[p] ?: runCatching { (Snapshots.shots[p] ?: Snapshots.readFromDisk(this@NavGestureService, listOf(p))[p])?.asAndroidBitmap() }.getOrNull()
                        }
                        if (shots.size == next.size) main.post { if (card === c) c.behind = shots }
                    }
                }
            }
            // Follows the finger: about half the screen's height of swipe brings it to card size.
            c.progress = (up / (rootView.resources.displayMetrics.heightPixels * 0.45f)).coerceIn(0f, 1.15f)
            c.lift = up
        }
        /** Recent finger positions (time, y), to tell a pause from a swipe: a real finger never stops dead. */
        private val trail = ArrayDeque<Pair<Long, Float>>()
        private val check = object : Runnable {
            override fun run() {
                if (!armed || fired) return
                val now = SystemClock.uptimeMillis()
                // A pause of about a tenth of a second (a little wobble allowed) opens Recent apps.
                val window = trail.filter { now - it.first <= 110 }
                val spread = if (window.isEmpty()) 0f else window.maxOf { it.second } - window.minOf { it.second }
                // A finger held dead still may send no moves at all: that is a pause too, but only if it
                // was already slowing down. A quick swipe whose moves arrive late (a busy moment) is not.
                val last = trail.lastOrNull()
                val before = trail.lastOrNull { last != null && last.first - it.first >= 40 }
                val slowing = last != null && before != null &&
                    abs(last.second - before.second) / (last.first - before.first).coerceAtLeast(1) < 0.25f * d
                val stillNoMoves = window.isEmpty() && last != null && now - last.first >= 110 && slowing
                // Like iOS, the app has to be lifted a little way first; a pause right at the edge isn't one.
                val high = lastUp > 64 * d
                // A finger "held" on glass still creeps a little (often upward): moving less than
                // about 12 dp in a tenth of a second counts as a pause. (18 dp caught a swipe that
                // was only easing off before the finger lifted: it opened Recent apps instead of Home.)
                if (high && (stillNoMoves || (window.size >= 2 && now - window.first().first >= 100 && spread < 12 * d))) {
                    android.util.Log.d("NavGesture", "hold: pause seen at ${lastUp.toInt()}px up")
                    fired = true
                    performHapticFeedback(HAPTIC_FEEDBACK_ENABLED_CONSTANT)
                    openSwitcherFromSwipe(lastUp)
                } else postDelayed(this, 20)
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (systemLine || keyboard && !locked) return
            val shown = if (locked) 1f else if (showHandle) this.shown else 0f
            if (shown <= 0f) return
            // iOS's home indicator: a plain rounded line, no outline, dark over light apps and
            // light over dark ones.
            val w = 134 * d
            val h = 5 * d
            val r = RectF((width - w) / 2, height - 8 * d - h, (width + w) / 2, height - 8 * d)
            pill.color = if (onLight && !locked) Color.argb((200 * shown).toInt(), 0, 0, 0) else Color.argb((235 * shown).toInt(), 255, 255, 255)
            // A white line keeps a soft shadow, or it couldn't be seen over a white app.
            if (onLight && !locked) pill.clearShadowLayer() else pill.setShadowLayer(3 * d, 0f, 0f, Color.argb((110 * shown).toInt(), 0, 0, 0))
            canvas.drawRoundRect(r, h / 2, h / 2, pill)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            // The strip's own passed-on tap, come back to it: noted (it's sent again), not acted on.
            if (e.actionMasked == MotionEvent.ACTION_DOWN) ignoring = passing
            if (ignoring) { bounced = true; return true }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Never a gesture over the lock screen, even if the strip hasn't stepped aside yet.
                    if (deviceLocked()) { updateForLockScreen(); return false }
                    // A new swipe starts clean: a card still settling or closing from the last one goes.
                    if (card != null) {
                        awaitingSwitcher = false
                        main.removeCallbacks(switcherGiveUp)
                        removeCard()
                    }
                    // A slide from the last sideways swipe still waiting for its app: the app is
                    // there by now (or isn't coming); the new swipe starts from what's on screen.
                    if (side != null && sideWaitFor != null) {
                        sideWaitFor = null
                        main.removeCallbacks(sideGiveUp)
                        removeSide()
                    }
                    main.removeCallbacks(hideLine)
                    fadeLine(true)
                    x0 = e.rawX; y0 = e.rawY; armed = false; fired = false; captureAsked = false; behindAsked = false
                    downAt = SystemClock.uptimeMillis(); lastUp = 0f
                    findPrevious()
                    // Picture the app the moment the finger lands, so the card has it from the start.
                    if (sideFront != null) { captureAsked = true; startCapture() }
                    trail.clear()
                    trail.addLast(e.eventTime to e.rawY)
                }
                MotionEvent.ACTION_MOVE -> {
                    // The finger's own times, not when the event got here: a busy moment can't fake a pause.
                    val now = e.eventTime
                    trail.addLast(now to e.rawY)
                    while (trail.size > 2 && now - trail.first().first > 400) trail.removeFirst()
                    val up = y0 - e.rawY
                    lastUp = up
                    val dx = e.rawX - x0
                    if (up > abs(dx)) updateCard(up)
                    // Sideways: both apps follow the finger.
                    if (!armed && card == null && abs(dx) > 20 * d && abs(dx) > up * 1.2f) {
                        val target = sideTarget(dx > 0)
                        val v = side ?: target?.let { showSide(it) }
                        v?.shift = dx
                    }
                    if (!armed && up > 40 * d && up > abs(e.rawX - x0)) {
                        armed = true
                        this.postDelayed(check, 20)
                    }
                    // Picture the app while the finger is still moving, so lifting acts at once.
                    // Once only: a slow swipe would otherwise take picture after picture, and once
                    // Recent apps has opened mid-swipe the screen shows Home, not the app.
                    if (!captureAsked && !fired && (up > 16 * d || abs(e.rawX - x0) > 24 * d)) {
                        captureAsked = true
                        startCapture()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(check)
                    // The line goes out of sight again a moment after the finger lifts.
                    main.removeCallbacks(hideLine); main.postDelayed(hideLine, 1200)
                    val up = y0 - e.rawY
                    val side = e.rawX - x0
                    downAt = 0L
                    // How fast the finger was rising as it let go (dp per millisecond, over the last
                    // moment of the swipe).
                    val endAt = e.eventTime
                    val ref = trail.lastOrNull { endAt - it.first >= 50 } ?: trail.firstOrNull()
                    val rise = if (ref == null) 0f else (ref.second - e.rawY) / (endAt - ref.first).coerceAtLeast(1) / d
                    val screenH = rootView.resources.displayMetrics.heightPixels
                    // As on iOS: letting go slowly partway up (no flick, not near the top) is the
                    // same as pausing: Recent apps. A flick, or a swipe most of the way up, goes Home.
                    // Only a real stop: a swipe that merely eased off as the finger lifted goes Home.
                    val slowLetGo = !fired && up > 96 * d && up > abs(side) && rise < 0.15f && up < screenH * 0.5f
                    android.util.Log.d("NavGesture", "let go: up=${(up / d).toInt()}dp rise=${"%.2f".format(rise)}dp/ms fired=$fired slow=$slowLetGo")
                    when {
                        // Recent apps took over from the card: let it draw, then step aside.
                        fired -> Unit
                        slowLetGo -> {
                            fired = true
                            performHapticFeedback(HAPTIC_FEEDBACK_ENABLED_CONSTANT)
                            openSwitcherFromSwipe(up)
                        }
                        up > 48 * d && up > abs(side) -> {
                            val c = card
                            if (c != null) closeIntoIcon(c)
                            else {
                                // A quick flick, over before the card came up: close the same way
                                // anyway (the picture is a moment away), so every close looks alike.
                                val lift = up
                                captureFront(waitMs = 150) {
                                    val pkg = sideFront ?: frontPackage
                                    val shot = if (card == null && pkg != null && pkg != packageName && !homeFront()) shotOf(pkg) ?: placeholderShot(pkg) else null
                                    val made = card ?: shot?.let { showCard(it) }?.apply {
                                        progress = (lift / (rootView.resources.displayMetrics.heightPixels * 0.45f)).coerceIn(0f, 1.15f)
                                        this.lift = lift
                                    }
                                    if (made != null) closeIntoIcon(made) else goHomeNow()
                                }
                            }
                        }
                        abs(side) > 80 * d && abs(side) > abs(up) * 1.5f -> { removeCard(); finishSide(right = side > 0) }
                        this@NavGestureService.side != null -> animateSide(0f, 200) { removeSide() }
                        // Not far enough: the app springs back to full screen.
                        card != null -> animateCard(leave = false, to = 0f, ms = 200) { removeCard() }
                        // Hardly moved and quickly let go: a tap, for whatever is under the strip.
                        abs(up) < 10 * d && abs(side) < 10 * d && e.eventTime - e.downTime < 400 -> passTap(e.rawX, e.rawY)
                    }
                    armed = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hideLine); main.postDelayed(hideLine, 1200)
                    android.util.Log.d("NavGesture", "cancelled by Android: up=${(lastUp / d).toInt()}dp fired=$fired")
                    removeCallbacks(check); armed = false; downAt = 0L; if (!fired) removeCard(); removeSide() }
            }
            return true
        }
    }

    /** Back, Home and Recents, drawn by Home for 3-button navigation. */
    @SuppressLint("ViewConstructor")
    private inner class ButtonBarView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.2f * d; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            color = Color.argb(235, 255, 255, 255)
        }
        private val press = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(50, 255, 255, 255) }
        private val back = Paint().apply { color = Color.argb(110, 0, 0, 0) }
        /** Android's own buttons are drawn underneath: cover them fully. */
        var systemBarBelow = false

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            systemBarBelow = Build.VERSION.SDK_INT >= 30 && runCatching {
                getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom > 0
            }.getOrDefault(false)
            invalidate()
        }
        private var pressed = -1
        private val gap get() = 96 * d

        private fun centerX(i: Int) = width / 2f + (i - 1) * gap

        override fun onDraw(canvas: Canvas) {
            back.color = if (systemBarBelow) Color.rgb(12, 12, 14) else Color.argb(110, 0, 0, 0)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), back)
            val cy = height / 2f
            val s = 9 * d
            if (pressed >= 0) canvas.drawCircle(centerX(pressed), cy, 21 * d, press)
            // Back: a triangle pointing left.
            val bx = centerX(0)
            val tri = android.graphics.Path().apply {
                moveTo(bx + s * 0.75f, cy - s); lineTo(bx - s * 0.85f, cy); lineTo(bx + s * 0.75f, cy + s); close()
            }
            canvas.drawPath(tri, ink)
            // Home: a circle.
            canvas.drawCircle(centerX(1), cy, s, ink)
            // Recents: a rounded square.
            val rx = centerX(2)
            canvas.drawRoundRect(RectF(rx - s * 0.85f, cy - s * 0.85f, rx + s * 0.85f, cy + s * 0.85f), 2.5f * d, 2.5f * d, ink)
        }

        private fun hit(x: Float): Int {
            val i = ((x - width / 2f) / gap + 1).let { kotlin.math.round(it).toInt() }
            return if (i in 0..2 && abs(x - centerX(i)) < gap / 2) i else -1
        }


        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (deviceLocked()) { updateForLockScreen(); return false }
                    pressed = hit(e.x); invalidate()
                    if (pressed >= 0) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    if (pressed == 2) startCapture()
                }
                MotionEvent.ACTION_UP -> {
                    val i = pressed
                    pressed = -1; invalidate()
                    if (i >= 0 && hit(e.x) == i) when (i) {
                        0 -> performGlobalAction(GLOBAL_ACTION_BACK)
                        1 -> goHome()
                        2 -> openSwitcher()
                    }
                }
                MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
            }
            return true
        }
    }

    companion object {
        /** How much the app shrinks by the time it's card-sized (matches Recent apps' front card). */
        private const val CARD_SHRINK = 0.40f
        /** How long an app's opening animation may still be moving it after it comes up. */
        private const val ARRIVAL_SETTLE_MS = 500L
        /** Motorola's Personalize, which can't work once Motorola's own launcher is removed. */
        private const val PERSONALIZE = "com.motorola.personalize"
        /** How long after a sideways switch the next swipe still walks the same app order. */
        private const val SIDE_SESSION_MS = 6000L
        /** Room kept under the dock for swiping up (see NavBar.handleDp). */
        private const val HANDLE_DP = 22

        const val BAR_DP = 48
        /** A light tick when swipe-and-pause opens Recent apps, like iPhone's soft tap; not a long buzz. */
        private val HAPTIC_FEEDBACK_ENABLED_CONSTANT =
            android.view.HapticFeedbackConstants.CLOCK_TICK

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, NavGestureService::class.java)
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            // Android may store the short form (package/.nav.NavGestureService).
            return on.split(':').any { ComponentName.unflattenFromString(it.trim()) == me }
        }
    }
}
