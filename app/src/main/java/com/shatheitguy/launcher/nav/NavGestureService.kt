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

    override fun onServiceConnected() {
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
        val bar = !gestureMode()
        if (strip != null && stripIsBar != bar) removeStrip()
        addStrip(bar)
    }

    private fun removeStrip() {
        strip?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        strip = null
        NavBar.heightDp = 0
    }

    /**
     * While a keyboard is open the bar or strip would sit over its bottom row, so it steps aside
     * (invisible, letting touches through) and comes back when the keyboard closes. Only the
     * windows' types are looked at.
     */
    private fun updateForKeyboard() {
        val v = strip ?: return
        val lp = stripLp ?: return
        val ime = runCatching { windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
            .getOrDefault(false)
        if (ime == keyboardShown) return
        keyboardShown = ime
        val d = resources.displayMetrics.density
        val wm = getSystemService(WindowManager::class.java)
        if (v is StripView) {
            // Gestures: keep a thin edge strip under the keyboard's keys, so swiping up from the
            // very bottom still goes Home while you type.
            lp.height = ((if (ime) 14 else 34) * d).toInt()
            v.keyboard = ime
            runCatching { wm.updateViewLayout(v, lp) }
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

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) { updateForKeyboard(); return }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        frontPackage = pkg
        (strip as? StripView)?.showHandle = pkg != packageName
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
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

    private fun addStrip(bar: Boolean) {
        if (strip != null) return
        val wm = getSystemService(WindowManager::class.java)
        // Gestures: about the height of the system's own gesture area, so a thumb starting a little
        // above the very edge still lands on it. Buttons: the usual navigation bar height.
        val h = if (bar) barHeightPx() else (34 * resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Home gestures"
        }
        val v: View = if (bar) ButtonBarView(this) else StripView(this).also { it.showHandle = frontPackage != packageName }
        wm.addView(v, lp)
        strip = v
        stripLp = lp
        stripIsBar = bar
        keyboardShown = false
        updateForKeyboard()
        NavBar.heightDp = if (bar) (h / resources.displayMetrics.density).toInt() else 0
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

    @androidx.annotation.RequiresApi(30)
    private fun startCaptureApi30() {
        val pkg = frontPackage
        if (capturing || pkg == null || pkg == packageName) return
        capturing = true
        val main = android.os.Handler(mainLooper)
        val done = {
            main.post {
                capturing = false
                val waiting = afterCapture.toList()
                afterCapture.clear()
                waiting.forEach { it() }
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
                            val small = Bitmap.createScaledBitmap(soft, soft.width / 3, soft.height / 3, true)
                            soft.recycle()
                            val image = small.asImageBitmap()
                            main.post { Snapshots.shots[pkg] = image }
                        }
                    }
                    result.hardwareBuffer.close()
                    done()
                }
                override fun onFailure(errorCode: Int) { done() }
            })
        }.onFailure { capturing = false }
    }

    /** Runs [then] once the snapshot (if one is under way) is in, waiting at most a moment. */
    private fun captureFront(then: () -> Unit) {
        startCapture()
        if (!capturing) { then(); return }
        var ran = false
        val once = { if (!ran) { ran = true; then() } }
        afterCapture += once
        main.postDelayed({ afterCapture.remove(once); once() }, 90)
    }

    private fun goHome() = captureFront { goHomeNow() }

    private fun goHomeNow() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val anim = ActivityOptions.makeCustomAnimation(this, R.anim.home_enter, R.anim.app_close)
        if (runCatching { startActivity(home, anim.toBundle()) }.isFailure) performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun openSwitcher() = captureFront { openSwitcherNow() }

    private fun openSwitcherNow() {
        val from = frontPackage?.takeIf { it != packageName && Snapshots.shots.containsKey(it) }
        // With a picture of the app, Home appears at once and shrinks that picture into its card,
        // like iOS; without one, the usual close animation.
        val anim = if (from != null) ActivityOptions.makeCustomAnimation(this, 0, 0)
        else ActivityOptions.makeCustomAnimation(this, R.anim.home_enter, R.anim.app_close)
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION.takeIf { from != null }.let { it ?: 0 })
                .putExtra(MainActivity.EXTRA_OPEN_SWITCHER, true)
                .putExtra(MainActivity.EXTRA_SWITCHER_FROM, from),
            anim.toBundle(),
        )
    }

    /** Opens the app used before the one in front ([forward] = the swipe went left to right). */
    private fun previousApp(forward: Boolean) = captureFront { previousAppNow(forward) }

    private fun previousAppNow(forward: Boolean) {
        val front = frontPackage
        val recent = RecentApps.recentPackages(this, 4)
        val target = recent.firstOrNull { it != front } ?: return
        val launch = packageManager.getLaunchIntentForPackage(target) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val anim = if (forward) ActivityOptions.makeCustomAnimation(this, android.R.anim.slide_in_left, android.R.anim.slide_out_right)
        else ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
        runCatching { startActivity(launch, anim.toBundle()) }
    }

    @SuppressLint("ViewConstructor")
    private inner class StripView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d }
        var showHandle = false
            set(v) { if (field != v) { field = v; invalidate() } }
        /** The keyboard is open: the strip is thin and the handle hidden (the keyboard has its own). */
        var keyboard = false
            set(v) { if (field != v) { field = v; invalidate() } }

        private var x0 = 0f
        private var y0 = 0f
        private var armed = false
        private var fired = false
        /** Recent finger positions (time, y), to tell a pause from a swipe: a real finger never stops dead. */
        private val trail = ArrayDeque<Pair<Long, Float>>()
        private val check = object : Runnable {
            override fun run() {
                if (!armed || fired) return
                val now = SystemClock.uptimeMillis()
                // A pause of about a tenth of a second (a little wobble allowed) opens Recent apps.
                val window = trail.filter { now - it.first <= 110 }
                val spread = if (window.isEmpty()) 0f else window.maxOf { it.second } - window.minOf { it.second }
                if (window.size >= 2 && now - window.first().first >= 80 && spread < 16 * d) {
                    fired = true
                    performHapticFeedback(HAPTIC_FEEDBACK_ENABLED_CONSTANT)
                    openSwitcher()
                } else postDelayed(this, 20)
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (!showHandle || keyboard) return
            val w = 134 * d
            val h = 5 * d
            val r = RectF((width - w) / 2, height - 9 * d - h, (width + w) / 2, height - 9 * d)
            pill.color = Color.argb(225, 255, 255, 255)
            edge.color = Color.argb(70, 0, 0, 0)
            canvas.drawRoundRect(r, h / 2, h / 2, pill)
            canvas.drawRoundRect(r, h / 2, h / 2, edge)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; armed = false; fired = false
                    trail.clear()
                    trail.addLast(SystemClock.uptimeMillis() to e.rawY)
                }
                MotionEvent.ACTION_MOVE -> {
                    val now = SystemClock.uptimeMillis()
                    trail.addLast(now to e.rawY)
                    while (trail.size > 2 && now - trail.first().first > 400) trail.removeFirst()
                    val up = y0 - e.rawY
                    if (!armed && up > 40 * d && up > abs(e.rawX - x0)) {
                        armed = true
                        postDelayed(check, 20)
                    }
                    // Picture the app while the finger is still moving, so lifting acts at once.
                    if (up > 16 * d || abs(e.rawX - x0) > 24 * d) startCapture()
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(check)
                    val up = y0 - e.rawY
                    val side = e.rawX - x0
                    when {
                        fired -> Unit
                        up > 48 * d && up > abs(side) -> goHome()
                        abs(side) > 80 * d && abs(side) > abs(up) * 1.5f -> previousApp(forward = side > 0)
                    }
                    armed = false
                }
                MotionEvent.ACTION_CANCEL -> { removeCallbacks(check); armed = false }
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
        const val BAR_DP = 48
        /** A light tick when swipe-and-pause opens Recent apps, like iPhone's soft tap; not a long buzz. */
        private val HAPTIC_FEEDBACK_ENABLED_CONSTANT =
            android.view.HapticFeedbackConstants.CLOCK_TICK

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, NavGestureService::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
