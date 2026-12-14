package com.shatheitguy.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shatheitguy.launcher.core.BuiltinWidget
import com.shatheitguy.launcher.core.WidgetSize
import com.shatheitguy.launcher.data.WeatherNow
import com.shatheitguy.launcher.data.WeatherSource
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Home's own widgets, in the iOS style: rounded tiles with big, quiet type. Everything is drawn
 * here (no images), so they stay sharp at any size.
 */
@Composable
fun BuiltinWidgetView(
    kind: BuiltinWidget,
    size: WidgetSize,
    weather: WeatherNow?,
    weatherAllowed: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clip(smoothRect(24.dp))) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Type scales with the tile, so a small widget on a phone and on a tablet look alike.
            // One unit is 1/160 of a small widget's side: a medium widget is two small ones wide.
            val unit = min(maxWidth.value / (size.cols / 2f), maxHeight.value / (size.rows / 2f)) / 160f
            when (kind) {
                BuiltinWidget.WEATHER -> WeatherWidget(size, weather, weatherAllowed, unit)
                BuiltinWidget.CALENDAR -> CalendarWidget(size, unit)
                BuiltinWidget.CLOCK -> ClockWidget(size, unit)
                BuiltinWidget.BATTERY -> BatteryWidget(size, unit)
            }
        }
    }
}

/** Widgets drawn as tinted glass (the Today View): their cards let the blur show through. */
val LocalWidgetGlass = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
private fun tileBg(c: Color): Color = if (LocalWidgetGlass.current) c.copy(alpha = 0.5f) else c

private fun u(v: Float, unit: Float): TextUnit = (v * unit).sp
private fun d(v: Float, unit: Float): Dp = (v * unit).dp

/** Re-reads the time every [periodMs], lined up with the clock. */
@Composable
private fun rememberNow(periodMs: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(periodMs - now % periodMs)
        }
    }
    return now
}

// ---------------------------------------------------------------------------------------------
// Weather

@Composable
private fun WeatherWidget(size: WidgetSize, w: WeatherNow?, allowed: Boolean, unit: Float) {
    val day = w?.isDay ?: true
    val bg = if (day) Brush.verticalGradient(listOf(Color(0xFF2E7BE6), Color(0xFF63A9F2)))
    else Brush.verticalGradient(listOf(Color(0xFF0B1630), Color(0xFF2A3B63)))
    val white = TextStyle(fontFamily = Inter, color = Color.White)
    val glass = LocalWidgetGlass.current
    Box(Modifier.fillMaxSize().graphicsLayer { if (glass) alpha = 0.78f }.background(bg).padding(d(15f, unit))) {
        if (w == null) {
            Column {
                BasicText("Weather", style = white.copy(fontSize = u(15f, unit), fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.weight(1f))
                WeatherGlyph(2, true, Modifier.size(d(34f, unit)))
                Spacer(Modifier.height(d(6f, unit)))
                BasicText(
                    if (allowed) "Updating…" else "Tap to show the weather where you are",
                    style = white.copy(fontSize = u(12.5f, unit), fontWeight = FontWeight.Medium),
                )
            }
            return@Box
        }
        val details: @Composable () -> Unit = {
            Column {
                WeatherGlyph(w.code, w.isDay, Modifier.size(d(20f, unit)))
                Spacer(Modifier.height(d(4f, unit)))
                BasicText(WeatherSource.describe(w.code), style = white.copy(fontSize = u(13f, unit), fontWeight = FontWeight.SemiBold), maxLines = 1)
                BasicText("H:${w.high}°  L:${w.low}°", style = white.copy(fontSize = u(13f, unit), fontWeight = FontWeight.Medium), maxLines = 1)
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        (w.place.ifBlank { "My Location" }) + " ➤",
                        style = white.copy(fontSize = u(15f, unit), fontWeight = FontWeight.SemiBold),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    BasicText("${w.temp}°", style = white.copy(fontSize = u(44f, unit), fontWeight = FontWeight.Light, letterSpacing = (-1.5f * unit).sp))
                }
                if (size != WidgetSize.SMALL) {
                    Box(Modifier.padding(top = d(4f, unit))) { details() }
                }
            }
            Spacer(Modifier.weight(1f))
            if (size == WidgetSize.SMALL) details()
        }
    }
}

/** Simple original weather symbols built from circles and strokes. */
@Composable
fun WeatherGlyph(code: Int, isDay: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val cloudy = code in 2..99
        val rain = code in 51..67 || code in 80..82
        val snow = code in 71..77 || code in 85..86
        val storm = code >= 95
        val fog = code == 45 || code == 48
        if (code <= 2) {
            if (isDay) sun(Offset(s * (if (cloudy) 0.62f else 0.5f), s * (if (cloudy) 0.36f else 0.5f)), s * (if (cloudy) 0.2f else 0.24f))
            else moon(Offset(s * 0.55f, s * 0.4f), s * 0.24f)
        }
        if (cloudy && !fog) cloud(Offset(s * 0.48f, s * 0.58f), s * 0.42f, if (code >= 3) Color(0xFFE9EEF5) else Color.White)
        if (fog) repeat(3) { i ->
            drawLine(Color.White, Offset(s * 0.15f, s * (0.38f + i * 0.17f)), Offset(s * 0.85f, s * (0.38f + i * 0.17f)), s * 0.07f, StrokeCap.Round)
        }
        if (rain) repeat(3) { i ->
            val x = s * (0.32f + i * 0.17f)
            drawLine(Color(0xFF8FD3FF), Offset(x, s * 0.8f), Offset(x - s * 0.05f, s * 0.95f), s * 0.06f, StrokeCap.Round)
        }
        if (snow) repeat(3) { i -> drawCircle(Color.White, s * 0.04f, Offset(s * (0.32f + i * 0.17f), s * 0.88f)) }
        if (storm) {
            val p = Path().apply {
                moveTo(s * 0.52f, s * 0.7f); lineTo(s * 0.4f, s * 0.86f); lineTo(s * 0.5f, s * 0.86f); lineTo(s * 0.44f, s * 1f)
                lineTo(s * 0.62f, s * 0.8f); lineTo(s * 0.52f, s * 0.8f); close()
            }
            drawPath(p, Color(0xFFFFD60A))
        }
    }
}

private fun DrawScope.sun(c: Offset, r: Float) {
    repeat(8) { i ->
        val a = i * PI / 4
        drawLine(
            Color(0xFFFFD60A),
            Offset(c.x + (r * 1.35f * cos(a)).toFloat(), c.y + (r * 1.35f * sin(a)).toFloat()),
            Offset(c.x + (r * 1.75f * cos(a)).toFloat(), c.y + (r * 1.75f * sin(a)).toFloat()),
            r * 0.28f, StrokeCap.Round,
        )
    }
    drawCircle(Color(0xFFFFD60A), r, c)
}

private fun DrawScope.moon(c: Offset, r: Float) {
    val p = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(c, r))
        val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.55f, c.y - r * 0.45f), r)) }
        op(this, cut, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(p, Color(0xFFF2F2F7))
}

private fun DrawScope.cloud(c: Offset, w: Float, color: Color) {
    drawCircle(color, w * 0.3f, Offset(c.x - w * 0.12f, c.y - w * 0.08f))
    drawCircle(color, w * 0.24f, Offset(c.x + w * 0.24f, c.y))
    drawCircle(color, w * 0.2f, Offset(c.x - w * 0.42f, c.y + w * 0.06f))
    drawRoundRect(
        color, Offset(c.x - w * 0.62f, c.y), Size(w * 1.1f, w * 0.26f),
        androidx.compose.ui.geometry.CornerRadius(w * 0.13f),
    )
}

// ---------------------------------------------------------------------------------------------
// Calendar

@Composable
private fun CalendarWidget(size: WidgetSize, unit: Float) {
    val now = rememberNow(60_000)
    val date = Date(now)
    val weekday = SimpleDateFormat("EEEE", Locale.getDefault()).format(date).uppercase(Locale.getDefault())
    val month = SimpleDateFormat("MMMM", Locale.getDefault()).format(date)
    val dayNum = SimpleDateFormat("d", Locale.getDefault()).format(date)
    val red = Color(0xFFFF3B30)
    // Dark mode: a dark card like the Clock widget (iOS's Calendar widget does the same); the red
    // weekday and today's circle stay.
    val dark = LocalPalette.current.dark
    val ink = if (dark) Color.White else Color(0xFF111114)
    Row(Modifier.fillMaxSize().background(tileBg(if (dark) Color(0xFF111114) else Color.White)).padding(d(15f, unit))) {
        Column(Modifier.then(if (size == WidgetSize.SMALL) Modifier.fillMaxWidth() else Modifier.weight(0.42f)).fillMaxHeight()) {
            BasicText(weekday, style = TextStyle(fontFamily = Inter, color = red, fontSize = u(12.5f, unit), fontWeight = FontWeight.SemiBold), maxLines = 1)
            BasicText(dayNum, style = TextStyle(fontFamily = Inter, color = ink, fontSize = u(52f, unit), fontWeight = FontWeight.Light, letterSpacing = (-1.5f * unit).sp))
            Spacer(Modifier.weight(1f))
            BasicText(month, style = TextStyle(fontFamily = Inter, color = Color(0xFF8E8E93), fontSize = u(13f, unit), fontWeight = FontWeight.Medium), maxLines = 1)
        }
        if (size != WidgetSize.SMALL) {
            Spacer(Modifier.width(d(10f, unit)))
            MonthGrid(now, unit, ink, Modifier.weight(0.58f).fillMaxHeight())
        }
    }
}

@Composable
private fun MonthGrid(now: Long, unit: Float, ink: Color, modifier: Modifier) {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val today = cal.get(Calendar.DAY_OF_MONTH)
    val first = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
    val lead = (first.get(Calendar.DAY_OF_WEEK) - first.firstDayOfWeek + 7) % 7
    val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val letters = (0 until 7).map {
        val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, (first.firstDayOfWeek - 1 + it) % 7 + 1) }
        SimpleDateFormat("EEEEE", Locale.getDefault()).format(c.time)
    }
    val cells = List(lead) { 0 } + (1..days)
    Column(modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth()) {
            letters.forEach { BasicText(it, style = TextStyle(fontFamily = Inter, color = Color(0xFF8E8E93), fontSize = u(9.5f, unit), fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center), modifier = Modifier.weight(1f)) }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val n = week.getOrNull(i) ?: 0
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (n == today) Box(Modifier.size(d(15f, unit)).background(Color(0xFFFF3B30), androidx.compose.foundation.shape.CircleShape))
                        if (n > 0) BasicText(
                            "$n",
                            style = TextStyle(fontFamily = Inter, 
                                color = if (n == today) Color.White else ink,
                                fontSize = u(9.5f, unit), fontWeight = if (n == today) FontWeight.Bold else FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Clock

@Composable
private fun ClockWidget(size: WidgetSize, unit: Float) {
    val now = rememberNow(1_000)
    if (size == WidgetSize.MEDIUM) {
        val date = Date(now)
        val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(date)
        Row(Modifier.fillMaxSize().background(tileBg(Color(0xFF111114))).padding(d(14f, unit)), verticalAlignment = Alignment.CenterVertically) {
            ClockFace(now, Modifier.fillMaxHeight().width(d(120f, unit)))
            Spacer(Modifier.width(d(14f, unit)))
            Column {
                BasicText(time, style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = u(34f, unit), fontWeight = FontWeight.Light))
                BasicText(
                    SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(date),
                    style = TextStyle(fontFamily = Inter, color = Color(0xFFFF9F0A), fontSize = u(13f, unit), fontWeight = FontWeight.SemiBold),
                )
            }
        }
    } else {
        Box(Modifier.fillMaxSize().background(tileBg(Color(0xFF111114))).padding(d(10f, unit))) {
            ClockFace(now, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ClockFace(now: Long, modifier: Modifier) {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val h = cal.get(Calendar.HOUR) + cal.get(Calendar.MINUTE) / 60f
    val m = cal.get(Calendar.MINUTE) + cal.get(Calendar.SECOND) / 60f
    val s = cal.get(Calendar.SECOND).toFloat()
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        drawCircle(Color.White, r, c)
        repeat(60) { i ->
            val major = i % 5 == 0
            val a = i * PI / 30
            val outer = r * 0.92f
            val inner = r * if (major) 0.8f else 0.86f
            drawLine(
                if (major) Color(0xFF111114) else Color(0xFF8E8E93),
                Offset(c.x + (inner * sin(a)).toFloat(), c.y - (inner * cos(a)).toFloat()),
                Offset(c.x + (outer * sin(a)).toFloat(), c.y - (outer * cos(a)).toFloat()),
                r * if (major) 0.035f else 0.015f,
            )
        }
        fun hand(deg: Float, len: Float, width: Float, color: Color) = rotate(deg, c) {
            drawLine(color, Offset(c.x, c.y + r * 0.1f), Offset(c.x, c.y - len), width, StrokeCap.Round)
        }
        hand(h * 30f, r * 0.5f, r * 0.075f, Color(0xFF111114))
        hand(m * 6f, r * 0.75f, r * 0.055f, Color(0xFF111114))
        hand(s * 6f, r * 0.82f, r * 0.02f, Color(0xFFFF9F0A))
        drawCircle(Color(0xFFFF9F0A), r * 0.05f, c)
    }
}

// ---------------------------------------------------------------------------------------------
// Batteries

@Composable
private fun BatteryWidget(size: WidgetSize, unit: Float) {
    val context = LocalContext.current
    // Read before the first frame (Android keeps the last battery report), so the rings don't
    // draw empty and then fill in each time the widget appears.
    val now = remember { runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull() }
    var level by remember {
        mutableIntStateOf(now?.let { i ->
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0 && sc > 0) l * 100 / sc else -1
        } ?: -1)
    }
    var charging by remember {
        mutableStateOf(now?.getIntExtra(BatteryManager.EXTRA_STATUS, -1).let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL })
    }
    DisposableEffect(context) {
        fun read(i: Intent?) {
            i ?: return
            val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0 && sc > 0) level = l * 100 / sc
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        }
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) = read(i) }
        read(context.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        onDispose { runCatching { context.unregisterReceiver(r) } }
    }
    val pct = level.coerceAtLeast(0) / 100f
    val color = when {
        charging -> Color(0xFF34C759)
        level in 0..20 -> Color(0xFFFF3B30)
        else -> Color(0xFF34C759)
    }
    if (size != WidgetSize.SMALL) {
        // Wide, as on iOS: this device's ring first, then empty rings for other devices.
        Row(
            Modifier.fillMaxSize().background(tileBg(Color(0xFF1C1C1E))).padding(horizontal = d(14f, unit), vertical = d(18f, unit)),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top,
        ) {
            for (i in 0 until 4) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(d(66f, unit)), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val sw = this.size.minDimension * 0.1f
                            val inset = sw / 2
                            val arc = Size(this.size.width - sw, this.size.height - sw)
                            drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw))
                            if (i == 0) drawArc(color, -90f, 360f * pct, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
                        }
                        if (i == 0) DeviceGlyph(charging, Modifier.size(d(24f, unit)))
                    }
                    Spacer(Modifier.height(d(10f, unit)))
                    BasicText(
                        if (i != 0) " " else if (level < 0) "—" else "$level%",
                        style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = u(17f, unit), fontWeight = FontWeight.Medium),
                    )
                }
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(tileBg(Color(0xFF1C1C1E))).padding(d(16f, unit)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(d(84f, unit)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = this.size.minDimension * 0.11f
                    val inset = sw / 2
                    val arc = Size(this.size.width - sw, this.size.height - sw)
                    drawArc(Color.White.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw))
                    drawArc(color, -90f, 360f * pct, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
                }
                DeviceGlyph(charging, Modifier.size(d(30f, unit)))
            }
            Spacer(Modifier.height(d(8f, unit)))
            BasicText(
                if (level < 0) "—" else "$level%",
                style = TextStyle(fontFamily = Inter, color = Color.White, fontSize = u(24f, unit), fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun DeviceGlyph(charging: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width * 0.62f
        val h = size.height
        val left = (size.width - w) / 2
        drawRoundRect(Color.White, Offset(left, 0f), Size(w, h), androidx.compose.ui.geometry.CornerRadius(w * 0.2f), style = Stroke(size.width * 0.08f))
        if (charging) {
            val p = Path().apply {
                moveTo(size.width * 0.56f, h * 0.18f); lineTo(size.width * 0.36f, h * 0.55f); lineTo(size.width * 0.5f, h * 0.55f)
                lineTo(size.width * 0.44f, h * 0.84f); lineTo(size.width * 0.66f, h * 0.44f); lineTo(size.width * 0.52f, h * 0.44f); close()
            }
            drawPath(p, Color(0xFF34C759))
        }
    }
}
