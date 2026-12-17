package com.shatheitguy.launcher.ui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shatheitguy.launcher.data.Prefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.Locale

/** A clock typeface: [stretch] makes it tall like iOS's lock screen clock. */
data class LockFont(val name: String, val family: FontFamily, val stretch: Float)

val LockFonts = listOf(
    LockFont("Tall", Inter, 1.55f),
    LockFont("Classic", Inter, 1f),
    LockFont("Rounded", FontFamily.SansSerif, 1f),
    LockFont("Serif", FontFamily.Serif, 1f),
)

/** The first is the default soft glass white; the rest as iOS's Font & Color sheet offers. */
val LockColors = listOf(
    Color(0xFFDDE6EE), Color.White, Color(0xFF8BE3FF), Color(0xFFB0C8FF), Color(0xFFD7C8FF),
    Color(0xFFF2A6F5), Color(0xFFFFB0A0), Color(0xFFFFE07A), Color(0xFFA6F0B6),
)

/** How the clock is drawn: font, weight 0..1, colour index, glass or solid, colour strength 0..1. */
data class LockLook(val font: Int, val weight: Float, val color: Int, val glass: Boolean, val tint: Float)

@Composable
fun rememberLockLook(prefs: Prefs): LockLook {
    val font by prefs.lockFont.collectAsState()
    val weight by prefs.lockWeight.collectAsState()
    val color by prefs.lockColor.collectAsState()
    val glass by prefs.lockGlass.collectAsState()
    val tint by prefs.lockTint.collectAsState()
    return LockLook(font, weight, color, glass, tint)
}

fun lockTime(context: Context, now: Date = Date()): String =
    java.text.SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Locale.getDefault()).format(now)

fun lockDate(now: Date = Date()): String =
    java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM"), Locale.getDefault()).format(now)

/**
 * The big lock screen clock. Its size fills [widthFraction] of the width (measured on "0:00" or
 * "00:00", so it doesn't jump as the minutes change); Tall is stretched upward from its top.
 */
@Composable
fun LockClock(look: LockLook, time: String, modifier: Modifier = Modifier, widthFraction: Float = 0.9f, clockMaxHeight: Dp = Dp.Unspecified) {
    val font = LockFonts.getOrElse(look.font) { LockFonts[0] }
    val weight = FontWeight((100 + look.weight * 800).toInt().coerceIn(100, 900))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val sample = if (time.length >= 5) "00:00" else "0:00"
        val probe = TextStyle(fontFamily = font.family, fontWeight = weight, fontSize = 100.sp)
        val w100 = remember(font, weight) { measurer.measure(sample, probe).size.width.coerceAtLeast(1) }
        val h100 = remember(font, weight) { measurer.measure(sample, probe).size.height.coerceAtLeast(1) }
        val target = with(density) { maxWidth.toPx() } * widthFraction
        var size = 100f * target / w100
        if (clockMaxHeight != Dp.Unspecified) {
            val cap = with(density) { clockMaxHeight.toPx() } / font.stretch
            size = size.coerceAtMost(100f * cap / h100)
        }
        val fontSize = with(density) { (size * 100f / 100f).toDp().toSp() } // px → sp, via dp
        val base = TextStyle(
            fontFamily = font.family, fontWeight = weight, fontSize = fontSize, lineHeight = fontSize,
            textAlign = TextAlign.Center, letterSpacing = (-0.02f * size / density.density).sp,
        )
        val c = LockColors.getOrElse(look.color) { LockColors[0] }
        Box(
            Modifier.layout { m, cs ->
                val p = m.measure(cs)
                val h = (p.height * font.stretch).toInt()
                layout(p.width, h) {
                    p.placeWithLayer(0, 0) { scaleY = font.stretch; transformOrigin = TransformOrigin(0.5f, 0f) }
                }
            },
        ) {
            if (look.glass) {
                // Glass: see-through body lighter at the top, a lit edge, a soft shadow under it.
                val top = 0.42f + 0.45f * look.tint
                val bottom = 0.16f + 0.4f * look.tint
                BasicText(
                    time,
                    style = base.copy(
                        brush = Brush.verticalGradient(listOf(c.copy(alpha = top), c.copy(alpha = bottom))),
                        shadow = Shadow(Color.Black.copy(alpha = 0.25f), blurRadius = size * 0.08f),
                    ),
                )
                BasicText(
                    time,
                    style = base.copy(
                        brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.3f))),
                        drawStyle = Stroke(width = (size * 0.012f).coerceAtLeast(1.5f)),
                    ),
                )
            } else {
                BasicText(time, style = base.copy(color = c.copy(alpha = 0.55f + 0.45f * look.tint), shadow = Shadow(Color.Black.copy(alpha = 0.3f), blurRadius = size * 0.05f)))
            }
        }
    }
}

/**
 * Home's lock screen. It sits over Android's own lock screen, which still does the locking:
 * swiping up hands over to Android's PIN, pattern or fingerprint check, and the passcode never
 * passes through Home. Shown by the gestures service when the screen turns off or on.
 */
class LockScreenActivity : ComponentActivity() {
    private val km by lazy { getSystemService(KeyguardManager::class.java) }
    private val prefs by lazy { Prefs(this) }
    private var torchId: String? = null
    private var torchOn by mutableStateOf(false)
    private val preview get() = intent?.getBooleanExtra(EXTRA_PREVIEW, false) == true

    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (!preview) finishQuietly() }
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) torchOn = enabled }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        showing = true
        registerReceiver(unlocked, IntentFilter(Intent.ACTION_USER_PRESENT))
        runCatching {
            val cm = getSystemService(CameraManager::class.java)
            torchId = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cm.registerTorchCallback(torchCallback, null)
        }
        setContent { LockScreen() }
    }

    override fun onResume() {
        super.onResume()
        showing = true
    }

    override fun onDestroy() {
        showing = false
        runCatching { unregisterReceiver(unlocked) }
        runCatching { getSystemService(CameraManager::class.java).unregisterTorchCallback(torchCallback) }
        super.onDestroy()
    }

    private fun finishQuietly() {
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
    }

    /** Android's own check (PIN, pattern, fingerprint); [then] runs once the device is unlocked. */
    private fun unlock(back: () -> Unit, then: () -> Unit = {}) {
        if (preview || !km.isKeyguardLocked) { then(); finishQuietly(); return }
        if (Build.VERSION.SDK_INT < 26) { back(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { then(); finishQuietly() }
            override fun onDismissCancelled() = back()
            override fun onDismissError() = back()
        })
    }

    private fun toggleTorch() {
        val id = torchId ?: return
        runCatching { getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn) }
    }

    private fun openCamera() {
        val secure = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { startActivity(secure) }.isFailure) {
            runCatching { startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun openCustomize() {
        unlock(back = {}) {
            runCatching {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                        .putExtra(MainActivity.EXTRA_SETTINGS_PAGE, SettingsPage.LOCK),
                )
            }
        }
    }

    @Composable
    private fun LockScreen() {
        BackHandler { if (preview) finishQuietly() }
        val look = rememberLockLook(prefs)
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) {
            while (true) {
                now = Date()
                delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
            }
        }
        val scope = rememberCoroutineScope()
        val lift = remember { Animatable(0f) }
        val density = LocalDensity.current
        BoxWithConstraints(
            Modifier.fillMaxSize()
                // A little shade at the top and bottom so the clock and buttons read on any wallpaper.
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.28f), 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.22f))),
        ) {
            val h = with(density) { maxHeight.toPx() }
            val screenH = maxHeight
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val v = lift.value
                                scope.launch {
                                    if (v > h * 0.12f) {
                                        lift.animateTo(h * 0.35f, tween(160))
                                        unlock(back = { scope.launch { lift.animateTo(0f, tween(220)) } })
                                        lift.animateTo(0f, tween(260))
                                    } else lift.animateTo(0f, tween(220))
                                }
                            },
                            onDragCancel = { scope.launch { lift.animateTo(0f, tween(220)) } },
                        ) { ch, dy ->
                            ch.consume()
                            scope.launch { lift.snapTo((lift.value - dy).coerceAtLeast(0f)) }
                        }
                    }
                    .graphicsLayer {
                        translationY = -lift.value
                        alpha = (1f - lift.value / (h * 0.5f)).coerceIn(0f, 1f)
                    },
            ) {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(top = 18.dp)
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { openCustomize() }) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.Lock, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        lockDate(now),
                        style = TextStyle(fontFamily = Inter, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.92f),
                            shadow = Shadow(Color.Black.copy(alpha = 0.3f), blurRadius = 6f)),
                    )
                    LockClock(look, lockTime(this@LockScreenActivity, now), Modifier.padding(horizontal = 12.dp), clockMaxHeight = screenH * 0.36f)
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 46.dp, vertical = 30.dp)) {
                    if (torchId != null) RoundButton(Modifier.align(Alignment.BottomStart), torchOn, glyph = { TorchGlyph(it) }) { toggleTorch() }
                    RoundButton(Modifier.align(Alignment.BottomEnd), false, glyph = { CameraGlyph(it) }) { openCamera() }
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp)
                        .size(134.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)),
                )
            }
        }
    }

    companion object {
        /** Opened from Settings to look at it: swiping up just closes it. */
        const val EXTRA_PREVIEW = "com.shatheitguy.launcher.LOCK_PREVIEW"
        /** Home's lock screen is up (created and not yet gone). */
        @Volatile var showing = false
    }
}

/** A round glass button as on iOS's lock screen; lit white when [on]. */
@Composable
private fun RoundButton(modifier: Modifier, on: Boolean, glyph: @Composable (Color) -> Unit, onTap: () -> Unit) {
    Box(
        modifier.size(54.dp).clip(CircleShape)
            .background(if (on) Color.White else Color.Black.copy(alpha = 0.32f))
            .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) },
        contentAlignment = Alignment.Center,
    ) { glyph(if (on) Color.Black else Color.White) }
}

@Composable
private fun TorchGlyph(c: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
        val w = size.width; val hh = size.height
        val head = androidx.compose.ui.geometry.Size(w * 0.5f, hh * 0.28f)
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(w * 0.25f, hh * 0.05f), size = head, cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f))
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(w * 0.34f, hh * 0.36f), size = androidx.compose.ui.geometry.Size(w * 0.32f, hh * 0.6f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.06f))
    }
}

@Composable
private fun CameraGlyph(c: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(26.dp)) {
        val w = size.width; val hh = size.height
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(0f, hh * 0.22f), size = androidx.compose.ui.geometry.Size(w, hh * 0.66f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f))
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(w * 0.32f, hh * 0.1f), size = androidx.compose.ui.geometry.Size(w * 0.36f, hh * 0.2f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f))
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = w * 0.2f, center = androidx.compose.ui.geometry.Offset(w / 2, hh * 0.55f))
        drawCircle(c, radius = w * 0.13f, center = androidx.compose.ui.geometry.Offset(w / 2, hh * 0.55f))
    }
}
