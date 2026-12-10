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
    private var strip: StripView? = null
    private var frontPackage: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        addStrip()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        frontPackage = pkg
        strip?.showHandle = pkg != packageName
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        strip?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        strip = null
        super.onDestroy()
    }

    private fun addStrip() {
        if (strip != null) return
        val wm = getSystemService(WindowManager::class.java)
        // About the height of the system's own gesture area, so a thumb starting a little above
        // the very edge still lands on it.
        val h = (34 * resources.displayMetrics.density).toInt()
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
        val v = StripView(this)
        wm.addView(v, lp)
        strip = v
    }

    /**
     * Goes Home with Home's own close animation (the app shrinks away, Home settles in). The
     * system's animation for this expects the tablet's built-in launcher, so it's not used.
     */
    /**
     * Keeps a picture of the app in front for its App Switcher card, then runs [then]. Gives up
     * after a moment so a slow or refused screenshot never delays the gesture.
     */
    private fun captureFront(then: () -> Unit) {
        val pkg = frontPackage
        if (Build.VERSION.SDK_INT < 30 || pkg == null || pkg == packageName) { then(); return }
        var done = false
        val finish = { if (!done) { done = true; then() } }
        strip?.postDelayed({ finish() }, 220)
        runCatching {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        if (hw != null) {
                            val w = hw.width / 3
                            val h = hw.height / 3
                            val small = Bitmap.createScaledBitmap(hw.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
                            hw.recycle()
                            Snapshots.shots[pkg] = small.asImageBitmap()
                        }
                    }
                    result.hardwareBuffer.close()
                    finish()
                }
                override fun onFailure(errorCode: Int) = finish()
            })
        }.onFailure { finish() }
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
        val anim = ActivityOptions.makeCustomAnimation(this, R.anim.home_enter, R.anim.app_close)
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(MainActivity.EXTRA_OPEN_SWITCHER, true),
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
                val window = trail.filter { now - it.first <= 180 }
                val spread = if (window.isEmpty()) 0f else window.maxOf { it.second } - window.minOf { it.second }
                if (window.size >= 2 && now - window.first().first >= 140 && spread < 14 * d) {
                    fired = true
                    performHapticFeedback(HAPTIC_FEEDBACK_ENABLED_CONSTANT)
                    openSwitcher()
                } else postDelayed(this, 40)
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (!showHandle) return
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
                    if (!armed && up > 48 * d && up > abs(e.rawX - x0)) {
                        armed = true
                        postDelayed(check, 40)
                    }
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

    companion object {
        private const val HAPTIC_FEEDBACK_ENABLED_CONSTANT = android.view.HapticFeedbackConstants.LONG_PRESS

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, NavGestureService::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
