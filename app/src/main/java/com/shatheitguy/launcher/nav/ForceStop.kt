package com.shatheitguy.launcher.nav

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import com.shatheitguy.launcher.R
import com.shatheitguy.launcher.data.RecentApps
import com.shatheitguy.launcher.ui.MainActivity

/**
 * Closing an app's card in Recent apps force-stops it, as the owner asked: only Android's own
 * launcher may close an app's task, and asking Android to stop an app leaves anything with a
 * service running. So the gestures service opens the app's App Info in Android's Settings, presses
 * Force stop and OK there, and brings Recent apps back, all under a still picture of Recent apps.
 *
 * Never stopped: Home itself, Android's own pieces, keyboards, and apps with an accessibility
 * service or notification access turned on (stopping those switches them off until reopened).
 * A force-stopped app gets no notifications or alarms until it is opened again.
 */
class ForceStopper(private val service: AccessibilityService) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val queue = ArrayDeque<String>()
    private var current: String? = null
    private var phase = Phase.IDLE
    private var phaseAt = 0L
    private var startedAt = 0L
    private var cover: View? = null

    private enum class Phase { IDLE, WAITING, PICTURE, OPENING, CONFIRM, LEAVING }

    /** Settings is up for a force stop: its windows are not an app coming to the front. */
    val busy: Boolean get() = phase != Phase.IDLE && phase != Phase.WAITING

    /** Copies screenshots into plain pictures off the main thread. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    /**
     * Closing cards stays instant: the apps are force-stopped together once no card has been
     * closed for [SETTLE_MS] (each force-stop takes Settings about a second, and doing them one by
     * one as cards were closed froze Recent apps for that long each time). Only with Home in front:
     * if an app was opened meanwhile, they wait until Home is back.
     */
    private val settled = Runnable {
        if (phase != Phase.WAITING) return@Runnable
        if (HomeSignals.homeInFront) begin() else { phase = Phase.IDLE; log("waiting for Home: ${queue.size} queued") }
    }

    /** Home is back in front and settled: force-stop anything still waiting. Main thread. */
    fun homeIdle() {
        if (phase == Phase.IDLE && queue.isNotEmpty()) { phase = Phase.WAITING; main.removeCallbacks(settled); main.postDelayed(settled, SETTLE_MS) }
    }

    /** Main thread. */
    fun request(pkg: String) {
        // A call ringing or under way: never, Settings would cover the call screen (and the app
        // may be the one carrying the call).
        if (inCall()) { log("skipped $pkg: call in progress"); return }
        if (!runCatching { stoppable(pkg) }.getOrDefault(false) || pkg == current || pkg in queue) return
        queue.addLast(pkg)
        if (phase == Phase.IDLE || phase == Phase.WAITING) {
            phase = Phase.WAITING
            main.removeCallbacks(settled)
            main.postDelayed(settled, SETTLE_MS)
        }
    }

    fun shutdown() {
        main.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        queue.clear()
        removeCover()
        phase = Phase.IDLE
        current = null
    }

    /** A phone or internet call ringing or connected (audio mode; needs no permission). */
    private fun inCall(): Boolean = runCatching {
        val mode = service.getSystemService(android.media.AudioManager::class.java).mode
        mode == android.media.AudioManager.MODE_RINGTONE || mode == android.media.AudioManager.MODE_IN_CALL ||
            mode == android.media.AudioManager.MODE_IN_COMMUNICATION
    }.getOrDefault(false)

    private fun stoppable(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == service.packageName || pkg in NEVER || pkg.contains('#') || pkg.contains(':')) return false
        val cr = service.contentResolver
        // Each read on its own: Android refuses some settings to apps (a refusal must not crash Home).
        fun pkgs(key: String) = runCatching { Settings.Secure.getString(cr, key) ?: "" }.getOrDefault("").split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
        val keyboards = runCatching {
            service.getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        }.getOrDefault(emptyList())
        val keep = pkgs("enabled_accessibility_services") + pkgs("enabled_notification_listeners") +
            pkgs("default_input_method") + keyboards
        return pkg !in keep
    }

    /** Takes a still of Recent apps for the cover, then starts on the first app. */
    private fun begin() {
        phase = Phase.PICTURE
        startedAt = System.currentTimeMillis()
        RecentApps.hideSettingsFrom(startedAt)
        // A screenshot looks exactly like Recent apps (blur included). Android refuses one taken
        // too soon after another, so a refusal is retried once; then Home draws the picture
        // itself (sharp background, but never the dark cover that looked like dimming).
        main.post {
            takeStill { first ->
                if (first != null) { log("cover: screenshot"); showCover(first); next() }
                else main.postDelayed({
                    takeStill { second ->
                        val pic = second ?: runCatching { HomeSignals.homeStill?.invoke() }.getOrNull()?.let { withBackdrop(it) }
                        log("cover: retry screenshot=${second != null}, own picture=${second == null && pic != null}")
                        showCover(pic); next()
                    }
                }, 350)
            }
        }
    }

    /** Home's window picture over the blurred Home Screen (the wallpaper isn't in Home's window). */
    private fun withBackdrop(own: Bitmap): Bitmap = runCatching {
        val out = Bitmap.createBitmap(own.width, own.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        runCatching { HomeSignals.homeBlurNow?.invoke() }.getOrNull()?.takeIf { !it.isRecycled }?.let {
            c.drawBitmap(it, null, Rect(0, 0, out.width, out.height), p)
        }
        c.drawBitmap(own, 0f, 0f, p)
        out
    }.getOrDefault(own)

    private fun takeStill(then: (Bitmap?) -> Unit) {
        var done = false
        val go = { b: Bitmap? -> if (!done) { done = true; then(b) } }
        main.postDelayed({ go(null) }, 400)
        if (Build.VERSION.SDK_INT < 30) { go(null); return }
        screenshotApi30(go)
    }

    @androidx.annotation.RequiresApi(30)
    private fun screenshotApi30(go: (Bitmap?) -> Unit) {
        runCatching {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val hw = result.hardwareBuffer
                    // The copy takes tens of milliseconds: not on the main thread, where it stuttered Recent apps.
                    runCatching {
                        worker.execute {
                            val b = runCatching { Bitmap.wrapHardwareBuffer(hw, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                            runCatching { hw.close() }
                            main.post { go(b) }
                        }
                    }.onFailure { runCatching { hw.close() }; go(null) }
                }
                override fun onFailure(errorCode: Int) { log("screenshot refused: $errorCode"); go(null) }
            })
        }.onFailure { go(null) }
    }

    private fun next() {
        val pkg = queue.removeFirstOrNull()
        if (pkg == null) { leave(); return }
        current = pkg
        val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
        val ok = runCatching { service.startActivity(info, ActivityOptions.makeCustomAnimation(service, R.anim.stay, R.anim.stay).toBundle()) }.isSuccess
        if (!ok) { next(); return }
        setPhase(Phase.OPENING)
        main.postDelayed(poll, POLL_MS)
    }

    private fun setPhase(p: Phase) { phase = p; phaseAt = SystemClock.uptimeMillis() }

    private val poll = object : Runnable {
        override fun run() {
            val waited = SystemClock.uptimeMillis() - phaseAt
            when (phase) {
                Phase.OPENING -> {
                    val roots = settingsNodes()
                    val button = roots.firstNotNullOfOrNull { forceStopButton(it) }
                    log("opening ${current}: ${roots.size} Settings windows, button=${button != null} enabled=${button?.isEnabled} label=$forceStopLabel waited=$waited")
                    when {
                        button != null && button.isEnabled -> {
                            val clicked = click(button)
                            log("force stop clicked=$clicked")
                            if (clicked) setPhase(Phase.CONFIRM)
                        }
                        // A greyed-out Force stop: the app isn't running. Settings may grey it for
                        // a moment while it checks, so only believe it after a short while.
                        button != null && waited > 700 -> { finishApp(); return }
                        waited > 4000 -> { finishApp(); return }
                    }
                }
                Phase.CONFIRM -> {
                    // The classic dialog's OK has Android's id; Settings' newer (Compose) dialog has
                    // none, only its text, so it is found by that.
                    val ok = settingsNodes().firstNotNullOfOrNull { root ->
                        root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull()
                            ?: findByText(root, okLabels)
                    }
                    log("confirm: ok=${ok != null} labels=$okLabels waited=$waited")
                    if (ok != null && click(ok)) { main.postDelayed({ finishApp() }, 200); setPhase(Phase.LEAVING); return }
                    if (waited > 2500) { finishApp(); return }
                }
                else -> return
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    private fun finishApp() {
        main.removeCallbacks(poll)
        current = null
        next()
    }

    /** Back to Recent apps as it was: Home's screen, with no request to change anything on it. */
    private fun leave() {
        setPhase(Phase.LEAVING)
        // Home comes back from this as from any app: it skips the work it does then (reloading
        // Recent apps, weather, badges), which stuttered Recent apps just after.
        HomeSignals.quietResumeUntil = SystemClock.uptimeMillis() + 3000
        runCatching {
            service.startActivity(
                Intent(service, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                ActivityOptions.makeCustomAnimation(service, R.anim.stay, R.anim.stay).toBundle(),
            )
        }
        main.postDelayed({
            removeCover()
            RecentApps.hideSettingsUntil(System.currentTimeMillis() + 500)
            phase = Phase.IDLE
            // A card closed while this one was under way.
            if (queue.isNotEmpty()) begin()
        }, 450)
    }

    private fun settingsNodes(): List<AccessibilityNodeInfo> = runCatching {
        service.windows.mapNotNull { it.root }.filter { it.packageName == SETTINGS }
    }.getOrDefault(emptyList())

    private val forceStopLabel: String by lazy {
        runCatching {
            val r = service.packageManager.getResourcesForApplication(SETTINGS)
            r.getString(r.getIdentifier("force_stop", "string", SETTINGS))
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Force stop"
    }

    /** "OK" as Settings and Android write it in the phone's language. */
    private val okLabels: List<String> by lazy {
        val fromSettings = runCatching {
            val r = service.packageManager.getResourcesForApplication(SETTINGS)
            r.getString(r.getIdentifier("dlg_ok", "string", SETTINGS))
        }.getOrNull()
        listOfNotNull(fromSettings, runCatching { service.getString(android.R.string.ok) }.getOrNull(), "OK")
            .filter { it.isNotBlank() }.distinct()
    }

    private fun forceStopButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return root.findAccessibilityNodeInfosByViewId("$SETTINGS:id/force_stop_button").firstOrNull()
            ?: findByText(root, listOf(forceStopLabel, "Force stop"))
    }

    /**
     * The first node whose text is one of [labels]. Walks the tree itself: Android's own text
     * search finds nothing in Settings' newer (Compose) screens.
     */
    private fun findByText(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (stack.isNotEmpty() && seen < 800) {
            val n = stack.removeLast()
            seen++
            val t = n.text?.toString()?.trim()
            if (t != null && labels.any { it.equals(t, ignoreCase = true) }) return n
            for (i in n.childCount - 1 downTo 0) n.getChild(i)?.let { stack.addLast(it) }
        }
        return null
    }

    private fun log(m: String) = android.util.Log.d("ForceStop", m)

    /** Clicks the node, or the nearest clickable one holding it. */
    private fun click(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return (n ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    @SuppressLint("ViewConstructor")
    private class Cover(context: android.content.Context, private val bmp: Bitmap?) : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(canvas: Canvas) {
            if (bmp != null && !bmp.isRecycled) canvas.drawBitmap(bmp, null, Rect(0, 0, width, height), paint)
            else canvas.drawColor(Color.argb(235, 12, 12, 14))
        }
        // Touches wait until Recent apps is back: a tap now would land in Settings.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: android.view.MotionEvent) = true
    }

    private fun showCover(bmp: Bitmap?) {
        removeCover()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Home closing apps"
        }
        val v = Cover(service, bmp)
        if (runCatching { service.getSystemService(WindowManager::class.java).addView(v, lp) }.isSuccess) cover = v
    }

    private fun removeCover() {
        cover?.let { runCatching { service.getSystemService(WindowManager::class.java).removeView(it) } }
        cover = null
    }

    companion object {
        const val SETTINGS = "com.android.settings"
        private const val POLL_MS = 100L
        private const val SETTLE_MS = 1100L
        private val NEVER = setOf(SETTINGS, "android", "com.android.systemui", "com.android.phone", "com.google.android.gms")
    }
}
